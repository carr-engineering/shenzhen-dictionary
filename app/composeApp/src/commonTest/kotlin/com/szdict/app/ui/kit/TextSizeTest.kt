package com.szdict.app.ui.kit

import androidx.compose.ui.unit.dp
import com.szdict.core.api.TextSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextSizeTest {
    @Test
    fun largestReachesTwoHundredPercentOnEveryDevice() {
        for (system in listOf(0.85f, 1f, 1.15f, 1.3f, 1.8f)) {
            val scale = textScale(system, TextSize.LARGEST)
            assertTrue(scale >= minOf(2f, system * 2f) - 0.01f && scale <= 2.01f, "$system -> $scale")
        }
    }

    @Test
    fun aLargerSystemSizeIsKeptAndTheDefaultChangesNothing() {
        assertEquals(2.4f, textScale(2.4f, TextSize.LARGEST), 0.001f)
        for (system in listOf(0.85f, 1f, 1.8f, 2.4f)) assertEquals(system, textScale(system, TextSize.DEFAULT), 0.001f)
    }

    @Test
    fun aStepNeverMakesTextSmaller() {
        for (system in listOf(0.85f, 1f, 1.3f, 1.8f, 2.4f)) {
            val scales = TextSize.entries.map { textScale(system, it) }
            assertEquals(scales.sorted(), scales)
        }
    }

    @Test
    fun largeTextCountsAsANarrowerWindow() {
        assertEquals(1000.dp, layoutWidth(1000.dp, 1f))
        assertEquals(1000.dp, layoutWidth(1000.dp, 0.85f))
        assertTrue(layoutWidth(1000.dp, 2f) < 700.dp)
    }
}
