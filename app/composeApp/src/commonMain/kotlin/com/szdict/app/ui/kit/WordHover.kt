package com.szdict.app.ui.kit

import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.szdict.app.feature.conversion.inUserScript
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.SpanCandidates
import com.szdict.core.api.SpanKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal data class WordLookup(val passage: AnalysedPassage, val offset: Int)

/** What the pointer is on: the [cell] of the character and the [word] around it on that line, which the preview hangs from. */
internal data class WordHoverHit(val lookup: WordLookup, val cell: Rect, val word: Rect)

/** The word holding [offset], or the character alone where no word covers it. */
internal fun wordRangeAt(passage: AnalysedPassage, offset: Int): IntRange {
    passage.englishWordAt(offset)?.let { return it.start until it.end }
    passage.segmentAt(offset)?.takeIf { it.matched && it.length > 0 && it.end <= passage.text.length }?.let { return it.start until it.end }
    return offset until (offset + codePointLength(passage.text, offset))
}

/** The hover target of [passage], laid out as [layout], at [position]. */
internal fun wordHoverHit(layout: TextLayoutResult, passage: AnalysedPassage, position: Offset): WordHoverHit? {
    val offset = passageOffsetAt(layout, passage, position) ?: return null
    // Punctuation, digits and unknown Latin words have nothing to show.
    if (!passage.isCovered(offset) && !isHanziAt(passage.text, offset)) return null
    val range = wordRangeAt(passage, offset)
    val line = layout.getLineForOffset(offset)
    var word = layout.getBoundingBox(offset)
    for (i in range) if (layout.getLineForOffset(i) == line) word = word.union(layout.getBoundingBox(i))
    val end = passage.englishWordAt(offset)?.end ?: (offset + codePointLength(passage.text, offset))
    return WordHoverHit(WordLookup(passage, offset), layout.firstLineBox(offset, end), word)
}

private fun isHanziAt(text: String, i: Int): Boolean = text[i].isSurrogate() || isHanziCodePoint(text[i].code)

internal fun Rect.union(other: Rect) =
    Rect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

/**
 * Where the preview of [panel] size goes: under the word and level with its start, or over it when
 * only that has room, clear of the [pinned] word window. Never on the word itself, as long as the
 * panel fits one of the two sides.
 */
internal fun hoverPlacement(word: Rect, panel: IntSize, window: IntSize, margin: Int, gap: Int, pinned: Rect?): IntOffset {
    val maxX = (window.width - margin - panel.width).coerceAtLeast(margin)
    val maxY = (window.height - margin - panel.height).coerceAtLeast(margin)
    val start = word.left.roundToInt().coerceIn(margin, maxX)
    val below = word.bottom.roundToInt() + gap
    val above = word.top.roundToInt() - gap - panel.height
    val rows = buildList {
        if (below <= maxY) add(below)
        if (above >= margin) add(above)
        if (isEmpty()) add(if (window.height - word.bottom >= word.top) maxY else margin)
    }
    if (pinned != null) {
        val columns = listOf(start, pinned.left.roundToInt() - margin - panel.width, pinned.right.roundToInt() + margin)
        for (x in columns) for (y in rows) {
            if (x !in margin..maxX) continue
            if (!Rect(Offset(x.toFloat(), y.toFloat()), Size(panel.width.toFloat(), panel.height.toFloat())).overlaps(pinned)) return IntOffset(x, y)
        }
    }
    return IntOffset(start, rows.first())
}

/**
 * Everything the word choices at [offset] depend on (Dictionary.spansAt, TXT-020…025): the text
 * within [REACH] of the character, the segment holding it, and the analysis it came from. Two
 * passages that agree on these give the same choices, so a passage that only changed further away
 * needs no new lookup. Stepping is read from the passage itself.
 */
internal data class WordLookupKey(
    val offset: Int,
    val contextStart: Int,
    val context: String,
    val segment: PassageSegment?,
    val mode: DictMode,
    val segmentation: SegmentationMode,
    val generation: Long,
    val script: Script,
) {
    /** The same character at the same place in the same analysis. */
    fun sameCharacterAs(other: WordLookupKey): Boolean =
        offset == other.offset && mode == other.mode && generation == other.generation && script == other.script &&
            characterAt(offset) == other.characterAt(offset)

    private fun characterAt(at: Int): Int? {
        val i = at - contextStart
        if (i !in context.indices) return null
        val c = context[i]
        return if (c.isHighSurrogate() && i + 1 < context.length) (c.code shl 16) or context[i + 1].code else c.code
    }

    companion object {
        /** UTF-16 units on each side: two of the longest headwords (19 code points) as surrogate pairs, plus margin. */
        private const val REACH = 80

        fun of(passage: AnalysedPassage, offset: Int, mode: DictMode, script: Script): WordLookupKey {
            val start = (offset - REACH).coerceIn(0, passage.text.length)
            val end = (offset + REACH).coerceIn(start, passage.text.length)
            val segment = passage.segmentAt(offset)?.let { it.copy(start = it.start - start) }
            return WordLookupKey(
                offset, start, passage.text.substring(start, end), segment, mode,
                passage.segmentation, passage.generation, script,
            )
        }
    }
}

internal data class WordHoverPresentation(
    val visit: Int,
    val lookup: WordLookup,
    val script: Script,
    val choices: SpanCandidates,
    val bounds: Rect,
)

internal class WordHoverState {
    var lookup by mutableStateOf<WordLookup?>(null)
        private set
    /** The hovered word in the root; the pointer moving within the character changes nothing. */
    var word by mutableStateOf(Rect.Zero)
        private set
    var visit by mutableIntStateOf(0)
        private set
    private var presentation: WordHoverPresentation? = null
    private var owner: Any? = null

    /** The page moves by itself (a voice reads it): words that pass under a mouse that lies still show nothing (TXT-137). */
    var pageMoves = false
    private var pointer: Offset? = null
    private var pointerMoved = false

    /** Every mouse event of the window, before the text under it gets it; also those sent again because the page moved. */
    fun pointerAt(position: Offset) {
        pointerMoved = position != pointer
        pointer = position
    }

    /** Whether the word now under the mouse was pointed at, and did not just slide there. */
    val pointedAt: Boolean get() = pointerMoved || !pageMoves

    fun show(target: Any, at: WordLookup, bounds: Rect) {
        if (owner !== target || lookup != at) visit++
        owner = target
        lookup = at
        word = bounds
    }

    fun isShowing(target: Any): Boolean = owner === target

    fun clear(target: Any) {
        if (owner !== target) return
        owner = null
        lookup = null
    }

    fun clear() { owner?.let(::clear) }

    fun record(value: WordHoverPresentation) { presentation = value }

    fun handoff(request: WordSheetRequest, script: Script): WordHoverPresentation? = presentation?.takeIf {
        request.fixedCards == null && it.visit == visit && lookup == it.lookup &&
            it.lookup.passage === request.passage && it.lookup.offset == request.offset && it.script == script &&
            it.bounds.width > 0f && it.bounds.height > 0f
    }
}

internal val LocalWordHover = staticCompositionLocalOf<WordHoverState?> { null }

/** Observe mouse movement without intercepting clicks, scrolling, or other gestures. */
@Composable
internal fun Modifier.wordHover(
    key: Any?,
    onHoverEnd: () -> Unit = {},
    hitTest: (Offset) -> WordHoverHit?,
): Modifier {
    val state = LocalWordHover.current ?: return this
    val target = remember(key) { Any() }
    val lookupAt by rememberUpdatedState(hitTest)
    val hoverEnded by rememberUpdatedState(onHoverEnd)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(state, target) {
        onDispose {
            state.clear(target)
            hoverEnded()
        }
    }
    return onGloballyPositioned { coordinates = it }.pointerInput(state, target) {
        // A pencil held over the glass trembles: a character keeps the hover a little past its edge.
        val slack = 3.dp.toPx()
        awaitPointerEventScope {
            var last: WordHoverHit? = null
            var lastSize = size
            while (true) {
                val event = awaitPointerEvent()
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                when (event.type) {
                    PointerEventType.Exit, PointerEventType.Scroll -> {
                        last = null
                        state.clear(target)
                        hoverEnded()
                    }
                    PointerEventType.Enter, PointerEventType.Move, PointerEventType.Release -> {
                        val coords = coordinates?.takeIf { it.isAttached }
                        val inside = Rect(Offset.Zero, Size(size.width.toFloat(), size.height.toFloat()))
                            .contains(mouse.position)
                        val kept = last?.takeIf {
                            state.isShowing(target) && lastSize == size && it.cell.inflate(slack).contains(mouse.position)
                        }
                        val points = state.pointedAt || event.type == PointerEventType.Release
                        val hit = if (coords != null && inside && !mouse.pressed) kept ?: (if (points) lookupAt(mouse.position) else null) else null
                        last = hit
                        lastSize = size
                        if (hit == null || coords == null) {
                            state.clear(target)
                            hoverEnded()
                        } else state.show(target, hit.lookup, Rect(coords.localToRoot(hit.word.topLeft), coords.localToRoot(hit.word.bottomRight)))
                    }
                }
            }
        }
    }
}

internal fun wordChoicesTitle(strings: AppStrings, choices: SpanCandidates): String = when (choices.kind) {
    SpanKind.WORDS_AT -> strings.text("Words at 「{0}」", choices.character)
    SpanKind.APPEARS_IN -> strings.text("「{0}」 appears in", choices.character)
    SpanKind.NONE -> strings.text("At 「{0}」", choices.character)
    SpanKind.ENGLISH -> strings.text("Words at 「{0}」", choices.englishWord)
}

/** The choices on screen and the word they belong to. */
private class ReadyHover(val visit: Int, val lookup: WordLookup, val choices: SpanCandidates, val word: Rect)

/** A pointer-transparent preview rendered in the same Compose window as the source glyph. */
@Composable
internal fun WordHoverOverlay(
    session: AppSession,
    hover: WordHoverState,
    handoff: WordHoverPresentation?,
    pinnedBounds: Rect?,
    modifier: Modifier = Modifier,
) {
    val lookup = hover.lookup ?: return
    val visit = hover.visit
    if (handoff?.visit == visit && handoff.lookup == lookup) return
    // The clicked word is on its own sheet or window already.
    if (session.wordSheet?.let { it.fixedCards == null && it.passage === lookup.passage && it.offset == lookup.offset } == true) return
    val mode = lookup.passage.mode
    val script = session.settings.value.script(mode)
    // The last word stays until the next one is looked up: no blink on the way through a sentence.
    var ready by remember(script) { mutableStateOf<ReadyHover?>(null) }
    LaunchedEffect(lookup, script) {
        delay(65)
        try {
            ready = ReadyHover(visit, lookup, session.dictionary(mode).spansAt(lookup.passage, lookup.offset, script), hover.word)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Moving again or clicking the glyph can retry the lookup.
            ready = null
        }
    }
    val current = ready ?: return
    val shown = current.choices
    val word = if (current.lookup == lookup) hover.word else current.word
    val palette = LocalDictionaryPalette.current
    val shape = RoundedCornerShape(12.dp)
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val margin = with(density) { 8.dp.roundToPx() }
        val gap = with(density) { 6.dp.roundToPx() }
        // As tall as the roomier side of the word allows, so that the word stays in view.
        val room = with(density) { (maxOf(word.top, constraints.maxHeight - word.bottom) - gap - margin).toDp() }
        WordHoverContent(
            shown = shown,
            mode = current.lookup.passage.mode,
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(
                        hoverPlacement(
                            word, IntSize(placeable.width, placeable.height), IntSize(constraints.maxWidth, constraints.maxHeight),
                            margin, gap, pinnedBounds,
                        ),
                    )
                }
            }
                .width(minOf(400.dp, (maxWidth - 16.dp).coerceAtLeast(0.dp)))
                .heightIn(max = minOf(510.dp, maxOf(room, 120.dp), (maxHeight - 16.dp).coerceAtLeast(0.dp)))
                .onGloballyPositioned { hover.record(WordHoverPresentation(current.visit, current.lookup, script, shown, it.boundsInRoot())) }
                .shadow(6.dp, shape)
                .clip(shape)
                .background(palette.panel)
                .border(1.dp, palette.border, shape)
                .clearAndSetSemantics { }
                .padding(12.dp),
        )
    }
}

/** Fit complete entries into the preview, using the remaining lines for a long entry. */
@Composable
private fun WordHoverContent(shown: SpanCandidates, mode: DictMode, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val definitionLine = MaterialTheme.typography.bodyMedium.lineHeight
    SubcomposeLayout(modifier) { constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val gap = 8.dp.roundToPx()
        val header = subcompose("header") {
            Text(wordChoicesTitle(strings, shown), style = MaterialTheme.typography.titleSmall, color = palette.fg)
        }.single().measure(loose)
        val candidates = shown.candidates
        val footer = subcompose("footer") {
            Text(
                when {
                    shown.english.isNotEmpty() -> strings.text("Click to see all {0} results", shown.english.size)
                    candidates.isEmpty() -> strings.text("No dictionary entry")
                    candidates.size == 1 -> strings.text("Click to see all definitions")
                    else -> strings.text("Click to see all {0} results", candidates.size)
                },
                style = MaterialTheme.typography.labelMedium,
                color = palette.muted,
            )
        }.single().measure(loose)
        val rows = mutableListOf(header)
        var height = header.height
        var overflow = false
        // TXT-090: an English word previews its headwords (headword, IPA, gloss).
        for ((index, card) in shown.english.withIndex()) {
            if (constraints.maxHeight - height - gap < 40.dp.roundToPx()) { overflow = true; break }
            val row = subcompose("en$index") {
                androidx.compose.foundation.layout.Column {
                    Text(card.headword + (ipaText(card.ipa).takeIf { it.isNotEmpty() }?.let { "  $it" } ?: ""),
                        style = MaterialTheme.typography.titleSmall, color = palette.fg)
                    Text(inUserScript(card, mode).gloss, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }.single().measure(loose)
            rows += row
            height += row.height + gap
        }
        if (shown.english.isNotEmpty() && candidates.isEmpty()) overflow = true
        for ((index, candidate) in candidates.withIndex()) {
            val remaining = constraints.maxHeight - height - gap
            if (remaining < 24.dp.roundToPx()) {
                overflow = true
                break
            }
            val full = subcompose(index) { HoverEntry(candidate.card, Int.MAX_VALUE) }.single().measure(loose)
            val budget = remaining - if (index < candidates.lastIndex) footer.height + gap else 0
            if (full.height <= budget) {
                rows += full
                height += full.height + gap
                continue
            }
            overflow = true
            val partialBudget = remaining - footer.height - gap
            val lines = (partialBudget - 26.dp.roundToPx()) / definitionLine.roundToPx().coerceAtLeast(1)
            if (lines >= 2) {
                val partial = subcompose("partial") { HoverEntry(candidate.card, lines) }.single().measure(loose)
                if (partial.height <= partialBudget) {
                    rows += partial
                    height += partial.height + gap
                }
            }
            break
        }
        if ((overflow || (candidates.isEmpty() && shown.english.isEmpty())) && height + gap + footer.height <= constraints.maxHeight) {
            rows += footer
            height += gap + footer.height
        }
        layout(constraints.maxWidth, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var y = 0
            for (row in rows) {
                row.placeRelative(0, y)
                y += row.height + gap
            }
        }
    }
}

@Composable
private fun HoverEntry(card: EntryCard, maxDefinitionLines: Int) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val reading = card.mandarinRow?.reading ?: card.reading
    val definitions = card.mandarinRow?.definitions ?: card.definitions
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(card.headword, style = MaterialTheme.typography.titleMedium, color = palette.fg, maxLines = 1)
            if (!reading.isEmpty) {
                Text(reading.display, style = MaterialTheme.typography.bodyMedium, color = palette.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        NumberedDefinitions(definitions, maxDefinitionLines)
        if (definitions.isEmpty() && card.notes.isNotEmpty()) {
            Text(
                card.notes.joinToString(" • ") { "${it.label.text(strings.lang)} ${it.text}".trim() },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                maxLines = maxDefinitionLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
