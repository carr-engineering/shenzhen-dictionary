package com.szdict.app.feature.books

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.i18n.appStrings
import com.szdict.app.feature.settings.ChoiceChip
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.focusReturnsHere
import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.theme.LocalDictionaryPalette

private enum class LibrarySort(val label: String) { READ("Last read"), ADDED("Added"), TITLE("Title") }

/** Every book of the user (TXT-124): a list on phones, covers in a wide window. */
@Composable
fun LibraryScreen(session: AppSession, onBack: () -> Unit) {
    val library = remember(session) { BookLibrary.of(session) }
    LaunchedEffect(library) { library.load() }
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var sort by rememberSaveable { mutableStateOf(LibrarySort.READ) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var sheetFor by remember { mutableStateOf<String?>(null) }
    val names = library.books.associate { it.file to rememberBookNames(session, it) }
    val books = library.books
        .filter { b ->
            val q = query.trim()
            q.isEmpty() || listOf(b.title, b.author, names[b.file]?.first.orEmpty(), names[b.file]?.second.orEmpty()).any { it.contains(q, ignoreCase = true) }
        }
        .let { list ->
            when (sort) {
                LibrarySort.READ -> list.sortedWith(compareByDescending<BookRecord> { maxOf(it.opened, it.added) }.thenBy { BookSamples.rank(it.file) }.thenBy { it.file })
                LibrarySort.ADDED -> list.sortedWith(compareByDescending<BookRecord> { it.added }.thenBy { BookSamples.rank(it.file) }.thenBy { it.file })
                LibrarySort.TITLE -> list.sortedBy { names[it.file]?.first ?: it.title }
            }
        }
    val bottom = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding()

    BookDropArea(library, Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg)) {
            val wide = maxWidth >= 600.dp
            val side = if (wide) maxOf(24.dp, (maxWidth - 1080.dp) / 2) else 16.dp
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = (side - 12.dp), end = (side - 12.dp)).heightIn(min = 64.dp.growingWithText(28.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val leave = { if (searching) { searching = false; query = "" } else onBack() }
                    WithTooltip(strings.text("Back")) { IconButton(onClick = leave) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, strings.text("Back"), tint = palette.fg) } }
                    if (searching) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { focus.requestFocus() }
                        val style = MaterialTheme.typography.titleMedium.copy(color = palette.fg)
                        BasicTextField(
                            query, { query = it }, Modifier.weight(1f).padding(horizontal = 8.dp).focusRequester(focus), singleLine = true, textStyle = style, cursorBrush = SolidColor(palette.accent),
                            decorationBox = { inner -> Box { if (query.isEmpty()) Text(strings.text("Search your books"), style = style, color = palette.muted); inner() } },
                        )
                        if (query.isNotEmpty()) WithTooltip(strings.text("Clear")) { IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, strings.text("Clear"), tint = palette.fg) } }
                    } else {
                        Text(
                            strings.text("Library"), Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg,
                        )
                        WithTooltip(strings.text("Search your books")) { IconButton(onClick = { searching = true }) { Icon(Icons.Rounded.Search, strings.text("Search your books"), tint = palette.fg) } }
                    }
                }
                LazyVerticalGrid(
                    if (wide) GridCells.Adaptive(150.dp) else GridCells.Fixed(1), Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = side, end = side, bottom = bottom + 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(if (wide) 24.dp else 4.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LibrarySort.entries.forEach { option -> ChoiceChip(strings.text(option.label), selected = option == sort, onClick = { sort = option }) }
                            }
                            LibraryNotes(library, Modifier.padding(top = 4.dp, bottom = 8.dp))
                            if (books.isEmpty() && query.isNotBlank()) Text(strings.text("No book with this name"), Modifier.padding(vertical = 24.dp), color = palette.muted)
                        }
                    }
                    items(books, key = { it.file }) { book ->
                        val (title, author) = names[book.file] ?: (book.title to book.author)
                        if (wide) BookTile(session, library, book, title, author) { sheetFor = book.file }
                        else BookRow(session, library, book, title, author) { sheetFor = book.file }
                    }
                }
            }
            ExtendedFloatingActionButton(
                onClick = { adding = true }, containerColor = palette.accent, contentColor = palette.onAccent,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = bottom + 20.dp).focusReturnsHere(adding),
                icon = { Icon(Icons.Rounded.Add, null) }, text = { Text(strings.text("Add a book")) },
            )
        }
    }
    if (adding) AddBookSheet(session, library) { adding = false }
    sheetFor?.let { BookSheet(session, library, it) { sheetFor = null } }
}

@Composable
private fun MoreButton(title: String, onClick: () -> Unit) {
    val label = appStrings().text("Options for {0}", title)
    WithTooltip(label) { IconButton(onClick = onClick) { Icon(Icons.Rounded.MoreVert, label, tint = LocalDictionaryPalette.current.muted) } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(session: AppSession, library: BookLibrary, book: BookRecord, title: String, author: String, onMore: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .combinedClickable(role = Role.Button, onLongClickLabel = strings.text("About this book"), onLongClick = onMore) { session.openBook(book.file) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(title, book.color, rememberCover(library, book), Modifier.size(72.dp, 100.dp).clip(RoundedCornerShape(8.dp)))
            Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (author.isNotBlank()) Text(author, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                ProgressLine(book.progress, coverColor(book.color), palette.border)
                Text(progressLine(strings, book), style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
        }
        MoreButton(title, onMore)
    }
}

private fun progressLine(strings: com.szdict.app.i18n.AppStrings, book: BookRecord): String =
    if (book.opened == 0L) strings.text("New") else percent(book.progress) + " · " + lastRead(strings, book)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(session: AppSession, library: BookLibrary, book: BookRecord, title: String, author: String, onMore: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Column(
        Modifier.widthIn(max = 220.dp).clip(RoundedCornerShape(14.dp))
            .combinedClickable(role = Role.Button, onLongClickLabel = strings.text("About this book"), onLongClick = onMore) { session.openBook(book.file) },
    ) {
        BookCover(title, book.color, rememberCover(library, book), Modifier.fillMaxWidth().aspectRatio(0.7f).clip(RoundedCornerShape(14.dp)))
        Row(Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f).padding(start = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (author.isNotBlank()) Text(author, style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(progressLine(strings, book), style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
            MoreButton(title, onMore)
        }
        ProgressLine(book.progress, coverColor(book.color), palette.border, Modifier.padding(horizontal = 2.dp).clip(CircleShape))
    }
}
