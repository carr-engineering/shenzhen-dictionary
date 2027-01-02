package com.szdict.app.benchmark

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException

/** What the screens tell the benchmark: their lists, whether their content is there, and their inner buttons. */
internal object Probes {
    val scrolls = HashMap<String, ScrollableState>()
    val ready = HashMap<String, Pair<Any, Boolean>>()
    val actions = HashMap<String, (Int) -> Unit>()
}

@Composable
internal fun ProbeScroll(name: String, state: ScrollableState) = DisposableEffect(name, state) {
    Probes.scrolls[name] = state
    onDispose { if (Probes.scrolls[name] === state) Probes.scrolls.remove(name) }
}

@Composable
internal fun ProbeReady(name: String, ready: Boolean) {
    // The page on top answers: one that leaves later does not take its answer away.
    val page = remember { Any() }
    SideEffect { Probes.ready[name] = page to ready }
    DisposableEffect(name) { onDispose { if (Probes.ready[name]?.first === page) Probes.ready.remove(name) } }
}

@Composable
internal fun ProbeAction(name: String, action: (Int) -> Unit) {
    SideEffect { Probes.actions[name] = action }
    DisposableEffect(name) { onDispose { if (Probes.actions[name] === action) Probes.actions.remove(name) } }
}

/** Runs the steps once per start of the app and prints one line for each; `tools/benchmark.py` reads them. */
@Composable
internal fun BenchmarkDriver(session: AppSession) {
    val density = LocalDensity.current
    LaunchedEffect(session) {
        val run = BenchmarkRun(with(density) { 40.dp.toPx() })
        try {
            BenchmarkSteps(session, run).all()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            println("SZBENCH|error|${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()}")
        }
        println("SZBENCH|done")
    }
}

/**
 * Times what the user waits for. A step is over when its content is there and the screen has drawn
 * [CALM_FRAMES] frames in a row on time; its time ends with the last late frame before that. The
 * work of a frame happens between two frame callbacks, so a gap between them is a stall the user sees.
 */
internal class BenchmarkRun(private val scrollStep: Float) {
    private val start = TimeSource.Monotonic.markNow()
    private fun now(): Double = start.elapsedNow().inWholeMicroseconds / 1000.0

    private suspend fun calm() { settle(0.0) { true } }

    private class Settled(val at: Double, val worst: Double, val stalled: Double)

    private suspend fun settle(from: Double, ready: () -> Boolean): Settled? {
        var previous = now()
        var worst = 0.0
        var stalled = 0.0
        var at = 0.0
        var calm = 0
        val limit = previous + TIMEOUT
        while (calm < CALM_FRAMES) {
            withFrameNanos {}
            val time = now()
            val gap = time - previous
            if (gap > worst) worst = gap
            if (gap > LATE) stalled += gap - FRAME
            if (ready() && gap <= LATE) {
                if (calm++ == 0) at = previous
            } else calm = 0
            if (time > limit) return null
            previous = time
        }
        return Settled(at - from, worst, stalled)
    }

    suspend fun step(name: String, ready: () -> Boolean = { true }, action: suspend () -> Unit) {
        calm()
        val from = now()
        action()
        val s = settle(from, ready)
        if (s == null) println("SZBENCH|timeout|$name") else report(name, s.at, s.worst, s.stalled)
    }

    /** [frames] frames of steady scrolling: the time is what they took beyond a smooth scroll. */
    suspend fun scroll(name: String, list: String, frames: Int = 90) {
        calm()
        val state = Probes.scrolls[list] ?: return println("SZBENCH|timeout|$name")
        var worst = 0.0
        var stalled = 0.0
        var previous = now()
        repeat(frames) {
            withFrameNanos {}
            val time = now()
            val gap = time - previous
            if (it > 0) {
                if (gap > worst) worst = gap
                if (gap > LATE) stalled += gap - FRAME
            }
            previous = time
            state.scrollBy(scrollStep)
        }
        report(name, stalled, worst, stalled)
    }

    private fun report(name: String, ms: Double, worst: Double, stalled: Double) =
        println("SZBENCH|step|$name|${round(ms)}|${round(worst)}|${round(stalled)}")

    private fun round(v: Double) = kotlin.math.round(v * 10) / 10

    private companion object {
        const val FRAME = 1000.0 / 60
        const val LATE = 25.0
        const val CALM_FRAMES = 15
        const val TIMEOUT = 60_000.0
    }
}
