package com.szdict.app.feature.radicals

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.hsk.ListPageWidth
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.IndexRail
import com.szdict.app.ui.kit.KeepInView
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.PlayButton
import com.szdict.app.ui.kit.RailWidth
import com.szdict.app.ui.kit.TonedHanziText
import com.szdict.app.ui.kit.TonedReadingText
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.kit.railList
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Radical
import com.szdict.core.api.RadicalCharacter
import com.szdict.core.api.Reading

/** How many rows before and after those in view have their cards read. */
private const val Ahead = 24

/**
 * Every character filed under a radical (RAD-010…012), by the strokes beside the radical. [beside] the radicals it has a
 * close button in place of the back arrow.
 */
@Composable
fun RadicalScreen(session: AppSession, route: DetailRoute.RadicalCharacters, onBack: () -> Unit, beside: Boolean) {
    val state = remember(session) { RadicalsState.of(session) }
    val page = remember(state, route.number) { state.page(route.number) }
    val settings by session.settings.collectAsState()
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val identity = RadicalsState.Identity(route.mode, settings.script(route.mode), session.dataGeneration)
    LaunchedEffect(identity, page) { state.load(identity); page.load(identity) }
    LaunchedEffect(route.key) { page.pending = route.found; page.highlighted = route.found }
    val characters = page.characters
    val list = remember(characters) { radicalRows(characters.orEmpty()) { "${it.strokes}" } }
    LaunchedEffect(list, page.pending) {
        val wanted = page.pending ?: return@LaunchedEffect
        if (characters == null) return@LaunchedEffect
        val at = list.rows.indexOfFirst { it is RadicalRow.Item && (it.item.character == wanted || it.item.other == wanted) }
        // A little of what stands before it stays in view.
        if (at >= 0) page.grid.scrollToItem((at - 2).coerceAtLeast(0))
        page.pending = null
    }
    LaunchedEffect(list, page) {
        snapshotFlow { page.grid.layoutInfo.visibleItemsInfo.let { (it.firstOrNull()?.index ?: 0) to (it.lastOrNull()?.index ?: 0) } }.collect { (first, last) ->
            if (list.rows.isEmpty()) return@collect
            val near = (first - Ahead).coerceAtLeast(0)..(last + Ahead).coerceAtMost(list.rows.lastIndex)
            page.read(near.mapNotNull { (list.rows[it] as? RadicalRow.Item)?.item?.entryId }.distinct())
        }
    }
    val playing by session.playing.collectAsState()
    val selected = (session.routes.lastOrNull() as? DetailRoute.Entry)?.takeIf { it.mode == route.mode }?.entryId
    Column(Modifier.fillMaxSize().background(palette.bg), horizontalAlignment = Alignment.CenterHorizontally) {
        state.radicals?.getOrNull(route.number - 1)?.let { radical ->
            RadicalHeader(radical, beside, onBack, playing == radical) { radical.audio?.let { session.play(radical, it, route.mode) } }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
        BoxWithConstraints(Modifier.widthIn(max = ListPageWidth).fillMaxSize()) {
            val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding() + LocalSheetInset.current
            val columns = radicalColumns(maxWidth.value)
            val position = remember(page) { page.grid.railList() }
            KeepInView(position, remember(list, selected) { list.rows.indexOfFirst { it is RadicalRow.Item && it.item.entryId == selected } }, columns)
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.fillMaxSize().padding(start = 16.dp, end = if (list.stops.size > 1) RailWidth else 16.dp),
                state = page.grid, contentPadding = PaddingValues(top = 4.dp, bottom = bottom + 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                items(
                    list.rows.size,
                    key = { i -> when (val row = list.rows[i]) { is RadicalRow.Heading -> "h-${row.label}"; is RadicalRow.Item -> row.item.character } },
                    span = { i -> if (list.rows[i] is RadicalRow.Heading) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                    contentType = { i -> list.rows[i] is RadicalRow.Heading },
                ) { i ->
                    when (val row = list.rows[i]) {
                        is RadicalRow.Heading -> StrokesHeading(row.label.toInt(), row.count)
                        is RadicalRow.Item -> CharacterRow(
                            row.item, page.cards[row.item.entryId], selected = row.item.entryId == selected,
                            found = page.highlighted != null && (row.item.character == page.highlighted || row.item.other == page.highlighted),
                        ) { session.openEntry(row.item.entryId, route.mode) }
                    }
                }
                if (characters == null && state.error) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(strings.text("Unable to load the radicals"), Modifier.padding(vertical = 24.dp), style = MaterialTheme.typography.bodyLarge, color = palette.muted)
                }
            }
            IndexRail(
                position, list.stops, page to identity, strings.text("Jump to a stroke count"),
                Modifier.align(Alignment.TopEnd).padding(top = 8.dp, bottom = bottom + 8.dp),
            )
        }
    }
}

@Composable
private fun RadicalHeader(radical: Radical, beside: Boolean, onBack: () -> Unit, playing: Boolean, onPlay: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Row(
        Modifier.widthIn(max = ListPageWidth).fillMaxWidth().statusBarsPadding().padding(start = if (beside) 16.dp else 8.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (!beside) WithTooltip(strings.text("Back")) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, strings.text("Back"), tint = palette.fg) }
        }
        Text(radical.form, Modifier.semantics { heading() }, fontSize = 44.sp, lineHeight = 52.sp, color = palette.fg, maxLines = 1, softWrap = false)
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(radical.reading.display) }
                    if (radical.otherForms.isNotEmpty()) withStyle(SpanStyle(color = palette.muted)) { append("  " + radical.otherForms.joinToString(" ")) }
                },
                style = MaterialTheme.typography.titleMedium, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                strings.text("{0}, {1}, {2} characters", radical.name, strings.strokes(radical.strokes), grouped(radical.count)),
                style = MaterialTheme.typography.bodyMedium, color = palette.muted,
            )
        }
        if (radical.audio != null) PlayButton(enabled = true, playing = playing, onClick = onPlay)
        if (beside) WithTooltip(strings.text("Close")) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.Close, strings.text("Close"), tint = palette.muted) }
        }
    }
}

@Composable
private fun StrokesHeading(strokes: Int, count: Int) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (strokes == 0) strings.text("The radical itself") else "+" + strings.strokes(strokes), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = palette.accent,
        )
        if (count > 1) Text("$count", style = MaterialTheme.typography.bodyMedium, color = palette.muted)
    }
}

@Composable
private fun CharacterRow(row: RadicalCharacter, card: EntryCard?, selected: Boolean, found: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val prefs = LocalDisplayPrefs.current
    val reading = card?.takeUnless { it.noReading }?.reading ?: Reading.EMPTY
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (selected) palette.accentSoft else if (found) palette.highlight else Color.Transparent).clickable(onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.width(36.dp), Alignment.Center) {
                TonedHanziText(row.character, reading, prefs.toneColors, MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp), color = palette.fg, maxLines = 1)
            }
            Column(Modifier.weight(1f)) {
                TonedReadingText(reading, prefs.toneColors, MaterialTheme.typography.bodyLarge, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(card?.gloss.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (row.other != null) Text(row.other!!, fontSize = 22.sp, lineHeight = 28.sp, color = palette.muted, maxLines = 1, softWrap = false)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
    }
}
