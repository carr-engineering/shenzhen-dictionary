package com.szdict.app.feature.books

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** TXT-135: the scroll mark moves evenly, however wrong the guess about blocks not seen yet. */
class ChapterScrollTest {
    private val view = 1000
    // Short lines, long paragraphs and pictures; every guess says one line.
    private val real = IntArray(60) { when { it % 13 == 5 -> 900; it % 4 == 0 -> 400; else -> 50 } }
    private val way = real.sum() - view

    private fun seen(scrolled: Int): List<SeenBlock> {
        var y = -scrolled
        return real.mapIndexed { i, h -> SeenBlock(i, y, h).also { y += h } }.filter { it.offset < view && it.offset + it.size > 0 }
    }

    private fun ChapterScroll.to(scrolled: Int): Float { update(seen(scrolled), view); return at }

    @Test
    fun itMeetsBothEndsAndNeverTurnsBackOrJumps() {
        val scroll = ChapterScroll(FloatArray(real.size) { 1f })
        assertEquals(0f, scroll.to(0))
        val step = 20
        var last = 0f
        for (y in (step..way step step)) {
            val at = scroll.to(y)
            assertTrue(at >= last, "back at $y")
            assertTrue(at - last < 6f * step / way, "a jump of ${at - last} at $y")
            last = at
        }
        assertTrue(last > 0.97f, "$last before the end")
        assertEquals(1f, scroll.to(way))
        for (y in way downTo 0 step step) { val at = scroll.to(y); assertTrue(at <= last || y == way, "forward at $y"); last = at }
        assertTrue(last < 0.03f, "$last at the start")
        assertEquals(0f, scroll.to(0))
    }

    @Test
    fun aJumpInTheBookStartsAnew() {
        val scroll = ChapterScroll(FloatArray(real.size) { real[it].toFloat() })
        scroll.to(0)
        assertEquals(0.5f, scroll.to(way / 2), 0.01f)
    }
}
