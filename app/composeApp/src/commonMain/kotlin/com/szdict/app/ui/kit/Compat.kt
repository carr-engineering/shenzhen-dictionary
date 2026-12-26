package com.szdict.app.ui.kit

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.core.api.InputMethod
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.StateFlow

@Composable
fun <T> StateFlow<T>.collectAsStateCompat(): State<T> = collectAsState()

/** The app session, provided by the shell to every feature. */
val LocalSession = compositionLocalOf<AppSession> { error("AppSession not provided") }

/**
 * Extra bottom inset every scrolling surface must add to its content padding: the visible height of
 * the word sheet or handwriting sheet (TXT-044, HW-021). Zero when neither is visible.
 */
val LocalSheetInset = compositionLocalOf { 0.dp }

@Composable
fun sheetInset(): Dp = LocalSheetInset.current

/**
 * Wraps a text field so no platform IME session starts — and so no soft keyboard shows — while
 * handwriting is the current input method (HW-004, HW-021). The field keeps focus, caret and
 * selection. The method is read from the live setting when a session is requested, not from the
 * last composition: the input-method button switches the method and focuses the field in the same
 * frame, and a session started in between would bring the keyboard up next to the handwriting
 * sheet. A new interceptor per method restarts a running session when the method changes.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun InputMethodGate(content: @Composable () -> Unit) {
    val session = LocalSession.current
    val settings by session.settings.collectAsState()
    val interceptor = remember(session, settings.inputMethod) {
        PlatformTextInputInterceptor { request, next ->
            if (session.settings.value.inputMethod == InputMethod.HANDWRITING) awaitCancellation() else next.startInputMethod(request)
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}

/** Whether the soft keyboard is showing (the bottom bar hides under it). */
@Composable
expect fun imeVisible(): Boolean

/** Inside a sheet or dialog with a window of its own: no bar of the system's over what scrolls behind its navigation buttons. */
@Composable
internal expect fun ClearNavigationBar()

/** A dialog that only fades, now at [strength]; null where the system's own way of opening and closing one is used. */
internal expect fun fadingDialog(strength: Float): DialogProperties?

/**
 * Room for a bar of the given width down the window's start edge (the navigation rail): its start, top and
 * bottom padding, the bar's background still reaching the edge.
 *
 * A camera cutout in a corner of that edge moves the bar's items along the edge, past the cutout, instead of
 * the whole bar off the edge: the iPhone Duo's folded display has its camera in the top-left corner in
 * landscape. Only a cutout in the middle of the edge, which the items cannot clear, takes the whole edge, as
 * the safe area does.
 */
@Composable
expect fun startBarPadding(width: Dp): PaddingValues

/** The whole start edge's safe area, and the top and bottom ones: where the platform cannot say better. */
@Composable
internal fun safeStartBarPadding(): PaddingValues {
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    return PaddingValues(start = safe.calculateStartPadding(direction), top = safe.calculateTopPadding(), bottom = safe.calculateBottomPadding())
}
