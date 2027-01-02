package com.szdict.app.feature.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.books.ActionRow
import com.szdict.app.feature.books.WideButton
import com.szdict.app.feature.books.isWideWindow
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppSheet
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.PlayButton
import com.szdict.app.ui.kit.SheetTitle
import com.szdict.app.ui.kit.TonedHanziText
import com.szdict.app.ui.kit.TonedReadingText
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.sheetBottom
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.kit.underNotices
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.EntryCard
import com.szdict.core.user.AnswerWay
import com.szdict.core.user.CardFront
import com.szdict.core.user.Grade

/** What is right, in the green of the tones. */
internal val DictionaryPalette.right: Color get() = tone(3)

/** When a card comes back, seen from [today]. */
internal fun comesBack(due: Int, today: Int, strings: AppStrings): String = when (val days = due - today) {
    in Int.MIN_VALUE..0 -> strings.text("Today")
    1 -> strings.text("Tomorrow")
    in 2..59 -> strings.text("In {0} days", days)
    in 60..364 -> strings.text("In {0} months", (days + 15) / 30)
    in 365..547 -> strings.text("In a year")
    else -> strings.text("In {0} years", (days + 182) / 365)
}

/** One round of flashcards (CARD-010), over the whole window. */
@Composable
fun RoundScreen(session: AppSession, route: DetailRoute.Cards, onBack: () -> Unit) {
    // Kept while the page slides away.
    val round = remember { session.desk.cards.round }
    if (round == null) { LaunchedEffect(Unit) { onBack() }; Box(Modifier.fillMaxSize()); return }
    DisposableEffect(round) { onDispose { round.close() } }
    val palette = LocalDictionaryPalette.current
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top).union(WindowInsets.ime.union(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg).windowInsetsPadding(insets), Alignment.TopCenter) {
        // Side by side where the window is wider than it is high, or too low for both.
        val beside = maxWidth >= 600.dp && (maxWidth > maxHeight)
        val low = maxHeight < 480.dp
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            RoundHeader(round, low, onBack)
            val card = round.card
            if (round.step == CardStep.END || card == null) EndPage(session, round, onBack)
            else key(round.current, round.round.done.size) { CardPage(session, route.key, round, card, if (beside) Places.BESIDE else Places.BELOW, low) }
        }
    }
}

internal enum class Places { BESIDE, BELOW }

@Composable
private fun RoundHeader(round: CardRound, low: Boolean, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var menu by remember { mutableStateOf(false) }
    val left = round.round.queue.size
    val done = round.round.done.size
    Row(Modifier.fillMaxWidth().height(if (low) 48.dp else 56.dp).padding(horizontal = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val close = strings.text("Close. Your place is kept")
        WithTooltip(strings.text("Close")) { IconButton(onBack) { Icon(Icons.Rounded.Close, close, tint = palette.fg) } }
        val spoken = strings.text("{0} of {1} right", done, left + done)
        Box(Modifier.weight(1f).height(6.dp).semantics { contentDescription = spoken }.drawBehind {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(palette.border, cornerRadius = r)
            if (done > 0) drawRoundRect(palette.accent, size = Size(size.width * done / (left + done).coerceAtLeast(1), size.height), cornerRadius = r)
        })
        Text(strings.text("{0} to go", left), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1)
        // Once the answer is given (CARD-005): before, it would be a way around the question.
        val shown = round.step == CardStep.RIGHT || round.step == CardStep.MISS || round.step == CardStep.NEW
        if (shown) WithTooltip(strings.text("More")) { IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, strings.text("More"), tint = palette.fg) } }
        else Spacer(Modifier.size(48.dp))
    }
    if (menu) {
        val wide = isWideWindow()
        val word = round.card?.headword.orEmpty()
        AppSheet({ menu = false }, wide, word) { close ->
            Column(Modifier.padding(bottom = sheetBottom(wide))) {
                Column(Modifier.padding(horizontal = 24.dp)) { SheetTitle(word, strings.text("The word leaves the flashcards. “Words in this deck” can bring it back.")) }
                ActionRow(Icons.Rounded.RemoveCircleOutline, strings.text("Remove from flashcards"), palette.accent) { close { round.remove() } }
            }
        }
    }
}

// ---------------------------------------------------------------- a card

@Composable
private fun ColumnScope.CardPage(session: AppSession, where: Long, round: CardRound, card: EntryCard, places: Places, low: Boolean) {
    when (round.step) {
        CardStep.ASK -> if (round.way == AnswerWay.TURNED) TurnPage(round, card, low) else AskPage(session, where, round, card, places, low)
        CardStep.SOUND -> TwoParts(places, low, {
            if (round.settings.front == CardFront.CHARACTERS) Word(round, card, sound = false) else Word(round, card, sound = false, meanings = true)
        }) { SoundAnswer(session, where, round, card, low) }
        CardStep.RIGHT -> RightPage(round, card)
        CardStep.MISS, CardStep.NEW -> AfterPage(session, where, round, card, places, low)
        CardStep.END -> Unit
    }
}

/** The question over the answer, or beside it; the question scrolls where it is long. */
@Composable
internal fun ColumnScope.TwoParts(places: Places, low: Boolean, question: @Composable ColumnScope.() -> Unit, answer: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    if (places == Places.BESIDE) Row(Modifier.weight(1f).widthIn(max = 1100.dp).fillMaxWidth().padding(horizontal = if (low) 16.dp else 32.dp), Arrangement.spacedBy(if (low) 20.dp else 48.dp)) {
        Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), content = question) }
        Column(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxHeight().padding(bottom = if (low) 8.dp else 24.dp), Arrangement.Bottom, content = answer)
    } else {
        Box(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth(), Alignment.Center) { Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), content = question) }
        Column(Modifier.underNotices().widthIn(max = 640.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), content = answer)
    }
}

/** What the word is: new or asked once more, and its part of speech, which the dictionary has for the words of HSK only. */
@Composable
private fun Tagline(round: CardRound) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val pos = round.detail?.hskBadges?.firstOrNull()?.partOfSpeechText(strings.lang).orEmpty()
    val tag = when { round.isFirst -> "New word"; round.current?.missed == true || round.current?.shown == true -> "Once more"; else -> null }
    if (tag != null || pos.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (tag != null) Text(strings.text(tag), Modifier.clip(CircleShape).background(palette.accentSoft).padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelLarge, color = palette.accent)
        if (pos.isNotEmpty()) Text(pos, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
    }
}

/** A meaning as a question: where it quotes the word ("as in 新的"), a wave stands for it. */
internal fun hidingWord(text: String, card: EntryCard): String = text.replace(card.simplified, "～").replace(card.traditional, "～")

/** All meanings (CARD-011), so that the word can be told from others like it. [large]: as the question. */
@Composable
internal fun Meanings(card: EntryCard, large: Boolean) {
    val palette = LocalDictionaryPalette.current
    val many = card.definitions.size > 1
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        card.definitions.take(MOST_MEANINGS).forEachIndexed { i, meaning ->
            val text = if (large) hidingWord(meaning, card) else meaning
            val first = i == 0 && large
            Text(
                if (many) "${i + 1}. $text" else text, Modifier.fillMaxWidth().then(if (first) Modifier.semantics { heading() } else Modifier),
                style = if (!first) MaterialTheme.typography.bodyLarge else if (text.length > 40) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal, color = if (first || !large) palette.fg else palette.muted, textAlign = TextAlign.Center,
            )
        }
    }
}
private const val MOST_MEANINGS = 8

/** The word itself. */
@Composable
internal fun Word(round: CardRound, card: EntryCard, sound: Boolean = true, meanings: Boolean = false, small: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    val tones = LocalDisplayPrefs.current.toneColors && sound
    val playing by com.szdict.app.ui.kit.LocalSession.current.playing.collectAsState()
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        TonedHanziText(card.headword, card.reading, tones && card.toneColourable, if (small) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium, color = palette.fg, modifier = Modifier)
        if (sound) Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            TonedReadingText(card.reading, tones, MaterialTheme.typography.titleLarge, color = palette.accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
            PlayButton(card.canPlayPronunciation, playing == card.id, { if (playing == card.id) round.close() else round.play() })
        }
        if (meanings) Box(Modifier.padding(top = 4.dp)) { Meanings(card, large = false) }
    }
}

@Composable
private fun ColumnScope.AskPage(session: AppSession, where: Long, round: CardRound, card: EntryCard, places: Places, low: Boolean) {
    TwoParts(places, low, {
        Tagline(round)
        Front(round, card)
    }) { WordAnswer(session, where, round, card, low) }
}

@Composable
private fun Front(round: CardRound, card: EntryCard) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val playing by com.szdict.app.ui.kit.LocalSession.current.playing.collectAsState()
    when (round.settings.front) {
        CardFront.SOUND -> if (card.canPlayPronunciation) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            LaunchedEffect(card.id) { round.play() }
            PlayButton(true, playing == card.id, { round.play() }, Modifier.size(72.dp))
            Text(strings.text("Which word is it?"), style = MaterialTheme.typography.titleLarge, color = palette.fg)
        } else Meanings(card, large = true)
        CardFront.CHARACTERS -> Word(round, card, sound = false)
        CardFront.MEANING -> Meanings(card, large = true)
    }
}

/** The plain way: the user turns the card and says how it went. */
@Composable
private fun ColumnScope.TurnPage(round: CardRound, card: EntryCard, low: Boolean) {
    val strings = appStrings()
    TwoParts(Places.BELOW, low, {
        Tagline(round)
        if (round.turned) { Word(round, card, meanings = true); ExampleLine(round) } else Front(round, card)
    }) {
        val length = if (round.turned || round.settings.front == CardFront.CHARACTERS) "" else lengthOf(round, card, strings)
        if (length.isNotEmpty()) Text(length, Modifier.fillMaxWidth().padding(bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, color = LocalDictionaryPalette.current.muted, textAlign = TextAlign.Center)
        if (!round.turned) WideButton(strings.text("Turn the card"), true) { round.turned = true; if (round.settings.play) round.play() }
        else TwoButtons(strings.text("Not yet"), { round.missed(); }, strings.text("I knew it")) { round.right(Grade.GOOD) }
    }
}

/** A quiet button and the one that leads on. */
@Composable
internal fun TwoButtons(left: String?, onLeft: () -> Unit, right: String, enabled: Boolean = true, onRight: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    // Both as high as the one with more lines.
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
        if (left != null) OutlinedButton(
            onLeft, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp), border = BorderStroke(1.dp, palette.border), colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg),
        ) { Text(left, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
        Button(
            onRight, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp), enabled = enabled,
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
        ) { Text(right, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
    }
}

// ---------------------------------------------------------------- after the answer

@Composable
private fun ColumnScope.RightPage(round: CardRound, card: EntryCard) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    TwoParts(Places.BELOW, false, {
        Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Icon(Icons.Rounded.Check, null, tint = palette.right)
            Text(strings.text("Right"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.right)
        }
        Word(round, card, meanings = true)
        if (round.toneNote.isNotEmpty()) Note(toneNote(round, card, strings))
        round.hint?.let { Note(it) }
        ExampleLine(round)
    }) {
        val due = round.due
        Text(
            when { round.wasPutAside -> strings.text("Put aside after many misses. “Words in this deck” has it."); due != null -> strings.text("Comes back: {0}", comesBack(due, round.today, strings).replaceFirstChar { it.lowercase() }); else -> "" },
            Modifier.fillMaxWidth().padding(bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = TextAlign.Center,
        )
        TwoButtons(if (round.mayBeKnown) strings.text("I already knew this") else null, round::knewBefore, strings.text("Next"), onRight = round::goOn)
    }
}

private fun toneNote(round: CardRound, card: EntryCard, strings: AppStrings): String {
    val parts = round.toneNote.mapNotNull { card.reading.syllables.getOrNull(it)?.let { s -> com.szdict.core.api.Romanisation.pinyinSyllableToMarked(s + card.reading.tones[it]) } }
    return if (round.mode == com.szdict.core.api.DictMode.MANDARIN) strings.text("Note the tone: {0}", parts.joinToString(" ")) else strings.text("Note the tone: {0}", card.reading.display)
}

@Composable
private fun Note(text: String) {
    val palette = LocalDictionaryPalette.current
    Box(Modifier.fillMaxWidth(), Alignment.Center) { Text(text, Modifier.clip(RoundedCornerShape(12.dp)).background(palette.hlBg).padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge, color = palette.fg) }
}

@Composable
private fun ExampleLine(round: CardRound) {
    val palette = LocalDictionaryPalette.current
    val example = round.example ?: return
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
        Text(example.text, style = MaterialTheme.typography.titleMedium, color = palette.fg, textAlign = TextAlign.Center)
        Text(example.translation, style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = TextAlign.Center)
    }
}

/** A mistake, or a new word: the answer, and then what is practised (CARD-013). */
@Composable
private fun ColumnScope.AfterPage(session: AppSession, where: Long, round: CardRound, card: EntryCard, places: Places, low: Boolean) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val fix = round.fix
    val fixes = round.fixes
    var ready by remember(fix) { mutableStateOf(fix == null) }
    val next = fixes.firstOrNull { it !in round.fixed && it != fix }
    val goText = when (next) { Fix.PICK -> "Pick it from four"; Fix.WRITE -> "Write it"; Fix.SAY -> "Say it"; null -> "Next" }
    TwoParts(if (fix == null) Places.BELOW else places, low, {
        if (fixes.size > 1) Steps(round, fixes, ready)
        when (fix) {
            null -> {
                if (round.step == CardStep.NEW) Text(strings.text("New word"), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.accent, textAlign = TextAlign.Center)
                if (round.given.isNotEmpty()) Given(round)
                Word(round, card, meanings = true)
                ExampleLine(round)
            }
            Fix.WRITE -> Word(round, card, small = low)
            // From memory: the word comes back once it was said right.
            Fix.SAY -> if (ready) Word(round, card) else Meanings(card, large = true)
            Fix.PICK -> Meanings(card, large = true)
        }
    }) {
        when (fix) {
            null -> Text(
                if (round.wasPutAside) strings.text("Put aside after many misses. “Words in this deck” has it.")
                else strings.text(if (round.settings.returnsLast) "Comes back at the end of this round" else "Comes back in two cards"),
                Modifier.fillMaxWidth().padding(bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = TextAlign.Center,
            )
            Fix.PICK -> PickOne(round, card) { ready = true; round.play() }
            Fix.WRITE -> Trace(card, low) { ready = true }
            Fix.SAY -> SayWord(session, where, round, card, low, alone = true) { ready = true; round.play() }
        }
        if (fix == null) TwoButtons(if (round.given.isNotEmpty() || round.way == AnswerWay.TURNED) strings.text("I was right") else null, round::wasRight, strings.text(goText), onRight = round::goOn)
        else if (ready) TwoButtons(null, {}, strings.text(goText), onRight = round::goOn)
        else TwoButtons(strings.text(if (fix == Fix.SAY) "Can’t speak now" else "Skip"), round::skip, strings.text(goText), enabled = false, onRight = {})
    }
}

/** What is to do after a mistake, in order. */
@Composable
private fun Steps(round: CardRound, fixes: List<Fix>, ready: Boolean) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        fixes.forEachIndexed { i, f ->
            val done = (f in round.fixed && f !in round.skipped) || (f == round.fix && ready)
            val now = f == round.fix
            val ink = if (done) palette.right else if (now) palette.accent else palette.muted
            Row(
                Modifier.clip(CircleShape).background(if (now && !done) palette.accentSoft else Color.Transparent).padding(horizontal = 10.dp, vertical = 5.dp),
                Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
            ) {
                if (done) Icon(Icons.Rounded.Check, strings.text("Done"), Modifier.size(16.dp), tint = ink) else Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = ink)
                Text(strings.text(when (f) { Fix.PICK -> "Pick it"; Fix.WRITE -> "Write it"; Fix.SAY -> "Say it" }), style = MaterialTheme.typography.labelLarge, color = ink)
            }
        }
    }
}

@Composable
private fun Given(round: CardRound) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(palette.bgSoft).padding(horizontal = 14.dp, vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(strings.text(if (round.way == AnswerWay.TYPED) "You typed {0}" else "You wrote {0}", round.given), style = MaterialTheme.typography.titleMedium, color = palette.fg, textAlign = TextAlign.Center)
        round.givenMeaning?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.muted, textAlign = TextAlign.Center) }
    }
}

// ---------------------------------------------------------------- the end

@Composable
private fun ColumnScope.EndPage(session: AppSession, round: CardRound, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val done = round.round.done
    val missed = done.count { it.missed }
    val scroll = rememberScrollState()
    Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(20.dp))
        if (done.isNotEmpty()) {
            Text(
                if (done.size == 1) strings.text("Your word is right") else strings.text("All {0} right", done.size),
                Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = palette.fg,
            )
            Text(
                if (missed == 0) strings.text("All at the first try") else strings.text("{0} at the first try, {1} after another look", done.size - missed, missed),
                Modifier.padding(top = 4.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyLarge, color = palette.muted,
            )
        } else Text(strings.text("No cards left in this round"), style = MaterialTheme.typography.titleLarge, color = palette.fg)
        for (d in done) round.cardOf(d.key)?.let { card ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { session.openEntry(card.id, card.dictionaryMode, nested = true) }.heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(Modifier, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        TonedHanziText(card.headword, card.reading, LocalDisplayPrefs.current.toneColors && card.toneColourable, MaterialTheme.typography.titleLarge, color = palette.fg, modifier = Modifier)
                        TonedReadingText(card.reading, LocalDisplayPrefs.current.toneColors, MaterialTheme.typography.bodyLarge, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(card.gloss, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(comesBack(d.due, round.today, strings), style = MaterialTheme.typography.bodyMedium, color = if (d.missed) palette.accent else palette.muted)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
        }
        Spacer(Modifier.height(16.dp))
    }
    Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) { WideButton(strings.text("Done"), true, onBack) }
}
