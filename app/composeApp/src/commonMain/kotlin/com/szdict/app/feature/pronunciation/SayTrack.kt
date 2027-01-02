package com.szdict.app.feature.pronunciation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.szdict.app.ui.kit.LocalReduceMotion
import kotlin.math.abs
import kotlin.math.exp

/**
 * A text in time (VOICE-105): when each syllable is heard, in ms, how the mouth moves through it and how its tones go. The clock is
 * that of its [recording]; a text without one gets about the times of somebody who speaks slowly and clearly.
 */
internal class SayTrack(val text: PracticeText, val spans: List<ClosedFloatingPointRange<Float>>, val recording: String?, val plan: MouthPlan, val guides: List<ToneGuide>) {
    val syllables: List<String> = text.spoken.map { it.readings.first() }

    /** The moment that shows syllable [i] while nothing moves. */
    fun rest(i: Int): Float = plan.sounds[i].rest

    /** The signs after each syllable, and before the first one. */
    val before: String = text.pieces.takeWhile { it.readings.isEmpty() }.joinToString("") { it.text }
    val after: List<String> = buildList {
        for (piece in text.pieces) if (piece.readings.isNotEmpty()) add("") else if (isNotEmpty()) this[lastIndex] += piece.text
    }

    /** The syllable that the character at [offset] of the text belongs to. */
    private val starts: List<Int> = buildList {
        var at = 0
        for (piece in text.spoken) { at = text.text.indexOf(piece.text, at).coerceAtLeast(at); add(at); at += piece.text.length }
    }
    fun syllableAt(offset: Int): Int = starts.indexOfLast { it <= offset }.coerceAtLeast(0)
}

internal fun PronunciationData.track(text: PracticeText): SayTrack {
    val said = text.spoken.map { it.readings.first() }
    val alone = said.singleOrNull()?.let { name -> clips[name]?.let { name to listOf(it.open.toFloat()..it.end.toFloat()) } }
    val word = recording(text)?.let { name -> name to wordSpans(name)!! }?.takeIf { it.second.size == said.size }
    val (recording, spans) = word ?: alone ?: (null to slowly(text))
    return SayTrack(text, spans, recording, mouthPlan(said, spans), toneGuides(text))
}

private fun PronunciationData.slowly(text: PracticeText): List<ClosedFloatingPointRange<Float>> = buildList {
    var at = 120f
    var paused = true
    for (piece in text.pieces) {
        val name = piece.readings.firstOrNull()
        if (name == null) { if (!paused) at += PAUSE; paused = true; continue }
        val long = if (name.toneNumber == 5) 220f else ((clips[name]?.let { it.end - it.open } ?: 450) * .6f).coerceIn(250f, 340f)
        add(at..at + long)
        at += long + 10
        paused = false
    }
}

private const val PAUSE = 240f

/** Which moment of a [SayTrack] goes with which moment of a sound: [knots] are pairs of both, in order. The track is shown between [from] and [till] only. */
internal class SoundMap(private val knots: List<Pair<Float, Float>>, val from: Float, val till: Float) {
    fun at(sound: Float): Float {
        val i = knots.indexOfFirst { it.first > sound }
        return when {
            knots.isEmpty() -> sound
            i == 0 -> knots[0].let { (a, x) -> x + sound - a }
            i < 0 -> knots.last().let { (a, x) -> x + sound - a }
            else -> { val (a, x) = knots[i - 1]; val (b, y) = knots[i]; x + (y - x) * (sound - a) / (b - a) }
        }.coerceIn(from, till)
    }

    companion object {
        /** The recording of the whole text, or its voice, whose places are told on the track's own clock. */
        fun whole(track: SayTrack) = SoundMap(emptyList(), track.plan.from, track.plan.till)

        /** A sound of its own, heard from [open] to [end], shown where syllable [index] is. */
        fun one(track: SayTrack, index: Int, open: Float, end: Float): SoundMap = track.spans[index].let { SoundMap(listOf(open to it.start, end to it.endInclusive), it.start - 90, it.endInclusive + 20) }

        /** The learner's voice: each syllable over that of the native speaker. [times]: when each was said, null for one that was not. */
        fun own(track: SayTrack, times: List<ClosedFloatingPointRange<Float>?>): SoundMap {
            val knots = ArrayList<Pair<Float, Float>>()
            times.forEachIndexed { i, said ->
                if (said == null) return@forEachIndexed
                for ((a, x) in listOf(said.start to track.spans[i].start, said.endInclusive to track.spans[i].endInclusive)) knots.lastOrNull().let { last -> if (last == null || a > last.first && x >= last.second) knots += a to x }
            }
            return SoundMap(knots, track.plan.from, track.plan.till)
        }
    }
}

/** Where the line stands on a [track], and the position of the mouth there. It is read while drawing, so that what moves recomposes nothing. */
internal class SayClock(track: SayTrack, ms: Float) {
    var track: SayTrack by mutableStateOf(track)
        private set
    var ms: Float by mutableFloatStateOf(ms)
        private set
    /** A sound moves it. */
    var running: Boolean by mutableStateOf(false)
        private set

    /** Where it would jump, the mouth and the line move there instead: from what was in view, over [turn] from 0 to 1. */
    private var old: Pose? = null
    private var oldMs = ms
    private var turn by mutableFloatStateOf(1f)
    var jumps: Int by mutableIntStateOf(0)
        private set
    /** A finger moves it, or it still rolls on from one. */
    var held = false

    /** For a reader who wants no motion. */
    var still = false

    /** What the line shows. */
    val shown: Float get() = turn.let { if (it >= 1) ms else oldMs + (ms - oldMs) * soft(it) }
    val moment: () -> MouthMoment = {
        val now = this.track.plan.at(this.ms)
        val from = old
        if (turn >= 1 || from == null) now else MouthMoment(from.blend(now.pose, soft(turn)), now.ms, now.voiced, now.breath)
    }

    private fun soft(t: Float) = t * t * (3 - 2 * t)

    /** [finger]: the line is under it already. */
    fun move(to: Float, finger: Boolean = false, on: SayTrack = track) {
        if (!still && (on !== track || abs(to - ms) > JUMP)) {
            val pose = moment().pose
            oldMs = if (finger || on !== track) to else shown
            old = pose
            turn = 0f
            jumps++
        } else if (still) turn = 1f
        track = on
        ms = to
    }

    suspend fun settle() {
        if (turn >= 1) return
        val start = withFrameNanos { it }
        while (turn < 1) withFrameNanos { turn = ((it - start) / 1e6f / TURN).coerceIn(0f, 1f) }
    }

    /** Moves as [clip] is heard, to its end. [playing]: it has not fallen silent. */
    suspend fun run(clip: PracticeHolder.PlayingClip, playing: () -> Boolean) {
        val map = clip.map(track)
        var now = -maxOf(0f, -map.from)
        var last = 0L
        var waited = 0f
        var begun = false
        fun show(at: Float) = move(if (still) track.rest(track.plan.indexAt(at)) else at)
        running = true
        try {
            show(map.at(now))
            while (map.at(now) < map.till) withFrameNanos { frame ->
                val step = if (last == 0L) 0f else ((frame - last) / 1e6f).coerceAtMost(100f)
                last = frame
                val heard = clip.position(track)
                if (heard != null) begun = true
                now = when {
                    // A voice says which character it has come to: the line glides there.
                    clip.voice -> if (!playing()) now + step else if (heard != null) now + (heard - now) * (1 - exp(-step / 70f)) else now
                    // Players report where they are in steps, so the clock is nudged towards it, not set to it.
                    heard != null && now >= 0f && abs(heard - now) > 250f -> heard
                    heard != null && now >= 0f -> now + step * clip.speed * (if (heard - now > 40f) 1.5f else if (now - heard > 40f) .5f else 1f)
                    now < 0f -> minOf(now + step * clip.speed, 0f)
                    // The sound has not begun yet; after a while the mouth moves without it.
                    !begun && waited < 1500f -> { waited += step; now }
                    else -> now + step * clip.speed
                }
                show(map.at(now))
                if (clip.voice && !begun && !playing()) now = Float.MAX_VALUE
            }
        } finally {
            running = false
        }
    }

    private companion object {
        const val JUMP = 90f
        const val TURN = 240f
    }
}

/** Moves [clock] with what [holder] plays for [where], and back to [rest] when it ends. */
@Composable
internal fun SayClockEffect(clock: SayClock, holder: PracticeHolder, where: Long, track: SayTrack, rest: Int) {
    clock.still = LocalReduceMotion.current
    val clip = holder.clip?.takeIf { it.where == where }
    LaunchedEffect(clock.jumps) { clock.settle() }
    val at by rememberUpdatedState(rest)
    LaunchedEffect(clip, track) {
        if (clock.track !== track) clock.move(track.rest(at), on = track)
        if (clip != null) {
            clock.run(clip, holder::sounds)
            holder.clipShown(clip)
            clock.move(track.rest(at))
        }
    }
    // A finger that let go within this syllable leaves the line where it is.
    LaunchedEffect(track, rest, clip == null) { if (clip == null && !clock.held && clock.track === track && track.plan.indexAt(clock.ms) != rest) clock.move(track.rest(rest)) }
}
