package com.szdict.app.feature.pronunciation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.PracticeRequest
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.recognition.pronunciation.SoundPart
import com.szdict.recognition.pronunciation.SoundState
import com.szdict.recognition.pronunciation.SyllableVerdict
import com.szdict.recognition.pronunciation.pitchLines

/**
 * VOICE-105: what is said at one place, [where]. Every place shows the same parts in the same order: [SayPicture], [SayTalk],
 * [SayRibbon], and [SayDock] with the microphone, which is always in view. The result of a reading appears in those same parts.
 * Without a [text] there is only something to listen to.
 */
internal class Saying(val session: AppSession, val data: PronunciationData, val where: Long, val text: PracticeText?) {
    val holder: PracticeHolder = PracticeHolder.of(session)

    /** The name of the mouth in the picture, for what is played. */
    val mouth: Any get() = mouthName(where)

    /** What moves the mouth in the picture, once there is one. */
    var clock: MouthClock? by mutableStateOf(null)

    private val idle get() = holder.phaseAt(where) == PracticePhase.IDLE
    val problem: PracticeProblem? get() = holder.problemAt(where).takeIf { idle }

    /** The old result goes as soon as a new one is on its way. */
    val take: PracticeTake? get() = text?.let { holder.takeAt(where, it) }.takeIf { idle && problem == null }
    val tried: Boolean get() = text != null && holder.takeAt(where, text) != null
    /** The syllable and the part of it that are talked about. */
    val verdict: SyllableVerdict? get() = take?.let { t -> t.picked?.let { t.result.syllables[it] } }
    val part: SoundPart? get() = verdict?.let { take?.part ?: it.worst() }
    val finding: Finding? get() = verdict?.let { data.finding(it, part!!) }

    fun hearSyllable(syllable: String, slow: Boolean = false) = holder.playSyllable(syllable, slow, mouth, data.mouthPlan(syllable))
    fun hear(slow: Boolean = false) { if (text != null) holder.playExample(text, mouth = mouth, plan = data.recording(text)?.let(data::planOf), slow = slow) }
}

internal fun mouthName(where: Long): Any = "say $where"

@Composable
internal fun rememberSaying(session: AppSession, data: PronunciationData, where: Long, text: PracticeText?): Saying =
    remember(session, data, where, text) { Saying(session, data, where, text?.takeIf { it.spoken.isNotEmpty() }) }

/**
 * The mouth, and where it is about the tone the two lines instead, in the same place. In between it rests at [shows]. [ground]: behind
 * the head. [lips]: also from the front.
 */
@Composable
internal fun SayPicture(say: Saying, height: Dp, modifier: Modifier = Modifier, shows: String? = say.text?.spoken?.first()?.readings?.first(), ground: Color? = null, lips: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val finding = say.finding
    val take = say.take
    Box(modifier.fillMaxWidth().height(height).clipToBounds()) {
        val about = say.verdict
        if (about != null && take != null && !about.missing && say.part == SoundPart.TONE && (finding != Finding.Good || take.part != null)) {
            val index = take.picked!!
            val label = strings.text("The pitch of your voice against the tones")
            val native = remember(take) { say.data.nativeLines(take.text) }
            Box(Modifier.fillMaxSize().background(ground ?: palette.bgSoft).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 26.dp)) {
                PitchField(native[index], toneInk(about.reading.toneNumber), remember(take, index) { take.result.pitchLines(index) }, Modifier.fillMaxSize().semantics { contentDescription = label }, stroke = 4.5.dp)
            }
            Caption(strings.text("Wide line: native speaker. Thin line: you."))
        } else {
            val mixup = finding as? Finding.Mixup
            val both = remember(mixup) { mixup?.let { say.data.compare(it.want, it.heard, it.consonant) } }
            val differs = both != null && both.want.distance(both.heard) > SAME_TONGUE
            // The sound in question, not the one the page is about.
            val slowly = mixup != null
            val syllable = if (slowly || take?.part != null) about?.reading ?: shows else shows
            val rest = remember(mixup, syllable) {
                if (both != null) {
                    val air = if (mixup!!.consonant) say.data.consonants.getValue(mixup.want).air else null
                    MouthMoment(both.want, 0f, false, air?.takeIf { !differs }?.let { Breath(it == "puff", .3f, 1f) })
                } else syllable?.let { say.data.mouthPlan(it) }?.let { it.at(it.still) } ?: MouthMoment(say.data.poses.getValue("rest"), 0f, false, null)
            }
            val clock = rememberMouthClock(say.holder, say.mouth, rest, say.data::planOf)
            SideEffect { say.clock = clock }
            val still = LocalReduceMotion.current
            // The right way, slowly and by itself.
            LaunchedEffect(clock) {
                val plan = syllable?.let(say.data::planOf)
                if (slowly && plan != null && !still) { kotlinx.coroutines.delay(500); clock.run(plan, PracticeHolder.SLOW) }
            }
            val label = strings.text("The mouth from the side while you say {0}", syllable?.let(::marked).orEmpty())
            MouthView(clock.moment, MouthBox.Whole, Modifier.fillMaxSize().semantics { contentDescription = label }, both?.heard?.takeIf { differs }, ground)
            if (lips || (mixup != null && !mixup.consonant)) LipsView(
                clock.moment, Modifier.align(Alignment.BottomEnd).padding(10.dp).clip(RoundedCornerShape(11.dp)).background(palette.panel).padding(4.dp).size(64.dp, 44.dp),
            )
            if (mixup != null) Caption(
                if (differs) strings.text("Dotted line: {0}", mixup.label(mixup.heard, strings))
                else strings.text(if (mixup.consonant) "The tongue is the same. Watch the air." else "The tongue is the same. Watch the lips."),
            )
        }
        if (take != null) OwnVoice(say, take, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Caption(text: String) =
    Text(text, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 6.dp), fontSize = 13.sp, lineHeight = 17.sp)

/** Hear what was recorded. */
@Composable
private fun OwnVoice(say: Saying, take: PracticeTake, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val playing by say.session.playing.collectAsState()
    val sounding = playing == PracticeHolder.VoiceKey(take)
    Row(
        modifier.clickable(onClickLabel = strings.text(if (sounding) "Stop" else "Play"), role = Role.Button) { say.holder.playVoice(take) }.padding(8.dp)
            .background(palette.panel.copy(alpha = .9f), CircleShape).heightIn(min = 32.dp).padding(horizontal = 11.dp),
        Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
    ) {
        Icon(if (sounding) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(17.dp))
        Text(strings.text("You"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** What to know: [first] how to say it, then, in the same place, how it went: one thing at a time (VOICE-104). */
@Composable
internal fun SayTalk(say: Saying, room: Dp, modifier: Modifier = Modifier, first: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val take = say.take
    val problem = say.problem
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(take, problem) { if (take != null || problem != null) { kotlinx.coroutines.delay(60); requester.bringIntoView() } }
    Column(
        modifier.fillMaxWidth().heightIn(min = room).bringIntoViewRequester(requester).semantics { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        when {
            problem != null -> ProblemText(say.holder, problem)
            take != null -> {
                val advice = remember(take, take.picked, take.part, strings.lang) { say.data.advice(take, take.picked, strings, take.part) }
                val good = take.picked == null || say.finding == Finding.Good || say.finding == Finding.Heavy
                Text(advice.title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = if (good) palette.ink(SoundState.RIGHT) else palette.fg)
                say.verdict?.takeIf { !it.missing }?.let { SayParts(say.data, it, say.part!!) { part -> take.pick(take.picked!!, part) } }
                advice.text?.let { Text(it, fontSize = 16.sp, lineHeight = 22.sp) }
            }
            else -> first()
        }
    }
}

/** VOICE-104: the consonant, the vowel and the tone of one syllable, each with how it went. A tap on one is about that one. */
@Composable
private fun SayParts(data: PronunciationData, verdict: SyllableVerdict, shown: SoundPart, onPick: (SoundPart) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(IntrinsicSize.Min), Arrangement.spacedBy(6.dp)) {
        for (part in verdict.said) {
            val state = verdict.part(part)!!.state
            val on = part == shown
            val letters = verdict.letters(part)
            val name = strings.text(partName(part)) + " " + letters + ", " + strings.text(stateName(state))
            Surface(
                { onPick(part) }, Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { contentDescription = name; role = Role.Button; selected = on; onClick(null) { onPick(part); true } },
                shape = RoundedCornerShape(11.dp), color = if (state == SoundState.RIGHT) Color.Transparent else palette.wash(state), contentColor = palette.fg,
                border = BorderStroke(if (on) 2.dp else 1.dp, if (on) palette.ink(state) else palette.border),
            ) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), Arrangement.spacedBy(1.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(strings.text(partName(part)), Modifier.alignByBaseline(), color = palette.muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false)
                        if (part == SoundPart.TONE) ToneCurve(remember(verdict) { data.toneLine(verdict.reading.toneNumber) }, toneInk(verdict.reading.toneNumber), Modifier.size(22.dp, 18.dp), 2.2.dp)
                        else Text(letters, Modifier.alignByBaseline(), fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        StateMark(state, 14.dp)
                        Text(strings.text(stateName(state)), color = palette.ink(state), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    }
                }
            }
        }
    }
}

/** What to say: the tones of a native speaker as one line, the voice of the learner over it, and a mark under each character. */
@Composable
internal fun SayRibbon(say: Saying, modifier: Modifier = Modifier, low: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val text = say.text
    DisposableEffect(say) { onDispose { say.holder.hidden(say.where) } }
    if (text == null) return
    val said = text.spoken
    val take = say.take
    val large = said.size < 5
    val columns = if (large) said.size else said.size.let { n -> val rows = (n + 6) / 7; (n + rows - 1) / rows }
    val native = remember(text) { say.data.nativeLines(text) }
    val voice = remember(take) { take?.let { t -> said.indices.map { t.result.pitchLines(it) } } }
    val still = LocalReduceMotion.current
    val drawn = remember(take) { Animatable(if (take == null || still) 1f else 0f) }
    LaunchedEffect(take) { drawn.animateTo(1f, tween(400 + 120 * said.size)) }
    val character = if (!large) 24 else if (low) 30 else 38
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        for (row in said.indices.chunked(columns)) Row {
            for (i in row) {
                val verdict = take?.result?.syllables?.get(i)
                val syllable = said[i].readings.first()
                val ink = toneInk(syllable.toneNumber)
                val on = verdict != null && take.picked == i
                // In a long text a hint waits until its character is tapped.
                val quiet = !large && !on && verdict?.state == SoundState.BETTER
                val name = said[i].text + ", " + marked(syllable) + if (verdict == null) "" else ", " + if (quiet) strings.text(stateName(SoundState.RIGHT)) else spokenState(verdict, strings)
                val pick = { take?.pick(i); say.hearSyllable(syllable) }
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) palette.wash(verdict.state) else Color.Transparent).clickable(onClick = pick)
                        .clearAndSetSemantics { contentDescription = name; role = Role.Button; selected = on; onClick(null) { pick(); true } }
                        .padding(top = 4.dp, bottom = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // One after the other, as they were said.
                    PitchField(native[i], ink, voice?.get(i).orEmpty(), Modifier.fillMaxWidth().height(if (!large) 28.dp else if (low) 30.dp else 44.dp), 3.2.dp) { drawn.value * said.size - i }
                    Text(marked(syllable), Modifier.padding(top = 2.dp), color = ink, fontSize = if (!large) 13.sp else if (low) 15.sp else 18.sp, lineHeight = if (large && !low) 24.sp else 19.sp, maxLines = 1, softWrap = false)
                    Text(said[i].text, color = ink, fontSize = character.sp, lineHeight = (character * 1.2f).sp, maxLines = 1, softWrap = false)
                    // Good, or which parts were not. In a long sentence a mark: a tap tells the rest.
                    val notes = when {
                        verdict == null -> emptyList()
                        quiet -> listOf(SoundState.RIGHT to stateName(SoundState.RIGHT))
                        verdict.missing || verdict.state == SoundState.RIGHT || !large -> listOf(verdict.state to stateName(verdict.state))
                        else -> verdict.said.map { verdict.part(it)!!.state to partName(it) }.filter { it.first != SoundState.RIGHT }
                    }
                    Column(Modifier.heightIn(min = 18.dp)) {
                        for ((state, note) in notes) Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                            StateMark(state, 14.dp)
                            if (large || state == SoundState.MISSING) Text(strings.text(note), color = palette.ink(state), fontSize = if (said.size == 4) 12.sp else 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * The microphone, large and in the same place everywhere, with the example on its left and slow on its right. [low]: in one row,
 * for a window that is not high. [alone]: what to play where there is nothing to say. [onRecord] comes before a recording.
 */
@Composable
internal fun SayDock(say: Saying, modifier: Modifier = Modifier, low: Boolean = false, alone: String? = null, onRecord: () -> Unit = {}) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val playing by say.session.playing.collectAsState()
    val text = say.text
    val slowly = if (text == null) alone != null else remember(say) { say.data.recording(text) != null }
    fun key(slow: Boolean): Any = if (text == null) PracticeHolder.SoundKey(alone.orEmpty(), slow, say.mouth) else PracticeHolder.ExampleKey(text, slow)
    fun hear(slow: Boolean) { if (text != null) say.hear(slow) else if (alone != null) say.hearSyllable(alone, slow) }
    val phase = say.holder.phaseAt(say.where)
    val recording = phase == PracticePhase.RECORDING
    val label = strings.text(if (recording) "Listening…" else if (say.tried) "Say it again" else "Say {0}", if (text == null || text.spoken.size > 4) strings.text("it") else text.text)
    val name = if (recording) strings.text("Stop recording") else label
    val toggle = { if (!recording) onRecord(); say.holder.toggle(say.where, text!!) }
    val ring = Modifier.drawBehind {
        if (!recording) return@drawBehind
        val grow = (3 + 8 * say.holder.level).dp.toPx()
        drawRoundRect(
            palette.accent.copy(alpha = .28f), androidx.compose.ui.geometry.Offset(-grow, -grow), androidx.compose.ui.geometry.Size(size.width + 2 * grow, size.height + 2 * grow),
            androidx.compose.ui.geometry.CornerRadius(size.height / 2 + grow),
        )
    }
    val mark: @Composable (Dp) -> Unit = { size ->
        if (phase == PracticePhase.SCORING) CircularProgressIndicator(Modifier.size(size), color = LocalContentColor.current, strokeWidth = 3.dp)
        else Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic, null, Modifier.size(size))
    }
    if (low) Row(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        SideRound(strings.text("Listen"), false, playing == key(false), 48.dp) { hear(false) }
        if (text != null) Surface(
            toggle, ring.weight(1f).semantics { contentDescription = name; role = Role.Button }, enabled = phase != PracticePhase.SCORING,
            shape = CircleShape, color = palette.accent, contentColor = palette.onAccent,
        ) {
            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                mark(23.dp)
                Text(label, Modifier.clearAndSetSemantics { }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else Spacer(Modifier.weight(1f))
        if (slowly) SideRound(strings.text("Slow"), true, playing == key(true), 48.dp) { hear(true) }
    } else Row(modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
        Side(strings.text("Listen"), false, playing == key(false)) { hear(false) }
        if (text != null) Column(Modifier.widthIn(min = 132.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
            Surface(
                toggle, ring.semantics { contentDescription = name; role = Role.Button }, enabled = phase != PracticePhase.SCORING,
                shape = CircleShape, color = palette.accent, contentColor = palette.onAccent,
            ) { Box(Modifier.size(74.dp), Alignment.Center) { mark(32.dp) } }
            Text(label, Modifier.clearAndSetSemantics { }, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        if (slowly) Side(strings.text("Slow"), true, playing == key(true)) { hear(true) } else Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun RowScope.Side(label: String, slow: Boolean, playing: Boolean, onClick: () -> Unit) {
    Column(Modifier.weight(1f).padding(top = 11.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
        SideRound(label, slow, playing, 52.dp, onClick)
        Text(label, Modifier.clearAndSetSemantics { }, fontSize = 13.5.sp, lineHeight = 18.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SideRound(label: String, slow: Boolean, playing: Boolean, size: Dp, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val name = if (playing) appStrings().text("Stop") else label
    Surface(onClick, Modifier.semantics { contentDescription = name; role = Role.Button }, shape = CircleShape, color = palette.bgSoft, contentColor = palette.fg) {
        Box(Modifier.size(size), Alignment.Center) {
            if (slow && !playing) Text("0.5×", Modifier.clearAndSetSemantics { }, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            else Icon(if (playing) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(24.dp))
        }
    }
}

/** VOICE-121: a sentence or a word in the word sheet. The microphone stands at the foot of the sheet: [PracticeSheetBar]. */
@Composable
internal fun PracticeSheet(session: AppSession, request: PracticeRequest, modifier: Modifier = Modifier, low: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    val data = rememberPronunciationData()
    val text = rememberPracticeText(session, data, request)
    if (data == null || text == null) { Box(modifier.height(120.dp)); return }
    if (text.spoken.isEmpty()) { Text(appStrings().text("There is nothing to say here in Mandarin."), modifier, color = palette.muted); return }
    val say = rememberSaying(session, data, PracticeHolder.SHEET, text)
    // A microphone anywhere else has been tapped already: this sheet records as it opens.
    LaunchedEffect(say) { if (say.holder.recordNext === request) { say.holder.recordNext = null; say.holder.start(say.where, text) } }
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        SayPicture(say, if (low) 88.dp else 150.dp, Modifier.clip(RoundedCornerShape(16.dp)))
        SayTalk(say, if (low) 24.dp else 34.dp, Modifier.padding(horizontal = 4.dp)) { request.meaning?.let { Text(it, fontSize = 16.sp, lineHeight = 22.sp, color = palette.muted) } }
        SayRibbon(say, low = low)
    }
}

internal fun practiceBarHeight(low: Boolean): Dp = if (low) 70.dp else 124.dp

@Composable
internal fun PracticeSheetBar(session: AppSession, request: PracticeRequest, modifier: Modifier = Modifier, low: Boolean = false) {
    val data = rememberPronunciationData() ?: return
    val text = rememberPracticeText(session, data, request)?.takeIf { it.spoken.isNotEmpty() } ?: return
    SayDock(rememberSaying(session, data, PracticeHolder.SHEET, text), modifier, low)
}

@Composable
private fun rememberPracticeText(session: AppSession, data: PronunciationData?, request: PracticeRequest): PracticeText? {
    var text by remember(request) { mutableStateOf(if (data != null && request.pinyin.isNotEmpty()) data.practiceText(request.text, request.pinyin) else null) }
    LaunchedEffect(request, data) {
        if (data != null && text == null) text = if (request.pinyin.isNotEmpty()) data.practiceText(request.text, request.pinyin) else session.practiceText(request.text)
    }
    return text
}

/** For a screen reader: good, or which parts were not. */
private fun spokenState(verdict: SyllableVerdict, strings: AppStrings): String =
    if (verdict.missing || verdict.state == SoundState.RIGHT) strings.text(stateName(verdict.state))
    else verdict.said.filter { verdict.part(it)!!.state != SoundState.RIGHT }.joinToString { strings.text(partName(it)) + ": " + strings.text(stateName(verdict.part(it)!!.state)) }

/** The headline and the advice about one syllable (VOICE-104), in the words of [strings]. */
internal class Advice(val title: String, val text: String?)

internal fun PronunciationData.advice(take: PracticeTake, index: Int?, strings: AppStrings, part: SoundPart? = null): Advice {
    val syllables = take.result.syllables
    val texts = texts(strings.lang)
    if (index == null) return Advice(strings.text("That was clear"), strings.text(if (syllables.all { it.state == SoundState.RIGHT }) "Every consonant, vowel and tone was good." else "Nothing was wrong. Tap a character to see how it went."))
    val verdict = syllables[index]
    val said = marked(verdict.reading)
    // With noise around, the recording is to be doubted before the learner.
    val noisy = take.hint == com.szdict.recognition.pronunciation.PracticeRecording.Problem.NOISY
    fun tip(finding: Finding) = if (noisy) strings.text("It is noisy here. Try again closer to the microphone.") else texts.tip(finding)
    val about = part ?: verdict.worst()
    val hint = verdict.part(about)!!.state == SoundState.BETTER
    return when (val finding = finding(verdict, about)) {
        Finding.Good -> Advice(
            when (part) {
                null -> strings.text("{0} was clear", said)
                SoundPart.TONE -> strings.text("The tone of {0} was good", said)
                SoundPart.INITIAL -> strings.text("The consonant {1} in {0} was good", said, verdict.letters(part))
                SoundPart.FINAL -> strings.text("The vowel {1} in {0} was good", said, verdict.letters(part))
            },
            null,
        )
        Finding.NotSaid -> Advice(
            strings.text("We didn't hear {0}", said),
            if (index > 0 && !syllables[index - 1].missing && syllables.drop(index).all { it.missing })
                strings.text("You stopped after {0}. Say it all in one go.", marked(syllables[index - 1].reading))
            else strings.text("Say it all in one go, a little slower."),
        )
        Finding.Heavy -> Advice(strings.text("{0} can be lighter", said), texts.tip(finding))
        is Finding.Mixup -> Advice(
            (if (finding.heardSyllable != null) marked(finding.heardSyllable) to said else finding.label(finding.heard, strings) to finding.label(finding.want, strings)).let { (heard, want) ->
                if (hint) strings.text("{0} sounded a little like {1}", want, heard) else strings.text("We heard {0}, not {1}", heard, want)
            },
            tip(finding),
        )
        is Finding.ToneOff -> Advice(strings.text(if (hint) "{0} sounded a little like the {1}" else "{0} sounded like the {1}", said, strings.toneName(finding.heard)), tip(finding))
    }
}

/** Why there is no score, and how to allow the microphone. */
@Composable
internal fun ProblemText(holder: PracticeHolder, problem: PracticeProblem, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        Text(strings.text(problem.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (problem.text.isNotEmpty()) Text(strings.text(problem.text), style = MaterialTheme.typography.bodyLarge, color = palette.muted)
        if (problem == PracticeProblem.DENIED && holder.deniedForGood) androidx.compose.material3.TextButton(holder::openPermissionSettings) { Text(strings.text("Open app settings")) }
    }
}
