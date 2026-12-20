package com.szdict.app.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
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
    var pointer by mutableStateOf(Offset.Zero)
        private set
    var visit by mutableIntStateOf(0)
        private set
    private var presentation: WordHoverPresentation? = null
    private var owner: Any? = null

    fun show(target: Any, word: WordLookup, position: Offset) {
        if (owner !== target || lookup != word) visit++
        owner = target
        lookup = word
        pointer = position
    }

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
    hitTest: (Offset) -> WordLookup?,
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
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                when (event.type) {
                    PointerEventType.Exit, PointerEventType.Scroll -> {
                        state.clear(target)
                        hoverEnded()
                    }
                    PointerEventType.Enter, PointerEventType.Move, PointerEventType.Release -> {
                        val coords = coordinates?.takeIf { it.isAttached }
                        val inside = Rect(Offset.Zero, Size(size.width.toFloat(), size.height.toFloat()))
                            .contains(mouse.position)
                        val word = if (coords != null && inside && !mouse.pressed) lookupAt(mouse.position) else null
                        if (word == null || coords == null) {
                            state.clear(target)
                            hoverEnded()
                        } else state.show(target, word, coords.localToRoot(mouse.position))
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
    val mode = lookup.passage.mode
    val script = session.settings.value.script(mode)
    var choices by remember(lookup, script) { mutableStateOf<SpanCandidates?>(null) }
    LaunchedEffect(lookup, script) {
        delay(65)
        try {
            choices = session.dictionary(mode).spansAt(lookup.passage, lookup.offset, script)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Moving again or clicking the glyph can retry the lookup.
        }
    }
    val shown = choices ?: return
    val palette = LocalDictionaryPalette.current
    val shape = RoundedCornerShape(12.dp)
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val window = constraints
        val margin = with(density) { 8.dp.roundToPx() }
        val gap = with(density) { 16.dp.roundToPx() }
        var panel by remember { mutableStateOf(IntSize.Zero) }
        WordHoverContent(
            shown = shown,
            modifier = Modifier.absoluteOffset {
                val cursor = hover.pointer
                val x = cursor.x.roundToInt()
                val y = cursor.y.roundToInt()
                val right = x + gap
                val below = y + gap
                val left = if (right + panel.width <= window.maxWidth - margin) right else x - gap - panel.width
                val top = if (below + panel.height <= window.maxHeight - margin) below else y - gap - panel.height
                val maxX = (window.maxWidth - margin - panel.width).coerceAtLeast(margin)
                val maxY = (window.maxHeight - margin - panel.height).coerceAtLeast(margin)
                fun clamp(px: Int, py: Int) = IntOffset(px.coerceIn(margin, maxX), py.coerceIn(margin, maxY))
                val preferred = clamp(left, top)
                fun bounds(at: IntOffset) = Rect(
                    at.x.toFloat(), at.y.toFloat(), (at.x + panel.width).toFloat(), (at.y + panel.height).toFloat(),
                )
                if (pinnedBounds == null || !bounds(preferred).overlaps(pinnedBounds)) preferred
                else listOf(
                    clamp(pinnedBounds.left.roundToInt() - panel.width - margin, preferred.y),
                    clamp(pinnedBounds.right.roundToInt() + margin, preferred.y),
                    clamp(preferred.x, pinnedBounds.top.roundToInt() - panel.height - margin),
                    clamp(preferred.x, pinnedBounds.bottom.roundToInt() + margin),
                ).firstOrNull { at ->
                    val candidate = bounds(at)
                    !candidate.overlaps(pinnedBounds) && !candidate.contains(cursor)
                } ?: preferred
            }
                .width(minOf(400.dp, (maxWidth - 16.dp).coerceAtLeast(0.dp)))
                .heightIn(max = minOf(510.dp, (maxHeight - 16.dp).coerceAtLeast(0.dp)))
                .onSizeChanged { panel = it }
                .onGloballyPositioned { hover.record(WordHoverPresentation(visit, lookup, script, shown, it.boundsInRoot())) }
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
private fun WordHoverContent(shown: SpanCandidates, modifier: Modifier) {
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
                    Text(card.gloss, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 2,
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
