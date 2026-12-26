package com.szdict.app.feature.books

import kotlin.math.abs

/**
 * Gives a learner time between the phrases of a sentence (MED-102). The voice says the sentence in one go, so its
 * melody stays whole; the pause is put in afterwards, at the quietest point behind a comma or a semicolon, and left out
 * where the voice runs on without one: the times of the words are not exact, and a cut syllable sounds broken. Works on
 * the speech while it is made: [emit] gets the samples to play and [word] the times of each word in them.
 */
class PhrasePauses(private val rate: Int, private val emit: (FloatArray) -> Unit, private val word: (Double, Double) -> Unit) {
    private val chunks = ArrayDeque<FloatArray>()
    /** Samples received and samples passed on, counted in the voice's own time. */
    private var received = 0L
    private var passed = 0L
    /** Frames of silence put in so far. */
    private var added = 0L
    private var lastEnd = 0L
    private var lastPause = 0L
    private var pending = 0
    /** Energy of the loudest hundredth of a second so far. */
    private var loudest = 0.0

    private class Word(val text: String, val start: Double, val end: Double)
    private val words = ArrayDeque<Word>()
    private var finished = false

    fun audio(samples: FloatArray) {
        if (samples.isEmpty()) return
        chunks.addLast(samples)
        received += samples.size
        val window = rate / 100
        for (from in 0..samples.size - window step window) {
            var sum = 0.0
            for (i in from until from + window) sum += samples[i] * samples[i]
            if (sum > loudest) loudest = sum
        }
        drain()
    }

    /** Word [text], as the voice names it: with the sign that follows it. Often known before it can be heard. */
    fun word(text: String, start: Double, end: Double) {
        words.addLast(Word(text, start, end))
        drain()
    }

    fun finish() {
        finished = true
        drain()
        pass(received)
    }

    /** Passes on what is certain. A pause waits for the sound on both sides of it, or it would tear a word apart. */
    private fun drain() {
        val margin = rate * MARGIN / 1000
        while (true) {
            val next = words.firstOrNull() ?: break
            val from = (next.start * rate).toLong()
            if (pending > 0) {
                if (received < from + margin && !finished) break
                val gap = quietest(maxOf(passed, lastEnd - margin), minOf(received, from + margin))
                if (gap != null) {
                    fade(gap)
                    pass(gap)
                    emit(FloatArray(pending))
                    added += pending
                    lastPause = gap
                }
                pending = 0
            }
            words.removeFirst()
            word(next.start + added.toDouble() / rate, next.end + added.toDouble() / rate)
            lastEnd = (next.end * rate).toLong()
            val sign = next.text.trimEnd('"', '”', '’', '」', '』', ')', '）').lastOrNull()
            pending = when {
                sign == null -> 0
                sign in ";:；：—" -> LONG * rate / 1000
                // Short phrases stay together, or the voice would stop at every second word.
                sign in ",，" && lastEnd - lastPause >= SHORTEST * rate / 1000 -> SHORT * rate / 1000
                else -> 0
            }
        }
        // What follows the last known word may turn out to be behind a comma: it waits for the next word.
        pass(if (pending > 0) lastEnd - margin else lastEnd)
    }

    private fun pass(until: Long) {
        while (passed < minOf(until, received)) {
            val chunk = chunks.removeFirst()
            val n = minOf(chunk.size.toLong(), minOf(until, received) - passed).toInt()
            if (n < chunk.size) {
                chunks.addFirst(chunk.copyOfRange(n, chunk.size))
                emit(chunk.copyOfRange(0, n))
            } else emit(chunk)
            passed += n
        }
    }

    /** Lets the sound end and begin softly around [gap]: five milliseconds on each side. */
    private fun fade(gap: Long) {
        val length = rate / 200
        var at = passed
        for (chunk in chunks) {
            if (at > gap + length) break
            for (i in maxOf(0L, gap - length - at).toInt() until chunk.size) {
                val away = abs(at + i - gap)
                if (at + i > gap + length) break
                chunk[i] *= (away.toFloat() / length).coerceAtMost(1f)
            }
            at += chunk.size
        }
    }

    /** The middle of the quietest [REST] between [from] and [to]; null when the voice does not rest there. */
    private fun quietest(from: Long, to: Long): Long? {
        val window = rate * REST / 1000
        if (to - from <= window) return null
        val part = FloatArray((to - from).toInt())
        var at = passed
        for (chunk in chunks) {
            for (i in chunk.indices) { val p = at + i - from; if (p in part.indices) part[p.toInt()] = chunk[i] }
            at += chunk.size
            if (at >= to) break
        }
        var sum = 0.0
        for (i in 0 until window) sum += part[i] * part[i]
        var best = sum
        var where = 0
        for (i in window until part.size) {
            sum += part[i] * part[i] - part[i - window] * part[i - window]
            if (sum < best) { best = sum; where = i - window + 1 }
        }
        return if (best > loudest * QUIET * REST / 10) null else from + where + window / 2
    }

    companion object {
        /** Milliseconds of the voice's own time; the slower reading stretches them too. */
        const val SHORT = 130
        const val LONG = 220
        const val SENTENCE = 320
        const val PARAGRAPH = 550
        const val SHORTEST = 1_000
        /** A shorter silence belongs to a consonant. */
        private const val REST = 40
        /** How far beside the times of the words the rest may lie. */
        private const val MARGIN = 60
        /** 26 dB below the loudest sound: a breath, not a syllable. */
        private const val QUIET = 0.0025
    }
}
