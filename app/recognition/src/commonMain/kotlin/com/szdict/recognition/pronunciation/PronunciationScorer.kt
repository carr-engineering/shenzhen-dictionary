package com.szdict.recognition.pronunciation

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The listening networks themselves (ARCH-215), native code on every platform; the numbers are described in `scorer.h`. */
interface PronunciationNet {
    fun add(bytes: ByteArray, shapes: IntArray, ear: Int, blocks: Int, tones: Int, judges: Int, prior: FloatArray)
    fun score(audio: FloatArray, sounds: IntArray, counts: IntArray, wideTone: Int, wideSound: Int): FloatArray?
    fun clear()
}

enum class SoundPart { TONE, INITIAL, FINAL }

/** The order is from good to bad. */
/** How a part went, from good to bad. [BETTER]: could be better, a hint and no mistake (VOICE-104). */
enum class SoundState { RIGHT, BETTER, WRONG, MISSING }

/**
 * The verdict on one tone, consonant or vowel. [heard] and [want] are places in [Syllables]' lists, for a tone the tone minus one.
 * [chance]: that a teacher would call it a mistake. [weight]: the same in parts of the limit in `model.txt`, so that it
 * means the same for every kind and for what was stored earlier (SET-046).
 */
class PartVerdict(val state: SoundState, val heard: Int, val want: Int, val chance: Double = 0.0, val weight: Double = 0.0)

/** [from] to [till]: the stretch to play and draw, in steps of 10 ms. */
class SyllableVerdict(
    val reading: String,
    val tone: PartVerdict,
    val initial: PartVerdict?,
    val final: PartVerdict,
    val start: Int,
    val end: Int,
    /** A little word that is always light, such as 的, was said with a full tone: worth a tip, no mistake (VOICE-108). */
    val heavy: Boolean = false,
) {
    val parts: List<PartVerdict> = listOfNotNull(tone, initial, final)
    val state: SoundState = parts.maxOf { it.state }
    val missing: Boolean get() = state == SoundState.MISSING
    var from: Int = 0
        internal set
    var till: Int = 0
        internal set

    fun part(kind: SoundPart): PartVerdict? = when (kind) {
        SoundPart.TONE -> tone
        SoundPart.INITIAL -> initial
        SoundPart.FINAL -> final
    }

    /**
     * How well a part was said, from 0 to 100 (VOICE-104): 80 and more is good, 60 and more could be better. Null if it was not said or is
     * not there. It never says something else than the state: a tone that may be either one is good, however doubtful it was.
     */
    fun points(kind: SoundPart): Int? {
        val part = part(kind)?.takeIf { it.state != SoundState.MISSING } ?: return null
        val at = doubleArrayOf(0.0, HINT[kind.ordinal], MISTAKE[kind.ordinal], 1.0)
        val worth = doubleArrayOf(100.0, 80.0, 60.0, 0.0)
        val chance = part.chance.coerceIn(0.0, 1.0)
        val i = (1..3).first { chance <= at[it] }
        val points = (worth[i - 1] + (worth[i] - worth[i - 1]) * (chance - at[i - 1]) / (at[i] - at[i - 1])).roundToInt()
        return when (part.state) {
            SoundState.RIGHT -> points.coerceAtLeast(80)
            SoundState.BETTER -> points.coerceIn(60, 79)
            else -> points.coerceAtMost(59)
        }
    }

    /** The syllable is as good as its worst part. */
    val points: Int? get() = SoundPart.entries.mapNotNull(::points).minOrNull()?.takeIf { !missing }
}

/** From these chances of a mistake on a part could be better, or is one (VOICE-104): tone, consonant, vowel. */
private val HINT = doubleArrayOf(.2, .1, .1)
private val MISTAKE = doubleArrayOf(.4, .25, .25)

/** What was heard in one recording of a text. [pitch] in Hz for every 10 ms, 0 where there is none. */
class PronunciationResult(val syllables: List<SyllableVerdict>, val pitch: FloatArray) {
    /** The text was read to its end. */
    val finished: Boolean get() = !syllables.last().missing

    /** The mean of its syllables, 0 to 100; null while some of them were not said. */
    val points: Int? get() = syllables.map { it.points ?: return null }.average().roundToInt()

    /** Hardly anything was right: most likely something else was said (VOICE-109). Too little to tell in a short text. */
    val otherText: Boolean
        get() = syllables.size >= OTHER_TEXT_FROM && syllables.filter { !it.missing }.flatMap { it.parts }.let { said -> said.isNotEmpty() && said.sumOf { it.chance } / said.size > OTHER_TEXT }

    private companion object {
        const val OTHER_TEXT_FROM = 4
        const val OTHER_TEXT = .3
    }
}

/**
 * Judges a recording against its text (VOICE-100): which tone, consonant and vowel was heard in every syllable. A port
 * of `Scorer.java` and `Curves.java` of the shenzhen-pronunciation repository, which has the training and the measurements.
 */
class PronunciationScorer(private val net: PronunciationNet, file: (String) -> ByteArray) {
    /** When a part deserves a remark (`train/judge.py`): the limit, the start of the sum and its weights. */
    private val judges = arrayOfNulls<DoubleArray>(3)
    /** How much it counts that another sound was heard: expected, heard. */
    private val table = arrayOfNulls<Array<DoubleArray>>(3)
    private var wideTone = 0
    private var wideSound = 0

    init {
        net.clear()
        val lines = file("model.txt").decodeToString().split('\n')
        lines.forEachIndexed { i, line ->
            val f = line.split(' ')
            when (f[0]) {
                "wide" -> { wideTone = f[1].toInt(); wideSound = f[2].toInt() }
                "judge" -> judges[f[1].toInt()] = DoubleArray(f.size - 2) { f[it + 2].toDouble() }
                "table" -> {
                    val size = f[2].toInt()
                    table[f[1].toInt()] = Array(size) { row -> DoubleArray(size) { f[3 + row * size + it].toDouble() } }
                }
                "net" -> {
                    val shapes = lines[i + 1].trim().split(' ').map { it.toInt() }.toIntArray()
                    val prior = lines[i + 2].trim().split(' ').map { it.toFloat() }.toFloatArray()
                    net.add(file(f[1] + ".bin"), shapes, f[2].toInt(), f[3].toInt(), f[4].toInt(), f[5].toInt(), prior)
                }
            }
        }
    }

    /**
     * [readings]: the accepted syllables of each character, the likeliest first. Null if the recording is too short.
     * [audio] is 16 kHz mono.
     */
    fun score(audio: FloatArray, readings: List<List<String>>): PronunciationResult? {
        val accepted = readings.map { all -> all.map { requireNotNull(Syllables.split(it)) { "not a syllable: $it" } } }
        if (accepted.isEmpty()) return null
        val counts = IntArray(accepted.size)
        val sounds = ArrayList<Int>()
        accepted.forEachIndexed { i, all ->
            val s = all.first()
            val before = sounds.size
            if (s.initial >= 0) sounds += 1 + s.initial
            sounds += 1 + INI + s.final
            if (s.er) sounds += 1 + INI + FIN
            counts[i] = sounds.size - before
        }
        val raw = net.score(audio, sounds.toIntArray(), counts, wideTone, wideSound) ?: return null
        return verdicts(raw, readings, accepted, loudness(audio, raw[0].toInt()))
    }

    internal fun verdicts(raw: FloatArray, readings: List<List<String>>, accepted: List<List<Sounds>>, loud: FloatArray): PronunciationResult {
        val frames = raw[0].toInt()
        val heard = accepted.mapIndexed { i, all ->
            val at = 1 + frames + i * ROW
            if (raw[at] < 0) null else listOf(
                heard(raw, at + 4 + INI + FIN, TONES, all.map { it.tone - 1 }, SoundPart.TONE),
                if (all.first().initial >= 0) heard(raw, at + 4, INI, all.map { it.initial }, SoundPart.INITIAL) else null,
                heard(raw, at + 4 + INI, FIN, all.map { it.final }, SoundPart.FINAL),
            )
        }
        val low = heard.sumOf { parts -> parts.orEmpty().sumOf { it?.low ?: 0.0 } }
        val count = heard.sumOf { parts -> parts.orEmpty().count { it != null } }
        val syllables = accepted.mapIndexed { i, all ->
            val at = 1 + frames + i * ROW
            val first = all.first()
            val parts = heard[i]
            if (parts == null) {
                fun missing(want: Int) = PartVerdict(SoundState.MISSING, want, want)
                SyllableVerdict(readings[i].first(), missing(first.tone - 1), if (first.initial >= 0) missing(first.initial) else null, missing(first.final), -1, -1)
            } else {
                val rest = (low - parts.sumOf { it?.low ?: 0.0 }) / (count - parts.count { it != null } + CALM)
                // No teacher minds how 的 is said.
                val light = all.all { it.tone == 5 }
                val tone = verdict(SoundPart.TONE, parts, rest, !light)!!
                SyllableVerdict(
                    readings[i].first(), tone, verdict(SoundPart.INITIAL, parts, rest), verdict(SoundPart.FINAL, parts, rest)!!,
                    start = raw[at].toInt(), end = raw[at + 1].toInt(), heavy = light && tone.weight > 1 && tone.heard != tone.want,
                )
            }
        }
        return PronunciationResult(syllables, raw.copyOfRange(1, 1 + frames)).also { stretches(it, loud) }
    }

    /** One part before it is judged. [margin]: how far what was asked for is ahead of everything else. */
    private class Heard(val margin: Double, val heard: Int, val accepted: List<Int>) {
        val low: Double get() = margin.coerceIn(LOWEST, 0.0)
    }

    private fun heard(raw: FloatArray, at: Int, count: Int, accepted: List<Int>, kind: SoundPart): Heard {
        val counts = table[kind.ordinal]?.get(accepted.first())
        var top = -1e9
        var heard = 0
        for (i in 0 until count) {
            top = max(top, raw[at + i].toDouble())
            if (raw[at + i] > raw[at + heard]) heard = i
        }
        var yes = 0.0
        var no = 0.0
        for (i in 0 until count) {
            val much = exp(raw[at + i] - top + (counts?.get(i) ?: 0.0))
            if (i in accepted) yes += much else no += much
        }
        return Heard(ln(yes + 1e-300) - ln(no + 1e-300), heard, accepted)
    }

    /**
     * Whether a part deserves a remark, and which: a chance from the part itself, the other [parts] of the syllable and the [rest] of the text,
     * because a doubtful sound alone is seldom a mistake (VOICE-104). [strict]: false where it is never called wrong.
     */
    private fun verdict(kind: SoundPart, parts: List<Heard?>, rest: Double, strict: Boolean = true): PartVerdict? {
        val part = parts[kind.ordinal] ?: return null
        val judge = requireNotNull(judges[kind.ordinal]) { "model.txt has no judge for $kind" }
        val m = part.margin.coerceIn(LOWEST, HIGHEST)
        val want = part.accepted.first()
        val features = buildList {
            add(m); add(min(m, 0.0)); add(min(m + 4, 0.0))
            for (other in SoundPart.entries) if (other != kind) add(parts[other.ordinal]?.low ?: 0.0)
            add(rest)
            if (kind == SoundPart.TONE) for (tone in 0 until TONES) add(if (tone == want) 1.0 else 0.0)
        }
        check(features.size == judge.size - 2)
        val chance = 1 / (1 + exp(-features.foldIndexed(judge[1]) { i, sum, x -> sum + x * judge[i + 2] }))
        // A remark says what was heard instead, so there has to be something else.
        val state = when {
            !strict || part.heard in part.accepted || chance <= HINT[kind.ordinal] -> SoundState.RIGHT
            chance > MISTAKE[kind.ordinal] -> SoundState.WRONG
            else -> SoundState.BETTER
        }
        return PartVerdict(state, part.heard, want, chance, chance / judge[0])
    }

    /** How loud each 10 ms are, in dB. */
    private fun loudness(audio: FloatArray, steps: Int) = FloatArray(steps) { t ->
        var e = 0f
        for (i in t * 160 until min(t * 160 + 160, audio.size)) e += audio[i] * audio[i]
        10 * log10(e / 160 + 1e-9f)
    }

    /** The stretch each syllable is played and drawn from: it starts at the pause in the voice before it, if there is one. As in `curves.mjs`. */
    private fun stretches(r: PronunciationResult, loud: FloatArray) {
        val s = r.syllables.filter { !it.missing }
        val hz = r.pitch
        val steps = hz.size
        fun voiced(t: Int) = hz[t] > 0
        s.forEachIndexed { i, syllable ->
            var a = max(0, 2 * syllable.start - 2)
            if (i == 0) {
                while (a > 0 && a - 1 < steps && voiced(a - 1)) a--
            } else {
                val first = 2 * s[i - 1].end
                var pause = -1
                var t = min(steps - 1, 2 * syllable.start + 10)
                while (t > first && pause < 0) {
                    if (!voiced(t)) {
                        var back = t
                        while (back < steps && !voiced(back)) back++
                        while (t > first && !voiced(t - 1)) t--
                        // Later it is the pause after this syllable, or its own voice creaks: the 3rd tone of 没有.
                        if (back <= 2 * syllable.end + 8 && t < 2 * syllable.start) pause = t
                    }
                    t--
                }
                if (pause >= 0) a = max(pause, 2 * syllable.start - 14)
                else {
                    // The voice runs on: a syllable is heard for sure some 60 ms after it began, and where two meet it is a little quieter.
                    a = min(a, 2 * syllable.start - 1)
                    var low = Float.MAX_VALUE
                    for (at in first + 2..min(steps - 1, 2 * syllable.start + 1)) {
                        val off = at - 2 * syllable.start + 6
                        val quiet = loud[at] + .08f * off * off
                        if (quiet < low) { low = quiet; a = at }
                    }
                }
            }
            syllable.from = a
        }
        val top = if (steps == 0) 0f else loud.max()
        s.forEachIndexed { i, syllable ->
            val a = syllable.from
            val limit = if (i + 1 < s.size) s[i + 1].from else steps
            var e = a
            var gap = 0
            var t = a
            while (t < limit && (gap < 14 || t < 2 * syllable.end + 6)) {
                if (voiced(t)) { e = t + 1; gap = 0 } else if (e > a) gap++
                t++
            }
            // A voice that creaks or whispers has no pitch and is still heard.
            var end = e
            var quiet = 0
            t = e
            while (t < min(limit, e + 45) && quiet < 6) { if (loud[t] > top - 24) { end = t + 1; quiet = 0 } else quiet++; t++ }
            syllable.till = min(steps, max(end, a + 6))
        }
    }

    companion object {
        private val INI = Syllables.INITIALS.size
        private val FIN = Syllables.FINALS.size
        private const val TONES = 5
        // The two lines of VOICE-104 for the tone, the consonant and the vowel, measured by eval/levels.py of shenzhen-pronunciation.
        // As in train/judge.py.
        private const val LOWEST = -12.0
        private const val HIGHEST = 8.0
        private const val CALM = 6
        private val ROW = 4 + INI + FIN + TONES
    }
}

/** A point of a pitch line: [x] from 0 to 1 within the syllable, [level] from 1 (low) to 5 (high) on the speaker's own scale. */
class PitchPoint(val x: Float, val level: Float)

/** The lines of the voice in syllable [index]: one for each unbroken stretch of pitch, none if it was not said or only whispered. */
fun PronunciationResult.pitchLines(index: Int): List<List<PitchPoint>> {
    val syllable = syllables[index]
    val heights = pitch.filter { it > 0 }.sorted()
    if (heights.isEmpty() || syllable.missing) return emptyList()
    val low = log2(heights[(heights.size * .05).toInt()].toDouble())
    val high = log2(heights[((heights.size - 1) * .95).toInt()].toDouble())
    val middle = (low + high) / 2
    val half = max((high - low) / 2, 0.33)
    fun semitones(a: Float, b: Float) = abs(12 * log2(a.toDouble() / b))
    val runs = ArrayList<IntRange>()
    for (i in syllable.from until min(syllable.till, pitch.size)) if (pitch[i] > 0) {
        val last = runs.lastOrNull()
        if (last != null && last.last == i - 1 && semitones(pitch[i], pitch[i - 1]) < 4) runs[runs.lastIndex] = last.first..i else runs += i..i
    }
    val longest = runs.maxByOrNull { it.last - it.first } ?: return emptyList()
    fun centre(r: IntRange) = pitch[(r.first + r.last + 1) / 2]
    runs.removeAll { it != longest && !(it.last - it.first >= 3 && semitones(centre(it), centre(longest)) < 7) }
    val from = runs.first().first
    val till = max(from + 1, runs.last().last)
    return runs.map { run ->
        run.map { i ->
            PitchPoint((i - from).toFloat() / (till - from), (3 + (log2(pitch[i].toDouble()) - middle) / half * 2).coerceIn(.75, 5.35).toFloat())
        }
    }
}
