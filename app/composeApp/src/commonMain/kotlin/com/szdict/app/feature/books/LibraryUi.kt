package com.szdict.app.feature.books

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.BookProblem
import com.szdict.app.feature.conversion.ConversionPair
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.app.feature.search.localEpochDay
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppAlertDialog
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.focusReturnsHere
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlinx.coroutines.CancellationException

/** Chinese books of Project Gutenberg. It opens in the browser: the app itself makes no connection (PROD-070). */
internal const val GUTENBERG_URL = "https://www.gutenberg.org/browse/languages/zh"

/** A window with room for dialogs in place of bottom sheets. */
@Composable
internal fun isWideWindow(): Boolean = LocalWindowInfo.current.containerDpSize.width >= 600.dp

/** Title and author of [book] in the script it is read in (TXT-123). */
@Composable
internal fun rememberBookNames(session: AppSession, book: BookRecord): Pair<String, String> {
    val pair = book.conversion(session.script, session.mode)
    var names by remember(book.title, book.author, pair) { mutableStateOf(NameCache.get(book, pair)) }
    LaunchedEffect(book.title, book.author, pair) {
        if (names == null && pair != null) names = NameCache.convert(session, book, pair)
    }
    return names ?: (book.title to book.author)
}

private object NameCache {
    private val known = HashMap<Triple<String, String, ConversionPair?>, Pair<String, String>>()
    fun get(book: BookRecord, pair: ConversionPair?): Pair<String, String>? =
        if (pair == null) book.title to book.author else known[Triple(book.title, book.author, pair)]

    suspend fun convert(session: AppSession, book: BookRecord, pair: ConversionPair): Pair<String, String> {
        val converted = try {
            ScriptConverters.get(session.env).convert(book.title + "\n" + book.author, pair.source, pair.target).text.split('\n')
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return book.title to book.author }
        return (converted[0] to converted.getOrElse(1) { book.author }).also { known[Triple(book.title, book.author, pair)] = it }
    }
}

/** "Today", "3 days ago"… or "New" for a book that was never opened. */
internal fun lastRead(strings: AppStrings, book: BookRecord): String {
    if (book.opened == 0L) return strings.text("New")
    val days = (localEpochDay() - localEpochDay(book.opened)).coerceAtLeast(0)
    return when {
        days == 0L -> strings.text("Today")
        days == 1L -> strings.text("Yesterday")
        days < 14 -> strings.text("{0} days ago", days)
        days < 60 -> strings.text("{0} weeks ago", days / 7)
        else -> strings.text("{0} months ago", days / 30)
    }
}

/** The books at the top of the Reading page (TXT-120): the last ones read, one tap away. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun LibraryShelf(session: AppSession, modifier: Modifier = Modifier) {
    val library = remember(session) { BookLibrary.of(session) }
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    LaunchedEffect(library) { library.load() }
    var adding by remember { mutableStateOf(false) }
    var sheetFor by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                strings.text("Library"), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg,
            )
            val addLabel = strings.text("Add a book")
            WithTooltip(addLabel) {
                IconButton(onClick = { adding = true }, Modifier.focusReturnsHere(adding)) { Icon(Icons.Rounded.Add, addLabel, tint = palette.accent) }
            }
            TextButton(onClick = session::openLibrary) { Text(strings.text("See all"), color = palette.accent) }
        }
        Spacer(Modifier.height(4.dp))
        BookDropArea(library, Modifier.fillMaxWidth()) {
            val books = library.recent.take(12)
            BoxWithConstraints(Modifier.fillMaxWidth().height(SHELF_HEIGHT)) {
                val item = if (maxWidth < 600.dp) minOf(172.dp, maxWidth * 0.46f) else 168.dp
                if (books.isNotEmpty()) key(books.size) {
                    val state = rememberCarouselState { books.size }
                    HorizontalMultiBrowseCarousel(
                        state, preferredItemWidth = item, itemSpacing = 8.dp,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), modifier = Modifier.fillMaxSize(),
                    ) { index ->
                        val book = books.getOrNull(index) ?: return@HorizontalMultiBrowseCarousel
                        val (title, author) = rememberBookNames(session, book)
                        val spoken = listOf(title, author, percent(book.progress)).filter { it.isNotBlank() }.joinToString(", ")
                        Box(
                            Modifier.fillMaxSize().maskClip(RoundedCornerShape(20.dp))
                                .semantics(mergeDescendants = true) { contentDescription = spoken }
                                .combinedClickable(
                                    role = Role.Button, onLongClickLabel = strings.text("About this book"), onLongClick = { sheetFor = book.file },
                                ) { session.openBook(book.file) },
                        ) { ShelfCover(title, author, book.progress, book.color, rememberCover(library, book), item, { carouselItemDrawInfo.maskRect }, titled = book.untitledPicture) }
                    }
                } else if (library.loaded) {
                    Box(
                        Modifier.padding(horizontal = 16.dp).fillMaxSize().clip(RoundedCornerShape(20.dp)).background(palette.bgSoft)
                            .clickable(role = Role.Button) { adding = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Add, null, tint = palette.accent)
                            Text(strings.text("Add a book"), color = palette.fg, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
        LibraryNotes(library, Modifier.padding(horizontal = 16.dp).padding(top = 8.dp))
    }
    if (adding) AddBookSheet(session, library) { adding = false }
    sheetFor?.let { BookSheet(session, library, it) { sheetFor = null } }
}

private val SHELF_HEIGHT = 240.dp

/** What the library has to say under the books: files being read, a folder that is gone, how to begin. */
@Composable
internal fun LibraryNotes(library: BookLibrary, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val style = MaterialTheme.typography.bodySmall
    when {
        library.adding -> Column(modifier.fillMaxWidth()) {
            Text(strings.text("Reading the book…"), style = style, color = palette.muted)
            LinearProgressIndicator(Modifier.padding(top = 6.dp).fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
        }
        library.folderMissing -> Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(strings.text("The folder with your books cannot be opened any more."), Modifier.weight(1f), style = style, color = palette.fg)
            TextButton(onClick = { library.chooseFolder() }) { Text(strings.text("Choose a folder"), color = palette.accent) }
        }
        library.loaded && library.books.isNotEmpty() && library.removedSamples.isEmpty() && library.books.all { it.isSample && it.opened == 0L } ->
            Text(strings.text("Three classics to start with. Tap + to add your own books."), modifier, style = style, color = palette.muted)
    }
    library.problem?.let { ProblemDialog(it) { library.problem = null } }
}

@Composable
private fun ProblemDialog(problem: BookLibrary.AddProblem, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.text("This book can't be opened")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(problem.fileName, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(strings.text(problemText(problem.problem)), style = MaterialTheme.typography.bodyLarge)
            }
        },
        dismissButton = {},
        confirmButton = { TextButton(onClick = onDismiss) { Text(strings.text("OK"), color = palette.accent) } },
    )
}

/** TXT-113: what is in the way, and what would open the book. */
internal fun problemText(problem: BookProblem): String = when (problem) {
    BookProblem.LOCKED_ADOBE -> "The shop encrypted this book for Adobe Digital Editions, so only apps with its key can open it."
    BookProblem.LOCKED_APPLE -> "Apple encrypted this book, so only Apple Books can open it."
    BookProblem.LOCKED_PASSWORD -> "This book is encrypted for a library or shop app, so only that app can open it."
    BookProblem.LOCKED_KINDLE -> "This is a Kindle book. The app reads EPUB, Markdown and text files."
    BookProblem.LOCKED -> "This book is encrypted, so only the app of the shop that sold it can open it."
    BookProblem.PDF -> "PDF pages have a fixed layout that cannot be read aloud or looked up well. Look for an EPUB of the same book."
    BookProblem.FIXED_LAYOUT -> "The pages of this book are pictures with a fixed layout, such as a comic. The app reads books made of text."
    BookProblem.UNSUPPORTED -> "The app reads EPUB, Markdown and text files."
    BookProblem.DAMAGED -> "The file is damaged or incomplete. Download it again and try once more."
    BookProblem.EMPTY -> "There is no text in this file."
    BookProblem.TOO_LARGE -> "The file is too large, or there is no room left to save it."
}

/** The title row of a sheet with its close button. */
@Composable
internal fun SheetTitle(title: String, action: (@Composable () -> Unit)? = null, onClose: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg)
        action?.invoke()
        WithTooltip(strings.text("Close")) { IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, strings.text("Close"), tint = palette.fg) } }
    }
}

/** Where books come from (TXT-120). */
@Composable
internal fun AddBookSheet(session: AppSession, library: BookLibrary, onDismiss: () -> Unit) {
    val strings = appStrings()
    AppSheet(onDismiss, isWideWindow(), strings.text("Add a book")) { close ->
        SheetTitle(strings.text("Add a book")) { close() }
        AddRow(Icons.Outlined.UploadFile, strings.text("Choose a file"), strings.text("EPUB, Markdown or text")) { close { library.pick() } }
        AddRow(Icons.Outlined.Public, strings.text("Browse Project Gutenberg"), strings.text("Free classics in Chinese, in your browser. Open the downloaded file with this app.")) {
            close { session.env.links.open(GUTENBERG_URL) }
        }
        if (library.removedSamples.isNotEmpty()) {
            val names = library.removedSamples.map { rememberBookNames(session, it).first }
            AddRow(Icons.Outlined.AutoStories, strings.text("Bring back the sample books"), names.joinToString(" · ")) { close { library.restoreSamples() } }
        }
        if (library.canChooseFolder) {
            val label = library.folderLabel
            if (label == null) AddRow(Icons.Outlined.FolderOpen, strings.text("Bring back books from a folder"), strings.text("After reinstalling the app")) { close { library.chooseFolder() } }
            else AddRow(Icons.Outlined.FolderOpen, strings.text("Change the books folder"), strings.text("Your books are in {0}", label)) { close { library.chooseFolder() } }
        }
    }
}

@Composable
private fun AddRow(icon: ImageVector, title: String, supporting: String, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Row(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).background(palette.accentSoft, CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = palette.accent) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = palette.fg)
            Text(supporting, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
        }
    }
}

/** What there is to know about a book and to do with it (TXT-124). */
@Composable
internal fun BookSheet(session: AppSession, library: BookLibrary, file: String, onDismiss: () -> Unit) {
    val book = library.find(file) ?: return
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var confirming by remember { mutableStateOf(false) }
    LaunchedEffect(file) { library.countWords(file) }
    val (title, author) = rememberBookNames(session, book)
    if (confirming) {
        AppAlertDialog(
            onDismissRequest = { confirming = false; onDismiss() },
            title = { Text(strings.text(if (book.isSample) "Remove {0} from the library?" else "Delete {0}?", title)) },
            text = {
                Text(
                    strings.text(
                        when {
                            book.isSample -> "It comes with the app. Tap + to bring it back, with your reading place."
                            library.folderLabel != null -> "The file is deleted from your books folder too, and your reading place is lost."
                            else -> "The file is deleted from the app, and your reading place is lost."
                        },
                    ),
                )
            },
            dismissButton = { TextButton(onClick = { confirming = false; onDismiss() }) { Text(strings.text("Cancel"), color = palette.accent) } },
            confirmButton = {
                TextButton(onClick = { library.delete(file); onDismiss() }) { Text(strings.text(if (book.isSample) "Remove" else "Delete"), color = palette.accent, fontWeight = FontWeight.SemiBold) }
            },
        )
        return
    }
    // The question comes once the sheet has slid out.
    var asking by remember { mutableStateOf(false) }
    AppSheet({ if (asking) confirming = true else onDismiss() }, isWideWindow(), title) { close ->
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp)) {
            BookCover(title, book.color, rememberCover(library, book), Modifier.size(60.dp, 84.dp).clip(RoundedCornerShape(8.dp)), titled = book.untitledPicture)
            Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (author.isNotBlank()) Text(author, style = MaterialTheme.typography.bodyLarge, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (book.opened == 0L) strings.text("New") else strings.text("{0} read", percent(book.progress)) + " · " + lastRead(strings, book),
                    style = MaterialTheme.typography.bodyMedium, color = palette.muted,
                )
            }
            WithTooltip(strings.text("Close")) { IconButton(onClick = { close() }) { Icon(Icons.Rounded.Close, strings.text("Close"), tint = palette.fg) } }
        }
        if (book.chinese) HskChart(book.levels, Modifier.padding(horizontal = 24.dp).padding(top = 16.dp))
        Spacer(Modifier.height(12.dp))
        if (book.chinese) ActionRow(Icons.Outlined.School, strings.text("Words to study"), palette.fg) { close { session.openBookWords(file, null) } }
        ActionRow(Icons.Outlined.Edit, strings.text("Edit details"), palette.fg) { close { session.openBookDetails(file) } }
        ActionRow(Icons.Outlined.IosShare, strings.text("Share the file"), palette.fg) { close { library.share(file) } }
        if (book.isSample) ActionRow(Icons.Outlined.RemoveCircleOutline, strings.text("Remove from library"), palette.accent) { asking = true; close() }
        else ActionRow(Icons.Outlined.DeleteOutline, strings.text("Delete book"), palette.accent) { asking = true; close() }
    }
}

@Composable
internal fun ActionRow(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = color)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

/** Takes files dropped on [content] and says so while they hang over it (TXT-120). */
@Composable
internal fun BookDropArea(library: BookLibrary, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    var hovering by remember { mutableStateOf(false) }
    Box(modifier.bookDropTarget(onHover = { hovering = it }, onDrop = { hovering = false; library.add(it) })) {
        content()
        if (hovering) Box(
            Modifier.matchParentSize().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(palette.accentSoft.copy(alpha = 0.94f))
                .then(Modifier.dashedBorder(palette.accent)),
            contentAlignment = Alignment.Center,
        ) { Text(strings.text("Drop to add to your library"), style = MaterialTheme.typography.titleMedium, color = palette.accent) }
    }
}
