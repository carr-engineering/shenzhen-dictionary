package com.szdict.app.feature.cards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.entry.loadStrokeOrders
import com.szdict.app.feature.entry.rememberStrokeProvider
import com.szdict.app.feature.entry.strokeAnimationConfig
import com.szdict.app.feature.entry.strokeStyle
import com.szdict.app.feature.handwriting.HandwritingPlatform
import com.szdict.app.feature.handwriting.HandwritingState
import com.szdict.app.feature.handwriting.WritingPad
import com.szdict.app.feature.pronunciation.advice
import com.szdict.app.feature.pronunciation.Finding
import com.szdict.app.feature.pronunciation.PracticeHolder
import com.szdict.app.feature.pronunciation.PracticePhase
import com.szdict.app.feature.pronunciation.PracticeTake
import com.szdict.app.feature.pronunciation.PracticeText
import com.szdict.app.feature.pronunciation.ProblemText
import com.szdict.app.feature.pronunciation.PronunciationData
import com.szdict.app.feature.pronunciation.finding
import com.szdict.app.feature.pronunciation.first
import com.szdict.app.feature.pronunciation.marked
import com.szdict.app.feature.pronunciation.practiceText
import com.szdict.app.feature.pronunciation.rememberPronunciationData
import com.szdict.app.feature.pronunciation.toneNumber
import com.szdict.app.feature.pronunciation.wordToSay
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.PlayButton
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.user.AnswerWay
import com.szdict.core.user.ThenAlso
import com.szdict.recognition.pronunciation.SoundPart
import com.szdict.recognition.pronunciation.SoundState
import engineering.carr.strokes.core.StrokeOrder
import engineering.carr.strokes.compose.StrokeOrderCanvas
import engineering.carr.strokes.compose.rememberStrokeOrderController

private class Tab<T>(val value: T, val name: String, val icon: ImageVector)

/** The ways to answer as tabs of the field itself (CARD-012). */
@Composable
private fun <T> WayTabs(tabs: List<Tab<T>>, at: T, onPick: (T) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    if (tabs.size < 2) return
    Row(Modifier.fillMaxWidth().background(palette.bgSoft)) {
        for (t in tabs) {
            val on = t.value == at
            val ink = if (on) palette.accent else palette.muted
            Row(
                Modifier.weight(1f).selectable(on, role = Role.Tab) { if (!on) onPick(t.value) }.background(if (on) palette.panel else Color.Transparent)
                    .drawBehind { if (on) drawRect(palette.accent, size = size.copy(height = 3.dp.toPx())) }.heightIn(min = 48.dp),
                Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
            ) {
                Icon(t.icon, null, Modifier.size(20.dp), tint = ink)
                Text(strings.text(t.name), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1)
            }
        }
    }
}

/** Of the card around an answer and of what stands in it. */
internal val AnswerShape = RoundedCornerShape(16.dp)

@Composable
private fun AnswerCard(content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(Modifier.fillMaxWidth(), shape = AnswerShape, color = palette.panel, border = BorderStroke(1.dp, palette.border)) { Column { content() } }
}

/** One line that is always there, so that nothing moves when it has something to say. */
@Composable
private fun NearLine(round: CardRound, hint: String = "") {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val near = round.near
    Text(
        near?.let { strings.text(it.key, *it.args) } ?: hint, Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(vertical = 8.dp).semantics { if (near != null) liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium, color = if (near != null) palette.accent else palette.muted, textAlign = TextAlign.Center,
    )
}

/** How many characters the word has; empty where the settings keep it to themselves. */
internal fun lengthOf(round: CardRound, card: EntryCard, strings: AppStrings): String =
    if (!round.tellsLength) "" else if (card.headword.length == 1) strings.text("1 character") else strings.text("{0} characters", card.headword.length)

/** Writing, typing or saying the word. */
@Composable
internal fun WordAnswer(session: AppSession, where: Long, round: CardRound, card: EntryCard, low: Boolean) {
    val strings = appStrings()
    val way = round.way
    val tabs = round.ways.map { w -> when (w) { AnswerWay.WRITTEN -> Tab(w, "Write", Icons.Rounded.Draw); AnswerWay.TYPED -> Tab(w, "Type", Icons.Rounded.Keyboard); else -> Tab(w, "Say", Icons.Rounded.Mic) } }
    if (way == AnswerWay.WRITTEN) Writing(session, round, tabs, low)
    else {
        AnswerCard {
            WayTabs(tabs, way, round::chooseWay)
            if (way == AnswerWay.TYPED) TypeField(round.typed, { round.typed = it; round.near = null }, strings.text("Type the word"), chinese = true, onDone = round::check)
            else SayWord(session, where, round, card, low, alone = false, onRight = round::said)
        }
        NearLine(round, lengthOf(round, card, strings))
    }
    TwoButtons(strings.text(if (round.isFirst) "It’s new to me" else "I don’t know"), round::unsure, strings.text("Check"), enabled = way != AnswerWay.SAID, onRight = round::check)
}

@Composable
private fun TypeField(text: String, onText: (String) -> Unit, hint: String, chinese: Boolean, onDone: () -> Unit, keys: (@Composable (TextFieldValue, (TextFieldValue) -> Unit) -> Unit)? = null) {
    val palette = LocalDictionaryPalette.current
    val focus = remember { FocusRequester() }
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (value.text != text) value = TextFieldValue(text, TextRange(text.length))
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value, { value = it; if (it.text != text) onText(it.text) }, // As high empty as with a word in it.
            Modifier.fillMaxWidth().heightIn(min = 68.dp.growingWithText(32.dp)).focusRequester(focus), singleLine = true, shape = AnswerShape,
            textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center, color = palette.fg),
            placeholder = { Text(hint, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, color = palette.muted, textAlign = TextAlign.Center) },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None, autoCorrectEnabled = chinese, keyboardType = KeyboardType.Text, imeAction = ImeAction.Done,
                hintLocales = if (chinese) LocaleList("zh-CN") else LocaleList("en"),
            ),
            keyboardActions = KeyboardActions { onDone() },
        )
        keys?.invoke(value) { value = it; onText(it.text) }
    }
}

// ---------------------------------------------------------------- writing

/** A box for each character, what the app read, and the pad (CARD-012). */
@Composable
private fun Writing(session: AppSession, round: CardRound, tabs: List<Tab<AnswerWay>>, low: Boolean) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val ink = remember { HandwritingState(session, HandwritingPlatform.of(session.env), observeSession = false) }
    DisposableEffect(ink) { ink.prepare(); onDispose { ink.close() } }
    fun put(text: String) { round.put(round.box, text); round.near = null }
    fun goTo(box: Int) { round.box = box; ink.clear() }
    val candidates = ink.candidates
    // The best reading stands in the box at once; a tap on another one puts that there.
    LaunchedEffect(candidates) { candidates.firstOrNull()?.let(::put) }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        val side = if (low) 44.dp else if (round.boxes.size > 5) 46.dp else 54.dp // Narrower where there are too many for the row.
        round.boxes.forEachIndexed { i, c ->
            val on = i == round.box
            val name = strings.text("Character {0}", i + 1) + if (c.isEmpty()) "" else ": $c"
            Box(
                Modifier.weight(1f, fill = false).widthIn(max = side).aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(palette.panel).border(if (on) 2.dp else 1.dp, if (on) palette.accent else palette.border, RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { goTo(i); round.put(i, "") }.semantics { contentDescription = name },
                Alignment.Center,
            ) { Text(c, style = if (low) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium, color = palette.fg) }
        }
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp), Alignment.Center) {
        if (candidates.isEmpty() || round.near != null) NearLine(round, strings.text(if (ink.failed) "Handwriting is unavailable." else "Write with your finger"))
        else Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            for (c in candidates.take(8)) {
                val on = round.boxes.getOrNull(round.box) == c
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) palette.accentSoft else Color.Transparent).clickable(role = Role.Button) {
                        put(c)
                        // Chosen: on to the next character that is still to write.
                        round.boxes.indices.firstOrNull { it != round.box && round.boxes[it].isEmpty() }?.let(::goTo)
                    },
                    Alignment.Center,
                ) { Text(c, style = MaterialTheme.typography.titleLarge, color = if (on) palette.accent else palette.fg) }
            }
        }
    }
    AnswerCard {
        WayTabs(tabs, AnswerWay.WRITTEN, round::chooseWay)
        Box(Modifier.padding(8.dp).align(Alignment.CenterHorizontally), Alignment.Center) {
            WritingPad(ink, portrait = true, Modifier.height(if (low) 150.dp else 232.dp).widthIn(max = if (low) 240.dp else 320.dp).fillMaxWidth(), fill = true)
            if (ink.strokes.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd)) {
                val undo = strings.text("Undo stroke")
                WithTooltip(undo) { IconButton({ ink.undo(); if (ink.strokes.isEmpty()) put("") }) { Icon(Icons.AutoMirrored.Rounded.Undo, undo, tint = palette.accent) } }
            }
        }
    }
    Box(Modifier.size(12.dp))
}

// ---------------------------------------------------------------- how it sounds

@Composable
internal fun SoundAnswer(session: AppSession, where: Long, round: CardRound, card: EntryCard, low: Boolean) {
    val strings = appStrings()
    val yue = round.mode == DictMode.CANTONESE
    val way = round.soundWay
    val tabs = listOfNotNull(Tab(ThenAlso.PINYIN, "Type", Icons.Rounded.Keyboard), Tab(ThenAlso.SAY, "Say", Icons.Rounded.Mic).takeIf { round.canSay })
    AnswerCard {
        WayTabs(tabs, way, round::chooseSoundWay)
        if (way == ThenAlso.SAY) SayWord(session, where, round, card, low, alone = false, onRight = round::said)
        else TypeField(
            round.sound, { round.sound = it; round.near = null }, strings.text("How does it sound?"), chinese = false, onDone = round::checkSound,
            keys = { value, onValue -> ToneKeys(yue, value, onValue) },
        )
    }
    val strict = round.settings.tones
    NearLine(round, if (way == ThenAlso.SAY) "" else if (yue) strings.text(if (strict) "With tones: nei5" else "Tones if you like: nei or nei5") else strings.text(if (strict) "With tones: da4 or dà" else "Tones if you like: da or da4"))
    val front = round.settings.front == com.szdict.core.user.CardFront.CHARACTERS
    TwoButtons(strings.text(if (front) "I don’t know" else "Show it"), if (front) round::unsure else round::showSound, strings.text("Check"), enabled = way != ThenAlso.SAY, onRight = round::checkSound)
}

/**
 * Saying the word (CARD-015). A try that is not right is no mistake: it says what was off, without giving the answer away, and
 * the next try counts. After three tries the boxes show the tones, after five also the pinyin, with the recording to hear. [alone]: after a mistake, where a single character is said in a common word.
 */
@Composable
internal fun SayWord(session: AppSession, where: Long, round: CardRound, card: EntryCard, low: Boolean, alone: Boolean, onRight: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val data = rememberPronunciationData()
    val holder = remember(session) { PracticeHolder.of(session) }
    val word = remember(data, card) { data?.sayable(card, session) }
    DisposableEffect(holder) { onDispose { holder.hidden(where) } }
    if (data == null || word == null) { Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { Text(if (data == null) "" else strings.text("The app cannot listen to this word"), color = palette.muted) }; return }
    // What was said of this word before this card does not answer it.
    val before = remember(card) { holder.takeAt(where, word.first) }
    val phase = holder.phaseAt(where)
    val take = holder.takeAt(where, word.first)?.takeIf { it !== before && phase == PracticePhase.IDLE }
    val problem = holder.problemAt(where)?.takeIf { phase == PracticePhase.IDLE }
    val clear = take != null && take.result.finished && take.result.first(hints = false) == null
    val done by rememberUpdatedState(onRight)
    LaunchedEffect(take) { if (clear) { round.hint = take?.let { data.closeCall(it, strings) }; done() } else if (take != null) round.saidWrong(take) }
    val tip = round.tip
    val playing by session.playing.collectAsState()
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(if (low) 8.dp else 14.dp), Alignment.CenterHorizontally) {
        word.second?.let { Text(strings.text("Say it in the word {0}", word.first.text), style = MaterialTheme.typography.bodyLarge, color = palette.fg) }
        if (tip != SayTip.NONE) Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(strings.text(if (tip == SayTip.TONES) "A tip: these are the tones" else "This is how it sounds"), style = MaterialTheme.typography.bodyLarge, color = palette.fg)
            if (tip == SayTip.SOUND) { val on = playing == PracticeHolder.ExampleKey(word.first); PlayButton(true, on, { if (on) session.stopPlayback() else holder.playExample(word.first) }) }
        }
        // Before the first try the boxes would tell how many characters there are.
        if (round.tellsLength || alone || take != null || tip != SayTip.NONE) Row(Modifier, Arrangement.spacedBy(8.dp)) {
            word.first.spoken.forEachIndexed { i, piece ->
                val v = take?.result?.syllables?.getOrNull(i)
                val off = v != null && (v.missing || v.state == SoundState.WRONG)
                val ink = if (v == null) palette.muted else if (off) palette.accent else palette.right
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(if (off) palette.accentSoft else palette.bgSoft).widthIn(min = 72.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (tip == SayTip.NONE) Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = ink)
                    else Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        if (tip == SayTip.SOUND) Text(marked(word.first.written.getOrNull(i) ?: piece.readings.first()), style = MaterialTheme.typography.titleMedium, color = palette.fg)
                        ToneShape(piece.readings.first().toneNumber)
                    }
                    Text(
                        strings.text(
                            when {
                                v == null -> "…"
                                v.missing -> "Not heard"
                                v.tone.state == SoundState.WRONG -> "Tone is off"
                                v.initial?.state == SoundState.WRONG -> "Consonant is off"
                                v.final.state == SoundState.WRONG -> "Vowel is off"
                                v.state == SoundState.BETTER -> "Almost"
                                else -> "Good"
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium, color = ink,
                    )
                }
            }
        }
        val recording = phase == PracticePhase.RECORDING
        val name = strings.text(if (recording) "Stop recording" else "Record yourself")
        Surface(
            { holder.toggle(where, word.first) },
            Modifier.semantics { contentDescription = name; role = Role.Button }.drawBehind { if (recording) drawCircle(palette.accent.copy(alpha = .28f), size.minDimension / 2 + (3 + 8 * holder.level).dp.toPx()) },
            enabled = phase != PracticePhase.SCORING, shape = CircleShape, color = palette.accent, contentColor = palette.onAccent,
        ) {
            Box(Modifier.size(if (low) 56.dp else 72.dp), Alignment.Center) {
                if (phase == PracticePhase.SCORING) CircularProgressIndicator(Modifier.size(28.dp), color = palette.onAccent, strokeWidth = 3.dp)
                else Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic, null, Modifier.size(30.dp))
            }
        }
        if (problem != null) ProblemText(holder, problem)
        else Text(
            when { recording -> strings.text("Listening…"); take == null -> strings.text("Tap and say it. Try as often as you like"); clear -> strings.text("Right"); else -> data.hint(take, strings) },
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = if (take != null && !clear) palette.accent else palette.muted, textAlign = TextAlign.Center,
        )
    }
}

/** What is said for [card]: the word, or for a single character a word that has it, which is then named. */
private fun PronunciationData.sayable(card: EntryCard, session: AppSession): Pair<PracticeText, String?>? = wordToSay(card, session.settings.value.script(card.dictionaryMode))?.let { it.text to it.meaning }

/** What to do differently, in words that do not name the tone or the sound that is asked for: the tips do that later. */
private fun PronunciationData.hint(take: PracticeTake, strings: AppStrings): String {
    val at = take.result.first(hints = false) ?: return strings.text("Say it all in one go, a little slower.")
    val which = strings.text("Syllable {0}", at + 1)
    val what = when (val f = finding(take.result.syllables[at])) {
        is Finding.ToneOff -> when (f.heard) {
            1 -> "your voice stays high. Try another movement"
            2 -> "your voice rises. Try another movement"
            3 -> "your voice stays low. Try another movement"
            4 -> "your voice falls. Try another movement"
            else -> "your voice is too light. Give it a clear movement"
        }
        is Finding.Mixup -> if (f.consonant) "the consonant was another one" else "the vowel was another one"
        Finding.Heavy -> "say it lighter and shorter"
        else -> "say it again, a little slower"
    }
    return "$which: ${strings.text(what)}"
}

/** What could be better in a word that counts as right; null when nothing could. */
private fun PronunciationData.closeCall(take: PracticeTake, strings: AppStrings): String? =
    take.result.first()?.takeIf { take.result.syllables[it].state == SoundState.BETTER }?.let { advice(take, it, strings).title }

// ---------------------------------------------------------------- after a mistake

@Composable
internal fun PickOne(round: CardRound, card: EntryCard, onRight: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var picked by remember { mutableStateOf(emptySet<Int>()) }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        for (pair in round.others.chunked(2)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            for (o in pair) {
                val hit = o.id in picked
                val ok = o.id == card.id
                val line = if (!hit) palette.border else if (ok) palette.right else palette.accent
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (hit && !ok) palette.accentSoft else palette.panel).border(if (hit) 2.dp else 1.dp, line, RoundedCornerShape(14.dp))
                        .clickable(enabled = card.id !in picked, role = Role.Button) { picked = picked + o.id; if (ok) onRight() }.heightIn(min = 84.dp).padding(8.dp),
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Text(o.headword, style = MaterialTheme.typography.headlineSmall, color = palette.fg)
                    if (hit) Text(if (ok) o.reading.display else o.definitions.firstOrNull().orEmpty(), style = MaterialTheme.typography.bodySmall, color = if (ok) palette.right else palette.muted, maxLines = 2, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** Writing the characters stroke by stroke. */
@Composable
internal fun Trace(card: EntryCard, low: Boolean, onDone: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val session = com.szdict.app.ui.kit.LocalSession.current
    val provider = rememberStrokeProvider()
    val characters = remember(card) { card.headword.map { it.toString() } }
    val orders by produceState<Map<String, StrokeOrder>?>(null, card) { value = loadStrokeOrders(provider, characters.distinct()).filterValues { it.supportsPractice } }
    val drawn = orders ?: return Box(Modifier.fillMaxWidth().height(240.dp))
    val todo = remember(drawn) { characters.filter { it in drawn } }
    var at by remember(drawn) { mutableStateOf(0) }
    val finished by rememberUpdatedState(onDone)
    LaunchedEffect(at, todo) { if (at >= todo.size) finished() }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        val order = drawn[todo.getOrNull(at) ?: todo.lastOrNull()]
        if (order == null) { Text(strings.text("There is no drawing of this word"), Modifier.padding(24.dp), color = palette.muted); return@Column }
        if (todo.size > 1) Row(Modifier, Arrangement.spacedBy(12.dp)) {
            todo.forEachIndexed { i, c -> Text(c, style = MaterialTheme.typography.titleLarge, color = if (i < at) palette.right else if (i == at) palette.accent else palette.muted) }
        }
        androidx.compose.runtime.key(minOf(at, todo.lastIndex)) {
            val controller = rememberStrokeOrderController(order, strokeAnimationConfig(session.settings.value.strokeSpeed))
            LaunchedEffect(controller) { controller.startQuiz() }
            LaunchedEffect(controller.isQuizComplete) { if (controller.isQuizComplete && at < todo.size) { kotlinx.coroutines.delay(450); at++ } }
            val label = strings.text("Write {0} here", order.character)
            StrokeOrderCanvas(
                controller, Modifier.size(if (low) 170.dp else 264.dp).aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(palette.panel).border(1.dp, palette.border, RoundedCornerShape(16.dp)).semantics { contentDescription = label },
                style = strokeStyle(),
            )
            Row(Modifier.heightIn(min = 48.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Text(
                    strings.text(if (controller.isQuizComplete) "Written" else if (controller.mistakesOnCurrentStroke > 0) "Try stroke {0} again" else "Stroke {0} of {1}", controller.currentStroke + 1, order.strokeCount),
                    style = MaterialTheme.typography.bodyMedium, color = if (controller.isQuizComplete) palette.right else palette.muted,
                )
                if (!controller.isQuizComplete) {
                    val hint = strings.text("Show next stroke hint")
                    WithTooltip(hint) { IconButton({ controller.showHint() }) { Icon(Icons.Rounded.Lightbulb, hint, tint = palette.accent) } }
                }
            }
        }
    }
}
