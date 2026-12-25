package com.szdict.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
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
    fun textMeetsAA() {
        for ((theme, base) in listOf("light" to LightDictionaryPalette, "dark" to DarkDictionaryPalette)) {
            for (p in listOf(base, base.forCantonese(dark = theme == "dark"))) {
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
