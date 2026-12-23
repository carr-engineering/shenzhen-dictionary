package com.szdict.recognition.ocr2

import com.szdict.recognition.OcrChar
import com.szdict.recognition.OcrLine
import com.szdict.recognition.Point
import com.szdict.recognition.Quad
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ColumnGridTest {
    private fun glyph(text: String, x: Double, y: Double, confidence: Float = 1f, size: Double = 60.0): OcrChar {
        val l = (x - size / 2).toFloat()
        val r = (x + size / 2).toFloat()
        val t = (y - size / 2).toFloat()
        val b = (y + size / 2).toFloat()
        return OcrChar(text, Quad(Point(l, t), Point(r, t), Point(r, b), Point(l, b)), confidence, emptyList())
    }

    private fun line(vararg chars: OcrChar, vertical: Boolean = false) = OcrLine(
        chars.joinToString("") { it.text },
        Quad(chars.first().box.topLeft, chars.last().box.topRight, chars.last().box.bottomRight, chars.first().box.bottomLeft),
        chars.toList(), vertical,
    )

    private val items = listOf("土家酱香饼", "千层饼", "青椒鸡蛋饼", "韭菜饼", "春卷", "现磨豆浆")

    /** The [items] as columns set to the same height, 150 apart at the top and leaning towards the middle. */
    private fun board(columnHeight: Double = 340.0): List<List<OcrChar>> = items.mapIndexed { k, item ->
        item.mapIndexed { i, c ->
            val y = columnHeight * i / (item.length - 1)
            val x = 100 + 150.0 * k
            glyph(c.toString(), x + (475 - x) * 0.35 * y / 340, 200 + y)
        }
    }

    @Test
    fun aBoardSeenAtAnAngleIsListedByItsColumns() {
        val board = board()
        val title = line(glyph("饼", 400.0, 60.0, size = 100.0), glyph("店", 505.0, 60.0, size = 100.0))
        val lines = listOf(title, line(*board.map { it.first() }.toTypedArray()), line(*board.map { it.last() }.toTypedArray())) +
            board.flatMap { it.drop(1).dropLast(1) }.map { line(it) }
        val grid = assertNotNull(ColumnGrid.find(lines))
        assertEquals(items, grid.columns.map { it.text })
        assertEquals(true, grid.columns.all { it.vertical })
        assertEquals(listOf(title), grid.rest)
    }

    @Test
    fun aGlyphReadTwiceIsListedOnceAndItsFragmentsAreDropped() {
        val board = board()
        val again = line(*board[0].drop(1).take(2).map { glyph(it.text, it.box.center.x + 6.0, it.box.center.y + 4.0, 0.8f) }.toTypedArray(), vertical = true)
        val fragment = line(glyph("1", board[0][1].box.center.x - 10.0, board[0][1].box.center.y - 20.0, 0.7f, size = 25.0))
        val lines = listOf(line(*board.map { it.first() }.toTypedArray()), again, fragment) + board.flatMap { it.drop(1) }.map { line(it) }
        val grid = assertNotNull(ColumnGrid.find(lines))
        assertEquals(items, grid.columns.map { it.text })
        assertEquals(emptyList(), grid.rest)
    }

    @Test
    fun widelySpacedRowsStayRows() {
        // As far apart down as across: nothing says that the columns are the words.
        val rows = (0 until 4).map { r -> line(*(0 until 6).map { glyph("字", 100 + 150.0 * it, 200 + 140.0 * r) }.toTypedArray()) }
        assertNull(ColumnGrid.find(rows))
    }

    @Test
    fun aLineOfCloseCharactersKeepsTheBlockInRows() {
        val board = board()
        val lines = listOf(line(*board.map { it.first() }.toTypedArray())) + board.flatMap { it.drop(1) }.map { line(it) } +
            line(*(0 until 5).map { glyph("字", 300 + 64.0 * it, 420.0) }.toTypedArray())
        assertNull(ColumnGrid.find(lines))
    }
}
