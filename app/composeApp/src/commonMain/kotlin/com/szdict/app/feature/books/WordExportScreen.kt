package com.szdict.app.feature.books

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.core.api.UiLang
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.kit.grouped
import com.szdict.core.api.DictMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** TXT-144: the words of a book as flashcards or as a table. The first card or lines show what comes out; every choice is kept for the next time. */
@Composable
fun WordExportScreen(session: AppSession, file: String, onBack: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val library = remember(session) { BookLibrary.of(session) }
    LaunchedEffect(library) { library.load() }
    if (!library.loaded) { Box(Modifier.fillMaxSize().background(palette.bg)); return }
    val study = remember(file, session.script, session.mode, session.dataGeneration) { BookStudy.of(session, file) }
    LaunchedEffect(study) { study.start() }
    val settings by session.settings.collectAsState()
    val choice = remember(settings.wordExport) { ExportChoice.decode(settings.wordExport) }
    fun choose(next: ExportChoice) = session.updateSettings { it.copy(wordExport = next.encode()) }
    val numbers = study.numbers
    val words = remember(numbers, study.above, study.uses) { numbers?.above(study.above, study.uses) }
    // The words of the first card, and all of them where the alphabet decides, have to be looked up.
    val ordered by produceState<List<StudyWord>?>(null, study, words, choice.order, study.complete) {
        val all = words ?: return@produceState
        try {
            if (choice.order == WordOrder.READING && study.complete) study.lookUp(all)
            val known = study.known.toMap()
            val sorted = withContext(Dispatchers.Default) { WordExport.ordered(all, choice.order) { known[it.text] } }
            study.lookUp(sorted.take(LINES))
            value = sorted
        } catch (e: CancellationException) { throw e } catch (_: Exception) { value = all }
    }
    val cantonese = session.mode == DictMode.CANTONESE
    val fields = listOf(strings.text("Character"), if (cantonese) "Jyutping" else strings.text("Pinyin"), strings.text("Meaning"), strings.text("HSK level"))
    val names = ExportNames(fields, strings.text("Words"), strings.text("Not in HSK"))
    val title = rememberBookNames(session, study.book).first + (study.chapter?.let { " · " + placeName(strings, study, it) } ?: "")

    val count = words?.size ?: 0
    // What is copied goes through the clipboard, which does not take a whole novel.
    val most = if (choice.format.file) count else minOf(count, WordExport.MOST_COPIED)
    val amounts = listOf(100, 300).filter { it < most } + most
    var wanted by rememberSaveable { mutableIntStateOf(Int.MAX_VALUE) }
    val at = amounts.indexOf(wanted).takeIf { it >= 0 } ?: amounts.lastIndex
    var busy by remember { mutableStateOf(false) }
    // Not a local function handed on by name: Compose would keep the first one, and with it the choice made then.
    val export: (List<StudyWord>) -> Unit = { all ->
        busy = true
        session.scope.launch {
            try {
                val chosen = all.take(amounts[at])
                study.lookUp(chosen)
                val made = study.written(choice, chosen, title, names)
                if (choice.format.file) library.shareMade(choice.format.fileName(title, choice.csv), made)
                else if (session.env.clipboard.writeText(made.decodeToString())) session.showNotice("Copied")
            } catch (e: CancellationException) { throw e } catch (_: Exception) { session.showNotice("The words could not be exported") } finally { busy = false }
        }
    }

    val density = LocalDensity.current
    var bar by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(palette.bg)) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = with(density) { bar.toDp() }).padding(horizontal = 16.dp).padding(bottom = 8.dp),
            ) {
                val list = ordered
                if (!study.complete && !study.failed) StillCounting(study, Modifier.padding(bottom = 14.dp))
                SegmentedPillRow(WordFormat.entries.map { it.label }, choice.format.ordinal, { choose(choice.copy(format = WordFormat.entries[it])) }, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 44.dp)
                if (study.failed) Counting(study, Modifier)
                else if (list != null) Preview(study, list, choice, names, Modifier.padding(top = 14.dp, bottom = 8.dp))
                when (choice.format) {
                    WordFormat.PLECO -> Unit
                    WordFormat.SHEET -> Column {
                        WordField.entries.forEach { f -> SettingToggle(fields[f.ordinal], choice.columns[f.ordinal]) { choose(choice.with(f, it)) } }
                    }
                    else -> WordField.entries.forEach { f ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Text(fields[f.ordinal], Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = palette.fg)
                            SegmentedPillRow(
                                listOf(strings.text("Front"), if (strings.lang == UiLang.EN) "Back" else strings.text("Card back"), strings.text("Off")), choice.sides[f.ordinal].ordinal, { choose(choice.with(f, CardSide.entries[it])) },
                                Modifier.width(216.dp).semantics { contentDescription = fields[f.ordinal] }, equalWidth = true, minHeight = 44.dp,
                            )
                        }
                    }
                }
                if (choice.format == WordFormat.SHEET) Choice(strings.text("File"), listOf("Excel", "CSV"), if (choice.csv) 1 else 0) { choose(choice.copy(csv = it == 1)) }
                // Pleco reads numbers only and shows accents; Jyutping has numbers anyway.
                if (choice.format != WordFormat.PLECO && !cantonese) Choice(fields[1], listOf("xǐ huan", "xi3 huan5"), if (choice.numbers) 1 else 0) { choose(choice.copy(numbers = it == 1)) }
                Choice(strings.text("Order"), listOf(strings.text("In book"), strings.text("Most used"), "HSK", "A–Z"), choice.order.ordinal) { choose(choice.copy(order = WordOrder.entries[it])) }
                if (amounts.size > 1) Choice(strings.text("How many"), amounts.map { if (it == count) strings.text("All {0}", grouped(it)) else grouped(it) }, at) { wanted = if (it == amounts.lastIndex) Int.MAX_VALUE else amounts[it] }
            }
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = navigationBottom() + 12.dp)) {
                val list = ordered
                WideButton(strings.text(if (choice.format.file) "Save {0} words" else "Copy {0} words", grouped(amounts[at])), enabled = !busy && list != null && list.isNotEmpty() && study.complete && choice.complete) { if (list != null) export(list) }
            }
        }
        PageBar(Modifier.align(Alignment.TopCenter), { bar = it }) {
            BackAndTitle(strings.text("Export words"), onBack) { if (study.hasChapters) Hint(placeName(strings, study, study.chapter), Modifier.widthIn(max = 160.dp)) }
        }
    }
}

/** Lines of the table that are shown. */
private const val LINES = 4

@Composable
private fun Choice(label: String, options: List<String>, at: Int, onSelect: (Int) -> Unit) {
    FieldLabel(label, Modifier.padding(top = 12.dp, bottom = 6.dp))
    SegmentedPillRow(options, at, onSelect, Modifier.fillMaxWidth(), equalWidth = true, minHeight = 44.dp)
}

@Composable
private fun Preview(study: BookStudy, words: List<StudyWord>, choice: ExportChoice, names: ExportNames, modifier: Modifier) {
    val first = words.firstOrNull() ?: return
    if (choice.format == WordFormat.SHEET) { Lines(study, words.take(LINES), choice, names, modifier); return }
    // Pleco sets its cards itself; it shows accents for the numbers in the file.
    val pleco = choice.format == WordFormat.PLECO
    val front = if (pleco) listOf(WordField.CHARACTER) else choice.on(CardSide.FRONT)
    val back = if (pleco) listOf(WordField.READING, WordField.MEANING) else choice.on(CardSide.BACK)
    val shown = if (pleco) choice.copy(numbers = false) else choice
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
        for (side in listOf(front, back)) CardFace(side, first, study.known[first.text], shown, names, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun CardFace(fields: List<WordField>, word: StudyWord, info: WordInfo?, choice: ExportChoice, names: ExportNames, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    Surface(modifier.heightIn(min = 156.dp).semantics(mergeDescendants = true) { }, RoundedCornerShape(16.dp), palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.padding(12.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            for (f in fields) {
                val text = WordExport.value(f, word, info, choice, names)
                when (f) {
                    WordField.CHARACTER -> Text(text, fontSize = if (text.length <= 3) 34.sp else 24.sp, lineHeight = 42.sp, color = palette.fg, textAlign = TextAlign.Center)
                    WordField.READING -> Text(text, style = MaterialTheme.typography.bodyLarge, color = palette.accent, textAlign = TextAlign.Center)
                    WordField.MEANING -> Text(text, style = MaterialTheme.typography.bodyLarge, color = palette.fg, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    WordField.LEVEL -> Text(text, style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** The head of the table as a spreadsheet shows it. */
@Composable
private fun Lines(study: BookStudy, words: List<StudyWord>, choice: ExportChoice, names: ExportNames, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val fields = choice.columnFields
    Surface(modifier.fillMaxWidth(), RoundedCornerShape(12.dp), palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column(Modifier.clip(RoundedCornerShape(12.dp))) {
            @Composable
            fun line(name: String, texts: List<String>, head: Boolean = false, letters: Boolean = false) = Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(32.dp).fillMaxHeight().background(palette.bgSoft), contentAlignment = Alignment.Center) { Hint(name) }
                for (text in texts) {
                    VerticalDivider(Modifier.fillMaxHeight(), color = palette.border)
                    Text(
                        text, (if (letters) Modifier.background(palette.bgSoft) else Modifier).weight(1f).padding(horizontal = 8.dp, vertical = if (letters) 3.dp else 6.dp),
                        style = MaterialTheme.typography.bodySmall, color = if (letters) palette.muted else palette.fg, fontWeight = if (head) FontWeight.SemiBold else null,
                        textAlign = if (letters) TextAlign.Center else TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            line("", fields.indices.map { ('A' + it).toString() }, letters = true)
            HorizontalDivider(color = palette.border)
            line("1", fields.map { names.columns[it.ordinal] }, head = true)
            words.forEachIndexed { i, word ->
                HorizontalDivider(color = palette.border)
                line("${i + 2}", fields.map { WordExport.value(it, word, study.known[word.text], choice, names) })
            }
        }
    }
}
