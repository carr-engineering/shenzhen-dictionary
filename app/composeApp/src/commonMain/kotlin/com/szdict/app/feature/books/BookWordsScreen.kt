package com.szdict.app.feature.books

import com.szdict.app.benchmark.ProbeReady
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.WordsPage
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.KnownTick
import com.szdict.app.ui.kit.readingProgress
import com.szdict.app.user.Marked
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.fadeAtTop
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.kit.grouped
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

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
    val onExport = { session.pushBookWords(file, WordsPage.EXPORT) }
    val numbers = study.numbers
    ProbeReady("bookwords", numbers != null)
    val words = remember(numbers, study.showing, study.uses) { numbers?.let(study::listed) }
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg)) {
        val wide = maxWidth >= 840.dp
        if (wide) {
            // The window grew while the list had a page of its own: the two panes hold both.
            if (list) LaunchedEffect(Unit) { onBack() }
            val side = maxOf(12.dp, (maxWidth - 1240.dp) / 2)
            Row(Modifier.fillMaxSize().padding(horizontal = side)) {
                Overview(session, study, numbers, null, onExport, Modifier.weight(1f).fillMaxHeight(), onBack) { picking = true }
                WordsPane(session, study, words, Modifier.weight(1f).fillMaxHeight(), null, { picking = true }, { filtering = true }, onExport)
            }
        } else {
            val pane = Modifier.align(Alignment.TopCenter).widthIn(max = 720.dp).fillMaxSize()
            if (list) WordsPane(session, study, words, pane, onBack, { picking = true }, { filtering = true }, onExport)
            else Overview(session, study, numbers, { words?.let { session.pushBookWords(file, WordsPage.LIST) } }, onExport, pane, onBack) { picking = true }
        }
    }
    val sheetWide = isWideWindow()
    if (picking) ChapterPicker(session, study, sheetWide) { picking = false }
    if (filtering) FilterSheet(session, study, sheetWide) { filtering = false }
}

private fun percentOf(part: Int, all: Int): String = if (all == 0) "0%" else (part * 100f / all).let { if (it > 0f && it < 0.5f) "<1%" else "${it.roundToInt()}%" }
private fun tenth(a: Int, b: Int): String = if (b == 0) "0" else (a * 10f / b).roundToInt().let { "${it / 10}.${it % 10}" }

internal fun levelName(strings: AppStrings, level: Int) = when (level) { in 1..6 -> "HSK $level"; 7 -> "HSK 7–9"; else -> strings.text("Not in HSK") }
internal fun stateName(strings: AppStrings, state: WordState) = strings.text(when (state) { WordState.NEW -> "New words"; WordState.LEARNING -> "Learning"; WordState.KNOWN -> "Known" })
private fun showingName(strings: AppStrings, session: AppSession, showing: Set<WordState>): String {
    val offered = offeredStates(session)
    return if (showing.containsAll(offered)) strings.text("All words") else offered.filter { it in showing }.joinToString(", ") { stateName(strings, it) }
}
/** On the web only the HSK level says what is known: nothing is being learned. */
internal fun offeredStates(session: AppSession): List<WordState> = WordState.entries.filter { it != WordState.LEARNING || session.desk.keepsLearning }
private fun usesName(strings: AppStrings, uses: Int) = strings.text("{0}× or more", uses)
internal fun placeName(strings: AppStrings, study: BookStudy, chapter: Int?) = if (chapter == null) strings.text("Whole book") else chapterName(strings, study.titles.getOrElse(chapter) { "" }, chapter)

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
internal fun BackAndTitle(title: String, onBack: (() -> Unit)?, end: @Composable () -> Unit) {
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
internal fun Counting(study: BookStudy, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (study.failed) Text(strings.text("The words of this book could not be counted."), color = palette.muted, textAlign = TextAlign.Center)
        else {
            Text(strings.text("Counting the words…"), color = palette.muted, textAlign = TextAlign.Center)
            ProgressLine(study.progress, palette.accent, palette.border, Modifier.widthIn(max = 240.dp))
        }
    }
}

/** Over the numbers and the list of a book while the rest of it is counted: they grow with every chapter (TXT-145). */
@Composable
internal fun StillCounting(study: BookStudy, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Hint(if (study.hasChapters) strings.text("Counted {0} of {1} chapters", grouped(study.done), grouped(study.titles.size)) else strings.text("Counting the words…"))
        ProgressLine(study.progress, palette.accent, palette.border)
    }
}

// ---- the numbers ----

@Composable
private fun Overview(session: AppSession, study: BookStudy, numbers: StudyNumbers?, onList: (() -> Unit)?, onExport: () -> Unit, modifier: Modifier, onBack: () -> Unit, onPick: () -> Unit) {
    val strings = appStrings()
    val density = LocalDensity.current
    var bar by remember { mutableIntStateOf(0) }
    Box(modifier) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = with(density) { bar.toDp() })
                .padding(horizontal = 16.dp).padding(bottom = navigationBottom() + 24.dp),
        ) {
            if (numbers == null) Counting(study, Modifier)
            else {
                if (!study.complete && !study.failed) StillCounting(study, Modifier.padding(top = 4.dp, bottom = 14.dp))
                study.counts(study.chapter)?.let { KnownCard(session, study, it) }
                Numbers(study, numbers, onList)
                FlashcardsCard(study, numbers, onExport)
            }
        }
        PageBar(Modifier.align(Alignment.TopCenter), { bar = it }) {
            BackAndTitle(strings.text("Words to study"), onBack) { if (study.hasChapters) PickerPill(placeName(strings, study, study.chapter), onPick) }
        }
    }
}

/** TXT-148: how much of the text the user can read, and the words behind it. */
@Composable
private fun KnownCard(session: AppSession, study: BookStudy, counts: WordCounts) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp)) {
        Text(
            strings.text(if (study.chapter == null) "You know {0}% of the words in this book" else "You know {0}% of the words in this chapter", counts.known),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg,
        )
        ProgressLine(counts.known / 100f, palette.accent, palette.border, Modifier.padding(top = 12.dp, bottom = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            for (state in offeredStates(session).asReversed()) Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                Text(grouped(counts.of(state)), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Text(strings.text(when (state) { WordState.KNOWN -> "known"; WordState.LEARNING -> "learning"; WordState.NEW -> "new" }), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
            }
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
    val count = study.toStudy(study.chapter) ?: 0
    if (onList != null) Button(
        onClick = onList, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent), contentPadding = PaddingValues(start = 20.dp, end = 14.dp),
    ) {
        Text(
            strings.text(if (WordState.KNOWN in study.showing) "See {0} words" else "See {0} words to study", grouped(count)),
            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
    }
    Text(strings.text("In numbers"), Modifier.padding(top = 24.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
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

/** TXT-147: the words of the book are a deck waiting to be made. It shows the first cards. */
@Composable
private fun FlashcardsCard(study: BookStudy, numbers: StudyNumbers, onExport: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val words = remember(numbers, study.showing, study.uses) { study.listed(numbers) }
    if (words.isEmpty()) return
    // Long words do not fit on a card this small.
    val top = remember(words) { (words.asSequence().filter { it.text.length <= 2 }.take(3).toList() + words.take(3)).distinct().take(3) }
    LaunchedEffect(study, top) { try { study.lookUp(top) } catch (e: CancellationException) { throw e } catch (_: Exception) { } }
    Surface(onExport, Modifier.fillMaxWidth().padding(top = 16.dp).semantics(mergeDescendants = true) { role = Role.Button }, shape = RoundedCornerShape(20.dp), color = palette.accent, contentColor = palette.onAccent) {
        Row(Modifier.heightIn(min = 124.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(138.dp, 124.dp).clearAndSetSemantics { }) {
                top.asReversed().forEachIndexed { i, word ->
                    val at = i + 3 - top.size
                    Surface(
                        Modifier.offset(x = (14 + 22 * at).dp, y = listOf(24, 20, 22)[at].dp).size(66.dp, 84.dp).rotate(listOf(-10f, -1f, 8f)[at]),
                        RoundedCornerShape(9.dp), palette.panel, contentColor = palette.fg, shadowElevation = 3.dp,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val text = study.known[word.text]?.headword ?: word.text
                            // A picture of a card: it does not grow with the text size.
                            Text(text, fontSize = with(LocalDensity.current) { (if (text.length <= 2) 22 else 15).dp.toSp() }, maxLines = 1)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).padding(start = 4.dp, top = 12.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(strings.text(if (study.chapter == null) "Flashcards for this book" else "Flashcards for this chapter"), style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, lineHeight = 24.sp), fontWeight = FontWeight.Bold)
                Text(
                    strings.text("{0} words", grouped(words.size)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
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
    val choice = Triple(study.chapter, study.showing, study.uses)
    var shown by remember { mutableStateOf(choice) }
    LaunchedEffect(choice) { if (shown != choice) { shown = choice; state.scrollToItem(0) } }
    if (words != null) LookUpVisible(study, words, state)
    // While chapters come in, words move up and down: a list that is at its top stays there.
    val last = remember { arrayOf(words) }
    SideEffect { if (last[0] !== words) { last[0] = words; if (state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) state.requestScrollToItem(0) } }
    Box(modifier) {
        if (words == null) Counting(study, Modifier.padding(top = with(density) { bar.toDp() }))
        else LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = with(density) { bar.toDp() }, bottom = navigationBottom() + 24.dp)) {
            if (!study.complete && !study.failed) item { StillCounting(study, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (words.isEmpty()) item { Text(strings.text("No words like this"), Modifier.padding(16.dp), color = palette.muted) }
            itemsIndexed(words, key = { _, w -> w.text }) { i, word ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.border)
                StudyWordRow(session, study, word) { id -> session.openEntry(id, nested = true) }
            }
        }
        PageBar(Modifier.align(Alignment.TopCenter), { bar = it }) {
            BackAndTitle(if (words == null) "" else strings.text("{0} words", grouped(words.size)), onBack) {
                ActionPill(strings.text("Export"), enabled = !words.isNullOrEmpty() && study.complete, onExport)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, top = 8.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Beside the numbers the chapter is chosen there.
                if (onBack != null && study.hasChapters) PickerPill(placeName(strings, study, study.chapter), onPick)
                PickerPill(showingName(strings, session, study.showing), onClick = onFilter)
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
private fun StudyWordRow(session: AppSession, study: BookStudy, word: StudyWord, onOpen: (Int) -> Unit) {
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
                .padding(start = 16.dp, end = if (session.desk.keepsLearning && !several) 8.dp else 16.dp, top = 9.dp, bottom = 9.dp),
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
                readings.singleOrNull()?.marked?.let { ReadingProgress(session, it) }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${grouped(word.count)}×", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Hint(levelName(strings, word.own ?: 8))
            }
            // A spelling with several readings has a tick for each of them, where they are listed.
            if (session.desk.keepsLearning) readings.singleOrNull()?.marked?.let { KnownTick(session, it) }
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
                    if (session.desk.keepsLearning) r.marked?.let { KnownTick(session, it) }
                }
            }
        }
    }
}

/** "Read 4 times, 6 to go" under a word that is being learned. */
@Composable
internal fun ReadingProgress(session: AppSession, word: Marked) {
    val knowledge = session.desk.knowledge(word.mode)
    val points = word.words.minOfOrNull(knowledge::points) ?: 0
    if (points > 0 && !knowledge.verdict(word.words, word.level).known) Hint(readingProgress(points, knowledge.enough, appStrings()))
}

// ---- sheets ----

/** Which part of the book the words are from (TXT-143), with how many there are to study in each. */
@Composable
private fun ChapterPicker(session: AppSession, study: BookStudy, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    AppSheet(onDismiss, wide, strings.text("Words from"), scrolls = false) { close ->
        SheetTitle(strings.text("Words from")) { close() }
        Row(Modifier.fillMaxWidth().padding(horizontal = 26.dp).padding(bottom = 6.dp)) {
            Hint(strings.text("Chapter"), Modifier.weight(1f))
            Hint(showingName(strings, session, study.showing) + if (study.uses > 1) ", " + usesName(strings, study.uses) else "")
        }
        val list = rememberLazyListState(((study.chapter ?: 0) - 2).coerceAtLeast(0))
        LazyColumn(
            Modifier.weight(1f, fill = false).heightIn(max = 520.dp).fadeAtTop(palette.panel) { if (list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat() }.selectableGroup(),
            state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = sheetBottom(wide)),
        ) {
            items(study.titles.size + 1) { row ->
                val chapter = if (row == 0) null else row - 1
                val selected = chapter == study.chapter
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) palette.accentSoft else palette.panel)
                        .selectable(selected, role = Role.RadioButton) { study.chapter = chapter; close() }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Text(placeName(strings, study, chapter), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, color = if (selected) palette.accent else palette.fg, fontWeight = if (selected || row == 0) FontWeight.SemiBold else null)
                        if (chapter != null && chapter == study.here) Hint(strings.text("You are here"))
                    }
                    Text(study.toStudy(chapter)?.let(::grouped) ?: "…", style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                }
            }
        }
    }
}

@Composable
internal fun WideButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Button(onClick, Modifier.fillMaxWidth().padding(top = 20.dp).heightIn(min = 52.dp), enabled, colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)) {
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun FilterSheet(session: AppSession, study: BookStudy, wide: Boolean, onDismiss: () -> Unit) {
    val strings = appStrings()
    AppSheet(onDismiss, wide, strings.text("Which words")) { close ->
        SheetTitle(strings.text("Which words")) { close() }
        Column(Modifier.padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (state in offeredStates(session)) SettingToggle(
                stateName(strings, state), state in study.showing,
                study.counts(study.chapter)?.let { strings.text("{0} words", grouped(it.of(state))) },
                // One of them stays on: a list of nothing says nothing.
            ) { on -> (if (on) study.showing + state else study.showing - state).let { if (it.any(offeredStates(session)::contains)) study.showing = it } }
            FieldLabel(strings.text("Used at least"), Modifier.padding(top = 10.dp))
            SegmentedPillRow(STUDY_USES.map { "$it×" }, STUDY_USES.indexOf(study.uses), { study.uses = STUDY_USES[it] }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 48.dp)
            val count = study.toStudy(study.chapter) ?: 0
            WideButton(strings.text("Show {0} words", grouped(count)), enabled = true) { close() }
        }
    }
}

@Composable
internal fun navigationBottom(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
