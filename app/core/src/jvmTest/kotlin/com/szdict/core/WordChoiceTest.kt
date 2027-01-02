package com.szdict.core

import com.szdict.core.api.DictMode
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The app's own segmentation with the word-choice model, against the answers of pipeline/word_choice (`word-choice-vectors.json`). */
class WordChoiceTest {
    private val dir = System.getProperty("szdict.datasetDir")
    private val file = File(dir, "word-choice-vectors.json")

    @Test
    fun entriesAsInPython() {
        if (!file.isFile) return println("SKIPPED: no ${file.name}")
        runBlocking {
            val dict = DictionaryFactory.open(dir, DictMode.MANDARIN)
            var words = 0; var cut = 0; var entry = 0; var split = 0; var shownOther = 0; val shown = ArrayList<String>()
            for (v in Json.parseToJsonElement(file.readText()).jsonArray) {
                val o = v.jsonObject
                val text = o.getValue("text").jsonPrimitive.content
                val ids = o.getValue("entries").jsonArray.map { it.jsonPrimitive.int }
                val starts = o.getValue("cut").jsonArray.map { x -> text.offsetByCodePoints(0, x.jsonArray[0].jsonPrimitive.int) to x.jsonArray[1].jsonPrimitive.int }
                val want = starts.indices.filter { ids[it] >= 0 }.associate { starts[it] to ids[it] }
                val got = dict.analyse(text, SegmentationMode.HANZI).segments.filter { it.matched }.associate { (it.start to text.codePointCount(it.start, it.end)) to it }
                words += want.size
                if (got.keys != want.keys) { cut++; continue }
                // Where a sentence may be of either script, the app shows the Simplified entry of the same choice.
                val wrong = want.count { w -> got.getValue(w.key).let { it.entryId != w.value && w.value !in it.options.firstOrNull()?.entryIds.orEmpty() } }
                shownOther += want.count { w -> got.getValue(w.key).entryId != w.value } - wrong
                if (wrong > 0) { if (com.szdict.core.sentencesOf(text) > 1) split += wrong else { entry += wrong; shown += text } }
            }
            println("RESULT words $words; sentences cut differently $cut; other entry $entry in single sentences, $split in rows of several sentences; same choice shown by another entry $shownOther; $shown")
            dict.close()
            assertEquals(0, cut); assertEquals(0, entry)
        }
    }

    @Test
    fun tapListByProbability() {
        if (!file.isFile) return
        runBlocking {
            val dict = DictionaryFactory.open(dir, DictMode.MANDARIN)
            for ((text, at, want) in listOf(Triple("我只有一本书。", 1, "zhǐ"), Triple("他养了一只猫。", 4, "zhī"), Triple("我得去银行。", 1, "děi"), Triple("警方逮捕了三名武装分子。", 9, "fèn zǐ"))) {
                val p = dict.analyse(text, SegmentationMode.HANZI)
                val s = p.segmentAt(at)!!
                val list = dict.spansAt(p, at, Script.SIMPLIFIED).candidates
                println("RESULT $text ${s.reading.display} ${s.options.map { it.probability }} list ${list.map { it.card.headword + " " + it.card.reading.display }}")
                assertEquals(want.replace(" ", ""), s.reading.display.replace(" ", ""))
                assertTrue(list.first().isDefault)
            }
            dict.close()
        }
    }

    /** Sentence search lists the entries of a word in the same order (SRCH-033). */
    @Test
    fun searchByProbability() {
        if (!file.isFile) return
        runBlocking {
            val dict = DictionaryFactory.open(dir, DictMode.MANDARIN)
            fun readings(text: String, word: String) = runBlocking {
                dict.search(text, Script.SIMPLIFIED).chinese.sections.flatMap { it.groups }.first { it.text == word }.cards.map { it.reading.display }
            }
            val inSentence = readings("我得走了", "得")
            println("RESULT search 我得走了 $inSentence; 他跑得很快 ${readings("他跑得很快", "得")}; 得 ${readings("得", "得")}")
            assertEquals("děi", inSentence.first())
            assertEquals("de", readings("他跑得很快", "得").first())
            assertEquals(inSentence.toSet(), readings("得", "得").toSet())
            dict.close()
        }
    }

    /** The lines of a paragraph read together agree with the unbroken text more often than each line alone. */
    @Test
    fun linesReadTogether() {
        if (!file.isFile) return
        runBlocking {
            val dict = DictionaryFactory.open(dir, DictMode.MANDARIN)
            var asked = 0; var alone = 0; var together = 0
            for (v in Json.parseToJsonElement(file.readText()).jsonArray.take(1500)) {
                val text = v.jsonObject.getValue("text").jsonPrimitive.content
                if (text.length < 16 || text.any { it.isSurrogate() }) continue
                val want = dict.analyse(text, SegmentationMode.HANZI).segments.filter { it.options.isNotEmpty() }.associate { (it.start to it.end) to it.reading.display }
                val lines = text.chunked(12).map { dict.analyse(it, SegmentationMode.HANZI) }
                fun wrong(parts: List<com.szdict.core.api.AnalysedPassage>): Pair<Int, Int> {
                    var n = 0; var bad = 0
                    parts.forEachIndexed { i, p -> for (s in p.segments) want[(s.start + i * 12) to (s.end + i * 12)]?.let { n++; if (it != s.reading.display) bad++ } }
                    return n to bad
                }
                val joined = dict.readTogether(lines)
                assertEquals(lines.map { p -> p.segments.map { it.start to it.length } }, joined.map { p -> p.segments.map { it.start to it.length } })
                asked += wrong(lines).first; alone += wrong(lines).second; together += wrong(joined).second
            }
            println("RESULT lines of 12: $asked words with a choice, other reading alone $alone, together $together")
            assertTrue(together < alone)
            dict.close()
        }
    }

    @Test
    fun unsureReadings() {
        if (!file.isFile) return
        runBlocking {
            val dict = DictionaryFactory.open(dir, DictMode.MANDARIN)
            var asked = 0; var unsure = 0; val shown = ArrayList<String>()
            for (v in Json.parseToJsonElement(file.readText()).jsonArray.take(1500)) {
                val text = v.jsonObject.getValue("text").jsonPrimitive.content
                for (s in dict.analyse(text, SegmentationMode.HANZI).segments) if (s.options.isNotEmpty()) {
                    asked++
                    assertTrue(s.readingProbability >= s.options.first().probability - 1e-4f)
                    if (s.readingProbability < 0.9f) { unsure++; if (shown.size < 12) shown += text.substring(s.start, s.end) + " " + s.reading.display + " " + s.readingProbability }
                }
            }
            println("RESULT $asked words with a choice, unsure $unsure: $shown")
            dict.close()
        }
    }

    /** What the choice adds to the analysis of a text (PERF-050). */
    @Test
    fun time() {
        if (!file.isFile) return
        val texts = Json.parseToJsonElement(file.readText()).jsonArray.map { it.jsonObject.getValue("text").jsonPrimitive.content }.take(600)
        runBlocking {
            val dict = DictionaryFactory.open(dir, DictMode.MANDARIN)
            for (round in 0 until 3) {
                var chars = 0
                val from = System.nanoTime()
                for (t in texts) { dict.analyse(t, SegmentationMode.HANZI); chars += t.length }
                println("RESULT round $round: ${(System.nanoTime() - from) / 1e4 / chars} ms per 100 characters, $chars characters")
            }
            dict.close()
        }
    }
}

internal fun sentencesOf(text: String) = com.szdict.core.engine.Segmenter.sentences(text.codePoints().toArray()).size
