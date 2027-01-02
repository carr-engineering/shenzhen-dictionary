package com.szdict.app.feature.books.format

import com.szdict.app.feature.books.BookPlace
import com.szdict.app.feature.books.sentencesOf

/**
 * A text without chapters in parts of about the same length (TXT-150), each a chapter for the reader and for the words met
 * (KNOW-010). Nothing of the text is changed, so a place in it is the same in every division.
 */
internal object Sections {
    /** Characters of a section; 0 is the whole text in one. */
    val LENGTHS = listOf(1_000, 2_000, 5_000, 0)
    const val STANDARD = 2_000

    /** Titles of sections, which the app names in its own language. */
    private const val MARK = '§'
    fun numberOf(title: String): Int? = if (title.length > 1 && title[0] == MARK) title.substring(1).toIntOrNull() else null

    /** Whether there is a choice: the text has no chapters of its own and is longer than one section. */
    fun canCut(book: BookContent): Boolean = book.chapters.size == 1 && book.contents.size <= 1 && book.length > STANDARD

    fun cut(book: BookContent, length: Int): BookContent {
        if (length <= 0 || !canCut(book)) return book
        val parts = parts(book.chapters[0].blocks, length)
        if (parts.size < 2) return book
        val chapters = parts.mapIndexed { i, blocks -> Chapter("$MARK${i + 1}", blocks) }
        return BookContent(book.title, book.author, chapters, book.notes, book.cover, book.image, coverPath = book.coverPath)
    }

    private val Block.size: Int get() = texts.sumOf { it.text.length }

    /** Cuts between blocks where a section is full enough, else between two sentences of the paragraph that is too long. */
    private fun parts(blocks: List<Block>, length: Int): List<List<Block>> {
        val out = ArrayList<List<Block>>()
        var part = ArrayList<Block>()
        var size = 0
        fun close() {
            // A heading belongs to what follows it.
            val next = ArrayList<Block>()
            while (part.size > 1 && part.last() is Block.Heading) next.add(0, part.removeAt(part.lastIndex))
            if (part.isNotEmpty()) out += part
            part = next
            size = next.sumOf { it.size }
        }
        val waiting = ArrayDeque(blocks)
        while (waiting.isNotEmpty()) {
            val block = waiting.removeFirst()
            if (size + block.size <= length + length / 8) { part += block; size += block.size; continue }
            if (size >= length / 2) { close(); waiting.addFirst(block); continue }
            val halves = (block as? Block.Paragraph)?.let { split(it, length - size) }
            if (halves == null) { part += block; size += block.size; continue }
            part += halves.first
            size += halves.first.size
            close()
            waiting.addFirst(halves.second)
        }
        // What is left over is not worth a section.
        if (out.isNotEmpty() && part.sumOf { it.size } < length / 4) out[out.lastIndex] = out.last() + part else if (part.isNotEmpty()) out += part
        return out
    }

    /** [p] in two between the sentences nearest to [at]; null when it has only one. */
    private fun split(p: Block.Paragraph, at: Int): Pair<Block.Paragraph, Block.Paragraph>? {
        val text = p.text.text
        val cut = sentencesOf(text, looksChinese(text)).map { it.first }.filter { it in 1 until text.length }.minByOrNull { kotlin.math.abs(it - at) } ?: return null
        fun piece(from: Int, to: Int) = p.copy(
            text = BookText(text.substring(from, to), p.text.spans.mapNotNull { s ->
                val a = maxOf(s.start, from)
                val b = minOf(s.end, to)
                if (a < b) s.copy(start = a - from, end = b - from) else null
            }),
        )
        return piece(0, cut) to piece(cut, text.length)
    }
}

/** Characters of the book before [place]. */
internal fun BookContent.position(place: BookPlace): Int {
    val chapter = chapters.getOrNull(place.chapter) ?: return length
    return starts[place.chapter] + (chapter.starts[place.block.coerceIn(0, chapter.starts.lastIndex)] + place.offset).coerceIn(0, chapter.length)
}

/** The place [position] characters into the book. */
internal fun BookContent.placeAt(position: Int): BookPlace {
    val index = (1..chapters.lastIndex).lastOrNull { starts[it] <= position } ?: 0
    val chapter = chapters[index]
    val within = (position - starts[index]).coerceIn(0, chapter.length)
    val block = chapter.blockAt(within)
    return BookPlace(index, block, (within - chapter.starts.getOrElse(block) { 0 }).coerceAtLeast(0))
}
