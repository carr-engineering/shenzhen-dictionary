package com.szdict.app.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import com.szdict.core.api.AnalysedPassage
import kotlin.math.roundToInt

/** A stretch of a text that opens something, and what assistive technology calls it (GLB-084). */
internal data class TextTarget(val start: Int, val end: Int, val label: String)

/** Whether a screen reader can offer the custom actions of a node: Compose for Web passes none on. */
internal expect val customActionsReachUsers: Boolean

/**
 * The targets of [passage]: one per matched word, one per English word, and one per covered
 * character outside both. A word's sheet steps to its other characters. The reading is part of the
 * label only [withReadings] (GLB-122); [unsure] adds to it that the sentence leaves the reading open (TXT-036).
 */
internal fun passageTargets(passage: AnalysedPassage, withReadings: Boolean, unsure: (String) -> String = { it }): List<TextTarget> {
    val text = passage.text
    val out = ArrayList<TextTarget>()
    for (s in passage.segments) {
        if (!s.matched || s.length <= 0 || s.end > text.length) continue
        val word = text.substring(s.start, s.end)
        out += TextTarget(s.start, s.end, if (withReadings && !s.reading.isEmpty) "$word, ${s.reading.display}".let { if (s.unsure) unsure(it) else it } else word)
    }
    val words = out.toList()
    fun taken(offset: Int): Boolean {
        val i = words.binarySearch { it.start.compareTo(offset) }
        val at = if (i >= 0) i else -i - 2
        return at >= 0 && offset < words[at].end
    }
    for (offset in passage.coveredOffsets) {
        if (offset !in text.indices || taken(offset)) continue
        val end = (passage.englishWordAt(offset)?.end ?: (offset + codePointLength(text, offset))).coerceAtMost(text.length)
        out += TextTarget(offset, end, text.substring(offset, end))
    }
    return out.apply { sortBy { it.start } }
}

/** The cell of a range on the line where it starts. */
internal fun TextLayoutResult.firstLineBox(start: Int, end: Int): Rect {
    val line = getLineForOffset(start)
    var box = getBoundingBox(start)
    for (i in start + 1 until end.coerceAtMost(layoutInput.text.length)) {
        if (getLineForOffset(i) != line) break
        val next = getBoundingBox(i)
        box = Rect(minOf(box.left, next.left), minOf(box.top, next.top), maxOf(box.right, next.right), maxOf(box.bottom, next.bottom))
    }
    return box
}

/** A long text has nodes only for the lines near the visible part, as a lazy list has. */
private const val MAX_TARGETS = 150
private const val LINES_PER_CHUNK = 10

/**
 * The [targets] of a text as nodes for assistive technology, laid over the [layout] they belong to.
 * They take no pointer input: taps, hover and selection stay with the text below.
 */
@Composable
internal fun TextTargets(
    layout: TextLayoutResult?,
    targets: List<TextTarget>,
    modifier: Modifier,
    selected: Int? = null,
    onTarget: (TextTarget) -> Unit,
) {
    if (layout == null || targets.isEmpty() || targets.last().end > layout.layoutInput.text.length) return
    val current by rememberUpdatedState(onTarget)
    val windowed = targets.size > MAX_TARGETS
    var chunks by remember { mutableStateOf(0..2) }
    val shown = remember(layout, targets, windowed, chunks) {
        if (!windowed) targets else targets.filter { layout.getLineForOffset(it.start) / LINES_PER_CHUNK in chunks }
    }
    val boxes = remember(layout, shown) { shown.map { layout.firstLineBox(it.start, it.end) } }
    val tracked = if (!windowed) modifier else modifier.onGloballyPositioned { coordinates ->
        val visible = coordinates.boundsInWindow()
        val top = coordinates.positionInWindow().y
        fun chunkAt(y: Float) = layout.getLineForVerticalPosition(y - top) / LINES_PER_CHUNK
        chunks = chunkAt(visible.top) - 1..chunkAt(visible.bottom) + 1
    }
    Layout(
        content = {
            for (target in shown) key(target.start) {
                // Merging keeps each target a node of its own inside a clickable card.
                Box(Modifier.semantics(mergeDescendants = true) {
                    contentDescription = target.label
                    role = Role.Button
                    if (selected != null) this.selected = selected in target.start until target.end
                    onClick { current(target); true }
                })
            }
        },
        modifier = tracked,
    ) { measurables, constraints ->
        val placeables = measurables.mapIndexed { i, m ->
            m.measure(Constraints.fixed(boxes[i].width.roundToInt().coerceAtLeast(1), boxes[i].height.roundToInt().coerceAtLeast(1)))
        }
        layout(constraints.minWidth, constraints.minHeight) {
            placeables.forEachIndexed { i, p -> p.place(boxes[i].left.roundToInt(), boxes[i].top.roundToInt()) }
        }
    }
}

/**
 * Text whose words are links ([LinkAnnotation.Clickable]). Compose's own link nodes have no name, so
 * the text is one plain node and each link a named button over it. [description] replaces the spoken text where the text holds slots for drawn labels.
 *
 * [minor] links (every English word of a definition) become actions of the text instead of one more
 * stop each, wherever the platform offers such actions.
 */
@Composable
internal fun LinkedText(
    text: AnnotatedString,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
    description: String? = null,
    inlineContent: Map<String, InlineTextContent> = emptyMap(),
    label: (start: Int, end: Int) -> String = { start, end -> text.text.substring(start, end) },
    minor: (LinkAnnotation.Clickable) -> Boolean = { false },
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val links = remember(text) {
        text.getLinkAnnotations(0, text.length).mapNotNull { r -> (r.item as? LinkAnnotation.Clickable)?.let { AnnotatedString.Range(it, r.start, r.end) } }
            .sortedBy { it.start }
    }
    val (actions, stops) = remember(links) { links.partition { customActionsReachUsers && minor(it.item) } }
    val targets = stops.map { TextTarget(it.start, it.end, label(it.start, it.end)) }
    fun open(link: LinkAnnotation.Clickable) { link.linkInteractionListener?.onClick(link) }
    val spoken = if (links.isEmpty()) {
        if (description == null) Modifier else Modifier.semantics { contentDescription = description }
    } else Modifier.clearAndSetSemantics {
        if (description != null) contentDescription = description else this.text = AnnotatedString(text.text)
        if (actions.isNotEmpty()) customActions = actions.map { a -> CustomAccessibilityAction(label(a.start, a.end)) { open(a.item); true } }
    }
    Box(modifier, propagateMinConstraints = true) {
        Text(
            text, spoken.then(textModifier), style = style, color = color, inlineContent = inlineContent,
            onTextLayout = { layout = it; onTextLayout(it) },
        )
        TextTargets(layout?.takeIf { it.layoutInput.text.length == text.length }, targets, Modifier.matchParentSize()) { target ->
            stops.firstOrNull { it.start == target.start }?.let { open(it.item) }
        }
    }
}
