package com.szdict.app.feature.books

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.BookContent
import com.szdict.app.feature.books.format.Sections
import com.szdict.app.feature.conversion.ConversionDialog
import com.szdict.app.feature.conversion.ConversionPair
import com.szdict.app.feature.conversion.ConversionRules
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppDialog
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.Script
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The details of a book (TXT-121): "Add this book?" with everything already filled in for one that was just
 * read, or the same fields for a book of the library. Nothing is saved before the button.
 */
@Composable
fun BookDetailsScreen(session: AppSession, file: String?, onBack: () -> Unit) {
    val library = remember(session) { BookLibrary.of(session) }
    val new = library.pending.takeIf { file == null }
    // Both stay while the page slides away.
    val original = remember(file) { new?.record ?: file?.let(library::find) }
    val added = remember(file) { new }
    val leave = { if (file == null) library.dismissPending(); onBack() }
    if (original == null) {
        // A link into the past (the browser's back button): there is nothing to add any more.
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val scope = rememberCoroutineScope()
    val settings by session.settings.collectAsState()
    var record by remember(file) { mutableStateOf(original) }
    var picture by remember(file) { mutableStateOf<ByteArray?>(null) }
    var pictureShown by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    var asking by remember { mutableStateOf(false) }
    val fileCover by produceState<ByteArray?>(added?.content?.cover, file) { if (file != null) value = library.fileCover(file) }
    val fileCoverShown by produceState<ImageBitmap?>(null, fileCover) { value = fileCover?.let { withContext(Dispatchers.Default) { decodePicture(it, 700) } } }
    val storedCover = if (file != null) rememberCover(library, original) else null
    val shownPicture = when (record.cover) {
        CoverKind.TITLE -> null
        CoverKind.FILE -> fileCoverShown
        CoverKind.PICTURE -> pictureShown ?: storedCover
    }
    val colors by produceState(listOf(record.color), fileCover, picture) {
        val found = (picture ?: fileCover)?.let { coverColors(it) }.orEmpty()
        value = (listOf(original.color) + found + COVER_COLORS).distinct().take(5)
    }
    // The title as it will be shown, so that what is edited is what is seen.
    val names = rememberBookNames(session, original.copy(target = record.target, source = record.source))
    var title by remember(file) { mutableStateOf(original.title) }
    var author by remember(file) { mutableStateOf(original.author) }
    val shownTitle = if (title == original.title) names.first else title
    val shownAuthor = if (author == original.author) names.second else author

    fun finish() {
        val done = record.copy(title = title.trim().ifBlank { original.title }, author = author.trim())
        if (file == null) {
            val book = added ?: return
            library.confirm(book, done, picture) { stored ->
                onBack()
                session.openBook(stored.file)
            }
        } else {
            picture?.takeIf { done.cover == CoverKind.PICTURE }?.let { library.setPicture(file, it) }
            library.update(file) { now -> done.copy(place = now.place, progress = now.progress, opened = now.opened, levels = now.levels, section = now.section, repeated = now.repeated, otherwiseKnown = now.otherwiseKnown) }
            if (done.section != original.section) session.scope.launch { library.divide(file, done.section) }
            library.save()
            BookReader.openOne(file)?.refresh()
            onBack()
        }
    }

    val bottom = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding()
    RouteScaffold(strings.text(if (file == null) "Add this book?" else "Edit details"), leave) { side ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = side, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        BookCover(shownTitle, record.color, shownPicture, Modifier.size(if (wide) 180.dp else 128.dp, if (wide) 252.dp else 180.dp).clip(RoundedCornerShape(14.dp)), titled = record.untitledPicture)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            FieldLabel(strings.text("Cover"))
                            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (fileCover != null) CoverOption(strings.text("From the book"), record.cover == CoverKind.FILE) { record = record.copy(cover = CoverKind.FILE) }
                                CoverOption(strings.text("Title only"), record.cover == CoverKind.TITLE) { record = record.copy(cover = CoverKind.TITLE) }
                                CoverOption(strings.text("Choose a picture"), record.cover == CoverKind.PICTURE) {
                                    scope.launch {
                                        val bytes = library.pickPicture() ?: return@launch
                                        val image = withContext(Dispatchers.Default) { decodePicture(bytes, 700) }
                                        if (image == null) { session.showNotice("This picture can't be opened"); return@launch }
                                        picture = bytes
                                        pictureShown = image
                                        record = record.copy(cover = CoverKind.PICTURE, color = coverColors(bytes).firstOrNull() ?: record.color)
                                    }
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FieldLabel(strings.text("Color"), Modifier.weight(1f))
                        Row(Modifier.selectableGroup()) {
                            colors.forEachIndexed { i, color ->
                                ColorDot(color, strings.text("Color {0}", i + 1), record.color == color) { record = record.copy(color = color) }
                            }
                        }
                    }
                    val titleField: @Composable (Modifier) -> Unit = { m -> DetailField(strings.text("Title"), shownTitle, m) { title = it } }
                    val authorField: @Composable (Modifier) -> Unit = { m -> DetailField(strings.text("Author"), shownAuthor, m) { author = it } }
                    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { titleField(Modifier.weight(1f)); authorField(Modifier.weight(1f)) }
                    else { titleField(Modifier.fillMaxWidth()); authorField(Modifier.fillMaxWidth()) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FieldLabel(strings.text("Language"))
                        SegmentedPillRow(
                            listOf(strings.text("Chinese"), strings.text("English")), if (record.chinese) 0 else 1,
                            { record = record.copy(chinese = it == 0) }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
                        )
                        Hint(strings.text("Sets the voice that reads the book aloud."))
                    }
                    if (record.source != null || record.chinese) ScriptChoice(session, record) { source, target -> record = record.copy(source = source, target = target) }
                    val whole by produceState(added?.content, file) { if (file != null) value = library.whole(file) }
                    whole?.takeIf(Sections::canCut)?.let { SectionChoice(it, record.section) { record = record.copy(section = it) } }
                    HskChart(if (record.chinese) record.levels else emptyList())
                    Spacer(Modifier.height(4.dp))
                }
                Box(Modifier.fillMaxWidth().background(palette.bg).padding(start = side, end = side, top = 8.dp, bottom = 16.dp + bottom)) {
                    Button(
                        onClick = { if (file == null && library.canChooseFolder && library.folderLabel == null && !settings.bookFolderAsked) asking = true else finish() },
                        enabled = !library.adding, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    ) {
                        if (library.adding) CircularProgressIndicator(Modifier.size(20.dp), color = palette.muted, strokeWidth = 2.dp)
                        else Text(strings.text(if (file == null) "Add and read" else "Save"), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
    if (asking) FolderQuestion(
        onChoose = {
            asking = false
            session.updateSettings { it.copy(bookFolderAsked = true) }
            library.chooseFolder { chosen -> if (chosen) finish() }
        },
        onKeep = {
            asking = false
            session.updateSettings { it.copy(bookFolderAsked = true) }
            finish()
        },
        onDismiss = { asking = false },
    )
}

/** TXT-125: asked once, with the first book. */
@Composable
private fun FolderQuestion(onChoose: () -> Unit, onKeep: () -> Unit, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    AppDialog(onDismiss) {
        Surface(Modifier.widthIn(max = 420.dp), MaterialTheme.shapes.extraLarge, palette.panel, palette.fg) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings.text("Where should your books be kept?"), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Text(
                    strings.text("In a folder you choose, you can see and copy the files yourself, and they stay if you delete the app."),
                    style = MaterialTheme.typography.bodyLarge, color = palette.muted,
                )
                Spacer(Modifier.height(4.dp))
                Button(onChoose, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)) {
                    Text(strings.text("Choose a folder"))
                }
                OutlinedButton(onKeep, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.accent), border = BorderStroke(1.dp, palette.border)) {
                    Text(strings.text("Keep them inside the app"))
                }
            }
        }
    }
}

/**
 * Simplified or Traditional (TXT-123), the user's own script to begin with, and every conversion the app has
 * behind "All options". A choice that is what the app would do by itself keeps following the app's script.
 */
@Composable
internal fun ScriptChoice(session: AppSession, book: BookRecord, onChange: (ScriptVariant?, ScriptVariant?) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val mode = settings.dictionaryMode
    var options by remember { mutableStateOf(false) }
    val source = book.source ?: ConversionRules.assumedSource(null, settings.script)
    val pair = book.copy(source = source).conversion(settings.script, mode)
    val shown = pair?.target ?: source
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(strings.text("Script"))
        SegmentedPillRow(
            listOf(strings.text("Simplified"), strings.text("Traditional")), if (shown.isSimplified) 0 else 1,
            { index ->
                val simplified = index == 0
                if (simplified != shown.isSimplified) {
                    val own = simplified == (settings.script == Script.SIMPLIFIED)
                    onChange(source, if (own) null else if (source.isSimplified == simplified) source else ConversionRules.defaultTarget(source, mode))
                }
            },
            Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Hint(
                if (pair == null) strings.text("As in the file: {0}", strings.text(source.label))
                else strings.text("The file is in {0}. The app converts it to {1}.", strings.text(source.label), strings.text(shown.label)),
                Modifier.weight(1f),
            )
            TextButton(onClick = { options = true }) { Text(strings.text("All options"), color = palette.accent) }
        }
    }
    if (options) ConversionDialog(
        initial = pair ?: ConversionPair(source, ConversionRules.defaultTarget(source, mode)), mode = mode,
        onDismiss = { options = false },
        onConvert = { from, to -> options = false; onChange(from, to) },
    )
}

/** TXT-150: how long a section of a text without chapters is, and how many that makes. */
@Composable
private fun SectionChoice(book: BookContent, section: Int, onChange: (Int) -> Unit) {
    val strings = appStrings()
    val count by produceState<Int?>(null, book, section) { value = null; value = withContext(Dispatchers.Default) { Sections.cut(book, section).chapters.size } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(strings.text("Characters in a section"))
        SegmentedPillRow(
            Sections.LENGTHS.map { if (it == 0) strings.text("Whole text") else grouped(it) }, Sections.LENGTHS.indexOf(section).coerceAtLeast(0), { onChange(Sections.LENGTHS[it]) },
            Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp,
        )
        Hint(
            if (section == 0) strings.text("This text has no chapters. In sections, it is easier to take up again, and words count as read after each one.")
            else count?.let { strings.text("{0} sections", grouped(it)) } ?: "…",
        )
    }
}

@Composable
internal fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = LocalDictionaryPalette.current.fg)
}

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = LocalDictionaryPalette.current.muted)
}

@Composable
private fun CoverOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Box(
        Modifier.fillMaxWidth().clip(CircleShape).background(if (selected) palette.accentSoft else palette.bgSoft)
            .border(1.dp, if (selected) palette.accent else palette.border, CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) palette.accent else palette.muted) }
}

@Composable
private fun ColorDot(color: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Box(
        Modifier.size(48.dp).clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(38.dp).border(2.dp, if (selected) palette.fg else Color.Transparent, CircleShape).padding(4.dp).background(coverColor(color), CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = Color.White) }
    }
}

@Composable
private fun DetailField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(label)
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = label },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.fg), cursorBrush = SolidColor(palette.accent), maxLines = 3,
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.bgSoft).border(1.dp, palette.border, RoundedCornerShape(12.dp))
                        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) { inner() }
            },
        )
    }
}
