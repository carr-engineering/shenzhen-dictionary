package com.szdict.app.feature.books

import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BookLibraryTest {
    @Test
    fun libraryFileKeepsEverything() {
        val book = BookRecord(
            "a.epub", "红楼梦", "曹雪芹", true, CoverKind.PICTURE, 0x123456, 5, 7, BookPlace(3, 12, 40), 0.25f,
            ScriptVariant.TRADITIONAL_TW, ScriptVariant.SIMPLIFIED_PHRASES, listOf(1, 2, 3, 4, 5, 6, 7, 8), setOf(0, 3), -99L,
            listOf(9, 8, 7, 6, 5, 4, 3, 2), 3, 2000,
        )
        val read = LibraryJson.read(LibraryJson.write(listOf(book, BookRecord("b.txt", "B", chinese = false)), setOf("sample:x")))
        assertEquals(book, read.books[0])
        assertEquals(false, read.books[1].chinese)
        assertEquals(setOf("sample:x"), read.hiddenSamples)
        assertTrue(LibraryJson.read("{broken").books.isEmpty())
        assertTrue(LibraryJson.read("""{"books":[{"file":"../x"},{"title":"y"},3]}""").books.isEmpty())
    }

    @Test
    fun wordsToStudyAreTheOnesAboveTheLevel() {
        assertNull(BookRecord("a", "a").wordsToStudy(3), "not counted yet")
        val words = listOf(StudyWord("a", 6, 1, listOf(1), own = 1), StudyWord("b", 3, 4, listOf(2), own = 4), StudyWord("c", 2, 3, listOf(3)), StudyWord("d", 1, 6, listOf(4), own = 6))
        val numbers = StudyNumbers(words, emptyList(), 1)
        val book = BookRecord("a", "a", repeated = numbers.ownLevels())
        // c has no level of its own, only its characters have one: no level makes it known.
        for (level in 1..6) assertEquals(numbers.words.count { it.count > 1 && (it.own ?: 8) > level }, book.wordsToStudy(level), "level $level")
        assertEquals(1, book.copy(otherwiseKnown = 1).wordsToStudy(1))
    }

    @Test
    fun aRemovedSampleKeepsItsPlaceInTheFile() {
        val sample = BookSamples.all.first().copy(place = BookPlace(0, 4, 2), progress = 0.4f, opened = 9)
        val read = LibraryJson.read(LibraryJson.write(listOf(sample), setOf(sample.file)))
        assertEquals(sample, read.books.single())
        assertEquals(setOf(sample.file), read.hiddenSamples)
    }

    @Test
    fun samplesOfAnOlderLibraryGetTheirPicture() {
        val sample = BookSamples.all.first().copy(cover = CoverKind.TITLE)
        val now = LibraryJson.write(listOf(sample, BookRecord("a.txt", "a")), emptySet())
        assertEquals(CoverKind.TITLE, LibraryJson.read(now).books[0].cover)
        val before = LibraryJson.read(now.replace("\"version\":2", "\"version\":1")).books
        assertEquals(listOf(CoverKind.FILE, CoverKind.TITLE), before.map { it.cover })
    }

    @Test
    fun scriptFollowsTheAppUntilTheUserChooses() {
        val book = BookRecord("a", "a", source = ScriptVariant.TRADITIONAL_HK)
        assertEquals(ScriptVariant.SIMPLIFIED, book.conversion(Script.SIMPLIFIED, DictMode.MANDARIN)?.target)
        assertNull(book.conversion(Script.TRADITIONAL, DictMode.MANDARIN))
        assertEquals(ScriptVariant.TRADITIONAL_HK, BookRecord("a", "a", source = ScriptVariant.SIMPLIFIED).conversion(Script.TRADITIONAL, DictMode.CANTONESE)?.target)
        // "As in the file" is the source chosen as the target.
        assertNull(book.copy(target = ScriptVariant.TRADITIONAL_HK).conversion(Script.SIMPLIFIED, DictMode.MANDARIN))
        assertEquals(ScriptVariant.SIMPLIFIED_PHRASES, book.copy(target = ScriptVariant.SIMPLIFIED_PHRASES).conversion(Script.TRADITIONAL, DictMode.MANDARIN)?.target)
        assertNull(BookRecord("a", "a").conversion(Script.TRADITIONAL, DictMode.MANDARIN))
    }

    @Test
    fun fileNames() {
        assertEquals("a_b.epub", freeFileName("a/b.epub".replace('/', ':'), emptyList()))
        assertEquals("呐喊 (3).txt", freeFileName("呐喊.txt", listOf("呐喊.txt", "呐喊 (2).TXT")))
        assertEquals("book", freeFileName("...", emptyList()))
    }

    @Test
    fun coverColoursCarryWhiteLetters() {
        val white = IntArray(900) { 0xFFFFFFFF.toInt() }
        val red = IntArray(300) { 0xFFE03020.toInt() }
        val blue = IntArray(200) { 0xFF102060.toInt() }
        val colors = paletteOf(white + red + blue)
        assertTrue(colors.size in 2..5)
        assertTrue(colors[0] shr 16 > (colors[0] and 0xFF), "the red part leads: ${colors[0].toString(16)}")
        assertTrue(0x102060 in colors)
    }
}
