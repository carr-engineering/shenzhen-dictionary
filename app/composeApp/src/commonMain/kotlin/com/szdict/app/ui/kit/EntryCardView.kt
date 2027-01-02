package com.szdict.app.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.InsideWord
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.PassageSettings
import com.szdict.core.user.Knowledge
import kotlin.math.roundToInt

/**
 * Display preferences every card and passage needs (GLB-066, GLB-120). Provided once by the app
 * shell through [LocalDisplayPrefs]. [showPronunciation] applies to the readings above passages
 * only ([PassageText]); cards and entry pages always show theirs.
 */
data class DisplayPrefs(
    val toneColors: Boolean = true,
    val showPronunciation: Boolean = true,
    val showBoundaries: Boolean = true,
    /** SET-030: in passages, words the user knows go without a reading. */
    val onlyUnknown: Boolean = false,
    /** KNOW-006: and words outside HSK whose characters are all from the user's level. */
    val byCharacters: Boolean = true,
    /** What the user knows, by the ordinal of the mode. */
    val knowledge: List<Knowledge> = emptyList(),
) {
    fun with(passages: PassageSettings) = copy(
        toneColors = passages.toneColors, showPronunciation = passages.showPronunciation, showBoundaries = passages.showBoundaries,
        onlyUnknown = passages.onlyUnknown, byCharacters = passages.byCharacters,
    )

    /** Whether a passage in [mode] shows the reading of [word]. */
    fun showsReading(word: PassageSegment, mode: DictMode): Boolean =
        showPronunciation && !(onlyUnknown && knowledge.getOrNull(mode.ordinal)?.knowsInText(word, byCharacters) == true)

    /** A word the reader knows is plain ink: a tone colour would only draw the eye to it. */
    fun showsTone(word: PassageSegment, mode: DictMode): Boolean = toneColors && (!showPronunciation || showsReading(word, mode))
}

/** Whether [word] of a text goes without its reading: it is known, or ([byCharacters]) it is made of characters the user's level covers and nothing else is said about it. */
fun Knowledge.knowsInText(word: PassageSegment, byCharacters: Boolean): Boolean {
    val verdict = verdict(word.entryId, word.hskLevel.takeIf { word.hskWord })
    val hardest = word.hskLevel
    return verdict.known || (verdict.by == null && byCharacters && hardest != null && hardest <= level)
}

val LocalDisplayPrefs = androidx.compose.runtime.compositionLocalOf { DisplayPrefs() }

/** Audio hooks for a card's play button (ENT-070): null [onPlay] hides the button. */
data class CardAudio(val playing: Boolean, val onPlay: () -> Unit)

/**
 * The one shared card (ENT-070): search results, compact rows, sheet rows, HSK cards, WORDS rows.
 * [inside] adds the inside-words footer strip and its rows inside the card (ENT-073, SRCH-105).
 */
@Composable
fun EntryCardView(
    card: EntryCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    compact: Boolean = false,
    containerColor: Color = Color.Unspecified,
    audio: CardAudio? = null,
    maxDefinitionLines: Int = DEFAULT_DEFINITION_LINES,
    inside: InsideWordsState? = null,
) {
    val palette = LocalDictionaryPalette.current
    val requested = if (containerColor == Color.Unspecified) palette.panel else containerColor
    val border = BorderStroke(1.dp, if (selected) palette.accent else palette.border)
    val cardModifier = modifier.fillMaxWidth().padding(vertical = 4.dp)
    CardContainer(requested) { color ->
        if (inside != null && card.insideCount > 0) {
            Surface(modifier = cardModifier, shape = MaterialTheme.shapes.medium, color = color, border = border) {
                Column {
                    Box(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
                        EntryCardContent(card, compact, audio, maxDefinitionLines)
                    }
                    InsideWordsFooter(card.headword, card.insideCount, inside, maxDefinitionLines)
                }
            }
        } else {
            Surface(onClick = onClick, modifier = cardModifier, shape = MaterialTheme.shapes.medium, color = color, border = border) {
                EntryCardContent(card, compact, audio, maxDefinitionLines)
            }
        }
    }
}

/** Several readings of one word as one card with hairline dividers (SRCH-099). */
@Composable
fun EntryCardGroup(
    cards: List<EntryCard>,
    onClick: (EntryCard) -> Unit,
    modifier: Modifier = Modifier,
    selectedId: Int? = null,
    audio: (EntryCard) -> CardAudio? = { null },
    inside: InsideWordsState? = null,
) {
    if (cards.isEmpty()) return
    if (cards.size == 1) {
        EntryCardView(cards[0], { onClick(cards[0]) }, modifier, selected = cards[0].id == selectedId, audio = audio(cards[0]), inside = inside)
        return
    }
    val palette = LocalDictionaryPalette.current
    CardContainer(palette.panel) { color ->
        Surface(
            modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
            shape = MaterialTheme.shapes.medium,
            color = color,
            border = BorderStroke(1.dp, if (cards.any { it.id == selectedId }) palette.accent else palette.border),
        ) {
            Column {
                cards.forEachIndexed { index, card ->
                    Box(Modifier.fillMaxWidth().clickable { onClick(card) }) {
                        EntryCardContent(card, false, audio(card), DEFAULT_DEFINITION_LINES)
                    }
                    if (index < cards.lastIndex) HorizontalDivider(color = palette.border, modifier = Modifier.padding(horizontal = 16.dp))
                }
                val last = cards.last()
                if (inside != null && last.insideCount > 0) {
                    InsideWordsFooter(last.headword, last.insideCount, inside, DEFAULT_DEFINITION_LINES)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EntryCardContent(card: EntryCard, compact: Boolean, audio: CardAudio?, maxDefinitionLines: Int) {
    val palette = LocalDictionaryPalette.current
    val prefs = LocalDisplayPrefs.current
    val strings = appStrings()
    val reading = card.mandarinRow?.reading ?: card.reading
    Column(Modifier.padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 8.dp else 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    TonedHanziText(
                        text = card.headword,
                        reading = card.reading,
                        toneColors = prefs.toneColors && card.toneColourable,
                        style = when {
                            compact -> MaterialTheme.typography.titleMedium
                            card.headword.length > 8 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleLarge
                        },
                        color = palette.fg,
                        modifier = Modifier.align(Alignment.Bottom),
                    )
                    if (card.alternateForms.isNotEmpty()) {
                        Text(
                            card.alternateForms.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.muted,
                            modifier = Modifier.align(Alignment.Bottom),
                        )
                    }
                }
                Spacer(Modifier.height(0.dp))
                if (card.mandarinRow != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(strings.text("Mandarin"), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                        TonedReadingText(reading, prefs.toneColors, MaterialTheme.typography.bodyMedium,
                            color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (card.noReading) {
                    Text(strings.text(if (card.dictionaryMode == DictMode.CANTONESE) "No Cantonese reading" else "No Mandarin reading"), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1)
                } else if (card.mandarinRow == null) {
                    TonedReadingText(reading, prefs.toneColors, MaterialTheme.typography.bodyMedium,
                        color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                card.matchedAlt?.let { alt ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(alt.label.text(strings.lang), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                        TonedReadingText(alt.reading, prefs.toneColors, MaterialTheme.typography.bodySmall,
                            color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (audio != null) PlayButton(enabled = card.canPlayPronunciation, playing = audio.playing, onClick = audio.onPlay)
        }
        Spacer(Modifier.height(4.dp))
        card.redirectHeaders.forEach { note ->
            Text(note, style = MaterialTheme.typography.bodyMedium, color = palette.muted, modifier = Modifier.padding(bottom = 4.dp))
        }
        card.provenance?.let {
            Text(it.text(strings.lang), style = MaterialTheme.typography.labelSmall, color = palette.muted, modifier = Modifier.padding(bottom = 4.dp))
        }
        val definitions = card.mandarinRow?.definitions ?: card.definitions
        val marks = LocalSession.current.desk.keepsLearning
        val badge = card.hskCharacterLevel != null || card.hskLevels.isNotEmpty()
        // Read while the card is measured, so it is no state.
        val lines = remember { arrayOfNulls<TextLayoutResult>(1) }
        val text: @Composable () -> Unit = {
            NumberedDefinitions(definitions, maxDefinitionLines, tags = if (card.mandarinRow == null) card.definitionTags else emptyList(), onLines = { lines[0] = it })
            if (definitions.isEmpty() && card.notes.isNotEmpty()) {
                Text(
                    card.notes.joinToString(" • ") { "${it.label.text(strings.lang)} ${it.text}".trim() },
                    style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = maxDefinitionLines, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { lines[0] = it },
                )
            }
        }
        if (!marks) {
            text()
            if (badge) { Spacer(Modifier.height(8.dp)); HskBadge(card.hskLevels, compact = compact, characterLevel = card.hskCharacterLevel) }
        } else TextAndMarks(
            lines = { lines[0] }, compact = compact, text = { Column { text() } },
            badge = if (badge) ({ HskBadge(card.hskLevels, compact = compact, characterLevel = card.hskCharacterLevel) }) else null,
        ) { CardMarks(card) }
    }
}

/**
 * The text of a card with its tick and star in the corner (ENT-070). Without a [badge] they stand beside the last line where that
 * leaves them room, so the card needs no row for them. Their 44 dp to touch are more than what is drawn and may lie over the text and the
 * padding of the card, which shows as less empty space.
 */
@Composable
private fun TextAndMarks(lines: () -> TextLayoutResult?, compact: Boolean, text: @Composable () -> Unit, badge: (@Composable () -> Unit)?, marks: @Composable () -> Unit) {
    val level: @Composable () -> Unit = { badge?.invoke() }
    Layout(contents = listOf(text, level, marks)) { (texts, badges, mark), constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val body = texts.first().measure(loose)
        val tag = badges.firstOrNull()?.measure(loose)
        val corner = mark.first().measure(loose)
        val out = 8.dp.roundToPx()
        // How far the marks reach into the padding below.
        val below = (if (compact) 4.dp else 8.dp).roundToPx()
        val left = width - corner.width + out
        val read = lines()
        val beside = if (badge != null || read == null || body.height == 0) null else {
            val last = read.lineCount - 1
            if (read.hasVisualOverflow || read.getLineRight(last) > left) null else {
                val middle = (read.getLineTop(last) + read.getLineBottom(last)) / 2
                // A longer line above: what is drawn of the marks, 27 dp high, stays 4 dp under it.
                val above = if (last > 0 && read.getLineRight(last - 1) > left) read.getLineBottom(last - 1) + 17.5.dp.toPx() else 0f
                (maxOf(middle, above) - corner.height / 2f).roundToInt()
            }
        }
        val top = beside ?: (body.height - 2.dp.roundToPx())
        val height = maxOf(body.height, top + corner.height - below)
        layout(width, height) {
            body.place(0, 0)
            tag?.place(0, top + (corner.height - tag.height) / 2)
            corner.place(left, top)
        }
    }
}

/** Definition line limit of cards on the page; the word sheet passes [Int.MAX_VALUE] (no limit). */
const val DEFAULT_DEFINITION_LINES = 5

/**
 * All definitions as one numbered paragraph, clamped with a `+N` badge (SRCH-094, SRCH-095). Each
 * definition's sense [tags] (ENT-058) are drawn after its number as the entry page's small outlined labels.
 */
@Composable
fun NumberedDefinitions(
    definitions: List<String>,
    maxLines: Int,
    modifier: Modifier = Modifier,
    tags: List<List<com.szdict.core.api.Label>> = emptyList(),
    onLines: (TextLayoutResult) -> Unit = {},
) {
    if (definitions.isEmpty()) return
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val starts = remember(definitions) { IntArray(definitions.size) }
    val labels = remember(tags, strings) { tags.map { list -> list.map { it.text(strings.lang) } } }
    val text = remember(definitions, labels, palette) {
        buildAnnotatedString {
            definitions.forEachIndexed { index, definition ->
                if (index > 0) append("  ")
                starts[index] = length
                withStyle(SpanStyle(color = palette.fg, fontWeight = FontWeight.Bold)) { append("${index + 1}. ") }
                labels.getOrNull(index).orEmpty().forEachIndexed { t, label ->
                    appendInlineContent("tag-$index-$t", label)
                    append(' ')
                }
                append(definition)
            }
        }
    }
    val tagStyle = MaterialTheme.typography.labelSmall
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val inline = remember(labels, tagStyle, density, palette) {
        val map = HashMap<String, androidx.compose.foundation.text.InlineTextContent>()
        labels.forEachIndexed { index, list ->
            list.forEachIndexed { t, label ->
                val widthPx = measurer.measure(label, tagStyle, maxLines = 1).size.width + with(density) { 12.dp.toPx() }
                map["tag-$index-$t"] = androidx.compose.foundation.text.InlineTextContent(
                    androidx.compose.ui.text.Placeholder(with(density) { widthPx.toSp() }, 20.sp, androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter),
                ) {
                    Box(
                        Modifier.fillMaxSize().border(1.dp, palette.border, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = tagStyle, color = palette.muted, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        map
    }
    var hidden by remember(text, maxLines) { mutableIntStateOf(0) }
    Box(modifier) {
        Text(
            text, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
            inlineContent = inline,
            onTextLayout = { layout ->
                onLines(layout)
                val newHidden = if (layout.hasVisualOverflow && layout.lineCount > 0) {
                    val visibleEnd = layout.getLineEnd(layout.lineCount - 1, visibleEnd = true)
                    starts.count { it >= visibleEnd }
                } else 0
                if (newHidden != hidden) hidden = newHidden
            },
        )
        if (hidden > 0) {
            Text("+$hidden", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = palette.accent,
                modifier = Modifier.align(Alignment.BottomEnd).background(LocalCardContainerColor.current.let { if (it == Color.Unspecified) palette.panel else it }).padding(start = 4.dp))
        }
    }
}

/** Unmatched run (SRCH-098): not tappable, labelled `NO MATCH`. */
@Composable
fun InertRow(text: String, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Surface(modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.medium, color = palette.bgSoft,
        border = BorderStroke(1.dp, palette.border)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.titleMedium, color = palette.muted)
            Text(strings.text("NO MATCH"), style = MaterialTheme.typography.labelSmall, letterSpacing = 0.8.sp, color = palette.muted,
                modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

/** A punctuation run or an unmatched foreign word of a sentence (SRCH-098): a compact muted card sized to its content, not tappable, without `NO MATCH`. */
@Composable
fun PunctuationRow(text: String, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    Surface(modifier.padding(vertical = 4.dp), shape = MaterialTheme.shapes.medium, color = palette.bgSoft,
        border = BorderStroke(1.dp, palette.border)) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = palette.muted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

/**
 * Inside-words expander state, owned by the surface (ENT-073): whether it is expanded, the rows
 * (loaded when it first opens), and the row callbacks.
 */
class InsideWordsState(
    val expanded: Boolean,
    val onToggle: () -> Unit,
    val load: suspend () -> List<InsideWord>,
    val onOpen: (EntryCard) -> Unit,
    val audio: (EntryCard) -> CardAudio? = { null },
)

/**
 * The footer strip of a card with words inside its headword (ENT-073): a hairline, then the count
 * and a chevron as one tap target that only toggles; the rows open beneath it, inside the card.
 */
@Composable
private fun InsideWordsFooter(word: String, count: Int, state: InsideWordsState, maxDefinitionLines: Int) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    ExpandableFooter(
        label = strings.text("+ {0} more words within", count),
        spoken = strings.text("{0} more words within {1}", count, word),
        expanded = state.expanded,
        onToggle = state.onToggle,
    ) {
        var rows by remember { mutableStateOf<List<InsideWord>?>(null) }
        LaunchedEffect(Unit) { rows = runCatching { state.load() }.getOrDefault(emptyList()) }
        // Each row its own entry (SRCH-131).
        rows.orEmpty().forEach { row ->
            HorizontalDivider(color = palette.border)
            Box(Modifier.fillMaxWidth().clickable { state.onOpen(row.card) }) {
                EntryCardContent(row.card, true, state.audio(row.card), maxDefinitionLines)
            }
        }
    }
}
