package com.szdict.app.feature.saved

import com.szdict.core.user.wordCount
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.books.ActionRow
import com.szdict.app.feature.books.isWideWindow
import com.szdict.app.feature.entry.translateSourceTag
import com.szdict.app.feature.hsk.ListPageWidth
import com.szdict.app.feature.hsk.hskColumnCount
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.feature.pronunciation.practiceOf
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.CardAudio
import com.szdict.app.ui.kit.EntryCardView
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.NameField
import com.szdict.app.ui.kit.SaveStar
import com.szdict.app.ui.kit.SentenceActionButtons
import com.szdict.app.ui.kit.SheetTitle
import com.szdict.app.ui.kit.TonedHanziText
import com.szdict.app.ui.kit.TonedReadingText
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.WordRow
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.kit.listName
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.Saving
import com.szdict.app.user.isStandard
import com.szdict.app.user.takes
import com.szdict.core.api.EntryCard
import com.szdict.core.user.ListTakes
import com.szdict.core.user.SavedItem
import com.szdict.core.user.SavedList
import com.szdict.core.user.UserWord

/** What a list shows: one row for each card, which may stand for several saved entries, or for each sentence. */
internal sealed interface SavedRow {
    val key: String
    class Word(val card: EntryCard, val word: UserWord) : SavedRow { override val key = "w${card.dictionaryMode.ordinal}:${card.id}" }
    /** The dictionary has it no longer. */
    class Gone(val item: SavedItem) : SavedRow { override val key = "g${item.id}" }
    class Sentence(val item: SavedItem) : SavedRow { override val key = "s${item.id}" }
}

/** The rows of [items], the newest first, read a part at a time; null until the first part is there. */
@Composable
internal fun savedRows(session: AppSession, items: List<SavedItem>, most: Int = Int.MAX_VALUE, before: List<SavedRow>? = null): List<SavedRow>? {
    val settings by session.settings.collectAsState()
    val desk = session.desk
    return produceState(before, items, settings.script(com.szdict.core.api.DictMode.MANDARIN), settings.script(com.szdict.core.api.DictMode.CANTONESE), session.dataGeneration, desk.loaded) {
        if (!desk.loaded) return@produceState
        // Rows that are shown already stay until all are read: a list that grew again from its first part would lose its place.
        val inParts = value == null
        val rows = ArrayList<SavedRow>()
        val seen = HashSet<String>()
        for (part in items.sortedByDescending { it.at }.chunked(100)) {
            val cards = HashMap<Pair<com.szdict.core.api.DictMode, Int>, EntryCard>()
            for ((mode, own) in part.filter { it.word != null }.groupBy { it.mode }) {
                val ids = own.mapNotNull { desk.entryOf(it.word!!) }
                if (ids.isNotEmpty()) runCatching { session.dictionary(mode).entryCards(ids, settings.script(mode)) }.getOrNull()?.forEach { c -> for (id in c.memberIds + c.id) cards[mode to id] = c }
            }
            for (i in part) {
                val word = i.word
                val row = if (word == null) SavedRow.Sentence(i) else desk.entryOf(word)?.let { cards[i.mode to it] }?.let { SavedRow.Word(it, word) } ?: SavedRow.Gone(i)
                if (seen.add(row.key)) rows += row
            }
            if (inParts) value = rows.toList()
            if (rows.size >= most) break
        }
        value = rows
    }.value
}

internal fun countLine(session: AppSession, list: SavedList, items: List<SavedItem>, strings: AppStrings): String {
    val words = items.wordCount(session.settings.value::script)
    val sentences = items.count { it.sentence != null }
    val parts = listOfNotNull(
        if (words > 0 || (sentences == 0 && list.takes(false))) strings.text(if (words == 1) "1 word" else "{0} words", grouped(words)) else null,
        if (sentences > 0 || !list.takes(false)) strings.text(if (sentences == 1) "1 sentence" else "{0} sentences", grouped(sentences)) else null,
    )
    return parts.joinToString(" · ")
}

/** LIST-004: every list as a shelf with what was saved last. */
@Composable
fun SavedScreen(session: AppSession, route: DetailRoute.Saved, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val desk = session.desk
    var naming by remember { mutableStateOf(false) }
    val lists = desk.data.lists.sortedBy { it.position }
    val byList = remember(desk.data.items) { desk.data.items.groupBy { it.list } }
    RouteScaffold(
        strings.text("Saved"), onBack, barWidth = ListPageWidth,
        action = {
            WithTooltip(strings.text("New list")) { IconButton({ naming = true }) { Icon(Icons.Rounded.Add, strings.text("New list"), tint = palette.fg) } }
        },
    ) { _ ->
        val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding() + LocalSheetInset.current
        LazyColumn(Modifier.fillMaxSize(), remember(route.key) { session.placesOf(route.key).list() }, contentPadding = PaddingValues(top = 4.dp, bottom = bottom + 24.dp)) {
            items(lists, { it.id }) { list -> Shelf(session, list, byList[list.id].orEmpty()) }
        }
    }
    if (naming) ListNameSheet(strings.text("New list"), "", strings.text("Create"), { naming = false }) { session.openSavedList(desk.lists.create(it).id) }
}

@Composable
private fun Shelf(session: AppSession, list: SavedList, items: List<SavedItem>) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { session.openSavedList(list.id) }.heightIn(min = 52.dp).padding(horizontal = 16.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Text(listName(list, strings), Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(countLine(session, list, items, strings), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.muted)
        }
        if (items.isEmpty()) {
            Text(
                strings.text(if (list.takes(false)) "Empty. Hold the star on any word and pick this list." else "Empty. The star under a sentence saves it here."),
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted,
            )
            return@Column
        }
        val newest = remember(items) { items.sortedByDescending { it.at }.take(ShelfItems) }
        val rows = savedRows(session, newest)
        LazyRow(Modifier.fillMaxWidth().heightIn(min = 116.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows.orEmpty(), { it.key }) { row ->
                when (row) {
                    is SavedRow.Word -> Mini(138.dp, { session.openEntry(row.card.id, row.card.dictionaryMode) }) {
                        val tones = LocalDisplayPrefs.current.toneColors
                        TonedHanziText(row.card.headword, row.card.reading, tones && row.card.toneColourable, MaterialTheme.typography.titleLarge, color = palette.fg, modifier = Modifier)
                        TonedReadingText(row.card.reading, tones, MaterialTheme.typography.bodyMedium, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(row.card.definitions.firstOrNull().orEmpty(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    is SavedRow.Sentence -> Mini(222.dp, { session.openSavedList(list.id) }) {
                        Text(row.item.sentence.orEmpty(), style = MaterialTheme.typography.titleMedium, color = palette.fg, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    is SavedRow.Gone -> Mini(138.dp, { session.openSavedList(list.id) }) {
                        Text(row.item.word?.simplified.orEmpty(), style = MaterialTheme.typography.titleLarge, color = palette.fg)
                        Text(strings.text("No longer in the dictionary"), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                    }
                }
            }
        }
    }
}

private const val ShelfItems = 12

@Composable
private fun Mini(width: Dp, onClick: () -> Unit, content: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(onClick, Modifier.width(width).heightIn(min = 112.dp), shape = MaterialTheme.shapes.medium, color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) { content() }
    }
}

/** LIST-005: one list, as the cards the rest of the app shows. */
@Composable
fun SavedListScreen(session: AppSession, route: DetailRoute.SavedListPage, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val desk = session.desk
    val list = desk.data.lists.firstOrNull { it.id == route.list }
    // Deleted here, or by "Delete everything": there is nothing to show any more.
    LaunchedEffect(list == null, desk.loaded) { if (list == null && desk.loaded) onBack() }
    if (list == null) { Box(Modifier.fillMaxSize()); return }
    val items = remember(desk.data.items, list.id) { desk.data.items.filter { it.list == list.id } }
    val places = remember(route.key) { session.placesOf(route.key) }
    val rows = savedRows(session, items, before = places.rows)
    SideEffect { places.rows = rows }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val playing by session.playing.collectAsState()
    val selected = (session.routes.lastOrNull() as? DetailRoute.Entry)
    RouteScaffold(
        listName(list, strings), onBack, barWidth = ListPageWidth,
        action = { WithTooltip(strings.text("More")) { IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, strings.text("More"), tint = palette.fg) } } },
    ) { _ ->
        val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding() + LocalSheetInset.current
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                LazyVerticalStaggeredGrid(
                    StaggeredGridCells.Fixed(hskColumnCount(maxWidth.value)), Modifier.fillMaxSize(), places.grid,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom + 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item("count", span = StaggeredGridItemSpan.FullLine) {
                        Text(countLine(session, list, items, strings), Modifier.padding(start = 4.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                    }
                    if (rows != null && rows.isEmpty()) item("empty", span = StaggeredGridItemSpan.FullLine) {
                        Text(
                            strings.text(if (list.takes(false)) "Empty. Hold the star on any word and pick this list." else "Empty. The star under a sentence saves it here."),
                            Modifier.fillMaxWidth().padding(top = 48.dp), style = MaterialTheme.typography.bodyLarge, color = palette.muted, textAlign = TextAlign.Center,
                        )
                    }
                    items(rows.orEmpty(), { it.key }, { it::class }) { row ->
                        when (row) {
                            is SavedRow.Word -> EntryCardView(
                                row.card, { session.openEntry(row.card.id, row.card.dictionaryMode) },
                                selected = selected?.entryId == row.card.id && selected.mode == row.card.dictionaryMode,
                                audio = CardAudio(playing == row.card.id) { session.play(row.card.id, row.card.audio, row.card.dictionaryMode) },
                            )
                            is SavedRow.Sentence -> SentenceCard(session, row.item)
                            is SavedRow.Gone -> WordRow(row.item.word!!, null, session.script, gone = true, onClick = {}) {
                                SaveStarOut(session, row.item)
                            }
                        }
                    }
                }
            }
        }
    }
    if (menu) ListMenu(session, list, onRename = { naming = true }) { menu = false }
    if (naming) ListNameSheet(strings.text("Rename"), listName(list, strings), strings.text("Rename"), { naming = false }) { desk.lists.put(list.copy(name = it)) }
}

/** A word the dictionary lost has no card to ask; its star only takes it out. */
@Composable
private fun SaveStarOut(session: AppSession, item: SavedItem) = com.szdict.app.feature.history.DeleteButton(appStrings().text("Delete {0}", item.word?.simplified.orEmpty())) {
    val undo = session.desk.lists.remove(listOf(item))
    session.showNotice("Removed", action = "Undo", onAction = undo)
}

@Composable
private fun SentenceCard(session: AppSession, item: SavedItem) {
    val palette = LocalDictionaryPalette.current
    val text = item.sentence.orEmpty()
    val playing by session.playing.collectAsState()
    Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.medium, color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp)) {
            Text(text, style = MaterialTheme.typography.titleMedium, color = palette.fg)
            if (item.source.isNotBlank()) Text(item.source, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = palette.muted)
            SentenceActionButtons(
                enabled = true, playing = playing == item.id,
                onPlay = { session.speak(item.id, text, item.mode) },
                onTranslate = { session.env.translator.translate(text, translateSourceTag(item.mode, session.settings.value.script(item.mode))) },
                onCopy = { session.env.clipboard.writeText(text) },
                modifier = Modifier.align(Alignment.End), plain = true, onPractise = session.practiceOf(text, item.mode),
                saving = Saving(item.mode, text, sentence = text, source = item.source),
            )
        }
    }
}

@Composable
private fun ListMenu(session: AppSession, list: SavedList, onRename: () -> Unit, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val desk = session.desk.lists
    val wide = isWideWindow()
    session.settings.collectAsState().value
    AppSheet(onDismiss, wide, listName(list, strings)) { close ->
        Column(Modifier.padding(bottom = sheetBottom(wide))) {
            Column(Modifier.padding(horizontal = 24.dp)) {
                SheetTitle(listName(list, strings))
                // A sentence never becomes a flashcard.
                if (list.takes(false)) SettingToggle(strings.text("Use for flashcards"), list.feedsFlashcards, strings.text("New words of this list come into your flashcards")) { desk.put(list.copy(feedsFlashcards = it)) }
                for (sentence in listOf(false, true)) if (list.takes(sentence)) SettingToggle(
                    strings.text(if (sentence) "The star saves sentences here" else "The star saves words here"), desk.standard(sentence)?.id == list.id,
                ) { on -> if (on) desk.makeStandard(list, sentence) else desk.makeStandard(list.copy(id = 0), sentence) }
            }
            ActionRow(Icons.Outlined.Edit, strings.text("Rename"), palette.fg) { close(onRename) }
            if (!list.isStandard) ActionRow(Icons.Outlined.Delete, strings.text("Delete list"), palette.accent) {
                close {
                    val undo = desk.delete(list)
                    session.showNotice("{0} deleted", listOf(list.name), "Undo", onAction = undo)
                }
            }
        }
    }
}

@Composable
private fun ListNameSheet(title: String, name: String, action: String, onDismiss: () -> Unit, onName: (String) -> Unit) {
    val wide = isWideWindow()
    AppSheet(onDismiss, wide, title) { close ->
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = sheetBottom(wide))) {
            SheetTitle(title)
            NameField(name, action) { typed -> close { if (typed != null) onName(typed) } }
        }
    }
}
