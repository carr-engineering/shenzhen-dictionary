package com.szdict.app.feature.books

import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.BookException
import com.szdict.app.feature.books.format.BookFormats
import com.szdict.app.feature.books.format.BookProblem
import com.szdict.app.feature.books.format.ContentsEntry
import com.szdict.app.feature.books.format.ContentsTree
import com.szdict.app.feature.books.format.Latex
import com.szdict.app.feature.books.format.MathNode
import com.szdict.app.feature.books.format.PlainText
import com.szdict.app.feature.books.format.TextStyleKind
import com.szdict.app.feature.books.format.linear
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.feature.books.format.resolvePath
import com.szdict.app.feature.books.format.texts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A zip without compression, for books made in a test. */
internal fun zipOf(vararg files: Pair<String, String>): ByteArray {
    val out = ArrayList<Byte>()
    fun short(n: Int) { out += (n and 0xFF).toByte(); out += (n shr 8 and 0xFF).toByte() }
    fun int(n: Int) { short(n and 0xFFFF); short(n ushr 16) }
    val at = ArrayList<Int>()
    for ((name, text) in files) {
        val n = name.encodeToByteArray(); val t = text.encodeToByteArray()
        at += out.size
        int(0x04034b50); short(20); short(0x0800); short(0); int(0); int(0); int(t.size); int(t.size); short(n.size); short(0)
        out += n.toList(); out += t.toList()
    }
    val central = out.size
    files.forEachIndexed { i, (name, text) ->
        val n = name.encodeToByteArray(); val t = text.encodeToByteArray()
        int(0x02014b50); short(20); short(20); short(0x0800); short(0); int(0); int(0); int(t.size); int(t.size)
        short(n.size); short(0); short(0); short(0); short(0); int(0); int(at[i])
        out += n.toList()
    }
    val size = out.size - central
    int(0x06054b50); short(0); short(0); short(files.size); short(files.size); int(size); int(central); short(0)
    return out.toByteArray()
}

private const val CONTAINER = """<?xml version="1.0"?><container><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>"""

class BookFormatsTest {
    private fun epub(body: String, opfExtra: String = "", vararg more: Pair<String, String>) = zipOf(
        "mimetype" to "application/epub+zip",
        "META-INF/container.xml" to CONTAINER,
        "OEBPS/book.opf" to """<package xmlns:dc="x"><metadata><dc:title>朝花夕拾</dc:title><dc:creator>鲁迅</dc:creator>$opfExtra</metadata>
            <manifest><item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/><item id="a" href="text/a%201.xhtml" media-type="application/xhtml+xml"/></manifest>
            <spine><itemref idref="a"/></spine></package>""",
        "OEBPS/nav.xhtml" to """<html><body><nav epub:type="toc"><ol><li><a href="text/a%201.xhtml#one">一</a></li><li><a href="text/a%201.xhtml#two">二</a></li></ol></nav></body></html>""",
        "OEBPS/text/a 1.xhtml" to "<html><head><title>x</title></head><body>$body</body></html>",
        *more,
    )

    private suspend fun read(bytes: ByteArray, name: String = "a.epub"): BookContent = BookFormats.read(bytes, name)
    private fun BookContent.blocks() = chapters.flatMap { it.blocks }

    @Test
    fun epubKeepsStructure() = runTest {
        val book = read(epub("""
            <h2 id="one">一 狗·<b>猫</b></h2>
            <p>他走<em>进</em>来，
               坐下<a epub:type="noteref" href="#n1">1</a>。<ruby>漢<rp>(</rp><rt>hàn</rt><rp>)</rp></ruby>字</p>
            <ul><li>甲<ul><li>乙</li></ul></li></ul>
            <h2 id="two">二</h2>
            <blockquote><p>诗一行<br/>诗二行</p></blockquote>
            <figure><img src="../img/p.jpg"/><figcaption>图</figcaption></figure>
            <table><tr><th>名</th><th>数</th></tr><tr><td>甲</td><td>1</td></tr></table>
            <aside epub:type="footnote" id="n1"><p>注释。</p></aside>
        """))
        assertEquals("朝花夕拾", book.title)
        assertEquals("鲁迅", book.author)
        assertEquals(listOf("一", "二"), book.chapters.map { it.title })
        val p = book.chapters[0].blocks[1] as Block.Paragraph
        assertEquals("他走进来，坐下1。漢字", p.text.text)
        assertEquals(TextStyleKind.ITALIC, p.text.spans[0].kind)
        val note = p.text.spans.single { it.kind == TextStyleKind.NOTE }
        assertEquals("注释。", (book.notes[note.data]!!.single() as Block.Paragraph).text.text)
        assertEquals(listOf(0, 1), book.chapters[0].blocks.filterIsInstance<Block.ListItem>().map { it.depth })
        val verse = book.chapters[1].blocks[1] as Block.Paragraph
        assertTrue(verse.verse && verse.quote == 1 && verse.text.text == "诗一行\n诗二行")
        assertEquals("OEBPS/img/p.jpg", (book.chapters[1].blocks[2] as Block.Image).path)
        assertTrue((book.chapters[1].blocks[3] as Block.Table).header)
        assertTrue(book.blocks().none { b -> b.texts.any { "注释" in it.text } })
    }

    private fun BookContent.outline() = contents.map { "${it.level} ${it.title} ${it.chapter}:${it.block}" }

    @Test
    fun contentsKeepTheirLevels() = runTest {
        val body = """<h1 id="p1">上部</h1><h2 id="a">甲</h2><p>一</p><h2 id="b">乙</h2><p>二</p><h3 id="b1">乙一</h3><p>三</p><h1 id="p2">下部</h1><p>四</p><h2 id="c">丙</h2><p>五</p>"""
        fun a(id: String, title: String) = """<a href="text/a%201.xhtml#$id">$title</a>"""
        val nested = """<html><body><nav epub:type="toc"><ol><li>${a("p1", "上部")}<ol><li>${a("a", "甲")}</li><li>${a("b", "乙")}<ol><li>${a("b1", "乙一")}</li></ol></li></ol></li><li><span>下部</span><ol><li>${a("c", "丙")}</li></ol></li></ol></nav></body></html>"""
        val book = read(zipOf(
                "META-INF/container.xml" to CONTAINER,
                "OEBPS/book.opf" to """<package><manifest><item id="nav" href="nav.xhtml" properties="nav"/><item id="a" href="text/a%201.xhtml"/></manifest><spine><itemref idref="a"/></spine></package>""",
                "OEBPS/nav.xhtml" to nested, "OEBPS/text/a 1.xhtml" to "<html><body>$body</body></html>",
        ))
        // The page with only `上部` opens the chapter after it; a heading without a link leads to its first chapter.
        assertEquals(listOf("上部 · 甲", "乙", "乙一", "丙"), book.chapters.map { it.title })
        assertEquals(listOf("0 上部 0:0", "1 甲 0:1", "1 乙 1:0", "2 乙一 2:0", "0 下部 3:0", "1 丙 3:0"), book.outline())
        val ncx = """<ncx><navMap><navPoint><navLabel><text>上部</text></navLabel><content src="text/a%201.xhtml#p1"/><navPoint><navLabel><text>甲</text></navLabel><content src="text/a%201.xhtml#a"/></navPoint></navPoint><navPoint><navLabel><text>下部</text></navLabel><content src="text/a%201.xhtml#p2"/></navPoint></navMap></ncx>"""
        val old = read(zipOf(
            "META-INF/container.xml" to CONTAINER,
            "OEBPS/book.opf" to """<package><manifest><item id="x" href="toc.ncx" media-type="application/x-dtbncx+xml"/><item id="a" href="text/a%201.xhtml"/></manifest><spine toc="x"><itemref idref="a"/></spine></package>""",
            "OEBPS/toc.ncx" to ncx, "OEBPS/text/a 1.xhtml" to "<html><body>$body</body></html>",
        ))
        assertEquals(listOf("0 上部 0:0", "1 甲 0:1", "0 下部 1:0"), old.outline())
    }

    @Test
    fun headingsOfMarkdownAreContentsWithoutMoreChapters() = runTest {
        val book = read("前言\n\n# 一\n\n甲\n\n### 细节\n\n乙\n\n## 小节\n\n丙\n\n# 二\n\n丁".encodeToByteArray(), "a.md")
        assertEquals(listOf("", "一", "二"), book.chapters.map { it.title })
        assertEquals(listOf("0  0:0", "0 一 1:0", "1 细节 1:2", "1 小节 1:4", "0 二 2:0"), book.outline())
    }

    @Test
    fun sectionsOpenAndClose() {
        val tree = ContentsTree(listOf(0, 1, 2, 1, 0, 1).mapIndexed { i, level -> ContentsEntry("$i", level, i) })
        assertEquals(setOf(0, 1, 4), tree.sections)
        assertEquals(listOf(0, 4), tree.visible(emptySet()))
        assertEquals(listOf(0, 1, 3, 4), tree.visible(setOf(0)))
        assertEquals(listOf(0, 4), tree.visible(setOf(1)), "a section inside a closed one stays out of sight")
        assertEquals(tree.entries.indices.toList(), tree.visible(tree.sections))
        assertEquals(listOf(1, 0), tree.above(2))
        assertEquals(3, tree.at(3, 9))
    }

    @Test
    fun locksAreFoundBeforeAnythingIsKept() = runTest {
        val locked = """<encryption><enc:EncryptedData><enc:EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/></enc:EncryptedData></encryption>"""
        val font = """<encryption><EncryptedData><EncryptionMethod Algorithm="http://www.idpf.org/2008/embedding"/></EncryptedData></encryption>"""
        suspend fun problem(vararg more: Pair<String, String>) = assertFailsWith<BookException> { read(epub("<p>一</p>", "", *more)) }.problem
        assertEquals(BookProblem.LOCKED_ADOBE, problem("META-INF/encryption.xml" to locked, "META-INF/rights.xml" to "<r/>"))
        assertEquals(BookProblem.LOCKED_PASSWORD, problem("META-INF/encryption.xml" to locked, "META-INF/license.lcpl" to "{}"))
        assertEquals(BookProblem.LOCKED_APPLE, problem("META-INF/encryption.xml" to locked, "META-INF/sinf.xml" to "<s/>"))
        assertEquals("一", read(epub("<p>一</p>", "", "META-INF/encryption.xml" to font)).blocks().first().texts[0].text)
        assertEquals(BookProblem.FIXED_LAYOUT, assertFailsWith<BookException> { read(epub("<p>一</p>", """<meta property="rendition:layout">pre-paginated</meta>""")) }.problem)
        assertEquals(BookProblem.PDF, assertFailsWith<BookException> { read("%PDF-1.7".encodeToByteArray(), "a.pdf") }.problem)
        assertEquals(BookProblem.UNSUPPORTED, assertFailsWith<BookException> { read(zipOf("a.txt" to "x"), "a.zip") }.problem)
        assertEquals(BookProblem.EMPTY, assertFailsWith<BookException> { read(ByteArray(0), "a.txt") }.problem)
        assertEquals(BookProblem.LOCKED_KINDLE, assertFailsWith<BookException> { read("TPZ".encodeToByteArray(), "a.azw3") }.problem)
    }

    @Test
    fun damagedMarkupIsStillRead() = runTest {
        val book = read(epub("<h2 id=one>一<p>甲 & 乙 &nbsp;丙<p>丁<br>戊</div></i><table><tr><td>a<td>b<tr><td>c</table>"))
        assertTrue(book.blocks().any { b -> b.texts.any { "甲 & 乙" in it.text } })
        val table = book.blocks().filterIsInstance<Block.Table>().single()
        assertEquals(listOf(listOf("a", "b"), listOf("c", "")), table.rows.map { r -> r.map { it.text } })
    }

    @Test
    fun markdown() = runTest {
        val book = read("""
            ---
            title: 笔记
            author: 甲
            ---
            # 第一章

            这是**重要**的*一句*
            话[^1]，见[网页](https://example.com/a_(b))。

            - [x] 做完
            - 一
              - 二

            | 名 | 数 |
            |:--|--:|
            | 甲 | 1 |

            $$
            \frac{a^2}{b} = c
            $$

            质量是 ${'$'}E = mc^2${'$'} 。

            # 第二章

            ```
            code *x*
            ```

            > 引用

            [^1]: 注释。
        """.trimIndent().encodeToByteArray(), "x.md")
        assertEquals("笔记" to "甲", book.title to book.author)
        assertEquals(listOf("第一章", "第二章"), book.chapters.map { it.title })
        val b = book.chapters[0].blocks
        val p = b[1] as Block.Paragraph
        assertEquals("这是重要的一句话1，见网页。", p.text.text)
        assertEquals(listOf(TextStyleKind.BOLD, TextStyleKind.ITALIC, TextStyleKind.NOTE), p.text.spans.map { it.kind })
        assertEquals("注释。", (book.notes["1"]!!.single() as Block.Paragraph).text.text)
        assertEquals(listOf("☑", "•", "•"), b.filterIsInstance<Block.ListItem>().map { it.marker })
        assertEquals(listOf(0, 0, 1), b.filterIsInstance<Block.ListItem>().map { it.depth })
        assertEquals("1", b.filterIsInstance<Block.Table>().single().rows[1][1].text)
        assertNotNull(b.filterIsInstance<Block.Formula>().single().math)
        assertEquals("质量是 E = mc² 。", (b.last() as Block.Paragraph).text.text)
        assertEquals("code *x*", (book.chapters[1].blocks[1] as Block.Code).text)
        assertEquals(1, (book.chapters[1].blocks[2] as Block.Paragraph).quote)
    }

    @Test
    fun gutenbergText() = runTest {
        val book = read("""
            The Project Gutenberg eBook of 西遊記

            Title: 西遊記

            Author: Cheng'en Wu

            Language: Chinese

            *** START OF THE PROJECT GUTENBERG EBOOK 西遊記 ***

            第一回

            靈根育孕源流出

            　　詩曰：混沌未分天地亂，茫茫渺渺無人見。自從盤古破鴻蒙，開闢從茲清濁辨。覆載群生仰至仁。

            第二回  悟徹菩提真妙理

            　　話表美猴王得了姓名，怡然踴躍，對菩提前作禮啟謝。那祖師即命大眾引孫悟空出二門外。

            *** END OF THE PROJECT GUTENBERG EBOOK 西遊記 ***
            licence
        """.trimIndent().encodeToByteArray(), "pg.txt")
        assertEquals("西遊記" to "Cheng'en Wu", book.title to book.author)
        assertEquals(listOf("第一回 靈根育孕源流出", "第二回  悟徹菩提真妙理"), book.chapters.map { it.title })
        assertTrue(book.blocks().none { b -> b.texts.any { "licence" in it.text } })
    }

    @Test
    fun wrappedLinesJoin() = runTest {
        val text = "It was a long line that somebody wrapped at about seventy characters, as\nmost old text files are, and it must read as one _single_ paragraph.\n\nThe next one."
        val b = read(text.encodeToByteArray(), "My_story.txt").also { assertEquals("My story", it.title) }.blocks()
        assertEquals(2, b.size)
        assertEquals("It was a long line that somebody wrapped at about seventy characters, as most old text files are, and it must read as one single paragraph.", b[0].texts[0].text)
        assertEquals(12, PlainText.number("十二")); assertEquals(120, PlainText.number("一百二十")); assertEquals(25, PlainText.number("廿五")); assertEquals(107, PlainText.number("一〇七"))
    }

    @Test
    fun formulas() {
        fun text(s: String) = Latex.parse(s)?.let(::linear)?.replace(Regex(" +"), " ")?.trim()
        assertEquals("(a + b)/2", text("\\frac{a+b}{2}"))
        assertEquals("√(a² + b²)", text("\\sqrt{a^2+b^2}"))
        assertEquals("x₁ ≤ α", text("x_1 \\le \\alpha"))
        assertTrue(Latex.parse("\\begin{pmatrix}1&2\\\\3&4\\end{pmatrix}") is MathNode.Fenced)
        assertNull(Latex.parse("\\unknowncommand{x}"))
        assertNull(Latex.parse("\\frac{a}{"))
    }

    @Test
    fun pathsAndLanguage() {
        assertEquals("OEBPS/img/a b.png", resolvePath("OEBPS/text", "../img/a%20b.png"))
        assertEquals("图.png", resolvePath("", "%E5%9B%BE.png"))
        assertTrue(looksChinese("他说 hello，然后走了"))
        assertTrue(!looksChinese("The word 茶 means tea in Chinese"))
    }
}

class BookTableTest {
    @Test
    fun columnsShareThePage() {
        assertEquals(Int.MAX_VALUE, columnLimit(intArrayOf(100, 150), 300))         // fits as it is
        assertEquals(200, columnLimit(intArrayOf(100, 500), 300))                   // the wide column takes what is left
        assertEquals(100, columnLimit(intArrayOf(400, 500, 600), 300))
    }
}

class HardWordsTest {
    private fun word(id: Int, level: Int?, own: Boolean) =
        com.szdict.core.api.PassageSegment(0, 2, true, id, com.szdict.core.api.Reading("", "", emptyList(), emptyList()), false, hskLevel = level, hskWord = own)

    @Test
    fun readingsShowForWordsTheUserDoesNotKnow() {
        val mode = com.szdict.core.api.DictMode.MANDARIN
        val knows = com.szdict.core.user.Knowledge(level = 3, marks = mapOf(1 to false, 2 to true))
        val prefs = com.szdict.app.ui.kit.DisplayPrefs(onlyUnknown = true, knowledge = listOf(knows, knows))
        assertTrue(!prefs.showsReading(word(5, 3, true), mode))      // a word of the level
        assertTrue(prefs.showsReading(word(5, 4, true), mode))
        assertTrue(prefs.showsReading(word(5, null, false), mode))   // outside HSK, with a character outside it
        assertTrue(prefs.showsReading(word(1, 2, true), mode))       // the user says they do not know it
        assertTrue(!prefs.showsReading(word(2, null, false), mode))
        // KNOW-006: 一个 is no word of HSK, its characters are; a mark of the user's goes before that too.
        assertTrue(!prefs.showsReading(word(5, 1, false), mode))
        assertTrue(prefs.showsReading(word(1, 1, false), mode))
        assertTrue(prefs.copy(byCharacters = false).showsReading(word(5, 1, false), mode))
        // All of them, and none.
        assertTrue(prefs.copy(onlyUnknown = false).showsReading(word(2, 1, true), mode))
        assertTrue(!prefs.copy(showPronunciation = false).showsReading(word(1, null, false), mode))
    }
}
