package com.szdict.app.feature.cards

import com.szdict.core.user.wordCount
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.WideButton
import com.szdict.app.feature.books.isWideWindow
import com.szdict.app.feature.handwriting.HandwritingPlatform
import com.szdict.app.feature.pronunciation.practiceAvailable
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.ListRow
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.NameField
import com.szdict.app.ui.kit.SheetTitle
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.kit.listName
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.DeckToday
import com.szdict.core.user.AnswerWay
import com.szdict.core.user.Deck
import com.szdict.core.user.MAIN_DECK
import com.szdict.core.user.cardsPerDay

internal fun deckName(deck: Deck, strings: AppStrings): String = deck.name.ifBlank { strings.text("My deck") }

internal fun wayName(way: AnswerWay): String = when (way) { AnswerWay.WRITTEN -> "Writing"; AnswerWay.TYPED -> "Typing"; AnswerWay.SAID -> "Speaking"; AnswerWay.TURNED -> "Turning the card" }
private fun wayNote(way: AnswerWay): String = when (way) { AnswerWay.WRITTEN -> "With your finger, as on paper"; AnswerWay.TYPED -> "With the Chinese keyboard"; AnswerWay.SAID -> "As often as you need"; AnswerWay.TURNED -> "You judge yourself" }

/** The ways to answer that this device has for the dictionary in use. */
internal fun waysHere(session: AppSession): List<AnswerWay> =
    listOfNotNull(AnswerWay.WRITTEN.takeIf { HandwritingPlatform.of(session.env) != null }, AnswerWay.TYPED, AnswerWay.SAID.takeIf { session.practiceAvailable() }, AnswerWay.TURNED)

/** Where the words of [deck] come from, in a few words. */
internal fun sourcesText(session: AppSession, deck: Deck, strings: AppStrings): String {
    val cards = session.desk.cards
    val s = cards.settings(deck)
    val level = session.settings.value.hskLevel
    val names = cards.listsOf(deck).map { listName(it, strings) } +
        listOfNotNull(hskLevelLabel((level + 1).coerceAtMost(7)).takeIf { s.hsk }, strings.text("Common words").takeIf { s.commonOn(level) })
    return when {
        names.isEmpty() -> strings.text("Nothing yet")
        names.size > 3 -> strings.text("{0} and {1} more", names.take(2).joinToString(", "), names.size - 2)
        names.size == 1 -> names[0]
        else -> strings.text("{0} and {1}", names.dropLast(1).joinToString(", "), names.last())
    }
}

/** What each deck has for today, read again when anything it depends on changes. */
@Composable
internal fun rememberToday(session: AppSession, deck: Deck?): DeckToday? {
    val desk = session.desk
    val settings by session.settings.collectAsState()
    val knowledge = desk.knowledge(settings.dictionaryMode)
    return produceState<DeckToday?>(null, deck, desk.loaded, knowledge, desk.data.cards, desk.data.items, desk.data.lists, settings.hskLevel, settings.dictionaryMode, settings.script, session.dataGeneration) {
        if (!desk.loaded || deck == null) return@produceState
        value = try { desk.cards.today(deck, settings.dictionaryMode) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { value }
    }.value?.takeIf { it.deck.id == deck?.id }
}

/** The Flashcards destination (CARD-001): what is to do today, and what was done. */
@Composable
fun CardsScreen(session: AppSession, modifier: Modifier = Modifier) {
    val desk = session.desk
    val deck = desk.cards.deck(desk.cards.open) ?: desk.cards.deck(MAIN_DECK)
    Box(modifier.fillMaxSize().background(LocalDictionaryPalette.current.bg), Alignment.TopCenter) {
        if (!desk.loaded || deck == null) return@Box
        if (deck.id == MAIN_DECK && !desk.cards.own(deck).ready) FirstPage(session, deck) else DeckPage(session, deck)
    }
}

@Composable
private fun DeckPage(session: AppSession, deck: Deck) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val cards = session.desk.cards
    val today = rememberToday(session, deck)
    var choosing by remember { mutableStateOf(false) }
    val many = cards.decks.size > 1
    LaunchedEffect(Unit) { runCatching { cards.answers() } }
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.TopCenter) {
        val low = maxHeight - WindowInsets.statusBars.asPaddingValues().calculateTopPadding() - 56.dp < 420.dp
        // A phone on its side: one over the other, the button would be below the edge.
        val beside = maxWidth >= if (low) 520.dp else 700.dp
        val bottom = LocalSheetInset.current + 24.dp
        val answers = cards.answered
        val own = remember(session.desk.data.cards, deck.id) { session.desk.data.cards.filter { it.deck == deck.id }.mapTo(HashSet()) { it.word.key } }
        val perDay = remember(answers, own) { cardsPerDay(answers.orEmpty().filter { it.word in own }) }
        // The title and its button are the top of the page and leave with it, under the status bar (GLB-071).
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 1000.dp).fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Row(
                        (if (many) Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { choosing = true } else Modifier).heightIn(min = 48.dp).semantics { heading() },
                        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
                    ) {
                        Text(if (many) deckName(deck, strings) else strings.text("Flashcards"), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (many) Icon(Icons.Rounded.KeyboardArrowDown, strings.text("Choose a deck"), tint = palette.muted)
                    }
                }
                val set = strings.text("Flashcard settings")
                WithTooltip(set) { IconButton({ session.openCardSettings(deck.id) }) { Icon(Icons.Rounded.Tune, set, tint = palette.muted) } }
            }
            if (beside) Row(Modifier.widthIn(max = 1000.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = if (low) 0.dp else 32.dp, bottom = bottom), Arrangement.spacedBy(if (low) 24.dp else 40.dp)) {
                Column(Modifier.weight(1f)) { Stack(session, deck, today, low) }
                Column(Modifier.weight(1f), Arrangement.spacedBy(16.dp)) { ProgressBox(perDay, cards.day()); DeckLinks(session, deck) }
            } else Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom), Arrangement.spacedBy(24.dp)) {
                Stack(session, deck, today, low = false)
                ProgressBox(perDay, cards.day())
                DeckLinks(session, deck)
            }
        }
    }
    if (choosing) DeckSheet(session, deck.id, { choosing = false }) { cards.open = it.id }
}

/** The pile of today with its one button. */
@Composable
private fun Stack(session: AppSession, deck: Deck, today: DeckToday?, low: Boolean) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val cards = session.desk.cards
    val left = today?.left ?: 0
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.padding(vertical = if (low) 8.dp else 20.dp), Alignment.Center) {
            val size = if (low) Modifier.size(120.dp, 116.dp) else Modifier.size(164.dp, 184.dp)
            if (left > 1) for (turn in listOf(-7f, 4.5f)) Box(size.rotate(turn).clip(shape).background(palette.bgSoft).border(1.dp, palette.border, shape))
            Column(size.clip(shape).background(palette.panel).border(1.dp, palette.border, shape), Arrangement.Center, Alignment.CenterHorizontally) {
                if (today != null) {
                    Text(grouped(left), style = if (low) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayLarge, fontWeight = FontWeight.SemiBold, color = palette.accent)
                    Text(strings.text("to go today"), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                }
            }
        }
        val round = today?.round
        val line = when {
            today == null -> ""
            today.begun -> strings.text("{0} of {1} right so far. Your place is kept.", round!!.done.size, round.all)
            left > 0 -> listOfNotNull(
                today.again.size.takeIf { it > 0 }?.let { strings.text("{0} to look at again", it) }, today.fresh.size.takeIf { it > 0 }?.let { strings.text("{0} new", it) },
            ).ifEmpty { listOf(strings.text("{0} to go", left)) }.joinToString(strings.text(", "))
            today.hasCards -> strings.text("Done for today")
            else -> strings.text("No words yet. Save words to a list, or choose more sources.")
        }
        Text(line, style = MaterialTheme.typography.bodyLarge, color = palette.fg, textAlign = TextAlign.Center)
        Text(strings.text("From {0}", sourcesText(session, deck, strings)), Modifier.padding(top = 2.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = TextAlign.Center)
        if (today != null) Box(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            val open = { session.openCards() }
            when {
                left > 0 -> WideButton(strings.text(if (today.begun) "Go on" else "Start"), !cards.starting) { cards.start(deck, opened = open) }
                round != null && round.done.isNotEmpty() || today.hasCards -> WideButton(strings.text("Practice again"), !cards.starting) { cards.start(deck, practice = true, opened = open) }
                else -> WideButton(strings.text("Choose where words come from"), true) { session.openCardSettings(deck.id) }
            }
        }
    }
}

@Composable
private fun DeckLinks(session: AppSession, deck: Deck) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val count = remember(session.desk.data.cards, deck.id) { session.desk.data.cards.count { it.deck == deck.id && it.memory != null } }
    if (count == 0) return
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(palette.panel).border(1.dp, palette.border, MaterialTheme.shapes.large).clickable(role = Role.Button) { session.openDeckWords(deck.id) }
            .heightIn(min = 56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(strings.text("Words in this deck"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = palette.fg)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.muted)
    }
}

/** CARD-006: the decks, each with its own cards and its own place, and a new one. */
@Composable
internal fun DeckSheet(session: AppSession, at: Long, onDismiss: () -> Unit, onPick: (Deck) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val cards = session.desk.cards
    val wide = isWideWindow()
    var naming by remember { mutableStateOf(false) }
    AppSheet(onDismiss, wide, strings.text("Decks")) { close ->
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = sheetBottom(wide))) {
            SheetTitle(strings.text("Decks"), strings.text("You practice each deck on its own."))
            for (deck in cards.decks) {
                val today = rememberToday(session, deck)
                val left = today?.left
                val note = listOfNotNull(sourcesText(session, deck, strings), left?.let { if (it > 0) strings.text("{0} to go", it) else strings.text(if (today.hasCards) "Done" else "No words yet") }).joinToString(" · ")
                ListRow(deckName(deck, strings), note, deck.id == at, Role.RadioButton) { close { onPick(deck) } }
            }
            if (naming) NameField("", strings.text("Create")) { name -> if (name != null) { val made = cards.create(name); close { onPick(made); session.openCardSettings(made.id) } } else naming = false }
            else Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { naming = true }.heightIn(min = 56.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.Add, null, tint = palette.accent)
                Text(strings.text("New deck"), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = palette.accent)
            }
        }
    }
}

/** A choice as a pill: several can be on. */
@Composable
internal fun Chip(name: String, on: Boolean, note: String? = null, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(if (on) palette.accentSoft else palette.panel).border(1.dp, if (on) palette.accent else palette.border, RoundedCornerShape(14.dp))
            .toggleable(on, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 7.dp),
        Arrangement.Center,
    ) {
        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (on) palette.accent else palette.fg)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = palette.muted)
    }
}

/** CARD-007: the first time, one page with the three things to choose. Everything can be changed later. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FirstPage(session: AppSession, deck: Deck) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val cards = session.desk.cards
    val settings by session.settings.collectAsState()
    val s = cards.own(deck)
    val ways = waysHere(session)
    // Writing is the first choice, where there is something to write on.
    LaunchedEffect(ways) { if (s.way !in ways) cards.set(deck.id) { it.copy(way = ways.first()) } }
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        Column(
            // It scrolls on under the status bar, like the other pages without a bar of their own (GLB-071).
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp).padding(top = 16.dp, bottom = LocalSheetInset.current + 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Text(strings.text("Flashcards"), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = palette.fg)
                Text(strings.text("You get the meaning and find the word. Words you know come back rarely, the others soon."), style = MaterialTheme.typography.bodyLarge, color = palette.muted)
                Title("Words from")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val level = settings.hskLevel
                    Chip(hskLevelLabel((level + 1).coerceAtMost(7)), s.hsk, strings.text(if (level == 0) "The first level" else if (level >= 7) "The most used first" else "The level after yours")) { on -> cards.set(deck.id) { it.copy(hsk = on) } }
                    if (s.commonOn(level) || level >= com.szdict.core.user.DeckSettings.COMMON_FROM) Chip(strings.text("Common words"), s.commonOn(level), strings.text("The most used ones you don’t know")) { on -> cards.set(deck.id) { it.copy(common = on) } }
                    for (list in cards.lists) {
                        val n = remember(session.desk.data.items, list.id) { session.desk.data.items.filter { it.list == list.id }.wordCount(session.settings.value::script) }
                        Chip(listName(list, strings), cards.feeds(list)?.id == deck.id, strings.text(if (n == 1) "1 word" else "{0} words", grouped(n))) { on -> cards.feed(list, if (on) deck.id else null) }
                    }
                }
                Title("New words a day")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in listOf(3, 5, 10, 20)) Chip("$n", s.fresh == n) { cards.set(deck.id) { it.copy(fresh = n) } }
                }
                Title("You answer by")
                for (pair in ways.chunked(2)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    for (w in pair) Chip(strings.text(wayName(w)), s.way == w, strings.text(wayNote(w)), Modifier.weight(1f).fillMaxHeight()) { cards.set(deck.id) { it.copy(way = w) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                val (n, minutes) = s.load()
                Text(strings.text("About {0} cards a day, {1} minutes", n, minutes), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium, color = palette.fg)
                Text(strings.text("In a few weeks, when words start to come back. You can change all of this later."), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                Spacer(Modifier.height(4.dp))
                WideButton(strings.text("Start"), !cards.starting) {
                    cards.set(deck.id) { it.copy(ready = true) }
                    cards.deck(deck.id)?.let { d -> cards.start(d) { session.openCards() } }
                }
            }
        }
    }
}

@Composable
private fun Title(name: String) =
    Text(appStrings().text(name), Modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = LocalDictionaryPalette.current.fg)
