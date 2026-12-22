package com.szdict.core

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.EnglishForm
import com.szdict.core.api.EnglishPart
import com.szdict.core.api.EnglishRedirect
import com.szdict.core.api.Script
import com.szdict.core.api.SearchSide
import com.szdict.core.api.SectionKind
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.SpanKind
import com.szdict.core.domain.EnglishIndex
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A small `packs/english.db` in the format of contract/SCHEMA.md, written beside a fixture dataset. */
object EnglishFixture {
    class Row(val word: String, val phon: String?, val band: Int, val lines: List<String>, val forms: String? = null, val lemma: String? = null, val lemmaForms: String? = null)

    val rows = listOf(
        Row("bank", "bæŋk", 1, listOf("n. 银行, 堤, 岸", "[医] 库"), "p:banked/d:banked/i:banking/3:banks/s:banks"),
        Row("fan", "fæn", 2, listOf("n. 风扇, 迷, 狂热者", "vt. 煽动, 刺激"), "p:fanned/d:fanned/i:fanning/3:fans/s:fans"),
        Row("seat", "siːt", 1, listOf("n. 座, 座位", "vt. 使坐下"), "p:seated/d:seated/i:seating/3:seats/s:seats"),
        Row("belt", "belt", 2, listOf("n. 带子, 地带"), "s:belts"),
        Row("apple", "ˈæpl", 2, listOf("n. 苹果, 家伙"), "s:apples"),
        Row("please", "pliːz", 1, listOf("adv. 请"), null),
        Row("fasten", "ˈfɑːsən", 3, listOf("vt. 拴紧, 使固定, 系"), "p:fastened/d:fastened/i:fastening/3:fastens"),
        Row("your", "jʊə", 1, listOf("pron. 你的, 你们的"), null),
        Row("seat belt", null, 0, listOf("安全带"), "s:seat belts"),
        Row("banked", "bæŋkt", 0, listOf("a. 有坡面的；堆积的"), null),
        Row("apples", "ˈæplz", 0, emptyList(), null, lemma = "apple", lemmaForms = "s"),
        Row("Marcus", "ˈmɑːkəs", 3, listOf("n. 马库斯（男子名）"), null),
    )

    private fun deflate(s: String): ByteArray {
        val d = Deflater(9, true)
        d.setInput(s.toByteArray()); d.finish()
        val out = ByteArrayOutputStream(); val buf = ByteArray(1024)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return out.toByteArray()
    }

    /** Writes `packs/english.db` into [dir]. */
    fun write(dir: File) {
        val packs = File(dir, "packs").apply { mkdirs() }
        val file = File(packs, "english.db")
        file.delete()
        val db = BundledSQLiteDriver().open(file.absolutePath)
        db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT) WITHOUT ROWID")
        db.execSQL("CREATE TABLE body_dict(id INTEGER PRIMARY KEY, dict BLOB NOT NULL)")
        db.execSQL("CREATE TABLE en(id INTEGER PRIMARY KEY, word TEXT NOT NULL, rank INTEGER, band INTEGER NOT NULL, phon TEXT, pos TEXT, forms TEXT, lemma TEXT, lemma_forms TEXT, body BLOB NOT NULL)")
        db.execSQL("CREATE TABLE en_key(key TEXT NOT NULL, id INTEGER NOT NULL, kind INTEGER NOT NULL, form TEXT, PRIMARY KEY(key, kind, id)) WITHOUT ROWID")
        db.execSQL("INSERT INTO meta VALUES ('pack_version', 'fixture')")
        fun run(sql: String, vararg args: Any?) {
            val st = db.prepare(sql)
            args.forEachIndexed { i, a ->
                when (a) {
                    null -> st.bindNull(i + 1)
                    is Int -> st.bindLong(i + 1, a.toLong())
                    is ByteArray -> st.bindBlob(i + 1, a)
                    else -> st.bindText(i + 1, a.toString())
                }
            }
            st.step(); st.close()
        }
        val ids = HashMap<String, Int>()
        rows.forEachIndexed { i, r ->
            val id = i + 1
            ids[r.word] = id
            run("INSERT INTO en VALUES (?, ?, NULL, ?, ?, NULL, ?, ?, ?, ?)", id, r.word, r.band, r.phon, r.forms, r.lemma, r.lemmaForms, deflate(r.lines.joinToString("\n")))
            run("INSERT INTO en_key VALUES (?, ?, 0, NULL)", EnglishIndex.keyOf(r.word), id)
        }
        // Forms: every inflection of a headword is a kind-1 key of it, codes merged per word.
        rows.forEachIndexed { i, r ->
            val byWord = LinkedHashMap<String, StringBuilder>()
            EnglishIndex.parseForms(r.forms).forEach { (f, w) -> byWord.getOrPut(w) { StringBuilder() }.append(f.code) }
            byWord.forEach { (w, codes) -> run("INSERT OR IGNORE INTO en_key VALUES (?, ?, 1, ?)", EnglishIndex.keyOf(w), i + 1, codes.toString()) }
        }
        db.close()
    }
}

class EnglishPackTest {
    private fun with(english: Boolean = true, block: suspend (Dictionary) -> Unit) = runBlocking {
        val dir = Fixture.standard().apply {
            entry("銀行", "银行", "yin2 hang2", "bank", 2000, 5000)
            entry("迷", "迷", "mi2", "to bewilder; fan; enthusiast", 3000, 3000)
            entry("狂熱", "狂热", "kuang2 re4", "zealotry; fanatical", 6000, 800)
            entry("安全帶", "安全带", "an1 quan2 dai4", "seat belt; safety belt", 7000, 500)
            entry("座位", "座位", "zuo4 wei4", "seat", 3000, 2000)
            entry("我叫", "我叫", "wo3 jiao4", "my name is (test)", 9000, 10)
            entry("叫", "叫", "jiao4", "to call; to be called", 200, 90000)
            entry("饭", "饭", "fan4", "cooked rice; meal; fan (loanword)", 300, 40000)
        }.build()
        if (english) EnglishFixture.write(dir)
        val dict = DictionaryFactory.open(dir.absolutePath, DictMode.MANDARIN)
        try { block(dict) } finally { dict.close() }
    }

    @Test
    fun keysAreNormalised() {
        assertEquals("seat belt", EnglishIndex.keyOf("  Seat-Belt "))
        assertEquals("don't", EnglishIndex.keyOf("Don’t"))
        assertEquals("seat belt", EnglishIndex.keyOf("seat \t belt"))
    }

    @Test
    fun linesBecomeMarkersTermsAndSeparators() {
        val line = EnglishIndex.parseLine("n. 风扇, 迷；狂热者", IntArray(1))
        val parts = line.parts
        assertEquals(EnglishPart.Marker("n.", "Noun"), parts[0])
        assertEquals(listOf("风扇", "、", "迷", "；", "狂热者"), parts.drop(1).map { (it as? EnglishPart.Term)?.text ?: (it as EnglishPart.Separator).text })
        val field = EnglishIndex.parseLine("[医] 库", IntArray(1)).parts
        assertEquals("Medicine", (field[0] as EnglishPart.Marker).key)
        val note = EnglishIndex.parseLine("n. 马库斯（男子名）", IntArray(1)).parts
        assertEquals("马库斯", (note[1] as EnglishPart.Term).text)
        assertEquals("（男子名）", (note[2] as EnglishPart.Plain).text)
    }

    @Test
    fun exactLookupWithFormsAndRedirects() = with { dict ->
        val bank = dict.englishLookup("Bank")
        assertEquals(listOf("bank"), bank.map { it.headword })
        assertEquals(1, bank[0].band)
        assertEquals(listOf("银行", "堤", "岸", "库"), bank[0].terms.map { it.text })
        assertEquals(listOf(0, 1, 2, 3), bank[0].terms.map { it.index })

        // banked: its own headword first, then bank whose past tense and past participle it is.
        val banked = dict.englishLookup("banked")
        assertEquals(listOf("banked", "bank"), banked.map { it.headword })
        assertNull(banked[0].redirect)
        val r = assertNotNull(banked[1].redirect)
        assertEquals(EnglishRedirect.Kind.HAS_FORM, r.kind)
        assertEquals("banked", r.word)
        assertEquals(listOf(EnglishForm.PAST, EnglishForm.PAST_PARTICIPLE), r.forms)

        // apples: one card, the plural of apple with apple's definitions.
        val apples = dict.englishLookup("apples")
        assertEquals(listOf("apples"), apples.map { it.headword })
        val a = assertNotNull(apples[0].redirect)
        assertEquals(EnglishRedirect.Kind.FORM_OF, a.kind)
        assertEquals("apple", a.word)
        assertEquals(false, a.ownLines)
        assertEquals(listOf("苹果", "家伙"), apples[0].terms.map { it.text })

        // A form without its own headword: fastened → fasten.
        assertEquals(listOf("fasten"), dict.englishLookup("fastened").map { it.headword })

        val seatBelt = dict.englishLookup("seat-belt").single()
        assertEquals(listOf("seat", "belt"), seatBelt.wordsWithin)
        assertTrue(dict.englishLookup("Marcuss").isEmpty())
    }

    @Test
    fun containingListsPhrasesByWholeWord() = with { dict ->
        for (w in listOf("seat", "Belt")) {
            val page = dict.englishContaining(w)
            assertEquals(1, page.total)
            assertEquals(listOf("seat belt"), page.cards.map { it.headword })
        }
        assertEquals(listOf("seat", "belt"), dict.englishContaining("seat").cards.single().wordsWithin)
        // Not itself, not a part of a word (`bank` in `banked`), nothing past the end.
        assertEquals(0, dict.englishContaining("seat belt").total)
        assertEquals(0, dict.englishContaining("bank").total)
        assertTrue(dict.englishContaining("seat", offset = 1).let { it.total == 1 && it.cards.isEmpty() })
    }

    @Test
    fun searchPutsExactEnglishFirst() = with { dict ->
        val fan = dict.search("fan", Script.SIMPLIFIED)
        assertEquals(listOf("fan"), fan.englishExact.map { it.headword })
        assertTrue(fan.englishFirst)
        val tone = dict.search("fan4", Script.SIMPLIFIED)
        assertTrue(tone.englishExact.isEmpty() || !tone.englishFirst)
        val hanzi = dict.search("银行", Script.SIMPLIFIED)
        assertTrue(hanzi.englishExact.isEmpty())
    }

    @Test
    fun latinSentenceIsSegmentedLongestFirst() = with { dict ->
        val r = dict.search("Please fasten your seat belt", Script.SIMPLIFIED)
        val zh = r.side(SearchSide.CHINESE)
        assertTrue(zh.isSentence)
        val passage = assertNotNull(zh.passage)
        assertEquals(listOf("please", "fasten", "your", "seat belt"), passage.english.map { it.key })
        val groups = zh.sections.single { it.kind == SectionKind.GROUPS }.groups
        assertEquals(listOf("please", "fasten", "your", "seat belt"), groups.map { it.englishCard?.headword })

        // Words at "seat": seat belt first, then seat; at "belt": seat belt, then belt.
        val seatAt = passage.text.indexOf("seat") + 1
        val at = dict.spansAt(passage, seatAt, Script.SIMPLIFIED)
        assertEquals(SpanKind.ENGLISH, at.kind)
        assertEquals("seat", at.englishWord)
        assertEquals(listOf("seat belt", "seat"), at.english.map { it.headword })
        val belt = dict.spansAt(passage, passage.text.indexOf("belt"), Script.SIMPLIFIED)
        assertEquals(listOf("seat belt", "belt"), belt.english.map { it.headword })
        // Stepping goes word by word.
        assertEquals(passage.text.indexOf("belt"), at.nextCovered)
    }

    @Test
    fun mixedSentenceKeepsChineseAndAddsEnglish() = with { dict ->
        val r = dict.search("我叫Marcus，喜欢fan", Script.SIMPLIFIED)
        val zh = r.side(SearchSide.CHINESE)
        assertTrue(zh.isSentence)
        val groups = zh.sections.single { it.kind == SectionKind.GROUPS }.groups
        val marcus = groups.single { it.text == "Marcus" }
        assertEquals("Marcus", marcus.englishCard?.headword)
        assertTrue(groups.any { it.punctuation && it.text == "，" })
        assertTrue(groups.any { it.englishCard?.headword == "fan" })
        val unmatched = dict.search("我叫Marcuss", Script.SIMPLIFIED).side(SearchSide.CHINESE)
            .sections.single { it.kind == SectionKind.GROUPS }.groups.single { it.text == "Marcuss" }
        assertTrue(unmatched.compact)
        assertTrue(unmatched.cards.isEmpty())
    }

    @Test
    fun analyseAddsEnglishSegmentsForReading() = with { dict ->
        val p = dict.analyse("请系好seat belt。", SegmentationMode.HANZI)
        assertEquals(listOf("seat belt"), p.english.map { it.key })
        assertEquals(2, p.english.single().words.size)
    }

    @Test
    fun termSheetRunsTheChineseLookup() = with { dict ->
        val whole = dict.englishTerm("银行", Script.SIMPLIFIED)
        assertEquals(listOf("银行"), whole.exact.map { it.headword })
        val parts = dict.englishTerm("狂热者", Script.SIMPLIFIED)
        assertTrue(parts.exact.isEmpty())
        assertEquals("狂", parts.groups.first().character)
        assertEquals(listOf("狂热"), parts.groups.first().cards.map { it.headword })
    }

    @Test
    fun withoutThePackEverythingDegrades() = with(english = false) { dict ->
        assertTrue(!dict.englishAvailable())
        assertTrue(dict.englishLookup("bank").isEmpty())
        val r = dict.search("fan", Script.SIMPLIFIED)
        assertTrue(r.englishExact.isEmpty())
        assertTrue(!r.englishFirst)
    }

    @Test
    fun englishWordRoute() {
        val route = com.szdict.core.api.Routes.parse("https://szdict.com/en/word/seat%20belt")
        assertEquals(com.szdict.core.api.Route.EnglishWord("seat belt"), route)
        assertEquals("/en/word/seat%20belt", com.szdict.core.api.Routes.build(route))
        assertEquals(com.szdict.core.api.Route.Home(null), com.szdict.core.api.Routes.parse("/en/word"))
    }
}
