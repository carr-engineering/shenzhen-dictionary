package com.szdict.core.user

import com.szdict.core.api.DictMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** HIST-001…004: what of the texts that pass through the search field is kept. */
class SearchHistoryTest {
    private val m = DictMode.MANDARIN

    private class Run(limit: Int = SearchHistory.LIMIT) {
        val history = SearchHistory(limit)
        var now = 0L
        var data = UserData()
        private fun List<UserChange>.write() = forEach { data = data.with(it) }
        /** Types [text] and waits for its results. */
        fun settle(text: String, composing: Int? = null) { type(text, composing); history.settled(DictMode.MANDARIN, text, ++now).write() }
        fun type(text: String, composing: Int? = null) = history.edited(text, composing)
        fun open(text: String) = history.finished(DictMode.MANDARIN, text, ++now).write()
        val kept: List<String> get() = history.searches.map { it.text }.also { assertEquals(it.toSet(), data.searches.map { s -> s.text }.toSet(), "the disk has the same") }
    }

    @Test
    fun aTextThatGrowsIsOneSearch() {
        val r = Run()
        for (t in listOf("n", "ni", "nih", "nihao")) r.settle(t)
        assertEquals(listOf("nihao"), r.kept)
    }

    @Test
    fun aSlipCorrectedAtOnceIsNotKept() {
        val r = Run()
        for (t in listOf("n", "ni", "nih", "niho", "nihoa", "niho", "nih", "niha")) r.type(t)
        r.settle("nihao")
        assertEquals(listOf("nihao"), r.kept)
    }

    @Test
    fun typingSomethingElseAfterDeletingIsAnotherSearch() {
        val r = Run()
        r.settle("nihao")
        for (t in listOf("niha", "nih", "ni")) r.settle(t)
        assertEquals(listOf("nihao"), r.kept, "what deleting leaves does not count")
        for (t in listOf("nim", "nime", "nimen")) r.settle(t)
        assertEquals(listOf("nimen", "nihao"), r.kept)
    }

    @Test
    fun theLongerTextTakesThePlaceOfTheShorter() {
        val r = Run()
        r.settle("学习"); r.settle("学习中文")
        assertEquals(listOf("学习中文"), r.kept)
    }

    @Test
    fun anOpenedResultEndsTheSearch() {
        val r = Run()
        r.settle("学习"); r.open("学习"); r.settle("学习中文")
        assertEquals(listOf("学习中文", "学习"), r.kept)
        assertEquals(1, r.history.searches.last().times, "opening what is kept already does not count it twice")
    }

    @Test
    fun theLettersOfAnInputMethodGiveWayToItsCharacters() {
        val r = Run()
        r.settle("xuexi", composing = 0); r.settle("学习")
        assertEquals(listOf("学习"), r.kept)
        r.settle("学习zhongwen", composing = 2); r.settle("学习中文")
        assertEquals(listOf("学习中文"), r.kept)
    }

    @Test
    fun theSameTextAgainMovesUpAndIsGivenBackWhenItGrows() {
        val r = Run()
        r.settle("ni"); r.open("ni"); r.type(""); r.settle("wo"); r.type(""); r.settle("ni")
        assertEquals(listOf("ni", "wo"), r.kept)
        assertEquals(2, r.history.searches.first().times)
        r.settle("nihao")
        assertEquals(listOf("nihao", "wo", "ni"), r.kept, "the earlier ni was a search of its own")
        assertEquals(1, r.history.searches.last().times)
    }

    @Test
    fun openingCountsAlsoBeforeTheSecondIsOver() {
        val r = Run()
        r.type("shui"); r.open("shui")
        assertEquals(listOf("shui"), r.kept)
    }

    @Test
    fun aVeryLongTextIsNotKeptAndTheOldestGo() {
        val r = Run(limit = 2)
        r.settle("长".repeat(501))
        assertEquals(emptyList(), r.kept)
        for (t in listOf("a", "b", "c")) { r.type(""); r.settle(t) }
        assertEquals(listOf("c", "b"), r.kept)
    }

    @Test
    fun removingAndClearing() {
        val r = Run()
        r.settle("a"); r.type(""); r.settle("b")
        assertEquals(listOf<UserChange>(UserChange.DropSearch(m, "a")), r.history.remove(r.history.searches.last()))
        assertEquals(listOf<UserChange>(UserChange.ClearHistory), r.history.clear())
        assertEquals(emptyList(), r.history.searches)
    }
}
