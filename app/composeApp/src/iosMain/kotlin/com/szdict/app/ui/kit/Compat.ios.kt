package com.szdict.app.ui.kit

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.szdict.app.platform.IosHost
import kotlin.math.max

@Composable
actual fun imeVisible(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0

/**
 * iOS gives only one safe-area inset per edge, not where the cutout is; from iOS 27.1 UIKit itself says where a
 * bar of a given extent fits along an edge (`UIView.LayoutRegion.bar(onEdge:extent:)`), which the Swift host
 * answers through [IosHost.edgeBars]. When UIKit kept the bar at the edge but moved it along, past a corner
 * cutout, the rail stays at the edge with its items moved; otherwise the safe area applies.
 */
@Composable
actual fun startBarPadding(width: Dp): PaddingValues {
    // Read first, so the padding is worked out again whenever the safe area changes (a rotation, a fold).
    val fallback = safeStartBarPadding()
    val region = IosHost.edgeBars?.startBar(width.value.toDouble()) ?: return fallback
    // top, leading, bottom, trailing, in points (which are dp on iOS).
    val top = region.get(0).dp
    val leading = region.get(1).dp
    val bottom = region.get(2).dp
    val start = fallback.calculateStartPadding(LayoutDirection.Ltr)  // the start padding, whatever the direction
    val safeTop = fallback.calculateTopPadding()
    val safeBottom = fallback.calculateBottomPadding()
    val movedAlong = leading < start && (top > safeTop || bottom > safeBottom)
    if (!movedAlong) return fallback
    return PaddingValues(start = 0.dp, top = max(top.value, safeTop.value).dp, bottom = max(bottom.value, safeBottom.value).dp)
}

@Composable
internal actual fun ClearNavigationBar() = Unit

// The transition of its own shrinks the dialog as it closes.
@OptIn(ExperimentalComposeUiApi::class)
internal actual fun fadingDialog(strength: Float): DialogProperties? =
    DialogProperties(scrimColor = Color.Black.copy(alpha = 0.6f * strength), animateTransition = false)
