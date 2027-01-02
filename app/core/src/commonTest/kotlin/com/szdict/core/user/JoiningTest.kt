package com.szdict.core.user

import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.core.api.Settings
import com.szdict.core.api.SettingsCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** USER-004 and USER-010…: joining what two places say about a word, and the exported file. */
class JoiningTest {
    private fun word(n: Int, key: String = "k$n") = UserWord(WordKey(DictMode.MANDARIN, key), "字$n", "字$n", "zi$n")
    private var ids = 1000L
    private val newId = { ids++ }

    private val data = UserData(
        lists = listOf(SavedList(1, "", ListTakes.WORDS, true, 0), SavedList(2, "", ListTakes.SENTENCES, true, 1), SavedList(7, "Travel", ListTakes.BOTH, false, 2)),
        items = listOf(SavedItem(1, 1, DictMode.MANDARIN, word(1), at = 5), SavedItem(2, 7, DictMode.MANDARIN, sentence = "你好。", source = "a book", at = 6)),
        marks = listOf(KnownMark(word(1), true, 10)),
        points = listOf(ReadingPoints(word(2), 4, 20000)),
        finished = listOf(FinishedChapter("f", DictMode.MANDARIN, 0, 100, 20000)),
        decks = listOf(Deck(1, "", 0, "settings", "a round")),
        cards = listOf(Flashcard(word(3), 1, Memory(2.3, 2.1, 20003, 20001)), Flashcard(word(4), 1, null, CardPlace.REMOVED)),
    )
    private val answers = listOf(CardAnswer(word(3).key, 99, 20001, AnswerWay.TYPED, Grade.GOOD, true))

    @Test
    fun aFileComesBackAsItWasWithoutHistoryAndRound() {
        val books = listOf(BookPlace("abc", "A book", 3, 4, 5, 0.25f, 77))
        val back = UserFile.decode(UserFile(data.copy(searches = listOf(PastSearch(DictMode.MANDARIN, "secret", 1))), answers, 3, books, 55).encode().also { assertTrue("secret" !in it) })!!
        assertEquals(data.copy(decks = data.decks.map { it.copy(round = "") }), back.data)
        assertEquals(answers, back.answers)
        assertEquals(books, back.books)
        assertEquals(3, back.hskLevel)
        assertNull(UserFile.decode("{}"))
        assertNull(UserFile.decode("not a file"))
    }

    @Test
    fun importingIntoAnEmptyAppGivesTheSameAndASecondTimeNothing() {
        val file = UserFile(data, answers, 0, emptyList(), 0)
        val empty = UserData(lists = data.lists.take(2), decks = listOf(Deck(1, "", 0)))
        val once = empty.with(empty.adding(file, emptyList(), newId))
        assertEquals(data.marks, once.marks)
        assertEquals(data.cards, once.cards)
        assertEquals(listOf("", "", "Travel"), once.lists.map { it.name })
        assertEquals(once.lists.last().id, once.items.last().list)
        assertEquals(emptyList(), once.adding(file, answers, newId))
    }

    @Test
    fun decksComeWithTheirSettingsAndTheirLists() {
        val asked = DeckSettings(ready = true, way = AnswerWay.TYPED)
        val file = UserFile(
            data.copy(decks = listOf(Deck(1, "", 0, asked.encode()), Deck(9, "Travel words", 1, DeckSettings(lists = listOf(7)).encode()))),
            emptyList(), 0, emptyList(), 0,
        )
        val empty = UserData(lists = data.lists.take(2), decks = listOf(Deck(1, "", 0)))
        val once = empty.with(empty.adding(file, emptyList(), newId))
        assertEquals(asked, DeckSettings.decode(once.decks.first().settings))
        assertEquals(listOf(once.lists.last().id), DeckSettings.decode(once.decks.last().settings, false).lists, "the list has another id here")
        assertEquals(emptyList(), once.adding(file, emptyList(), newId))

        val own = DeckSettings(ready = true, fresh = 20).encode()
        val setUp = UserData(lists = data.lists.take(2), decks = listOf(Deck(1, "", 0, own)))
        assertEquals(own, setUp.with(setUp.adding(file, emptyList(), newId)).decks.first().settings, "flashcards in use here stay as they are")
    }

    @Test
    fun spellingsThatAreOneCardCountOnce() {
        val inside = listOf("裏", "裡").mapIndexed { n, t -> SavedItem(n.toLong(), 1, DictMode.MANDARIN, UserWord(WordKey(DictMode.MANDARIN, t), t, "里", "li3"), at = 1) }
        assertEquals(1, inside.wordCount { Script.SIMPLIFIED })
        assertEquals(2, inside.wordCount { Script.TRADITIONAL })
        assertEquals(0, listOf(data.items.last()).wordCount { Script.SIMPLIFIED })
    }

    @Test
    fun theNewestMarkTheMostPointsAndTheLastAnswerStay() {
        val other = UserData(
            marks = listOf(KnownMark(word(1), false, 9)), points = listOf(ReadingPoints(word(2), 6, 1)), decks = listOf(Deck(5, "", 0)),
            cards = listOf(Flashcard(word(3), 5, Memory(9.0, 2.0, 20020, 20011))),
        )
        val joined = data.with(data.adding(UserFile(other, emptyList(), 0, emptyList(), 0), answers, newId))
        assertEquals(true, joined.marks.single().known)
        assertEquals(6, joined.points.single().points)
        assertEquals(20011, joined.cards.first().memory?.last)
        assertEquals(1, joined.cards.first().deck)
    }

    @Test
    fun wordsOfACorrectedDictionaryMoveWithAllThatIsKnownOfThem() {
        val to = word(1, "new")
        val both = data.copy(marks = data.marks + KnownMark(to, false, 20), points = data.points + ReadingPoints(word(1), 3, 1), items = data.items + SavedItem(3, 1, DictMode.MANDARIN, to, at = 7))
        val moved = both.with(both.movedTo(mapOf(word(1).key to to)))
        assertEquals(listOf(KnownMark(to, false, 20)), moved.marks)
        assertEquals(listOf(word(2), to), moved.points.map { it.word })
        assertEquals(listOf(to), moved.items.mapNotNull { it.word })
    }

    @Test
    fun manyChangesAtOnceAreTheSameAsOneByOne() {
        val changes = (1..40).flatMap { listOf(UserChange.PutPoints(ReadingPoints(word(it), it, 1)), UserChange.PutMark(KnownMark(word(it), it % 2 == 0, 1))) } +
            UserChange.DropList(7) + UserChange.DropMark(word(8).key) + UserChange.PutItem(SavedItem(9, 1, DictMode.MANDARIN, word(5), at = 1)) + UserChange.DropCard(word(4).key)
        assertEquals(changes.fold(data) { d, c -> d.with(c) }, data.with(changes))
    }

    @Test
    fun theOldPronunciationLevelBecomesTheUsersLevel() {
        assertEquals(3, SettingsCodec.decode(mapOf("pronunciation_above" to "3")).hskLevel)
        assertEquals(4, SettingsCodec.decode(mapOf("pronunciation_above" to "0", "book_pronunciation_above" to "4")).hskLevel)
        assertEquals(1, SettingsCodec.decode(mapOf("pronunciation_above" to "3", "hsk_level" to "1")).hskLevel)
        assertEquals(0, SettingsCodec.decode(emptyMap()).hskLevel)
        val changed = Settings(hskLevel = 2, onlyUnknown = false, byCharacters = false, pointsToKnow = 0, keepHistory = false, wordList = 9, sentenceList = 8, bookOnlyUnknown = true, bookByCharacters = false)
        assertEquals(changed, SettingsCodec.decode(SettingsCodec.encode(changed)))
    }
}
