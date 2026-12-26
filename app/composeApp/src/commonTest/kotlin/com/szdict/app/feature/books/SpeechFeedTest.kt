package com.szdict.app.feature.books

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeechFeedTest {
    private val rate = 1_000

    private class Voice : SpeechFeed.Source {
        val chunks = ArrayList<FloatArray>()
        override var done = false
        override fun chunk(index: Int) = chunks.getOrNull(index)
        fun say(ms: Int) { chunks += FloatArray(ms) { 1f } }
    }

    /** A sound card with room for four seconds that notes every moment it had nothing to play. */
    private class Card : SpeechFeed.Out {
        val sound = ArrayList<Float>()
        var heard = 0L
        var on = false
        var gaps = 0
        override fun write(samples: FloatArray, from: Int, count: Int): Int {
            val n = minOf(count, (4_000 - (sound.size - heard)).toInt())
            for (i in from until from + n) sound += samples[i]
            return n
        }
        override fun played() = heard
        override fun play() { on = true }
        override fun hold() { on = false }
        fun pass(ms: Int) { if (on) repeat(ms) { if (heard < sound.size) heard++ else gaps++ } }
    }

    @Test
    fun aBusyMomentIsNotHeard() {
        val card = Card(); val feed = SpeechFeed(rate, card); val a = Voice(); val b = Voice()
        a.say(3_000); a.done = true; b.say(3_000); b.done = true
        assertNotNull(feed.follow(listOf(a to Silence(300), b to Silence(300))))
        feed.step()
        // Nobody writes for more than three seconds, across the end of the first sentence.
        card.pass(3_500); feed.step()
        card.pass(2_900); feed.step()
        assertEquals(0, card.gaps)
        assertEquals(0, feed.waits)
        assertEquals(6_600, card.sound.size)
        assertTrue(card.sound.subList(3_000, 3_300).all { it == 0f } && card.sound[3_300] == 1f)
    }

    @Test
    fun aSlowVoiceWaitsOnceInsteadOfStuttering() {
        val card = Card(); val feed = SpeechFeed(rate, card); val a = Voice()
        val items = feed.follow(listOf(a to Silence(0)))!!
        a.say(500); feed.step()
        assertTrue(!card.on, "too little to begin with")
        a.say(200); feed.step()
        assertTrue(card.on)
        // From here on the voice makes a tenth of a second in two tenths.
        repeat(50) { if (it % 2 == 0) a.say(100); for (t in 0 until 10) { card.pass(10); feed.step() } }
        a.done = true
        while (card.heard < 3_200) { card.pass(10); feed.step() }
        assertEquals(0, card.gaps)
        assertTrue(feed.waits in 1..2, "waited ${feed.waits} times")
        assertEquals(items[0].end, card.heard)
        assertEquals(3_200, card.sound.size)
    }

    @Test
    fun theNextSentencesGoOnWithoutTheirCaller() {
        val card = Card(); val feed = SpeechFeed(rate, card)
        val a = Voice(); val b = Voice(); val c = Voice()
        for (v in listOf(a, b, c)) { v.say(400); v.done = true }
        val first = feed.follow(listOf(a to Silence(100), b to Silence(100)))!!
        feed.step(); card.pass(700)
        assertTrue(first[1].start == 500L && card.heard == 700L, "the second is heard before anybody asked for it")
        first[0].heard = true
        val second = feed.follow(listOf(b to Silence(100), c to Silence(100)))!!
        assertTrue(second[0] === first[1])
        feed.step(); card.pass(800)
        assertEquals(1_500, card.heard)
        assertEquals(0, card.gaps)
        // Something else was asked for than what is written already: the sound begins anew.
        assertNull(feed.follow(listOf(a to Silence(100))))
    }

    @Test
    fun theSameWordsTwiceAreHeardTwice() {
        val card = Card(); val feed = SpeechFeed(rate, card); val a = Voice()
        a.say(700); a.done = true
        val items = feed.follow(listOf(a to Silence(0), a to Silence(0)))!!
        feed.step()
        assertEquals(1_400, card.sound.size)
        assertEquals(listOf(0L, 700L), items.map { it.start })
        assertTrue(feed.idle)
    }

    @Test
    fun aShortLastWordStillStarts() {
        val card = Card(); val feed = SpeechFeed(rate, card); val a = Voice()
        a.say(200); a.done = true
        feed.follow(listOf(a to Silence(0))); feed.step()
        assertTrue(card.on)
    }
}
