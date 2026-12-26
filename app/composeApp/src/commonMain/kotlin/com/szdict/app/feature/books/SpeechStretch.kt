package com.szdict.app.feature.books

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Slows speech down or speeds it up at the same pitch (MED-103), the way Android's player does: whole periods of the
 * voice are repeated or left out, each joined to the next by a cross-fade (the Sonic method). iOS's own time stretch
 * works on the spectrum and scatters the pulses of a voice, which then sounds like a robot. Mono samples go in as they
 * are made; [source] tells which moment of the voice a moment of the output is.
 */
class SpeechStretch(rate: Int, speed: Float) {
    var speed: Float = speed.coerceIn(SLOWEST, FASTEST)
        set(value) { field = value.coerceIn(SLOWEST, FASTEST) }

    private val shortest = rate / HIGHEST_VOICE
    private val longest = rate / LOWEST_VOICE
    private val coarse = maxOf(1, rate / 4_000)
    private val rough = FloatArray(2 * (longest / coarse + 1))

    private var input = FloatArray(4 * longest)
    private var size = 0
    private var at = 0
    /** Samples to pass on unchanged before the next period is looked at; the rest of a rounding is carried on. */
    private var plain = 0
    private var carry = 0f
    private var lastPeriod = 0
    private var lastDifference = 0f

    private var output = FloatArray(0)
    private var ready = 0

    /** Samples of the voice taken in and samples of the output made, since the beginning. */
    private var taken = 0L
    var made = 0L
        private set
    /** Pairs of (output, voice) where both are known; between them the time runs evenly. */
    private val marks = ArrayDeque<LongArray>().apply { add(longArrayOf(0, 0)) }

    fun add(samples: FloatArray): FloatArray {
        if (size + samples.size > input.size) {
            input.copyInto(input, 0, at, size)
            size -= at
            at = 0
            if (size + samples.size > input.size) input = input.copyOf(maxOf(input.size * 2, size + samples.size))
        }
        samples.copyInto(input, size)
        size += samples.size
        while (at < size) {
            if (plain == 0 && abs(speed - 1f) < 0.01f) plain = size - at
            if (plain > 0) copy(minOf(plain, size - at))
            else if (size - at >= 2 * longest) { if (speed < 1f) repeatPeriod() else skipPeriod() }
            else break
        }
        return take()
    }

    /** The end of a sentence: what still waited for more, then [silence] samples of the voice's time without sound. */
    fun finish(silence: Int): FloatArray {
        copy(size - at)
        plain = 0
        carry = 0f
        lastPeriod = 0
        mark()
        val quiet = (silence / speed).roundToInt()
        room(quiet)
        output.fill(0f, ready, ready + quiet)
        ready += quiet
        made += quiet
        taken += silence
        return take()
    }

    /** The moment of the voice, in samples, that sample [out] of the output belongs to. */
    fun source(out: Long): Long {
        while (marks.size > 2 && marks[1][0] <= out) marks.removeFirst()
        val a = marks.first()
        val b = marks.getOrNull(1) ?: return a[1]
        if (out <= a[0]) return a[1]
        if (out >= b[0]) return b[1]
        return a[1] + (out - a[0]) * (b[1] - a[1]) / (b[0] - a[0])
    }

    private fun take(): FloatArray {
        mark()
        return output.copyOf(ready).also { ready = 0 }
    }

    private fun mark() {
        if (made > marks.last()[0]) marks.addLast(longArrayOf(made, taken))
    }

    private fun room(n: Int) {
        if (ready + n > output.size) output = output.copyOf(maxOf(output.size * 2, ready + n))
    }

    private fun copy(n: Int) {
        room(n)
        input.copyInto(output, ready, at, at + n)
        ready += n
        made += n
        plain = maxOf(0, plain - n)
        move(n)
    }

    private fun move(n: Int) { at += n; taken += n }

    private fun repeatPeriod() {
        val period = period()
        room(2 * period)
        input.copyInto(output, ready, at, at + period)
        ready += period
        blend(period, from = at + period, to = at)
        made += 2 * period
        move(period)
        unchanged(period * (2 * speed - 1) / (1 - speed))
    }

    private fun skipPeriod() {
        val period = period()
        room(period)
        blend(period, from = at, to = at + period)
        made += period
        move(2 * period)
        unchanged(period * (2 - speed) / (speed - 1))
    }

    private fun unchanged(samples: Float) {
        plain = (samples + carry).toInt().coerceAtLeast(0)
        carry += samples - plain
    }

    private fun blend(n: Int, from: Int, to: Int) {
        for (i in 0 until n) output[ready + i] = (input[from + i] * (n - i) + input[to + i] * i) / n
        ready += n
    }

    /** The length of one period of the voice from here: first roughly at 4 kHz, then exactly around that. */
    private fun period(): Int {
        val n = minOf(rough.size, 2 * longest / coarse)
        for (i in 0 until n) {
            var sum = 0f
            for (k in 0 until coarse) sum += input[at + i * coarse + k]
            rough[i] = sum
        }
        val guess = best(rough, 0, maxOf(1, shortest / coarse), minOf(n / 2, longest / coarse)).period * coarse
        val found = best(input, at, maxOf(shortest, guess - 2 * coarse), minOf(longest, guess + 2 * coarse))
        // Where the voice has no clear period, the one before still fits better.
        val keep = lastPeriod != 0 && found.least > 0f && found.most <= found.least * 3 && found.least * 2 > lastDifference * 3
        val period = if (keep) lastPeriod else found.period
        lastPeriod = found.period
        lastDifference = found.least
        return period
    }

    private class Found(val period: Int, val least: Float, val most: Float)

    private fun best(x: FloatArray, from: Int, low: Int, high: Int): Found {
        var period = low
        var least = Float.MAX_VALUE
        var most = 0f
        for (p in low..high) {
            var sum = 0f
            for (i in from until from + p) sum += abs(x[i] - x[i + p])
            val mean = sum / p
            if (mean < least) { least = mean; period = p }
            if (mean > most) most = mean
        }
        return Found(period, least, most)
    }

    private companion object {
        const val SLOWEST = 0.5f
        const val FASTEST = 2f
        /** Hz. */
        const val LOWEST_VOICE = 65
        const val HIGHEST_VOICE = 400
    }
}
