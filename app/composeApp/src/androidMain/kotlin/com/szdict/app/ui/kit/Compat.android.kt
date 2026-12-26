package com.szdict.app.ui.kit

import android.os.Build
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.max

@OptIn(ExperimentalLayoutApi::class)
@Composable
actual fun imeVisible(): Boolean = WindowInsets.isImeVisible

@Composable
internal actual fun ClearNavigationBar() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    SideEffect { if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false }
}

internal actual fun fadingDialog(strength: Float): DialogProperties? = null

/**
 * Android reports where each cutout is (`DisplayCutout.boundingRects`), so the rule is worked out here: a
 * cutout over the bar's strip in the top or bottom third of the edge pushes the items below or above it; one
 * in the middle third takes the whole edge.
 */
@Composable
actual fun startBarPadding(width: Dp): PaddingValues {
    // Read first, so the padding is worked out again whenever the insets change (a rotation, a fold).
    val fallback = safeStartBarPadding()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return fallback
    val direction = LocalLayoutDirection.current
    val bars = WindowInsets.systemBars.asPaddingValues()
    val root = LocalView.current.rootView
    val rects = root.rootWindowInsets?.displayCutout?.boundingRects.orEmpty()
    val w = root.width
    val h = root.height
    if (rects.isEmpty() || w == 0 || h == 0) return fallback
    with(LocalDensity.current) {
        val start = bars.calculateStartPadding(direction)
        val stripEnd = (start + width).toPx()
        var top = 0f
        var bottom = 0f
        for (r in rects) {
            val overStrip = if (direction == LayoutDirection.Ltr) r.left < stripEnd else r.right > w - stripEnd
            if (!overStrip) continue
            when {
                r.bottom <= h / 3f -> top = max(top, r.bottom.toFloat())
                r.top >= h * 2 / 3f -> bottom = max(bottom, (h - r.top).toFloat())
                else -> return fallback
            }
        }
        val gap = CutoutGap.toPx()
        return PaddingValues(
            start = start,
            top = max(bars.calculateTopPadding().toPx(), if (top > 0f) top + gap else 0f).toDp(),
            bottom = max(bars.calculateBottomPadding().toPx(), if (bottom > 0f) bottom + gap else 0f).toDp(),
        )
    }
}

/** Space between a cutout and the first item past it. */
private val CutoutGap = 8.dp
