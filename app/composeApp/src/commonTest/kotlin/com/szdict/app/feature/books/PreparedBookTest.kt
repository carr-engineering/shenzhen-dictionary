package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.BookFormats
import com.szdict.app.feature.books.format.BookText
import com.szdict.app.feature.books.format.Chapter
import com.szdict.app.feature.books.format.PreparedBook
import com.szdict.app.feature.books.format.StyleSpan
import com.szdict.app.feature.books.format.TextStyleKind
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

internal fun assertSameBook(expected: BookContent, actual: BookContent) {
    assertEquals(expected.title to expected.author, actual.title to actual.author)
    assertEquals(expected.coverPath, actual.coverPath)
    assertEquals(expected.contents, actual.contents)
    assertEquals(expected.notes, actual.notes)
    assertEquals(expected.length, actual.length)
    assertEquals(expected.chapters.size, actual.chapters.size)
    expected.chapters.zip(actual.chapters).forEach { (a, b) ->
        assertEquals(a.title, b.title)
        assertEquals(a.length, b.length)
        assertEquals(a.blocks, b.blocks)
        assertContentEquals(a.starts, b.starts)
    }
}

class PreparedBookTest {
    private val markdown = """
        # 第一章
        他**看**书。😀

        > 引用

        - [x] 一
        - 二

        ---

        | 甲 | 乙 |
        |---|---|
        | 1 | 2 |

        ```
        code
        ```

        ${'$'}${'$'}\frac{\sqrt[3]{x}}{y_1^2} + \left(\bar{a}\quad b\right)${'$'}${'$'}

        ${'$'}${'$'}\unknown{x}${'$'}${'$'}

        # 第二章
        ![图](a.png)
        完。
    """.trimIndent()

    @Test
    fun everyKindOfBlockComesBack() = runTest {
        val book = BookFormats.read(markdown.encodeToByteArray(), "a.md")
        assertNotNull(book.chapters.flatMap { it.blocks }.filterIsInstance<Block.Formula>().first().math)
        val copy = PreparedBook.write(book, "s")
        assertSameBook(book, assertNotNull(PreparedBook.read(copy, "s") { null }))
    }

    @Test
    fun notesAndTheirPlacesInTheTextComeBack() = runTest {
        val text = BookText("正文1", listOf(StyleSpan(2, 3, TextStyleKind.NOTE, "n#1")))
        val book = BookContent(
            "题", "作者", listOf(Chapter("", listOf(Block.Paragraph(text, quote = 1, verse = true, centered = true), Block.Rule)), Chapter("空", emptyList())),
            notes = mapOf("n#1" to listOf(Block.Paragraph(BookText("注释")))), coverPath = "c.jpg",
        )
        val copy = PreparedBook.write(book, "s")
        val read = assertNotNull(PreparedBook.read(copy, "s") { it.encodeToByteArray() })
        assertSameBook(book, read)
        assertIs<Block.Paragraph>(assertNotNull(read.notes["n#1"]).single())
        assertNull(read.notes["n#2"])
        assertEquals("p", read.image("p")?.decodeToString())
    }

    @Test
    fun anythingElseIsReadFromTheBookAgain() = runTest {
        val copy = PreparedBook.write(BookFormats.read(markdown.encodeToByteArray(), "a.md"), "1|5:6")
        assertNull(PreparedBook.read(copy, "1|5:7") { null }, "another file or version")
        assertNull(PreparedBook.read(copy.copyOf(copy.size - 1), "1|5:6") { null }, "cut short")
        assertNull(PreparedBook.read(ByteArray(0), "1|5:6") { null })
        assertNull(PreparedBook.read(ByteArray(40) { -1 }, "1|5:6") { null })
    }
}
