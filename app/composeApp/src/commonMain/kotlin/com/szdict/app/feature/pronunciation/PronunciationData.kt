package com.szdict.app.feature.pronunciation

import com.szdict.app.resources.Res
import com.szdict.core.api.Script
import com.szdict.core.api.UiLang
import com.szdict.recognition.pronunciation.Syllables
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** How a consonant is made (`mouth.mjs`): [shut] before the release, [go] while air rushes out; [air] is `puff` or `hiss`, squeezed [at] a place. */
@Serializable
data class ConsonantMotion(val shut: String? = null, val go: String? = null, val at: String? = null, val air: String? = null, val voice: Int = 0)

@Serializable
internal data class PoseData(val tongue: FloatArray, val under: FloatArray, val shape: FloatArray)

/** How to say the sounds, in one interface language. [like] has English sample words and only exists in English; `*` surrounds the letters that carry the sound. */
@Serializable
data class SoundTexts(
    val like: Map<String, String>,
    val how: Map<String, String>,
    val trap: Map<String, String>,
    val writtenU: String,
    /** Name, how, and what it is like (or nothing), for the tones 1 to 5. */
    val tones: List<List<String>>,
    /** `2>3`: said as the 3rd tone, wanted the 2nd. `5>` and `>5` for any other tone. */
    val toneTips: Map<String, String>,
    /** `q>ch`: said ch, wanted q. */
    val mixups: Map<String, String>,
) {
    fun toneTip(want: Int, heard: Int): String? = toneTips["$want>$heard"] ?: if (want == 5) toneTips["5>"] else if (heard == 5) toneTips[">5"] else null
}

/** What speech does to written pinyin ([spokenReadings]). [full]: the tone of `友you` where it is not light. */
@Serializable
class SpeechRules(val light: Set<String>, val either: Map<String, List<String>>, val doubled: String, val ordinal: String, val full: Map<String, Int>)

/** When things happen in a recorded syllable, in ms: its length, the first sound, the first voice (-1: none) and the end of the sound. */
class ClipTiming(val length: Int, val open: Int, val voice: Int, val end: Int)

/** A character of the syllable page. */
class SyllableCharacter(val simplified: String, val traditional: String, val meaning: String) {
    fun text(script: Script) = if (script == Script.TRADITIONAL) traditional else simplified
}

/** A common word to say syllable [index] in: a syllable alone is not judged fairly (VOICE-103). */
class PracticeWord(val simplified: String, val traditional: String, val pinyin: List<String>, val index: Int, val meaning: String, val recorded: Boolean) {
    fun text(script: Script) = if (script == Script.TRADITIONAL) traditional else simplified
}

/** The pitch of a recorded syllable, [from] and [till] in its ms: 16 levels, evenly spaced, from 1 (low) to 5. Null [levels]: no voice to be heard. */
class NativeLine(val from: Int, val till: Int, val levels: FloatArray?)

@Serializable
private class RawCurves(
    val syllables: Map<String, String>,
    val tones: Map<String, String>,
    val bands: Map<String, List<String>>,
    val pairs: Map<String, List<String>>,
    val words: Map<String, String>,
)

@Serializable
private class RawPronunciationData(
    val rows: List<String>,
    val groups: Map<String, List<String>>,
    val poses: Map<String, PoseData>,
    val initials: Map<String, ConsonantMotion>,
    val finals: Map<String, String>,
    val clips: Map<String, List<Int>>,
    val characters: Map<String, List<List<String>>>,
    val words: Map<String, JsonArray>,
    val texts: Map<String, SoundTexts>,
    val speech: SpeechRules,
    val sentences: List<List<String>>,
    val curves: RawCurves,
)

/**
 * Everything the pronunciation pages know, from `files/pronunciation.json`, which `tools/pronunciation-data.py` makes from
 * `design/pronunciation`. Syllables are keys such as `qi1` and `lv4`.
 */
class PronunciationData private constructor(raw: RawPronunciationData) {
    /** The consonants of the chart, top to bottom; "" is none. */
    val rows: List<String> = raw.rows
    /** The vowels of the chart, by the vowel they start with. */
    val groups: List<Pair<String, List<String>>> = raw.groups.toList()
    val poses: Map<String, Pose> = raw.poses.mapValues { (_, p) -> Pose(p.tongue, p.under, p.shape) }
    val consonants: Map<String, ConsonantMotion> = raw.initials
    /** The positions of each vowel, with their place in time from 0 to 1. */
    val vowels: Map<String, List<Pair<String, Float>>> = raw.finals.mapValues { (_, track) ->
        track.split(' ').map { step -> step.indexOfFirst { it == '.' || it == '0' || it == '1' }.let { step.take(it) to step.drop(it).toFloat() } }
    }
    val clips: Map<String, ClipTiming> = raw.clips.mapValues { (_, c) -> ClipTiming(c[0], c[1], c[2], c[3]) }
    val characters: Map<String, List<SyllableCharacter>> = raw.characters.mapValues { (_, list) -> list.map { SyllableCharacter(it[0], it[1], it[2]) } }
    private val rawWords = raw.words
    val speech: SpeechRules = raw.speech
    /** Simplified, traditional, English. */
    val sentences: List<List<String>> = raw.sentences
    private val texts = raw.texts
    private val syllables: Set<String> = clips.keys.mapTo(HashSet()) { it.dropLast(1) }

    fun texts(lang: UiLang): SoundTexts = texts.getValue(lang.tag)

    fun words(syllable: String): List<PracticeWord> = rawWords[syllable].orEmpty().map { entry ->
        val w = entry.jsonArray
        PracticeWord(
            w[0].jsonPrimitive.content, w[1].jsonPrimitive.content, w[2].jsonPrimitive.content.split(' '),
            w[3].jsonPrimitive.int, w[4].jsonPrimitive.content, w[5].jsonPrimitive.int == 1,
        )
    }

    // ---- how native speakers say the tones (VOICE-107): measured in the recordings, never drawn by rule

    private val curves = raw.curves
    private val toneLines = curves.tones.mapValues { levels(it.value)!! }
    private val pairLines = curves.pairs.mapValues { (_, two) -> two.map { levels(it)!! } }

    /** The pitch of the recording of [syllable]. */
    fun line(syllable: String): NativeLine? =
        curves.syllables[syllable]?.let(::nativeLine)?.let { if (it.levels != null) it else NativeLine(it.from, it.till, toneLine(syllable.toneNumber)) }

    /** The pitch and the times of each syllable in the recording of a word, `xing1_qi1`. */
    fun wordLines(clip: String): List<NativeLine>? = curves.words[clip]?.split(';')?.map(::nativeLine)

    /** What is usual for a tone said alone. */
    fun toneLine(tone: Int): FloatArray = toneLines.getValue("$tone")

    /** The band that seven of ten recordings of a tone stay in. */
    fun toneBand(tone: Int): Pair<FloatArray, FloatArray> = curves.bands.getValue("$tone").let { levels(it[0])!! to levels(it[1])!! }

    /** What is usual for two tones in one word. */
    fun pairLines(first: Int, second: Int): List<FloatArray>? = pairLines["$first $second"]

    /** The syllable of a cell of the chart, without its tone; null where Mandarin has none. */
    fun syllable(initial: String, final: String): String? {
        if (initial == "f" && final == "iao") return null
        if (final.startsWith("v") && initial !in listOf("", "j", "q", "x", "n", "l")) return null
        if (final.startsWith("u") && initial in listOf("j", "q", "x")) return null
        return Syllables.spell(initial, final).takeIf { it in syllables }
    }

    /** The tones [syllable] can be heard in; the neutral one only where it exists. */
    fun tones(syllable: String): List<Int> = (1..5).filter { "$syllable$it" in clips }

    /** All syllables in the order of the chart, for the arrows of the syllable page. */
    val order: List<String> = rows.flatMap { row -> groups.flatMap { it.second }.mapNotNull { syllable(row, it) } }.distinct()

    companion object {
        private const val LEVELS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

        /** 0.4 to 5.6 in 64 steps, a character each. */
        private fun levels(packed: String): FloatArray? = if (packed.isEmpty()) null else FloatArray(packed.length) { .4f + LEVELS.indexOf(packed[it]) * 5.2f / 63 }
        private fun nativeLine(packed: String): NativeLine = packed.split(',').let { NativeLine(it[0].toInt(), it[1].toInt(), levels(it[2])) }

        private val lock = Mutex()
        /** Null until [load] was called once. */
        var loaded: PronunciationData? = null
            private set

        suspend fun load(): PronunciationData = loaded ?: lock.withLock {
            loaded ?: withContext(Dispatchers.Default) { parse(Res.readBytes("files/pronunciation.json").decodeToString()) }.also { loaded = it }
        }

        fun parse(text: String) = PronunciationData(Json.decodeFromString<RawPronunciationData>(text))
    }
}
