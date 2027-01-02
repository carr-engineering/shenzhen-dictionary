package com.szdict.app.ui.kit

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.core.api.AnalysedPassage

/** A paragraph of a passage, or some lines of a long one, as a passage of its own; it begins at [start] of the whole. */
internal class PassagePart(val start: Int, val passage: AnalysedPassage) {
    val end: Int get() = start + passage.text.length
}

/**
 * [passage] by paragraph, for a lazy list: a long text costs what is on the screen (PERF-051). The
 * parts of [before] that did not change are kept as they are, so typing lays out one paragraph again.
 * A long paragraph is divided at the ends of lines that [lines] finds, where no one sees it.
 */
internal fun passageParts(passage: AnalysedPassage, before: List<PassagePart> = emptyList(), lines: LineEnds? = null): List<PassagePart> {
    val text = passage.text
    val out = ArrayList<PassagePart>()
    var segment = 0
    var covered = 0
    var english = 0
    var start = 0
    while (start <= text.length) {
        val newline = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        val cut = lines?.after(passage, segment, start, newline)
        val stop = cut ?: newline
        val end = if (cut == null && newline > start && text[newline - 1] == '\r') newline - 1 else stop
        val segments = passage.segments.taken(segment, { it.start }, stop) { if (it.end <= end && it.start >= start) it.copy(start = it.start - start) else null }
        val offsets = passage.coveredOffsets.taken(covered, { it }, stop) { it - start }
        val words = passage.english.taken(english, { it.start }, stop) { if (it.end <= end && it.start >= start) it.shifted(-start) else null }
        segment = segments.next
        covered = offsets.next
        english = words.next
        val part = passage.copy(text = text.substring(start, end), segments = segments.items, coveredOffsets = offsets.items, english = words.items)
        val same = before.getOrNull(out.size)?.passage?.takeIf { it == part }
        out += PassagePart(start, same ?: part)
        start = cut ?: (newline + 1)
    }
    return out
}

/** Where to divide a long paragraph: the end of a line from [start] on, no word across it; null to leave the rest whole. */
internal fun interface LineEnds {
    fun after(passage: AnalysedPassage, segment: Int, start: Int, end: Int): Int?
}

/** The ends of the lines that [style] and [width] give; laid out a piece at a time, pieces seen before from the cache of [measurer]. */
internal class MeasuredLineEnds(private val measurer: TextMeasurer, private val style: TextStyle, private val width: Int) : LineEnds {
    override fun after(passage: AnalysedPassage, segment: Int, start: Int, end: Int): Int? {
        if (end - start <= WHOLE || width <= 0) return null
        val stop = start + PIECE
        val spaced = ArrayList<AnnotatedString.Range<SpanStyle>>()
        var i = segment
        while (i < passage.segments.size && passage.segments[i].start < stop) {
            var last = i
            // The spacing of a word, as `passageAnnotatedString` gives it; words side by side share a span.
            if (passage.segments[i].matched) {
                while (last + 1 < passage.segments.size && passage.segments[last + 1].let { it.matched && it.start == passage.segments[last].end && it.start < stop }) last++
                spaced += AnnotatedString.Range(PassageSpacing, passage.segments[i].start - start, minOf(passage.segments[last].end, stop) - start)
            }
            i = last + 1
        }
        val layout = measurer.measure(AnnotatedString(passage.text.substring(start, stop), spaced), style, constraints = Constraints(maxWidth = width))
        // The last line is not full.
        for (line in layout.lineCount - 2 downTo 0) {
            val at = start + layout.getLineEnd(line)
            val across = passage.segmentAt(at)?.let { it.start < at } == true || passage.englishSegmentAt(at)?.let { it.start < at } == true
            if (at > start && !across) return at
        }
        return null
    }

    private companion object {
        const val WHOLE = 400
        const val PIECE = 300
    }
}

private class Taken<T>(val items: List<T>, val next: Int)

/** The elements from [from] on that begin before [end]. */
private inline fun <T, R : Any> List<T>.taken(from: Int, start: (T) -> Int, end: Int, map: (T) -> R?): Taken<R> {
    val items = ArrayList<R>()
    var i = from
    while (i < size && start(this[i]) < end) map(this[i++])?.let { items += it }
    return Taken(items, i)
}

/** The background of a bordered card that spans several items of a list. */
internal fun Modifier.cardSlice(first: Boolean, last: Boolean, fill: Color, border: Color, radius: Dp = 12.dp): Modifier = drawBehind {
    val r = radius.toPx()
    val line = 1.dp.toPx()
    val top = if (first) 0f else -2 * r
    val height = size.height + (if (last) 0f else 2 * r) - top
    clipRect {
        drawRoundRect(fill, Offset(0f, top), Size(size.width, height), CornerRadius(r))
        drawRoundRect(border, Offset(line / 2, top + line / 2), Size(size.width - line, height - line), CornerRadius(r - line / 2), style = Stroke(line))
    }
}
