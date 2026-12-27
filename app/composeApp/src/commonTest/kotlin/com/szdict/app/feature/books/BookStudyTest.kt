package com.szdict.app.feature.books

import com.szdict.core.api.FakeDictionary
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.WordForms
import kotlinx.coroutines.test.runTest
import com.szdict.app.feature.books.format.Zip
import com.szdict.app.feature.books.format.crc32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BookStudyTest {
    private suspend fun count(vararg texts: String) = TextCount().also { c ->
        for (t in texts) c.add(t, FakeDictionary().analyse(t, SegmentationMode.HANZI).segments)
    }

    @Test
    fun wordsCharactersAndSentencesAreCounted() = runTest {
        val c = count("吃饭！吃饭，朋友。", "“朋友？”……", "吃")
        assertEquals(mapOf("吃饭" to 2, "朋友" to 2, "吃" to 1), c.words.toMap())
        assertEquals(mapOf("吃" to 3, "饭" to 2, "朋" to 2, "友" to 2), c.characters.toMap())
        // Signs alone are no sentence, and a line without a full stop is one.
        assertEquals(4, c.sentences)
        val all = TextCount().also { it += c; it += c }
        assertEquals(4, all.words["吃饭"])
        assertEquals(8, all.sentences)
    }

    @Test
    fun numbersWithAndWithoutWordsUsedOnce() {
        val words = listOf(StudyWord("a", 6, 1, listOf(1)), StudyWord("b", 3, 4, listOf(2)), StudyWord("c", 1, 4, listOf(3)))
        val n = StudyNumbers(words, mapOf("x" to 5, "y" to 1), mapOf("x" to 2), 2)
        assertEquals(10, n.wordTotal)
        assertEquals(1, n.wordsOnce)
        assertEquals(2, n.wordsRepeated)
        assertEquals(1, n.charactersRepeated)
        assertEquals(listOf(1, 0, 0, 2, 0, 0, 0, 0), n.levels(ofCharacters = false, all = true))
        assertEquals(listOf(1, 0, 0, 1, 0, 0, 0, 0), n.levels(ofCharacters = false, all = false))
        // A character without a level is outside HSK.
        assertEquals(listOf(0, 1, 0, 0, 0, 0, 0, 1), n.levels(ofCharacters = true, all = true))
        assertEquals(60, n.known(3))
        assertEquals(listOf("b"), n.above(3, 2).map { it.text })
        assertEquals(listOf("b", "c"), n.above(3, 1).map { it.text })
        assertEquals(3, n.above(0, 1).size)
    }

    @Test
    fun countedWordsComeBackAsTheyWere() {
        val first = TextCount(linkedMapOf("裡" to 1, "吃饭" to 5), linkedMapOf("裡" to 1, "吃" to 5, "饭" to 5), 3)
        val second = TextCount(linkedMapOf("吃饭" to 2, "没有的" to 1), linkedMapOf("吃" to 2), 1)
        val forms = mapOf("裡" to WordForms(listOf(7, 9), 1), "吃饭" to WordForms(listOf(4), null))
        val text = CountedWords("a|b", listOf("一 \"x\"", ""), listOf(first, second), forms, mapOf("吃" to 1)).write()
        val read = CountedWords.read(text, "a|b")!!
        assertEquals(listOf("一 \"x\"", ""), read.titles)
        assertEquals(listOf(first, second).map { Triple(it.words.toList(), it.characters.toList(), it.sentences) }, read.chapters.map { Triple(it.words.toList(), it.characters.toList(), it.sentences) })
        assertEquals(forms, read.forms)
        assertEquals(mapOf("吃" to 1), read.levels)
        assertEquals(null, CountedWords.read(text, "a|c"), "another dictionary or app counts again")
        assertEquals(null, CountedWords.read(text.dropLast(20), "a|b"), "a damaged file too")
        assertEquals("sample_a.words", BookLibrary.wordsName("sample:a"))
    }

    @Test
    fun spellingsOfTheSameEntriesAreOneWord() {
        val words = studyWords(
            linkedMapOf("裡" to 1, "没有的" to 5, "裏" to 2),
            mapOf("裡" to WordForms(listOf(7), 1), "裏" to WordForms(listOf(7), 1)),
        )
        assertEquals(listOf(StudyWord("没有的", 5, 8, emptyList()), StudyWord("裡", 3, 1, listOf(7))), words)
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

    private val bank = StudyWord("银行", 9, 2, listOf(1)) to
        WordInfo("银行", "银行", "銀行", listOf(WordReading("yín háng", "yin2 hang2", "bank <money>; a & b", 2, 1)))
    private val go = StudyWord("行", 4, 1, listOf(2, 3)) to
        WordInfo("行", "行", "行", listOf(WordReading("xíng", "xing2", "to walk", 1, 2), WordReading("lǚ", "lu:3", "row\tline", 3, 3)))
    private val unknown = StudyWord("闰土", 2, 8, emptyList()) to null

    @Test
    fun ankiNotes() {
        val (a, b, c) = listOf(bank, go, unknown).map { (word, info) -> WordExport.note(word, info) }
        assertEquals(listOf("银行", "yín háng", "yin2 hang2", "bank &lt;money&gt;; a &amp; b", "HSK 2", "HSK2"), listOf(a.word, a.pronunciation, a.numbered, a.meaning, a.level, a.tag))
        assertEquals(listOf("xíng / lǚ", "xing2 / lü3", "<b>xíng</b> to walk<br><b>lǚ</b> row line"), listOf(b.pronunciation, b.numbered, b.meaning))
        assertEquals(listOf("闰土", "", "", "Not in HSK"), listOf(c.word, c.pronunciation, c.meaning, c.level))
        assertEquals("故乡.apkg", WordFormat.ANKI.fileName("故乡"))
    }

    @Test
    fun ankiDeckIsAPackageWithADatabase() {
        assertEquals(0xCBF43926.toInt(), crc32("123456789".encodeToByteArray()))
        val zip = Zip.open(WordExport.write(WordFormat.ANKI, "故乡", listOf(bank, go, unknown), "mandarin", 1_798_329_600_000))!!
        assertEquals(setOf("collection.anki2", "media"), zip.names)
        val file = zip.read("collection.anki2")!!
        assertEquals("SQLite format 3", file.decodeToString(0, 15))
        // Six pages: the list of tables and one for each of the five.
        assertEquals(6 * 16_384, file.size)
    }

    @Test
    fun plecoFileHasACardForEachReading() {
        val lines = WordExport.text(WordFormat.PLECO, "故乡", listOf(bank, go, unknown)).trimEnd('\n').split('\n')
        assertEquals(listOf("// 故乡", "银行[銀行]\tyin2hang2\tbank <money>; a & b", "行\txing2\tto walk", "行\tlv3\trow line", "闰土"), lines)
    }

    @Test
    fun quizletTextHasOneLineForEachWord() {
        val lines = WordExport.text(WordFormat.QUIZLET, "x", listOf(bank, go, unknown)).split('\n')
        assertEquals(listOf("银行\tyín háng: bank <money>; a & b", "行\txíng: to walk / lǚ: row line", "闰土\t"), lines)
    }

    @Test
    fun longMeaningsEndAtAWholeOne() {
        val long = "one meaning; ".repeat(40).trimEnd(' ', ';')
        val text = WordExport.text(WordFormat.QUIZLET, "x", listOf(StudyWord("字", 1, 1, listOf(1)) to WordInfo("字", "字", "字", listOf(WordReading("zì", "zi4", long, 1, 1)))))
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
