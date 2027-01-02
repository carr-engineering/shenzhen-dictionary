package com.szdict.app.feature.pronunciation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.recognition.pronunciation.Syllables
import kotlinx.coroutines.launch

@Composable
internal fun rememberPronunciationData(): PronunciationData? {
    var data by remember { mutableStateOf(PronunciationData.loaded) }
    LaunchedEffect(Unit) { if (data == null) data = PronunciationData.load() }
    return data
}

/**
 * VOICE-112: the open sound: its tones as tabs, the mouth, how to say it, and a common word to say it in, with the microphone
 * always in view. [full]: under the word also what happens in time and how to say each part. [head] is what drags the panel it may stand in;
 * [handle] stands on top of it. [low]: for a window that is not high.
 */
@Composable
internal fun SoundPane(
    session: AppSession, data: PronunciationData, where: Long, syllable: String, onPick: (String) -> Unit, picture: Dp, full: Boolean, low: Boolean,
    modifier: Modifier = Modifier, head: Modifier = Modifier, onRecord: () -> Unit = {}, handle: @Composable () -> Unit = { Spacer(Modifier.height(8.dp)) },
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val script = settings.script(DictMode.MANDARIN)
    val word = data.words(syllable).firstOrNull()
    val text = remember(word, script) { word?.let { data.practiceText(it.text(script), it.pinyin) } }
    val say = rememberSaying(session, data, where, text)
    // The colour of the tone, thin, over the page's own.
    val ground by animateColorAsState(toneInk(syllable.toneNumber).copy(alpha = .11f).compositeOver(palette.panel))
    Column(modifier) {
        Column(head.background(ground)) {
            handle()
            ToneTabs(data, syllable, low) { picked -> onPick(picked); say.hearSyllable(picked) }
            SayPicture(say, picture, shows = syllable, ground = ground, lips = full)
        }
        // The microphone below it stays: this part scrolls where it does not fit.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp), Arrangement.spacedBy(if (full) 12.dp else 6.dp)) {
            if (text == null) {
                if (!full && !low) Hint(session, data, syllable)
                Text(strings.text("No common word has this syllable. Listen and say it along."), fontSize = 16.sp, lineHeight = 22.sp, color = palette.muted)
            } else {
                SayTalk(say, if (full || low) 26.dp else 82.dp) {
                    if (!full && !low) Hint(session, data, syllable)
                    InAWord(word!!.meaning)
                }
                SayRibbon(say, low = low)
            }
            if (full) {
                val plan = remember(syllable) { data.mouthPlan(syllable)!! }
                val sounds = remember(syllable) { Syllables.split(syllable)!! }
                val air = if (data.consonants[sounds.initialName]?.air == "puff") " + " + strings.text("air") else ""
                TimeStrip(plan, soundLabel(sounds.initialName) + air, soundLabel(sounds.finalName), data.line(syllable), toneInk(syllable.toneNumber), { say.clock?.ms ?: plan.still }) {
                    if (session.playing.value is PracticeHolder.SoundKey) session.stopPlayback()
                    say.clock?.hold(plan, it)
                }
                HowTo(data, syllable)
                Characters(session, data, syllable)
            }
        }
        SayDock(say, Modifier.navigationBarsPadding(), low, alone = syllable, onRecord = onRecord)
    }
}

/** The tones of the open syllable, each with its line; a tap says it. */
@Composable
private fun ToneTabs(data: PronunciationData, syllable: String, low: Boolean, onPick: (String) -> Unit) {
    val strings = appStrings()
    val base = syllable.toneless
    val there = data.tones(base)
    val size = when (base.length) { 1, 2 -> 34; 3 -> 32; 4 -> 27; 5 -> 23; else -> 19 }.let { if (low) minOf(it, 24) else it }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        for (tone in 1..5) {
            if (tone == 5 && 5 !in there) continue
            val exists = tone in there
            val on = tone == syllable.toneNumber
            val ink = toneInk(tone).let { if (exists) it else it.copy(alpha = .35f) }
            val name = marked("$base$tone") + ", " + strings.toneName(tone)
            val line = remember(base, tone) { data.line("$base$tone")?.levels ?: data.toneLine(tone) }
            Column(
                Modifier.weight(1f).clickable(enabled = exists) { onPick("$base$tone") }.semantics { selected = on; contentDescription = name; role = Role.Tab }.padding(horizontal = 5.dp),
                Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
            ) {
                Text(marked("$base$tone"), Modifier.clearAndSetSemantics { }, color = ink, fontSize = size.sp, lineHeight = (size * 1.25f).sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
                if (!low) ToneCurve(line, ink, Modifier.fillMaxWidth(.72f).height(20.dp), if (on) 3.2.dp else 2.2.dp)
                Box(Modifier.fillMaxWidth().height(3.dp).background(if (on) ink else Color.Transparent, CircleShape))
            }
        }
    }
}

/** How to say it in two lines, with characters that sound so beside them. */
@Composable
private fun Hint(session: AppSession, data: PronunciationData, syllable: String) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val texts = data.texts(strings.lang)
    val sounds = remember(syllable) { Syllables.split(syllable)!! }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            for (name in listOf(sounds.initialName, sounds.finalName)) if (name.isNotEmpty()) Row(Modifier.semantics(mergeDescendants = true) { }) {
                Text(soundLabel(name), Modifier.widthIn(min = 38.dp), fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    texts.like[name]?.let { starred(strings.text("like {0}", it)) } ?: androidx.compose.ui.text.AnnotatedString(texts.how[name].orEmpty()),
                    fontSize = 16.sp, lineHeight = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (texts.like[name] == null) palette.muted else palette.fg,
                )
            }
        }
        Characters(session, data, syllable, Modifier.widthIn(max = 150.dp))
    }
}

/** One or two common characters with this syllable and tone; a tap opens the sheet of the dictionary, as for a character of a text. */
@Composable
private fun Characters(session: AppSession, data: PronunciationData, syllable: String, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val script = settings.script(DictMode.MANDARIN)
    val scope = rememberCoroutineScope()
    Column(modifier) {
        for (c in data.characters[syllable].orEmpty()) {
            val text = c.text(script)
            Row(
                Modifier.clickable {
                    scope.launch {
                        val passage = session.dictionary(DictMode.MANDARIN).analyse(text)
                        session.openWordSheet(WordSheetRequest("syllable", passage, 0, DictMode.MANDARIN, nested = true))
                    }
                },
                Arrangement.spacedBy(6.dp),
            ) {
                Text(text, Modifier.alignByBaseline(), fontSize = 18.sp, lineHeight = 23.sp, maxLines = 1)
                Text(c.meaning, Modifier.alignByBaseline(), fontSize = 14.5.sp, lineHeight = 23.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** What happens in time under the mouth: the consonant, then the vowel, and the voice going through its tone. The line can be dragged. */
@Composable
private fun TimeStrip(plan: MouthPlan, consonant: String, vowel: String, pitch: NativeLine?, ink: Color, now: () -> Float, onSeek: (Float) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge.copy(color = palette.fg, fontWeight = FontWeight.SemiBold)
    val first = remember(consonant, style) { measurer.measure(consonant, style, maxLines = 1) }
    val second = remember(vowel, style) { measurer.measure(vowel, style, maxLines = 1) }
    var width by remember { mutableFloatStateOf(1f) }
    val label = strings.text("Moment of the sound")
    fun seek(x: Float) = onSeek(plan.from + (x / width).coerceIn(0f, 1f) * (plan.till - plan.from))
    val field = 46.dp
    Canvas(
        Modifier.fillMaxWidth().height(field + 20.dp).onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(plan) { detectTapGestures { seek(it.x) } }
            .pointerInput(plan) { detectDragGestures(onDragStart = { seek(it.x) }) { change, _ -> change.consume(); seek(change.position.x) } }
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(now().coerceIn(plan.from, plan.till), plan.from..plan.till)
                setProgress { onSeek(it.coerceIn(plan.from, plan.till)); true }
            },
    ) {
        fun x(ms: Float) = (ms - plan.from) / (plan.till - plan.from) * size.width
        val high = field.toPx()
        val round = CornerRadius(9.dp.toPx())
        val gap = 2.dp.toPx()
        val sound = maxOf(plan.voice.start, plan.open)
        val vowelFrom = if (consonant.isEmpty()) x(plan.open) else x(maxOf(sound, plan.open + 24))
        val vowelTill = x(plan.voice.endInclusive)
        if (consonant.isNotEmpty()) {
            val from = x(plan.open)
            drawRoundRect(palette.mouth.air, Offset(from, 0f), Size((vowelFrom - gap - from).coerceAtLeast(2f), high), round, alpha = .2f)
            // A short consonant has no room for its name: it stands before it.
            drawText(first, topLeft = Offset(if (vowelFrom - from > first.size.width) from else (vowelFrom - gap * 3 - first.size.width).coerceAtLeast(0f), high + gap))
        }
        drawRoundRect(palette.mouth.tongue, Offset(vowelFrom, 0f), Size((vowelTill - vowelFrom).coerceAtLeast(2f), high), round, alpha = .16f)
        drawText(second, topLeft = Offset(vowelFrom + gap, high + gap))
        pitch?.levels?.let { line ->
            val from = x(pitch.from.toFloat())
            // The line keeps clear of the ends of its field: it is given a little more than its time.
            inset(0f, 0f, 0f, size.height - high) { toneLine(line, ink, 3.5.dp, left = from - 7.dp.toPx(), width = x(pitch.till.toFloat()) - from + 14.dp.toPx()) }
        }
        val at = x(now().coerceIn(plan.from, plan.till))
        drawLine(palette.fg, Offset(at, 0f), Offset(at, high + 3.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
    }
}

/** The consonant and the vowel in words, with an English word that has the sound where there is one. */
@Composable
private fun HowTo(data: PronunciationData, syllable: String) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val texts = data.texts(strings.lang)
    val sounds = Syllables.split(syllable)!!
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (name in listOf(sounds.initialName, sounds.finalName)) {
            if (name.isEmpty()) continue
            Row(Modifier.semantics(mergeDescendants = true) { }, Arrangement.spacedBy(10.dp)) {
                Text(soundLabel(name), Modifier.width(40.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f)) {
                    texts.like[name]?.let { Text(starred(strings.text("like {0}", it)), fontSize = 16.sp, lineHeight = 22.sp) }
                    val notes = listOfNotNull(texts.how[name], texts.trap[name], texts.writtenU.takeIf { name == sounds.finalName && name.startsWith("v") && 'u' in syllable })
                    Text(notes.joinToString(if (strings.lang == com.szdict.core.api.UiLang.EN) " " else ""), fontSize = 16.sp, lineHeight = 22.sp, color = palette.muted)
                }
            }
        }
    }
}
