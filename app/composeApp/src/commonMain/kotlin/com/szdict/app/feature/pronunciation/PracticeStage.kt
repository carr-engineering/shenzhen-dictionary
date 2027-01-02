package com.szdict.app.feature.pronunciation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What practice fills the whole window with, where the window is too low for its pages: on a phone held sideways (VOICE-122). */
internal class PracticeStage {
    /** The window is low and wide. */
    var wanted by mutableStateOf(false)
    private var owner: Any? = null
    var shown by mutableStateOf<(@Composable () -> Unit)?>(null)
        private set

    fun show(by: Any, content: @Composable () -> Unit) { owner = by; if (shown !== content) shown = content }
    fun hide(by: Any) { if (owner === by) { owner = null; shown = null } }
}

internal val LocalPracticeStage = staticCompositionLocalOf<PracticeStage?> { null }

internal fun needsPracticeStage(width: Dp, height: Dp): Boolean = height < 480.dp && width >= 560.dp && width > height

/** Shows [content] over the whole window while this is composed. */
@Composable
internal fun OnPracticeStage(content: @Composable () -> Unit) {
    val stage = LocalPracticeStage.current ?: return
    val key = remember { Any() }
    SideEffect { stage.show(key, content) }
    DisposableEffect(stage) { onDispose { stage.hide(key) } }
}
