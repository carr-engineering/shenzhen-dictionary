package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.BookException
import com.szdict.app.feature.books.format.BookFormats
import com.szdict.app.feature.books.format.PreparedBook
import com.szdict.app.feature.books.format.decodeText
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.feature.books.format.texts
import java.io.File
import java.nio.charset.Charset
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class BookCorpusTest {
    @Test
    fun oldEncodings() {
        val simplified = "他把书放在桌上，然后走了出去。这时天已经黑了，街上没有人。".repeat(20)
        val traditional = "他把書放在桌上，然後走了出去。這時天已經黑了，街上沒有人。".repeat(20)
        assertEquals(simplified, decodeText(simplified.toByteArray(Charset.forName("GB18030"))))
        assertEquals(traditional, decodeText(traditional.toByteArray(Charset.forName("Big5"))))
        assertEquals(simplified, decodeText("\uFEFF$simplified".toByteArray(Charsets.UTF_16LE)))
        assertEquals("café crème", decodeText("café crème".toByteArray(Charsets.ISO_8859_1)))
    }

    /** The books every library starts with: whole and with their chapters (TXT-126). */
    @Test
    fun booksToStartWith() = runBlocking {
        val chapters = mapOf("zhiminiao" to 7, "luohuasheng" to 1, "yijianxiaoshi" to 1, "hulanhezhuan" to 7..60)
        for ((name, expected) in chapters) {
            val file = BookSamples.fileName(BookRecord.SAMPLE_PREFIX + name)
            val book = BookFormats.read(File("src/commonMain/composeResources/files/books/$file").readBytes(), file)
            assertSameBook(book, PreparedBook.read(PreparedBook.write(book, "s"), "s", book.image)!!)
            val count = book.chapters.size
            println("$name: $count chapters, ${book.length} characters")
            if (expected is IntRange) assertTrue(count in expected, "$name: $count") else assertEquals(expected, count, name)
            assertTrue(looksChinese(book.chapters.first().blocks.flatMap { it.texts }.joinToString { it.text }))
        }
        assertEquals(chapters.keys.toList(), BookSamples.all.map { it.file.removePrefix(BookRecord.SAMPLE_PREFIX) })
        // The licence of the stories asks for the names of the people who made them.
        val stories = BookFormats.read(File("src/commonMain/composeResources/files/books/zhiminiao.epub").readBytes(), "zhiminiao.epub")
        val credits = stories.chapters.last().blocks.flatMap { it.texts }.joinToString(" ") { it.text }
        for (name in listOf("Vicky Liu", "Wiehan de Jager", "creativecommons.org/licenses/by")) assertTrue(name in credits, name)
        assertEquals(BookSamples.all.first().title, stories.title)
        assertContentEquals(stories.cover, BookFormats.cover(File("src/commonMain/composeResources/files/books/zhiminiao.epub").readBytes()))
        // The file says "African Storybook Project", which a cover cuts off.
        assertTrue(stories.author.startsWith(BookSamples.all.first().author), stories.author)
        println(stories.chapters.joinToString { "${it.title} (${it.blocks.size})" })
    }

    /** Prints what the readers make of a folder of real books: `BOOK_CORPUS=folder`. */
    @Test
    fun corpus() = runBlocking {
        val dir = System.getenv("BOOK_CORPUS")?.let(::File) ?: return@runBlocking
        for (f in dir.listFiles()!!.sorted()) {
            val t = System.nanoTime()
            try {
                val b = BookFormats.read(f.readBytes(), f.name)
                println("#### ${f.name} ${(System.nanoTime() - t) / 1_000_000} ms | ${b.title} | ${b.author} | zh=${looksChinese(b.chapters[0].blocks.flatMap { it.texts }.joinToString { it.text })} | ${b.length} chars, ${b.chapters.size} chapters, ${b.notes.size} notes, cover ${b.cover?.size}")
                b.chapters.forEach { c -> println("  ${c.length}\t${c.title.take(70)}\t| ${c.blocks.take(3).joinToString(" / ") { x -> x::class.simpleName!!.take(3) + ":" + x.texts.joinToString(";") { it.text }.take(40).replace("\n", "⏎") }}") }
            } catch (e: BookException) { println("#### ${f.name} PROBLEM ${e.problem} ${e.cause}") }
        }
    }
}
