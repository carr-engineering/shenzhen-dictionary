package com.szdict.app.feature.books

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.fadeAtTop
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val USES = listOf(1, 2, 3, 5, 10)

/** The words of a book to study (TXT-140): its numbers and the list, side by side where there is room, else on two pages. */
@Composable
fun WordsScreen(session: AppSession, file: String, list: Boolean, onBack: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val library = remember(session) { BookLibrary.of(session) }
    LaunchedEffect(library) { library.load() }
    if (!library.loaded) { Box(Modifier.fillMaxSize().background(palette.bg)); return }
    val study = remember(file, session.script, session.mode, session.dataGeneration) { BookStudy.of(session, file) }
    LaunchedEffect(study) { study.start() }
    var picking by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val numbers = study.numbers(study.chapter)
    val words = remember(numbers, study.above, study.uses) { numbers?.above(study.above, study.uses) }
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg)) {
        val wide = maxWidth >= 840.dp
        if (wide) {
            // The window grew while the list had a page of its own: the two panes hold both.
            if (list) LaunchedEffect(Unit) { onBack() }
            val side = maxOf(12.dp, (maxWidth - 1240.dp) / 2)
            Row(Modifier.fillMaxSize().padding(horizontal = side)) {
                Overview(study, numbers, null, Modifier.weight(1f).fillMaxHeight(), onBack) { picking = true }
                WordsPane(session, study, words, Modifier.weight(1f).fillMaxHeight(), null, { picking = true }, { filtering = true }) { exporting = true }
            }
        } else {
            val pane = Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize()
            if (list) WordsPane(session, study, words, pane, onBack, { picking = true }, { filtering = true }) { exporting = true }
            else Overview(study, numbers, { words?.let { session.pushBookWords(file, list = true) } }, pane, onBack) { picking = true }
        }
    }
    val sheetWide = isWideWindow()
    if (picking) ChapterPicker(study, sheetWide) { picking = false }
    if (filtering) FilterSheet(study, numbers, sheetWide) { filtering = false }
    if (exporting && words != null) ExportSheet(session, library, study, words, sheetWide) { exporting = false }
}

internal fun grouped(n: Int): String = n.toString().reversed().chunked(3).joinToString(",").reversed()
private fun percentOf(part: Int, all: Int): String = if (all == 0) "0%" else (part * 100f / all).let { if (it > 0f && it < 0.5f) "<1%" else "${it.roundToInt()}%" }
private fun tenth(a: Int, b: Int): String = if (b == 0) "0" else (a * 10f / b).roundToInt().let { "${it / 10}.${it % 10}" }

private fun levelName(strings: AppStrings, level: Int) = when (level) { in 1..6 -> "HSK $level"; 7 -> "HSK 7–9"; else -> strings.text("Not in HSK") }
private fun aboveName(strings: AppStrings, above: Int) = when (above) { 0 -> strings.text("All levels"); 7 -> strings.text("Not in HSK"); else -> strings.text("Above HSK {0}", above) }
private fun usesName(strings: AppStrings, uses: Int) = strings.text("{0}× or more", uses)
private fun placeName(strings: AppStrings, study: BookStudy, chapter: Int?) = if (chapter == null) strings.text("Whole book") else chapterName(strings, study.titles.getOrElse(chapter) { "" }, chapter)

/**
 * A bar that what scrolls below it shows through. The page has no line or shadow under it: the bar has the
 * colour of the page, so it is seen only while something is behind it.
 */
@Composable
internal fun PageBar(modifier: Modifier, onHeight: (Int) -> Unit, space: Dp = 8.dp, content: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(modifier.fillMaxWidth().onSizeChanged { onHeight(it.height) }, color = palette.bg.copy(alpha = 0.88f)) {
        Column(Modifier.statusBarsPadding().padding(vertical = space)) { content() }
    }
}

@Composable
private fun BackAndTitle(title: String, onBack: (() -> Unit)?, end: @Composable () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (onBack == null) 16.dp else 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) WithTooltip(strings.text("Back")) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, strings.text("Back"), tint = palette.fg) }
        }
        Text(title, Modifier.weight(1f).padding(end = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        end()
    }
}

/** A pill that opens a choice and names what is chosen. */
@Composable
private fun PickerPill(label: String, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(onClick, Modifier.heightIn(min = 44.dp), shape = CircleShape, color = palette.bgSoft, border = BorderStroke(1.dp, palette.border)) {
        Row(Modifier.padding(start = 16.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.widthIn(max = 140.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.padding(start = 4.dp).size(20.dp), tint = palette.fg)
        }
    }
}

/** A pill that does something: the size of a [PickerPill], in the accent colour. */
@Composable
private fun ActionPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(onClick, Modifier.heightIn(min = 44.dp).alpha(if (enabled) 1f else 0.4f).semantics { role = Role.Button }, enabled, CircleShape, palette.accentSoft) {
        Box(Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.accent, maxLines = 1)
        }
    }
}

/** While words are counted, or when the book cannot be read. */
@Composable
private fun Counting(study: BookStudy, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (study.failed) Text(strings.text("The words of this book could not be counted."), color = palette.muted, textAlign = TextAlign.Center)
        else {
            Text(strings.text("Counting the words…"), color = palette.muted, textAlign = TextAlign.Center)
            ProgressLine(if (study.titles.isEmpty()) 0f else study.done.toFloat() / study.titles.size, palette.accent, palette.border, Modifier.widthIn(max = 240.dp))
        }
    }
}

// ---- the numbers ----

@Composable
private fun Overview(study: BookStudy, numbers: StudyNumbers?, onList: (() -> Unit)?, modifier: Modifier, onBack: () -> Unit, onPick: () -> Unit) {
    val strings = appStrings()
    val density = LocalDensity.current
    var bar by remember { mutableIntStateOf(0) }
    Box(modifier) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = with(density) { bar.toDp() })
                .padding(horizontal = 16.dp).padding(bottom = navigationBottom() + 24.dp),
        ) {
            if (numbers == null) Counting(study, Modifier) else Numbers(study, numbers, onList)
        }
        PageBar(Modifier.align(Alignment.TopCenter), { bar = it }) {
            BackAndTitle(strings.text("Words to study"), onBack) { if (study.hasChapters) PickerPill(placeName(strings, study, study.chapter), onPick) }
        }
    }
}

@Composable
private fun Numbers(study: BookStudy, numbers: StudyNumbers, onList: (() -> Unit)?) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var characters by rememberSaveable { mutableStateOf(false) }
    val leaveOut = study.uses > 1
    val kinds = if (characters) numbers.characterKinds else numbers.words.size
    val once = if (characters) numbers.charactersOnce else numbers.wordsOnce
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), palette.panel, border = BorderStroke(1.dp, palette.border)) {
        // The switch at the end has room of its own above and below it.
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(strings.text("By HSK level"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Hint(strings.text(if (characters) "{0} different characters" else "{0} different words", grouped(if (leaveOut) kinds - once else kinds)))
            }
            SegmentedPillRow(listOf(strings.text("Words"), strings.text("Characters")), if (characters) 1 else 0, { characters = it == 1 }, Modifier.fillMaxWidth().padding(vertical = 12.dp), equalWidth = true, minHeight = 44.dp)
            LevelBars(
                strings.text(if (characters) "Characters by HSK level" else "Words by HSK level"),
                numbers.levels(characters, all = false), if (leaveOut) null else numbers.levels(characters, all = true),
            )
            HorizontalDivider(Modifier.padding(top = 14.dp, bottom = 4.dp), color = palette.border)
            SettingToggle(
                strings.text(if (characters) "Leave out characters used once" else "Leave out words used once"), leaveOut,
                strings.text("{0} of {1} appear only once", grouped(once), grouped(kinds)),
            ) { on -> study.uses = if (on) 2 else 1 }
        }
    }
    val count = numbers.above(study.above, study.uses).size
    if (onList != null) Button(
        onClick = onList, enabled = count > 0, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent), contentPadding = PaddingValues(start = 20.dp, end = 14.dp),
    ) {
        Text(
            when (study.above) {
                0 -> strings.text("See {0} words", grouped(count))
                7 -> strings.text("See {0} words outside HSK", grouped(count))
                else -> strings.text("See {0} words above HSK {1}", grouped(count), study.above)
            },
            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
    }
    val upTo = study.above.takeIf { it in 1..7 } ?: 3
    Text(
        strings.text(if (study.chapter == null) "Words up to HSK {0} make up {1}% of this book." else "Words up to HSK {0} make up {1}% of this chapter.", if (upTo == 7) "9" else upTo, numbers.known(upTo)),
        Modifier.fillMaxWidth().padding(vertical = 14.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = if (onList != null) TextAlign.Center else TextAlign.Start,
    )
    Text(strings.text("In numbers"), Modifier.padding(top = 4.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
    val here = strings.text(if (study.chapter == null) "in this book" else "in this chapter")
    FactRow(
        Fact(strings.text("Length"), strings.text("{0} words", grouped(numbers.wordTotal)), strings.text("{0} characters", grouped(numbers.characterTotal))),
        Fact(strings.text("Average sentence"), strings.text("{0} words", tenth(numbers.wordTotal, numbers.sentences)), strings.text("{0} characters", tenth(numbers.characterTotal, numbers.sentences))),
    )
    FactRow(
        Fact(strings.text("Different words"), grouped(numbers.words.size), here),
        Fact(strings.text("Words used more than once"), grouped(numbers.wordsRepeated), strings.text("{0} of {1}", percentOf(numbers.wordsRepeated, numbers.words.size), grouped(numbers.words.size))),
    )
    FactRow(
        Fact(strings.text("Different characters"), grouped(numbers.characterKinds), here),
        Fact(strings.text("Characters used more than once"), grouped(numbers.charactersRepeated), strings.text("{0} of {1}", percentOf(numbers.charactersRepeated, numbers.characterKinds), grouped(numbers.characterKinds))),
    )
}

private class Fact(val name: String, val value: String, val note: String)

@Composable
private fun FactRow(vararg facts: Fact) {
    val palette = LocalDictionaryPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        for (f in facts) Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
            HorizontalDivider(color = palette.border)
            Text(f.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
            Text(f.value, Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg)
            Text(f.note, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
        }
    }
}

// ---- the list ----

@Composable
private fun WordsPane(
    session: AppSession, study: BookStudy, words: List<StudyWord>?, modifier: Modifier, onBack: (() -> Unit)?,
    onPick: () -> Unit, onFilter: () -> Unit, onExport: () -> Unit,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val density = LocalDensity.current
    var bar by remember { mutableIntStateOf(0) }
    val state = rememberLazyListState()
    // Another choice of words starts at the most used one again; coming back to the page does not.
    val choice = Triple(study.chapter, study.above, study.uses)
    var shown by remember { mutableStateOf(choice) }
    LaunchedEffect(choice) { if (shown != choice) { shown = choice; state.scrollToItem(0) } }
    if (words != null) LookUpVisible(study, words, state)
    Box(modifier) {
        if (words == null) Counting(study, Modifier.padding(top = with(density) { bar.toDp() }))
        else LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = with(density) { bar.toDp() }, bottom = navigationBottom() + 24.dp)) {
            if (words.isEmpty()) item { Text(strings.text("No words like this"), Modifier.padding(16.dp), color = palette.muted) }
            itemsIndexed(words, key = { _, w -> w.text }) { i, word ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.border)
                StudyWordRow(study, word) { id -> session.openEntry(id, nested = true) }
            }
        }
        PageBar(Modifier.align(Alignment.TopCenter), { bar = it }) {
            BackAndTitle(if (words == null) "" else strings.text("{0} words", grouped(words.size)), onBack) {
                ActionPill(strings.text("Export"), enabled = !words.isNullOrEmpty(), onExport)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, top = 8.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Beside the numbers the chapter is chosen there.
                if (onBack != null && study.hasChapters) PickerPill(placeName(strings, study, study.chapter), onPick)
                PickerPill(aboveName(strings, study.above), onClick = onFilter)
                PickerPill(usesName(strings, study.uses), onClick = onFilter)
            }
        }
    }
}

/** Looks up the words on screen and the next ones; a long book has thousands. */
@Composable
private fun LookUpVisible(study: BookStudy, words: List<StudyWord>, state: LazyListState) {
    LaunchedEffect(study, words) {
        snapshotFlow { state.firstVisibleItemIndex / 20 }.collect { page ->
            val from = (page * 20 - 20).coerceIn(0, words.size)
            try {
                study.lookUp(words.subList(from, (from + 80).coerceAtMost(words.size)))
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }
}

/** TXT-142: a spelling with one reading shows it and what it means; with several it says so, for the app does not know which one is meant. */
@Composable
private fun StudyWordRow(study: BookStudy, word: StudyWord, onOpen: (Int) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val info = study.known[word.text]
    var open by rememberSaveable(word.text) { mutableStateOf(false) }
    val readings = info?.readings.orEmpty()
    val several = readings.size > 1
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth()
                .then(
                    if (readings.isEmpty()) Modifier
                    else Modifier.clickable(role = Role.Button) { if (several) open = !open else onOpen(readings[0].entryId) }
                        .semantics { if (several) stateDescription = strings.text(if (open) "Expanded" else "Collapsed") },
                )
                .padding(horizontal = 16.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Row {
                    Text(info?.headword ?: word.text, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge, color = palette.fg)
                    Text(readings.joinToString(" · ") { it.reading }, Modifier.alignByBaseline().padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (several) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(strings.text("{0} possible readings", readings.size), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, Modifier.padding(start = 2.dp).size(20.dp), tint = palette.accent)
                } else Text(readings.firstOrNull()?.meaning.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${grouped(word.count)}×", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Hint(levelName(strings, word.level))
            }
        }
        if (open && several) Row(Modifier.padding(start = 20.dp, end = 4.dp, bottom = 10.dp).height(IntrinsicSize.Min)) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(palette.border))
            Column {
                for (r in readings) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onOpen(r.entryId) }.heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(r.reading, Modifier.widthIn(min = 52.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
                    Text(r.meaning, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = palette.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---- sheets ----

/** Which part of the book the words are from (TXT-143), with how many there are to study in each. */
@Composable
private fun ChapterPicker(study: BookStudy, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    AppSheet(onDismiss, wide, strings.text("Words from"), scrolls = false) { close ->
        SheetTitle(strings.text("Words from")) { close() }
        Row(Modifier.fillMaxWidth().padding(horizontal = 26.dp).padding(bottom = 6.dp)) {
            Hint(strings.text("Chapter"), Modifier.weight(1f))
            Hint(aboveName(strings, study.above) + if (study.uses > 1) ", " + usesName(strings, study.uses) else "")
        }
        val list = rememberLazyListState(((study.chapter ?: 0) - 2).coerceAtLeast(0))
        LazyColumn(
            Modifier.weight(1f, fill = false).heightIn(max = 520.dp).fadeAtTop(palette.panel) { if (list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat() }.selectableGroup(),
            state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = sheetBottom(wide)),
        ) {
            items(study.titles.size + 1) { row ->
                val chapter = if (row == 0) null else row - 1
                val selected = chapter == study.chapter
                val numbers = study.numbers(chapter)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) palette.accentSoft else palette.panel)
                        .selectable(selected, role = Role.RadioButton) { study.chapter = chapter; close() }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Text(placeName(strings, study, chapter), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, color = if (selected) palette.accent else palette.fg, fontWeight = if (selected || row == 0) FontWeight.SemiBold else null)
                        if (chapter != null && chapter == study.here) Hint(strings.text("You are here"))
                    }
                    Text(remember(numbers, study.above, study.uses) { numbers?.above(study.above, study.uses)?.size?.let(::grouped) } ?: "…", style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                }
            }
        }
    }
}

@Composable
private fun WideButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Button(onClick, Modifier.fillMaxWidth().padding(top = 20.dp).heightIn(min = 52.dp), enabled, colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)) {
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FilterSheet(study: BookStudy, numbers: StudyNumbers?, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    AppSheet(onDismiss, wide, strings.text("Which words")) { close ->
        SheetTitle(strings.text("Which words")) { close() }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(strings.text("Above HSK level"))
            SegmentedPillRow(listOf(strings.text("All"), "1", "2", "3", "4", "5", "6", "7–9"), study.above, { study.above = it }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp)
            FieldLabel(strings.text("Used at least"), Modifier.padding(top = 10.dp))
            SegmentedPillRow(USES.map { "$it×" }, USES.indexOf(study.uses), { study.uses = USES[it] }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp)
            val count = remember(numbers, study.above, study.uses) { numbers?.above(study.above, study.uses)?.size ?: 0 }
            WideButton(strings.text("Show {0} words", grouped(count)), enabled = true) { close() }
        }
    }
}

/** TXT-144: the words of the list, as many as wanted, for a flashcard app. */
@Composable
private fun ExportSheet(session: AppSession, library: BookLibrary, study: BookStudy, words: List<StudyWord>, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var format by remember { mutableStateOf(WordFormat.ANKI) }
    var busy by remember { mutableStateOf(false) }
    val title = rememberBookNames(session, study.book).first + (study.chapter?.let { " · " + placeName(strings, study, it) } ?: "")
    // What is copied goes through the clipboard, which does not take a whole novel.
    val amounts = listOf(100, 300).filter { it < words.size } + if (format.file) words.size else minOf(words.size, WordExport.MOST_COPIED)
    var chosen by remember { mutableIntStateOf(1) }
    val at = chosen.coerceIn(amounts.indices)
    AppSheet(onDismiss, wide, strings.text("Export words")) { close ->
        SheetTitle(strings.text("Export words")) { close() }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 8.dp)) {
            if (amounts.size > 1) {
                FieldLabel(strings.text("How many, most used first"), Modifier.padding(bottom = 8.dp))
                SegmentedPillRow(amounts.map { if (it == words.size) strings.text("All {0}", grouped(it)) else grouped(it) }, at, { chosen = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp), equalWidth = true, minHeight = 48.dp)
            }
            Column(Modifier.selectableGroup()) {
                for (f in WordFormat.entries) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (f == format) palette.accentSoft else palette.panel)
                        .selectable(f == format, role = Role.RadioButton) { format = f }.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RadioButton(f == format, null, colors = RadioButtonDefaults.colors(selectedColor = palette.accent, unselectedColor = palette.muted))
                    Column {
                        Text(f.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Hint(strings.text(f.hint))
                    }
                }
            }
            WideButton(strings.text(if (format.file) "Save {0} words" else "Copy {0} words", grouped(amounts[at])), enabled = !busy) {
                busy = true
                session.scope.launch {
                    try {
                        val wanted = words.take(amounts[at])
                        study.lookUp(wanted)
                        val made = study.written(format, wanted, title)
                        if (format.file) library.shareMade(format.fileName(title), made)
                        else if (session.env.clipboard.writeText(made.decodeToString())) session.showNotice("Copied")
                        close()
                    } catch (e: CancellationException) { throw e } catch (_: Exception) { session.showNotice("The words could not be exported") } finally { busy = false }
                }
            }
        }
    }
}

@Composable
private fun navigationBottom(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
