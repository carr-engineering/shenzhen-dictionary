package com.szdict.recognition.pronunciation

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A recording of someone who reads a known text aloud (VOICE-101): it ends after a moment of quiet if the whole text
 * was read, else after a longer one. The samples are kept in memory only.
 */
class PracticeRecording(characters: Int) {
    enum class Next { GO_ON, ASK, STOP }
    enum class Problem { NOTHING_HEARD, TOO_LOUD, NOISY }

    private val most = ((min(45, 8 + characters)) * RATE)
    private var all = FloatArray(RATE * 8)
    private var size = 0
    private var rms = DoubleArray(512)
    private var steps = 0
    private var asked = -1
    private val speech = Speech()

    /** How loud it is now, 0 to 1. */
    var level = 0f
        private set

    /** Takes in [frame] and says whether to go on, to ask if the text was read to its end, or to stop. */
    fun add(frame: FloatArray): Next {
        if (size + frame.size > all.size) all = all.copyOf(max(all.size * 2, size + frame.size))
        frame.copyInto(all, size)
        size += frame.size
        var next = Next.GO_ON
        while ((steps + 1) * STEP <= size) {
            var sum = 0.0
            for (i in steps * STEP until (steps + 1) * STEP) sum += all[i].toDouble() * all[i]
            if (steps == rms.size) rms = rms.copyOf(steps * 2)
            rms[steps++] = sqrt(sum / STEP) + 1e-6
            level = ((20 * log10(rms[steps - 1]) + 60) / 45).coerceIn(0.0, 1.0).toFloat()
            if (steps % 5 != 0) continue
            speech.find(rms, steps)
            val quiet = (steps - speech.last) * 0.02
            if (speech.seconds <= 0.25) {
                if (steps * 0.02 > NOTHING) next = Next.STOP
            } else if (quiet > LONG_QUIET) next = Next.STOP
            // Asks once in every pause.
            else if (quiet > QUIET && asked != speech.last) { asked = speech.last; if (next == Next.GO_ON) next = Next.ASK }
        }
        return if (size >= most) Next.STOP else next
    }

    /** From just before the first sound to just after the last. */
    fun cut(): FloatArray = all.copyOfRange(max(0, (speech.first - 15) * STEP), min(size, (speech.last + 16) * STEP))

    /** The recording at an even loudness, or null if nobody spoke; and what may be wrong with it. */
    fun finish(): Pair<FloatArray?, Problem?> {
        speech.find(rms, steps)
        if (speech.seconds <= 0.2) return null to Problem.NOTHING_HEARD
        val sound = cut()
        val top = sound.maxOf { if (it < 0) -it else it }
        val clipped = sound.count { it >= .998f || it <= -.998f }
        val gain = min(.885f / max(top, 1e-5f), 50f)
        for (i in sound.indices) sound[i] *= gain
        return sound to when {
            clipped > 40 -> Problem.TOO_LOUD
            speech.above < 5.6 -> Problem.NOISY
            else -> null
        }
    }

    /** Where the speech is: louder than halfway between the background and the loudest parts, both taken from the recording itself. */
    private class Speech {
        var seconds = 0.0
        var above = 0.0
        var first = 0
        var last = 0

        fun find(rms: DoubleArray, n: Int) {
            seconds = 0.0; first = 0; last = 0
            if (n < 10) return
            var floor = 1.0
            for (i in 0..n - 5 step 5) floor = min(floor, (i until i + 5).sumOf { rms[it] } / 5)
            val sorted = rms.copyOf(n).also { it.sort() }
            val loud = sorted[max(0, n - 1 - max(4, n / 20))]
            floor = max(floor, 3e-5)
            above = loud / floor
            if (above < 3.5 || loud < 6e-4) return   // steady sound, so nobody is speaking
            val line = min(sqrt(loud * floor), floor * 6)
            var count = 0
            for (i in 0 until n) if (rms[i] > line) { if (count++ == 0) first = i; last = i }
            seconds = count * 0.02
        }
    }

    companion object {
        const val RATE = 16_000
        private const val STEP = 320   // 20 ms
        private const val QUIET = 0.9
        private const val LONG_QUIET = 2.5
        private const val NOTHING = 6.0
    }
}
