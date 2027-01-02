package com.szdict.app.feature.books.format

/** How a run of text looks (TXT-112). [NOTE] opens the note named by the span's data; [MATH] is a formula in the line. */
enum class TextStyleKind { BOLD, ITALIC, DOTS, UNDERLINE, STRIKE, SUPER, SUB, CODE, NOTE, MATH }

data class StyleSpan(val start: Int, val end: Int, val kind: TextStyleKind, val data: String? = null)

/** Text with its styles; offsets are UTF-16 offsets into [text]. */
data class BookText(val text: String, val spans: List<StyleSpan> = emptyList()) {
    val isBlank: Boolean get() = text.isBlank()

    companion object { val Empty = BookText("") }
}

/** One piece of a chapter, top to bottom. */
sealed interface Block {
    data class Heading(val level: Int, val text: BookText) : Block
    /** [verse]: its line breaks matter. [quote]: how deep in quotes it stands. [centered]: a line set apart, such as `* * *`. */
    data class Paragraph(val text: BookText, val quote: Int = 0, val verse: Boolean = false, val centered: Boolean = false) : Block
    /** [marker] is what stands before it: a number, a bullet, or a box of a checklist. */
    data class ListItem(val text: BookText, val marker: String, val depth: Int = 0) : Block
    /** [path] names the picture inside the book; null when the file is not in it (Markdown) and only [caption] is known. */
    data class Image(val path: String?, val caption: BookText = BookText.Empty) : Block
    data class Table(val rows: List<List<BookText>>, val header: Boolean) : Block
    data class Formula(val math: MathNode?, val source: String) : Block
    data class Code(val text: String) : Block
    data object Rule : Block
}

/** The texts of a block that are read, tapped and counted, in order. */
val Block.texts: List<BookText>
    get() = when (this) {
        is Block.Heading -> listOf(text)
        is Block.Paragraph -> listOf(text)
        is Block.ListItem -> listOf(text)
        is Block.Image -> listOf(caption)
        is Block.Table -> rows.flatten()
        is Block.Formula, is Block.Code, Block.Rule -> emptyList()
    }

/** Characters of its texts. */
private val Block.length: Int
    get() = when (this) {
        is Block.Heading -> text.text.length
        is Block.Paragraph -> text.text.length
        else -> texts.sumOf { it.text.length }
    }

/** The block with every text replaced, in the order of [texts] (script conversion). */
fun Block.withTexts(change: (BookText) -> BookText): Block = when (this) {
    is Block.Heading -> copy(text = change(text))
    is Block.Paragraph -> copy(text = change(text))
    is Block.ListItem -> copy(text = change(text))
    is Block.Image -> copy(caption = change(caption))
    is Block.Table -> copy(rows = rows.map { row -> row.map(change) })
    is Block.Formula, is Block.Code, Block.Rule -> this
}

/** [length]: characters of its texts. [read] gives its blocks; those of a prepared book are taken out of the copy only then. */
class Chapter internal constructor(val title: String, val length: Int, private val read: () -> List<Block>) {
    constructor(title: String, blocks: List<Block>) : this(title, blocks.sumOf { it.length }, { blocks })

    /** Whoever needs them more than once keeps them: a prepared book reads them again each time. */
    val blocks: List<Block> get() = read()

    /** Where each block's text starts in the chapter, in characters of the original text; the last value is its length. */
    val starts: IntArray by lazy {
        val blocks = blocks
        IntArray(blocks.size + 1).also { out -> blocks.forEachIndexed { i, b -> out[i + 1] = out[i] + b.length } }
    }

    /** The block holding character [offset] of the chapter: of blocks without text at that place, the one with text. */
    fun blockAt(offset: Int): Int {
        if (starts.size == 1) return 0
        var i = starts.indexOfLast { it <= offset }.coerceIn(0, starts.size - 2)
        while (i > 0 && starts[i] > offset) i--
        return i
    }
}

/** A book as the reader shows it, whatever file it came from. */
class BookContent(
    val title: String,
    val author: String,
    val chapters: List<Chapter>,
    /** Notes by the id their [TextStyleKind.NOTE] spans carry. */
    val notes: Map<String, List<Block>> = emptyMap(),
    /** Raw bytes of the cover picture, when the file has one. */
    val cover: ByteArray? = null,
    /** Raw bytes of a picture of the book. */
    val image: suspend (String) -> ByteArray? = { null },
    /** The table of contents, in the order of the text (TXT-138). */
    val contents: List<ContentsEntry> = chapters.mapIndexed { i, c -> ContentsEntry(c.title, 0, i) },
    /** The name [image] knows the cover by, when the file has one. */
    val coverPath: String? = null,
) {
    /** Characters before each chapter; the last value is the book's length. */
    val starts: IntArray = IntArray(chapters.size + 1).also { out -> chapters.forEachIndexed { i, c -> out[i + 1] = out[i] + c.length } }
    val length: Int get() = starts.last()

    fun progress(chapter: Int, offset: Int): Float =
        if (length == 0) 0f else ((starts[chapter.coerceIn(0, chapters.size)] + offset).toFloat() / length).coerceIn(0f, 1f)
}

/** Why a file cannot become a book (TXT-113). */
enum class BookProblem { UNSUPPORTED, DAMAGED, EMPTY, TOO_LARGE, LOCKED_ADOBE, LOCKED_APPLE, LOCKED_PASSWORD, LOCKED_KINDLE, LOCKED, FIXED_LAYOUT, PDF }

class BookException(val problem: BookProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** Counts what says which language a text is in: Chinese characters against words in Latin letters. */
fun looksChinese(text: String): Boolean {
    var han = 0
    var words = 0
    var inWord = false
    for (c in text) {
        val latin = c in 'a'..'z' || c in 'A'..'Z' || c in 'À'..'ɏ'
        if (isHan(c)) han++
        if (latin && !inWord) words++
        inWord = latin
    }
    return han > words
}

internal fun isHan(c: Char): Boolean = c in '㐀'..'鿿' || c in '豈'..'﫿' || c.isHighSurrogate()
