package com.szdict.recognition.ocr2

import com.szdict.recognition.OcrChar
import com.szdict.recognition.OcrLine
import com.szdict.recognition.Quad
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Finds a board set in columns whose first characters line up as rows, such as a menu
 *
 *     土 千 青
 *     家 层 椒
 *     饼 饼 饼
 *
 * and lists it as its columns. The detector reports rows, pieces of columns and single glyphs of such a
 * board, so its lines say nothing about words.
 *
 * The longest widely spaced row gives the columns. Seen at an angle, columns lean, and lean differently
 * from left to right: the two leans that bring every other glyph closest under a glyph of that row are
 * searched for. The board is read down only when the glyphs are clearly closer together down the
 * columns than along the rows, and when no line of closely set characters of the same size runs across it.
 */
internal object ColumnGrid {
    private class Glyph(val char: OcrChar) {
        val x = char.box.center.x.toDouble()
        val y = char.box.center.y.toDouble()
        val width = (length(char.box, 0, 1) + length(char.box, 3, 2)) / 2
        val height = (length(char.box, 0, 3) + length(char.box, 1, 2)) / 2
        /** In a widely spaced line a character's box is as long as the spacing: the shorter side is the glyph's. */
        val size = min(width, height)
        /** Position of the glyph's column in the first row, set by the search. */
        var column = -1
    }

    /** The columns found (left to right) and the lines they do not cover. */
    class Result(val columns: List<OcrLine>, val rest: List<OcrLine>)

    private const val MIN_COLUMNS = 4
    /** Distance of a row's glyphs, in glyph sizes, from which it is widely spaced. */
    private const val WIDE = 1.5
    /** Glyph sizes of one board differ by at most this factor. */
    private const val SAME_SIZE = 1.7
    /** Largest distance of a glyph from its column, in column distances. */
    private const val MAX_OFFSET = 0.33
    /** Share of the glyphs under the row that must belong to a column. */
    private const val MIN_SHARE = 0.85
    /** Distance of the closest glyphs of a column over the distance of the columns. */
    private const val MAX_DISTANCE = 0.65
    private const val LEANS = 25
    private const val MAX_LEAN = 0.6

    fun find(lines: List<OcrLine>): Result? {
        val seed = lines.filter { !it.vertical && it.chars.size >= MIN_COLUMNS && it.chars.all { c -> isHan(c.text) } && wide(it) }
            .sortedWith(compareByDescending<OcrLine> { it.chars.size }.thenBy { it.box.center.y }).firstOrNull() ?: return null
        val size = median(seed.chars.map { Glyph(it).size })
        fun sameSize(line: OcrLine): Boolean = median(line.chars.map { Glyph(it).size }).let { it <= size * SAME_SIZE && it >= size / SAME_SIZE }
        // The first row of the board: the topmost of the rows as long as the seed.
        val first = lines.filter { !it.vertical && it.chars.size == seed.chars.size && it.chars.all { c -> isHan(c.text) } && wide(it) && sameSize(it) }.minByOrNull { it.box.center.y }!!
        val top = first.chars.map(::Glyph).sortedBy { it.x }
        val pitch = median(top.zipWithNext { a, b -> b.x - a.x })
        if (pitch <= 0.0) return null

        fun rowY(x: Double): Double {
            val k = top.indexOfLast { it.x <= x }.coerceIn(0, top.size - 2)
            return top[k].y + (top[k + 1].y - top[k].y) * (x - top[k].x) / (top[k + 1].x - top[k].x)
        }
        val left = top.first().x - pitch
        val right = top.last().x + pitch
        // Everything of the board's size below the first row, down to the first large vertical gap.
        val board = ArrayList<OcrLine>()
        var bottom = top.maxOf { it.y } + size / 2
        for (line in lines.filter { it !== first && it.chars.isNotEmpty() }.sortedBy { l -> l.chars.minOf { it.box.center.y } }) {
            val glyphs = line.chars.map(::Glyph)
            if (glyphs.any { it.x < left || it.x > right || it.y < rowY(it.x) + size / 2 }) continue
            if (glyphs.minOf { it.y - it.height / 2 } > bottom + 3 * size) break
            if (!sameSize(line) || line.chars.none { isHan(it.text) }) continue
            // Words run across this block.
            if (!line.vertical && line.chars.size > 1 && !wide(line)) return null
            board.add(line)
            bottom = max(bottom, glyphs.maxOf { it.y + it.height / 2 })
        }
        // The same glyph may have been read in a row and in a column: the surer reading stays.
        val below = ArrayList<Glyph>()
        for (glyph in board.flatMap { it.chars }.filter { isHan(it.text) }.map(::Glyph).sortedByDescending { it.char.confidence }) {
            if (below.none { abs(it.x - glyph.x) < size * .6 && abs(it.y - glyph.y) < size * .6 }) below.add(glyph)
        }
        if (below.size < top.size) return null

        // Leans (x per y) at the first and the last column.
        val span = top.last().x - top.first().x
        fun origin(g: Glyph, a: Double, b: Double): Double {
            var x = g.x
            // The first row is nearly level, so its height under the glyph's column converges at once.
            repeat(2) {
                val y = g.y - rowY(x)
                // g.x = x + (a + (b - a) * (x - x0) / span) * y
                x = (g.x - a * y + (b - a) * top.first().x / span * y) / (1 + (b - a) / span * y)
            }
            return x
        }
        fun nearest(x: Double): Int = top.indices.minByOrNull { abs(top[it].x - x) }!!
        var bestCost = Double.MAX_VALUE
        var bestA = 0.0
        var bestB = 0.0
        for (i in 0 until LEANS) for (j in 0 until LEANS) {
            val a = MAX_LEAN * (2.0 * i / (LEANS - 1) - 1)
            val b = MAX_LEAN * (2.0 * j / (LEANS - 1) - 1)
            var cost = 0.02 * (abs(a) + abs(b))
            for (g in below) {
                val x = origin(g, a, b)
                val d = min(abs(top[nearest(x)].x - x) / pitch, 0.5)
                cost += d * d / below.size
                if (cost >= bestCost) break
            }
            if (cost < bestCost) { bestCost = cost; bestA = a; bestB = b }
        }
        val columns = top.map { arrayListOf(it) }
        for (g in below) {
            val x = origin(g, bestA, bestB)
            val k = nearest(x)
            if (abs(top[k].x - x) > MAX_OFFSET * pitch) continue
            g.column = k
            columns[k].add(g)
        }
        if (below.count { it.column >= 0 } < MIN_SHARE * below.size) return null
        if (columns.count { it.size > 1 } < MIN_SHARE * columns.size) return null
        columns.forEach { it.sortBy { g -> g.y } }

        val down = columns.flatMap { c -> c.zipWithNext { a, b -> b.y - a.y } }
        if (quarter(down) > MAX_DISTANCE * pitch) return null

        val found = columns.map { column ->
            val a = column.first().char.box
            val b = column.last().char.box
            OcrLine(column.joinToString("") { it.char.text }, Quad(a.topLeft, a.topRight, b.bottomRight, b.bottomLeft), column.map { it.char }, vertical = true)
        }
        // Lines of the board, and fragments read on top of its glyphs, are replaced; anything else stays.
        val glyphs = columns.flatten()
        val rest = lines.filter { line ->
            line !== first && line !in board && line.chars.any { c ->
                val p = c.box.center
                glyphs.none { abs(it.x - p.x) < it.width * .6 && abs(it.y - p.y) < it.height * .6 }
            }
        }
        return Result(found, rest + board.flatMap { line -> line.chars.filter { c -> !isHan(c.text) || below.any { it.char === c && it.column < 0 } }.map { single(it) } })
    }

    private fun single(char: OcrChar) = OcrLine(char.text, char.box, listOf(char))

    private fun wide(line: OcrLine): Boolean {
        val glyphs = line.chars.map(::Glyph)
        if (glyphs.size < 2) return true
        val gaps = glyphs.zipWithNext { a, b -> abs(b.x - a.x) }
        return gaps.min() >= WIDE * median(glyphs.map { it.size })
    }

    private fun length(q: Quad, a: Int, b: Int): Double {
        val p = q.points
        return kotlin.math.hypot((p[a].x - p[b].x).toDouble(), (p[a].y - p[b].y).toDouble())
    }

    private fun median(values: List<Double>): Double = values.sorted()[values.size / 2]
    private fun quarter(values: List<Double>): Double = values.sorted()[values.size / 4]

    private fun isHan(text: String): Boolean = text.isNotEmpty() && (text[0] in '\u3400'..'\u9FFF' || text[0] in '\uD840'..'\uD88F')
}
