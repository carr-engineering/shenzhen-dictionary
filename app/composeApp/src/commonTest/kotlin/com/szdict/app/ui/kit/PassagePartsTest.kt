package com.szdict.app.ui.kit

import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.Reading
import com.szdict.core.api.SegmentationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class PassagePartsTest {
    private fun passage(text: String): AnalysedPassage {
        val words = text.indices.filter { text[it] !in "\r\n" }
        return AnalysedPassage(text, DictMode.MANDARIN, SegmentationMode.HANZI, 1, words.map { PassageSegment(it, 1, true, it, Reading.EMPTY, false) }, words)
    }

    @Test
    fun everyLineIsAPassageOfItsOwn() {
        val parts = passageParts(passage("你好\r\n\n中国人\n"))
        assertEquals(listOf("你好", "", "中国人", ""), parts.map { it.passage.text })
        assertEquals(listOf(0, 4, 5, 9), parts.map { it.start })
        assertEquals(listOf(0, 1, 2), parts[2].passage.segments.map { it.start })
        assertEquals(listOf(5, 6, 7), parts[2].passage.segments.map { it.entryId })
        assertEquals(listOf(0, 1, 2), parts[2].passage.coveredOffsets)
    }

    @Test
    fun aTextWithoutLineBreaksIsOnePart() {
        val whole = passage("你好中国")
        assertEquals(whole, passageParts(whole).single().passage)
    }

    @Test
    fun aLongParagraphIsDividedWhereTheLinesEnd() {
        val whole = passage("一二三四五六七\n八九十")
        val parts = passageParts(whole, lines = { _, _, start, end -> (start + 3).takeIf { it < end } })
        assertEquals(listOf("一二三", "四五六", "七", "八九十"), parts.map { it.passage.text })
        assertEquals(listOf(0, 3, 6, 8), parts.map { it.start })
        assertEquals(listOf(3, 4, 5), parts[1].passage.segments.map { it.entryId })
        assertEquals(listOf(0, 1, 2), parts[1].passage.coveredOffsets)
    }

    @Test
    fun typingKeepsTheOtherLines() {
        fun same(text: String) = passage(text).let { p -> p.copy(segments = p.segments.map { it.copy(entryId = 7) }) }
        val before = passageParts(same("你好\n中国"))
        val after = passageParts(same("你好\n中国人"), before)
        assertSame(before[0].passage, after[0].passage)
        assertNotSame(before[1].passage, after[1].passage)
    }
}
