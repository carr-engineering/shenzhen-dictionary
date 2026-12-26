package com.szdict.app.feature.books

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpeechStretchTest {
    private val rate = 24_000

    /** Like a voice: a sharp pulse [pitch] times a second that rings on. */
    private fun voice(seconds: Double, pitch: Int = 150) = FloatArray((seconds * rate).toInt()) {
        val t = (it % (rate / pitch)).toDouble() / rate
        (exp(-t * 900) * sin(2 * PI * 900 * t)).toFloat()
    }

    private fun run(x: FloatArray, speed: Float, chunk: Int = 480): Pair<SpeechStretch, FloatArray> {
        val s = SpeechStretch(rate, speed)
        val parts = (x.indices step chunk).map { s.add(x.copyOfRange(it, minOf(it + chunk, x.size))) } + s.finish(0)
        return s to parts.fold(FloatArray(0)) { a, b -> a + b }
    }

    /** Fourth moment: high for pulses, 3 for noise. */
    private fun sharpness(x: FloatArray): Double {
        val square = x.sumOf { (it * it).toDouble() } / x.size
        return x.sumOf { (it * it).toDouble() * it * it } / x.size / (square * square)
    }

    @Test
    fun lengthFollowsTheSpeed() {
        val x = voice(4.0)
        for (speed in listOf(0.525f, 0.7f, 0.875f, 1f, 1.225f)) {
            val out = run(x, speed).second.size
            assertTrue(abs(out - x.size / speed) < rate / 20, "speed $speed: $out for ${x.size}")
        }
    }

    @Test
    fun pitchAndPulsesStay() {
        val x = voice(4.0)
        val out = run(x, 0.7f).second
        assertTrue(sharpness(out) > 0.95 * sharpness(x), "${sharpness(out)} of ${sharpness(x)}")
        val period = rate / 150
        val pulses = (0 until out.size - 1).filter { out[it] == 0f && out[it + 1] > 0.15f }
        val steady = pulses.zipWithNext { a, b -> b - a }.count { abs(it - period) <= 2 }
        assertTrue(steady > 0.95 * pulses.size && pulses.size > 700, "$steady of ${pulses.size}")
    }

    @Test
    fun theSizeOfTheChunksDoesNotMatter() {
        val x = voice(1.0, 210)
        assertContentEquals(run(x, 0.7f, 111).second, run(x, 0.7f, 5_000).second)
        assertContentEquals(x, run(x, 1f, 333).second)
    }

    @Test
    fun theTimeOfTheVoiceIsKnownWhileItPlays() {
        val x = voice(3.0)
        val (stretch, out) = run(x, 0.7f)
        var last = -1L
        for (at in 0L..out.size step 500) {
            val source = stretch.source(at)
            assertTrue(source >= last && abs(source - at * 0.7) < rate / 20, "$at is $source")
            last = source
        }
        assertEquals(x.size.toLong(), stretch.source(out.size.toLong()))
    }

    @Test
    fun aPauseIsSilentAndAsLongAsTheSpeedMakesIt() {
        val stretch = SpeechStretch(rate, 0.5f)
        stretch.add(voice(0.5))
        val before = stretch.made
        val end = stretch.finish(2_400)
        assertTrue(end.takeLast(4_800).all { it == 0f })
        assertTrue(stretch.made - before >= 4_800)
        assertEquals(12_000L + 2_400, stretch.source(stretch.made))
    }
}
