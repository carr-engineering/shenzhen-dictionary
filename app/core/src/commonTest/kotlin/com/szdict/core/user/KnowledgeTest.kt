package com.szdict.core.user

import com.szdict.core.api.DictMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KnowledgeTest {
    @Test
    fun theFirstSourceWithAnAnswerDecides() {
        val k = Knowledge(level = 2, enough = 10, marks = mapOf(1 to false, 2 to true), cards = mapOf(1 to true, 3 to false, 4 to true), points = mapOf(3 to 12, 5 to 10, 6 to 9))
        assertEquals(Verdict(false, KnownBy.MARK), k.verdict(1, 1), "the user's own mark is final")
        assertEquals(Verdict(true, KnownBy.MARK), k.verdict(2, null))
        assertEquals(Verdict(false, KnownBy.FLASHCARDS), k.verdict(3, 1), "a miss counts more than level and reading")
        assertEquals(Verdict(true, KnownBy.FLASHCARDS), k.verdict(4, null))
        assertEquals(Verdict(true, KnownBy.READING), k.verdict(5, null))
        assertEquals(Verdict(false, null), k.verdict(6, 3))
        assertEquals(Verdict(true, KnownBy.LEVEL), k.verdict(6, 2))
        assertTrue(k.isLearning(6, null))
        assertFalse(k.isLearning(7, null))
        assertFalse(Knowledge(enough = 0, points = mapOf(5 to 99)).knows(5, null), "never by reading")
    }

    @Test
    fun aCardIsKnownWhenEveryWordBehindItIs() {
        val k = Knowledge(level = 1, marks = mapOf(1 to true, 3 to false))
        assertFalse(k.verdict(listOf(1, 2), null).known)
        assertTrue(k.verdict(listOf(1, 2), 1).known, "the level counts for the whole card")
        assertFalse(k.verdict(listOf(1, 3), 1).known)
        assertTrue(k.verdict(listOf(1), null).known)
    }

    @Test
    fun aFlashcardSpeaksUpAfterThreeWeeksOrAMiss() {
        val m = Memory(20.9, 5.0, 10, 0)
        assertEquals(null, Knowledge.of(m))
        assertEquals(true, Knowledge.of(m.copy(stability = 21.0)))
        assertEquals(false, Knowledge.of(m.copy(stability = 50.0, lastWrong = true)))
        assertEquals(null, Knowledge.of(null))
    }

    @Test
    fun aRemovedCardNoLongerSaysThatAWordIsMissing() {
        val word = UserWord(WordKey(DictMode.MANDARIN, "k"), "的", "的", "de")
        fun verdict(wrong: Boolean, place: CardPlace) = Knowledge.from(
            UserData(cards = listOf(Flashcard(word, 1, Memory(30.0, 5.0, 10, 0, lastWrong = wrong), place))), 2, 10, mapOf("k" to 7), { true },
        ).verdict(7, 1)
        assertEquals(Verdict(false, KnownBy.FLASHCARDS), verdict(true, CardPlace.IN_REVIEW))
        assertEquals(Verdict(true, KnownBy.LEVEL), verdict(true, CardPlace.REMOVED))
        assertEquals(Verdict(true, KnownBy.FLASHCARDS), verdict(false, CardPlace.REMOVED))
    }

    private fun run(grades: List<Grade>): Pair<List<Int>, Memory> {
        val schedule = Schedule()
        var today = 0
        var memory: Memory? = null
        val days = grades.map { g -> memory = schedule.after(memory, g, today); (memory!!.due - today).also { today = memory!!.due } }
        return days to memory!!
    }

    @Test
    fun theDatesAreThoseOfFsrs6() {
        // The intervals py-fsrs 6 gives, which asks a new word twice on its first day.
        var memory = Schedule().after(Schedule().after(null, Grade.GOOD, 0), Grade.GOOD, 0)
        val days = List(5) { (memory.due - memory.last).also { memory = Schedule().after(memory, Grade.GOOD, memory.due) } }
        assertEquals(listOf(2, 11, 46, 163, 498), days)
        assertEquals(listOf(2, 11, 46, 163), run(List(4) { Grade.GOOD }).first)
        assertEquals(8, Schedule().after(null, Grade.EASY, 0).due)
        assertEquals(1, Schedule().after(null, Grade.HARD, 0).due)
        assertEquals(1, Schedule().after(null, Grade.AGAIN, 0).due)
    }

    @Test
    fun aMissBringsTheWordBackTomorrowAndShortensWhatFollows() {
        val (_, kept) = run(List(3) { Grade.GOOD })
        val missed = Schedule().after(kept, Grade.AGAIN, kept.due)
        assertEquals(kept.due + 1, missed.due)
        assertEquals(1, missed.misses)
        assertEquals(3, Schedule().days(missed.stability))
        assertEquals(1, Schedule().after(missed, Grade.AGAIN, missed.due).misses, "missing it again before it is learned is the same miss")
    }

    @Test
    fun rememberingMoreMeansAskingMoreOften() {
        val s = 46.0
        assertTrue(Schedule(0.95).days(s) < Schedule(0.9).days(s) && Schedule(0.9).days(s) < Schedule(0.8).days(s))
        assertTrue(abs(Schedule(0.9).days(s) - 46) <= 1)
    }
}
