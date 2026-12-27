package com.szdict.app.feature.books

import com.szdict.core.api.FakeDictionary
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.WordForms
import kotlinx.coroutines.test.runTest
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
    fun ankiFile() {
        val lines = WordExport.write(WordFormat.ANKI, "故乡\n1", listOf(bank, go, unknown)).trimEnd('\n').split('\n')
        assertEquals(listOf("#separator:tab", "#html:true", "#columns:Front\tBack\tTags", "#tags column:3", "#deck:故乡 1"), lines.take(5))
        assertEquals("银行\t<b>yín háng</b><br>bank &lt;money&gt;; a &amp; b<br><br>HSK 2\tHSK2", lines[5])
        assertEquals("行\t<b>xíng</b><br>to walk<br><br><b>lǚ</b><br>row line<br><br>HSK 1\tHSK1", lines[6])
        assertEquals("闰土\tNot in HSK\tNotinHSK", lines[7])
        assertTrue(lines.drop(5).all { l -> l.count { it == '\t' } == 2 })
    }

    @Test
    fun plecoFileHasACardForEachReading() {
        val lines = WordExport.write(WordFormat.PLECO, "故乡", listOf(bank, go, unknown)).trimEnd('\n').split('\n')
        assertEquals(listOf("// 故乡", "银行[銀行]\tyin2hang2\tbank <money>; a & b", "行\txing2\tto walk", "行\tlv3\trow line", "闰土"), lines)
    }

    @Test
    fun quizletTextHasOneLineForEachWord() {
        val lines = WordExport.write(WordFormat.QUIZLET, "x", listOf(bank, go, unknown)).split('\n')
        assertEquals(listOf("银行\tyín háng: bank <money>; a & b", "行\txíng: to walk / lǚ: row line", "闰土\t"), lines)
    }

    @Test
    fun longMeaningsEndAtAWholeOne() {
        val long = "one meaning; ".repeat(40).trimEnd(' ', ';')
        val text = WordExport.write(WordFormat.QUIZLET, "x", listOf(StudyWord("字", 1, 1, listOf(1)) to WordInfo("字", "字", "字", listOf(WordReading("zì", "zi4", long, 1, 1)))))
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
