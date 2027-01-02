package com.szdict.app.feature.cards

import com.szdict.core.user.wordCount
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.books.isWideWindow
import com.szdict.app.feature.books.navigationBottom
import com.szdict.app.feature.pronunciation.practiceAvailable
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.feature.settings.SettingToggle
import com.szdict.app.feature.settings.SettingsSection
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.ListRow
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.NameField
import com.szdict.app.ui.kit.SheetTitle
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.kit.listName
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.user.AnswerWay
import com.szdict.core.user.CardFront
import com.szdict.core.user.DeckSettings
import com.szdict.core.user.MAIN_DECK
import com.szdict.core.user.NewAmong
import com.szdict.core.user.Pace
import com.szdict.core.user.ThenAlso
import com.szdict.core.user.WordOrder

/** One of several values: its name, and where it needs one a line that says what it means. */
private class Choice<T>(val value: T, val name: String, val note: String? = null)

private class Asked(val title: String, val note: String?, val at: Int, val rows: List<Pair<String, String?>>, val pick: (Int) -> Unit)

/** CARD-030: how a deck is asked, on one page. What few people change is under "More options". */
@Composable
fun CardSettingsScreen(session: AppSession, route: DetailRoute.CardSettings, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val cards = session.desk.cards
    var at by rememberSaveable { mutableStateOf(route.deck) }
    val deck = cards.deck(at)
    LaunchedEffect(deck == null) { if (deck == null) { if (cards.deck(MAIN_DECK) != null) at = MAIN_DECK else onBack() } }
    if (deck == null) return
    val level by session.settings.collectAsState()
    val s = cards.settings(deck)
    val own = cards.own(deck)
    val main = deck.id == MAIN_DECK
    val yue = session.mode == DictMode.CANTONESE
    var more by rememberSaveable { mutableStateOf(false) }
    var asked by remember { mutableStateOf<Asked?>(null) }
    var sources by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    fun set(change: (DeckSettings) -> DeckSettings) = cards.setAsking(deck.id, change)

    @Composable
    fun <T> pick(title: String, note: String?, value: T, choices: List<Choice<T>>, change: (DeckSettings, T) -> DeckSettings) {
        val now = choices.firstOrNull { it.value == value } ?: choices.first()
        val rows = choices.map { strings.text(it.name) to it.note?.let { n -> strings.text(n) } }
        ValueRow(strings.text(title), strings.text(now.name), note?.let { strings.text(it) }) {
            asked = Asked(strings.text(title), note?.let { strings.text(it) }, choices.indexOf(now), rows) { i -> set { change(it, choices[i].value) } }
        }
    }

    RouteScaffold(strings.text("Flashcard settings"), onBack) { side ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = side, end = side, top = 8.dp, bottom = navigationBottom() + LocalSheetInset.current + 32.dp),
            Arrangement.spacedBy(20.dp),
        ) {
            if (cards.decks.size > 1) SettingsSection(strings.text("Deck")) {
                ValueRow(deckName(deck, strings), "", null, menu = true) { choosing = true }
                if (!main) SettingToggle(strings.text("Same settings as {0}", cards.deck(MAIN_DECK)?.let { deckName(it, strings) }.orEmpty()), own.asMain, strings.text("Only where its words come from is its own")) { on ->
                    // Going its own way, it starts from what it had.
                    cards.set(deck.id) { o -> if (on) o.copy(asMain = true) else s.copy(ready = true, hsk = o.hsk, common = o.common, lists = o.lists, asMain = false) }
                }
            }
            Column(Modifier.fillMaxWidth()) {
                val (n, minutes) = s.load()
                Text(strings.text("About {0} cards a day, {1} minutes", n, minutes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Text(strings.text("In a few weeks, when words start to come back. {0} new words in a year.", grouped(s.fresh * 365 / 100 * 100)), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
            }
            SettingsSection(strings.text("Words")) {
                ValueRow(strings.text("Where words come from"), "", sourcesText(session, deck, strings)) { sources = true }
                if (main || !own.asMain) {
                    pick("New words a day", "Each new word comes back about ten times in the weeks after", s.fresh, listOf(0, 3, 5, 10, 15, 20, 30).map { Choice(it, if (it == 0) "None" else "$it") }) { o, v -> o.copy(fresh = v) }
                    if (more) {
                        pick("Which come first", null, s.order, listOf(Choice(WordOrder.LISTS, "Words from your lists"), Choice(WordOrder.HSK, "HSK and common words"), Choice(WordOrder.MIXED, "Mixed"))) { o, v -> o.copy(order = v) }
                        pick("Most cards in a day", "What is left over waits for the next day", s.most, listOf(0, 50, 100, 200).map { Choice(it, if (it == 0) "No limit" else "$it") }) { o, v -> o.copy(most = v) }
                        pick("Cards in one round", "Then you see how it went, and can go on", s.round, listOf(0, 10, 20, 50).map { Choice(it, if (it == 0) "All for today" else "$it") }) { o, v -> o.copy(round = v) }
                    }
                }
            }
            if (main || !own.asMain) {
                SettingsSection(strings.text("The card")) {
                    pick("The card shows", null, s.front, listOf(
                        Choice(CardFront.MEANING, "The meaning", "All meanings. You find the word"), Choice(CardFront.SOUND, "The sound", "You hear the word and answer with the characters"),
                        Choice(CardFront.CHARACTERS, "The characters", "You read the word and say or type how it sounds"),
                    )) { o, v -> o.copy(front = v, then = if (v == CardFront.CHARACTERS && o.then == ThenAlso.NOTHING) ThenAlso.PINYIN else o.then) }
                    pick("You answer by", null, s.way, waysHere(session).map { w -> Choice(w, wayName(w)) }) { o, v -> o.copy(way = v) }
                    if (s.way == AnswerWay.WRITTEN || s.way == AnswerWay.TYPED || s.front == CardFront.CHARACTERS) pick("Then also", null, s.then, listOfNotNull(
                        Choice(ThenAlso.PINYIN, if (yue) "Type the jyutping" else "Type the pinyin", "You show that you know how it sounds"),
                        Choice(ThenAlso.SAY, "Say the word", "The app listens to sounds and tones").takeIf { session.practiceAvailable() },
                        Choice(ThenAlso.NOTHING, "Nothing", "The characters are enough").takeIf { s.front != CardFront.CHARACTERS },
                    )) { o, v -> o.copy(then = v) }
                    if (s.front != CardFront.CHARACTERS) SettingToggle(strings.text("Show the number of characters"), s.length, strings.text("Helps to tell words with the same meaning apart")) { on -> set { it.copy(length = on) } }
                    if (more) {
                        SettingToggle(strings.text("Tones must be right"), s.tones, strings.text("Off: a wrong tone gives a note and still counts")) { on -> set { it.copy(tones = on) } }
                        SettingToggle(strings.text("Hear the word after the answer"), s.play) { on -> set { it.copy(play = on) } }
                    }
                }
                SettingsSection(strings.text("After a mistake you")) {
                    SettingToggle(strings.text("Pick it from four"), s.pick) { on -> set { it.copy(pick = on) } }
                    SettingToggle(strings.text("Write it"), s.write, strings.text("Stroke by stroke")) { on -> set { it.copy(write = on) } }
                    if (session.practiceAvailable()) SettingToggle(strings.text("Say it"), s.say, strings.text("Without seeing it. The app listens")) { on -> set { it.copy(say = on) } }
                    if (more) {
                        pick("The card returns", null, s.returnsLast, listOf(Choice(false, "Two cards later"), Choice(true, "At the end"))) { o, v -> o.copy(returnsLast = v) }
                        pick("A word that keeps failing", "Put aside in “Words in this deck”", s.aside, listOf(Choice(0, "Stays in"), Choice(5, "Aside after 5 misses"), Choice(8, "Aside after 8 misses"))) { o, v -> o.copy(aside = v) }
                    }
                }
                SettingsSection(strings.text("New words and repeats")) {
                    pick("How often words come back", null, s.pace, listOf(
                        Choice(Pace.LESS, "Less often", "Fewer cards a day. You forget about 2 of 10 words"), Choice(Pace.NORMAL, "Normal", "You forget about 1 of 10 words in between"),
                        Choice(Pace.MORE, "More often", "More cards a day. You forget about 1 of 20 words"),
                    )) { o, v -> o.copy(pace = v) }
                    if (more) {
                        pick("A new word", null, s.showsNew, listOf(Choice(false, "Asks first", "In case you know it already"), Choice(true, "Shows it first", "Then asks two cards later"))) { o, v -> o.copy(showsNew = v) }
                        pick("New words come", null, s.among, listOf(Choice(NewAmong.BETWEEN, "In between"), Choice(NewAmong.FIRST, "First"), Choice(NewAmong.LAST, "Last"))) { o, v -> o.copy(among = v) }
                        pick("Longest break", "Even a word you know well comes back after this time", s.longest, listOf(Choice(180, "6 months"), Choice(365, "1 year"), Choice(0, "No limit"))) { o, v -> o.copy(longest = v) }
                    }
                }
                TextButton({ more = !more }) { Text(strings.text(if (more) "Fewer options" else "More options"), style = MaterialTheme.typography.titleSmall, color = palette.accent) }
            }
            SettingsSection(strings.text("Decks"), strings.text("You practice each deck on its own. One is enough for most.")) {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { choosing = true }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Add, null, tint = palette.accent)
                    Text(strings.text("Make another deck"), style = MaterialTheme.typography.bodyLarge, color = palette.accent)
                }
                if (!main) {
                    ValueRow(strings.text("Rename"), "", null) { renaming = true }
                    Text(
                        strings.text("Delete this deck"), Modifier.fillMaxWidth().clickable(role = Role.Button) {
                            val undo = cards.delete(deck)
                            at = MAIN_DECK
                            session.showNotice("{0} deleted", listOf(deckName(deck, strings)), "Undo", onAction = undo)
                        }.heightIn(min = 48.dp).padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodyLarge, color = palette.accent,
                    )
                }
            }
        }
    }
    asked?.let { a ->
        val wide = isWideWindow()
        AppSheet({ asked = null }, wide, a.title) { close ->
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = sheetBottom(wide))) {
                SheetTitle(a.title, a.note)
                a.rows.forEachIndexed { i, (name, note) -> ListRow(name, note, i == a.at, Role.RadioButton) { close { a.pick(i) } } }
            }
        }
    }
    if (sources) SourcesSheet(session, deck.id) { sources = false }
    if (choosing) DeckSheet(session, deck.id, { choosing = false }) { at = it.id; cards.open = it.id }
    if (renaming) {
        val wide = isWideWindow()
        AppSheet({ renaming = false }, wide, strings.text("Rename")) { close ->
            Column(Modifier.padding(horizontal = 24.dp).padding(bottom = sheetBottom(wide))) {
                SheetTitle(strings.text("Rename"))
                NameField(deckName(deck, strings), strings.text("Rename")) { name -> close { if (name != null) cards.rename(deck, name) } }
            }
        }
    }
}

/** A setting with its value, which opens the choices. */
@Composable
private fun ValueRow(title: String, value: String, note: String?, menu: Boolean = false, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = palette.fg)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = palette.muted)
        }
        if (value.isNotEmpty()) Text(value, Modifier.widthIn(max = 170.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = palette.accent, textAlign = TextAlign.End)
        if (menu) Icon(Icons.Rounded.KeyboardArrowDown, null, tint = palette.muted)
    }
}

/** CARD-002: where the new words of a deck come from. */
@Composable
private fun SourcesSheet(session: AppSession, deckId: Long, onDismiss: () -> Unit) {
    val strings = appStrings()
    val cards = session.desk.cards
    val deck = cards.deck(deckId) ?: return
    val s = cards.own(deck)
    val settings by session.settings.collectAsState()
    val level = settings.hskLevel
    val wide = isWideWindow()
    AppSheet(onDismiss, wide, strings.text("Where words come from")) { _ ->
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = sheetBottom(wide))) {
            SheetTitle(strings.text("Where words come from"), if (level == 0) strings.text("You start from zero") else strings.text("You know up to {0}", hskLevelLabel(level)))
            SettingToggle(
                strings.text("HSK words"), s.hsk,
                if (level >= 6) strings.text("{0}, the most used first", hskLevelLabel(7)) else strings.text("{0} now, then {1} and so on", hskLevelLabel(level + 1), hskLevelLabel(level + 2)),
            ) { on -> cards.set(deckId) { it.copy(hsk = on) } }
            SettingToggle(strings.text("Common words"), s.commonOn(level), strings.text("The most used words you don’t know, also outside HSK")) { on -> cards.set(deckId) { it.copy(common = on) } }
            for (list in cards.lists) {
                val n = session.desk.data.items.filter { it.list == list.id }.wordCount(session.settings.value::script)
                val by = cards.feeds(list)
                val count = strings.text(if (n == 1) "1 word" else "{0} words", grouped(n))
                SettingToggle(listName(list, strings), by?.id == deckId, if (by != null && by.id != deckId) strings.text("{0}, now in {1}", count, deckName(by, strings)) else count) { on -> cards.feed(list, if (on) deckId else null) }
            }
        }
    }
}
