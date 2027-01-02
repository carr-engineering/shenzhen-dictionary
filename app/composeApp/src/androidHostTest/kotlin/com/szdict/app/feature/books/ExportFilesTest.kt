package com.szdict.app.feature.books

import java.io.File
import kotlin.test.Test

class ExportFilesTest {
    /** Writes one file of each kind to look at in other programs: `EXPORT_SAMPLES=folder`. */
    @Test
    fun samples() {
        val dir = System.getenv("EXPORT_SAMPLES")?.let(::File) ?: return
        val words = listOf(
            StudyWord("银行", 9, 2, listOf(1), 0) to WordInfo("银行", "银行", "銀行", listOf(WordReading("yín háng", "yin2 hang2", "bank <money>; a & b, \"c\"", 2, 1))),
            StudyWord("行", 4, 1, listOf(2, 3), 1) to WordInfo("行", "行", "行", listOf(WordReading("xíng", "xing2", "to walk", 1, 2), WordReading("háng", "hang2", "row; line", 3, 3))),
            StudyWord("闰土", 2, 8, emptyList(), 2) to null,
        )
        for (f in WordFormat.entries) for (csv in listOf(false, true)) {
            val choice = ExportChoice(f, csv = csv)
            File(dir, if (f.file) f.fileName("故乡", csv && f == WordFormat.SHEET) else "quizlet.txt").writeBytes(WordExport.write(choice, "故乡", words, "mandarin", 1_798_329_600_000))
        }
    }
}
