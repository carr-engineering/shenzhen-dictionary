package com.szdict.app.feature.entry

import androidx.compose.runtime.Composable
import engineering.carr.hanzianimator.data.StrokeOrderProvider
import engineering.carr.hanzianimator.data.browserBundledDataSource

// `strokes/strokes.hzp` is fetched once, with the first character drawn.
private val shared: StrokeOrderProvider by lazy { packedStrokes(browserBundledDataSource()) }

@Composable
internal actual fun rememberStrokeProvider(): StrokeOrderProvider = shared
