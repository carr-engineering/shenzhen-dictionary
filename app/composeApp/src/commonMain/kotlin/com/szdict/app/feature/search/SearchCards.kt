package com.szdict.app.feature.search

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.vector.ImageVector
import com.szdict.app.ui.kit.LocalSession
import com.szdict.app.feature.pronunciation.practiceOf
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.PassageText
import com.szdict.app.ui.kit.passageTextStyle
import com.szdict.app.ui.kit.TonedHanziText
import com.szdict.app.ui.kit.TonedReadingText
import com.szdict.app.ui.kit.hiddenFromAccessibility
import com.szdict.app.ui.kit.SentenceActionButtons
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.Combination
import com.szdict.core.api.CombinationSlot
import com.szdict.core.api.EntryCard

/** Segmented passage card of sentence mode (SRCH-100, SRCH-101). */
@Composable
internal fun PassageCard(
    passage: AnalysedPassage,
    selectedOffset: Int?,
    speaking: Boolean,
    onTap: (Int) -> Unit,
    onSpeak: () -> Unit,
    onTranslate: () -> Unit,
    onCopy: suspend () -> Boolean,
    modifier: Modifier = Modifier,
    /** At the trailing end of the action row: the pronunciation toggle of the passage. */
    trailing: @Composable () -> Unit = {},
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = palette.panel,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                strings.text(if (passage.text.any { it in 'A'..'Z' || it in 'a'..'z' }) "Tap a word to see words at that position" else "Tap a Hanzi to see words at that position"),
                style = MaterialTheme.typography.labelMedium,
                color = palette.muted,
            )
            Spacer(Modifier.height(8.dp))
            PassageText(passage, selectedOffset, onTap, Modifier.fillMaxWidth(), style = passageTextStyle())
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SentenceActionButtons(passage.text.isNotBlank(), speaking, onSpeak, onTranslate, onCopy, onPractise = LocalSession.current.practiceOf(passage.text, passage.mode), saving = com.szdict.app.ui.kit.sentenceToSave(passage.text, passage.mode))
                Spacer(Modifier.weight(1f))
                trailing()
            }
        }
    }
}

/**
 * One combination row (SRCH-065): slots in order, each followed by a dot but the last; a slot's alternatives (the
 * homophones the row offers at those syllables) side by side, separated by a thin slash, the first —
 * the word of the best sequence — at full strength. Each alternative is a tap target for its entry
 * or reading choices (SRCH-130). A slot whose alternatives share one reading
 * shows it once beneath them, else each alternative carries its own. The row is described as a whole
 * for assistive technology ("就 jiù or 九 jiǔ, 点 diǎn"), each alternative also on its own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CombinationCard(
    combination: Combination,
    selectedId: Int?,
    onOpen: (EntryCard, List<Int>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val or = strings.text("or")
    fun said(word: EntryCard) = if (!word.reading.isEmpty) "${word.headword} ${word.reading.display}" else word.headword
    val spoken = combination.slots.joinToString(", ") { slot -> slot.alternatives.joinToString(" $or ") { said(it) } }
    val selected = combination.slots.any { slot -> slot.alternatives.any { slot.isSelected(it, selectedId) } }
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp).semantics { contentDescription = spoken },
        shape = MaterialTheme.shapes.medium,
        color = palette.panel,
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
    ) {
        FlowRow(
            Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.Top,
        ) {
            combination.slots.forEachIndexed { index, slot ->
                // The dot follows its slot, so a wrapped line never starts with one.
                Row(verticalAlignment = Alignment.Top) {
                    CombinationSlotView(slot, selectedId, onOpen, ::said)
                    if (index < combination.slots.lastIndex) SlotSeparator("·")
                }
            }
        }
    }
}

/** The alternatives of one slot; a shared reading is drawn once, centred beneath them. */
@Composable
private fun CombinationSlotView(
    slot: CombinationSlot,
    selectedId: Int?,
    onOpen: (EntryCard, List<Int>) -> Unit,
    said: (EntryCard) -> String,
) {
    val palette = LocalDictionaryPalette.current
    val prefs = LocalDisplayPrefs.current
    val readings = slot.alternatives.map { it.reading.display }
    val shared = slot.alternatives.size > 1 && readings.distinct().size == 1 && !slot.alternatives[0].reading.isEmpty
    Box {
        // Alternatives that do not fit in the width go to the next line, each whole, with its slash after it.
        FlowRow(itemVerticalAlignment = Alignment.Top, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            slot.alternatives.forEachIndexed { i, word ->
              Row(verticalAlignment = Alignment.Top) {
                // Alternatives after the first are the row's other readings of the syllables: same size
                // and tone colours, slightly receded so the best sequence reads first.
                val strength = if (i == 0) 1f else 0.68f
                Column(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (slot.isSelected(word, selectedId)) palette.accentSoft else Color.Transparent)
                        .clickable(role = Role.Button) { onOpen(word, slot.entryChoices[word.id] ?: listOf(word.id)) }
                        // One announcement per alternative: headword and reading (the texts inside are not read again).
                        .clearAndSetSemantics { contentDescription = said(word) }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TonedHanziText(
                        word.headword, word.reading, prefs.toneColors && word.toneColourable,
                        MaterialTheme.typography.titleLarge, color = palette.fg, modifier = Modifier.alpha(strength),
                    )
                    TonedReadingText(
                        word.reading, prefs.toneColors, MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.alpha(strength),
                        visible = !shared, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (i < slot.alternatives.lastIndex) SlotSeparator("/")
              }
            }
        }
        if (shared) {
            TonedReadingText(
                slot.alternatives[0].reading, prefs.toneColors, MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).hiddenFromAccessibility(),
                color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun CombinationSlot.isSelected(word: EntryCard, id: Int?): Boolean =
    id != null && (word.id == id || entryChoices[word.id]?.contains(id) == true)

/** Thin separator between alternatives (`/`) or slots (`·`), aligned with the hanzi line. */
@Composable
private fun SlotSeparator(glyph: String) {
    val palette = LocalDictionaryPalette.current
    Text(
        glyph,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Light,
        color = palette.muted.copy(alpha = if (glyph == "/") 0.55f else 0.8f),
        modifier = Modifier.padding(top = 4.dp).padding(horizontal = if (glyph == "/") 0.dp else 0.dp).hiddenFromAccessibility(),
    )
}

/** Stand-in for a row whose window is still being hydrated (SRCH-073); sized like a result card. */
@Composable
internal fun CardPlaceholder(modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp).height(104.dp),
        shape = MaterialTheme.shapes.medium,
        color = palette.panel,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(width = 72.dp, height = 22.dp).background(palette.bgSoft, RoundedCornerShape(4.dp)))
            Box(Modifier.size(width = 96.dp, height = 12.dp).background(palette.bgSoft, RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth().height(12.dp).background(palette.bgSoft, RoundedCornerShape(4.dp)))
        }
    }
}

/** A card of the first page that opens a page of its own (SRCH-116). */
internal class PageCard(val icon: ImageVector, val name: String, val open: () -> Unit)

/** The pages of the first page, two in a row, more where there is room. */
@Composable
internal fun PageCards(cards: List<PageCard>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // The longest name, `Pronunciation`, stays in one piece: under its icon in a narrow card, across the page in large text.
        val name = 100.dp * LocalDensity.current.fontScale
        val columns = when {
            (maxWidth - 8.dp) / 2 < name + 28.dp -> 1
            maxWidth < 560.dp -> 2
            else -> cards.size.coerceIn(2, 4)
        }
        val stacked = columns > 1 && (maxWidth - 8.dp * (columns - 1)) / columns < name + 60.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cards.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    row.forEach { card -> PageCardView(card, stacked, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun PageCardView(card: PageCard, stacked: Boolean, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val icon = @Composable { Icon(card.icon, null, Modifier.size(22.dp), tint = palette.accent) }
    // One line: the name shrinks to fit its card, and is cut clean, without dots, only where the smallest size does not fit either.
    val style = MaterialTheme.typography.titleMedium
    val name = @Composable {
        Text(
            appStrings().text(card.name), style = style, fontWeight = FontWeight.SemiBold, color = palette.fg,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
        )
    }
    val room = Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 12.dp)
    Surface(card.open, modifier, shape = MaterialTheme.shapes.medium, color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        if (stacked) Column(room, Arrangement.spacedBy(6.dp)) { icon(); name() }
        else Row(room, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { icon(); name() }
    }
}

@Composable
internal fun EmptyHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        appStrings().text(text),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = LocalDictionaryPalette.current.fg,
        modifier = modifier.padding(top = 12.dp).semantics { heading() },
    )
}

/**
 * The pages of the first page and the word of the day: side by side, the pages at the left, each with half the width, or the
 * word under the pages. Where one arrangement becomes the other, the word glides to its new place while both widen or narrow.
 */
@Composable
internal fun HomeTop(sideBySide: Boolean, hasWord: Boolean, word: @Composable () -> Unit, pages: @Composable () -> Unit) {
    val still = LocalReduceMotion.current
    val apart by animateFloatAsState(if (sideBySide && hasWord) 0f else 1f, if (still) snap() else tween(260), label = "home")
    Layout(
        { Box { pages() }; Box { word() } },
        Modifier.fillMaxWidth(),
    ) { (pagesBox, wordBox), constraints ->
        val f = apart
        val total = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val half = (total - gap) / 2
        val width = lerp(half.toFloat(), total.toFloat(), f).roundToInt()
        val a = pagesBox.measure(Constraints.fixedWidth(width))
        val b = wordBox.measure(Constraints.fixedWidth(width))
        // Beside the word the pages start where its card does, under its heading.
        val lower = 12.dp.roundToPx()
        val under = a.height + (if (b.height > 0) gap else 0)
        val height = lerp(maxOf(lower + a.height, b.height).toFloat(), (under + b.height).toFloat(), f).roundToInt()
        layout(total, height) {
            a.place(0, lerp(lower.toFloat(), 0f, f).roundToInt())
            b.place(lerp((half + gap).toFloat(), 0f, f).roundToInt(), lerp(0f, under.toFloat(), f).roundToInt())
        }
    }
}
