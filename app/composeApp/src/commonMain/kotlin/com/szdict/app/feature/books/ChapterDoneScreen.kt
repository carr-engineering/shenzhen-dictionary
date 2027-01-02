package com.szdict.app.feature.books

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.Sections
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.CardMarks
import com.szdict.app.ui.kit.ListRow
import com.szdict.app.ui.kit.NewListRow
import com.szdict.app.ui.kit.SheetTitle
import com.szdict.app.ui.kit.WordRow
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.kit.listName
import com.szdict.app.ui.kit.marked
import com.szdict.app.ui.kit.readingProgress
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.MetWord
import com.szdict.app.user.takes
import com.szdict.core.user.Met
import com.szdict.core.user.SavedList

/** KNOW-012: the words of the chapter that was just finished, by what reading it changed. */
@Composable
fun ChapterDoneScreen(session: AppSession, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val desk = session.desk
    // Kept while the page slides away, also after Undo.
    val done = remember { desk.reading.done }
    if (done == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val reader = done.reader
    val title = reader.titles.getOrElse(done.chapter) { "" }
    val section = Sections.numberOf(title) != null
    val groups = remember(done) { Met.entries.associateWith { m -> done.words.filter { it.met == m } } }
    var whole by remember { mutableStateOf(emptySet<Met>()) }
    var adding by remember { mutableStateOf<List<MetWord>?>(null) }
    RouteScaffold(
        strings.text(if (section) "Section completed" else "Chapter completed"), onBack,
        action = if (done.undo == null) null else {
            { TextButton({ desk.reading.undo(); onBack() }) { Text(strings.text("Undo"), color = palette.accent, fontWeight = FontWeight.SemiBold) } }
        },
    ) { side ->
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = side, end = side, top = 8.dp, bottom = 24.dp)) {
                item("title") {
                    Column(Modifier.padding(bottom = 4.dp)) {
                        Text(chapterName(strings, title, done.chapter), style = MaterialTheme.typography.titleMedium, color = palette.fg)
                        if (done.undo == null) Text(
                            strings.text("You completed this text today. From tomorrow you can mark it as reread, and its words count again."), Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.bodyMedium, color = palette.muted,
                        )
                    }
                }
                if (done.words.isEmpty()) item("none") { Text(strings.text("No words like this"), Modifier.padding(top = 16.dp), color = palette.muted) }
                for ((met, words) in groups) if (words.isNotEmpty()) group(session, met, words, met in whole, { whole = whole + met }) { adding = words }
            }
            val last = done.chapter >= reader.titles.lastIndex
            Box(Modifier.fillMaxWidth().padding(start = side, end = side, bottom = navigationBottom() + 12.dp)) {
                WideButton(strings.text(if (last) "Back to the book" else if (section) "Next section" else "Next chapter"), enabled = true) {
                    if (!last) reader.open(BookPlace(done.chapter + 1))
                    onBack()
                }
            }
        }
    }
    adding?.let { AddAllSheet(session, it) { adding = null } }
}

private fun LazyListScope.group(session: AppSession, met: Met, words: List<MetWord>, whole: Boolean, onWhole: () -> Unit, onAdd: () -> Unit) {
    // Of the words that were known before, only the number is news.
    val shown = if (whole) words else if (met == Met.KNOWN) emptyList() else words.take(FIRST)
    item("head-$met") {
        val strings = appStrings()
        val palette = LocalDictionaryPalette.current
        Row(Modifier.fillMaxWidth().padding(top = 20.dp).heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(
                strings.text(when (met) { Met.NEW -> "New words"; Met.AGAIN -> "Seen again"; Met.NOW_KNOWN -> "Now known"; Met.KNOWN -> "Already known" }),
                Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg,
            )
            Text(grouped(words.size), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = palette.muted)
            TextButton(onAdd) { Text(strings.text("Add all to a list"), color = palette.accent) }
        }
    }
    items(shown, { "$met-${it.card.id}" }) { w ->
        val strings = appStrings()
        val mark = w.card.marked()
        val knowledge = session.desk.knowledge(mark.mode)
        val points = mark.words.minOfOrNull(knowledge::points) ?: 0
        val note = if (met == Met.AGAIN && points > 0 && !knowledge.verdict(mark.words, mark.level).known) readingProgress(points, knowledge.enough, strings) else null
        WordRow(w.words.first(), w.card, session.script, gone = false, { session.openEntry(w.card.id, w.card.dictionaryMode, nested = true) }, note = note) { CardMarks(w.card) }
    }
    if (shown.size < words.size) item("more-$met") {
        val palette = LocalDictionaryPalette.current
        Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onWhole).heightIn(min = 48.dp).padding(horizontal = 4.dp), Alignment.CenterStart) {
            Text(appStrings().text(if (met == Met.KNOWN) "Show them" else "Show all {0}", grouped(words.size)), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.accent)
        }
    }
}

private const val FIRST = 8

/** LIST-008: a group of words into a list; the ones it has are not added twice. */
@Composable
internal fun AddAllSheet(session: AppSession, words: List<MetWord>, onDismiss: () -> Unit) {
    val strings = appStrings()
    val desk = session.desk.lists
    val wide = isWideWindow()
    val title = strings.text(if (words.size == 1) "Save 1 word" else "Save {0} words", grouped(words.size))
    fun add(list: SavedList) {
        // A card may stand for several entries: what counts for the user is the card.
        val before = words.count { list.id in desk.listsWith(it.card.dictionaryMode, it.card.memberIds + it.card.id) }
        val undo = desk.add(words.flatMap { it.words }, list.id)
        session.showNotice(if (words.size - before == 1) "1 word saved in {1}" else "{0} words saved in {1}", listOf(grouped(words.size - before), listName(list, strings)), "Undo", onAction = undo)
    }
    AppSheet(onDismiss, wide, title) { close ->
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = sheetBottom(wide))) {
            SheetTitle(title)
            val standard = desk.standard(false)
            for (list in desk.all.filter { it.takes(false) }.sortedByDescending { it.id == standard?.id }) {
                ListRow(listName(list, strings), if (list.id == standard?.id) strings.text("The star saves here") else null, false, Role.Button) { close { add(list) } }
            }
            NewListRow { name -> close { add(desk.create(name)) } }
        }
    }
}
