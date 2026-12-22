package com.szdict.app.ui.theme

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** GLB-069: the change is always applied, once and in order, whatever happens to the picture. */
@OptIn(ExperimentalCoroutinesApi::class)
class AppearanceFadeTest {
    private val applied = mutableListOf<String>()

    private fun TestScope.composeScope(frameMillis: Long = 16) = CoroutineScope(
        backgroundScope.coroutineContext + object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                delay(frameMillis)
                return onFrame(currentTime * 1_000_000)
            }
        },
    )

    @Test
    fun changeIsAppliedUnderThePictureWhichThenGoes() = runTest {
        val fade = AppearanceFade(composeScope()) { delay(20); Picture }
        fade.change { applied += "dark" }
        advanceTimeBy(10)
        assertEquals(emptyList(), applied)
        advanceTimeBy(30)
        assertEquals(listOf("dark"), applied)
        assertNotNull(fade.picture)
        assertEquals(1f, fade.alpha)
        advanceTimeBy(1_000)
        assertNull(fade.picture)
    }

    @Test
    fun aLateFrameDoesNotMakeTheFadeJump() = runTest {
        var frames = 0
        val clock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                delay(if (++frames == 15) 200 else 16)
                return onFrame(currentTime * 1_000_000)
            }
        }
        val fade = AppearanceFade(CoroutineScope(backgroundScope.coroutineContext + clock)) { Picture }
        fade.change { applied += "dark" }
        val steps = mutableListOf<Float>()
        while (true) {
            advanceTimeBy(1)
            if (fade.picture == null && applied.isNotEmpty()) break
            steps += fade.alpha
        }
        assertTrue(frames > 15)
        assertTrue(steps.zipWithNext().all { (a, b) -> b <= a && a - b < 0.12f }, steps.distinct().toString())
    }

    @Test
    fun theFadeTakesAsLongOnASlowScreen() = runTest {
        for (frameMillis in listOf(8L, 11L, 16L, 33L)) {
            val fade = AppearanceFade(composeScope(frameMillis)) { Picture }
            fade.change { }
            val start = currentTime
            advanceTimeBy(1)
            while (fade.picture != null) advanceTimeBy(1)
            val took = currentTime - start
            assertTrue(took in 400L..(430L + 5 * frameMillis), "$frameMillis ms frames: $took ms")
        }
    }

    @Test
    fun changeDoesNotWaitForAScreenThatIsNotDrawn() = runTest {
        val fade = AppearanceFade(composeScope()) { awaitCancellation() }
        fade.change { applied += "dark" }
        advanceTimeBy(300)
        assertEquals(listOf("dark"), applied)
        assertNull(fade.picture)
    }

    @Test
    fun quickChangesAreAllAppliedInOrder() = runTest {
        val fade = AppearanceFade(composeScope()) { delay(20); Picture }
        fade.change { applied += "dark" }
        advanceTimeBy(5)
        fade.change { applied += "light" }
        advanceTimeBy(1_000)
        assertEquals(listOf("dark", "light"), applied)
        assertNull(fade.picture)
    }

    @Test
    fun changeIsKeptWhenTheScreenGoesAway() = runTest {
        val scope = CoroutineScope(composeScope().coroutineContext + Job())
        AppearanceFade(scope) { awaitCancellation() }.change { applied += "dark" }
        runCurrent()
        assertEquals(emptyList(), applied)
        scope.cancel()
        runCurrent()
        assertEquals(listOf("dark"), applied)
    }

    private object Picture : ImageBitmap {
        override val width = 1
        override val height = 1
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha = false
        override val config = ImageBitmapConfig.Argb8888
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) = Unit
        override fun prepareToDraw() = Unit
    }
}
