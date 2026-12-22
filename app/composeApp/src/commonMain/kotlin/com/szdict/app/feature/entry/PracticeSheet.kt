package com.szdict.app.feature.entry

import com.szdict.app.feature.entry.practice.PracticeSheet
import com.szdict.app.feature.entry.practice.SheetPaper

/** Service key for the platform's [PracticeSheetPrinter]; without one (Web) the sheet is szdict.com's. */
internal const val ENTRY_SERVICE_PRACTICE_SHEET = "entry.practiceSheet"

/**
 * MED-092: prints a practice sheet drawn on the device, with no network: Android through the print
 * dialog (which also saves a PDF), iOS through the print sheet. Nothing is kept afterwards.
 */
fun interface PracticeSheetPrinter {
    fun print(sheet: PracticeSheet, paper: SheetPaper)
}

/** Countries that print on US Letter; everyone else gets A4 (MED-090). */
private val LetterRegions = setOf("US", "CA", "MX", "PH", "CL", "CO", "VE", "GT", "CR", "PA", "DO", "PR", "SV", "NI", "HN")

/** The region of a BCP 47 tag (`en-US`, `zh-Hant-TW`, `en_CA`), or null. */
internal fun localeRegion(tag: String): String? =
    tag.split('-', '_').drop(1).firstOrNull { it.length == 2 && it.all(Char::isLetter) || it.length == 3 && it.all(Char::isDigit) }?.uppercase()

/** The paper of the person's region (MED-092). */
internal fun sheetPaper(localeTag: String): SheetPaper = if (localeRegion(localeTag) in LetterRegions) SheetPaper.LETTER else SheetPaper.A4

/** MED-090: the practice sheet of the word page at [wordUrl], on the paper of the person's region. */
internal fun practiceSheetUrl(wordUrl: String, localeTag: String): String =
    wordUrl.trimEnd('/') + "/practice.pdf" + if (sheetPaper(localeTag) == SheetPaper.LETTER) "?paper=letter" else ""
