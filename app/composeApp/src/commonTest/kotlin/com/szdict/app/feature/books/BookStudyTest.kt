package com.szdict.app.feature.books

import com.szdict.core.api.FakeDictionary
import com.szdict.core.api.Script
import com.szdict.core.api.WordForms
import kotlinx.coroutines.test.runTest
import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.BookText
import com.szdict.app.feature.books.format.Chapter
import com.szdict.app.feature.books.format.Zip
import com.szdict.app.feature.books.format.crc32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BookStudyTest {
    private fun book(vararg chapters: String) = BookContent("", "", chapters.map { c -> Chapter("", c.split('\n').map { Block.Paragraph(BookText(it)) }) })
    private suspend fun counted(vararg chapters: String) = BookCounter(book(*chapters), FakeDictionary(), Script.SIMPLIFIED).let { c -> while (!c.advance().finished) Unit; c.book }

    @Test
    fun wordsCharactersAndSentencesAreCounted() = runTest {
        val book = counted("吃饭！吃饭，朋友。\n“朋友？”……\n吃", "吃饭")
        val first = book.numbers(book.parts[0]!!)
        assertEquals(mapOf("吃饭" to 2, "朋友" to 2, "吃" to 1), first.words.associate { it.text to it.count })
        // 吃 three times, 饭, 朋 and 友 twice.
        assertEquals(9, first.characterTotal)
        assertEquals(4, first.characterKinds)
        // Signs alone are no sentence, and a line without a full stop is one.
        assertEquals(4, first.sentences)
        val all = book.numbers(book.whole())
        assertEquals(3, all.words.first { it.text == "吃饭" }.count)
        assertEquals(5, all.sentences)
    }

    /** TXT-145: the chapter being read first, and the numbers of the whole book grow with every chapter. */
    @Test
    fun chaptersAreShownAsTheyAreCounted() = runTest {
        val counter = BookCounter(book("吃饭。", "朋友。朋友。", "朋友，银行。"), FakeDictionary(), Script.SIMPLIFIED)
        counter.wanted = 1
        val first = counter.advance()
        assertEquals(listOf(1, 1, false), listOf(first.done, first.wanted?.first, first.finished))
        assertEquals(listOf("朋友" to 2), first.whole.words.map { it.text to it.count })
        assertEquals(setOf(1), first.chapters.keys)
        assertTrue(first.progress in 0.3f..0.6f, "${first.progress}")
        // Another chapter is asked for on the way: it is next.
        counter.wanted = 2
        val second = counter.advance()
        assertEquals(listOf("朋友", "银行"), second.wanted!!.second.words.map { it.text })
        var last = counter.advance()
        while (!last.finished) last = counter.advance()
        assertEquals(3, last.done)
        assertEquals(1f, last.progress)
        // Equally often used words are in the order of the book, though its first chapter was counted last.
        assertEquals(listOf("朋友" to 3, "吃饭" to 1, "银行" to 1), last.whole.words.map { it.text to it.count })
    }

    @Test
    fun numbersWithAndWithoutWordsUsedOnce() {
        val words = listOf(StudyWord("a", 6, 1, listOf(1)), StudyWord("b", 3, 4, listOf(2)), StudyWord("c", 1, 4, listOf(3)))
        // A character without a level is outside HSK.
        val n = StudyNumbers(words, listOf(2 to 5, 8 to 1), 2)
        assertEquals(10, n.wordTotal)
        assertEquals(1, n.wordsOnce)
        assertEquals(2, n.wordsRepeated)
        assertEquals(1, n.charactersRepeated)
        assertEquals(listOf(1, 0, 0, 2, 0, 0, 0, 0), n.levels(ofCharacters = false, all = true))
        assertEquals(listOf(1, 0, 0, 1, 0, 0, 0, 0), n.levels(ofCharacters = false, all = false))
        assertEquals(listOf(0, 1, 0, 0, 0, 0, 0, 1), n.levels(ofCharacters = true, all = true))
        // TXT-148: a is known, b is being learned, c is new.
        val judge: Judge = { w -> when (w.text) { "a" -> WordState.KNOWN; "b" -> WordState.LEARNING; else -> WordState.NEW } }
        val open = setOf(WordState.NEW, WordState.LEARNING)
        assertEquals(listOf("b"), n.of(open, 2, judge).map { it.text })
        assertEquals(listOf("b", "c"), n.of(open, 1, judge).map { it.text })
        val counts = n.counts(judge)
        assertEquals(60, counts.known)
        for (shown in listOf(open, setOf(WordState.KNOWN), WordState.entries.toSet())) for (uses in STUDY_USES) assertEquals(n.of(shown, uses, judge).size, counts.of(shown, uses), "$shown $uses")
    }

    /** What the user knows changes without the book being counted again: both ways give the same numbers. */
    @Test
    fun wordsAreWeighedAgainAsTheyWereCounted() = runTest {
        val book = counted("吃饭。朋友。朋友。", "朋友，银行。")
        val judge: Judge = { w -> when (w.text) { "朋友" -> WordState.KNOWN; "银行" -> WordState.LEARNING; else -> WordState.NEW } }
        val (all, each) = book.weigh(judge)
        fun same(a: WordCounts, b: WordCounts) { assertEquals(a.known, b.known); for (s in WordState.entries) for (u in STUDY_USES) assertEquals(a.of(s, u), b.of(s, u), "$s $u") }
        same(book.numbers(book.whole()).counts(judge), all)
        book.parts.forEachIndexed { i, p -> same(book.numbers(p!!).counts(judge), each[i]) }
        assertEquals(60, all.known)
    }

    @Test
    fun countedWordsComeBackAsTheyWere() {
        val book = BookWords(listOf("一 \"x\"", ""))
        for ((word, form) in listOf("裡" to WordForms(listOf(7, 9), 1), "吃饭" to WordForms(listOf(400_000), null), "没有的" to null)) { book.words += word; book.addForms(form) }
        for ((c, level) in listOf("裡" to 8, "吃" to 1)) { book.characters += c; book.levels += level }
        book.parts[0] = PartWords(intArrayOf(1, 500, 0, 1), intArrayOf(0, 1, 1, 70_000), 3)
        book.parts[1] = PartWords(intArrayOf(2, 1), intArrayOf(), 0)
        val bytes = book.write("a|b")
        val read = BookWords.read(bytes, "a|b")!!
        assertEquals(book.titles, read.titles)
        assertEquals(listOf(book.words, book.characters, book.forms, book.levels), listOf(read.words, read.characters, read.forms, read.levels))
        assertEquals(book.parts.map { listOf(it!!.words.toList(), it.characters.toList(), it.sentences) }, read.parts.map { listOf(it!!.words.toList(), it.characters.toList(), it.sentences) })
        assertEquals(null, BookWords.read(bytes, "a|c"), "another dictionary or app counts again")
        assertEquals(null, BookWords.read(bytes.copyOf(bytes.size - 2), "a|b"), "a damaged file too")
        assertEquals(null, BookWords.read("{\"stamp\":\"a|b\"}".encodeToByteArray(), "a|b"), "and one of an earlier version")
        assertEquals("sample_a.words", BookLibrary.wordsName("sample:a"))
    }

    @Test
    fun spellingsOfTheSameEntriesAreOneWord() {
        val book = BookWords(listOf(""))
        for ((word, form) in listOf("裡" to WordForms(listOf(7), 1), "没有的" to null, "裏" to WordForms(listOf(7), 1))) { book.words += word; book.addForms(form) }
        val part = PartWords(intArrayOf(0, 1, 1, 5, 2, 2), intArrayOf(), 1)
        // Twice, for what the first list needed must not be left over.
        repeat(2) { assertEquals(listOf(StudyWord("没有的", 5, 8, emptyList(), 1), StudyWord("裡", 3, 1, listOf(7), 0)), book.numbers(part).words) }
    }

    @Test
    fun aSpellingWithSeveralReadingsKeepsThemAll() = runTest {
        val dictionary = FakeDictionary()
        val form = dictionary.wordForms(listOf("行", "银行"), Script.SIMPLIFIED)
        assertEquals(1, form.getValue("行").hskLevel, "the easiest reading counts")
        val info = wordInfo(dictionary.entryCards(form.getValue("行").entryIds, Script.SIMPLIFIED))!!
        assertEquals(listOf("xíng", "háng"), info.readings.map { it.reading })
        assertEquals(1, wordInfo(dictionary.entryCards(form.getValue("银行").entryIds, Script.SIMPLIFIED))!!.readings.size)
    }

    /** TXT-149: 还 hái and 还 huán are two words, in the list, in the file beside the book and in an Anki deck. */
    @Test
    fun twoWordsOfOneSpelling() {
        val book = BookWords(listOf(""))
        for ((entry, level) in listOf(5 to 1, 6 to 2)) { book.words += "还"; book.addForms(WordForms(listOf(entry), level)) }
        val part = PartWords(intArrayOf(0, 9, 1, 2), IntArray(0), 1)
        book.parts[0] = part
        fun check(b: BookWords) {
            val words = b.numbers(b.whole()).words
            assertEquals(listOf(9 to listOf(5), 2 to listOf(6)), words.map { it.count to it.entryIds })
            assertEquals(2, words.map { it.key }.distinct().size)
        }
        check(book)
        check(BookWords.read(book.write("a"), "a")!!)
    }

    private val bank = StudyWord("银行", 9, 2, listOf(1)) to
        WordInfo("银行", "银行", "銀行", listOf(WordReading("yín háng", "yin2 hang2", "bank <money>; a & b", 2, 1)))
    private val go = StudyWord("行", 4, 1, listOf(2, 3)) to
        WordInfo("行", "行", "行", listOf(WordReading("xíng", "xing2", "to walk", 1, 2), WordReading("lǚ", "lu:3", "row\tline", 3, 3)))
    private val unknown = StudyWord("闰土", 2, 8, emptyList()) to null

    /** The word on the front, everything else behind it: the app's first decks. */
    private val plainCards = ExportChoice(sides = listOf(CardSide.FRONT, CardSide.BACK, CardSide.BACK, CardSide.BACK))
    private val quizlet = ExportChoice(WordFormat.QUIZLET, sides = listOf(CardSide.FRONT, CardSide.BACK, CardSide.BACK, CardSide.OFF))

    @Test
    fun ankiNotes() {
        val (a, b, c) = listOf(bank, go, unknown).map { (word, info) -> WordExport.note(word, info, plainCards) }
        assertEquals(listOf("银行", "yín háng", "yin2 hang2", "bank &lt;money&gt;; a &amp; b", "HSK 2", "HSK2"), listOf(a.word, a.pronunciation, a.numbered, a.meaning, a.level, a.tag))
        assertEquals(listOf("xíng / lǚ", "xing2 / lü3", "<b>xíng</b> to walk<br><b>lǚ</b> row line"), listOf(b.pronunciation, b.numbered, b.meaning))
        assertEquals(listOf("闰土", "", "", "Not in HSK"), listOf(c.word, c.pronunciation, c.meaning, c.level))
        assertEquals("故乡.apkg", WordFormat.ANKI.fileName("故乡"))
    }

    @Test
    fun ankiDeckIsAPackageWithADatabase() {
        assertEquals(0xCBF43926.toInt(), crc32("123456789".encodeToByteArray()))
        val zip = Zip.open(WordExport.write(plainCards, "故乡", listOf(bank, go, unknown), "mandarin", 1_798_329_600_000))!!
        assertEquals(setOf("collection.anki2", "media"), zip.names)
        val file = zip.read("collection.anki2")!!
        assertEquals("SQLite format 3", file.decodeToString(0, 15))
        // Six pages: the list of tables and one for each of the five.
        assertEquals(6 * 16_384, file.size)
    }

    @Test
    fun plecoFileHasACardForEachReading() {
        val lines = WordExport.text(ExportChoice(WordFormat.PLECO), "故乡", listOf(bank, go, unknown)).trimEnd('\n').split('\n')
        assertEquals(listOf("// 故乡", "银行[銀行]\tyin2hang2\tbank <money>; a & b", "行\txing2\tto walk", "行\tlv3\trow line", "闰土"), lines)
    }

    @Test
    fun quizletTextHasOneLineForEachWord() {
        val lines = WordExport.text(quizlet, "x", listOf(bank, go, unknown)).split('\n')
        assertEquals(listOf("银行\tyín háng: bank <money>; a & b", "行\txíng: to walk / lǚ: row line", "闰土\t"), lines)
    }

    @Test
    fun cardsCarryWhatWasChosenForEachSide() {
        fun line(choice: ExportChoice, word: Pair<StudyWord, WordInfo?>) = WordExport.text(choice, "x", listOf(word))
        val first = ExportChoice(WordFormat.QUIZLET)
        assertEquals("银行 yín háng\tbank <money>; a & b", line(first, bank))
        assertEquals("银行 yin2 hang2\tbank <money>; a & b", line(first.copy(numbers = true), bank))
        assertEquals("行 xíng / lǚ\txíng: to walk / lǚ: row line", line(first, go))
        // A card that asks for the reading must not give it away.
        val asks = first.with(WordField.CHARACTER, CardSide.BACK).with(WordField.READING, CardSide.BACK).with(WordField.MEANING, CardSide.FRONT).with(WordField.LEVEL, CardSide.BACK)
        assertEquals("to walk / row line\t行 xíng / lǚ · HSK 1", line(asks, go))
        assertEquals("行\tto walk / row line", line(first.with(WordField.READING, CardSide.OFF), go))
        assertFalse(first.with(WordField.MEANING, CardSide.OFF).complete, "nothing on the back")
    }

    @Test
    fun ankiLayoutsAreNoteTypesOfTheirOwn() {
        assertEquals(0, AnkiLayout.of(plainCards).code)
        val codes = HashSet<Int>()
        for (n in 0 until 81) for (numbers in listOf(false, true)) {
            val sides = List(4) { i -> CardSide.entries[n / listOf(1, 3, 9, 27)[i] % 3] }
            codes += AnkiLayout.of(ExportChoice(sides = sides, numbers = numbers)).code
        }
        assertEquals(162, codes.size)
        val file = Zip.open(WordExport.write(ExportChoice(numbers = true), "故乡", listOf(bank, go, unknown), "mandarin", 1_798_329_600_000))!!.read("collection.anki2")!!.decodeToString()
        assertTrue("SZ Dict (Hanzi + Tone numbers | Meaning)" in file)
        assertFalse("<b>xíng</b>" in file)
        assertTrue("<b>xing2</b> to walk" in file)
    }

    @Test
    fun wordsInOtherOrders() {
        fun word(text: String, level: Int, place: Int) = StudyWord(text, 1, level, listOf(place), place)
        val words = listOf(word("线", 3, 2), word("西安", 8, 0), word("绿", 1, 3), word("路", 1, 1), word("闰土", 8, 4))
        val sounds = mapOf("线" to "xian4", "西安" to "Xi1 an1", "绿" to "lu:4", "路" to "lu4")
        fun order(o: WordOrder) = WordExport.ordered(words, o) { w -> sounds[w.text]?.let { WordInfo(w.text, w.text, w.text, listOf(WordReading(it, it, "", null, 1))) } }.joinToString(" ") { it.text }
        assertEquals("线 西安 绿 路 闰土", order(WordOrder.USED))
        assertEquals("西安 路 线 绿 闰土", order(WordOrder.BOOK))
        assertEquals("路 绿 线 西安 闰土", order(WordOrder.LEVEL))
        assertEquals("路 绿 西安 线 闰土", order(WordOrder.READING))
    }

    @Test
    fun tablesHaveAColumnForEachField() {
        val sheet = ExportChoice(WordFormat.SHEET, csv = true)
        val quoted = StudyWord("说", 1, 1, listOf(1), 0) to WordInfo("说", "说", "說", listOf(WordReading("shuō", "shuo1", "to say, \"talk\"", 1, 1)))
        assertEquals("Character,Pinyin,Meaning\r\n银行,yín háng,bank <money>; a & b\r\n说,shuō,\"to say, \"\"talk\"\"\"\r\n", WordExport.csv(sheet, listOf(bank, quoted)))
        assertEquals("Character,HSK level\r\n行,HSK 1\r\n", WordExport.csv(sheet.copy(columns = listOf(true, false, false, true)), listOf(go)))
        assertEquals(listOf("故乡.csv", "故乡.xlsx"), listOf(true, false).map { WordFormat.SHEET.fileName("故乡", it) })
        val zip = Zip.open(WordExport.write(sheet.copy(csv = false), "故乡", listOf(bank, go), "mandarin", 0))!!
        val cells = zip.read("xl/worksheets/sheet1.xml")!!.decodeToString()
        assertTrue("<c r=\"C2\" t=\"inlineStr\"><is><t>bank &lt;money&gt;; a &amp; b</t></is></c>" in cells, cells)
    }

    @Test
    fun theLastExportIsKept() {
        val choice = ExportChoice(WordFormat.SHEET, listOf(CardSide.OFF, CardSide.BACK, CardSide.FRONT, CardSide.BACK), listOf(false, true, true, true), true, WordOrder.LEVEL, true)
        for (c in listOf(ExportChoice(), choice)) assertEquals(c, ExportChoice.decode(c.encode()))
        assertEquals(false, ExportChoice.decode(ExportChoice(inApp = false).encode()).inApp)
        assertEquals(WordFormat.PLECO to true, ExportChoice.decode("pleco,ffbo,1110,0,book,0").let { it.format to it.inApp }, "a choice from before the app was one")
        for (bad in listOf("", "x", "excel,ff,1,0,book,0", "anki,ffbx,1110,0,none,0")) assertEquals(ExportChoice(), ExportChoice.decode(bad), bad)
    }

    @Test
    fun longMeaningsEndAtAWholeOne() {
        val long = "one meaning; ".repeat(40).trimEnd(' ', ';')
        val text = WordExport.text(quizlet, "x", listOf(StudyWord("字", 1, 1, listOf(1)) to WordInfo("字", "字", "字", listOf(WordReading("zì", "zi4", long, 1, 1)))))
        assertTrue(text.length < 240 && text.endsWith("one meaning"), text)
        assertFalse(";;" in text)
    }

    @Test
    fun theSilenceBehindASentence() {
        assertEquals(300, Silence(300).own(1f, 2000))
        // Two seconds on the listener's clock are more of the voice's own time when it is played faster.
        assertEquals(3000, Silence(300, fixed = 2000).own(1.5f, 4000))
        assertEquals(2000, Silence(300, fixed = 2000).real(1.5f, 4000))
        assertEquals(300, Silence(300, fixed = 100).own(1f, 4000), "never shorter than the voice's own")
        assertEquals(4300, Silence(300, match = true).own(1f, 4000))
        assertEquals(4150, Silence(300, match = true).real(2f, 4000))
    }
}
