package com.szdict.app.ui.kit

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the person asked the system for less motion (GLB-085). Compose already shortens its own
 * animations to nothing on Android and iOS then, but not on the web, and nowhere those that run on
 * a clock of their own (stroke order), so movement goes through the helpers below.
 */
internal val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
internal expect fun systemReducesMotion(): Boolean

/** This transition, or a plain fade with reduced motion. */
@Composable
internal fun EnterTransition.orFade(): EnterTransition = if (LocalReduceMotion.current) fadeIn(tween(160)) else this

@Composable
internal fun ExitTransition.orFade(): ExitTransition = if (LocalReduceMotion.current) fadeOut(tween(110)) else this

internal suspend fun Animatable<Float, AnimationVector1D>.moveTo(target: Float, reduce: Boolean, spec: AnimationSpec<Float> = spring()) {
    if (reduce) snapTo(target) else animateTo(target, spec)
}

internal suspend fun LazyListState.moveToItem(index: Int, reduce: Boolean, offset: Int = 0) {
    if (reduce) scrollToItem(index, offset) else animateScrollToItem(index, offset)
}

internal suspend fun LazyStaggeredGridState.moveToItem(index: Int, reduce: Boolean, offset: Int = 0) {
    if (reduce) scrollToItem(index, offset) else animateScrollToItem(index, offset)
}

internal suspend fun PagerState.moveToPage(page: Int, reduce: Boolean) {
    if (reduce) scrollToPage(page) else animateScrollToPage(page)
}
