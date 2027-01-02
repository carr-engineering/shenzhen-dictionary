package com.szdict.app.feature.cards

import com.szdict.app.AppEnv
import com.szdict.app.AppSession
import com.szdict.app.platform.Clipboard
import com.szdict.app.platform.LinkOpener
import com.szdict.app.platform.NoAudioPlayer
import com.szdict.app.platform.NoSpeaker
import com.szdict.app.platform.SettingsStorage
import com.szdict.app.platform.Translator
import com.szdict.core.api.FakeDictionary
import com.szdict.core.user.AnswerWay
import com.szdict.core.user.CardAnswer
import com.szdict.core.user.CardPlace
import com.szdict.core.user.Grade
import com.szdict.core.user.MAIN_DECK
import com.szdict.core.user.Round
import com.szdict.core.user.ThenAlso
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserData
import com.szdict.core.user.UserStore
import com.szdict.core.user.with
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A round as the user goes through it (CARD-010…024), with a store in memory. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardRoundTest {
    /** What is on the disk: only what was written. */
    private class Store : UserStore {
        var data = UserData()
        val answers = ArrayList<CardAnswer>()
        override val keepsLearning = true
        override suspend fun load() = data
        override suspend fun answers(): List<CardAnswer> = answers.toList()
        override suspend fun write(changes: List<UserChange>) {
            data = data.with(changes)
            for (c in changes) when (c) {
                is UserChange.PutAnswer -> answers += c.answer
                is UserChange.DropAnswer -> answers.removeAll { it.word == c.word && it.at == c.at }
                else -> {}
            }
        }
    }

    private class Fixture(private val scope: TestScope, val store: Store = Store()) {
        val session = AppSession(
            AppEnv(
                openDictionary = { FakeDictionary(it) },
                settingsStorage = object : SettingsStorage {
                    override val values: Flow<Map<String, String>> = flowOf(emptyMap())
                    override suspend fun update(changes: Map<String, String?>) {}
                    override fun flushBlocking(changes: Map<String, String?>) {}
                },
                audio = NoAudioPlayer, speaker = NoSpeaker,
                clipboard = object : Clipboard {
                    override val hasText: Flow<Boolean> = flowOf(false)
                    override fun refresh() {}
                    override fun readText(): String? = null
                    override suspend fun writeText(text: String) = true
                },
                translator = object : Translator { override fun translate(text: String, sourceLanguageTag: String) {} },
                links = object : LinkOpener { override fun open(url: String) {} },
                userStore = store,
            ),
            scope.backgroundScope,
        )
        val cards get() = session.desk.cards
        init { session.desk; scope.runCurrent() }

        fun begin(practice: Boolean = false): CardRound {
            cards.set(MAIN_DECK) { it.copy(ready = true, way = AnswerWay.TYPED, play = false) }
            var opened = false
            cards.start(cards.deck(MAIN_DECK)!!, practice) { opened = true }
            scope.runCurrent()
            assertTrue(opened)
            return cards.round!!
        }
        fun CardRound.type(text: String) { typed = text; check(); scope.runCurrent() }
        fun CardRound.on() { goOn(); scope.runCurrent() }
        fun CardRound.answer() {
            type(card!!.headword)
            if (step == CardStep.SOUND) { sound = card!!.reading.syllables.joinToString(""); checkSound() }
            scope.runCurrent()
        }
        fun stored(): Round = Round.decode(store.data.decks.first { it.id == MAIN_DECK }.round)!!
    }

    @Test
    fun fiveNewWordsOfTheFirstLevelAndEachOnce() = runTest {
        with(Fixture(this)) {
            val today = cards.today(cards.deck(MAIN_DECK)!!)
            assertEquals(5, today.left)
            assertTrue(today.fresh.all { 1 in it.hskLevels })
            val r = begin()
            repeat(5) { r.answer(); assertEquals(CardStep.RIGHT, r.step); r.on() }
            assertEquals(CardStep.END, r.step)
            assertEquals(5, r.round.done.size)
            runCurrent()
            assertEquals(5, store.data.cards.size)
            assertTrue(store.answers.all { it.grade == Grade.GOOD && it.counted })
            val after = cards.today(cards.deck(MAIN_DECK)!!)
            assertEquals(0, after.left)
            assertTrue(after.hasCards)
        }
    }

    @Test
    fun aMissedCardComesBackTwoCardsLaterAndTheRoundEndsWhenAllAreRight() = runTest {
        with(Fixture(this)) {
            val r = begin()
            val first = r.current!!.key
            r.answer(); r.on()
            val missed = r.current!!.key
            r.type("水水")
            assertEquals(CardStep.MISS, r.step)
            assertEquals("水水", r.given)
            r.on()
            assertEquals(Fix.WRITE, r.fix)
            r.on()
            assertEquals(missed, r.round.queue[2].key)
            val between = List(2) { r.current!!.key.also { r.answer(); r.on() } }
            assertFalse(missed in between)
            assertEquals(missed, r.current!!.key)
            r.answer(); r.on(); r.answer(); r.on()
            assertEquals(CardStep.END, r.step)
            val done = r.round.done.first { it.key == missed }
            assertTrue(done.missed)
            // Only the first answer of the day moves the date: tomorrow, not in two days.
            assertEquals(r.today + 1, done.due)
            assertEquals(r.today + 2, r.round.done.first { it.key == first }.due)
        }
    }

    @Test
    fun theAppMayDieAfterAnyAnswer() = runTest {
        val store = Store()
        val left: List<String>
        with(Fixture(this, store)) {
            val r = begin()
            r.answer(); r.on(); r.type("水水")
            runCurrent()
            left = stored().queue.map { it.key }
            assertEquals(4, left.size)
        }
        // A new start with what had been written.
        with(Fixture(this, store)) {
            val today = cards.today(cards.deck(MAIN_DECK)!!)
            assertTrue(today.begun)
            assertEquals(4, today.left)
            val r = begin()
            assertEquals(left, r.round.queue.map { it.key })
            assertEquals(1, r.round.done.size)
        }
    }

    @Test
    fun iWasRightTakesTheMistakeBack() = runTest {
        with(Fixture(this)) {
            val r = begin()
            val key = r.current!!.key
            r.type("水水")
            r.wasRight(); runCurrent()
            assertEquals(CardStep.SOUND, r.step)
            r.sound = r.card!!.reading.syllables.joinToString(""); r.checkSound(); runCurrent()
            assertEquals(CardStep.RIGHT, r.step)
            assertEquals(listOf(Grade.GOOD), store.answers.map { it.grade })
            assertFalse(r.round.done.first { it.key == key }.missed)
        }
    }

    @Test
    fun aTurnedCardIsNotAskedForItsPinyinAfterwards() = runTest {
        with(Fixture(this)) {
            val r = begin()
            cards.set(MAIN_DECK) { it.copy(way = AnswerWay.TURNED) }
            r.missed(); runCurrent()
            r.wasRight(); runCurrent()
            assertEquals(CardStep.RIGHT, r.step)
            assertEquals(listOf(Grade.GOOD), store.answers.map { it.grade })
        }
    }

    @Test
    fun theQuestionDoesNotQuoteTheWord() = runTest {
        with(Fixture(this)) {
            val card = begin().card!!
            assertEquals("as in 新～ or 新～", hidingWord("as in 新${card.simplified} or 新${card.traditional}", card))
        }
    }

    @Test
    fun knownBeforeComesBackInEightDaysAndSetsNoTick() = runTest {
        with(Fixture(this)) {
            val r = begin()
            r.answer()
            assertTrue(r.mayBeKnown)
            r.knewBefore(); runCurrent()
            assertEquals(r.today + 8, r.due)
            assertEquals(listOf(Grade.EASY), store.answers.map { it.grade })
            assertTrue(store.data.marks.isEmpty())
        }
    }

    @Test
    fun aNewWordIsShownAndAskedTwoCardsLater() = runTest {
        with(Fixture(this)) {
            val r = begin()
            val key = r.current!!.key
            r.unsure(); runCurrent()
            assertEquals(CardStep.NEW, r.step)
            while (r.current!!.key == key && r.step == CardStep.NEW) r.on()
            assertEquals(key, r.round.queue[2].key)
            assertFalse(r.round.queue[2].missed)
        }
    }

    @Test
    fun thePinyinAfterTwoWrongTriesCountsAsHard() = runTest {
        with(Fixture(this)) {
            val r = begin()
            r.type(r.card!!.headword)
            repeat(2) { r.sound = "xxx"; r.checkSound() }
            assertTrue(r.near!!.key.startsWith("It is"))
            r.sound = r.card!!.reading.syllables.joinToString(""); r.checkSound(); runCurrent()
            assertEquals(listOf(Grade.HARD), store.answers.map { it.grade })
            assertEquals(r.today + 1, r.due)
        }
    }

    @Test
    fun aWrongToneIsANoteUnlessTonesMustBeRight() = runTest {
        with(Fixture(this)) {
            val r = begin()
            fun wrong() = r.card!!.reading.let { x -> x.syllables.indices.joinToString("") { x.syllables[it] + if (x.tones[it] == 1) 2 else 1 } }
            r.type(r.card!!.headword); r.sound = wrong(); r.checkSound(); runCurrent()
            assertEquals(CardStep.RIGHT, r.step)
            assertTrue(r.toneNote.isNotEmpty())
            r.on()
            cards.set(MAIN_DECK) { it.copy(tones = true) }
            r.type(r.card!!.headword); r.sound = wrong(); r.checkSound(); runCurrent()
            assertEquals(CardStep.SOUND, r.step)
            assertNotNull(r.near)
        }
    }

    @Test
    fun aRemovedWordLeavesAndUndoBringsItBack() = runTest {
        with(Fixture(this)) {
            val r = begin()
            r.answer()
            val key = r.current!!.key
            r.remove(); runCurrent()
            assertTrue(store.data.cards.filter { it.place == CardPlace.REMOVED }.any { it.word.key.key == key })
            assertTrue(key !in r.round.queue.map { it.key } && key !in r.round.done.map { it.key })
            session.notice!!.onAction(); runCurrent()
            assertTrue(store.data.cards.none { it.place == CardPlace.REMOVED })
            assertTrue(key in r.round.done.map { it.key })
        }
    }

    @Test
    fun practiceStoresNothing() = runTest {
        with(Fixture(this)) {
            val r = begin()
            repeat(5) { r.answer(); r.on() }
            runCurrent()
            val before = store.data
            val count = store.answers.size
            val again = begin(practice = true)
            assertEquals(5, again.round.queue.size)
            again.type("水水"); again.on(); again.on(); again.answer(); again.on()
            runCurrent()
            assertEquals(count, store.answers.size)
            assertEquals(before.cards, store.data.cards)
            assertEquals(before.decks.map { it.round }, store.data.decks.map { it.round })
        }
    }

    @Test
    fun aSavedWordComesFirstAndLeavesWithItsList() = runTest {
        with(Fixture(this)) {
            val id = session.dictionary().popular(com.szdict.core.api.Script.SIMPLIFIED).first { it.headword == "银行" }.id
            val list = session.desk.data.lists.first { it.feedsFlashcards }
            session.desk.change(session.desk.words(session.mode, listOf(id)).map { UserChange.PutItem(com.szdict.core.user.SavedItem(77, list.id, it.mode, it, at = 1L)) })
            val today = cards.today(cards.deck(MAIN_DECK)!!)
            assertEquals("银行", today.fresh.first().headword)
            cards.feed(list, null)
            assertTrue(cards.today(cards.deck(MAIN_DECK)!!).fresh.none { it.headword == "银行" })
            assertNull(cards.feeds(session.desk.data.lists.first { it.id == list.id }))
        }
    }

    @Test
    fun squaresFollowTheCalendar() {
        // 2 January 2027 is a Saturday.
        val day = 20_820
        assertEquals(listOf(2027, 1, 2), civil(day).let { listOf(it.year, it.month, it.day) })
        assertEquals(5, weekday(day))
        val perDay = mapOf(day - 30 to 4, day to 20)
        val days = cells(perDay, day, Span.DAYS)
        assertEquals(31, days.size)
        assertEquals(20, days.last().cards)
        assertEquals(weekday(day), days.last().row)
        assertEquals(24, cells(perDay, day, Span.WEEKS).sumOf { it.cards })
        assertEquals(listOf(4, 20), cells(perDay, day, Span.MONTHS).map { it.cards })
        assertEquals(listOf(0, 1, 2, 3, 4), listOf(0, 1, 8, 16, 26).map { shade(it, Span.DAYS) })
    }

    /** CARD-015: the tones after three tries, the sound after five, and then the word comes back tomorrow. */
    @Test
    fun tipsComeWithTheTriesToSayAWord() = runTest {
        with(Fixture(this)) {
            val r = begin()
            val first = Any()
            repeat(3) { r.saidWrong(first) }
            assertEquals(SayTip.NONE, r.tip)
            repeat(2) { r.saidWrong(Any()) }
            assertEquals(SayTip.TONES, r.tip)
            repeat(2) { r.saidWrong(Any()) }
            assertEquals(SayTip.SOUND, r.tip)
            r.said(); runCurrent()
            assertEquals(Grade.HARD, store.answers.single().grade)
            r.on()
            assertEquals(SayTip.NONE, r.tip)
            repeat(3) { r.saidWrong(Any()) }
            r.said(); runCurrent()
            assertEquals(Grade.GOOD, store.answers.last().grade)
        }
    }

    /** CARD-016: with the length untold, the boxes do not give it away, and too few characters are an answer. */
    @Test
    fun theBoxesKeepTheLengthToThemselves() = runTest {
        with(Fixture(this)) {
            val r = begin()
            r.chooseWay(AnswerWay.WRITTEN)
            assertEquals(r.card!!.headword.length, r.boxes.size)
            cards.set(MAIN_DECK) { it.copy(length = false) }
            r.answer(); r.on()
            assertEquals(listOf(""), r.boxes)
            r.put(0, "水")
            assertEquals(listOf("水", ""), r.boxes)
            r.box = 1
            r.put(1, "果"); assertEquals(listOf("水", "果", ""), r.boxes)
            r.put(1, ""); assertEquals(listOf("水", ""), r.boxes)
            r.put(0, ""); assertEquals(listOf(""), r.boxes)
            assertEquals(0, r.box)
        }
    }
}
