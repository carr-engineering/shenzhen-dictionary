package com.szdict.app.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Whether the page is still there for screen readers after a popup closes. Compose for Web
 * (1.11.1) shows them only the layer opened last and never goes back to the page beneath it, so
 * there tooltips are drawn inside the page.
 */
internal expect val popupsKeepThePage: Boolean

/**
 * The standard Material 3 plain tooltip around an icon-only control: shown on pointer hover, on
 * keyboard focus and on long-press. [label] is the control's content description (the same
 * translated string); the tooltip adds no semantics of its own beyond the long-click action
 * TooltipBox contributes, so the control keeps announcing its description once. [modifier] is
 * applied to the wrapper (use it for layout placement such as `align` / `weight`); the wrapper takes
 * the content's size.
 *
 * Under a [LocalTooltipHost] the tooltip is drawn by [TooltipOverlay] inside the page instead of in
 * a popup ([popupsKeepThePage]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WithTooltip(label: String, modifier: Modifier = Modifier, longPress: Boolean = false, content: @Composable () -> Unit) {
    val host = LocalTooltipHost.current
    if (host != null) {
        Box(modifier.showsTooltip(host, label)) { content() }
        return
    }
    // TooltipBox applies its own modifier to an inner anchor, where parent-scoped modifiers such as
    // `align` / `weight` have no effect: the outer Box carries them to the parent layout instead.
    val sized = keepTextSize { Text(label) }
    Box(modifier) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { PlainTooltip { sized() } },
            state = rememberTooltipState(),
            // A control that does something else on a long press shows no label then.
            enableUserInput = !longPress,
            content = content,
        )
    }
}

/** The one tooltip on screen: its owner, text and the bounds of its control in the root. */
internal class TooltipHostState {
    var owner by mutableStateOf<Any?>(null)
        private set
    var label by mutableStateOf("")
        private set
    var anchor by mutableStateOf(Rect.Zero)

    fun show(target: Any, text: String, bounds: Rect) {
        owner = target
        label = text
        anchor = bounds
    }

    fun hide(target: Any) {
        if (owner === target) owner = null
    }
}

/** Set where tooltips are drawn inside the page; null where they are popups. */
internal val LocalTooltipHost = staticCompositionLocalOf<TooltipHostState?> { null }

private class TooltipTarget {
    var bounds = Rect.Zero
    var pressed = false
}

@Composable
private fun Modifier.showsTooltip(host: TooltipHostState, label: String): Modifier {
    val target = remember { TooltipTarget() }
    var held by remember { mutableStateOf(false) }
    DisposableEffect(host, target) { onDispose { host.hide(target) } }
    LaunchedEffect(label) { if (host.owner === target) host.show(target, label, target.bounds) }
    // After a long press the label stays long enough to be read.
    LaunchedEffect(held) {
        if (!held) return@LaunchedEffect
        delay(1_500)
        host.hide(target)
        held = false
    }
    return onGloballyPositioned {
        target.bounds = it.boundsInRoot()
        if (host.owner === target) host.anchor = target.bounds
    }
        .onFocusChanged {
            // A click focuses the control too; the pointer already says what it is on.
            if (!it.hasFocus) host.hide(target) else if (!target.pressed) host.show(target, label, target.bounds)
        }
        .pointerInput(host, target, label) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val mouse = event.changes.any { it.type == PointerType.Mouse }
                    when (event.type) {
                        PointerEventType.Enter -> if (mouse) host.show(target, label, target.bounds)
                        PointerEventType.Exit -> { target.pressed = false; if (mouse) host.hide(target) }
                        PointerEventType.Press -> { target.pressed = true; host.hide(target) }
                        PointerEventType.Release -> target.pressed = false
                    }
                }
            }
        }
        .pointerInput(host, target, label) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.type != PointerType.Touch) return@awaitEachGesture
                try {
                    withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(PointerEventPass.Initial) }
                } catch (_: PointerEventTimeoutCancellationException) {
                    host.show(target, label, target.bounds)
                    // The finger lifting must not also press the control.
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    held = true
                }
            }
        }
}

/** Draws the tooltip of [host] above its control, or below it at the top of the window. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TooltipOverlay(host: TooltipHostState, modifier: Modifier) {
    if (host.owner == null) return
    Box(modifier.hiddenFromAccessibility()) {
        Text(
            host.label,
            color = TooltipDefaults.plainTooltipContentColor,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val margin = 4.dp.roundToPx()
                        val anchor = host.anchor
                        val x = (anchor.center.x - placeable.width / 2f).roundToInt()
                            .coerceIn(margin, (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin))
                        val above = anchor.top.roundToInt() - placeable.height - margin
                        placeable.place(x, if (above >= margin) above else anchor.bottom.roundToInt() + margin)
                    }
                }
                .widthIn(max = 200.dp)
                .background(TooltipDefaults.plainTooltipContainerColor, TooltipDefaults.plainTooltipContainerShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
