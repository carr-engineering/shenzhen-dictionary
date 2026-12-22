package com.szdict.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Softens a change that redraws the whole app at once, a new theme or language (GLB-069): the old
 * screen is kept as a picture on top, the change is applied underneath, and the picture fades out.
 * Everything is recomposed once, not on every frame as it would be with animated colours, and text
 * whose length changes with the language crossfades like the rest.
 */
@Stable
class AppearanceFade internal constructor(
    private val scope: CoroutineScope,
    private val capture: suspend () -> ImageBitmap?,
) {
    internal var picture by mutableStateOf<ImageBitmap?>(null)
        private set
    internal var alpha by mutableFloatStateOf(0f)
        private set
    private var pending: (() -> Unit)? = null
    private var job: Job? = null

    /** Applies [change] behind a picture of the current screen; at once when no picture can be taken. */
    fun change(change: () -> Unit) {
        // A second tap before the first change went through: that one is applied first, in order.
        applyPending()
        job?.cancel()
        pending = change
        job = scope.launch {
            try {
                // During a running fade the picture includes that fade, so the next one starts from it.
                picture = withTimeoutOrNull(CaptureTimeoutMillis) { capture() }
                alpha = 1f
            } finally {
                // Not a later tap's change, which waits for its own picture.
                if (pending === change) applyPending()
            }
            if (picture != null) {
                fadeOut(frame = awaitSteadyFrames())
            }
            picture = null
        }
    }

    /**
     * The new look is composed, measured and drawn in a few long frames; the fade starts after them.
     * Returns the time between frames once it is short, or steady on a screen that is just slow (30 Hz).
     */
    private suspend fun awaitSteadyFrames(): Long {
        var last = withFrameNanos { it }
        var frame = Long.MAX_VALUE
        repeat(MaxSettlingFrames) {
            val now = withFrameNanos { it }
            val previous = frame
            frame = now - last
            if (frame <= ShortFrameNanos || abs(frame - previous) <= SteadyNanos) return frame
            last = now
        }
        return frame
    }

    /**
     * Moves by the time since the last frame, but never by much more than one [frame]: after a late
     * one the fade goes on from where it was, where a time-based animation would jump.
     */
    private suspend fun fadeOut(frame: Long) {
        val longestStep = (frame + frame / 2).coerceIn(ShortFrameNanos, LongestStepNanos)
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        val duration = FadeNanos * scale
        var elapsed = 0L
        var last = withFrameNanos { it }
        while (elapsed < duration) {
            val now = withFrameNanos { it }
            elapsed += (now - last).coerceIn(0L, longestStep)
            last = now
            alpha = 1f - FadeEasing.transform((elapsed / duration).coerceAtMost(1f))
        }
    }

    private fun applyPending() {
        val change = pending ?: return
        pending = null
        change()
    }

    private companion object {
        const val FadeNanos = 400_000_000L
        const val ShortFrameNanos = 18_000_000L
        const val SteadyNanos = 4_000_000L
        const val LongestStepNanos = 50_000_000L
        const val MaxSettlingFrames = 6
        /** Gentle at both ends: most of the change in brightness is in the middle. */
        val FadeEasing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
        /** The screen is not being drawn (window hidden): the change does not wait for it. */
        const val CaptureTimeoutMillis = 250L
    }
}

/**
 * Work that follows a theme or language change outside the app's own screen (home-screen widgets,
 * the system's per-app language) waits this long, so that it does not take frames from the fade.
 */
const val AfterAppearanceFadeMillis = 800L

/** The app's fade; null where nothing hosts one, and changes are then applied directly. */
val LocalAppearanceFade = staticCompositionLocalOf<AppearanceFade?> { null }

/** Hosts [LocalAppearanceFade] for [content], which fills the window. */
@Composable
fun AppearanceFadeHost(content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    // Set only while a picture is being taken; ordinary frames are drawn directly.
    var request by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    val fade = remember(layer, scope) {
        AppearanceFade(scope) {
            val drawn = CompletableDeferred<Unit>()
            request = drawn
            try {
                drawn.await()
                layer.toImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                if (request === drawn) request = null
            }
        }
    }
    CompositionLocalProvider(LocalAppearanceFade provides fade) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                val waiting = request
                if (waiting == null) {
                    drawContent()
                } else {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                    waiting.complete(Unit)
                }
            },
        ) {
            content()
            fade.picture?.let { picture ->
                // Drawing only: taps and accessibility go to the app underneath.
                Spacer(
                    Modifier.matchParentSize().graphicsLayer { alpha = fade.alpha }.drawBehind {
                        // A window resized during the fade no longer matches the picture.
                        if (picture.width == size.width.toInt() && picture.height == size.height.toInt()) drawImage(picture)
                    },
                )
            }
        }
    }
}
