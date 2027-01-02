package com.szdict.core.user

import com.szdict.core.api.DictMode
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingTest {
    private val mode = DictMode.MANDARIN
    private fun word(text: String) = UserWord(WordKey(mode, text), text, text, text)
    private fun chapter(start: Int, end: Int, day: Int) = FinishedChapter("b", mode, start, end, day)

    @Test
    fun everyDifferentWordGetsOnePointAndUndoTakesItBack() {
        val before = UserData(points = listOf(ReadingPoints(word("吃"), 4, 9)))
        val changes = before.finishing(chapter(0, 100, 10), listOf(word("吃"), word("吃"), word("茶")))
        val after = before.with(changes)
        assertEquals(mapOf("吃" to 5, "茶" to 1), after.points.associate { it.word.simplified to it.points })
        assertEquals(before, after.with(before.undoing(changes)))
    }

    /** KNOW-011: not twice on one day, also when the text was divided differently in between. */
    @Test
    fun aTextCountsOnceADay() {
        val data = UserData(finished = listOf(chapter(0, 1000, 10), chapter(3000, 4000, 10), chapter(1000, 2000, 9)))
        assertEquals(emptyList(), data.unread("b", mode, 0, 1000, 10))
        assertEquals(listOf(1000..1999), data.unread("b", mode, 0, 2000, 10))
        assertEquals(listOf(2500..2999, 4000..4499), data.unread("b", mode, 2500, 4500, 10))
        assertEquals(listOf(0..999), data.unread("b", mode, 0, 1000, 11))
        // On any day: read before, and so to be marked as reread.
        assertEquals(emptyList(), data.unread("b", mode, 0, 2000, null))
        assertEquals(listOf(2000..2999), data.unread("b", mode, 0, 3500, null))
        assertEquals(listOf(0..999), data.unread("other", mode, 0, 1000, 10))
    }

    @Test
    fun groups() {
        assertEquals(Met.NEW, met(knownBefore = false, knownAfter = false, pointsBefore = 0))
        assertEquals(Met.AGAIN, met(knownBefore = false, knownAfter = false, pointsBefore = 9))
        assertEquals(Met.NOW_KNOWN, met(knownBefore = false, knownAfter = true, pointsBefore = 9))
        assertEquals(Met.KNOWN, met(knownBefore = true, knownAfter = true, pointsBefore = 0))
    }
}
