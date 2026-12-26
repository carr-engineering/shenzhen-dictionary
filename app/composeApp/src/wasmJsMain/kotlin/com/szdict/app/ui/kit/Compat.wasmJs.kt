package com.szdict.app.ui.kit

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogProperties

@Composable
actual fun imeVisible(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0

@Composable
actual fun startBarPadding(width: Dp): PaddingValues = safeStartBarPadding()

@Composable
internal actual fun ClearNavigationBar() = Unit

internal actual fun fadingDialog(strength: Float): DialogProperties? = null
