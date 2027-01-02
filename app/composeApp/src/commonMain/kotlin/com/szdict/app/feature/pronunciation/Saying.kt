package com.szdict.app.feature.pronunciation

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.PracticeRequest
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.underNotices
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.recognition.pronunciation.PitchPoint
import com.szdict.recognition.pronunciation.PronunciationResult
import com.szdict.recognition.pronunciation.SoundPart
import com.szdict.recognition.pronunciation.SoundState
import com.szdict.recognition.pronunciation.SyllableVerdict
import com.szdict.recognition.pronunciation.pitchLines
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * VOICE-105: what is said at one place, [where]: a word, a sentence, or with [listen] a syllable that can only be listened to. Every
 * place shows the same [SayBody], and [SayDock] with the microphone, which is always in view. [start]: the syllable it is about at first.
 */
internal class Saying(val session: AppSession, val data: PronunciationData, val where: Long, val text: PracticeText, val listen: Boolean, private val start: Int) {
    val holder: PracticeHolder = PracticeHolder.of(session)
    val track: SayTrack = data.track(text)

    private val idle get() = holder.phaseAt(where) == PracticePhase.IDLE
    val problem: PracticeProblem? get() = holder.problemAt(where).takeIf { idle }

    /** The old result goes as soon as a new one is on its way. */
    val take: PracticeTake? get() = holder.takeAt(where, text).takeIf { idle && problem == null }
    val tried: Boolean get() = holder.takeAt(where, text) != null

    /** The syllable that the reader chose, for the take they chose it in. */
    private var chosen: Pair<PracticeTake?, Int>? by mutableStateOf(null)
    val asked: Int? get() = chosen?.takeIf { it.first === take }?.second
    fun ask(i: Int) { chosen = take to i }

    /** The syllable to talk about: the one that was chosen, else the worst. */
    val pick: Int get() = asked ?: take?.let { it.result.first() ?: 0 } ?: start

    var slow: Boolean by mutableStateOf(false)

    fun hear(i: Int) { data.clips[track.syllables[i]]?.let { holder.playSyllable(track.syllables[i], where, i, it) } }
    fun hearAll() = holder.playExample(text, where = where, lead = (-track.plan.from).coerceAtLeast(0f), slow = slow)
    fun hearOwn(i: Int? = null) { take?.let { holder.playVoice(it, where, i) } }

    /** Stops what is played here. */
    fun hush() { if (holder.clip?.where == where) session.stopPlayback() }
}

@Composable
internal fun rememberSaying(session: AppSession, data: PronunciationData, where: Long, text: PracticeText, listen: Boolean = false, start: Int = 0): Saying =
    remember(session, data, where, text, listen, start) { Saying(session, data, where, text, listen, start) }

/**
 * The one layout (VOICE-105): the mouth, [above] what can be chosen, the tones with the scores under them, what plays it, and what to
 * change. [meaning] stands there before the first try. [ground]: the page behind it. [top]: room over the syllable in the picture.
 * [room]: what is in view over the microphone; the picture is lower where the rest needs it. A window that is low has [SayStage].
 */
@Composable
internal fun SayBody(
    say: Saying, picture: Dp, graph: Dp, ground: Color, modifier: Modifier = Modifier, meaning: String? = null, top: Dp = 12.dp, room: Dp = Dp.Infinity, choice: Dp = 0.dp, above: @Composable () -> Unit = {},
) {
    val clock = rememberSayClock(say)
    val at by rememberAt(say, clock)
    val take = say.take
    val rest = with(LocalDensity.current) { graph + 125.sp.toDp() + 18.dp + 58.dp + 62.sp.toDp() + 28.dp } + choice + if (say.text.spoken.size > 5) 44.dp else 0.dp
    val high = if (room == Dp.Infinity) picture else (room - rest).coerceIn(150.dp, picture)
    Column(modifier.fillMaxWidth()) {
        SayPicture(say, clock, at, top, Modifier.fillMaxWidth().height(high))
        above()
        SayTimeline(say, clock, at, take, graph, ground)
        SayPlayer(say, take)
        SayTip(say, take, meaning)
    }
}

@Composable
private fun rememberSayClock(say: Saying): SayClock {
    DisposableEffect(say) { onDispose { say.holder.hidden(say.where) } }
    val clock = remember { SayClock(say.track, say.track.rest(say.pick)) }
    SayClockEffect(clock, say.holder, say.where, say.track, say.pick)
    return clock
}

/** The syllable that is heard, else the one that is talked about. */
@Composable
private fun rememberAt(say: Saying, clock: SayClock) =
    remember(say) { derivedStateOf { if (clock.running && clock.track === say.track) clock.track.plan.indexAt(clock.ms) else say.pick } }

/**
 * VOICE-122: the same for a phone held sideways, over the whole window ([PracticeStage]): left the mouth, what to change and the
 * microphone, all in view; right [above], the tones with the scores and what plays them, and under it [below], which scrolls.
 */
@Composable
internal fun SayStage(say: Saying, meaning: String?, onClose: () -> Unit, above: (@Composable () -> Unit)? = null, below: (@Composable () -> Unit)? = null) {
    val palette = LocalDictionaryPalette.current
    val clock = rememberSayClock(say)
    val at by rememberAt(say, clock)
    val take = say.take
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg).pointerInput(Unit) { }) {
        val start = insets.calculateStartPadding(direction)
        val side = start + ((maxWidth - start - insets.calculateEndPadding(direction)) * .41f).coerceAtMost(420.dp)
        val room = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding()
        val tips = room * .4f
        Row(Modifier.fillMaxSize().padding(bottom = insets.calculateBottomPadding())) {
            Column(Modifier.width(side).fillMaxHeight()) {
                // The picture reaches the edges of the window.
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    SayPicture(say, clock, at, 0.dp, Modifier.fillMaxSize(), PaddingValues(start = start + 16.dp, bottom = 6.dp), atFoot = true)
                    val close = appStrings().text("Close")
                    Box(Modifier.padding(start = start + 4.dp, top = insets.calculateTopPadding() + 4.dp)) {
                        com.szdict.app.ui.kit.WithTooltip(close) { IconButton(onClose) { Icon(Icons.Rounded.Close, close, tint = palette.fg) } }
                    }
                }
                Box(Modifier.padding(start = start).heightIn(max = tips).verticalScroll(rememberScrollState())) { SayTip(say, take, meaning, narrow = true) }
                SayDock(say, Modifier.padding(start = start))
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = insets.calculateTopPadding(), end = insets.calculateEndPadding(direction)),
            ) {
                // The tones have what the rest leaves; of [below] the beginning can be seen.
                val rest = with(LocalDensity.current) { 125.sp.toDp() } + 18.dp + 62.dp + (if (above != null) 46.dp else 0.dp) + (if (below != null) 30.dp else 0.dp) + if (say.text.spoken.size > 5) 46.dp else 0.dp
                above?.invoke()
                SayTimeline(say, clock, at, take, (room - rest).coerceIn(72.dp, 150.dp), palette.bg)
                SayPlayer(say, take)
                below?.invoke()
            }
        }
    }
}

/** The mouth, never cut off, with the syllable it is saying. */
@Composable
private fun SayPicture(say: Saying, clock: SayClock, at: Int, top: Dp, modifier: Modifier, margin: PaddingValues = PaddingValues(start = 16.dp, top = top), atFoot: Boolean = false) {
    val syllable = marked(say.track.syllables[at])
    val label = appStrings().text("The mouth from the side while you say {0}", syllable)
    Box(modifier) {
        MouthView(clock.moment, Modifier.fillMaxSize().semantics { contentDescription = label })
        Text(syllable, Modifier.align(if (atFoot) Alignment.BottomStart else Alignment.TopStart).padding(margin).clearAndSetSemantics { }, color = LocalDictionaryPalette.current.fg, fontSize = if (atFoot) 30.sp else 38.sp, lineHeight = if (atFoot) 36.sp else 42.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

// ---------------------------------------------------------------- the timeline

/** Where the sounds lie across the screen. [fits]: all in view, and the line moves over them; else they slide under a line that stands at [line]. */
private class Lay(track: SayTrack, left: Dp, right: Dp, val line: Dp, least: Dp, usual: Dp) {
    private val from = track.spans.first().start
    private val till = track.spans.last().endInclusive
    private val room = right - left
    val fits: Boolean = track.spans.size == 1 || (room / (till - from)).let { px -> track.spans.minOf { it.endInclusive - it.start } * px >= least && room / track.spans.size.toFloat() >= usual }
    /** For one ms. */
    val px: Dp = if (fits) room / (till - from) else maxOf(.2f, least / 1.dp / 150f).dp
    private val zero = if (fits) left - px * from else 0.dp
    fun x(ms: Float): Dp = zero + px * ms
    val ends: ClosedRange<Dp> = left..right
}

private operator fun Float.times(other: Dp): Dp = other * this

@Composable
private fun SayTimeline(say: Saying, clock: SayClock, at: Int, take: PracticeTake?, graph: Dp, ground: Color) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val track = say.track
    val row = with(density) { 25.sp.toDp() }
    val words = with(density) { 50.sp.toDp() }
    val measurer = rememberTextMeasurer()
    val labels = listOf(SoundPart.INITIAL, SoundPart.FINAL, SoundPart.TONE).map { strings.text(partName(it)) }
    val labelStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, color = palette.muted)
    val left = remember(labels, labelStyle, density) { with(density) { labels.maxOf { measurer.measure(it, labelStyle, maxLines = 1).size.width }.toDp() } } + 32.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        val lay = remember(track, width, left, density) { with(density) { Lay(track, left, width - 16.dp, width * .45f, 30.sp.toDp(), 44.sp.toDp()) } }
        val roll = remember(track) { arrayOfNulls<Job>(1) }
        val now by rememberUpdatedState(say)
        // The line goes to the finger; a tape follows it, and rolls on a little when it is let go.
        fun put(ms: Float) {
            clock.move(ms.coerceIn(track.plan.from, track.plan.till), finger = true)
            track.plan.indexAt(clock.ms).let { if (it != now.pick) now.ask(it) }
        }
        Column(
            Modifier.fillMaxWidth().pointerInput(track, lay) {
                val speed = VelocityTracker()
                val px = lay.px.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { roll[0]?.cancel(); clock.held = true; speed.resetTracking(); now.hush() },
                    onDragCancel = { clock.held = false },
                    onDragEnd = {
                        if (lay.fits || clock.still) clock.held = false
                        else {
                            val v = speed.calculateVelocity().x
                            roll[0] = scope.launch {
                                var before = 0f
                                try {
                                    AnimationState(0f, v).animateDecay(exponentialDecay(1.43f)) { if (clock.running) cancelAnimation() else { put(clock.ms - (value - before) / px); before = value } }
                                } finally { clock.held = false }
                            }
                        }
                    },
                ) { change, by ->
                    change.consume()
                    speed.addPosition(change.uptimeMillis, change.position)
                    if (lay.fits) put((change.position.x - lay.x(0f).toPx()) / px) else put(clock.ms - by / px)
                }
            },
        ) {
        Legend(take != null, toneInk(track.syllables[at].toneNumber))
        Box(
            Modifier.fillMaxWidth().height(graph + words + row * 3).clipToBounds().drawBehind {
                for (level in 1..5 step 2) toneY(level.toFloat(), graph.toPx()).let { drawLine(palette.border, Offset(0f, it), Offset(size.width, it), 1.dp.toPx()) }
            },
        ) {
            // Only the picture of it moves: what it shows is laid out once.
            Box(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).width(lay.x(track.plan.till) + 40.dp).graphicsLayer { translationX = if (lay.fits) 0f else (lay.line - lay.x(clock.shown)).toPx() }) {
                val long = take != null && !take.result.short
                track.text.spoken.forEachIndexed { i, piece ->
                    val verdict = take?.result?.syllables?.get(i)
                    val tap = {
                        roll[0]?.cancel()
                        say.ask(i)
                        if (verdict != null && !verdict.missing) say.hearOwn(i) else say.hear(i)
                    }
                    Syllable(
                        track, i, piece.text, at == i, verdict, remember(take, i) { take?.result?.pitchLines(i).orEmpty() },
                        // In a long text a hint waits until its character is tapped.
                        quiet = long && say.asked != i, graph, words, row, Modifier.offset(x = lay.x(track.spans[i].start)).width(lay.px * (track.spans[i].endInclusive - track.spans[i].start)), tap,
                    )
                }
            }
            if (!lay.fits) {
                Box(Modifier.align(Alignment.TopEnd).width(26.dp).fillMaxHeight().background(Brush.horizontalGradient(listOf(ground.copy(alpha = 0f), ground))))
                Box(Modifier.padding(top = graph + words).width(left + 12.dp).fillMaxHeight().background(Brush.horizontalGradient(.74f to ground, 1f to ground.copy(alpha = 0f))))
            }
            Column(Modifier.padding(start = 16.dp, top = graph + words).clearAndSetSemantics { }) {
                for (label in labels) Box(Modifier.height(row), Alignment.CenterStart) { Text(label, style = labelStyle, maxLines = 1, softWrap = false) }
            }
            val label = strings.text("Moment of the sound")
            val accent = palette.accent
            Canvas(
                Modifier.offset { IntOffset(((if (lay.fits) lay.x(clock.shown).coerceIn(lay.ends.start, lay.ends.endInclusive) else lay.line) - 8.dp).roundToPx(), 0) }.size(16.dp, graph + 8.dp).semantics {
                    contentDescription = label
                    progressBarRangeInfo = ProgressBarRangeInfo(clock.ms.coerceIn(track.plan.from, track.plan.till), track.plan.from..track.plan.till)
                    setProgress { say.hush(); put(it); true }
                },
            ) {
                drawLine(accent, Offset(size.width / 2, 0f), Offset(size.width / 2, graph.toPx()), 2.dp.toPx())
                if (lay.fits) drawCircle(accent, 7.dp.toPx(), Offset(size.width / 2, graph.toPx()))
            }
        }
        if (!lay.fits) Strip(say, clock, at, take)
        }
    }
}

/** Which line is whose, once there are two. */
@Composable
private fun Legend(shown: Boolean, ink: Color) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Row(Modifier.fillMaxWidth().heightIn(min = 18.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp, Alignment.End), Alignment.CenterVertically) {
        if (shown) for ((name, color, high) in listOf(Triple("native", ink.copy(alpha = .45f), 8.dp), Triple("you", palette.fg, 3.dp))) Row(Modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Box(Modifier.size(16.dp, high).background(color, CircleShape))
            Text(strings.text(name), color = palette.muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

/** One syllable: its tone with the learner's voice over it, how it is written, and under it its three parts: first what to say, then how it went. */
@Composable
private fun Syllable(
    track: SayTrack, i: Int, character: String, on: Boolean, verdict: SyllableVerdict?, voice: List<List<PitchPoint>>, quiet: Boolean, graph: Dp, words: Dp, row: Dp, modifier: Modifier, onTap: () -> Unit,
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val name = track.syllables[i]
    val ink = toneInk(name.toneNumber)
    val guide = track.guides[i]
    val missing = verdict?.missing == true
    val spoken = character + ", " + marked(name) + if (verdict == null) "" else ", " + spokenState(verdict, quiet, strings)
    Column(
        modifier.fillMaxHeight().clip(SyllableShape).background(if (on) palette.accentSoft else Color.Transparent).clickable(onClick = onTap)
            .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; selected = on; onClick(null) { onTap(); true } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.fillMaxWidth().height(graph).alpha(if (missing) .4f else 1f)) {
            toneBand(guide.line, guide.stray, ink.copy(alpha = ink.alpha * .15f))
            toneLine(guide.line, ink, 4.dp)
            for (line in voice) voiceLine(line, palette.fg, 2.6.dp)
        }
        Column(Modifier.height(words).alpha(if (missing) .4f else 1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(marked(name), Free, color = ink, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false)
            Text(character, Free, color = ink, fontSize = 26.sp, lineHeight = 30.sp, maxLines = 1, softWrap = false)
        }
        for (part in Parts) Box(Modifier.height(row), Alignment.Center) {
            val points = verdict?.points(part)
            when {
                verdict == null -> Text(toSay(name, part, strings), Free, color = palette.muted, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, softWrap = false)
                points == null -> Text("–", Free, color = palette.muted, fontSize = 15.sp, lineHeight = 20.sp)
                else -> {
                    val state = verdict.part(part)!!.state
                    Text("$points", Free, color = if (quiet && state == SoundState.BETTER) palette.muted else palette.ink(state), fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

private val SyllableShape = RoundedCornerShape(12.dp)
private val Parts = listOf(SoundPart.INITIAL, SoundPart.FINAL, SoundPart.TONE)

/** A text may be wider than its syllable is long. */
private val Free = Modifier.wrapContentWidth(Alignment.CenterHorizontally, unbounded = true)

/** What there is to say: `m`, `ei`, `2nd`. */
private fun toSay(syllable: String, part: SoundPart, strings: AppStrings): String {
    val sounds = com.szdict.recognition.pronunciation.Syllables.split(syllable) ?: return ""
    return when (part) {
        SoundPart.INITIAL -> if (sounds.initial < 0) "–" else soundLabel(sounds.initialName)
        SoundPart.FINAL -> (if (sounds.initial < 0) soundLabel(syllable.toneless.removeSuffix("r")) else soundLabel(sounds.finalName)) + if (sounds.er) "r" else ""
        SoundPart.TONE -> strings.text(when (sounds.tone) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; 4 -> "4th"; else -> "light" })
    }
}

/** A sentence that does not fit, all in view, to jump in: the syllable in the line is underlined, what went wrong has its colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Strip(say: Saying, clock: SayClock, at: Int, take: PracticeTake?) {
    val palette = LocalDictionaryPalette.current
    val track = say.track
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), Arrangement.Center) {
        track.text.spoken.forEachIndexed { i, piece ->
            val state = take?.result?.syllables?.get(i)?.state
            val ink = if (state == SoundState.WRONG || state == SoundState.MISSING) palette.ink(state) else palette.fg
            val accent = palette.accent
            val open = track.before.takeIf { i == 0 }.orEmpty()
            val close = track.after[i]
            Row(
                Modifier.clickable { say.hush(); say.ask(i); clock.move(track.rest(i)) }.heightIn(min = 40.dp).semantics(mergeDescendants = true) { role = Role.Button; selected = i == at }, verticalAlignment = Alignment.CenterVertically,
            ) {
                if (open.isNotEmpty()) Text(open, fontSize = 20.sp, lineHeight = 28.sp)
                Text(
                    piece.text, Modifier.drawBehind { if (i == at) drawLine(accent, Offset(1.dp.toPx(), size.height), Offset(size.width - 1.dp.toPx(), size.height), 2.dp.toPx()) }.padding(horizontal = 1.dp),
                    color = ink, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = if (i == at || ink != palette.fg) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
                )
                if (close.isNotEmpty()) Text(close, fontSize = 20.sp, lineHeight = 28.sp)
            }
        }
    }
}

// ---------------------------------------------------------------- what plays it

@Composable
private fun SayPlayer(say: Saying, take: PracticeTake?) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val playing by say.session.playing.collectAsState()
    val native = (playing as? PracticeHolder.ExampleKey)?.text == say.text || say.listen && playing is PracticeHolder.SoundKey
    val own = playing.let { it is PracticeHolder.VoiceKey && it.take === take && it.index == null }
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        val name = strings.text(if (native) "Stop" else "Play")
        Surface({ if (native) say.session.stopPlayback() else say.hearAll() }, Modifier.semantics { contentDescription = name; role = Role.Button }, shape = CircleShape, color = palette.fg, contentColor = palette.panel) {
            Box(Modifier.size(48.dp), Alignment.Center) { Icon(if (native) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, Modifier.size(28.dp)) }
        }
        Row(Modifier.background(palette.bgSoft, CircleShape).padding(3.dp)) {
            for (half in listOf(false, true)) {
                val on = say.slow == half
                val speed = strings.text(if (half) "Half speed" else "Normal speed")
                Box(
                    Modifier.clip(CircleShape).background(if (on) palette.panel else Color.Transparent).clickable { if (!on) { say.hush(); say.slow = half } }
                        .clearAndSetSemantics { contentDescription = speed; role = Role.RadioButton; selected = on; onClick(null) { say.slow = half; true } }.size(44.dp, 42.dp),
                    Alignment.Center,
                ) { Text(if (half) "½×" else "1×", color = palette.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
        Spacer(Modifier.weight(1f))
        if (take != null) {
            ScoreRing(take.result)
            val mine = strings.text("Hear your whole recording")
            Surface({ say.hearOwn() }, Modifier.semantics { contentDescription = mine; role = Role.Button }, shape = CircleShape, color = palette.panel, contentColor = palette.fg, border = BorderStroke(1.dp, palette.border)) {
                Row(Modifier.heightIn(min = 46.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Icon(if (own) Icons.Rounded.Stop else Icons.Rounded.Person, null, Modifier.size(20.dp))
                    Text(strings.text("You"), Modifier.clearAndSetSemantics { }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

/** How good the whole is, of 100. Nothing while a part of it was not said. */
@Composable
private fun ScoreRing(result: PronunciationResult) {
    val points = result.points ?: return
    val palette = LocalDictionaryPalette.current
    val ink = palette.ink(result.grade)
    val name = appStrings().text("Score: {0} of 100", points)
    Box(
        Modifier.size(46.dp).clearAndSetSemantics { contentDescription = name }.drawBehind {
            val inset = 4.6.dp.toPx()
            val box = Size(size.width - 2 * inset, size.height - 2 * inset)
            val stroke = Stroke(4.6.dp.toPx(), cap = StrokeCap.Round)
            drawArc(palette.border, 0f, 360f, false, Offset(inset, inset), box, style = stroke)
            drawArc(ink, -90f, 3.6f * points, false, Offset(inset, inset), box, style = stroke)
        },
        Alignment.Center,
    ) { Text("$points", color = ink, fontSize = with(LocalDensity.current) { 16.dp.toSp() }, fontWeight = FontWeight.Bold, maxLines = 1) }
}

// ---------------------------------------------------------------- what to change

/** What to know: first what it means, then, in the same place, how it went: one thing at a time (VOICE-104). */
@Composable
private fun SayTip(say: Saying, take: PracticeTake?, meaning: String?, narrow: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val problem = say.problem
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(take, problem) { if (take != null || problem != null) { kotlinx.coroutines.delay(60); requester.bringIntoView() } }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).bringIntoViewRequester(requester).semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 18.dp, end = if (take != null) 6.dp else 18.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            problem != null -> ProblemText(say.holder, problem)
            take != null -> {
                val about = say.asked ?: take.result.first()
                val advice = remember(take, about, strings.lang) { say.data.advice(take, about, strings) }
                val state = about?.let { take.result.syllables[it].state } ?: SoundState.RIGHT
                val title: @Composable () -> Unit = { Text(advice.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = if (state == SoundState.MISSING) palette.fg else palette.ink(state)) }
                val text: @Composable () -> Unit = { advice.text?.let { Text(it, fontSize = 15.sp, lineHeight = 20.sp) } }
                val playing by say.session.playing.collectAsState()
                val i = say.pick
                val sounds: @Composable () -> Unit = {
                    Small(Icons.Rounded.Hearing, strings.text("Hear this syllable"), (playing as? PracticeHolder.SoundKey)?.let { it.where == say.where && it.index == i } == true) { say.hear(i) }
                    if (!take.result.syllables[i].missing) Small(Icons.Rounded.Person, strings.text("Hear how you said this syllable"), playing == PracticeHolder.VoiceKey(take, i)) { say.hearOwn(i) }
                }
                // The advice has the whole width where that is small.
                if (narrow) Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { title() }; sounds() }
                    Box(Modifier.padding(end = 12.dp)) { text() }
                } else {
                    Column(Modifier.weight(1f)) { title(); text() }
                    sounds()
                }
            }
            meaning != null -> Text(meaning, fontSize = 16.sp, lineHeight = 22.sp, color = palette.muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Small(icon: ImageVector, name: String, on: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    com.szdict.app.ui.kit.WithTooltip(name) { IconButton(onClick) { Icon(icon, name, tint = if (on) palette.accent else palette.fg) } }
}

/** The microphone, wide and always in view. [onRecord] comes before a recording. */
@Composable
internal fun SayDock(say: Saying, modifier: Modifier = Modifier, onRecord: () -> Unit = {}) {
    if (say.listen) return
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val phase = say.holder.phaseAt(say.where)
    val recording = phase == PracticePhase.RECORDING
    val label = when {
        recording -> strings.text("Listening…")
        phase == PracticePhase.SCORING -> strings.text("One moment…")
        say.tried -> strings.text("Say it again")
        say.text.spoken.size > 4 -> strings.text("Say the sentence")
        else -> strings.text("Say {0}", say.text.text)
    }
    val name = if (recording) strings.text("Stop recording") else label
    Surface(
        { if (!recording) onRecord(); say.holder.toggle(say.where, say.text) },
        modifier.underNotices().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp).widthIn(max = 560.dp).fillMaxWidth().drawBehind {
            if (!recording) return@drawBehind
            val grow = (3 + 7 * say.holder.level).dp.toPx()
            drawRoundRect(palette.accent.copy(alpha = .28f), Offset(-grow, -grow), Size(size.width + 2 * grow, size.height + 2 * grow), CornerRadius(size.height / 2 + grow))
        }.semantics { contentDescription = name; role = Role.Button },
        enabled = phase != PracticePhase.SCORING, shape = CircleShape, color = palette.accent, contentColor = palette.onAccent,
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (phase == PracticePhase.SCORING) CircularProgressIndicator(Modifier.size(24.dp), color = LocalContentColor.current, strokeWidth = 3.dp)
            else Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.Mic, null, Modifier.size(25.dp))
            Text(label, Modifier.clearAndSetSemantics { }, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------------------------------------------------------------- in the word sheet

/** VOICE-121: a sentence or a word in the word sheet. The microphone stands at the foot of the sheet: [PracticeSheetBar]. */
@Composable
internal fun PracticeSheet(session: AppSession, request: PracticeRequest, modifier: Modifier = Modifier, top: Dp = 22.dp, room: Dp = Dp.Infinity) {
    val palette = LocalDictionaryPalette.current
    val data = rememberPronunciationData()
    val text = rememberPracticeText(session, data, request)
    if (data == null || text == null) { Box(modifier.height(120.dp)); return }
    if (text.spoken.isEmpty()) { Text(appStrings().text("There is nothing to say here in Mandarin."), modifier.padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 16.dp), color = palette.muted); return }
    SayBody(rememberSheetSaying(session, data, text, request), 214.dp, 106.dp, palette.panel, modifier, request.meaning, top, room)
}

@Composable
private fun rememberSheetSaying(session: AppSession, data: PronunciationData, text: PracticeText, request: PracticeRequest): Saying {
    val say = rememberSaying(session, data, PracticeHolder.SHEET, text)
    // A microphone anywhere else has been tapped already: this sheet records as it opens.
    LaunchedEffect(say) { if (say.holder.recordNext === request) { say.holder.recordNext = null; say.holder.start(say.where, text) } }
    return say
}

/** The same over the whole window, for a phone held sideways (VOICE-122). */
@Composable
internal fun PracticeSheetStage(session: AppSession, request: PracticeRequest, onClose: () -> Unit) {
    val data = rememberPronunciationData()
    val text = rememberPracticeText(session, data, request)
    if (data != null && text != null && text.spoken.isNotEmpty()) { SayStage(rememberSheetSaying(session, data, text, request), request.meaning, onClose); return }
    val palette = LocalDictionaryPalette.current
    Row(Modifier.fillMaxSize().background(palette.bg).pointerInput(Unit) { }.safeDrawingPadding().padding(4.dp), Arrangement.spacedBy(12.dp)) {
        val close = appStrings().text("Close")
        com.szdict.app.ui.kit.WithTooltip(close) { IconButton(onClose) { Icon(Icons.Rounded.Close, close, tint = palette.fg) } }
        if (text != null) Text(appStrings().text("There is nothing to say here in Mandarin."), Modifier.padding(top = 12.dp), color = palette.muted)
    }
}

/** How much room the microphone takes at the foot of a page. */
internal val PracticeBarHeight: Dp = 76.dp

@Composable
internal fun PracticeSheetBar(session: AppSession, request: PracticeRequest, modifier: Modifier = Modifier) {
    val data = rememberPronunciationData() ?: return
    val text = rememberPracticeText(session, data, request)?.takeIf { it.spoken.isNotEmpty() } ?: return
    SayDock(rememberSaying(session, data, PracticeHolder.SHEET, text), modifier)
}

@Composable
private fun rememberPracticeText(session: AppSession, data: PronunciationData?, request: PracticeRequest): PracticeText? {
    var text by remember(request) { mutableStateOf(if (data != null && request.pinyin.isNotEmpty()) data.practiceText(request.text, request.pinyin) else null) }
    LaunchedEffect(request, data) {
        if (data != null && text == null) text = if (request.pinyin.isNotEmpty()) data.practiceText(request.text, request.pinyin) else session.practiceText(request.text)
    }
    return text
}

/** For a screen reader: the score of a syllable, and which parts were not good. [quiet]: only what was wrong. */
private fun spokenState(verdict: SyllableVerdict, quiet: Boolean, strings: AppStrings): String {
    val points = verdict.points ?: return strings.text(stateName(SoundState.MISSING))
    val parts = verdict.said.filter { verdict.part(it)!!.state.let { s -> s == SoundState.WRONG || s == SoundState.BETTER && !quiet } }
    return strings.text("Score: {0} of 100", points) + parts.joinToString("") { ". " + strings.text(partName(it)) + ": " + strings.text(stateName(verdict.part(it)!!.state)) }
}

/** The headline and the advice about one syllable (VOICE-104), in the words of [strings]. */
internal class Advice(val title: String, val text: String?)

internal fun PronunciationData.advice(take: PracticeTake, index: Int?, strings: AppStrings): Advice {
    val syllables = take.result.syllables
    val texts = texts(strings.lang)
    if (index == null) return Advice(strings.text("That was clear"), strings.text(
        when {
            syllables.all { it.state == SoundState.RIGHT } -> "Every consonant, vowel and tone was good."
            // The score is not hidden by kind words (VOICE-104).
            (take.result.points ?: 100) < 80 -> "Nothing was wrong, but it can be clearer. Try it once more."
            else -> "Nothing was wrong. Tap a character to see how it went."
        },
    ))
    val verdict = syllables[index]
    val said = marked(verdict.reading)
    // With noise around, the recording is to be doubted before the learner.
    val noisy = take.hint == com.szdict.recognition.pronunciation.PracticeRecording.Problem.NOISY
    fun tip(finding: Finding) = if (noisy) strings.text("It is noisy here. Try again closer to the microphone.") else texts.tip(finding)
    val about = verdict.worst()
    val hint = verdict.part(about)!!.state == SoundState.BETTER
    return when (val finding = finding(verdict, about)) {
        Finding.Good -> Advice(strings.text("{0} was clear", said), null)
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
