package com.szdict.app.feature.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Replay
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.books.navigationBottom
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.WordRow
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.rememberStoredCards
import com.szdict.core.user.CardPlace
import com.szdict.core.user.Flashcard

private enum class Group(val title: String) { REVIEW("In review"), ASIDE("Put aside"), OUT("Not in review") }

/** CARD-005: the words of a deck with the day they come back; they can be taken out and brought back, one or several at a time. */
@Composable
fun DeckWordsScreen(session: AppSession, route: DetailRoute.DeckWords, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val desk = session.desk
    val deck = desk.cards.deck(route.deck)
    LaunchedEffect(deck == null) { if (deck == null) onBack() }
    if (deck == null) return
    val settings by session.settings.collectAsState()
    val mode = settings.dictionaryMode
    val today = desk.cards.day()
    val fed = remember(desk.data.lists, desk.data.items, desk.data.decks) { desk.cards.fed(deck) }
    // The entries behind one card have one row; those with the same characters in both scripts are it.
    val groups = remember(desk.data.cards, fed, mode) {
        desk.data.cards.filter { it.deck == deck.id && it.memory != null && it.word.mode == mode }.groupBy {
            when (it.place) { CardPlace.PUT_ASIDE -> Group.ASIDE; CardPlace.REMOVED -> Group.OUT; CardPlace.FROM_LIST -> if (it.word.key in fed) Group.REVIEW else Group.OUT; CardPlace.IN_REVIEW -> Group.REVIEW }
        }.mapValues { (_, cards) -> cards.groupBy { Triple(it.word.simplified, it.word.reading, it.memory!!.due) }.values.sortedBy { it[0].memory!!.due } }
    }
    val stored = rememberStoredCards(session, mode, settings.script(mode))
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    fun key(row: List<Flashcard>) = row[0].word.key.key
    fun takeOut(rows: List<List<Flashcard>>) {
        val undo = desk.cards.remove(rows.flatten())
        chosen = emptySet()
        session.showNotice(if (rows.size == 1) "{0} is out of the flashcards" else "{0} words are out of the flashcards", listOf(if (rows.size == 1) rows[0][0].word.simplified else grouped(rows.size)), "Undo", onAction = undo)
    }
    val picking = chosen.isNotEmpty()
    RouteScaffold(
        if (picking) strings.text("{0} chosen", chosen.size) else strings.text("Words in this deck"), { if (picking) chosen = emptySet() else onBack() },
        action = if (!picking) null else {
            { TextButton({ takeOut(groups[Group.REVIEW].orEmpty().filter { key(it) in chosen } + groups[Group.ASIDE].orEmpty().filter { key(it) in chosen }) }) { Text(strings.text("Remove"), color = palette.accent, fontWeight = FontWeight.SemiBold) } }
        },
    ) { side ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = navigationBottom() + LocalSheetInset.current + 24.dp)) {
            if (groups.isEmpty()) item("none") { Text(strings.text("No words yet"), Modifier.padding(top = 24.dp), color = palette.muted) }
            for (g in Group.entries) {
                val rows = groups[g].orEmpty()
                if (rows.isEmpty()) continue
                item("head-$g") {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 44.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Text(strings.text(g.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(grouped(rows.size), style = MaterialTheme.typography.titleMedium, color = palette.muted)
                    }
                }
                items(rows, { "$g-${key(it)}" }) { row ->
                    val ids = remember(rows) { rows.map { desk.entryOf(it[0].word) } }
                    val at = rows.indexOf(row)
                    LaunchedEffect(at, ids) { stored.need(ids, at) }
                    val card = stored[ids[at]]
                    val k = key(row)
                    val due = comesBack(row[0].memory!!.due, today, strings)
                    fun toggle() { chosen = if (k in chosen) chosen - k else chosen + k }
                    WordRow(
                        row[0].word, card, settings.script(mode), gone = ids[at] == null, selected = k in chosen, note = if (g == Group.REVIEW) due else null,
                        onClick = { if (picking && g != Group.OUT) toggle() else card?.let { session.openEntry(it.id, mode, nested = true) } },
                        onLongClick = if (g == Group.OUT) null else ::toggle,
                    ) {
                        if (!picking) {
                            if (g != Group.REVIEW) {
                                val back = strings.text("Bring {0} back", row[0].word.simplified)
                                WithTooltip(strings.text("Bring back")) { IconButton({ desk.cards.bringBack(row) }) { Icon(Icons.Rounded.Replay, back, tint = palette.accent) } }
                            }
                            if (g != Group.OUT) {
                                val out = strings.text("Remove {0} from flashcards", row[0].word.simplified)
                                WithTooltip(strings.text("Remove from flashcards")) { IconButton({ takeOut(listOf(row)) }) { Icon(Icons.Rounded.Close, out, tint = palette.muted) } }
                            }
                        }
                    }
                }
            }
        }
    }
}
