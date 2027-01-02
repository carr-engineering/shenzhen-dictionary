package com.szdict.core.user

import com.szdict.core.api.DictMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlashcardsTest {
    private val mode = DictMode.MANDARIN
    private fun word(text: String) = UserWord(WordKey(mode, text), text, text, text)
    private val schedule = Schedule()

    // ---- the round ----

    @Test
    fun aMissedCardReturnsTwoCardsLaterAndTheRoundEndsWhenAllWereRight() {
        var round = Round.of(mode, 10, listOf("a", "b", "c", "d"), listOf("x", "y", "z"))
        assertEquals(listOf("a", "b", "x", "c", "d", "y", "z"), round.queue.map { it.key })
        assertEquals(setOf("x", "y", "z"), round.queue.filter { it.fresh }.map { it.key }.toSet())
        assertFalse(round.started)
        round = round.later(missed = true)
        assertEquals(listOf("b", "x", "a", "c", "d", "y", "z"), round.queue.map { it.key })
        assertTrue(round.started)
        var steps = 0
        while (round.queue.isNotEmpty()) { round = round.right(12); steps++ }
        assertEquals(7, steps)
        assertEquals(7, round.all)
        assertEquals(listOf("a"), round.done.filter { it.missed }.map { it.key })
        assertEquals(listOf("b", "a"), Round.of(mode, 10, listOf("a", "b"), emptyList()).later(true, last = true).queue.map { it.key })
        assertEquals(listOf("x", "a", "b"), Round.of(mode, 10, listOf("a", "b"), listOf("x"), NewAmong.FIRST).queue.map { it.key })
        // The last card alone comes again at once.
        assertEquals(listOf("a"), Round.of(mode, 10, listOf("a"), emptyList()).later(true).queue.map { it.key })
    }

    /** CARD-011: closing the app in the middle loses nothing. */
    @Test
    fun theRoundIsReadBackAsItWas() {
        val round = Round.of(mode, 10, listOf("a", "b", "c"), listOf("x")).right(14).later(true).later(false)
        assertEquals(round, Round.decode(round.encode()))
        assertNull(Round.decode(""))
        assertNull(Round.decode("{broken"))
    }

    // ---- new words ----

    private fun next(count: Int, lists: List<Int> = emptyList(), hsk: List<NewWord> = emptyList(), common: List<NewWord> = emptyList(), knowledge: Knowledge = Knowledge(), taken: Set<Int> = emptySet(), order: WordOrder = WordOrder.LISTS) =
        nextWords(count, lists, hsk, common, { it in taken }, { knowledge.mark(it) == true }, order, { knowledge.knows(it.entry, levelForCards(it.level)) })

    @Test
    fun savedWordsComeFirstAndOnlyATickKeepsThemOut() {
        val knowledge = Knowledge(level = 3, enough = 10, marks = mapOf(2 to true), points = mapOf(3 to 12))
        val hsk = listOf(NewWord(10, 4), NewWord(3, 4), NewWord(11, 4))
        // 1 is known by its level and 3 by reading, but the user saved them; 2 has a tick.
        assertEquals(listOf(1, 3, 10), next(3, lists = listOf(1, 2, 3), hsk = hsk, knowledge = knowledge))
        // Out of a list, what was read often enough is not offered.
        assertEquals(listOf(10, 11), next(5, hsk = hsk, knowledge = knowledge))
        assertEquals(listOf(11), next(5, hsk = hsk, knowledge = knowledge, taken = setOf(10)))
        assertEquals(emptyList(), next(0, lists = listOf(1)))
    }

    @Test
    fun hskAndCommonWordsComeInTurnEachOnce() {
        val hsk = listOf(1, 2, 3).map { NewWord(it, 7) }
        val common = listOf(NewWord(20, null), NewWord(1, 7), NewWord(21, null), NewWord(22, null))
        assertEquals(listOf(1, 20, 2, 21, 3, 22), next(9, hsk = hsk, common = common))
        assertEquals(listOf(1, 20, 50, 51), next(4, lists = listOf(50, 51), hsk = hsk.take(1), common = common.take(1), order = WordOrder.HSK))
        assertEquals(listOf(50, 1, 51, 2), next(4, lists = listOf(50, 51), hsk = hsk, order = WordOrder.MIXED))
        // HSK 7–9 as the user's level says nothing about its words; a tick or ten chapters do.
        val top = Knowledge(level = 7, enough = 10, marks = mapOf(2 to true), points = mapOf(3 to 10))
        assertEquals(listOf(1), next(9, hsk = hsk, knowledge = top))
    }

    // ---- answers ----

    @Test
    fun anAnswerIsForAllEntriesAndOnlyTheFirstOfADayMovesTheDate() {
        val words = listOf(word("里"), word("裡"))
        var data = UserData()
        val first = data.answering(words, MAIN_DECK, CardPlace.IN_REVIEW, schedule, Grade.GOOD, AnswerWay.WRITTEN, 1, 100)
        data = data.with(first.changes)
        assertEquals(listOf(102, 102), data.cards.map { it.memory!!.due })
        val second = data.answering(words, MAIN_DECK, CardPlace.IN_REVIEW, schedule, Grade.AGAIN, AnswerWay.WRITTEN, 2, 100)
        assertEquals(data, data.with(second.changes), "practice of the same day changes no date")
        assertEquals(listOf(false, false), second.changes.filterIsInstance<UserChange.PutAnswer>().map { it.answer.counted })
        // "I was right" takes the wrong answer back.
        val wrong = data.answering(words, MAIN_DECK, CardPlace.IN_REVIEW, schedule, Grade.AGAIN, AnswerWay.TYPED, 3, 102)
        assertTrue(wrong.memory.lastWrong && wrong.memory.due == 103)
        assertEquals(data, data.with(wrong.changes).with(wrong.undo))
        assertEquals(UserData(), UserData().with(first.changes).with(first.undo))
    }

    @Test
    fun theEarliestDateCounts() {
        val near = Flashcard(word("a"), 1, Memory(5.0, 5.0, due = 105, last = 100))
        val far = Flashcard(word("b"), 1, Memory(50.0, 5.0, due = 150, last = 100))
        val data = UserData(cards = listOf(far, near))
        val answer = data.answering(listOf(far.word, near.word), 1, CardPlace.IN_REVIEW, schedule, Grade.GOOD, AnswerWay.SAID, 1, 105)
        assertEquals(schedule.after(near.memory, Grade.GOOD, 105), answer.memory)
    }

    /** CARD-024 */
    @Test
    fun aWordMissedEightTimesIsPutAside() {
        val card = Flashcard(word("a"), 1, Memory(30.0, 5.0, due = 100, last = 70, misses = 7))
        val data = UserData(cards = listOf(card))
        val answer = data.answering(listOf(card.word), 1, CardPlace.IN_REVIEW, schedule, Grade.AGAIN, AnswerWay.WRITTEN, 1, 100)
        assertTrue(answer.aside)
        assertEquals(CardPlace.PUT_ASIDE, data.with(answer.changes).cards.single().place)
    }

    /** CARD-004: a word taken out of its list leaves the deck with its memory; saving it again goes on from there. */
    @Test
    fun aWordLeavesTheDeckWithItsList() {
        val memory = Memory(5.0, 5.0, 105, 100)
        val data = UserData(cards = listOf(Flashcard(word("a"), 1, memory, CardPlace.FROM_LIST), Flashcard(word("b"), 1, memory), Flashcard(word("c"), 1, memory, CardPlace.REMOVED), Flashcard(word("d"), 2, memory)))
        assertEquals(listOf("a", "b"), data.inReview(1, setOf(word("a").key)).map { it.word.simplified })
        assertEquals(listOf("b"), data.inReview(1, emptySet()).map { it.word.simplified })
    }

    @Test
    fun cardsAndNewWordsOfADay() {
        fun answer(word: String, at: Long, day: Int, counted: Boolean = true) = CardAnswer(WordKey(mode, word), at, day, AnswerWay.WRITTEN, Grade.GOOD, counted)
        val answers = listOf(answer("a", 1, 9), answer("a", 2, 10), answer("b", 3, 10), answer("b2", 3, 10), answer("b", 4, 10, counted = false), answer("c", 5, 10))
        assertEquals(mapOf(9 to 1, 10 to 3), cardsPerDay(answers))
        assertEquals(2, startedOn(10, answers))
    }

    // ---- how it sounds ----

    @Test
    fun readingsMayBeTypedInAnyOfTheUsualWays() {
        fun typed(text: String, syllables: List<String>, tones: List<Int>) = typedReading(text, syllables, tones)
        val jeans = listOf("da", "fang") to listOf(4, 5)
        for (t in listOf("da4 fang5", "dà fang", "dàfang", "da4fang", "Da4 Fang")) assertTrue(typed(t, jeans.first, jeans.second).let { it.letters && it.tones }, t)
        assertEquals(listOf(0), typed("dafang", jeans.first, jeans.second).missing)
        assertEquals(listOf(0), typed("da2fang", jeans.first, jeans.second).wrong)
        assertEquals(listOf(1), typed("dà fāng", jeans.first, jeans.second).wrong)
        for (t in listOf("", "da", "dafan", "dafangg", "tafang")) assertFalse(typed(t, jeans.first, jeans.second).letters, t)
        for (t in listOf("nü3", "nv3", "nǚ", "nu:3")) assertTrue(typed(t, listOf("nü"), listOf(3)).let { it.letters && it.tones }, t)
        assertFalse(typed("nu3", listOf("nü"), listOf(3)).letters)
        for (t in listOf("nǎr", "na3r", "nar3", "na3 r5")) assertTrue(typed(t, listOf("na", "r"), listOf(3, 5)).let { it.letters && it.tones }, t)
        assertEquals(listOf(0), typed("nar4", listOf("na", "r"), listOf(3, 5)).wrong)
        assertTrue(typed("xi'an", listOf("xi", "an"), listOf(1, 1)).letters)
        assertTrue(typedReading("nei5 hou2", listOf("nei", "hou"), listOf(5, 2), neutral = 0).tones)
        assertEquals(listOf(0), typedReading("nei hou2", listOf("nei", "hou"), listOf(5, 2), neutral = 0).missing)
    }

    @Test
    fun settingsKeepWhatWasChosenAndStartAsTheBriefSays() {
        val first = DeckSettings.decode("")
        assertEquals(listOf<Any>(5, true, false, true, true, false), listOf(first.fresh, first.hsk, first.ready, first.write, first.say, first.pick))
        assertEquals(listOf(false, true, true), listOf(5, 6, 7).map(first::commonOn))
        assertFalse(DeckSettings.decode("", main = false).hsk)
        val own = first.copy(ready = true, fresh = 10, common = true, lists = listOf(4, 5), way = AnswerWay.SAID, pace = Pace.MORE, then = ThenAlso.NOTHING)
        assertEquals(own, DeckSettings.decode(own.encode()))
        assertEquals(50 to 22, first.load())
    }
}
