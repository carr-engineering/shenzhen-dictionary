package com.szdict.app.ui.kit

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity

/**
 * Keeps a swipe that scrolls what is in a sheet from moving the sheet (GLB-126). The sheet takes what its content
 * leaves over: the rest of a drag that reaches the top, and the speed left when a flick does. A quick scroll back up
 * would then close it. Only a swipe that finds the content at its top already is passed on.
 */
internal class SheetScroll : NestedScrollConnection {
    private var scrolled = false

    /** A finger went down: a new swipe. */
    fun begin() { scrolled = false }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) scrolled = true
        return if (scrolled) Offset(0f, available.y) else Offset.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (scrolled) Velocity(0f, available.y) else Velocity.Zero
}

/** Goes around the scrolling content of a sheet, inside whatever drags the sheet. See [SheetScroll]. */
@Composable
internal fun Modifier.scrollsApartFromSheet(): Modifier {
    val connection = remember { SheetScroll() }
    return nestedScroll(connection).pointerInput(connection) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            connection.begin()
        }
    }
}
