package com.szdict.app.benchmark

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import com.szdict.app.AppSession
import com.szdict.app.feature.voice.VoiceServices

// The app as it is released: every hook of the speed benchmark (PERF-110) is empty. Builds with
// `-Pbenchmark=true` compile ../on instead.

@Composable internal fun BenchmarkDriver(session: AppSession) = Unit
@Composable internal fun ProbeScroll(name: String, state: ScrollableState) = Unit
@Composable internal fun ProbeReady(name: String, ready: Boolean) = Unit
@Composable internal fun ProbeAction(name: String, action: (Int) -> Unit) = Unit
internal fun benchmarkVoice(): VoiceServices? = null
