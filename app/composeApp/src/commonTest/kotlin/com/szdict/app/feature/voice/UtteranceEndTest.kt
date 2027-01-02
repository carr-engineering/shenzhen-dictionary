package com.szdict.app.feature.voice

import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** VOICE-025: the last character of an utterance, and where a long one is divided. */
class UtteranceEndTest {
    @Test
    fun theWaitingCharacterIsKeptAndTheHumIsNot() {
        assertEquals("外面下雨", UtteranceEnd.text("外面下", "外面下雨"))
        assertEquals("外面下雨", UtteranceEnd.text("外面下", "外面下雨啊"))
        assertEquals("外面下雨", UtteranceEnd.text("外面下雨", "外面下雨嗯"))
        assertEquals("外面下雨", UtteranceEnd.text("外面下雨", "外面下雨"))
        // Particles are words, not the hum.
        assertEquals("我们走吧", UtteranceEnd.text("我们走", "我们走吧"))
        assertEquals("i want a phone", UtteranceEnd.text("i want a ph", "i want a phone"))
        assertEquals("thank you", UtteranceEnd.text("thank you", "thank you 嗯"))
        assertEquals("好", UtteranceEnd.text("", "好"))
        assertEquals("", UtteranceEnd.text("", "嗯"))
        // A recogniser that rewrote its text is believed.
        assertEquals("去上海", UtteranceEnd.text("去商", "去上海"))
    }

    @Test
    fun theHumIsQuietAndEndsInSilence() {
        assertEquals(VOICE_SAMPLE_RATE * 11 / 10, UtteranceEnd.SOUND.size)
        assertEquals(0.07f, UtteranceEnd.SOUND.maxOf { kotlin.math.abs(it) }, 0.001f)
        assertTrue(UtteranceEnd.SOUND.drop(VOICE_SAMPLE_RATE / 5).all { it == 0f })
    }

    @Test
    fun aLongUtteranceIsDividedAtAPause() {
        val long = LongUtterance(from = 15f, pause = 0.2f)
        val voice = FloatArray(800) { 0.2f * sin(it * 0.1f) }
        val quiet = FloatArray(800)
        repeat(100) { assertFalse(long.hear(voice)) }      // 5 s
        repeat(10) { assertFalse(long.hear(quiet)) }       // a pause too early
        repeat(195) { assertFalse(long.hear(voice)) }      // past 15 s, never inside speech
        assertEquals(listOf(false, false, false, true), List(4) { long.hear(quiet) })
        long.reset()
        repeat(10) { assertFalse(long.hear(quiet)) }
    }
}
