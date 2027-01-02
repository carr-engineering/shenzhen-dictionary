package com.szdict.core

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.szdict.core.api.DictError
import com.szdict.core.api.DictException
import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.GrammarBlock
import com.szdict.core.api.GrammarRun
import com.szdict.core.api.Script
import com.szdict.core.api.UiLang
import com.szdict.core.api.plainText
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A small `packs/grammar.db` in the format of contract/SCHEMA.md: two points, three lessons. */
object GrammarFixture {
    private const val BODY = """{"pat":[[{"t":"Subject + "},{"w":"把","h":"把"},{"t":" + Object + Verb"}]],
        "x":[{"b":"h","l":1,"r":[{"t":"When to use it"}]},
             {"b":"p","r":[{"t":"Use "},{"w":"发","h":"發","k":"0123456789abcdef","s":1},{"t":" here, see "},{"t":"a.example","u":"https://a.example/x"}]},
             {"b":"pat","r":[{"t":"A + B","s":3}]},
             {"b":"ex","x":[["我发了。","我發了。","Wǒ fā le.","I sent it.",[0,1,2,0,1,1,0,1,0]]]},
             {"b":"ex","x":[["我了发。","我了發。","","" ]],"bad":1},
             {"b":"tab","h":[[{"t":"Word"}]],"c":[[[{"t":"one"}]],[[{"t":"two"}]]]},
             {"b":"ul","i":[[{"t":"a"}],[{"t":"b"}]]},{"b":"ol","i":[[{"t":"c"}]]},
             {"b":"video","r":[{"t":"from a later pack"}]}],
        "ex":[["𠮷：他发了。","𠮷：他發了。","Tā fā le.","He sent it.",[2,1,0,0,2,1]]],"see":["bbbbb2","gone00"],"src":[{"t":"Written for this test."}]}"""

    private fun deflate(s: String, dict: ByteArray): ByteArray {
        val d = Deflater(9, true)
        d.setDictionary(dict)
        d.setInput(s.toByteArray()); d.finish()
        val out = ByteArrayOutputStream(); val buf = ByteArray(1024)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    /** Writes the pack into [dir]; [wordKey] (hex natural key) gets the lessons bbbbb2 and aaaaa1. */
    fun write(dir: File, wordKey: String) {
        val file = File(File(dir, "packs").apply { mkdirs() }, "grammar.db")
        file.delete()
        val db = BundledSQLiteDriver().open(file.absolutePath)
        val dict = """{"b":"p","r":[{"t":""".toByteArray()
        db.execSQL("CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL)")
        db.execSQL("CREATE TABLE category(id INTEGER PRIMARY KEY, en TEXT NOT NULL, hans TEXT NOT NULL, hant TEXT NOT NULL)")
        db.execSQL("CREATE TABLE point(id INTEGER PRIMARY KEY, level INTEGER NOT NULL, ord INTEGER NOT NULL, category INTEGER NOT NULL, hans TEXT NOT NULL, hant TEXT NOT NULL, gloss_en TEXT NOT NULL, gloss_hans TEXT NOT NULL, gloss_hant TEXT NOT NULL)")
        db.execSQL("CREATE TABLE lesson(id TEXT PRIMARY KEY, slug TEXT NOT NULL, title TEXT NOT NULL, levels TEXT NOT NULL, body BLOB NOT NULL)")
        db.execSQL("CREATE TABLE point_lesson(point INTEGER NOT NULL, ord INTEGER NOT NULL, lesson TEXT NOT NULL, PRIMARY KEY(point, ord)) WITHOUT ROWID")
        db.execSQL("CREATE TABLE word(key BLOB PRIMARY KEY, hans TEXT NOT NULL, hant TEXT NOT NULL) WITHOUT ROWID")
        db.execSQL("CREATE TABLE word_lesson(key BLOB NOT NULL, ord INTEGER NOT NULL, lesson TEXT NOT NULL, PRIMARY KEY(key, ord)) WITHOUT ROWID")
        db.execSQL("CREATE TABLE sentence_word(id INTEGER PRIMARY KEY, key BLOB NOT NULL)")
        db.execSQL("INSERT INTO sentence_word VALUES (1, x'0123456789ABCDEF'), (2, x'00000000000000AA')")
        db.execSQL("INSERT INTO category VALUES (1, 'Special sentence patterns', '特殊句型', '特殊句型')")
        db.execSQL("INSERT INTO point VALUES (20, 3, 0, 1, '把字句', '把字句', 'The 把 sentence', '特殊句型', '特殊句型')")
        db.execSQL("INSERT INTO point VALUES (10, 1, 0, 1, '发', '發', 'To send', '动词', '動詞')")
        db.execSQL("INSERT INTO point_lesson VALUES (20, 0, 'aaaaa1'), (20, 1, 'bbbbb2'), (10, 0, 'ccccc3')")
        fun blob(sql: String, vararg args: Any) {
            val st = db.prepare(sql)
            args.forEachIndexed { i, a -> if (a is ByteArray) st.bindBlob(i + 1, a) else st.bindText(i + 1, a.toString()) }
            st.step(); st.close()
        }
        blob("INSERT INTO body_dict VALUES (1, ?)", dict)
        blob("INSERT INTO lesson VALUES ('aaaaa1', 'using-ba', ?, '[3]', ?)", """[{"t":"Using "},{"w":"发","h":"發"}]""", deflate(BODY, dict))
        for ((id, title) in listOf("bbbbb2" to "Second", "ccccc3" to "Third")) {
            blob("INSERT INTO lesson VALUES (?, ?, ?, '[]', ?)", id, title.lowercase(), """[{"t":"$title"}]""", deflate("""{"x":[],"src":[]}""", dict))
        }
        val key = wordKey.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        blob("INSERT INTO word VALUES (?, '发送', '發送')", key)
        blob("INSERT INTO word_lesson VALUES (?, 0, 'bbbbb2')", key)
        blob("INSERT INTO word_lesson VALUES (?, 1, 'aaaaa1')", key)
        db.close()
    }
}

class GrammarPackTest {
    private fun with(mode: DictMode = DictMode.MANDARIN, pack: Boolean = true, wordKey: String? = null, block: suspend (Dictionary, Int) -> Unit) = runBlocking {
        val dir = Fixture.standard().apply { entry("發送", "发送", "fa1 song4", "to send", 900, 9000, flags = 2 or 256) }.build()
        suspend fun open() = DictionaryFactory.open(dir.absolutePath, mode)
        if (mode == DictMode.CANTONESE) File(dir, "mandarin.db").copyTo(File(dir, "cantonese.db"))
        val probe = open()
        val card = probe.search("发送", Script.SIMPLIFIED).chinese.sections.flatMap { s -> s.groups.flatMap { it.cards } + s.cards }.first { it.simplified == "发送" }
        probe.close()
        if (pack) GrammarFixture.write(dir, wordKey ?: card.naturalKey)
        val dict = open()
        try { block(dict, card.id) } finally { dict.close() }
    }

    @Test
    fun pointsComeByLevelWithTheirLessons() = with { dict, _ ->
        val points = dict.grammarPoints()
        assertEquals(listOf(10, 20), points.map { it.id })
        assertEquals("發", points[0].title(Script.TRADITIONAL))
        assertEquals("動詞", points[0].gloss.text(UiLang.ZH_HANT))
        assertEquals("Special sentence patterns", points[1].category.text(UiLang.EN))
        assertEquals(listOf("aaaaa1", "bbbbb2"), points[1].lessons.map { it.id })
        assertEquals("Using 發", points[1].lessons[0].title.plainText(Script.TRADITIONAL))
        assertEquals(listOf(3), points[1].lessons[0].levels)
    }

    @Test
    fun lessonsBeyondHskComeByTitle() = with { dict, _ ->
        assertEquals(listOf("bbbbb2", "ccccc3"), dict.grammarBeyondHsk().map { it.id })
    }

    @Test
    fun aLessonHasItsBlocksPointsAndRelatedLessons() = with { dict, _ ->
        val lesson = assertNotNull(dict.grammarLesson("aaaaa1"))
        assertEquals("Subject + 把 + Object + Verb", lesson.patterns.single().plainText(Script.SIMPLIFIED))
        // The block kind this build does not know is left out; the others keep their order.
        assertEquals(8, lesson.blocks.size)
        assertEquals("When to use it", (lesson.blocks[0] as GrammarBlock.Heading).text.plainText(Script.SIMPLIFIED))
        val word = (lesson.blocks[1] as GrammarBlock.Paragraph).text[1] as GrammarRun.Word
        assertTrue(word.bold && !word.italic && word.naturalKey == "0123456789abcdef")
        assertEquals("https://a.example/x", ((lesson.blocks[1] as GrammarBlock.Paragraph).text[3] as GrammarRun.Link).url)
        assertEquals("我發了。", (lesson.blocks[3] as GrammarBlock.Examples).items.single().text(Script.TRADITIONAL))
        assertTrue((lesson.blocks[4] as GrammarBlock.Examples).incorrect)
        assertTrue((lesson.blocks[4] as GrammarBlock.Examples).items.single().words.isEmpty())
        assertEquals(2, (lesson.blocks[5] as GrammarBlock.Table).rows.size)
        assertTrue((lesson.blocks[7] as GrammarBlock.Bullets).ordered)
        assertEquals(listOf(20), lesson.points.map { it.id })
        assertEquals(listOf("bbbbb2"), lesson.related.map { it.id })
        assertNull(dict.grammarLesson("zzzzz9"))
    }

    @Test
    fun aSentenceHasItsWords() = with { dict, _ ->
        val lesson = assertNotNull(dict.grammarLesson("aaaaa1"))
        val sent = (lesson.blocks[3] as GrammarBlock.Examples).items.single()
        assertEquals(
            listOf(GrammarRun.Word("我", "我", "00000000000000aa"), GrammarRun.Word("发", "發", "0123456789abcdef"), GrammarRun.Word("了", "了", null)),
            sent.words.map(sent::word),
        )
        // Offsets are UTF-16: 𠮷 before the first word takes two units.
        val other = lesson.examples.single()
        assertEquals(listOf(3 to 4, 4 to 6), other.words.map { it.start to it.end })
        assertEquals(listOf("他", "發了"), other.words.map { other.word(it).traditional })
    }

    @Test
    fun aFlaggedWordHasItsLessonsByLevelThoseWithoutOneLast() = with { dict, id ->
        val entry = dict.entryDetail(id, Script.SIMPLIFIED)
        assertEquals(1, entry.grammarKeys.size)
        assertEquals(listOf("aaaaa1", "bbbbb2"), dict.grammarOf(entry).map { it.id })
        val other = dict.search("你好", Script.SIMPLIFIED).chinese.sections.flatMap { s -> s.groups.flatMap { it.cards } + s.cards }.first()
        assertTrue(dict.entryDetail(other.id, Script.SIMPLIFIED).grammarKeys.isEmpty())
    }

    @Test
    fun withoutThePackWordsHaveNoLessonsAndTheListSaysWhatIsMissing() = with(pack = false) { dict, id ->
        assertTrue(dict.grammarOf(dict.entryDetail(id, Script.SIMPLIFIED)).isEmpty())
        val e = assertFailsWith<DictException> { dict.grammarPoints() }
        assertTrue(e.error is DictError.AssetMissing)
    }

    /** The pack names words by their Mandarin key; a Cantonese entry finds its lessons by its headword (DATA-219). */
    @Test
    fun cantoneseHasTheSameLessonsWithItsOwnEntries() = with(DictMode.CANTONESE, wordKey = "00000000000000aa") { dict, id ->
        assertEquals(listOf(10, 20), dict.grammarPoints().map { it.id })
        assertNotNull(dict.grammarLesson("aaaaa1"))
        assertEquals(listOf("aaaaa1", "bbbbb2"), dict.grammarOf(dict.entryDetail(id, Script.TRADITIONAL)).map { it.id })
        assertNull(dict.idForKey("00000000000000aa"))
        assertEquals(id, dict.grammarWordId(GrammarRun.Word("发送", "發送", "00000000000000aa")))
        assertNull(dict.grammarWordId(GrammarRun.Word("发送", "发送", "00000000000000aa")))
        assertNull(dict.grammarWordId(GrammarRun.Word("发送", "發送", null)))
    }
}
