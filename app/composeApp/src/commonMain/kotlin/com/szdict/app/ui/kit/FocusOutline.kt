package com.szdict.app.ui.kit

import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.szdict.app.ui.theme.LocalDictionaryPalette

private val FocusKeys = setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)

/**
 * Draws one accent outline around whatever holds the keyboard focus inside (GLB-087). It shows only
 * while the person moves with the keyboard, like `:focus-visible`: a click also moves the focus,
 * and must not leave an outline behind.
 */
@Composable
internal fun Modifier.focusOutline(): Modifier {
    val color = LocalDictionaryPalette.current.accent
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    var visible by remember { mutableStateOf(false) }
    // Not state: only read by the callbacks below.
    val last = remember { object { var focused: LayoutCoordinates? = null; var arrow = false } }
    return onGloballyPositioned { root = it }
        .onFocusedBoundsChanged { focused ->
            // Arrow keys also move a caret; they count only once they have moved the focus.
            if (last.arrow && focused !== last.focused) visible = true
            last.focused = focused
            bounds = root?.takeIf { it.isAttached }?.let { r -> focused?.takeIf { it.isAttached }?.let { r.localBoundingBoxOf(it) } }
        }
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown) {
                if (event.key == Key.Tab) visible = true
                last.arrow = event.key in FocusKeys
            }
            false
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).type != PointerEventType.Press) continue
                    visible = false
                    last.arrow = false
                }
            }
        }
        .drawWithContent {
            drawContent()
            // The parking place of the focus after a search (GLB-059) is 1 dp: nothing to outline.
            val box = bounds?.takeIf { visible && it.width > 4.dp.toPx() && it.height > 4.dp.toPx() } ?: return@drawWithContent
            val edge = 1.dp.toPx()
            val shown = box.inflate(2.dp.toPx()).intersect(Rect(edge, edge, size.width - edge, size.height - edge))
            if (!shown.isEmpty) drawRoundRect(color, shown.topLeft, shown.size, CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()))
        }
}
