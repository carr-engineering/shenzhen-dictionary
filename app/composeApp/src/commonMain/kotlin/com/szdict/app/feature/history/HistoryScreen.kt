package com.szdict.app.feature.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.hsk.ModeChip
import com.szdict.app.feature.search.SearchStateHolder
import com.szdict.app.feature.search.localEpochDay
import com.szdict.app.feature.settings.ReadableWidth
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppAlertDialog
import com.szdict.app.ui.kit.CountedTab
import com.szdict.app.ui.kit.CountedTabs
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.WordRow
import com.szdict.app.ui.kit.moveToPage
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.rememberStoredCards
import kotlinx.coroutines.launch

/** The heading a moment of [day] stands under, seen on [today]. */
internal fun dayHeading(day: Long, today: Long): String = when {
    day >= today -> "Today"
    day == today - 1 -> "Yesterday"
    day > today - 7 -> "Last 7 days"
    else -> "Earlier"
}

/** Past searches and opened words of one dictionary (HIST-006), the newest first, each of which can be taken out. */
@Composable
fun HistoryScreen(session: AppSession, route: DetailRoute.History, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val history = session.desk.history
    val script = settings.script(route.mode)
    val places = remember(route.key) { session.placesOf(route.key) }
    val pager = remember(places) { PagerState(places.tab) { 2 } }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { places.tab = it } }
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalReduceMotion.current
    val searches = remember(history.searches, route.mode) { history.searches.filter { it.mode == route.mode } }
    val opened = remember(history.opened, route.mode) { history.opened.filter { it.word.mode == route.mode } }
    var deleting by remember { mutableStateOf(false) }
    val today = remember(searches, opened) { localEpochDay() }
    val some = history.searches.isNotEmpty() || history.opened.isNotEmpty()
    RouteScaffold(
        strings.text("History"), onBack,
        // As on the HSK page: swiping up leaves the tabs alone on top, swiping down brings the title and the way back.
        collapsing = true,
        action = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (route.mode != session.mode) ModeChip(route.mode)
                if (some) TextButton(onClick = { deleting = true }) { Text(strings.text("Delete all"), color = palette.accent, fontWeight = FontWeight.SemiBold) }
            }
        },
        below = {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.padding(horizontal = 8.dp).then(Modifier.fillMaxWidth())) {
                    CountedTabs(
                        listOf(CountedTab(strings.text("Searches"), searches.size), CountedTab(strings.text("Words"), opened.size)),
                        selectedIndex = pager.currentPage,
                        onSelect = { page -> scope.launch { pager.moveToPage(page, reduceMotion) } },
                        indicatorPosition = { pager.currentPage + pager.currentPageOffsetFraction },
                    )
                }
            }
        },
    ) { side ->
        val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding() + LocalSheetInset.current
        HorizontalPager(pager, Modifier.fillMaxSize()) { tab ->
            LazyColumn(Modifier.fillMaxSize(), places.list(tab), contentPadding = PaddingValues(start = side, end = side, top = 12.dp, bottom = bottom + 24.dp)) {
                item("keep") { KeepHistoryToggle(session) }
                if (tab == 0) {
                    if (searches.isEmpty()) nothing(if (settings.keepHistory) "Your searches will appear here" else "New searches are not kept")
                    days(searches, today, { it.at }, { "s:" + it.text }) { _, search ->
                        HistoryRow(search.text, strings.text("Delete {0}", search.text), onDelete = { history.remove(search) }) { SearchStateHolder.of(session).searchAgain(search) }
                    }
                } else {
                    if (opened.isEmpty()) nothing(if (settings.keepHistory) "Words you open will appear here" else "New words are not kept")
                    item("cards") {}
                    days(opened, today, { it.at }, { "w:" + it.word.key.key }) { index, word ->
                        val cards = rememberStoredCards(session, route.mode, script)
                        val ids = remember(opened, session.desk.loaded) { opened.map { session.desk.entryOf(it.word) } }
                        val id = ids.getOrNull(index)
                        LaunchedEffect(cards, ids, index) { cards.need(ids, index) }
                        val selected = (session.routes.lastOrNull() as? DetailRoute.Entry)?.entryId == id && id != null
                        WordRow(word.word, cards[id], script, gone = false, selected = selected, onClick = { if (id != null) session.openEntry(id, route.mode) }) {
                            DeleteButton(strings.text("Delete {0}", word.word.simplified)) { history.remove(word) }
                        }
                    }
                }
            }
        }
    }
    if (deleting) DeleteHistoryDialog("Delete the search history?", "Every search and every opened word is removed from this device.", "Delete", onDismiss = { deleting = false }) {
        history.clear()
        deleting = false
    }
}

/** HIST-003: the switch of the page and of Settings. Turned off with a history there, it asks what becomes of that. */
@Composable
internal fun KeepHistoryToggle(session: AppSession) {
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val history = session.desk.history
    var asking by remember { mutableStateOf(false) }
    SettingToggle(strings.text("Keep search history"), settings.keepHistory, strings.text("Searches and words you open, kept on this device")) { on ->
        session.updateSettings { it.copy(keepHistory = on) }
        if (!on && (history.searches.isNotEmpty() || history.opened.isNotEmpty())) asking = true
    }
    if (asking) DeleteHistoryDialog(
        "Delete what was kept so far?", "New searches are no longer kept. The earlier ones can stay or go.", "Delete", "Keep", onDismiss = { asking = false },
    ) { history.clear(); asking = false }
}

@Composable
internal fun DeleteHistoryDialog(title: String, text: String, confirm: String, dismiss: String = "Cancel", onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    AppAlertDialog(
        onDismiss, title = { Text(strings.text(title)) }, text = { Text(strings.text(text)) },
        dismissButton = { TextButton(onDismiss) { Text(strings.text(dismiss), color = palette.accent) } },
        confirmButton = { TextButton(onConfirm) { Text(strings.text(confirm), color = palette.accent, fontWeight = FontWeight.SemiBold) } },
    )
}

private fun LazyListScope.nothing(text: String) = item("nothing") {
    val palette = LocalDictionaryPalette.current
    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.History, null, Modifier.size(40.dp), tint = palette.muted)
        Text(appStrings().text(text), Modifier.padding(top = 12.dp).fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, color = palette.muted, textAlign = TextAlign.Center)
    }
}

/** [items], newest first, under a heading for each stretch of days. */
private fun <T> LazyListScope.days(items: List<T>, today: Long, at: (T) -> Long, key: (T) -> String, row: @Composable (Int, T) -> Unit) {
    var heading: String? = null
    items.forEachIndexed { index, item ->
        val name = dayHeading(localEpochDay(at(item)), today)
        if (name != heading) {
            heading = name
            item("h:$name", contentType = "heading") {
                Text(
                    appStrings().text(name), Modifier.padding(start = 4.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = LocalDictionaryPalette.current.accent,
                )
            }
        }
        item(key(item), contentType = "row") { row(index, item) }
    }
}

@Composable
private fun HistoryRow(text: String, deleteLabel: String, onDelete: () -> Unit, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 8.dp), Alignment.CenterStart) {
                Text(text, style = MaterialTheme.typography.bodyLarge, color = palette.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            DeleteButton(deleteLabel, onDelete)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
    }
}

@Composable
internal fun DeleteButton(label: String, onDelete: () -> Unit) = WithTooltip(label) {
    IconButton(onClick = onDelete) { Icon(Icons.Rounded.Close, label, Modifier.size(20.dp), tint = LocalDictionaryPalette.current.muted) }
}
