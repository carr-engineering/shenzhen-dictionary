package com.szdict.core.user

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.szdict.core.api.DictMode
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class FileUserStoreTest {
    private val folder = createTempDirectory("user").toFile()
    private var day = 20_000
    private fun store() = FileUserStore(folder.path, JavaUserFiles, { day })

    @AfterTest
    fun clean() { folder.deleteRecursively() }

    private fun word(n: Int, mode: DictMode = DictMode.MANDARIN) = UserWord(WordKey(mode, "key$n"), "傳$n", "传$n", "chuan2")

    private val everything = listOf(
        UserChange.PutSearch(PastSearch(DictMode.MANDARIN, "你好", 5, 2)),
        UserChange.PutOpened(OpenedWord(word(1), 6)),
        UserChange.PutList(SavedList(1, "", ListTakes.WORDS, true, 0)),
        UserChange.PutList(SavedList(2, "Trip", ListTakes.BOTH, false, 1)),
        UserChange.PutItem(SavedItem(1, 1, DictMode.MANDARIN, word(1), at = 7)),
        UserChange.PutItem(SavedItem(2, 2, DictMode.CANTONESE, sentence = "你好嗎？", source = "Reading", at = 8)),
        UserChange.PutMark(KnownMark(word(1), true, 9)),
        UserChange.PutMark(KnownMark(word(1, DictMode.CANTONESE), false, 10)),
        UserChange.PutPoints(ReadingPoints(word(2), 4, 20_000)),
        UserChange.PutFinished(FinishedChapter("book", DictMode.MANDARIN, 0, 2000, 20_000)),
        UserChange.PutDeck(Deck(1, "", 0, "{}", "")),
        UserChange.PutCard(Flashcard(word(1), 1, Memory(2.3, 5.1, 20_002, 20_000, true, 3), CardPlace.PUT_ASIDE)),
        UserChange.PutCard(Flashcard(word(2), 1)),
    )

    @Test
    fun whatIsWrittenIsThereAfterTheAppIsKilled() = runBlocking {
        store().write(everything)   // never closed, as when the system ends the app right after a tap
        val expected = everything.fold(UserData(), UserData::with)
        val read = store().load()
        assertEquals(expected.copy(marks = read.marks, cards = read.cards), read)
        assertEquals(expected.marks.toSet(), read.marks.toSet())
        assertEquals(expected.cards.toSet(), read.cards.toSet())
    }

    @Test
    fun aGroupOfChangesIsWrittenWholeOrNotAtAll() = runBlocking {
        val s = store()
        s.write(listOf(UserChange.PutValue("hsk_level", "2")))
        assertFailsWith<Exception> {
            s.write(object : AbstractList<UserChange>() {
                override val size = 3
                override fun get(index: Int): UserChange = if (index < 2) UserChange.PutMark(KnownMark(word(index), true, 1)) else error("the third change fails")
            })
        }
        assertEquals(UserData(), s.load())
        assertEquals(mapOf("hsk_level" to "2"), s.values())
        s.close()
    }

    @Test
    fun answersAreKeptInOrderAndCanBeTakenBack() = runBlocking {
        val s = store()
        val a = CardAnswer(word(1).key, 10, 20_000, AnswerWay.TYPED, Grade.AGAIN, true)
        val b = CardAnswer(word(1).key, 20, 20_000, AnswerWay.SAID, Grade.GOOD, false)
        s.write(listOf(UserChange.PutAnswer(a), UserChange.PutAnswer(b)))
        assertEquals(listOf(a, b), s.answers())
        s.write(listOf(UserChange.DropAnswer(b.word, b.at)))
        assertEquals(listOf(a), s.answers())
        s.close()
    }

    @Test
    fun aDamagedFileIsSetAsideAndTheNewestCopyTakesItsPlace() = runBlocking {
        store().apply { write(everything); close() }
        day++
        store().apply { load(); close() }   // the copy of the next day has everything
        File(folder, "user.db").writeBytes(ByteArray(9000) { (it % 251).toByte() })
        val s = store()
        assertEquals(2, s.load().marks.size)
        assertEquals(FileUserStore.Repair.FROM_COPY, s.repaired)
        assertTrue(File(folder, "user-damaged.db").isFile)
        s.close()
    }

    @Test
    fun withEveryCopyDamagedTheDataStartsAfresh() = runBlocking {
        store().apply { write(everything); close() }
        File(folder, "user.db").writeText("no database, but long enough to be looked at as one".repeat(20))
        File(folder, "copies").listFiles()!!.forEach { it.writeText("neither is this one".repeat(50)) }
        val s = store()
        assertEquals(UserData(), s.load())
        assertEquals(FileUserStore.Repair.FROM_SCRATCH, s.repaired)
        s.write(everything)
        assertEquals(2, s.load().marks.size)
        s.close()
    }

    @Test
    fun threeDailyCopiesStay() = runBlocking {
        repeat(6) { store().apply { load(); close() }; day++ }
        assertEquals(setOf("user-20003.db", "user-20004.db", "user-20005.db"), File(folder, "copies").list()!!.toSet())
        assertNull(store().repaired)
    }

    @Test
    fun aFileOfANewerAppIsReadAndLeftAlone() = runBlocking {
        store().apply { write(everything); close() }
        BundledSQLiteDriver().open(File(folder, "user.db").path).apply {
            execSQL("ALTER TABLE known_mark ADD COLUMN why TEXT")
            execSQL("PRAGMA user_version = 99")
            close()
        }
        val s = store()
        assertEquals(2, s.load().marks.size)
        assertNull(s.repaired)
        s.write(listOf(UserChange.PutMark(KnownMark(word(3), true, 11))))
        assertEquals(3, s.load().marks.size)
        s.close()
    }

    @Test
    fun clearingAllLeavesTheSettings() = runBlocking {
        val s = store()
        s.write(everything + UserChange.PutValue("hsk_level", "3"))
        s.write(listOf(UserChange.ClearAll))
        assertEquals(UserData(), s.load())
        assertEquals("3", s.values()["hsk_level"])
        s.close()
    }
}
