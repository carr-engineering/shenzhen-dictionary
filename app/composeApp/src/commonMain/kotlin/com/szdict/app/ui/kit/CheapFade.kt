package com.szdict.app.ui.kit

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer

/**
 * GLB-076: the fade of an animated content change, without an offscreen layer.
 *
 * `fadeIn` / `fadeOut` draw the whole screen into an offscreen buffer for every frame of the
 * transition, two of them during a cross-fade; on a mid-range GPU at full resolution that alone
 * misses frames. Here the alpha is applied to each drawing operation instead
 * ([CompositingStrategy.ModulateAlpha]): overlapping translucent pieces show through each other a
 * little more, which a short fade between opaque screens does not reveal.
 *
 * [enterFrom] is the alpha the content enters with, [exitTo] the alpha it leaves with.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun AnimatedVisibilityScope.cheapFade(enterFrom: Float, exitTo: Float, enterMillis: Int, exitMillis: Int = enterMillis, enterDelay: Int = 0): Modifier {
    val alpha by transition.animateFloat(
        transitionSpec = {
            if (targetState == EnterExitState.Visible) tween(enterMillis, delayMillis = enterDelay) else tween(exitMillis)
        },
        label = "cheap-fade",
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> enterFrom
            EnterExitState.Visible -> 1f
            EnterExitState.PostExit -> exitTo
        }
    }
    return Modifier.graphicsLayer {
        this.alpha = alpha
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}
