package com.szdict.app.feature.handwriting

import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.kit.InputMethodIcon
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.scrollUnderControls
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.ocr.ModelDownload
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.recognition.InkPoint

/**
 * The handwriting sheet (HW-010…HW-016): candidate row with the close button, the writing pad, and
 * `Undo stroke` / `Clear` / `Delete`. Non-modal, no drag handle. The signature is the contract with
 * the app shell, which shows it while `session.handwritingVisible` and pads content by the height
 * reported through [onVisibleHeight] (HW-021). In a [portrait] window the pad is taller.
 */
@Composable
fun HandwritingSheet(session: AppSession, portrait: Boolean, onVisibleHeight: (Dp) -> Unit, modifier: Modifier = Modifier) {
    val state = remember(session) { HandwritingState.of(session) }
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val density = LocalDensity.current
    val systemInsets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    // HW-021: the soft keyboard is never shown together with the sheet, even one left over from before.
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(keyboard) { keyboard?.hide() }
    LaunchedEffect(state) { state.prepare() }
    val candidates = state.candidates
    val download = state.modelDownload
    val message = when {
        download is ModelDownload.InProgress && candidates.isEmpty() ->
            download.fraction?.let { strings.text("Downloading handwriting… {0}%", (it.coerceIn(0f, 1f) * 100).toInt()) }
                ?: strings.text("Loading handwriting…")
        state.failed || (download is ModelDownload.Failed && candidates.isEmpty()) ->
            strings.text("Handwriting is unavailable.")
        candidates.isEmpty() && !state.isEmpty && !state.busy -> strings.text("No matching character")
        // Before the first stroke the place of the choices says what will be there (in the sideways sheet, which has room for it).
        candidates.isEmpty() && state.isEmpty && !portrait -> strings.text("Character suggestions appear here as you write")
        else -> null
    }

    Surface(
        modifier = modifier
            .widthIn(max = if (portrait) 720.dp else LandscapeSheetWidth)   // upright: the cap of the word sheet (GLB-067)
            .fillMaxWidth()
            .onSizeChanged { onVisibleHeight(with(density) { it.height.toDp() }) },
        color = palette.panel,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        border = BorderStroke(1.dp, palette.border),
        shadowElevation = 6.dp,
    ) {
        if (!portrait) LandscapeSheet(session, state, candidates, message, Modifier.windowInsetsPadding(systemInsets))
        else Column(Modifier.windowInsetsPadding(systemInsets)) {
            Box(Modifier.fillMaxWidth().height(56.dp.growingWithText(28.dp)), contentAlignment = Alignment.CenterStart) {
                val edge = 56.dp
                if (message != null) {
                    Text(message, modifier = Modifier.padding(horizontal = edge), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                } else {
                    // Reset to the first choice when the recogniser produces a new list.
                    key(candidates) {
                        LazyRow(
                            modifier = Modifier.fillMaxSize().scrollUnderControls(edge, edge),
                            state = rememberLazyListState(),
                            contentPadding = PaddingValues(horizontal = edge),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            itemsIndexed(candidates) { index, candidate -> CandidateChip(state, candidate, index, candidates.size, Modifier.widthIn(min = 42.dp)) }
                        }
                    }
                }
                Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                    val label = strings.text("Switch to keyboard")
                    WithTooltip(label) {
                        IconButton(onClick = session::switchHandwritingToKeyboard) {
                            InputMethodIcon(keyboard = true, label = label, tint = palette.muted)
                        }
                    }
                }
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) {
                    WithTooltip(strings.text("Close handwriting")) {
                        IconButton(onClick = { session.handwritingVisible = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = strings.text("Close handwriting"), tint = palette.muted)
                        }
                    }
                }
            }
            if (state.busy || state.modelDownload is ModelDownload.InProgress) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = Color.Transparent)
            else Spacer(Modifier.height(4.dp))

            // Give the pad the remaining height after the candidate and editing controls are measured.
            WritingPad(state, portrait, Modifier.weight(1f, fill = false).padding(horizontal = 12.dp).fillMaxWidth())

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row {
                    PadAction(Icons.AutoMirrored.Rounded.Undo, strings.text("Undo"), strings.text("Undo stroke"), enabled = state.strokes.isNotEmpty(), onClick = state::undo)
                    PadAction(Icons.Rounded.DeleteSweep, strings.text("Clear"), strings.text("Clear writing"), enabled = !state.isEmpty, onClick = state::clear)
                }
                PadAction(Icons.AutoMirrored.Rounded.Backspace, strings.text("Delete"), strings.text("Delete"), enabled = session.handwritingSink != null, onClick = state::delete)
            }
        }
    }
}

@Composable
private fun PadAction(icon: ImageVector, text: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = palette.accent, disabledContentColor = palette.muted.copy(alpha = 0.45f)),
        contentPadding = PaddingValues(horizontal = 12.dp),
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** The framed pad (HW-011, HW-012): finger, stylus and mouse ink in `fg`, with a faint centre guide. */
@Composable
internal fun WritingPad(state: HandwritingState, portrait: Boolean, modifier: Modifier = Modifier, fill: Boolean = false) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val label = strings.text("Handwriting area")
    val shape = RoundedCornerShape(12.dp)
    BoxWithConstraints(modifier) {
        // Prefer a roomy pad, nearly square on an upright phone, bounded by the space the sheet can give it.
        val height = if (portrait) (maxWidth * 0.9f).coerceIn(150.dp, 380.dp) else (maxWidth * 0.62f).coerceIn(150.dp, 250.dp)
        Box(
            (if (fill) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(height))
                .clip(shape)
                .background(palette.bg)
                .border(1.dp, palette.border, shape)
                .semantics { contentDescription = label }
                .onSizeChanged { state.setArea(it.width.toFloat(), it.height.toFloat()) }
                .pointerInput(state) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        state.beginStroke(down.position.x, down.position.y, down.uptimeMillis)
                        var finished = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) break
                            // Intermediate samples keep fast strokes smooth.
                            for (h in change.historical) state.extendStroke(h.position.x, h.position.y, h.uptimeMillis)
                            state.extendStroke(change.position.x, change.position.y, change.uptimeMillis)
                            change.consume()
                            if (!change.pressed) {
                                finished = true
                                break
                            }
                        }
                        if (finished) state.endStroke() else state.cancelStroke()
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // Faint centre guide.
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))
                val guide = palette.border
                drawLine(guide, Offset(size.width / 2f, 10.dp.toPx()), Offset(size.width / 2f, size.height - 10.dp.toPx()), 1.dp.toPx(), pathEffect = dash)
                drawLine(guide, Offset(10.dp.toPx(), size.height / 2f), Offset(size.width - 10.dp.toPx(), size.height / 2f), 1.dp.toPx(), pathEffect = dash)
                val width = 4.5.dp.toPx()
                for (stroke in state.strokes) drawInk(stroke.points, palette.fg, width)
                if (state.live.isNotEmpty()) drawInk(state.live, palette.fg, width)
            }
        }
    }
}

/** One stroke as a smooth curve through the midpoints of consecutive samples. */
private fun DrawScope.drawInk(points: List<InkPoint>, color: Color, width: Float) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        drawCircle(color, width / 2f, Offset(points[0].x, points[0].y))
        return
    }
    val path = Path()
    path.moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        val previous = points[i - 1]
        val current = points[i]
        path.quadraticTo(previous.x, previous.y, (previous.x + current.x) / 2f, (previous.y + current.y) / 2f)
    }
    path.lineTo(points.last().x, points.last().y)
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** One candidate character; the first is the choice taken if the pad is left alone. */
@Composable
private fun CandidateChip(state: HandwritingState, candidate: String, index: Int, total: Int, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val first = index == 0
    val label = candidate + ", " + strings.text("Candidate {0} of {1}", index + 1, total)
    Surface(
        onClick = { state.commit(candidate) },
        shape = RoundedCornerShape(10.dp),
        color = if (first) palette.accent else palette.bgSoft,
        contentColor = if (first) palette.onAccent else palette.fg,
        border = if (first) null else BorderStroke(1.dp, palette.border),
        modifier = modifier.height(42.dp.growingWithText(28.dp)).semantics { contentDescription = label },
    ) {
        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                candidate,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}

private val RailButton = 48.dp

/** How wide the sheet is on a phone held sideways: the pad is the height of it, so the sheet needs no more. */
private val LandscapeSheetWidth = 480.dp

/**
 * The sheet on a phone held sideways, where height is short: the buttons stand in a rail at its side, the pad takes all the
 * height, and the candidates are a scrolling grid beside it, so that nothing shares the height of the pad.
 */
@Composable
private fun LandscapeSheet(session: AppSession, state: HandwritingState, candidates: List<String>, message: String?, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    BoxWithConstraints(modifier) {
        Box(Modifier.fillMaxWidth().height(maxHeight)) {
            Row(Modifier.fillMaxSize().padding(vertical = 8.dp)) {
                // Close at the top and the three editing buttons at the bottom, each 48 dp, in a sheet some 240 dp high.
                Column(Modifier.width(48.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    RailAction(Icons.Rounded.Close, strings.text("Close handwriting"), true, palette.muted) { session.handwritingVisible = false }
                    Spacer(Modifier.weight(1f))
                    RailAction(Icons.AutoMirrored.Rounded.Undo, strings.text("Undo stroke"), state.strokes.isNotEmpty(), palette.accent, state::undo)
                    RailAction(Icons.Rounded.DeleteSweep, strings.text("Clear writing"), !state.isEmpty, palette.accent, state::clear)
                    RailAction(Icons.AutoMirrored.Rounded.Backspace, strings.text("Delete"), session.handwritingSink != null, palette.accent, state::delete)
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(palette.border))
                WritingPad(state, false, Modifier.padding(horizontal = 12.dp).fillMaxHeight().aspectRatio(1f), fill = true)
                Box(Modifier.weight(1f).fillMaxHeight().padding(end = 10.dp)) {
                    if (message != null) {
                        Text(message, Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    } else key(candidates) {
                        LazyVerticalGrid(
                            GridCells.Fixed(3), Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            gridItemsIndexed(candidates) { index, candidate -> CandidateChip(state, candidate, index, candidates.size, Modifier.fillMaxWidth()) }
                        }
                    }
                }
            }
            if (state.busy || state.modelDownload is ModelDownload.InProgress) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = Color.Transparent)
        }
    }
}

@Composable
private fun RailAction(icon: ImageVector, description: String, enabled: Boolean, tint: Color, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    WithTooltip(description) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(RailButton).semantics { contentDescription = description }) {
            Icon(icon, contentDescription = null, tint = if (enabled) tint else palette.muted.copy(alpha = 0.45f))
        }
    }
}
