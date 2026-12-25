package com.szdict.app.feature.entry

import androidx.compose.runtime.Composable
import com.szdict.app.platform.IosBundle
import engineering.carr.strokes.data.StrokeOrderProvider
import engineering.carr.strokes.data.iosBundledDataSource

private val shared: StrokeOrderProvider by lazy {
    packedStrokes(iosBundledDataSource(basePath = IosBundle.ASSETS + "/strokes"))
}

@Composable
internal actual fun rememberStrokeProvider(): StrokeOrderProvider = shared
