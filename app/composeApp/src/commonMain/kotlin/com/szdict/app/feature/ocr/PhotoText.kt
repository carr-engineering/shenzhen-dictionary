package com.szdict.app.feature.ocr

import com.szdict.app.feature.books.SentenceRef
import com.szdict.app.feature.books.SpokenReadings
import com.szdict.app.feature.books.TextKey
import com.szdict.app.feature.books.isChinese
import com.szdict.app.feature.books.spokenParts
import com.szdict.recognition.OcrLine
import kotlin.math.abs

/** Characters [start] until [end] of line [line]. */
data class LinePart(val line: Int, val start: Int, val end: Int)

/**
 * The words of a photo as they are read aloud (MED-110): a sentence printed over several lines is one sentence,
 * while a heading, a sign or a menu item ends with its line. Every character of [text] knows its place in [review].
 */
class PhotoText(val review: ReviewText, lines: List<OcrLine>) {
    val text: String
    private val places: IntArray   // offsets in review.text, ascending

    init {
        val out = StringBuilder()
        val at = ArrayList<Int>()
        review.texts.forEachIndexed { i, line ->
            val start = review.lineStart(i)
            for (c in line.indices) { out.append(line[c]); at += start + c }
            if (i == review.texts.lastIndex) return@forEachIndexed
            val next = review.texts[i + 1]
            val on = lines.getOrNull(i)?.let { a -> lines.getOrNull(i + 1)?.let { b -> runsOn(a, b) } } == true
            // Chinese has no space where a line ends; Latin words need one.
            if (on && line.lastOrNull()?.let(::isWide) != false && next.firstOrNull()?.let(::isWide) != false) return@forEachIndexed
            out.append(if (on) ' ' else '\n')
            at += start + line.length
        }
        text = out.toString()
        places = at.toIntArray()
    }

    private val languages: Map<SentenceRef, Boolean> = spokenParts(text).associate { SentenceRef(KEY, it.range.first, it.range.last + 1) to it.chinese }
    val sentences: List<SentenceRef> = languages.keys.toList()

    /** Whether the Chinese voice reads [sentence], else the English one (MED-112). */
    fun chinese(sentence: SentenceRef): Boolean = languages[sentence] ?: true

    /** The place in [text] of [offset] of the review's text, or of the next character that is read. */
    fun indexOf(offset: Int): Int {
        val i = places.asList().binarySearch(offset)
        return (if (i >= 0) i else -i - 1).coerceIn(0, maxOf(0, places.size - 1))
    }

    /** The pinyin of the lines, for the characters of [text] (ARCH-211). */
    val readings: SpokenReadings by lazy { SpokenReadings.of(review.passage).at(text.length) { places[it] } }

    fun offsetOf(index: Int): Int = places.getOrElse(index.coerceIn(0, maxOf(0, places.size - 1))) { 0 }

    fun sentenceAt(index: Int): SentenceRef? = sentences.firstOrNull { index < it.end } ?: sentences.lastOrNull()

    fun textOf(sentence: SentenceRef): String = text.substring(sentence.start, sentence.end)

    /** Where [sentence] stands on the lines. */
    fun parts(sentence: SentenceRef): List<LinePart> {
        if (places.isEmpty()) return emptyList()
        val first = places[sentence.start]
        val last = places[sentence.end - 1]
        return (review.lineAt(first)..review.lineAt(last)).mapNotNull { line ->
            val start = review.lineStart(line)
            val part = LinePart(line, maxOf(first - start, 0), minOf(last - start + 1, review.texts[line].length))
            part.takeIf { it.end > it.start }
        }
    }

    companion object {
        val KEY = TextKey(0, 0)
        private const val SHORT = 12
        private const val PUNCTUATION = "，。、；：！？,.;:!?…“”「」"

        private fun isWide(c: Char) = c.code >= 0x2E80

        /** Whether the words of [a] go on in [b], the line after it: it is full, and [b] is set like it right behind it. */
        internal fun runsOn(a: OcrLine, b: OcrLine): Boolean {
            if (a.vertical != b.vertical || a.text.isBlank() || b.text.isBlank()) return false
            if (a.text.length < SHORT && b.text.length < SHORT && (a.text + b.text).none { it in PUNCTUATION }) return false
            // A translation under its original is a sentence of its own.
            val languages = setOf(isChinese(a.text), isChinese(b.text))
            if (true in languages && false in languages && (a.text.none(::isWide) || b.text.none(::isWide))) return false
            val first = Extent(a)
            val second = Extent(b)
            val size = minOf(first.size, second.size)
            if (size <= 0f || maxOf(first.size, second.size) > size * 1.35f) return false
            if (abs(first.middle - second.middle) > size * 2.6f) return false
            // The next word did not fit: the line ends where the longer of the two does.
            if (maxOf(first.end, second.end) - first.end > size * 1.8f) return false
            val centred = abs(first.start + first.end - second.start - second.end) / 2 < size * 0.6f
            return centred || second.start - first.start < size * 1.2f
        }
    }

    /** A line along its reading direction, from [start] to [end]; [middle] and [size] across it. */
    private class Extent(line: OcrLine) {
        val start: Float
        val end: Float
        val middle: Float
        val size: Float

        init {
            val xs = line.box.points.map { it.x }
            val ys = line.box.points.map { it.y }
            val along = if (line.vertical) ys else xs
            val across = if (line.vertical) xs else ys
            start = along.min()
            end = along.max()
            middle = (across.min() + across.max()) / 2
            val q = line.box
            // The box of a tilted line is thicker upright than the line is.
            size = if (line.vertical) minOf(q.topLeft.distanceTo(q.topRight), across.max() - across.min()) else minOf(q.topLeft.distanceTo(q.bottomLeft), across.max() - across.min())
        }
    }
}

private fun com.szdict.recognition.Point.distanceTo(o: com.szdict.recognition.Point): Float = kotlin.math.hypot(x - o.x, y - o.y)
