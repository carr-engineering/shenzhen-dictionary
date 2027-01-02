package com.szdict.core

import com.szdict.core.api.DictError
import com.szdict.core.api.DictException
import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.DictionaryFactory
import com.szdict.core.api.Script
import com.szdict.core.domain.RadicalIndex
import kotlinx.coroutines.runBlocking
import java.io.File
import java.text.Normalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** RAD-001…: the radicals and what is filed under them, on the built datasets. */
class RadicalsTest {
    private val s = Script.SIMPLIFIED
    private val t = Script.TRADITIONAL
    private val dir: String? = System.getProperty("szdict.datasetDir")

    private fun real(mode: DictMode = DictMode.MANDARIN, block: suspend (Dictionary) -> Unit) {
        val d = dir?.takeIf { File(it, "${mode.datasetName}.db").isFile && File(it, "packs/decomposition.db").isFile } ?: return println("SKIPPED: no ${mode.datasetName}.db / decomposition pack")
        runBlocking { DictionaryFactory.open(d, mode).let { dict -> try { block(dict) } finally { dict.close() } } }
    }

    @Test
    fun withoutThePackThereAreNone() = runBlocking {
        val dict = DictionaryFactory.open(Fixture.standard().build().absolutePath, DictMode.MANDARIN)
        try { assertTrue(assertFailsWith<DictException> { dict.radicals(s) }.error is DictError.AssetMissing) } finally { dict.close() }
    }

    @Test
    fun everyRadicalHasItsFormStrokesNameAndCharacters() = real { dict ->
        for (script in Script.entries) {
            val all = dict.radicals(script)
            assertEquals((1..RadicalIndex.RADICALS).toList(), all.map { it.number })
            for (r in all) {
                val base = Normalizer.normalize((0x2F00 + r.number - 1).toChar().toString(), Normalizer.Form.NFKC)
                assertTrue(r.form == base || base in r.otherForms, "$base: ${r.form} ${r.otherForms}")
                assertTrue(r.strokes in 1..18 && r.name.isNotBlank() && r.count > 0, "$r")
            }
        }
        val water = dict.radicals(s)[84]
        assertEquals(listOf("氵", 3, "water", "shui3"), listOf(water.form, water.strokes, water.name, water.reading.canonical))
        assertEquals(listOf("水", "氺"), water.otherForms)
        assertEquals("讠" to listOf("言"), dict.radicals(s)[148].let { it.form to it.otherForms })
        assertEquals("言" to emptyList(), dict.radicals(t)[148].let { it.form to it.otherForms })
        // Only the rarest radicals may be without a reading: they would stand under # in the A–Z list.
        assertTrue(dict.radicals(s).count { it.reading.isEmpty } <= 3, "${dict.radicals(s).filter { it.reading.isEmpty }.map { it.form }}")
    }

    @Test
    fun charactersComeByStrokesAndMostUsedFirst() = real { dict ->
        for ((number, count) in dict.radicals(s).map { it.number to it.count }) {
            val rows = dict.radicalCharacters(number, s)
            assertEquals(count, rows.size, "$number")
            assertEquals(rows.size, rows.distinctBy { it.character }.size, "$number")
            assertEquals(rows.sortedBy { it.strokes }, rows, "$number")
        }
        val water = dict.radicalCharacters(85, s)
        fun strokes(c: String) = water.first { it.character == c }.strokes
        assertEquals(listOf(0, 0, 4, 5, 9), listOf("水", "氵", "没", "河", "湖").map(::strokes))
        assertEquals("漢", water.first { it.character == "汉" }.other)
        assertTrue(water.none { it.character == "漢" }, "漢 stands in the row of 汉")
        val six = water.filter { it.strokes == 6 }.map { it.character }
        assertTrue(six.indexOf("活") < six.indexOf("洱"), "$six")
        // 赖 = 束 + 负: the radical lies deeper, and is the short one.
        assertEquals(9, dict.radicalCharacters(154, s).first { it.character == "赖" }.strokes)
        val cards = dict.plainCards(water.take(40).map { it.entryId }, s).associateBy { it.id }
        assertEquals("shui3", cards.getValue(water.first { it.character == "水" }.entryId).reading.canonical)
    }

    @Test
    fun theOtherScriptTurnsTheRowsAround() = real { dict ->
        val speech = dict.radicalCharacters(149, t)
        assertEquals("说", speech.first { it.character == "說" }.other)
        assertTrue(speech.none { it.character == "说" })
    }

    /** Every character of the index that has an entry is in a row, as itself or as the other form. */
    @Test
    fun noCharacterIsLost() = real { dict ->
        for (script in Script.entries) for (number in listOf(9, 30, 85, 140, 149, 167, 187)) {
            val rows = dict.radicalCharacters(number, script)
            val shown = rows.flatMapTo(HashSet()) { listOfNotNull(it.character, it.other) }
            val filed = dict.charactersByRadical(dict.radicals(script)[number - 1].let { (it.otherForms + it.form).first { f -> f.length == 1 } }, script, limit = 5000).items
            assertEquals(emptyList(), filed.filter { it.card != null && it.character !in shown }.map { it.character }, "$number $script")
        }
    }

    @Test
    fun aCharacterFindsItsRadicals() = real { dict ->
        val found = dict.radicalsOf("没赢x", s)
        assertEquals(setOf("没", "赢"), found.keys)
        assertEquals(listOf(85), found["没"])
        assertTrue(154 in assertNotNull(found["赢"]))
        assertEquals(listOf(85), dict.radicalsOf("氵", s)["氵"])
        assertNull(dict.radicalsOf("x", s)["x"])
    }

    @Test
    fun cantoneseHasItsOwnReadings() = real(DictMode.CANTONESE) { dict ->
        assertEquals("seoi2", dict.radicals(t)[84].reading.canonical)
        assertTrue(dict.radicalCharacters(85, t).isNotEmpty())
    }
}
