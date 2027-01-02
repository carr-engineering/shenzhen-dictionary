package com.szdict.app.feature.pronunciation

import com.szdict.recognition.pronunciation.Syllables
import kotlin.math.max
import kotlin.math.min

/**
 * A position of the mouth seen from the side, the face to the left: the top of the [tongue] from tip to root and its [under]side, as
 * x, y, x, y… All positions have the same points, so any two can be blended. With [MouthPlan] a port of
 * `design/pronunciation/mouth.mjs`, which has the reasons for every number.
 */
class Pose(val tongue: FloatArray, val under: FloatArray, private val shape: FloatArray) {
    /** How far the jaw is down, how far the lips are apart, pushed forward and spread; the soft palate hangs down at 1; teeth on the lip at 1. */
    val jaw: Float get() = shape[0]
    val lips: Float get() = shape[1]
    val round: Float get() = shape[2]
    val velum: Float get() = shape[4]
    val bite: Float get() = shape[5]

    fun rounded(round: Float) = Pose(tongue, under, shape.copyOf().also { it[2] = round })
    fun withTongue(tongue: FloatArray, under: FloatArray) = Pose(tongue, under, shape)
    fun blend(other: Pose, t: Float): Pose = Pose(mix(tongue, other.tongue, t), mix(under, other.under, t), mix(shape, other.shape, t))

    /** Everything that moves as one row of numbers. */
    internal fun flat(): FloatArray = tongue + under + shape

    internal companion object {
        fun of(flat: FloatArray) = Pose(flat.copyOfRange(0, 18), flat.copyOfRange(18, 24), flat.copyOfRange(24, 30))
        fun mix(a: FloatArray, b: FloatArray, t: Float) = FloatArray(a.size) { a[it] + (b[it] - a[it]) * t }
    }
}

/** Air that rushes out: [puff], a burst that curls away, or a hiss. [t] of its time is gone, and [left] of it is still in sight. */
class Breath(val puff: Boolean, val t: Float, val left: Float)

/** The mouth at one moment; [ms] on the clock of the recording. */
class MouthMoment(val pose: Pose, val ms: Float, val voiced: Boolean, val breath: Breath?)

/** One syllable in time: where it is heard, when its voice is on, and the air that rushes out. */
class MouthSound internal constructor(val start: Float, val end: Float, internal val voice: ClosedFloatingPointRange<Float>, private val air: ClosedFloatingPointRange<Float>?, private val puff: Boolean) {
    /** The moment to show when nothing moves: the consonant where there is something to see, else the vowel. */
    val rest: Float = if (air != null || voice.start > start + 30) (start + voice.start) / 2 + 10 else start + (end - start) * .3f

    internal fun breath(ms: Float): Breath? {
        if (air == null || ms < air.start || ms > air.endInclusive + LINGER) return null
        return Breath(puff, (ms - air.start) / max(140f, air.endInclusive - air.start), min(1f, 1 - (ms - air.endInclusive) / LINGER))
    }

    private companion object {
        /** A puff is over in a tenth of a second: it stays in sight a little longer. */
        const val LINGER = 260f
    }
}

/** How the mouth moves through a text, in ms of its recording: from before the first sound to after the last, with its [sounds]. */
class MouthPlan internal constructor(val from: Float, val till: Float, internal val keys: List<Pair<Float, Pose>>, val sounds: List<MouthSound>) {
    /** One curve through all positions of each part: it does not stop at a position it only passes, and never swings past one. */
    private val curve by lazy { Curve(keys) }

    /** The syllable at [ms]. */
    fun indexAt(ms: Float): Int = sounds.indexOfLast { ms >= it.start - 60 }.coerceAtLeast(0)

    fun at(ms: Float): MouthMoment {
        val now = sounds[indexAt(ms)]
        return MouthMoment(curve.pose(ms), ms, ms in now.voice, now.breath(ms))
    }

    internal fun pose(ms: Float): Pose = curve.pose(ms)

    private class Curve(all: List<Pair<Float, Pose>>) {
        private val times: FloatArray
        private val values: List<FloatArray>
        private val slopes: List<FloatArray>

        init {
            val keys = all.filterIndexed { i, k -> i == 0 || k.first > all[i - 1].first }
            times = FloatArray(keys.size) { keys[it].first }
            values = keys.map { it.second.flat() }
            slopes = values.map { FloatArray(it.size) }
            for (i in 1 until times.size - 1) {
                val h = times[i] - times[i - 1]
                val g = times[i + 1] - times[i]
                for (c in values[i].indices) {
                    val a = (values[i][c] - values[i - 1][c]) / h
                    val b = (values[i + 1][c] - values[i][c]) / g
                    slopes[i][c] = if (a * b <= 0) 0f else 3 * (h + g) / ((2 * g + h) / a + (g + 2 * h) / b)
                }
            }
        }

        private fun value(ms: Float, c: Int): Float {
            if (ms <= times.first()) return values.first()[c]
            if (ms >= times.last()) return values.last()[c]
            var i = 1
            while (times[i] < ms) i++
            val h = times[i] - times[i - 1]
            val u = (ms - times[i - 1]) / h
            val w = u * u * (3 - 2 * u)
            return values[i - 1][c] * (1 - w) + values[i][c] * w + h * (u * (1 - u) * (1 - u) * slopes[i - 1][c] - u * u * (1 - u) * slopes[i][c])
        }

        fun pose(ms: Float): Pose = Pose.of(FloatArray(SLOW.size) { c ->
            var sum = 0f
            for (k in AROUND.indices) sum += WEIGHT[k] * value(ms + AROUND[k] * SLOW[c], c)
            sum
        })
    }

    private companion object {
        /** Every part has its own weight, in ms: the lips are quick, the jaw is heavy, so it starts earlier and arrives later. */
        val SLOW = FloatArray(30) { if (it < 24) 46f else floatArrayOf(66f, 20f, 45f, 45f, 40f, 24f)[it - 24] }
        val AROUND = floatArrayOf(-.8f, -.4f, 0f, .4f, .8f)
        val WEIGHT = floatArrayOf(.1f, .24f, .32f, .24f, .1f)
    }
}

/** How the mouth moves in the recording of [syllable], such as `qi1`; null where there is none. */
internal fun PronunciationData.mouthPlan(syllable: String): MouthPlan? {
    val clip = clips[syllable] ?: return null
    return mouthPlan(listOf(syllable), listOf(clip.open.toFloat()..clip.end.toFloat()))
}

/** How the mouth says [syllables], each heard during its span of [spans]. */
internal fun PronunciationData.mouthPlan(syllables: List<String>, spans: List<ClosedFloatingPointRange<Float>>): MouthPlan {
    val parts = syllables.mapIndexed { i, name -> part(name, spans[i].start, spans[i].endInclusive) }
    var keys: List<Pair<Float, Pose>> = emptyList()
    parts.forEachIndexed { i, part ->
        var mine = part.keys.subList(if (i == 0) 0 else 1, part.keys.size - if (i == parts.lastIndex) 0 else 2)
        if (i > 0) {
            // In the middle of a word a consonant is held for a moment only, and the mouth gets time to move there.
            mine = listOf(max(mine[0].first, part.sound.start - 45) to mine[0].second) + mine.drop(1)
            val leave = max(keys[0].first + 1, mine[0].first - 95)
            val there = MouthPlan(0f, 0f, keys, emptyList()).pose(leave)
            keys = keys.filter { it.first < leave - 12 } + (leave to there)
        }
        keys = keys + mine
    }
    return MouthPlan(max(parts[0].keys[0].first, parts[0].sound.start - 220), parts.last().sound.end + 270, keys, parts.map { it.sound })
}

private class MouthPart(val keys: List<Pair<Float, Pose>>, val sound: MouthSound)

private fun PronunciationData.part(name: String, start: Float, end: Float): MouthPart {
    val sounds = requireNotNull(Syllables.split(name)) { "not a syllable: $name" }
    val motion = consonants[sounds.initialName]
    val vowel = vowels.getValue(sounds.finalName)
    val first = poses.getValue(vowel.first().first)
    val rest = poses.getValue("rest")
    val open = start
    // The voice starts after the consonant, as long as it does when the syllable is said alone, or sooner where it is said faster.
    val ahead = clips[name]?.let { c -> if (c.voice < 0) 0f else (c.voice - c.open).coerceAtLeast(0) * min(1f, (end - start) / max(200f, (c.end - c.open).toFloat()) + .25f) } ?: 30f
    val heard = open + min((end - start) * .45f, ahead)
    val last = max(end, heard + 150)
    val voice = if (motion?.voice == 1) open + min(90f, (last - open) * .2f) else heard
    val keys = ArrayList<Pair<Float, Pose>>()
    if (motion != null) {
        val shut = motion.shut ?: motion.go!!
        // While the lips are at work the tongue gets ready for the vowel, as low as the jaw lets it.
        fun early(name: String): Pose = poses.getValue(name).let { p ->
            if (motion.at == "lips" || motion.shut == "m") carried(first, p.jaw, rest).let { (tongue, under) -> p.withTongue(tongue, under).rounded(first.round * .6f) }
            else p.rounded(max(p.round, first.round * .7f))
        }
        keys += open - 90 to early(shut)
        keys += open to early(shut)
        // m, n and l are closed for as long as the sound hums.
        if (motion.voice == 1) keys += voice - 25 to early(shut)
        if (motion.go != null && voice - open > 45) {
            keys += open + 25 to early(motion.go)
            keys += voice - 15 to early(motion.go)
        } else if (motion.air == "puff" && voice - open > 45) keys += voice - 10 to early(shut).blend(first, .75f)
    } else keys += open - 70 to rest.blend(first, .8f)
    val glide = if (motion != null) min(105f, (last - voice) * .34f) else 0f
    vowel.forEach { (pose, t) -> keys += voice + glide + (last - voice - glide) * t to poses.getValue(pose) }
    // The mouth moves into place before the sound, and closes after it.
    keys.add(0, keys[0].first - 210 to rest)
    keys += last + 10 to keys.last().second
    keys += last + 280 to rest
    return MouthPart(keys, MouthSound(start, end, (if (motion?.voice == 1) open else voice)..last, motion?.air?.let { open..max(voice, open + 40) }, motion?.air == "puff"))
}

/** The tongue on its way to a vowel while the lips are still shut. It lies on the jaw, so it goes down together with it, not before it. */
private fun carried(vowel: Pose, jaw: Float, rest: Pose): Pair<FloatArray, FloatArray> {
    val up = max(0f, vowel.jaw - jaw) * 22
    fun lift(points: FloatArray) = FloatArray(points.size) { i -> if (i % 2 == 0) points[i] else points[i] - up * ((300 - points[i - 1]) / 60).coerceIn(.3f, 1f) }
    return Pose.mix(lift(vowel.tongue), rest.tongue, .35f) to Pose.mix(lift(vowel.under), rest.under, .35f)
}
