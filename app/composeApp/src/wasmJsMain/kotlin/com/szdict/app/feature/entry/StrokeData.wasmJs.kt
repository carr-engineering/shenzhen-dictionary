package com.szdict.app.feature.entry

import androidx.compose.runtime.Composable
import engineering.carr.strokes.data.StrokeOrderProvider
import engineering.carr.strokes.data.browserBundledDataSource

// `strokes/strokes.hzp` is fetched once, with the first character drawn.
private val shared: StrokeOrderProvider by lazy { packedStrokes(browserBundledDataSource()) }

@Composable
internal actual fun rememberStrokeProvider(): StrokeOrderProvider = shared
