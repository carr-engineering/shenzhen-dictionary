package com.szdict.app.feature.entry

import com.szdict.app.feature.entry.practice.PracticeSheetRenderer
import com.szdict.app.feature.entry.practice.QrCode
import com.szdict.app.feature.entry.practice.SheetPaper
import com.szdict.app.feature.entry.practice.sheetSyllables
import com.szdict.app.feature.entry.practice.splitHan
import com.szdict.app.i18n.SimplifiedChineseStrings
import com.szdict.core.api.Reading
import com.szdict.app.i18n.TraditionalChineseStrings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PracticeSheetTest {
    private val word = "https://szdict.com/zh-hans/word/%E6%84%8F%E6%80%9D/yi4-si5"

    @Test
    fun a4UnlessTheRegionPrintsOnLetter() {
        assertEquals("$word/practice.pdf", practiceSheetUrl(word, "zh-CN"))
        assertEquals("$word/practice.pdf", practiceSheetUrl(word, "en"))
        assertEquals("$word/practice.pdf", practiceSheetUrl(word, "zh-Hant-TW"))
        assertEquals("$word/practice.pdf?paper=letter", practiceSheetUrl(word, "en-US"))
        assertEquals("$word/practice.pdf?paper=letter", practiceSheetUrl(word, "fr_CA"))
        assertEquals("$word/practice.pdf", practiceSheetUrl("$word/", "en-GB"))
    }

    @Test
    fun regionOfATag() {
        assertEquals("TW", localeRegion("zh-Hant-TW"))
        assertEquals("US", localeRegion("en-us"))
        assertEquals("419", localeRegion("es-419"))
        assertNull(localeRegion("en"))
    }

    @Test
    fun buttonIsTranslated() {
        assertTrue("Print practice sheet" in SimplifiedChineseStrings)
        assertTrue("Print practice sheet" in TraditionalChineseStrings)
    }

    @Test
    fun paperFollowsTheRegion() {
        assertEquals(SheetPaper.LETTER, sheetPaper("en-US"))
        assertEquals(SheetPaper.A4, sheetPaper("zh-Hans-CN"))
        assertEquals(SheetPaper.A4, sheetPaper("en"))
    }

    @Test
    fun syllablesCarryTheirTones() {
        assertEquals(listOf("shì" to 4, "yè" to 4), sheetSyllables(Reading("shì yè", "shi4 ye4", emptyList(), emptyList()), mandarin = true))
        assertEquals(listOf("zhuō" to 1, "zi" to 5), sheetSyllables(Reading("zhuō zi", "zhuo1 zi5", emptyList(), emptyList()), mandarin = true))
        assertEquals(listOf("si6" to 6, "jip6" to 6), sheetSyllables(Reading("si6 jip6", "si6 jip6", emptyList(), emptyList()), mandarin = false))
        // A display that does not line up falls back to the canonical syllables (no final digit: neutral, as the server).
        assertEquals(listOf("hua4r" to 5), sheetSyllables(Reading("huà r", "hua4r", emptyList(), emptyList()), mandarin = true))
    }

    @Test
    fun hanRunsAreSplitOut() {
        assertEquals(listOf("Scan to open " to false, "事业" to true, " now" to false), splitHan("Scan to open 事业 now"))
        assertEquals(listOf("𠀀" to true), splitHan("𠀀"))
    }

    @Test
    fun pagesKeepBlocksWholeAndTheWordRowsLast() {
        // Two blocks on one page with room for the word rows.
        val one = PracticeSheetRenderer.plan(listOf(90f, 90f), 2, 230f, 256f)
        assertEquals(1, one.size)
        assertTrue(one[0].wordRows >= 1)
        // A one-page word whose word rows do not fit drops them rather than take a second page.
        val tight = PracticeSheetRenderer.plan(listOf(110f, 110f), 2, 230f, 256f)
        assertEquals(1, tight.size)
        assertEquals(0, tight[0].wordRows)
        // Four blocks over two pages; the word rows join the last character on page two.
        val four = PracticeSheetRenderer.plan(listOf(100f, 100f, 100f, 100f), 4, 230f, 256f)
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), four.map { it.blocks })
        assertTrue(four.last().wordRows >= 1)
    }

    @Test
    fun qrCodeSizesGrowWithTheText() {
        assertEquals(21, QrCode.encode("https://x.cn").size)
        assertTrue(QrCode.encode("https://szdict.com/" + "x".repeat(200)).size >= 45)
    }
}
