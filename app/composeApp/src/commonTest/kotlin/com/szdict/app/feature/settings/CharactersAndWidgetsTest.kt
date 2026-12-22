package com.szdict.app.feature.settings

import com.szdict.app.feature.entry.strokeAnimationConfig
import com.szdict.app.i18n.SimplifiedChineseStrings
import com.szdict.app.i18n.TraditionalChineseStrings
import com.szdict.core.api.Settings
import com.szdict.core.api.SettingsCodec
import com.szdict.core.api.StrokeSpeed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CharactersAndWidgetsTest {
    @Test
    fun strokeSpeedRoundTripsAndOldColourKeyIsIgnored() {
        val d = SettingsCodec.decode(emptyMap())
        assertEquals(d, SettingsCodec.decode(mapOf("stroke_part_colors" to "true")))
        assertTrue("stroke_part_colors" !in SettingsCodec.encode(d))
        assertEquals(StrokeSpeed.NORMAL, d.strokeSpeed)
        val changed = Settings().copy(strokeSpeed = StrokeSpeed.FAST)
        assertEquals(changed, SettingsCodec.decode(SettingsCodec.encode(changed)))
        // SET-012: a corrupt value falls back to the default.
        assertEquals(StrokeSpeed.NORMAL, SettingsCodec.decode(mapOf("stroke_speed" to "warp")).strokeSpeed)
    }

    @Test
    fun slowDoublesAndFastHalvesEveryDuration() {
        val normal = strokeAnimationConfig(StrokeSpeed.NORMAL)
        val slow = strokeAnimationConfig(StrokeSpeed.SLOW)
        val fast = strokeAnimationConfig(StrokeSpeed.FAST)
        assertEquals(120L, normal.delayBetweenStrokesMillis)
        assertEquals(normal.delayBetweenStrokesMillis * 2, slow.delayBetweenStrokesMillis)
        assertEquals(normal.delayBetweenStrokesMillis / 2, fast.delayBetweenStrokesMillis)
        assertEquals(normal.minStrokeDurationMillis * 2, slow.minStrokeDurationMillis)
        assertEquals(normal.maxStrokeDurationMillis / 2, fast.maxStrokeDurationMillis)
    }

    @Test
    fun widgetCardShrinksAfterFiveVisitsOrOnceAWidgetWasPlaced() {
        assertEquals(WidgetCardState.FULL, widgetCardState(count = 0, everPlaced = false, visits = 1))
        assertEquals(WidgetCardState.FULL, widgetCardState(count = 0, everPlaced = false, visits = WidgetCardFullVisits))
        assertEquals(WidgetCardState.ROW_ADD, widgetCardState(count = 0, everPlaced = false, visits = WidgetCardFullVisits + 1))
        assertEquals(WidgetCardState.ROW_ADD, widgetCardState(count = 0, everPlaced = true, visits = 1))
        assertEquals(WidgetCardState.ROW_COUNT, widgetCardState(count = 2, everPlaced = true, visits = 9))
    }

    @Test
    fun newSettingsTextIsTranslated() {
        val keys = listOf(
            "Characters and tones",
            "Stroke order speed", "Slow", "Normal", "Fast", "Replay", "enchanting scenery",
            "Add widget", "Show me how", "Add today’s word to your home screen", "1 widget on your home screen",
            "{0} widgets on your home screen", "Add another", "Today’s word on your home screen", "Got it",
        )
        for (key in keys) {
            assertTrue(key in SimplifiedChineseStrings, "zh-Hans missing: $key")
            assertTrue(key in TraditionalChineseStrings, "zh-Hant missing: $key")
        }
    }
}
