package com.szdict.core.user

import com.szdict.core.Fixture
import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.Script
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** USER-004: words of the user's data find their entry, also in a dictionary that was corrected since. */
class StoredWordsTest {
    private val dir: String? = System.getProperty("szdict.datasetDir")

    private fun real(mode: DictMode = DictMode.MANDARIN, block: suspend (Dictionary) -> Unit) {
        val d = dir?.takeIf { File(it, "${mode.datasetName}.db").isFile } ?: return println("SKIPPED: no ${mode.datasetName}.db")
        runBlocking { DictionaryFactory.open(d, mode).let { dict -> try { block(dict) } finally { dict.close() } } }
    }

    private fun opened(block: suspend (Dictionary) -> Unit) = runBlocking {
        val dict = DictionaryFactory.open(Fixture.standard().build().absolutePath, DictMode.MANDARIN)
        try { block(dict) } finally { dict.close() }
    }

    private suspend fun Dictionary.word(text: String): Pair<Int, UserWord> = search(text, Script.SIMPLIFIED).chinese.sections.first().groups.first().cards.first().id.let { it to userWords(listOf(it)).getValue(it) }

    @Test
    fun aWordIsFoundByItsKeyAndByItsTextWhenTheKeyIsGone() = opened { dict ->
        val (id, word) = dict.word("你好")
        assertEquals(dict.entryCards(listOf(id), Script.SIMPLIFIED).single().naturalKey, word.key.key)
        suspend fun find(w: UserWord) = dict.findWords(listOf(w))[w.key.key]
        val gone = word.copy(key = word.key.copy(key = "0000000000000000"))
        assertEquals(id, find(word))
        assertEquals(id, find(gone.copy(reading = "ni2 Hao3")), "the tones were corrected")
        assertEquals(id, find(gone.copy(reading = "xx1")), "the reading was corrected, and the characters are in one entry only")
        assertEquals(id, find(gone.copy(traditional = "妳好")), "one script was corrected")
        assertEquals(null, find(gone.copy(traditional = "沒有", simplified = "没有这个")))
        assertEquals(null, find(word.copy(key = WordKey(DictMode.CANTONESE, word.key.key))), "a word of the other dictionary")
    }

    @Test
    fun severalEntriesThatMayBeMeantAreNone() = real { dict ->
        // 行 has several readings: with the key gone and a reading that fits none, nothing says which it was.
        val word = dict.findWords(emptyList()).let { UserWord(WordKey(DictMode.MANDARIN, "0000000000000000"), "行", "行", "zzz1") }
        assertEquals(emptyMap(), dict.findWords(listOf(word)))
        assertEquals(1, dict.findWords(listOf(word.copy(reading = "xing3"))).size, "xing with another tone")
    }

    @Test
    fun fiveThousandWordsAreFoundInAMoment() {
        for (mode in DictMode.entries) real(mode) { dict ->
            val words = dict.userWords((1..50_000 step 10).toList())
            val start = System.nanoTime()
            val found = dict.findWords(words.values)
            val ms = (System.nanoTime() - start) / 1_000_000
            assertEquals(words.entries.associate { it.value.key.key to it.key }, found)
            println("findWords: ${words.size} words in $ms ms")
            assertTrue(ms < 3000, "$ms ms")
        }
    }

    @Test
    fun variantsBehindACardAreNoWordsOfTheirOwn() = real { dict ->
        suspend fun card(text: String) = dict.search(text, Script.SIMPLIFIED).chinese.sections.first().groups.first().cards.first { it.memberIds.size > 1 }
        // 里 stands for the unit of length, and for 裏 and 裡, which are one word in two spellings.
        val li = card("里")
        assertEquals(setOf("裏", "裡", "里"), dict.userWords(li.memberIds).values.map { it.traditional }.toSet())
        assertTrue(li.wordIds.size == 2 && li.memberIds.containsAll(li.wordIds), "${li.wordIds} of ${li.memberIds}")
    }

    /** CARD-003: what the flashcards offer, with the real count of use. */
    @Test
    fun newWordsAreTheMostUsedAndNoPairsOfWords() = real { dict ->
        suspend fun texts(words: List<NewWord>) = words.map { it.entry }.let { ids -> dict.userWords(ids).let { found -> ids.map { found.getValue(it).simplified } } }
        for (level in 1..7) assertTrue(dict.hskByUse(level).let { words -> words.size > 150 && words.all { it.level == level } && words.distinctBy { it.entry }.size == words.size }, "HSK $level")
        val common = dict.commonWords()
        val outside = texts(common.filter { it.level == null }.take(3000))
        println("common words outside HSK: ${outside.take(60)}")
        assertTrue(common.size > 15_000 && common.any { it.level == 7 }, "${common.size}")
        for (w in listOf("一个", "不是", "看到", "这种", "黑体")) assertTrue(w !in outside, w)
        for (w in listOf("今晚", "屋顶", "降落伞")) assertTrue(w in texts(common), w)
    }
}
