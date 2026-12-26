package com.szdict.app.feature.ocr

import com.szdict.core.api.DictMode
import com.szdict.recognition.OcrLine
import com.szdict.recognition.Point
import com.szdict.recognition.Quad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoTextTest {
    private fun line(text: String, x: Float, y: Float, size: Float = 20f, vertical: Boolean = false): OcrLine {
        val w = if (vertical) size else text.length * size
        val h = if (vertical) text.length * size else size
        return OcrLine(text, Quad(Point(x, y), Point(x + w, y), Point(x + w, y + h), Point(x, y + h)), emptyList(), vertical)
    }

    private fun photo(vararg lines: OcrLine, shown: List<String> = lines.map { it.text }) =
        PhotoText(ReviewText(shown, shown.map { null }, DictMode.MANDARIN, 1), lines.toList())

    private fun PhotoText.read() = sentences.map(::textOf)

    @Test
    fun aSentenceGoesOnOverTheLinesOfAParagraph() {
        val p = photo(line("前人栽树，后人乘凉。这棵大树的", 0f, 0f), line("树根很深。", 0f, 28f))
        assertEquals(listOf("前人栽树，后人乘凉。", "这棵大树的树根很深。"), p.read())
        assertEquals(listOf(LinePart(0, 10, 15), LinePart(1, 0, 5)), p.parts(p.sentences[1]))
        // The review's text has a line break between them; 树根 is behind it.
        val offset = p.review.lineStart(1)
        assertEquals(p.sentences[1], p.sentenceAt(p.indexOf(offset)))
        assertEquals(offset, p.offsetOf(p.indexOf(offset)))
    }

    @Test
    fun aHeadingAndTheItemsOfAMenuEndWithTheirLines() {
        val heading = photo(line("故乡", 0f, 0f, 40f), line("我冒了严寒，回到相隔二千余里的", 0f, 60f), line("故乡去。", 0f, 88f))
        assertEquals(listOf("故乡", "我冒了严寒，回到相隔二千余里的故乡去。"), heading.read())
        assertEquals(listOf("牛肉面", "炒青菜", "米饭"), photo(line("牛肉面", 0f, 0f), line("炒青菜", 0f, 28f), line("米饭", 0f, 56f)).read())
    }

    @Test
    fun columnsAreLinesToo() {
        val p = photo(line("我冒了严寒，回到相隔二千余", 60f, 0f, vertical = true), line("里的故乡去。", 32f, 0f, vertical = true))
        assertEquals(listOf("我冒了严寒，回到相隔二千余里的故乡去。"), p.read())
    }

    @Test
    fun latinWordsKeepTheirSpace() {
        val a = line("Please keep your belongings with", 0f, 0f)
        val b = line("you at all times", 0f, 28f)
        assertTrue(PhotoText.runsOn(a, b))
        assertEquals("Please keep your belongings with you at all times", photo(a, b).text)
    }

    @Test
    fun linesOfOtherColumnsAndSizesAreNotJoined() {
        val a = line("这一行很长很长很长很长，没有完", 0f, 0f)
        assertFalse(PhotoText.runsOn(a, line("另一栏的字也很长很长很长，好", 400f, 0f)))
        assertFalse(PhotoText.runsOn(a, line("很远的一行也很长很长很长，好", 0f, 200f)))
        assertFalse(PhotoText.runsOn(line("短的，", 0f, 0f), line("这一行很长很长很长很长，没有完", 0f, 28f)))
    }

    @Test
    fun aTranslationUnderItsOriginalIsReadInItsOwnLanguage() {
        val p = photo(line("请保持安全出口畅通无阻，谢谢合作", 0f, 0f), line("PLEASE KEEP THE", 0f, 28f), line("EXIT CLEAR", 0f, 56f))
        assertEquals(listOf(true, false), p.sentences.map(p::chinese).distinct())
        assertEquals("请保持安全出口畅通无阻，谢谢合作", p.read().first())
    }

    @Test
    fun anEmptyPhotoReadsNothing() {
        val p = photo()
        assertEquals(emptyList(), p.sentences)
        assertEquals(null, p.sentenceAt(0))
        assertEquals(0, p.offsetOf(3))
    }
}
