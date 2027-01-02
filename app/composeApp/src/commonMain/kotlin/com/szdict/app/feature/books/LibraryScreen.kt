package com.szdict.app.feature.books

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.i18n.appStrings
import com.szdict.app.feature.settings.ChoiceChip
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.bleedHorizontally
import com.szdict.app.ui.kit.focusReturnsHere
import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.kit.grouped

private enum class LibrarySort(val label: String) { READ("Last read"), ADDED("Added"), TITLE("Title") }

/** Every book of the user (TXT-124): a list on phones, covers in a wide window. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(session: AppSession, onBack: () -> Unit) {
    val library = remember(session) { BookLibrary.of(session) }
    LaunchedEffect(library) { library.load() }
    LaunchedEffect(library.loaded, library.books.size) { if (library.loaded) library.countWordsToStudy() }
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
            val density = LocalDensity.current
            // The height it will have, until it is measured: the list must not move after its first frame.
            val expected = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 64.dp.growingWithText(28.dp)
            var bar by remember { mutableIntStateOf(with(density) { expected.roundToPx() }) }
            LazyVerticalGrid(
                if (wide) GridCells.Adaptive(150.dp) else GridCells.Fixed(1), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = side, top = with(density) { bar.toDp() }, end = side, bottom = bottom + 96.dp),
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
            val closeSearch = { searching = false; query = "" }
            BackHandler(enabled = searching) { closeSearch() }
            PageBar(Modifier.align(Alignment.TopCenter), { bar = it }, space = 0.dp) {
                TitleOrSearch(
                    strings.text("Library"), strings.text("Search your books"), searching, query, { query = it }, onSearch = { searching = true },
                    onBack = { if (searching) closeSearch() else onBack() }, modifier = Modifier.fillMaxWidth().padding(horizontal = side - 12.dp),
                )
            }
            ExtendedFloatingActionButton(
                onClick = { adding = true }, shape = CircleShape, containerColor = palette.accent, contentColor = palette.onAccent,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = side, bottom = bottom + 20.dp).focusReturnsHere(adding),
                icon = { Icon(Icons.Rounded.Add, strings.text("Add a book")) }, text = { Text(strings.text("Add a book")) },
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
            verticalAlignment = if (book.chinese) Alignment.Top else Alignment.CenterVertically,
        ) {
            BookCover(title, book.color, rememberCover(library, book), Modifier.size(72.dp, 100.dp).clip(RoundedCornerShape(8.dp)), titled = book.untitledPicture)
            Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (author.isNotBlank()) Text(author, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                ProgressLine(book.progress, palette.accent, palette.border)
                Text(progressLine(strings, book), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                if (book.chinese) StudyLine(session, book, title)
            }
        }
        MoreButton(title, onMore)
    }
}

/** The way to the words of a book, with how many there are to study once they are counted (TXT-146). */
@Composable
private fun StudyLine(session: AppSession, book: BookRecord, title: String, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val count = book.wordsToStudy(BookStudy.studyLevel(settings)) ?: 0
    val label = when (count) {
        0 -> strings.text("Words to study")
        1 -> strings.text("1 word to study")
        else -> strings.text("{0} words to study", grouped(count))
    }
    Row(
        // The ripple reaches past the text, which stays in line with the title.
        modifier.bleedHorizontally(8.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) { session.openBookWords(book.file, null) }
            .semantics { contentDescription = "$label: $title" }
            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.School, null, Modifier.size(20.dp), tint = palette.accent)
        Text(
            label, Modifier.weight(1f, fill = false).padding(start = 8.dp, end = 2.dp).clearAndSetSemantics {},
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = palette.accent, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = palette.accent)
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
        BookCover(title, book.color, rememberCover(library, book), Modifier.fillMaxWidth().aspectRatio(0.7f).clip(RoundedCornerShape(14.dp)), titled = book.untitledPicture)
        Row(Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f).padding(start = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (author.isNotBlank()) Text(author, style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(progressLine(strings, book), style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
            MoreButton(title, onMore)
        }
        // Clear of the tile's rounded corners, which would cut its ends off.
        ProgressLine(book.progress, palette.accent, palette.border, Modifier.padding(start = 2.dp, top = 6.dp, end = 2.dp, bottom = if (book.chinese) 2.dp else 12.dp))
        if (book.chinese) StudyLine(session, book, title, Modifier.padding(start = 2.dp))
    }
}
