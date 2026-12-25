package com.szdict.app.ui.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class HoverPlacementTest {
    private val window = IntSize(1200, 800)
    private val panel = IntSize(400, 200)

    private fun place(word: Rect, pinned: Rect? = null) = hoverPlacement(word, panel, window, margin = 8, gap = 6, pinned)
    private fun rect(at: IntOffset) = Rect(Offset(at.x.toFloat(), at.y.toFloat()), Size(400f, 200f))

    @Test
    fun hangsUnderTheStartOfTheWord() = assertEquals(IntOffset(300, 146), place(Rect(300f, 100f, 360f, 140f)))

    @Test
    fun goesOverTheWordAtTheBottom() = assertEquals(IntOffset(300, 494), place(Rect(300f, 700f, 360f, 740f)))

    @Test
    fun staysInsideTheWindow() = assertEquals(IntOffset(792, 146), place(Rect(1100f, 100f, 1160f, 140f)))

    @Test
    fun avoidsThePinnedWindowAndTheWord() {
        val word = Rect(500f, 300f, 560f, 340f)
        val pinned = Rect(600f, 340f, 1060f, 780f)
        val at = rect(place(word, pinned))
        assertFalse(at.overlaps(pinned))
        assertFalse(at.overlaps(word))
    }
}
