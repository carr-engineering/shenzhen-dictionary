package com.szdict.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.szdict.core.api.BookPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Text colours against the surfaces they are drawn on: WCAG AA (GLB-086). */
class ContrastTest {
    private fun ratio(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private fun check(name: String, text: Color, on: Color, least: Float = 4.5f) {
        val r = ratio(text, on)
        assertTrue(r >= least, "$name: $r")
    }

    @Test
    fun everyPageColourHasItsOwnAccent() {
        for ((dark, app) in listOf(false to LightDictionaryPalette, true to DarkDictionaryPalette)) {
            assertEquals(app, app.onPage(BookPage.PAPER, dark))
            val pages = BookPage.entries.map { app.onPage(it, dark) }
            assertEquals(pages.size, pages.map { it.accent }.toSet().size)
            assertEquals(pages.size, pages.map { it.bg }.toSet().size)
        }
    }

    @Test
    fun aBlendStartsAndEndsAtItsPalettes() {
        val (from, to) = LightDictionaryPalette to LightDictionaryPalette.onPage(BookPage.SEPIA, dark = false)
        assertEquals(from, from.towards(to, 0f))
        assertEquals(to, from.towards(to, 1f))
        val half = from.towards(to, 0.5f)
        assertTrue(half.bg != from.bg && half.bg != to.bg && half.accent != from.accent && half.accent != to.accent)
        assertEquals(6, from.towards(to.forCantonese(dark = false), 0.5f).tones.size)
    }

    @Test
    fun textMeetsAA() {
        for ((theme, base) in listOf("light" to LightDictionaryPalette, "dark" to DarkDictionaryPalette)) {
            val dark = theme == "dark"
            for (app in listOf(base, base.forCantonese(dark))) for (page in BookPage.entries) {
                val p = app.onPage(page, dark)
                val theme = "$theme $page"
                for ((surface, on) in listOf("bg" to p.bg, "bgSoft" to p.bgSoft, "panel" to p.panel)) {
                    check("$theme fg on $surface", p.fg, on)
                    check("$theme muted on $surface", p.muted, on)
                    check("$theme accent on $surface", p.accent, on)
                    p.tones.forEachIndexed { i, c -> check("$theme tone ${i + 1} on $surface", c, on) }
                    p.hskColors.forEachIndexed { i, c -> check("$theme HSK ${i + 1} on $surface", c, on) }
                }
                // Both mark a word or character inside running text, which keeps its own colour.
                for ((surface, on) in listOf("highlight" to p.hlBg, "accentSoft" to p.accentSoft)) {
                    check("$theme fg on $surface", p.fg, on)
                    check("$theme muted on $surface", p.muted, on)
                    check("$theme accent on $surface", p.accent, on)
                    p.tones.forEachIndexed { i, c -> check("$theme tone ${i + 1} on $surface", c, on) }
                }
                check("$theme onAccent on accent", p.onAccent, p.accent)
            }
        }
    }
}
