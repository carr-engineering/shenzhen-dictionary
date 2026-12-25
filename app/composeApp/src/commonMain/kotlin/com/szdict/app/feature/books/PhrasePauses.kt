package com.szdict.app.feature.books

/**
 * Gives a learner time between the phrases of a sentence (MED-102). The voice says the sentence in one go, so its
 * melody stays whole; the pause is put in afterwards, at the quietest point behind a comma or a semicolon. Works on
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

    fun audio(samples: FloatArray) {
        if (samples.isEmpty()) return
        chunks.addLast(samples)
        received += samples.size
        // What follows the last known word may turn out to be behind a comma: it waits for the next word.
        pass(lastEnd)
    }

    /** Word [text], as the voice names it: with the sign that follows it. */
    fun word(text: String, start: Double, end: Double) {
        val from = (start * rate).toLong()
        if (pending > 0) {
            val gap = quietest(maxOf(passed, lastEnd - rate / 25), minOf(received, from + rate / 25))
            pass(gap)
            emit(FloatArray(pending))
            added += pending
            lastPause = gap
            pending = 0
        }
        word(start + added.toDouble() / rate, end + added.toDouble() / rate)
        lastEnd = (end * rate).toLong()
        val sign = text.trimEnd('"', '”', '’', '」', '』', ')', '）').lastOrNull()
        pending = when {
            sign == null -> 0
            sign in ";:；：—" -> LONG * rate / 1000
            // Short phrases stay together, or the voice would stop at every second word.
            sign in ",，" && lastEnd - lastPause >= SHORTEST * rate / 1000 -> SHORT * rate / 1000
            else -> 0
        }
        if (pending == 0) pass(lastEnd)
    }

    fun finish() = pass(received)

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

    /** The middle of the quietest hundredth of a second between [from] and [to]. */
    private fun quietest(from: Long, to: Long): Long {
        val window = rate / 100
        if (to - from <= window) return from.coerceIn(passed, received)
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
        return from + where + window / 2
    }

    companion object {
        /** Milliseconds of the voice's own time; the slower reading stretches them too. */
        const val SHORT = 130
        const val LONG = 220
        const val SENTENCE = 320
        const val PARAGRAPH = 550
        const val SHORTEST = 1_000
    }
}
