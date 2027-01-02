package com.szdict.app.feature.radicals

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.hsk.ListPageWidth
import com.szdict.app.feature.hsk.ModeChip
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.IndexRail
import com.szdict.app.ui.kit.KeepInView
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.RailWidth
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.kit.railList
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.Radical

/** Columns of rows at least this wide. */
private const val RowWidth = 300f

internal fun radicalColumns(width: Float): Int = ((width - 16f - 28f + 24f) / (RowWidth + 24f)).toInt().coerceIn(1, 3)

internal fun AppStrings.strokes(count: Int): String = if (count == 1) text("1 stroke") else text("{0} strokes", count)

/** Every radical (RAD-001…004): from A to Z or by strokes, and a field that finds one by its name, its reading or any character filed under it. */
@Composable
fun RadicalsScreen(session: AppSession, route: DetailRoute.Radicals, onBack: () -> Unit) {
    val state = remember(session) { RadicalsState.of(session) }
    val settings by session.settings.collectAsState()
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val identity = RadicalsState.Identity(route.mode, settings.script(route.mode), session.dataGeneration)
    LaunchedEffect(route.key) { state.open(route.key) }
    LaunchedEffect(identity) { state.load(identity) }
    LaunchedEffect(identity, state.query) { state.find(identity) }
    val all = state.radicals
    val searching = state.query.isNotBlank()
    val list = remember(all, state.byStrokes, state.query, state.filed) {
        val sorted = all.orEmpty().sortedWith(if (state.byStrokes) ByStrokes else ByLetter)
        radicalRows(matching(sorted, state.query, state.filed), before = 1) { if (state.byStrokes) "${it.strokes}" else it.letter() }
    }
    val open = session.routes.lastOrNull { it is DetailRoute.RadicalCharacters } as? DetailRoute.RadicalCharacters
    RouteScaffold(
        strings.text("Radicals"), onBack, barWidth = ListPageWidth,
        action = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (route.mode != session.mode) ModeChip(route.mode)
                SegmentedPillRow(
                    listOf(strings.text("A to Z"), strings.text("Strokes")), if (state.byStrokes) 1 else 0,
                    onSelect = { state.byStrokes = it == 1; state.grid.requestScrollToItem(0) },
                )
            }
        },
    ) { _ ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            BoxWithConstraints(Modifier.widthIn(max = ListPageWidth).fillMaxSize()) {
                val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding() + LocalSheetInset.current
                val columns = radicalColumns(maxWidth.value)
                val position = remember(state) { state.grid.railList() }
                // The field is the first item.
                KeepInView(position, remember(list, open) { list.rows.indexOfFirst { it is RadicalRow.Item && it.item.number == open?.number }.let { if (it < 0) it else it + 1 } }, columns)
                LazyVerticalGrid(
                    GridCells.Fixed(columns), Modifier.fillMaxSize().padding(start = 16.dp, end = if (list.stops.size > 1) RailWidth else 16.dp),
                    state = state.grid, contentPadding = PaddingValues(top = 12.dp, bottom = bottom + 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    val line: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                    item(key = "search", span = line, contentType = "search") {
                        FindField(state.query, strings.text("water, shui or any character"), { state.query = it; state.grid.requestScrollToItem(0) }, Modifier.padding(bottom = 4.dp))
                    }
                    items(
                        list.rows.size,
                        key = { i -> when (val row = list.rows[i]) { is RadicalRow.Heading -> "h-${row.label}"; is RadicalRow.Item -> row.item.number } },
                        span = { i -> if (list.rows[i] is RadicalRow.Heading) line() else GridItemSpan(1) },
                        contentType = { i -> list.rows[i] is RadicalRow.Heading },
                    ) { i ->
                        when (val row = list.rows[i]) {
                            is RadicalRow.Heading -> Text(
                                if (state.byStrokes) strings.strokes(row.label.toInt()) else row.label,
                                Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = palette.accent,
                            )
                            is RadicalRow.Item -> {
                                val radical = row.item
                                val found = state.filed.filterValues { radical.number in it }.keys.firstOrNull { it != radical.form && it !in radical.otherForms }?.takeIf { searching }
                                RadicalRowView(radical, found, selected = open?.number == radical.number) { session.openRadical(radical.number, found, route.mode) }
                            }
                        }
                    }
                    if (list.rows.isEmpty() && (all != null || state.error)) item(key = "none", span = line) {
                        Text(
                            strings.text(if (all == null) "Unable to load the radicals" else "No radical found"),
                            Modifier.padding(vertical = 24.dp), style = MaterialTheme.typography.bodyLarge, color = palette.muted,
                        )
                    }
                }
                IndexRail(
                    position, list.stops, state.byStrokes to searching, strings.text(if (state.byStrokes) "Jump to a stroke count" else "Jump to letter"),
                    Modifier.align(Alignment.TopEnd).padding(top = 8.dp, bottom = bottom + 8.dp),
                )
            }
        }
    }
}

@Composable
private fun RadicalRowView(radical: Radical, found: String?, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (selected) palette.accentSoft else Color.Transparent).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 4.dp, vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.width(36.dp), Alignment.Center) { Text(radical.form, fontSize = 28.sp, lineHeight = 34.sp, color = palette.fg, maxLines = 1, softWrap = false) }
            Column(Modifier.weight(1f)) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(radical.reading.display) }
                        if (radical.otherForms.isNotEmpty()) withStyle(SpanStyle(color = palette.muted)) { append("  " + radical.otherForms.joinToString(" ")) }
                    },
                    style = MaterialTheme.typography.bodyLarge, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildAnnotatedString {
                        append(radical.name)
                        if (found != null) withStyle(SpanStyle(color = palette.accent)) { append("  " + strings.text("{0} is filed here", found)) }
                    },
                    style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(grouped(radical.count), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
    }
}

@Composable
private fun FindField(query: String, hint: String, onQuery: (String) -> Unit, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val focus = LocalFocusManager.current
    val style = MaterialTheme.typography.bodyLarge.copy(color = palette.fg)
    Surface(modifier.fillMaxWidth(), CircleShape, palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = palette.muted)
            BasicTextField(
                query, onQuery, Modifier.weight(1f).semantics { contentDescription = hint }, singleLine = true, textStyle = style, cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                decorationBox = { inner -> Box(Modifier.padding(vertical = 10.dp)) { if (query.isEmpty()) Text(hint, style = style, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } },
            )
            if (query.isNotEmpty()) WithTooltip(strings.text("Clear")) { IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, strings.text("Clear"), Modifier.size(20.dp), tint = palette.fg) } }
            else Box(Modifier.width(6.dp))
        }
    }
}
