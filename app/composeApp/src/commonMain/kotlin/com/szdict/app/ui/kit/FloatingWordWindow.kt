package com.szdict.app.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.i18n.appStrings
import com.szdict.core.api.WordWindowPlace
import kotlin.math.roundToInt

/** One non-modal window per open lookup. The request changes independently of the window position. */
@Composable
internal fun FloatingWordWindow(
    session: AppSession,
    request: WordSheetRequest,
    handoff: WordHoverPresentation?,
    press: Offset?,
    onBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val margin = with(density) { 12.dp.toPx() }
        val gap = with(density) { 16.dp.toPx() }
        val top = with(density) { (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp).toPx() }
        val width = minOf(460.dp, (maxWidth - 24.dp).coerceAtLeast(0.dp))
        val widthPx = with(density) { width.toPx() }
        val maxX = (constraints.maxWidth - widthPx - margin).coerceAtLeast(margin)
        val maxY = (constraints.maxHeight - with(density) { 180.dp.toPx() } - margin).coerceAtLeast(top)
        // ENT-150: until the person moves it, the window opens beside the tapped word; after that it
        // opens where they last left it, kept as a distance from the nearer side and end, so one
        // remembered place fits every window size and orientation.
        val automatic = remember {
            val x = if ((press?.x ?: 0f) < constraints.maxWidth / 2f) maxX else margin
            val y = if (press != null && press.x in x..(x + widthPx) && press.y + gap <= maxY) press.y + gap else top
            Offset(x, y)
        }
        var place by remember { mutableStateOf(session.settings.value.wordWindowPlace) }
        val placed = place?.let { p ->
            val dx = with(density) { p.x.dp.toPx() }
            val dy = with(density) { p.y.dp.toPx() }
            Offset(
                (if (p.fromRight) maxX - dx else margin + dx).coerceIn(margin, maxX),
                (if (p.fromBottom) maxY - dy else top + dy).coerceIn(top, maxY),
            )
        } ?: Offset(automatic.x.coerceIn(margin, maxX), automatic.y.coerceIn(top, maxY))
        fun placeAt(at: Offset): WordWindowPlace {
            val x = at.x.coerceIn(margin, maxX)
            val y = at.y.coerceIn(top, maxY)
            val fromRight = maxX - x < x - margin
            val fromBottom = maxY - y < y - top
            return with(density) {
                WordWindowPlace(
                    fromRight = fromRight,
                    x = (if (fromRight) maxX - x else x - margin).toDp().value,
                    fromBottom = fromBottom,
                    y = (if (fromBottom) maxY - y else y - top).toDp().value,
                )
            }
        }
        fun keep(p: WordWindowPlace?) {
            if (p != null) session.updateSettings { it.copy(wordWindowPlace = p) }
        }
        val currentPlaced by rememberUpdatedState(placed)
        fun move(by: Offset) {
            place = placeAt(placed + by)
            keep(place)
        }
        val height = with(density) { (constraints.maxHeight - placed.y - margin).coerceAtLeast(0f).toDp() }
        val motion = remember { Animatable(if (handoff == null) 1f else 0f) }
        val reduceMotion = LocalReduceMotion.current
        var size by remember { mutableStateOf(IntSize.Zero) }
        SideEffect {
            if (size != IntSize.Zero) onBounds(Rect(placed, Size(size.width.toFloat(), size.height.toFloat())))
        }
        LaunchedEffect(size != IntSize.Zero) {
            if (size != IntSize.Zero && motion.value < 1f) motion.moveTo(1f, reduceMotion, tween(250))
        }
        val movement = appStrings().text("Drag to move, or use the arrow keys")
        val keyboardStep = with(density) { 16.dp.toPx() }
        val title = Modifier
            .heightIn(min = 48.dp)
            .semantics { stateDescription = movement }
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val shift = when (event.key) {
                    Key.DirectionLeft -> Offset(-keyboardStep, 0f)
                    Key.DirectionRight -> Offset(keyboardStep, 0f)
                    Key.DirectionUp -> Offset(0f, -keyboardStep)
                    Key.DirectionDown -> Offset(0f, keyboardStep)
                    else -> return@onKeyEvent false
                }
                move(shift)
                true
            }
            .focusable()
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(maxX, maxY, top) {
                var at = Offset.Zero
                detectDragGestures(
                    onDragStart = { at = currentPlaced },
                    onDragEnd = { keep(place) },
                    onDragCancel = { keep(place) },
                ) { change, delta ->
                    change.consume()
                    at = Offset((at.x + delta.x).coerceIn(margin, maxX), (at.y + delta.y).coerceIn(top, maxY))
                    val p = placeAt(at)
                    place = p
                    // Kept while dragging, not only at the end: a drag released outside the page (a long
                    // drag on a wide screen) never reports its end, and the window must still come
                    // back where it was left. The write to storage waits for the drag to settle.
                    session.updateSettings(debounceMs = 300) { it.copy(wordWindowPlace = p) }
                }
            }
        WordSheet(
            session = session,
            request = request,
            maxHeight = minOf(560.dp, height),
            onVisibleHeight = {},
            floatingTitle = title,
            initialChoices = handoff?.choices,
            modifier = Modifier
                .absoluteOffset { IntOffset(placed.x.roundToInt(), placed.y.roundToInt()) }
                .width(width)
                .onSizeChanged { size = it }
                .graphicsLayer {
                    if (handoff != null && size != IntSize.Zero) {
                        val progress = motion.value
                        transformOrigin = TransformOrigin(0f, 0f)
                        translationX = (handoff.bounds.left - placed.x) * (1f - progress)
                        translationY = (handoff.bounds.top - placed.y) * (1f - progress)
                        scaleX = lerp(handoff.bounds.width / size.width, 1f, progress)
                        scaleY = lerp(handoff.bounds.height / size.height, 1f, progress)
                    }
                },
        )
    }
}
