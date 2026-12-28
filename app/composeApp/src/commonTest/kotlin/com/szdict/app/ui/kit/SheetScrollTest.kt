package com.szdict.app.ui.kit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource.Companion.UserInput
import androidx.compose.ui.unit.Velocity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class SheetScrollTest {
    private val flick = Velocity(0f, 4000f)

    @Test
    fun aSwipeThatScrolledNeverReachesTheSheet() = runTest {
        val scroll = SheetScroll()
        scroll.begin()
        assertEquals(Offset.Zero, scroll.onPostScroll(Offset(0f, 30f), Offset.Zero, UserInput))
        // The content is at its top: the rest of the drag and the speed of the flick stay here.
        assertEquals(Offset(0f, 50f), scroll.onPostScroll(Offset.Zero, Offset(0f, 50f), UserInput))
        assertEquals(flick, scroll.onPostFling(Velocity.Zero, flick))
    }

    @Test
    fun aNewSwipeAtTheTopMovesTheSheet() = runTest {
        val scroll = SheetScroll()
        scroll.onPostScroll(Offset(0f, 30f), Offset(0f, 50f), UserInput)
        scroll.begin()
        assertEquals(Offset.Zero, scroll.onPostScroll(Offset.Zero, Offset(0f, 50f), UserInput))
        assertEquals(Velocity.Zero, scroll.onPostFling(Velocity.Zero, flick))
    }
}
