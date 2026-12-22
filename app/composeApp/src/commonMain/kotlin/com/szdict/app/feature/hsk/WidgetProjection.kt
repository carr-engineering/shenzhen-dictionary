package com.szdict.app.feature.hsk

import com.szdict.core.api.DailyPick
import com.szdict.core.api.DictMode
import com.szdict.core.api.Route
import com.szdict.core.api.Routes
import com.szdict.core.api.UiLang
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The widget projection (`<mode>-widget.json`, DATA-130, contract/SCHEMA.md): everything the
 * word-of-the-day widget shows, so it never opens the dictionary database (SET-066). Platform
 * neutral, so a later iOS widget reuses the reader and the pick unchanged (SET-068).
 */
@Serializable
data class WidgetProjection(
    @SerialName("dataset_version") val datasetVersion: String = "",
    /** The text of every sense tag the rows use, by label key (absent in projections before 2026-12). */
    val labels: Map<String, WidgetLabel> = emptyMap(),
    val rows: List<WidgetRow> = emptyList(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /**
         * Parses projection JSON; null when it is malformed (the widget then shows `Word unavailable`).
         * Each tagged row gets the labels of its own tags, so a picked row stands alone (and caches whole).
         */
        fun parse(text: String): WidgetProjection? = runCatching {
            val parsed = json.decodeFromString<WidgetProjection>(text)
            if (parsed.labels.isEmpty()) parsed else parsed.copy(rows = parsed.rows.map { row ->
                if (row.tags.isEmpty()) row else row.copy(labels = parsed.labels.filterKeys { key -> row.tags.any { key in it } })
            })
        }.getOrNull()

        fun assetName(mode: DictMode): String = "${mode.datasetName}-widget.json"
    }
}

@Serializable
data class WidgetRow(
    val id: Int,
    /** Natural key (DATA-014) — what the widget's deep link carries (SET-064). */
    val key: String = "",
    val levels: List<Int> = emptyList(),
    val simp: String = "",
    val trad: String = "",
    /** Display reading: marked Pinyin (`péng you`) or Jyutping (`pang4 jau5`); empty when none. */
    val reading: String = "",
    /** The definition, one text per sense (a sense may itself hold `;`-separated glosses). */
    val senses: List<String> = emptyList(),
    /** The definition as one string, in projections built before senses were kept apart. */
    @SerialName("gloss") val legacyGloss: String = "",
    /** Per sense, parallel to [senses]: its tags' label keys (ENT-058); empty when no sense is tagged. */
    val tags: List<List<String>> = emptyList(),
    /** The text of this row's tags, filled from the projection's `labels` by [WidgetProjection.parse]. */
    val labels: Map<String, WidgetLabel> = emptyMap(),
) {
    /** The whole definition on one line. */
    val gloss: String get() = if (senses.isEmpty()) legacyGloss else senses.joinToString("; ")
}

/** A sense tag's text in the three interface languages (a row of `contract/labels.json`). */
@Serializable
data class WidgetLabel(
    val en: String = "",
    @SerialName("zh_hans") val zhHans: String = "",
    @SerialName("zh_hant") val zhHant: String = "",
) {
    fun text(lang: UiLang): String = when (lang) {
        UiLang.EN -> en
        UiLang.ZH_HANS -> zhHans.ifEmpty { en }
        UiLang.ZH_HANT -> zhHant.ifEmpty { zhHans.ifEmpty { en } }
    }
}

object WidgetPick {
    const val ALL_LEVELS: Int = DailyPick.ALL_LEVELS

    fun contains(mask: Int, level: Int): Boolean = level in 1..7 && mask and (1 shl (level - 1)) != 0

    fun toggle(mask: Int, level: Int): Int = if (level in 1..7) mask xor (1 shl (level - 1)) else mask

    /**
     * SET-063: rows in the selected levels, de-duplicated by entry id, sorted by entry id, dealt
     * by the shared [DailyPick] for time slot [slot] of [intervalHours] (the epoch day for a daily
     * widget), read at the widget's [variant] (SET-063). Null when the mask is empty or no row
     * matches (SET-061, SET-082).
     */
    fun pick(rows: List<WidgetRow>, levelMask: Int, slot: Long, intervalHours: Int = DailyPick.DAY_HOURS, variant: Int = 0): WidgetRow? {
        val mask = levelMask and ALL_LEVELS
        if (mask == 0) return null
        val candidates = rows.asSequence()
            .filter { row -> row.levels.any { contains(mask, it) } }
            .distinctBy { it.id }
            .sortedBy { it.id }
            .toList()
        val index = DailyPick.index(slot, mask, candidates.size, intervalHours, variant)
        return candidates.getOrNull(index)
    }

    /** The entry route the widget opens (SET-064): natural key, in the widget's dictionary mode. */
    fun url(mode: DictMode, row: WidgetRow): String = Routes.url(Route.Word(mode, row.key))
}

/**
 * SET-062: a row's definition as separate meanings, for the widget's numbered list. The projection
 * joins meanings with `; `; a `;` inside brackets belongs to its meaning and does not split it.
 */
object WidgetMeanings {
    /**
     * The meanings the widget numbers: a row's senses when it has two or more; a single sense is
     * split into its `;`-separated glosses instead.
     */
    fun of(row: WidgetRow): List<String> = if (row.senses.size >= 2) row.senses else split(row.gloss)

    /** A numbered meaning and the text of its sense tags, in the order they lead it. */
    data class Meaning(val text: String, val tags: List<String> = emptyList())

    /**
     * [of] with each meaning's sense tags (ENT-058) in [lang]: a sense's own tags; a single sense
     * split into glosses carries its tags on the first. A key without a label shows verbatim.
     */
    fun tagged(row: WidgetRow, lang: UiLang): List<Meaning> {
        val texts = of(row)
        fun labelled(i: Int) = row.tags.getOrNull(i).orEmpty().map { row.labels[it]?.text(lang)?.ifEmpty { null } ?: it }
        return if (row.senses.size >= 2) {
            texts.mapIndexed { i, t -> Meaning(t, labelled(i)) }
        } else {
            texts.mapIndexed { i, t -> Meaning(t, if (i == 0) labelled(0) else emptyList()) }
        }
    }

    fun split(gloss: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        var depth = 0
        for (c in gloss) {
            when {
                c == '(' || c == '[' -> { depth++; current.append(c) }
                (c == ')' || c == ']') && depth > 0 -> { depth--; current.append(c) }
                c == ';' && depth == 0 -> { current.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add); current.clear() }
                else -> current.append(c)
            }
        }
        current.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add)
        return out
    }
}

/**
 * Tones and audio keys derived from a projection row's display reading, so the widget can colour
 * tones and play the installed recording without the database (SET-062, SET-065).
 */
object WidgetReading {
    data class Syllable(val text: String, val tone: Int, val audioKey: String)

    private const val MARKED = "āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜ"
    private const val BASES = "aeiouü"

    fun syllables(mode: DictMode, reading: String): List<Syllable> =
        reading.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { if (mode == DictMode.MANDARIN) pinyin(it) else jyutping(it) }

    private fun pinyin(marked: String): Syllable {
        var tone = 5
        val base = StringBuilder()
        for (c in marked.lowercase()) {
            val i = MARKED.indexOf(c)
            when {
                i >= 0 -> { tone = i % 4 + 1; base.append(BASES[i / 4]) }
                c == 'ń' -> { tone = 2; base.append('n') }
                c == 'ň' -> { tone = 3; base.append('n') }
                c == 'ǹ' -> { tone = 4; base.append('n') }
                c == 'ḿ' -> { tone = 2; base.append('m') }
                c in 'a'..'z' || c == 'ü' -> base.append(c)
            }
        }
        // Audio keys write ü (and u:) as v (contract/SCHEMA.md, packs/audio).
        return Syllable(marked, tone, base.toString().replace('ü', 'v') + tone)
    }

    private fun jyutping(syllable: String): Syllable {
        val lower = syllable.lowercase()
        val tone = lower.lastOrNull()?.takeIf { it in '1'..'6' }?.let { it - '0' } ?: 0
        return Syllable(syllable, tone, lower.filter { it in 'a'..'z' || it in '0'..'9' })
    }

    /** Candidate clips in play order: the whole-word recording (Mandarin), else one clip per syllable. */
    fun clipCandidates(mode: DictMode, reading: String): List<List<String>> {
        val keys = syllables(mode, reading).map { it.audioKey }
        if (keys.isEmpty()) return emptyList()
        return if (mode == DictMode.MANDARIN) {
            listOf(listOf("cmn-word/" + keys.joinToString("_")), keys.map { "cmn-syl/$it" })
        } else {
            listOf(keys.map { "yue-syl/$it" })
        }
    }
}
