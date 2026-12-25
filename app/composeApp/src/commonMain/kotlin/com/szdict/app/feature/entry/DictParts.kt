package com.szdict.app.feature.entry

import com.szdict.app.ui.kit.moveToItem
import com.szdict.app.ui.kit.LocalReduceMotion
import engineering.carr.strokes.core.StrokeOrder
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.ChipBarHorizontalPadding
import com.szdict.app.ui.kit.ChipBarVerticalPadding
import com.szdict.app.ui.kit.ExpanderToggle
import com.szdict.app.ui.kit.FollowSelectedChip
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.NavChip
import com.szdict.app.ui.kit.SectionLabel
import com.szdict.app.ui.kit.TonedHanziText
import com.szdict.app.ui.kit.TonedReadingText
import com.szdict.app.ui.kit.TranslucentChipBar
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AppearsInItem
import com.szdict.core.api.CharacterParts
import com.szdict.core.api.EntryCard
import com.szdict.core.api.PartPosition
import kotlinx.coroutines.launch

/**
 * The Parts section, last on the DICT tab: per character of the headword, what it is made of (its
 * components, each expandable level by level down to radicals and indivisible parts) and the
 * characters it appears in. Its chip row starts the section and scrolls in with it, then sticks to
 * the top of the list — which the section ends — while the blocks scroll beneath it.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun LazyListScope.partsSectionItems(state: PartsState, actions: EntryActions, list: LazyListState, columns: Int, word: EntryCard, orders: Map<String, StrokeOrder>) {
    item(key = "parts-label") {
        SectionLabel("PARTS", modifier = sidePadding.padding(top = 24.dp))
    }
    stickyHeader(key = "parts-nav") { PartsNav(state, list, actions, columns) }
    state.characters.forEachIndexed { index, character ->
        val explorer = state.explorers.getValue(character)
        item(key = PartsLayout.key(index, PartsSection.HEAD)) {
            FocusCard(explorer, word, orders, actions, sidePadding.padding(top = if (index == 0) 8.dp else BLOCK_GAP))
        }
        item(key = PartsLayout.key(index, PartsSection.APPEARS_IN)) { AppearsIn(state, character, actions) }
        // PERF-063: one item per row of tiles, so only the rows on screen are composed and measured.
        val rows = state.appearsTiles(character).chunked(columns)
        rows.forEachIndexed { r, row ->
            item(key = "${PartsLayout.key(index, PartsSection.APPEARS_IN)}-row-$r", contentType = "appears-row") {
                AppearsRow(row, columns, actions, Modifier.padding(top = if (r == 0) 0.dp else APPEARS_GAP))
            }
        }
        item(key = "${PartsLayout.key(index, PartsSection.APPEARS_IN)}-end") {
            Column {
                AppearsMore(state, character, actions)
                // Edge to edge between two characters' blocks, the same space above and below.
                if (index < state.characters.lastIndex) {
                    HorizontalDivider(Modifier.padding(top = BLOCK_GAP), thickness = Dp.Hairline, color = LocalDictionaryPalette.current.border)
                }
            }
        }
    }
}

/** The tiles a character's "Appears in" shows: none while loading, unavailable or empty. */
private fun PartsState.appearsTiles(character: String): List<AppearsInItem> {
    val section = results(character) ?: return emptyList()
    return if (section.loaded && !section.unavailable && section.total > 0) section.items else emptyList()
}

/** [PartsLayout.extraItems] for every character, as [partsSectionItems] lays them out. */
private fun PartsState.extraItems(columns: Int): List<Int> =
    characters.map { PartsLayout.extraItems(appearsTiles(it).size, columns) }

/** "Appears in" tiles across a pane of [widthDp]: two on a phone, more as the pane widens. */
internal fun appearsColumns(widthDp: Float): Int =
    maxOf(2, ((widthDp - 32f + APPEARS_GAP.value) / (APPEARS_TILE_MIN.value + APPEARS_GAP.value)).toInt())

/** Space on each side of the divider between two characters' blocks. */
private val BLOCK_GAP = 28.dp

private val sidePadding = Modifier.padding(horizontal = 16.dp)

private fun PartsState.partsOf(character: String): CharacterParts? =
    (made as? PartsLoad.Ready)?.characters?.firstOrNull { it.character == character }

// ---- Chip navigation (sticky and translucent: the HSK selector's bar and chips) ----

@Composable
private fun PartsNav(state: PartsState, list: LazyListState, actions: EntryActions, columns: Int) {
    val strings = appStrings()
    // Which sections are worth a chip needs every character's parts and "Appears in" total.
    // Reads run in the session scope: an item composed in passing (prefetch, a fling) and disposed
    // must not cancel a read the other items are waiting on.
    LaunchedEffect(state) {
        actions.session.scope.launch { state.ensureParts() }
        state.characters.forEach { c -> actions.session.scope.launch { state.ensureAppears(c) } }
    }
    val chips by remember(state) {
        derivedStateOf {
            val made = state.made
            val known = made !is PartsLoad.Loading && state.characters.all { c -> state.appears[c]?.let { it.loaded || it.unavailable } ?: true }
            if (!known) emptyList()
            else PartsLayout.chips(
                hasMadeOf = state.characters.map { c -> state.partsOf(c)?.root?.children?.isNotEmpty() == true },
                hasAppearsIn = state.characters.map { c -> state.partsOf(c)?.canBrowseRadical == true || state.appears[c]?.let { it.loaded && it.total > 0 } == true },
            )
        }
    }
    // One chip would have nowhere to jump to: no row at all. The sticky item keeps a hairline-thin
    // size so the list stays anchored on it, not on the heading below, when the row appears.
    if (chips.size < 2) {
        Spacer(Modifier.fillMaxWidth().height(1.dp))
        return
    }
    val scope = rememberCoroutineScope()
    val chipRow = rememberLazyListState()
    var navHeight by remember { mutableIntStateOf(0) }
    val multi = state.characters.size > 1
    val reduceMotion = LocalReduceMotion.current
    // The block under the chip row decides the selected chip (the first one until the row sticks);
    // a tapped chip stays selected while the list scrolls to it.
    var requested by remember { mutableStateOf<Int?>(null) }
    val shown by remember(state, chips, columns) {
        derivedStateOf {
            val first = list.layoutInfo.visibleItemsInfo
                .firstOrNull { it.index > PartsLayout.NAV_INDEX && it.offset + it.size > navHeight + 1 }?.index ?: 0
            PartsLayout.selectedChip(chips, PartsLayout.at(first, state.extraItems(columns)))
        }
    }
    val selected = (requested ?: shown).coerceIn(0, chips.lastIndex)
    // Shadow only while stuck with content passing beneath; in flow the row is part of the page.
    val stuck by remember { derivedStateOf { PartsLayout.isStuck(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) } }
    var request by remember { mutableIntStateOf(0) }
    var jumping by remember { mutableStateOf(false) }
    // A block near the end cannot reach the top: its chip stays selected until the user scrolls.
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { scrolling -> if (scrolling && !jumping) requested = null }
    }
    FollowSelectedChip(chipRow, selected = selected, chipCount = chips.size)
    TranslucentChipBar(scrolledUnder = stuck, onBarHeight = { navHeight = it }) {
        LazyRow(
            state = chipRow,
            modifier = Modifier.fillMaxWidth().padding(vertical = ChipBarVerticalPadding),
            contentPadding = PaddingValues(horizontal = ChipBarHorizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(chips.size, key = { "chip-${chips[it].character}-${chips[it].section}" }) { i ->
                val chip = chips[i]
                val appears = chip.section == PartsSection.APPEARS_IN
                val section = strings.text(when {
                    !appears -> "Parts"
                    state.showingRadical(state.characters[chip.character]) -> "By radical"
                    else -> "Appears in"
                })
                val label = if (multi) "${state.characters[chip.character]} · $section" else section
                val count = if (appears) state.results(state.characters[chip.character])?.total else null
                NavChip(label = label, count = count, selected = i == selected, onClick = {
                    val token = ++request
                    requested = i
                    jumping = true
                    scope.launch {
                        try {
                            // The target lands just under the row, which sticks at the top.
                            list.moveToItem(PartsLayout.chipTarget(chip, state.extraItems(columns)), reduceMotion, -navHeight)
                        } finally {
                            if (request == token) jumping = false
                        }
                    }
                })
            }
        }
    }
}

// ---- Appears in ----

@Composable
private fun AppearsIn(state: PartsState, character: String, actions: EntryActions) {
    val strings = appStrings()
    val section = state.results(character) ?: return
    LaunchedEffect(section) { actions.session.scope.launch { state.ensureAppears(character) } }
    Column(sidePadding.fillMaxWidth().padding(top = 20.dp)) {
        if (state.partsOf(character)?.canBrowseRadical == true) {
            val selected = state.showingRadical(character)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (radical in listOf(false, true)) {
                    NavChip(
                        label = strings.text(if (radical) "By radical" else "Appears in"),
                        count = section.total.takeIf { radical == selected && section.loaded },
                        selected = radical == selected,
                        onClick = { actions.session.scope.launch { state.selectRadical(character, radical) } },
                    )
                }
            }
        } else {
            SectionLabel("Appears in", count = section.total.takeIf { section.loaded && it > 0 })
        }
        Spacer(Modifier.height(8.dp))
        when {
            section.unavailable -> Note(strings.text("Not available"))
            !section.loaded -> SkeletonCard()
            section.total == 0 -> Note(strings.text(if (state.showingRadical(character)) "No other characters indexed here" else "Not a part of any other character"))
        }
    }
}

/** One row of "Appears in" tiles; glosses wrap in full and the tiles of a row share its height. */
@Composable
private fun AppearsRow(row: List<AppearsInItem>, columns: Int, actions: EntryActions, modifier: Modifier) {
    Row(sidePadding.then(modifier).fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(APPEARS_GAP)) {
        row.forEach { AppearsTile(it, Modifier.weight(1f).fillMaxHeight(), actions) }
        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** The "Show more" toggle under a character's tiles, while more pages remain. */
@Composable
private fun AppearsMore(state: PartsState, character: String, actions: EntryActions) {
    val strings = appStrings()
    val section = state.results(character) ?: return
    if (!section.hasMore) return
    Box(sidePadding.padding(top = 12.dp).alpha(if (section.loadingMore) 0.5f else 1f)) {
        ExpanderToggle(
            label = strings.text("Show {0} more", minOf(section.remaining, PartsState.PAGE_SIZE)),
            expanded = false,
            onToggle = { actions.session.scope.launch { state.loadMore(character) } },
        )
    }
}

private val APPEARS_GAP = 8.dp

private val APPEARS_TILE_MIN = 168.dp

/**
 * One character built from the part: the glyph with its reading beside it, then the gloss wrapped
 * to as many lines as it needs; inert (muted, on the recessed tone) without an entry.
 */
@Composable
private fun AppearsTile(item: AppearsInItem, modifier: Modifier, actions: EntryActions) {
    val palette = LocalDictionaryPalette.current
    val prefs = LocalDisplayPrefs.current
    val card = item.card
    val shape = RoundedCornerShape(10.dp)
    val border = BorderStroke(1.dp, palette.border)
    val content: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (card != null) TonedHanziText(item.character, card.reading, prefs.toneColors && card.toneColourable, MaterialTheme.typography.headlineSmall, color = palette.fg)
                else Text(item.character, style = MaterialTheme.typography.headlineSmall, color = palette.muted)
                if (card != null && !card.noReading && !card.reading.isEmpty) {
                    TonedReadingText(card.reading, prefs.toneColors, MaterialTheme.typography.bodyMedium, color = palette.accent)
                }
            }
            card?.gloss?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = palette.muted) }
        }
    }
    if (card != null) Surface(onClick = { actions.openEntry(card.id) }, modifier = modifier, shape = shape, color = palette.panel, border = border, content = content)
    else Surface(modifier = modifier, shape = shape, color = palette.bgSoft, border = border, content = content)
}

// ---- Small pieces ----

/** Stand-in glyph of a component with no code point: a quiet rounded square, not a question mark. */
@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalDictionaryPalette.current.muted, modifier = Modifier.padding(vertical = 4.dp))
}

@Composable
private fun SkeletonCard() {
    val palette = LocalDictionaryPalette.current
    Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(64.dp), shape = MaterialTheme.shapes.medium, color = palette.panel,
        border = BorderStroke(1.dp, palette.border)) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SkeletonBar(36.dp, 36.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBar(90.dp, 14.dp)
                SkeletonBar(150.dp, 12.dp)
            }
        }
    }
}

// ---- Labels ----

internal fun positionLabel(position: PartPosition, strings: AppStrings): String = strings.text(
    when (position) {
        PartPosition.LEFT -> "left"
        PartPosition.RIGHT -> "right"
        PartPosition.TOP -> "top"
        PartPosition.BOTTOM -> "bottom"
        PartPosition.MIDDLE -> "middle"
        PartPosition.OUTER -> "outer"
        PartPosition.INNER -> "inner"
        PartPosition.PART -> "part"
    },
)

/** Spoken name of an IDS operator. */
