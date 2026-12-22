package com.szdict.app.feature.entry.practice

import engineering.carr.hanzianimator.core.GlyphPoint
import engineering.carr.hanzianimator.core.OutlineCommand
import engineering.carr.hanzianimator.core.StrokeOrder
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One character block of the sheet: each distinct Han character of the word that has strokes. */
class SheetChar(val ch: String, val order: StrokeOrder, val reading: String, val tone: Int, val gloss: String)

/** Everything a practice sheet shows (MED-090), read from the on-device dictionary (MED-092). */
class PracticeSheet(
    val mandarin: Boolean,
    val word: String,
    /** Display syllable and tone (Mandarin 1–5, Cantonese 1–6, 0 unknown). */
    val syllables: List<Pair<String, Int>>,
    val senses: List<String>,
    val level: Int?,
    /** Part-of-speech names in English (`verb`, `noun`). */
    val pos: List<String>,
    /** The word page the QR code opens. */
    val url: String,
    val chars: List<SheetChar>,
    /** Strokes of every character of the word, for the header, the word rows and Han in running text. */
    val glyphs: Map<String, StrokeOrder>,
) {
    val reading: String get() = syllables.joinToString(if (mandarin) "" else " ") { it.first }
    val title: String get() = "$word · stroke order practice · Shenzhen Dictionary"
}

enum class SheetPaper(val width: Float, val height: Float) { A4(210f, 297f), LETTER(215.9f, 279.4f) }

/**
 * The practice sheet's layout and drawing: the word page service's practice_sheet.py (itself the
 * reviewed prototype), ported line for line so a sheet printed from the app matches one from
 * szdict.com. Han characters are drawn from their stroke outlines, everything else with Source Sans 3.
 */
object PracticeSheetRenderer {
    fun render(sheet: PracticeSheet, paper: SheetPaper, canvas: SheetCanvas) {
        val w = paper.width
        val h = paper.height
        val p = Painter(canvas, sheet, h)
        val gridW = COLS * CELL
        val x = (w - gridW) / 2
        val bottom = h - TOP - BOTTOM - QR - 7f
        val heights = sheet.chars.map { charHeight(it.order.strokeCount, x + gridW - (x + 29f)) }
        val layout = plan(heights, wordLength(sheet), bottom - HEAD_H, bottom)
        layout.forEachIndexed { n, (page, extra, rows) ->
            canvas.beginPage()
            canvas.fill(SheetPath().apply { rect(0f, 0f, w, h) }, WHITE)
            p.dy = TOP
            var y = 0f
            if (n == 0) y = drawHeader(p, sheet, x, gridW)
            page.forEachIndexed { j, i ->
                p.dy = TOP + y
                y += drawChar(p, sheet, sheet.chars[i], x, gridW, extra[j]) + GAP
            }
            if (rows > 0) {
                p.dy = TOP + y
                drawWord(p, sheet, x, rows)
            }
            p.dy = 0f
            drawFooter(p, sheet, x, gridW, n + 1, layout.size)
            canvas.endPage()
        }
    }

    /** Pages the sheet takes, for the print dialog. */
    fun pageCount(sheet: PracticeSheet, paper: SheetPaper): Int {
        val gridW = COLS * CELL
        val x = (paper.width - gridW) / 2
        val bottom = paper.height - TOP - BOTTOM - QR - 7f
        val heights = sheet.chars.map { charHeight(it.order.strokeCount, x + gridW - (x + 29f)) }
        return plan(heights, wordLength(sheet), bottom - HEAD_H, bottom).size
    }

    private fun wordLength(sheet: PracticeSheet) = codePoints(sheet.word).size

    // ------------------------------------------------------------ look (Ink & brick)

    private const val WHITE = 0xFFFFFFFFL
    private const val INK = 0xFF221F1AL
    private const val MUTED = 0xFF6F695EL
    private const val FAINT = 0xFF8A857CL
    private const val LINE = 0xFFD3CBBCL
    private const val GUIDE = 0xFFDDD6C8L
    private const val TRACE = 0xFFCFC8BBL
    private const val DONE = 0xFFA39B8CL
    private const val FUTURE = 0xFFEEE9DFL
    private const val BRICK = 0xFFA53A2BL
    private val MANDARIN_TONES = mapOf(1 to 0xFFB3382CL, 2 to 0xFFB07514L, 3 to 0xFF33803FL, 4 to 0xFF2B5F9EL, 5 to FAINT)
    private val CANTONESE_TONES = mapOf(1 to 0xFFB3382CL, 2 to 0xFFB07514L, 3 to 0xFF33803FL, 4 to 0xFF2B5F9EL, 5 to 0xFF7A5A24L, 6 to 0xFF5A6478L, 0 to FAINT)
    private val LEVELS = longArrayOf(0xFF33803FL, 0xFF1F7F74L, 0xFF2B5F9EL, 0xFF5D4D9CL, 0xFF9C3F74L, 0xFFB3382CL, 0xFF7A5A24L)
    private const val PAD = 70f
    private const val PT = 25.4f / 72f

    private fun toneColor(sheet: PracticeSheet, tone: Int) = (if (sheet.mandarin) MANDARIN_TONES else CANTONESE_TONES)[tone] ?: FAINT

    // ------------------------------------------------------------ layout (mm from the page top)

    private const val COLS = 10
    private const val CELL = 18f
    private const val TOP = 11f
    private const val BOTTOM = 10f
    private const val QR = 13f
    private const val GAP = 7f
    private const val WORD_ROWS_MAX = 4
    private const val HEAD_H = 26f

    private fun wordHeight(rows: Int) = 5f + rows * CELL + (rows - 1) * 2f

    internal data class PagePlan(val blocks: List<Int>, val extra: List<Int>, val wordRows: Int)

    /** practice_sheet.py's plan(): blocks never split, the word rows on the last page (MED-091). */
    internal fun plan(heights: List<Float>, wordLen: Int, availFirst: Float, availRest: Float): List<PagePlan> {
        val pages = mutableListOf<MutableList<Int>>()
        var cur = mutableListOf<Int>()
        var used = 0f
        heights.forEachIndexed { i, h ->
            val avail = if (pages.isEmpty()) availFirst else availRest
            if (cur.isNotEmpty() && used + GAP + h > avail) {
                pages += cur
                cur = mutableListOf()
                used = 0f
            }
            used += (if (cur.isNotEmpty()) GAP else 0f) + h
            cur += i
        }
        pages += cur
        var withWord = wordLen > 1
        if (withWord) {
            val avail = if (pages.size == 1) availFirst else availRest
            val last = pages.last()
            val lastUsed = last.sumOf { heights[it].toDouble() }.toFloat() + GAP * (last.size - 1)
            if (lastUsed + GAP + wordHeight(1) > avail) {
                if (pages.size == 1) withWord = false
                else pages += if (last.size > 1) mutableListOf(last.removeAt(last.lastIndex)) else mutableListOf()
            }
        }
        return pages.mapIndexed { n, page ->
            val avail = if (n == 0) availFirst else availRest
            var spare = avail - page.sumOf { heights[it].toDouble() }.toFloat() - GAP * max(page.size - 1, 0)
            val extra = IntArray(page.size)
            var rows = 0
            if (withWord && n == pages.lastIndex) {
                spare -= (if (page.isNotEmpty()) GAP else 0f) + wordHeight(1)
                rows = 1
                while (rows < WORD_ROWS_MAX && spare >= CELL + 2f) {
                    rows++
                    spare -= CELL + 2f
                }
            }
            var k = 0
            while (page.isNotEmpty() && spare >= CELL) {
                extra[page.size - 1 - k % page.size]++
                spare -= CELL
                k++
            }
            if (rows > 0 && page.isEmpty()) {
                while (spare >= CELL + 2f) {
                    rows++
                    spare -= CELL + 2f
                }
            }
            PagePlan(page.toList(), extra.toList(), rows)
        }
    }

    private class Strip(val step: Float, val perLine: Int, val lines: Int)

    private fun stripGeometry(n: Int, avail: Float): Strip {
        val gap = 1f
        var step = 13f
        if (n > ((avail + gap) / (step + gap)).toInt()) step = 12f
        val maxLine = max(((avail + gap) / (step + gap)).toInt(), 1)
        val lines = (n + maxLine - 1) / maxLine
        return Strip(step, (n + lines - 1) / lines, lines)
    }

    private fun charHeight(strokes: Int, avail: Float, extra: Int = 0): Float {
        val s = stripGeometry(strokes, avail)
        val top = max(24f, 7.6f + s.lines * (s.step + 3.4f) - 1f) + 4f
        return top + (3 + extra) * CELL
    }

    // ------------------------------------------------------------ drawing

    private class Painter(val c: SheetCanvas, val sheet: PracticeSheet, val pageHeight: Float) {
        var dy = 0f

        fun baseline(top: Float, lineHeight: Float, font: SheetFont, sizePt: Float): Float {
            val asc = c.ascent(font)
            val content = (asc - c.descent(font)) * sizePt * PT
            return top + (lineHeight - content) / 2 + asc * sizePt * PT
        }

        /** Appends [order]'s stroke [i] to [path], mapped by (x, y) + glyph · k. */
        fun outline(path: SheetPath, order: StrokeOrder, i: Int, ox: Float, oy: Float, k: Float) {
            val o = order.strokes[i].outline
            var c = 0
            var cx = 0f
            var cy = 0f
            for (n in 0 until o.commandCount) {
                when (o.commandAt(n)) {
                    OutlineCommand.MOVE -> {
                        cx = o.coordinateAt(c); cy = o.coordinateAt(c + 1); c += 2
                        path.moveTo(ox + cx * k, oy + cy * k)
                    }
                    OutlineCommand.LINE -> {
                        cx = o.coordinateAt(c); cy = o.coordinateAt(c + 1); c += 2
                        path.lineTo(ox + cx * k, oy + cy * k)
                    }
                    OutlineCommand.QUAD -> {
                        val qx = o.coordinateAt(c); val qy = o.coordinateAt(c + 1)
                        val x = o.coordinateAt(c + 2); val y = o.coordinateAt(c + 3); c += 4
                        path.cubicTo(
                            ox + (cx + 2f / 3f * (qx - cx)) * k, oy + (cy + 2f / 3f * (qy - cy)) * k,
                            ox + (x + 2f / 3f * (qx - x)) * k, oy + (y + 2f / 3f * (qy - y)) * k,
                            ox + x * k, oy + y * k,
                        )
                        cx = x; cy = y
                    }
                    OutlineCommand.CUBIC -> {
                        val v = FloatArray(6) { o.coordinateAt(c + it) }; c += 6
                        path.cubicTo(ox + v[0] * k, oy + v[1] * k, ox + v[2] * k, oy + v[3] * k, ox + v[4] * k, oy + v[5] * k)
                        cx = v[4]; cy = v[5]
                    }
                    OutlineCommand.CLOSE -> path.close()
                }
            }
        }

        /** [order] in a [size] mm square at (x, y), as the prototype's viewBox (−PAD … 1024 + PAD). */
        fun glyph(order: StrokeOrder, x: Float, y: Float, size: Float, fill: Long = INK, upto: Int? = null, opacity: Float = 1f) {
            val k = size / (1024f + 2 * PAD)
            val ox = x + PAD * k
            val oy = y + dy + PAD * k
            // One fill per stroke: strokes overlap, and their outlines may wind either way.
            for (i in order.strokes.indices) {
                val path = SheetPath()
                outline(path, order, i, ox, oy, k)
                val color = when {
                    upto == null -> fill
                    i < upto -> DONE
                    i == upto -> INK
                    else -> FUTURE
                }
                c.fill(path, color, opacity)
            }
            if (upto != null && upto < order.strokeCount) direction(order.strokes[upto].median, ox, oy, k)
        }

        /** A start ring on the new stroke and a thin arrow beside it, in brick (glyph units, y down). */
        fun direction(pts: List<GlyphPoint>, ox: Float, oy: Float, k: Float) {
            if (pts.isEmpty()) return
            val seg = (0 until pts.size - 1).map { hypot(pts[it + 1].x - pts[it].x, pts[it + 1].y - pts[it].y) }
            val total = seg.sum().takeIf { it > 0f } ?: 1f
            val want = max(total * 0.7f, min(total, 160f))
            val path = mutableListOf(pts[0].x to pts[0].y)
            var run = 0f
            for ((i, s) in seg.withIndex()) {
                if (run + s >= want) {
                    val t = if (s > 0f) (want - run) / s else 0f
                    path += (pts[i].x + (pts[i + 1].x - pts[i].x) * t) to (pts[i].y + (pts[i + 1].y - pts[i].y) * t)
                    break
                }
                path += pts[i + 1].x to pts[i + 1].y
                run += s
            }
            // Beside the stroke, to its left as drawn (the prototype's offset, y down).
            var shifted = path.mapIndexed { i, (px, py) ->
                val a = path[max(i - 1, 0)]
                val b = path[min(i + 1, path.lastIndex)]
                val dx = b.first - a.first
                val dyv = b.second - a.second
                val ln = hypot(dx, dyv).takeIf { it > 0f } ?: 1f
                (px + dyv / ln * 95f) to (py - dx / ln * 95f)
            }
            if (shifted.size > 2) shifted = shifted.drop(1)
            if (shifted.size < 2) shifted = listOf(shifted[0], shifted[0])
            val (x0, y0) = shifted[shifted.size - 2]
            val (x1, y1) = shifted.last()
            val ang = atan2(y1 - y0, x1 - x0)
            val a1 = (x1 - 60f * cos(ang - .55f)) to (y1 - 60f * sin(ang - .55f))
            val a2 = (x1 - 60f * cos(ang + .55f)) to (y1 - 60f * sin(ang + .55f))
            for (line in listOf(shifted, listOf(a1, x1 to y1, a2))) {
                val p = SheetPath()
                p.moveTo(ox + line[0].first * k, oy + line[0].second * k)
                for (q in line.drop(1)) p.lineTo(ox + q.first * k, oy + q.second * k)
                c.stroke(p, BRICK, 20f * k, round = true)
            }
            val ring = SheetPath().apply { circle(ox + pts[0].x * k, oy + pts[0].y * k, 38f * k) }
            c.fill(ring, WHITE)
            c.stroke(ring, BRICK, 18f * k)
        }

        fun box(x: Float, y0: Float, s: Float, mi: Boolean = true) {
            val y = y0 + dy
            c.stroke(SheetPath().apply { rect(x, y, s, s) }, LINE, 0.22f)
            val guides = SheetPath().apply {
                moveTo(x, y + s / 2); lineTo(x + s, y + s / 2)
                moveTo(x + s / 2, y); lineTo(x + s / 2, y + s)
            }
            c.stroke(guides, GUIDE, 0.2f, floatArrayOf(0.9f, 0.7f))
            if (mi) {
                val diagonals = SheetPath().apply {
                    moveTo(x, y); lineTo(x + s, y + s)
                    moveTo(x + s, y); lineTo(x, y + s)
                }
                c.stroke(diagonals, GUIDE, 0.22f, floatArrayOf(0.2f, 0.9f), round = true)
            }
        }

        fun runsWidth(text: String, font: SheetFont, sizePt: Float): Float =
            splitHan(text).sumOf { (piece, han) ->
                (if (han) codePoints(piece).size * sizePt * PT * 0.96f else c.textWidth(piece, font, sizePt)).toDouble()
            }.toFloat()

        /** Draws [text] with its baseline at [base] (block-relative); returns its width (mm). */
        fun text(x0: Float, base: Float, text: String, font: SheetFont, sizePt: Float, color: Long = INK): Float {
            var x = x0
            for ((piece, han) in splitHan(text)) {
                if (han) {
                    val em = sizePt * PT
                    for (ch in codePointStrings(piece)) {
                        sheet.glyphs[ch]?.let { glyph(it, x - em * 0.02f, base - em * 0.86f, em, fill = color) }
                        x += em * 0.96f
                    }
                } else {
                    c.text(x, base + dy, piece, font, sizePt, color)
                    x += c.textWidth(piece, font, sizePt)
                }
            }
            return x - x0
        }

        /** [text], cut with an ellipsis to [width] mm. */
        fun fit(text: String, font: SheetFont, sizePt: Float, width: Float): String {
            if (runsWidth(text, font, sizePt) <= width) return text
            var lo = 0
            var hi = text.length
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (runsWidth(text.take(mid).trimEnd(' ', ';', ',') + "…", font, sizePt) <= width) lo = mid else hi = mid - 1
            }
            return text.take(lo).trimEnd(' ', ';', ',') + "…"
        }

        fun wrap(text: String, font: SheetFont, sizePt: Float, width: Float, maxLines: Int): List<String> {
            val words = text.split(" ")
            val lines = mutableListOf<String>()
            var cur = ""
            for ((i, word) in words.withIndex()) {
                val trial = if (cur.isNotEmpty()) "$cur $word" else word
                if (runsWidth(trial, font, sizePt) <= width || cur.isEmpty()) {
                    cur = trial
                    continue
                }
                lines += cur
                cur = word
                if (lines.size == maxLines) {
                    lines[lines.lastIndex] = fit(lines.last() + " " + words.drop(i).joinToString(" "), font, sizePt, width)
                    return lines
                }
            }
            if (cur.isNotEmpty()) lines += cur
            return lines
        }

        /**
         * One part of a character drawn from its own strokes, trimmed to the ground they cover, for
         * running text: a font's side form (糹, 亻, 氵) leaves a gap after it. Returns its width.
         */
        fun part(order: StrokeOrder, index: Int, x: Float, base: Float, sizePt: Float, fill: Long = FAINT): Float {
            val idx = order.strokes.filter { it.componentIndex == index }.map { it.index }
            val pts = idx.flatMap { order.strokes[it].median }
            if (pts.isEmpty()) return 0f
            val pad = 46f
            val em = sizePt * PT
            val x0 = pts.minOf { it.x } - pad
            val x1 = pts.maxOf { it.x } + pad
            val y0 = pts.minOf { it.y } - pad
            val y1 = pts.maxOf { it.y } + pad
            val k = 1.22f * em / max(x1 - x0, y1 - y0)
            val mid = base - 0.32f * em
            for (i in idx) {
                val path = SheetPath()
                outline(path, order, i, x - x0 * k, mid + dy - (y0 + y1) / 2 * k, k)
                c.fill(path, fill)
            }
            return (x1 - x0) * k
        }
    }

    // ------------------------------------------------------------ logo and QR code

    private fun drawLogo(p: Painter, x: Float, y: Float, size: Float) {
        val box = SheetLogo.viewBox
        val s = size / box[2]
        for (group in SheetLogo.groups) {
            val m = group.matrix
            for (shape in group.shapes) {
                val path = SheetPath()
                svgPath(shape.d, path) { px, py ->
                    val sx = m[0] * px + m[2] * py + m[4]
                    val sy = m[1] * px + m[3] * py + m[5]
                    (x + (sx - box[0]) * s) to (y + p.dy + (sy - box[1]) * s)
                }
                p.c.fill(path, shape.fill, evenOdd = shape.evenOdd)
            }
        }
    }

    private fun drawQr(p: Painter, url: String, x: Float, y0: Float, size: Float) {
        val code = QrCode.encode(url)
        val n = code.size
        val m = size / n
        val y = y0 + p.dy
        val e = 0.004f   // a hair larger than the module, so neighbours meet without seams in any viewer
        val path = SheetPath()
        for (r in 0 until n) for (col in 0 until n) {
            if (code.isDark(col, r)) path.rect(x + col * m - e, y + r * m - e, m + 2 * e, m + 2 * e)
        }
        p.c.fill(path, INK)
        p.c.link(url, x, y, size, size)
    }

    // ------------------------------------------------------------ blocks

    private fun posLabel(pos: List<String>): String {
        val names = pos.map { it.take(1).uppercase() + it.drop(1) }
        return when (names.size) {
            0 -> ""
            1 -> names[0]
            else -> names.dropLast(1).joinToString(", ") + " & " + names.last()
        }
    }

    /** Page one only: the word, its tone-coloured reading, one badge and a two-line definition. */
    private fun drawHeader(p: Painter, s: PracticeSheet, x: Float, w: Float): Float {
        val size = 19f
        val word = codePointStrings(s.word)
        word.forEachIndexed { i, ch -> s.glyphs[ch]?.let { p.glyph(it, x - 1.2f + i * (size - 2.6f), 0f, size) } }
        val sx = x + word.size * (size - 2.6f) + 4.5f
        val lh = 15 * 1.1f * PT
        val base = p.baseline(0.6f, lh, SheetFont.SEMIBOLD, 15f)
        var cx = sx
        s.syllables.forEachIndexed { i, (syl, tone) ->
            if (i > 0 && !s.mandarin) cx += p.c.textWidth(" ", SheetFont.SEMIBOLD, 15f)
            cx += p.text(cx, base, syl, SheetFont.SEMIBOLD, 15f, toneColor(s, tone))
        }
        s.level?.let { level ->
            val colour = LEVELS[(level - 1).coerceIn(0, LEVELS.lastIndex)]
            val label = if (level == 7) "HSK 7–9" else "HSK $level"
            val tag = label + if (s.pos.isNotEmpty()) " · " + posLabel(s.pos) else ""
            val bw = p.c.textWidth(tag, SheetFont.SEMIBOLD, 7.5f) + 2.8f + 0.5f
            val bh = 7.5f * 1.4f * PT + 0.5f
            val bx = cx + 2.6f
            val by = 0.6f + (lh - bh) / 2
            p.c.stroke(SheetPath().apply { roundRect(bx + 0.125f, by + p.dy + 0.125f, bw - 0.25f, bh - 0.25f, 1.6f) }, colour, 0.25f)
            p.text(bx + 1.65f, p.baseline(by + 0.25f, 7.5f * 1.4f * PT, SheetFont.SEMIBOLD, 7.5f), tag, SheetFont.SEMIBOLD, 7.5f, colour)
        }
        val dlh = 10 * 1.32f * PT
        val top = 0.6f + lh + 1.8f
        p.wrap(s.senses.joinToString("; "), SheetFont.REGULAR, 10f, x + w - sx, 2).forEachIndexed { i, line ->
            p.text(sx, p.baseline(top + i * dlh, dlh, SheetFont.REGULAR, 10f), line, SheetFont.REGULAR, 10f, INK)
        }
        return size + 7f
    }

    /** Model, reading and gloss, the numbered strip, then rows from tracing to recall. */
    private fun drawChar(p: Painter, s: PracticeSheet, info: SheetChar, x: Float, width: Float, extra: Int): Float {
        val g = info.order
        val n = g.strokeCount
        val model = 24f
        p.box(x, 0f, model)
        p.glyph(g, x, 0f, model)
        val tx = x + model + 5
        val avail = x + width - tx
        val lh = 12 * 1.2f * PT
        val base = p.baseline(-0.6f, lh, SheetFont.SEMIBOLD, 12f)
        val readingW = p.c.textWidth(info.reading, SheetFont.SEMIBOLD, 12f)
        val labels = g.components.orEmpty()
        val parts = labels.indices.filter { k -> labels[k].isNotBlank() && g.strokes.any { it.componentIndex == k } }
        val count = "$n strokes"
        val dot = " · "
        var metaW = p.c.textWidth(dot + count, SheetFont.REGULAR, 8.5f)
        val em = 8.5f * PT
        if (parts.size > 1) {
            metaW += p.c.textWidth(dot, SheetFont.REGULAR, 8.5f)
            parts.forEachIndexed { j, k ->
                val pts = g.strokes.filter { it.componentIndex == k }.flatMap { it.median }
                if (pts.isNotEmpty()) {
                    val pw = pts.maxOf { it.x } - pts.minOf { it.x } + 92
                    val ph = pts.maxOf { it.y } - pts.minOf { it.y } + 92
                    metaW += 1.22f * em * pw / max(pw, ph)
                }
                if (j > 0) metaW += 0.72f * em + p.c.textWidth("+", SheetFont.REGULAR, 8.5f)
            }
        }
        var cx = tx + p.text(tx, base, info.reading, SheetFont.SEMIBOLD, 12f, toneColor(s, info.tone)) + 2f
        val glossW = avail - readingW - 2f - metaW - 0.5f
        if (info.gloss.isNotEmpty() && glossW > 4) cx += p.text(cx, base, p.fit(info.gloss, SheetFont.REGULAR, 8.5f, glossW), SheetFont.REGULAR, 8.5f, MUTED)
        cx += p.text(cx, base, dot + count, SheetFont.REGULAR, 8.5f, FAINT)
        if (parts.size > 1) {
            cx += p.text(cx, base, dot, SheetFont.REGULAR, 8.5f, FAINT)
            parts.forEachIndexed { j, k ->
                if (j > 0) {
                    cx += 0.42f * em
                    cx += p.text(cx, base, "+", SheetFont.REGULAR, 8.5f, FAINT)
                    cx += 0.3f * em
                }
                cx += p.part(g, k, cx, base, 8.5f)
            }
        }
        val strip = stripGeometry(n, avail)
        val sy = 7.6f
        for (k in 0 until n) {
            val line = k / strip.perLine
            val col = k % strip.perLine
            val bx = tx + col * (strip.step + 1f)
            val by = sy + line * (strip.step + 3.4f)
            p.box(bx, by, strip.step, mi = false)
            p.glyph(g, bx, by, strip.step, upto = k)
            p.text(bx + 0.6f, by + strip.step + 2.5f, (k + 1).toString(), SheetFont.REGULAR, 2.3f / PT, FAINT)
        }
        var y = max(model, sy + strip.lines * (strip.step + 3.4f) - 1f) + 4f
        val fades = floatArrayOf(1f, 1f, 1f, .7f, .45f, .22f, 0f, 0f, 0f, 0f)
        val rows = listOf(FloatArray(COLS) { 1f }, fades, FloatArray(COLS) { if (it == 0) 1f else 0f }) + List(extra) { FloatArray(COLS) }
        for (row in rows) {
            for ((col, op) in row.withIndex()) {
                p.box(x + col * CELL, y, CELL)
                if (op > 0f) p.glyph(g, x + col * CELL, y, CELL, fill = TRACE, opacity = op)
            }
            y += CELL
        }
        return y
    }

    /** The whole word in groups: traced, then one model per row, then from memory. */
    private fun drawWord(p: Painter, s: PracticeSheet, x: Float, rows: Int) {
        val chars = codePointStrings(s.word)
        val n = chars.size
        val groups = mutableListOf<Int>()
        var c = 0
        while (c + n <= COLS) {
            groups += c
            c += n + 1
        }
        val full = List(groups.size) { true }
        val first = List(groups.size) { it == 0 }
        val blank = List(groups.size) { false }
        val pattern = if (rows == 1) listOf(first) else listOf(full, first) + List(rows - 2) { blank }
        p.text(x, p.baseline(0f, 8.5f * 1.2f * PT, SheetFont.SEMIBOLD, 8.5f), "The whole word", SheetFont.SEMIBOLD, 8.5f, MUTED)
        var y = 5f
        for (row in pattern) {
            groups.forEachIndexed { gi, start ->
                chars.forEachIndexed { i, ch ->
                    val cx = x + (start + i) * CELL
                    p.box(cx, y, CELL)
                    val g = s.glyphs[ch]
                    if (row[gi] && g != null) p.glyph(g, cx, y, CELL, fill = TRACE)
                }
            }
            y += CELL + 2f
        }
    }

    private fun drawFooter(p: Painter, s: PracticeSheet, x: Float, w: Float, page: Int, pages: Int) {
        val fy = p.pageHeight - BOTTOM - QR
        p.c.stroke(SheetPath().apply { moveTo(x, fy - 3.4f); lineTo(x + w, fy - 3.4f) }, INK, 0.3f)
        drawQr(p, s.url, x + w - QR, fy, QR)
        drawLogo(p, x, fy + (QR - 9) / 2, 9f)
        val nameH = 10 * 1.15f * PT + 0.4f + 7 * 1.15f * PT
        var top = fy + (QR - nameH) / 2
        p.text(x + 11.4f, p.baseline(top, 10 * 1.15f * PT, SheetFont.BOLD, 10f), "Shenzhen Dictionary", SheetFont.BOLD, 10f, INK)
        val where = "${s.word} ${s.reading}" + if (pages > 1) " · page $page of $pages" else ""
        p.text(x + 11.4f, p.baseline(top + 10 * 1.15f * PT + 0.4f, 7 * 1.15f * PT, SheetFont.REGULAR, 7f), "Stroke order practice · $where", SheetFont.REGULAR, 7f, MUTED)
        val right = x + w - QR - 2.5f
        val capH = 7.5f * 1.25f * PT + 6.5f * 1.25f * PT
        top = fy + (QR - capH) / 2
        val line1 = "Watch it written"
        val line2 = "Scan to open ${s.word} in Shenzhen Dictionary"
        p.text(right - p.runsWidth(line1, SheetFont.SEMIBOLD, 7.5f), p.baseline(top, 7.5f * 1.25f * PT, SheetFont.SEMIBOLD, 7.5f), line1, SheetFont.SEMIBOLD, 7.5f, INK)
        p.text(right - p.runsWidth(line2, SheetFont.REGULAR, 6.5f), p.baseline(top + 7.5f * 1.25f * PT, 6.5f * 1.25f * PT, SheetFont.REGULAR, 6.5f), line2, SheetFont.REGULAR, 6.5f, FAINT)
    }
}

// ---------------------------------------------------------------- text helpers

internal fun codePoints(text: String): IntArray {
    val out = ArrayList<Int>(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
            out += ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000
            i += 2
        } else {
            out += c.code
            i++
        }
    }
    return out.toIntArray()
}

internal fun codePointStrings(text: String): List<String> {
    val out = ArrayList<String>(text.length)
    var i = 0
    while (i < text.length) {
        val n = if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
        out += text.substring(i, i + n)
        i += n
    }
    return out
}

/** Han as the server's HAN pattern: CJK radicals, ideographs and their extensions, 々 〇 and friends. */
internal fun isHanCodePoint(cp: Int): Boolean =
    cp in 0x2E80..0x2FDF || cp == 0x3005 || cp == 0x3007 || cp in 0x3021..0x3029 || cp in 0x3038..0x303B ||
        cp in 0x3400..0x4DBF || cp in 0x4E00..0x9FFF || cp in 0xF900..0xFAFF || cp in 0x20000..0x3134F

/** [text] cut into runs of Han and of everything else, in order. */
internal fun splitHan(text: String): List<Pair<String, Boolean>> {
    val out = mutableListOf<Pair<String, Boolean>>()
    val sb = StringBuilder()
    var han: Boolean? = null
    for (piece in codePointStrings(text)) {
        val h = isHanCodePoint(codePoints(piece)[0])
        if (han != null && h != han) {
            out += sb.toString() to han
            sb.clear()
        }
        han = h
        sb.append(piece)
    }
    if (sb.isNotEmpty()) out += sb.toString() to (han == true)
    return out
}

/** SVG path data (M L H V C Q Z, absolute and relative, implicit repeats) into [out], each point mapped. */
internal fun svgPath(d: String, out: SheetPath, map: (Float, Float) -> Pair<Float, Float>) {
    val tokens = Regex("[MLHVCQZmlhvcqz]|[-+]?(?:\\d*\\.\\d+|\\d+\\.?)(?:[eE][-+]?\\d+)?").findAll(d).map { it.value }.toList()
    val arity = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'Q' to 4, 'Z' to 0)
    var i = 0
    var cmd: Char? = null
    var cx = 0f
    var cy = 0f
    var sx = 0f
    var sy = 0f
    fun emit(verb: Char, v: FloatArray) {
        when (verb) {
            'M' -> map(v[0], v[1]).let { out.moveTo(it.first, it.second) }
            'L' -> map(v[0], v[1]).let { out.lineTo(it.first, it.second) }
            'C' -> {
                val a = map(v[0], v[1]); val b = map(v[2], v[3]); val e = map(v[4], v[5])
                out.cubicTo(a.first, a.second, b.first, b.second, e.first, e.second)
            }
            'Q' -> {
                val a = map(cx + 2f / 3f * (v[0] - cx), cy + 2f / 3f * (v[1] - cy))
                val b = map(v[2] + 2f / 3f * (v[0] - v[2]), v[3] + 2f / 3f * (v[1] - v[3]))
                val e = map(v[2], v[3])
                out.cubicTo(a.first, a.second, b.first, b.second, e.first, e.second)
            }
        }
    }
    while (i < tokens.size) {
        if (tokens[i][0].isLetter()) {
            cmd = tokens[i][0]
            i++
        }
        val c = cmd ?: error("path without a command")
        val up = c.uppercaseChar()
        val rel = c.isLowerCase()
        if (up == 'Z') {
            out.close()
            cx = sx; cy = sy
            continue
        }
        val v = FloatArray(arity.getValue(up)) { tokens[i + it].toFloat() }
        i += v.size
        when (up) {
            'H' -> { val x = v[0] + if (rel) cx else 0f; emit('L', floatArrayOf(x, cy)); cx = x }
            'V' -> { val y = v[0] + if (rel) cy else 0f; emit('L', floatArrayOf(cx, y)); cy = y }
            else -> {
                if (rel) for (j in v.indices) v[j] += if (j % 2 == 0) cx else cy
                emit(up, v)
                cx = v[v.size - 2]; cy = v[v.size - 1]
                if (up == 'M') {
                    sx = cx; sy = cy
                    cmd = if (rel) 'l' else 'L'
                }
            }
        }
    }
}
