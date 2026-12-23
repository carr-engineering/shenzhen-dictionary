package com.szdict.app.feature.grammar

import androidx.compose.ui.text.LinkAnnotation
import com.szdict.app.ui.theme.LightDictionaryPalette
import com.szdict.core.api.GrammarRun
import com.szdict.core.api.Script
import kotlin.test.Test
import kotlin.test.assertEquals

class GrammarTextTest {
    /** Each Chinese word of a paragraph is one tap target, in the order of the sheet's terms (ENT-161). */
    @Test
    fun aWordOfTheTextIsATermOfTheSheet() {
        val word = GrammarRun.Word("我国", "我國", "a1")
        val runs = listOf(GrammarRun.Text("In news, "), word, GrammarRun.Link(" means ", "https://example.org"), GrammarRun.Word("中国", "中國", null))
        val terms = lessonTerms(runs, Script.TRADITIONAL)
        assertEquals(listOf("我國", "中國"), terms.map { it.lookup })
        assertEquals(word, terms[0].word)

        val tapped = mutableListOf<Int>()
        val text = lessonText(runs, Script.TRADITIONAL, LightDictionaryPalette, selected = 1, { tapped += it }, {})
        val links = text.getLinkAnnotations(0, text.length).filter { (it.item as LinkAnnotation.Clickable).tag.startsWith("word-") }
        assertEquals(listOf("我國", "中國"), links.map { text.text.substring(it.start, it.end) })
        assertEquals(listOf(false, true), links.map { (it.item as LinkAnnotation.Clickable).styles!!.style!!.background == LightDictionaryPalette.hlBg })
        links.forEach { (it.item as LinkAnnotation.Clickable).linkInteractionListener!!.onClick(it.item) }
        assertEquals(listOf(0, 1), tapped)
    }
}
