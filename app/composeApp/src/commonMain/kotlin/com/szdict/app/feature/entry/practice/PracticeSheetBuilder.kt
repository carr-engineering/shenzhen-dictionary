package com.szdict.app.feature.entry.practice

import com.szdict.core.api.Dictionary
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.EntryDetail
import com.szdict.core.api.Reading
import com.szdict.core.api.Routes
import com.szdict.core.api.Script
import engineering.carr.hanzianimator.core.StrokeOrder
import kotlin.coroutines.cancellation.CancellationException

/**
 * MED-092: the sheet of the open entry, read from the on-device dictionary and stroke data as the
 * word page service reads its own (practice_sheet.py's build_sheet): the word's senses, HSK level
 * and parts of speech; per character its reading (the character's own one where the word has a
 * neutral tone), the first four senses of its own entry and its strokes. Null when no character
 * of the word has strokes.
 */
internal suspend fun buildPracticeSheet(detail: EntryDetail, orders: Map<String, StrokeOrder>, dictionary: Dictionary, url: String): PracticeSheet? {
    val card = detail.card
    val word = card.headword
    val chars = codePointStrings(word)
    val mandarin = detail.mode == DictMode.MANDARIN
    val syllables = sheetSyllables(card.reading, mandarin)
    val senses = card.definitions.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val badge = detail.hskBadges.minByOrNull { it.level }
    val canonical = card.reading.canonical.split(' ', '\t').filter { it.isNotBlank() }
    // One syllable per character when they line up (not for 儿化 or letters).
    val perChar = syllables.size == chars.size && canonical.size == chars.size
    val out = mutableListOf<SheetChar>()
    val seen = HashSet<String>()
    chars.forEachIndexed { i, ch ->
        if (ch in seen || !isHanCodePoint(codePoints(ch)[0])) return@forEachIndexed
        val order = orders[ch]?.takeIf { it.strokeCount > 0 } ?: return@forEachIndexed
        seen += ch
        var syl = if (perChar) syllables[i] else null
        val neutral = syl != null && mandarin && syl.second == 5
        var own: EntryCard? = null
        if (syl != null && !neutral) own = quietly { entryFor(dictionary, ch, detail.script, Routes.readingSlug(canonical[i])) }
        if (own == null) own = quietly { characterEntry(dictionary, ch, detail.script) }
        if (syl == null || neutral) syl = own?.let { sheetSyllables(it.reading, mandarin).firstOrNull() } ?: syl ?: ("" to 0)
        val gloss = own?.definitions.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.take(4).joinToString("; ")
        out += SheetChar(ch, order, syl.first, syl.second, gloss)
    }
    if (out.isEmpty()) return null
    return PracticeSheet(
        mandarin = mandarin,
        word = word,
        syllables = syllables,
        senses = senses,
        level = badge?.level,
        pos = badge?.partOfSpeechLabels.orEmpty().map { it.en },
        url = url,
        chars = out,
        glyphs = orders,
    )
}

/** Display syllables with their tones; Mandarin's unmarked and neutral tones are both 5. */
internal fun sheetSyllables(reading: Reading, mandarin: Boolean): List<Pair<String, Int>> {
    val canonical = reading.canonical.split(' ', '\t').filter { it.isNotBlank() }
    var display = reading.display.split(' ', '\t').filter { it.isNotBlank() }
    if (display.size != canonical.size) display = canonical
    return display.zip(canonical) { d, c ->
        val tone = c.lastOrNull()?.digitToIntOrNull() ?: 0
        d to if (mandarin && (tone == 0 || tone == 5)) 5 else tone
    }
}

private suspend fun entryFor(dictionary: Dictionary, ch: String, script: Script, slug: String): EntryCard? {
    val id = dictionary.idsForWord(ch, script, slug).firstOrNull() ?: return null
    return dictionary.entryCards(listOf(id), script).firstOrNull()
}

/** The character's first entry, as a search for it lists them. */
private suspend fun characterEntry(dictionary: Dictionary, ch: String, script: Script): EntryCard? =
    dictionary.search(ch, script).chinese.sections.asSequence()
        .flatMap { section -> section.groups.asSequence().flatMap { it.cards.asSequence() } + section.cards.asSequence() }
        .firstOrNull { it.headword == ch }

private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    null
}
