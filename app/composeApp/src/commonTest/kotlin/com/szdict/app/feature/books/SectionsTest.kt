package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.BookText
import com.szdict.app.feature.books.format.Chapter
import com.szdict.app.feature.books.format.Sections
import com.szdict.app.feature.books.format.placeAt
import com.szdict.app.feature.books.format.position
import com.szdict.app.feature.books.format.texts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** TXT-150 */
class SectionsTest {
    private fun paragraph(text: String) = Block.Paragraph(BookText(text))
    private fun book(vararg chapters: List<Block>) = BookContent("t", "", chapters.map { Chapter("", it) })
    private val BookContent.text get() = chapters.joinToString("") { c -> c.blocks.joinToString("") { b -> b.texts.joinToString("") { it.text } } }
    private val sentence = "今天的天气非常好我们去公园。"

    @Test
    fun aTextIsCutBetweenParagraphsAndLosesNothing() {
        val whole = book(List(120) { paragraph(sentence.repeat(5)) })
        for (length in listOf(1_000, 2_000, 5_000)) {
            val cut = Sections.cut(whole, length)
            assertEquals(whole.text, cut.text)
            assertEquals(120, cut.chapters.sumOf { it.blocks.size }, "no paragraph is divided")
            assertEquals((1..cut.chapters.size).toList(), cut.chapters.map { Sections.numberOf(it.title) })
            assertTrue(cut.chapters.dropLast(1).all { it.length in length / 2..length * 5 / 4 }, cut.chapters.map { it.length }.toString())
        }
        assertEquals(whole, Sections.cut(whole, 0))
    }

    @Test
    fun aLongParagraphIsCutBetweenSentences() {
        val whole = book(listOf(paragraph(sentence.repeat(600))))
        val cut = Sections.cut(whole, 2_000)
        assertEquals(whole.text, cut.text)
        assertTrue(cut.chapters.size in 4..5, "${cut.chapters.size}")
        assertTrue(cut.chapters.all { it.length % sentence.length == 0 }, "whole sentences")
    }

    @Test
    fun booksWithChaptersAndShortTextsStayAsTheyAre() {
        val long = List(60) { paragraph(sentence.repeat(5)) }
        assertFalse(Sections.canCut(book(long, long)))
        assertFalse(Sections.canCut(book(listOf(paragraph(sentence)))))
    }

    @Test
    fun aPlaceStaysInEveryDivision() {
        val whole = book(List(120) { paragraph(sentence.repeat(5)) })
        val cut = Sections.cut(whole, 1_000)
        for (at in listOf(0, 1, 999, 1_001, 4_321, whole.length - 1)) {
            assertEquals(at, cut.position(cut.placeAt(at)))
            assertEquals(at, whole.position(whole.placeAt(cut.position(cut.placeAt(at)))))
        }
    }
}
