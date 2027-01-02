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
        splitter.split(text) { start, end, matched, _ -> pieces += text.substring(start, end) + if (matched) "" else "?" }
        assertEquals(dictionary.analyse(text, SegmentationMode.HANZI).segments.map { text.substring(it.start, it.end) + if (it.matched) "" else "?" }, pieces, text)
    }

    /** TXT-149: and where a spelling stands for several words, the one the reader shows; the time it takes for a novel. */
    @Test
    fun theSentenceChoosesAsInTheReader() = real(DictMode.MANDARIN) { dictionary, _ ->
        val splitter = assertNotNull(dictionary.wordSplitter(choose = true))
        if (!splitter.chooses) return@real println("SKIPPED: no word choice model")
        val lines = book.readLines().filter { it.isNotBlank() }
        var asked = 0
        for (text in lines.filterIndexed { i, _ -> i % 8 == 0 && lines[i].length <= 400 } + listOf("𠮷野家还没还我钱。他长大了，头发很长！", "“后来呢？”皇后问。")) {
            val want = dictionary.analyse(text, SegmentationMode.HANZI).segments.associate { (it.start to it.end) to if (it.options.isEmpty()) emptySet() else it.options[0].entryIds.toSet() }
            val got = HashMap<Pair<Int, Int>, Set<Int>>()
            splitter.split(text) { start, end, _, entries -> got[start to end] = entries.toSet(); if (entries.isNotEmpty()) asked++ }
            assertEquals(want, got, text)
        }
        val form = dictionary.wordForms(listOf("行", "的"), null, oneReading = true)
        for (f in form.values) assertEquals(1, dictionary.entryCards(f.entryIds, com.szdict.core.api.Script.SIMPLIFIED).map { it.reading.canonical.lowercase() }.distinct().size)
        for (choose in listOf(false, true)) {
            val s = assertNotNull(dictionary.wordSplitter(choose))
            val from = System.nanoTime()
            for (l in lines) s.split(l) { _, _, _, _ -> }
            println("RESULT choose $choose: ${(System.nanoTime() - from) / 1_000_000} ms for ${lines.sumOf { it.length }} characters, $asked asked")
        }
    }

    /** KNOW-001: a word has the same level in the list, above the text and on its card, or its tick would say something else than the list. */
    @Test
    fun theLevelIsThatOfTheCard() = real(DictMode.MANDARIN) { dictionary, _ ->
        val splitter = assertNotNull(dictionary.wordSplitter(choose = true))
        val chosen = HashMap<List<Int>, String>()
        val usual = HashSet<String>()
        for (l in book.readLines()) splitter.split(l) { start, end, matched, entries -> if (matched) l.substring(start, end).let { if (entries.isEmpty()) usual += it else chosen[entries] = it } }
        val simplified = com.szdict.core.api.Script.SIMPLIFIED
        val forms = dictionary.chosenForms(chosen.keys).map { (ids, f) -> chosen.getValue(ids) to f } + dictionary.wordForms(usual, com.szdict.core.api.Script.TRADITIONAL, oneReading = true).toList()
        val cards = dictionary.entryCards(forms.flatMap { it.second.entryIds }.distinct(), simplified).flatMap { c -> (c.memberIds + c.id).map { it to c } }.toMap()
        val other = forms.mapNotNull { (word, f) -> val card = f.entryIds.mapNotNull { cards[it] }.flatMap { it.hskLevels }.minOrNull(); if (card != f.wordLevel) "$word ${f.wordLevel} card $card" else null }
        println("RESULT levels: ${forms.size} words, ${other.size} with another level than their card: ${other.take(40)}")
        assertEquals(emptyList(), other)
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
