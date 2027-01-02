package com.szdict.core

import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.WordSplitter
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** TXT-145: a whole book is cut into the words the reader shows, on the real datasets (skipped while they are absent). */
class BookSplitterTest {
    private fun real(mode: DictMode, block: suspend (Dictionary, WordSplitter) -> Unit) {
        val dir = System.getProperty("szdict.datasetDir")?.takeIf { File(it, "${mode.datasetName}-lm.db").isFile }
            ?: return println("SKIPPED: no ${mode.datasetName}-lm.db under szdict.datasetDir")
        runBlocking {
            val dictionary = DictionaryFactory.open(dir, mode)
            try {
                block(dictionary, assertNotNull(dictionary.wordSplitter()))
            } finally {
                dictionary.close()
            }
        }
    }

    private suspend fun assertSame(dictionary: Dictionary, splitter: WordSplitter, text: String) {
        val pieces = ArrayList<String>()
        splitter.split(text) { start, end, matched -> pieces += text.substring(start, end) + if (matched) "" else "?" }
        assertEquals(dictionary.analyse(text, SegmentationMode.HANZI).segments.map { text.substring(it.start, it.end) + if (it.matched) "" else "?" }, pieces, text)
    }

    private val book = File("../composeApp/src/commonMain/composeResources/files/books/hulanhezhuan.md")

    @Test
    fun theWordsOfABookAreTheOnesTheReaderShows() {
        for (mode in DictMode.entries) real(mode) { dictionary, splitter ->
            // Every eighth paragraph of the novel, and what novels have besides plain sentences.
            val lines = book.readLines().filter { it.isNotBlank() }.filterIndexed { i, _ -> i % 8 == 0 }
            for (text in lines + listOf(
                "", "abc 123", "〇", "𠮷野家，𪚥𪚥𠮷。", "他說AA制，OK吗？", "乾坤，乾燥。发挥头发", "我唔知佢哋喺邊度食飯", "龘龘靐齉齾", "一" + "人".repeat(700), "中华人民共和国生命科学。",
                "克莱恩·莫雷蒂看见了愚者先生。", "這個後面的后妃",
            )) assertSame(dictionary, splitter, text)
        }
    }
}
