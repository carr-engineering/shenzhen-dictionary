package com.szdict.app.feature.grammar

import androidx.compose.ui.text.LinkAnnotation
import com.szdict.app.ui.theme.LightDictionaryPalette
import com.szdict.core.api.GrammarExample
import com.szdict.core.api.GrammarWord
import com.szdict.core.api.Script
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GrammarTextTest {
    /** One tap target per word, none per character; punctuation is not one (ENT-161). */
    @Test
    fun aSentenceIsTappedByWord() {
        val example = GrammarExample(
            "他从来都这样。", "他從來都這樣。", "Tā cónglái dōu zhèyàng.", "He's always like this.",
            listOf(GrammarWord(0, 1, "a1"), GrammarWord(1, 3, "a2"), GrammarWord(3, 4, "a3"), GrammarWord(4, 6, null)),
        )
        val tapped = mutableListOf<Int>()
        val text = sentenceText(example.text(Script.TRADITIONAL), example.words, null, selected = 1, LightDictionaryPalette) { tapped += it }
        assertEquals("他從來都這樣。", text.text)
        val links = text.getLinkAnnotations(0, text.length)
        assertEquals(listOf("他", "從來", "都", "這樣"), links.map { text.text.substring(it.start, it.end) })
        links.forEach { (it.item as LinkAnnotation.Clickable).linkInteractionListener!!.onClick(it.item) }
        assertEquals(listOf(0, 1, 2, 3), tapped)
        assertTrue(example.word(example.words[1]).let { it.simplified == "从来" && it.traditional == "從來" && it.naturalKey == "a2" })
    }
}
