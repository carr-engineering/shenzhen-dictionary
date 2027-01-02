package com.szdict.app.feature.pronunciation

import com.szdict.app.AppSession
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.Romanisation
import com.szdict.recognition.pronunciation.Syllables

/**
 * A character of a text to say, or two for a word with 儿 (`玩儿`), with the syllables that count as right, the usual one
 * first. No syllables: shown, but not said.
 */
data class SpokenPiece(val text: String, val readings: List<String>)

/** A text to read aloud. [written]: its syllables as a dictionary writes them, `ni3 hao3`, by which its recording is named; empty for a sentence. */
class PracticeText(val text: String, val pieces: List<SpokenPiece>, val written: List<String> = emptyList()) {
    /** Only what is said. */
    val spoken: List<SpokenPiece> = pieces.filter { it.readings.isNotEmpty() }

    override fun equals(other: Any?) = other is PracticeText && other.text == text && other.pieces == pieces
    override fun hashCode() = text.hashCode()
}

/** The tone of `qi1`. */
internal val String.toneNumber: Int get() = last() - '0'
internal val String.toneless: String get() = dropLast(1)

/** `lv4` → `lǜ`. */
internal fun marked(syllable: String): String = Romanisation.pinyinSyllableToMarked(syllable)

/** A word whose written pinyin is known. */
internal fun PronunciationData.practiceText(word: String, pinyin: List<String>): PracticeText {
    val characters = word.map { it.toString() }
    if (characters.size != pinyin.size) return PracticeText(word, listOf(SpokenPiece(word, emptyList())))
    return spokenText(word, characters, pinyin, listOf(word.indices)).let { PracticeText(word, it.pieces, pinyin) }
}

/** A sentence, read as the reading pages read it. */
internal suspend fun AppSession.practiceText(text: String): PracticeText {
    val data = PronunciationData.load()
    return data.practiceText(dictionary(DictMode.MANDARIN).analyse(text))
}

internal fun PronunciationData.practiceText(passage: AnalysedPassage): PracticeText {
    val characters = ArrayList<String>()
    val written = ArrayList<String?>()
    val words = ArrayList<IntRange>()
    // Punctuation lies between the segments: it is shown, and a pause there keeps third tones apart.
    fun between(from: Int, to: Int) {
        for (c in passage.text.substring(from, to).splitCharacters()) if (c.isNotBlank()) { characters += c; written += null }
    }
    var end = 0
    for (segment in passage.segments) {
        if (segment.start > end) between(end, segment.start)
        end = segment.end
        val piece = passage.text.substring(segment.start, segment.end)
        val points = piece.splitCharacters()
        val known = segment.matched && segment.toneColourable && segment.reading.syllables.size == points.size
        val first = characters.size
        points.forEachIndexed { i, c ->
            characters += c
            written += if (known) numbered(segment.reading.syllables[i], segment.reading.tones[i]) else null
        }
        words += first until characters.size
    }
    if (end < passage.text.length) between(end, passage.text.length)
    return spokenText(passage.text, characters, written, words)
}

private fun numbered(syllable: String, tone: Int): String? =
    if (tone !in 1..5) null else (syllable.lowercase().replace('ü', 'v') + tone).takeIf { it.startsWith("r") && it.length == 2 || Syllables.split(it) != null }

private fun String.splitCharacters(): List<String> = buildList {
    var i = 0
    while (i < length) {
        val n = if (this@splitCharacters[i].isHighSurrogate() && i + 1 < length) 2 else 1
        add(substring(i, i + n))
        i += n
    }
}

/** Joins the 儿 of `wan2 r5` to its syllable, applies [spokenReadings] and gives each piece its syllables. */
private fun PronunciationData.spokenText(text: String, characters: List<String>, written: List<String?>, words: List<IntRange>): PracticeText {
    val readings = spokenReadings(speech, characters, written, words)
    val pieces = ArrayList<SpokenPiece>()
    characters.forEachIndexed { i, c ->
        val before = pieces.lastOrNull()
        if (written[i]?.toneless == "r") {
            if (before != null && before.readings.isNotEmpty()) pieces[pieces.lastIndex] = SpokenPiece(before.text + c, before.readings.map { it.toneless + "r" + it.last() })
            else pieces += SpokenPiece(c, emptyList())
        } else pieces += SpokenPiece(c, readings[i])
    }
    return PracticeText(text, pieces)
}

/**
 * The accepted syllables of each character as it is spoken, the usual one first (VOICE-102). [written] is the pinyin of the
 * dictionary; it changes in speech: 你好 is said ní hǎo, 不对 bú duì, 一样 yí yàng, 妈妈 with a light second syllable.
 */
internal fun spokenReadings(rules: SpeechRules, characters: List<String>, written: List<String?>, words: List<IntRange>): List<List<String>> {
    val n = characters.size
    val tone = IntArray(n + 1) { written.getOrNull(it)?.toneNumber ?: 0 }
    for (i in 1 until n) if (characters[i] == characters[i - 1] && characters[i] in rules.doubled) tone[i] = 5
    val usual = tone.copyOf()
    val also = Array(n) { sortedSet() }
    for (i in 0 until n) {
        val next = tone[i + 1]
        if (characters[i] == "不" && tone[i] == 4 && next == 4) usual[i] = 2
        else if (characters[i] == "一" && written[i]?.toneless == "yi" && next > 0) {
            val after = characters.getOrNull(i + 1)
            val counting = i > 0 && characters[i - 1] in rules.ordinal || after != null && after in rules.ordinal && after !in "年月号號"
            if (counting) { usual[i] = 1; also[i] += if (next == 4) 2 else 4 } else { usual[i] = if (next >= 4) 2 else 4; also[i] += 1 }
        }
    }
    // Of several third tones in a row only the last one is low. The others may stay low where the speaker pauses.
    var i = 0
    while (i < n) {
        var j = i
        while (tone[i] == 3 && tone[j + 1] == 3) j++
        for (k in i until j) { usual[k] = 2; also[k] += 3 }
        i = j + 1
    }
    val out = List(n) { at ->
        val own = written[at] ?: return@List mutableListOf()
        val body = own.toneless
        val all = mutableListOf(body + usual[at])
        also[at].forEach { if (body + it !in all) all += body + it }
        // A light syllable said in full is not wrong, except in the little words that are always light.
        if (tone[at] == 5) (if (own.toneNumber != 5) own else rules.full[characters[at] + body]?.let { body + it })?.let { if (it !in all) all += it }
        rules.either[characters[at]].orEmpty().forEach { if (it !in all) all += it }
        all
    }
    for (word in words) if (word.last - word.first == 1 && characters[word.first] + characters[word.last] in rules.light) {
        out[word.last].firstOrNull()?.let { val weak = it.toneless + "5"; if (weak !in out[word.last]) out[word.last] += weak }
    }
    return out
}

/**
 * How a native speaker says each syllable of [text]: the pitch of its recording, or else what is usual for its tone between these
 * neighbours (VOICE-107).
 */
internal fun PronunciationData.nativeLines(text: PracticeText): List<FloatArray> {
    val said = text.spoken
    val recorded = recording(text)?.let(::wordLines)?.takeIf { it.size == said.size }
    // Whether the voice goes on from the syllable before: a comma keeps them apart.
    val joined = BooleanArray(said.size)
    var n = 0
    text.pieces.forEachIndexed { i, piece -> if (piece.readings.isNotEmpty()) { joined[n] = n > 0 && text.pieces[i - 1].readings.isNotEmpty(); n++ } }
    val tones = said.map { it.readings.first().toneNumber }
    return tones.indices.map { i ->
        recorded?.get(i)?.levels?.let { return@map it }
        val after = if (i + 1 < tones.size && joined[i + 1]) pairLines(tones[i], tones[i + 1])?.get(0) else null
        val before = if (joined[i]) pairLines(tones[i - 1], tones[i])?.get(1) else null
        if (before != null && after != null) FloatArray(before.size) { before[it] + (after[it] - before[it]) * it / (before.size - 1) }
        else before ?: after ?: toneLine(tones[i])
    }
}

/** The name of the recording of a word, `ni3_hao3`, if its pitch and times are known. */
internal fun PronunciationData.recording(text: PracticeText): String? =
    listOf(text.written, text.spoken.map { it.readings.first() }).filter { it.size > 1 }.map { it.joinToString("_") }.firstOrNull { wordLines(it) != null }

private fun sortedSet() = ArrayList<Int>()
private operator fun ArrayList<Int>.plusAssign(tone: Int) { if (tone !in this) add(tone) }
