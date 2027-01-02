package com.szdict.app.feature.radicals

import com.szdict.app.ui.kit.RailStop
import com.szdict.core.api.Radical
import com.szdict.core.api.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RadicalsTest {
    private fun radical(number: Int, form: String, pinyin: String, tone: Int, strokes: Int, name: String, other: List<String> = emptyList()) =
        Radical(number, form, other, strokes, name, if (pinyin.isEmpty()) Reading.EMPTY else Reading(pinyin, "$pinyin$tone", listOf(pinyin), listOf(tone)), null, number, 10)

    private val water = radical(85, "水", "shui", 3, 4, "water", listOf("氵"))
    private val hand = radical(64, "手", "shou", 3, 4, "hand", listOf("扌"))
    private val one = radical(1, "一", "yi", 1, 1, "one")
    private val clothes = radical(145, "衣", "yi", 1, 6, "clothes", listOf("衤"))
    private val woman = radical(38, "女", "nü", 3, 3, "woman")
    private val bird = radical(172, "隹", "zhui", 1, 8, "short-tailed bird")
    private val mute = radical(6, "亅", "", 0, 1, "hook")
    private val all = listOf(one, mute, woman, hand, water, clothes, bird)

    @Test
    fun fromAToZByReadingAndThoseWithoutOneLast() {
        val list = radicalRows(all.sortedWith(ByLetter), before = 1) { it.letter() }
        assertEquals(listOf("N", "S", "Y", "Z", "#"), list.stops.map { it.label })
        assertEquals(RailStop("S", 3), list.stops[1])   // after the field, N and its one radical
        assertEquals(RadicalRow.Heading("S", 2), list.rows[2])
        assertEquals(listOf(hand, water), list.rows.subList(3, 5).map { (it as RadicalRow.Item).item })
    }

    @Test
    fun byStrokes() {
        val list = radicalRows(all.sortedWith(ByStrokes)) { "${it.strokes}" }
        assertEquals(listOf("1", "3", "4", "6", "8"), list.stops.map { it.label })
        assertEquals(RadicalRow.Heading("4", 2), list.rows[list.stops[2].index])
    }

    @Test
    fun foundByNameReadingOrCharacter() {
        fun find(query: String, filed: Map<String, List<Int>> = emptyMap()) = matching(all, query, filed)
        assertEquals(all, find("  "))
        assertEquals(listOf(water), find("Water"))
        assertEquals(listOf(water), find("shui"))
        assertEquals(listOf(hand, water), find("sh").filter { it.number in setOf(64, 85) })
        assertEquals(listOf(bird), find("tailed"))
        assertEquals(listOf(woman), find("nv"))
        assertEquals(listOf(woman), find("nü"))
        assertEquals(listOf(water), find("没", mapOf("没" to listOf(85))))
        assertEquals(listOf(hand), find("扌"))
        assertTrue(find("3").isEmpty())
        assertTrue(find("nothing").isEmpty())
    }

    @Test
    fun columns() {
        assertEquals(listOf(1, 1, 2, 3, 3), listOf(360f, 660f, 668f, 992f, 2000f).map(::radicalColumns))
    }
}
