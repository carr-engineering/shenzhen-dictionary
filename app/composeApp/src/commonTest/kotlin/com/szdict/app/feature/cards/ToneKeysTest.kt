package com.szdict.app.feature.cards

import com.szdict.core.user.typedReading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** CARD-012: the tone keys put the mark where pinyin has it. */
class ToneKeysTest {
    @Test
    fun theMarkGoesOnTheLastSyllable() {
        for ((typed, tone, marked) in listOf(
            Triple("da", 4, "dà"), Triple("dàjia", 1, "dàjiā"), Triple("xiao", 3, "xiǎo"), Triple("liu", 2, "liú"), Triple("dui", 4, "duì"),
            Triple("tiānqi", 4, "tiānqì"), Triple("nv", 3, "nǚ"), Triple("nǚer", 2, "nǚér"), Triple("lüe", 4, "lüè"), Triple("Bei", 3, "Běi"),
            Triple("péngyou", 3, "péngyǒu"), Triple("guang", 3, "guǎng"), Triple("xī'an", 1, "xī'ān"),
        )) assertEquals(marked, markTone(typed, tone))
    }

    @Test
    fun anotherMarkReplacesItAndTheSameTakesItAway() {
        assertEquals("xiào", markTone("xiǎo", 4))
        assertEquals("xiao", markTone("xiǎo", 3))
        assertEquals("nǚ", markTone("nǘ", 3))
        assertEquals("nü", markTone("nǚ", 3))
    }

    @Test
    fun nothingChangesWithoutASyllable() {
        for (text in listOf("", "zh", "da4", "da ")) assertEquals(text, markTone(text, 2))
    }

    @Test
    fun whatTheKeysWriteIsReadAsTheReading() {
        val typed = markTone(markTone("da", 4) + "jia", 1)
        assertTrue(typedReading(typed, listOf("da", "jia"), listOf(4, 1)).let { it.letters && it.wrong.isEmpty() && it.missing.isEmpty() })
    }
}
