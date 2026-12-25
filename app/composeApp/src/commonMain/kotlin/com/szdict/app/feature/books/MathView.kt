package com.szdict.app.feature.books

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.szdict.app.feature.books.format.MathNode

/** A formula set on its own line (TXT-112); one wider than the page scrolls sideways. [source] is what a screen reader gets. */
@Composable
internal fun MathView(math: MathNode, source: String, fontSize: TextUnit, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val density = LocalDensity.current
    val box = remember(math, fontSize, density) { MathSetter(measurer, density).set(math, fontSize.value) }
    Box(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        with(density) {
            Canvas(Modifier.size(box.width.toDp(), (box.ascent + box.descent).toDp()).semantics { contentDescription = source }) { box.draw(this, 0f, box.ascent, color) }
        }
    }
}

/** Something set around a baseline. [draw] gets the left edge and the baseline. */
private class MathBox(val width: Float, val ascent: Float, val descent: Float, val draw: DrawScope.(x: Float, y: Float, color: Color) -> Unit)

private class MathSetter(private val measurer: TextMeasurer, private val density: Density) {
    private fun px(size: Float) = with(density) { size.sp.toPx() }

    private fun glyphs(text: String, size: Float, italic: Boolean): MathBox {
        val layout = measurer.measure(text, TextStyle(fontSize = size.sp, fontFamily = FontFamily.Serif, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal), softWrap = false, maxLines = 1)
        val base = layout.firstBaseline
        // The room of the letters themselves, not of the font's line.
        val em = px(size)
        return MathBox(layout.size.width.toFloat(), em * 0.78f, em * 0.24f) { x, y, color -> drawText(layout, color, Offset(x, y - base)) }
    }

    private fun row(boxes: List<MathBox>): MathBox = MathBox(
        boxes.sumOf { it.width.toDouble() }.toFloat(), boxes.maxOfOrNull { it.ascent } ?: 0f, boxes.maxOfOrNull { it.descent } ?: 0f,
    ) { x, y, color ->
        var at = x
        for (b in boxes) { b.draw(this, at, y, color); at += b.width }
    }

    private fun space(width: Float) = MathBox(width, 0f, 0f) { _, _, _ -> }

    fun set(node: MathNode, size: Float): MathBox = when (node) {
        is MathNode.Row -> row(node.items.map { set(it, size) })
        is MathNode.Space -> space(px(size) * node.em)
        is MathNode.Symbol -> {
            val big = node.text in BIG
            val g = glyphs(node.text, if (big) size * 1.5f else size, node.italic)
            when {
                node.operator -> row(listOf(space(px(size) * 0.24f), g, space(px(size) * 0.24f)))
                big -> MathBox(g.width, g.ascent, g.descent) { x, y, c -> g.draw(this, x, y + px(size) * 0.12f, c) }
                else -> g
            }
        }
        is MathNode.Fraction -> {
            val top = set(node.top, size * 0.86f)
            val bottom = set(node.bottom, size * 0.86f)
            val pad = px(size) * 0.14f
            val axis = px(size) * 0.27f
            val width = maxOf(top.width, bottom.width) + 2 * pad
            MathBox(width + pad, axis + pad + top.descent + top.ascent, bottom.ascent + bottom.descent + pad - axis) { x, y, c ->
                top.draw(this, x + (width - top.width) / 2, y - axis - pad - top.descent, c)
                bottom.draw(this, x + (width - bottom.width) / 2, y - axis + pad + bottom.ascent, c)
                if (node.line) drawLine(c, Offset(x, y - axis), Offset(x + width, y - axis), px(size) * 0.05f)
            }
        }
        is MathNode.Root -> {
            val body = set(node.body, size)
            val index = node.index?.let { set(it, size * 0.55f) }
            val hook = px(size) * 0.55f
            val lead = maxOf(0f, (index?.width ?: 0f) - hook * 0.5f)
            val gap = px(size) * 0.12f
            MathBox(lead + hook + body.width + gap, body.ascent + 2 * gap, body.descent + gap * 0.5f) { x, y, c ->
                val top = y - body.ascent - gap
                val low = y + body.descent
                val left = x + lead
                val path = Path().apply {
                    moveTo(left, y - px(size) * 0.22f)
                    lineTo(left + hook * 0.28f, y - px(size) * 0.3f)
                    lineTo(left + hook * 0.55f, low)
                    lineTo(left + hook * 0.95f, top)
                    lineTo(left + hook + body.width + gap, top)
                }
                drawPath(path, c, style = Stroke(px(size) * 0.055f, join = StrokeJoin.Round))
                body.draw(this, left + hook, y, c)
                index?.draw(this, x, y - px(size) * 0.42f - index.descent, c)
            }
        }
        is MathNode.Script -> {
            val base = set(node.base, size)
            val sub = node.sub?.let { set(it, size * 0.68f) }
            val sup = node.sup?.let { set(it, size * 0.68f) }
            if (node.limits) {
                val width = maxOf(base.width, sub?.width ?: 0f, sup?.width ?: 0f)
                val gap = px(size) * 0.1f
                MathBox(width, base.ascent + (sup?.let { it.ascent + it.descent + gap } ?: 0f), base.descent + (sub?.let { it.ascent + it.descent + gap } ?: 0f)) { x, y, c ->
                    base.draw(this, x + (width - base.width) / 2, y, c)
                    sup?.draw(this, x + (width - sup.width) / 2, y - base.ascent - gap - sup.descent, c)
                    sub?.draw(this, x + (width - sub.width) / 2, y + base.descent + gap + sub.ascent, c)
                }
            } else {
                val up = maxOf(px(size) * 0.38f, base.ascent - px(size) * 0.36f)
                val down = maxOf(px(size) * 0.2f, base.descent - px(size) * 0.02f)
                val gap = px(size) * 0.04f
                MathBox(
                    base.width + gap + maxOf(sub?.width ?: 0f, sup?.width ?: 0f) + gap,
                    maxOf(base.ascent, sup?.let { up + it.ascent } ?: 0f), maxOf(base.descent, sub?.let { down + it.descent } ?: 0f),
                ) { x, y, c ->
                    base.draw(this, x, y, c)
                    sup?.draw(this, x + base.width + gap, y - up, c)
                    sub?.draw(this, x + base.width + gap, y + down, c)
                }
            }
        }
        is MathNode.Fenced -> {
            val body = set(node.body, size)
            val open = fence(node.open, body, size)
            val close = fence(node.close, body, size)
            row(listOf(open, body, close))
        }
        is MathNode.Grid -> grid(node, size)
        is MathNode.Accent -> {
            val body = set(node.body, size)
            val gap = px(size) * 0.08f
            if (node.mark == "¯") MathBox(body.width, body.ascent + 2 * gap, body.descent) { x, y, c ->
                body.draw(this, x, y, c)
                drawLine(c, Offset(x, y - body.ascent - gap), Offset(x + body.width, y - body.ascent - gap), px(size) * 0.05f)
            } else {
                val mark = glyphs(node.mark, size * 0.7f, false)
                MathBox(maxOf(body.width, mark.width), body.ascent + px(size) * 0.2f, body.descent) { x, y, c ->
                    body.draw(this, x, y, c)
                    mark.draw(this, x + (body.width - mark.width) / 2, y - px(size) * 0.42f, c)
                }
            }
        }
    }

    /** A bracket stretched to the height of what it holds. */
    private fun fence(text: String, body: MathBox, size: Float): MathBox {
        if (text.isEmpty()) return space(px(size) * 0.06f)
        val g = glyphs(text, size, false)
        val scale = maxOf(1f, (body.ascent + body.descent) / (g.ascent + g.descent))
        if (scale < 1.15f) return g
        val half = (body.ascent - body.descent) / 2
        return MathBox(g.width, body.ascent, body.descent) { x, y, c ->
            val middle = y - half
            withTransform({ scale(1f, scale, Offset(x, middle)) }) { g.draw(this, x, middle + (g.ascent - g.descent) / 2, c) }
        }
    }

    private fun grid(node: MathNode.Grid, size: Float): MathBox {
        val cells = node.rows.map { row -> row.map { set(it, size) } }
        val columns = cells.maxOfOrNull { it.size } ?: 0
        val widths = FloatArray(columns) { c -> cells.maxOf { it.getOrNull(c)?.width ?: 0f } }
        val gapX = px(size) * 0.8f
        val gapY = px(size) * 0.35f
        val ups = cells.map { r -> r.maxOfOrNull { it.ascent } ?: 0f }
        val downs = cells.map { r -> r.maxOfOrNull { it.descent } ?: 0f }
        val height = ups.sum() + downs.sum() + gapY * (cells.size - 1).coerceAtLeast(0)
        val axis = px(size) * 0.27f
        val width = widths.sum() + gapX * (columns - 1).coerceAtLeast(0)
        return MathBox(width, height / 2 + axis, height / 2 - axis) { x, y, color ->
            var top = y - height / 2 - axis
            cells.forEachIndexed { r, row ->
                var left = x
                row.forEachIndexed { c, cell ->
                    cell.draw(this, if (node.leftAligned) left else left + (widths[c] - cell.width) / 2, top + ups[r], color)
                    left += widths[c] + gapX
                }
                top += ups[r] + downs[r] + gapY
            }
        }
    }

    private companion object { val BIG = setOf("∑", "∏", "∫", "∮", "∬", "⋃", "⋂") }
}
