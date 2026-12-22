package com.szdict.app.feature.entry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import engineering.carr.hanzianimator.data.StrokeOrderProvider
import engineering.carr.hanzianimator.data.androidBundledDataSource

private val lock = Any()
private var shared: StrokeOrderProvider? = null

@Composable
internal actual fun rememberStrokeProvider(): StrokeOrderProvider {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        synchronized(lock) {
            shared ?: packedStrokes(androidBundledDataSource(context.assets)).also { shared = it }
        }
    }
}
