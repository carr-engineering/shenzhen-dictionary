package com.szdict.app.feature.pronunciation

import com.szdict.recognition.pronunciation.PartVerdict
import com.szdict.recognition.pronunciation.PronunciationResult
import com.szdict.recognition.pronunciation.SoundPart
import com.szdict.recognition.pronunciation.SoundState
import com.szdict.recognition.pronunciation.Syllables
import kotlin.math.roundToInt

/**
 * How practice went (SET-046), kept as text in the settings: for each syllable (`qi1:g`) the last verdict, and for each sound
 * (`iq`, `fv`, `t3`) how doubtful it was the last few times, newest last, as in `iq:0172`: 5 is the limit in `model.txt`. No
 * recording and no text is kept.
 */
class PracticeProgress private constructor(private val marks: Map<String, String>) {
    /** The last verdict on [syllable] with its tone; null if it was never practised. */
    fun syllable(syllable: String): SoundState? = marks[syllable]?.lastOrNull()?.let(::state)

    /** The worst of the last verdicts on the tones of a syllable of the chart. */
    fun cell(syllable: String): SoundState? = (1..5).mapNotNull { syllable("$syllable$it") }.maxOrNull()

    /**
     * The sounds to keep working on, at most [count]: names of [Syllables] and tones, in the order of trouble. Here a doubtful sound
     * counts although it got no remark (VOICE-104): once it says nothing, several times it is a habit.
     */
    fun weakest(count: Int = 3): List<Pair<SoundPart, String>> = marks.entries
        .filter { it.key[0] in KINDS && !it.key.last().isDigit() || it.key.length == 2 && it.key[0] == 't' && it.key[1].isDigit() }
        .map { (key, m) -> key to m.filter(Char::isDigit).map { it - '0' } }
        .filter { (_, m) -> m.size >= HEARINGS && m.average() >= HABIT }
        .sortedByDescending { (_, m) -> m.average() }
        .take(count).map { (key, _) -> KINDS.getValue(key[0]) to key.drop(1) }

    val isEmpty: Boolean get() = marks.isEmpty()

    fun with(result: PronunciationResult): PracticeProgress {
        val next = LinkedHashMap(marks)
        fun note(key: String, part: PartVerdict) {
            val old = next.remove(key).orEmpty().filter(Char::isDigit)   // earlier versions kept letters
            next[key] = (old + (part.weight * LIMIT).roundToInt().coerceIn(0, 9)).takeLast(SOUND_HISTORY)
        }
        for (s in result.syllables) {
            if (s.missing) continue
            val sounds = Syllables.split(s.reading) ?: continue
            if (!sounds.er) next[s.reading] = when (s.state) { SoundState.RIGHT -> "g"; SoundState.BETTER -> "b"; else -> "w" }
            // How light a little word was is no mistake, so it is no habit either.
            if (!s.heavy) note("t${sounds.tone}", s.tone)
            s.initial?.let { note("i${sounds.initialName}", it) }
            note("f${sounds.finalName}", s.final)
        }
        return PracticeProgress(next)
    }

    fun encode(): String = marks.entries.joinToString(" ") { it.key + ":" + it.value }

    /** `u`: "not clear" in earlier versions, which was no mistake nine times out of ten. */
    private fun state(letter: Char) = when (letter) { 'w' -> SoundState.WRONG; 'b' -> SoundState.BETTER; else -> SoundState.RIGHT }

    companion object {
        private const val SOUND_HISTORY = 8
        /** The digit of a weight of 1. */
        private const val LIMIT = 5
        // On recordings of natives and of learners without the habit this names a sound in at most 2 cases of 100.
        private const val HEARINGS = 3
        private const val HABIT = 2.0
        private val KINDS = mapOf('i' to SoundPart.INITIAL, 'f' to SoundPart.FINAL, 't' to SoundPart.TONE)

        fun decode(text: String): PracticeProgress = PracticeProgress(
            text.split(' ').mapNotNull { entry -> entry.split(':').takeIf { it.size == 2 && it[1].isNotEmpty() }?.let { it[0] to it[1] } }.toMap(LinkedHashMap()),
        )
    }
}
