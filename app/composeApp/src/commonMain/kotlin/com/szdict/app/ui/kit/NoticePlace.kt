package com.szdict.app.ui.kit

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned

/** What stands at the foot of the window now, such as the bar or the microphone of a page: a notice comes above it (GLB-079). */
class NoticePlace {
    private val feet = mutableStateMapOf<Any, Int>()

    /** From the bottom of the window to the top of the highest of them, in pixels. */
    val height: Int get() = feet.values.maxOrNull() ?: 0

    internal fun put(key: Any, height: Int) { if (feet[key] != height) feet[key] = height }
    internal fun take(key: Any) { feet.remove(key) }
}

val LocalNoticePlace = staticCompositionLocalOf<NoticePlace?> { null }

/** Keeps notices above this, while it is in view and [on]. */
fun Modifier.underNotices(on: Boolean = true): Modifier = composed {
    val place = LocalNoticePlace.current ?: return@composed Modifier
    val key = remember { Any() }
    val counts by rememberUpdatedState(on)
    DisposableEffect(place, on) { onDispose { place.take(key) } }
    if (!on) return@composed Modifier
    Modifier.onGloballyPositioned { at ->
        val root = at.findRootCoordinates().size
        val box = at.boundsInRoot()
        // A page that slides away, or a part that is scrolled out of view, is no foot.
        if (counts && box.height > 0f && box.center.x > 0f && box.center.x < root.width) place.put(key, (root.height - box.top).toInt()) else place.take(key)
    }
}
