package com.szdict.app.feature.pronunciation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import com.szdict.recognition.pronunciation.Syllables
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A position of the mouth seen from the side, the face to the left, in a box of 400 × 380: the top of the [tongue] from tip to
 * root and its underside, as x, y, x, y… All positions have the same points, so any two can be blended. A port of
 * `design/pronunciation/mouth.mjs`, which has the reasons for every number.
 */
class Pose(val tongue: FloatArray, val under: FloatArray, private val shape: FloatArray) {
    /** How far the jaw is down, how far the lips are apart, pushed forward and spread; the soft palate hangs down at 1; teeth on the lip at 1. */
    val jaw: Float get() = shape[0]
    val lips: Float get() = shape[1]
    val round: Float get() = shape[2]
    val spread: Float get() = shape[3]
    val velum: Float get() = shape[4]
    val bite: Float get() = shape[5]

    fun withTongueOf(other: Pose, round: Float) = Pose(other.tongue, other.under, shape.copyOf().also { it[2] = round })
    fun rounded(round: Float) = Pose(tongue, under, shape.copyOf().also { it[2] = round })

    fun blend(other: Pose, t: Float): Pose = Pose(mix(tongue, other.tongue, t), mix(under, other.under, t), mix(shape, other.shape, t))

    /** The largest distance between the two tongues. */
    fun distance(other: Pose): Float = (tongue.indices step 2).maxOf {
        val dx = tongue[it] - other.tongue[it]
        val dy = tongue[it + 1] - other.tongue[it + 1]
        dx * dx + dy * dy
    }.let { kotlin.math.sqrt(it) }

    private fun mix(a: FloatArray, b: FloatArray, t: Float) = FloatArray(a.size) { a[it] + (b[it] - a[it]) * t }
}

/** Air that rushes out: [puff], a burst that curls away, or a hiss. [t] of its time is gone, and [left] of it is still in sight. */
class Breath(val puff: Boolean, val t: Float, val left: Float)

/** The mouth at one moment; [ms] on the clock of the recording. */
class MouthMoment(val pose: Pose, val ms: Float, val voiced: Boolean, val breath: Breath?)

/** The positions of a recording in time, in ms of the recording: they start before it and end after it. */
class MouthPlan internal constructor(
    val from: Float,
    val till: Float,
    internal val keys: List<Pair<Float, Pose>>,
    private val air: ClosedFloatingPointRange<Float>?,
    private val puff: Boolean,
    val voice: ClosedFloatingPointRange<Float>,
    /** When the consonant is let go, or the sound starts. */
    val open: Float,
    /** The moment with the most to see: the consonant, or the middle of a vowel alone. */
    val still: Float,
    /** The syllables of a word: each has its own air and voice. */
    private val parts: List<MouthPlan> = emptyList(),
) {
    fun at(ms: Float): MouthMoment {
        val now = parts.lastOrNull { ms >= it.open - 60 } ?: parts.firstOrNull() ?: this
        var i = keys.indexOfFirst { it.first > ms }
        if (i < 0) i = keys.lastIndex
        if (i == 0) i = 1
        val (a, before) = keys[i - 1]
        val (b, after) = keys[i]
        val t = ((ms - a) / max(1f, b - a)).coerceIn(0f, 1f)
        return MouthMoment(before.blend(after, t * t * (3 - 2 * t)), ms, ms in now.voice, now.breath(ms))
    }

    private fun breath(ms: Float): Breath? {
        if (air == null || ms < air.start || ms > air.endInclusive + LINGER) return null
        return Breath(puff, (ms - air.start) / max(140f, air.endInclusive - air.start), min(1f, 1 - (ms - air.endInclusive) / LINGER))
    }

    private companion object {
        /** A puff is over in a tenth of a second: it stays in sight a little longer. */
        const val LINGER = 260f
    }
}

/** How the mouth moves in the recording of [syllable], such as `qi1`; null where there is none. */
fun PronunciationData.mouthPlan(syllable: String): MouthPlan? {
    val sounds = Syllables.split(syllable) ?: return null
    return clips[syllable]?.let { mouthPlan(sounds.initialName, sounds.finalName, it) }
}

/** The same for the recording of a word, `xing1_qi1`: its syllables one after the other, without closing the mouth between them. */
fun PronunciationData.wordPlan(clip: String): MouthPlan? {
    val names = clip.split('_')
    val times = wordLines(clip)?.takeIf { it.size == names.size } ?: return null
    var last = 0
    val parts = names.mapIndexed { i, name ->
        val sounds = Syllables.split(name) ?: return null
        val alone = clips[name] ?: ClipTiming(600, 60, 90, 500)
        // The consonant comes before the voice, as long as it does when the syllable is said alone.
        val ahead = ((if (alone.voice >= 0) alone.voice else alone.open) - alone.open).coerceIn(0, 160)
        val open = max(last, times[i].from - ahead)
        last = times[i].till
        mouthPlan(sounds.initialName, sounds.finalName, ClipTiming(last + 100, open, times[i].from, last))
    }
    val keys = ArrayList<Pair<Float, Pose>>()
    parts.forEachIndexed { i, part ->
        val mine = part.keys.subList(if (i == 0) 0 else 1, part.keys.size - if (i == parts.lastIndex) 0 else 2)
        keys.removeAll { it.first >= mine.first().first - 20 }
        keys += mine
    }
    return MouthPlan(parts.first().from, parts.last().till, keys, null, false, 0f..0f, parts.first().open, parts.first().from, parts)
}

/** How the mouth moves in a recording, `qi1` or `xing1_qi1`. */
fun PronunciationData.planOf(recording: String): MouthPlan? = if ('_' in recording) wordPlan(recording) else mouthPlan(recording)

/** How the mouth moves in one recording of [initial] and [final]. */
internal fun PronunciationData.mouthPlan(initial: String, final: String, clip: ClipTiming): MouthPlan {
    val open = clip.open.toFloat()
    val heard = if (clip.voice >= 0) clip.voice.toFloat() else open
    val last = max(clip.end.toFloat(), heard + 150)
    val motion = consonants[initial]
    val vowel = vowels.getValue(final)
    val first = poses.getValue(vowel.first().first)
    val rest = poses.getValue("rest")
    val keys = ArrayList<Pair<Float, Pose>>()
    val voice = if (motion?.voice == 1) open + min(90f, (last - open) * .2f) else max(heard, open)
    if (motion != null) {
        val shut = motion.shut ?: motion.go!!
        // The tongue is free while the lips are at work, so it is already where the vowel needs it.
        fun early(name: String): Pose {
            val p = poses.getValue(name)
            return if (motion.at == "lips" || motion.shut == "m") p.withTongueOf(first, first.round * .6f) else p.rounded(max(p.round, first.round * .7f))
        }
        keys += open - 90 to early(shut)
        keys += open to early(shut)
        if (motion.go != null && voice - open > 45) {
            keys += open + 25 to early(motion.go)
            keys += voice - 15 to early(motion.go)
        } else if (motion.air == "puff" && voice - open > 45) keys += voice - 10 to early(shut).blend(first, .75f)
    } else keys += open - 70 to rest.blend(first, .8f)
    val glide = if (motion != null) min(70f, (last - voice) * .25f) else 0f
    vowel.forEach { (pose, t) -> keys += voice + glide + (last - voice - glide) * t to poses.getValue(pose) }
    // The mouth moves into place before the recording starts, and closes after it.
    val from = keys.first().first - 190
    val till = last + 230
    keys.add(0, from to rest)
    keys += last + 40 to keys.last().second
    keys += till to rest
    return MouthPlan(from, till, keys, motion?.air?.let { open..max(voice, open + 40) }, motion?.air == "puff", (if (motion?.voice == 1) open else voice)..last, open, if (motion != null) (open + max(heard, open + 30)) / 2 else (open + last) / 2)
}

/**
 * Where to look when [want] was said as [heard]: the share of the vowel's time at which the two differ most (nothing for
 * consonants, which have one position that counts), and where the mouth is there for [heard].
 */
internal class Comparison(val share: Float?, val want: Pose, val heard: Pose)

internal fun PronunciationData.compare(want: String, heard: String, consonant: Boolean): Comparison {
    fun narrowest(sound: String) = consonants.getValue(sound).let { poses.getValue(it.go ?: it.shut!!) }
    if (consonant) return Comparison(null, narrowest(want), narrowest(heard))
    val mine = track(want)
    val theirs = track(heard)
    val at = mine.indices.maxBy { mine[it].distance(theirs[it]) + 30 * kotlin.math.abs(mine[it].round - theirs[it].round) }
    return Comparison(at / 10f, mine[at], theirs[at])
}

/** A vowel's position at every tenth of its time. */
private fun PronunciationData.track(final: String): List<Pose> {
    val steps = vowels.getValue(final)
    return (0..10).map { n ->
        val t = n / 10f
        val after = steps.indexOfFirst { it.second >= t }.coerceAtLeast(1)
        val (a, from) = steps[after - 1]
        val (b, till) = steps[after]
        poses.getValue(a).blend(poses.getValue(b), ((t - from) / (till - from)).coerceIn(0f, 1f))
    }
}

/** The outlines of one position. */
internal class MouthOutlines(pose: Pose) {
    val body = Path()
    val inside = Path()
    val nose = Path()
    val gum = Path()
    val jaw = Path()
    val upperTooth = Path()
    val lowerTooth = Path()
    val lowerGum = Path()
    /** The flesh under the tongue, and the tongue itself: a blade, thin at its tip. */
    val floor = Path()
    val tongue = Path()
    val tongueTop = Path()
    val velum = Path()
    /** The red of the lips: lines to be drawn thick. */
    val upperLip = Path()
    val lowerLip = Path()
    val profile = Path()
    /** Between the lips, where the air comes out. */
    val mouth: Offset

    init {
        val j = pose.jaw * 24
        val jx = pose.jaw * 5
        val r = pose.round * 13
        val gap = pose.lips * 11 * (1 - pose.bite)
        val v = pose.velum
        val shut = max(0f, 1 - pose.lips * 12)
        val mid = 207 + j * .35f
        // Where the lips part.
        val uy = mix(mid - gap * .5f, 207f, shut * .5f)
        val ly = mix(max(mid + gap * .5f, 211 + j * .9f), uy, shut) - pose.bite * (j + 4)
        val b = pose.bite * 13
        // Lips and chin as one soft line.
        val up = floatArrayOf(
            81f, 176f, 76 - r * .6f, 184f, 68 - r, 191 - pose.lips * 2, 64 - r, uy - 6, 69 - r, uy - .5f, 81 - r * .7f, uy, 94 - r * .3f, uy - 4, 104f, 193f, 110f, 184f,
        )
        val low = floatArrayOf(
            112 + jx, 230 + j * .9f, 102 + jx, ly + 9 + b * .2f, 91 + jx - r * .5f + b * .5f, ly + 2, 79 + jx * .7f - r * .8f + b, ly,
            69 + jx * .6f - r + b, ly + 4, 66 + jx * .6f - r + b * .8f, ly + 13, 72 + jx * .8f - r * .5f + b * .3f, ly + 24,
        )
        val chin = floatArrayOf(
            80 + jx, 246 + j * .97f, 78 + jx, 261 + j, 80 + jx, 277 + j, 92 + jx, 294 + j, 116 + jx, 305 + j * .9f, 158f, 314 + j * .7f, 200f, 330 + j * .3f, 218f, 352f, 222f, 380f,
        )
        mouth = Offset(70 - r, (uy + ly) / 2)

        body.face()
        body.smooth(up, move = false)
        body.lines(112f, 172f, 250f, 172f, 322f, 172f, 322f, 380f, 400f, 380f, 400f, 0f)
        body.close()

        inside.moveTo(100f, uy)
        inside.lines(108f, 194f, 121f, 205f)
        inside.smooth(PALATE, move = false)
        inside.lines(322f, 150f, 322f, 380f, 272f, 380f, 264f, 326f, 190f, 306 + j * .7f, 134 + jx, 284 + j, 112 + jx, 262 + j, 100 + jx, ly + 6)
        inside.close()

        nose.moveTo(79f, 173f)
        nose.cubics(83, 160, 98, 146, 112, 132, 130, 108, 188, 97, 246, 100, 292, 102, 322, 112, 322, 138)
        nose.lines(322f, 152f, 312f, 148f)
        nose.cubics(296, 146, 272, 141, 246, 137, 206, 131, 160, 137, 132, 153, 114, 164, 100, 172, 95, 175)
        nose.close()

        gum.moveTo(99f, 188f)
        gum.cubics(98, 180, 104, 172, 114, 166, 134, 150, 164, 141, 200, 138, 224, 137, 242, 139, 250, 142)
        gum.lineTo(250f, 155f)
        gum.smooth(PALATE_BACK, move = false)
        gum.cubics(118, 203, 113, 197, 108, 198, 102, 199, 99, 194, 99, 188)
        gum.close()

        jaw.smooth(low + chin)
        jaw.lineTo(278f, 380f)
        jaw.cubicTo(282f, 340f, 292f, 322f, 286f, 300f)
        jaw.lines(262f, 306f, 170f, 290 + j * .7f, 142 + jx, 272 + j, 126 + jx, 252 + j)
        jaw.close()

        upperTooth.moveTo(101f, 186f)
        upperTooth.cubics(98, 198, 97, 209, 98, 216, 99, 223, 107, 223, 110, 216, 114, 208, 117, 198, 118, 188)
        upperTooth.close()
        // These two go down with the jaw.
        lowerTooth.moveTo(108 + jx, 252 + j)
        lowerTooth.cubics(105, 242, 104, 233, 106, 226, 108, 220, 115, 220, 117, 226, 120, 234, 122, 243, 122, 252, dx = jx, dy = j)
        lowerTooth.close()
        lowerGum.moveTo(101 + jx, 243 + j)
        lowerGum.cubics(
            106, 238, 112, 243, 117, 240, 127, 236, 133, 246, 138, 258, 144, 272, 120, 274, 108, 266, 100, 260, 98, 250, 101, 243, dx = jx, dy = j,
        )
        lowerGum.close()

        val under = pose.under
        val whole = pose.tongue + floatArrayOf(285f, 300f, 268f, 314f, 222f, 312f, 180f, 297 + j * .4f) +
            FloatArray(under.size) { under[under.size - 2 - it / 2 * 2 + it % 2] }
        floor.smooth(whole, closed = true)
        tongue.smooth(blade(pose.tongue), closed = true)
        tongueTop.smooth(pose.tongue)
        velum.smooth(
            floatArrayOf(
                240f, 141f, 270f, mix(148f, 154f, v), mix(294f, 287f, v), mix(154f, 182f, v), mix(312f, 293f, v), mix(146f, 205f, v), mix(321f, 290f, v), mix(150f, 214f, v),
                mix(314f, 280f, v), mix(166f, 202f, v), mix(290f, 269f, v), mix(173f, 182f, v), 262f, 167f, 240f, 158f,
            ),
            closed = true,
        )
        upperLip.smooth(floatArrayOf(72 - r, 190 - pose.lips * 2, 67.5f - r, uy - 7, 71 - r, uy - 4, 80 - r * .7f, uy - 3.5f))
        lowerLip.smooth(floatArrayOf(86 + jx * .8f - r * .7f + b, ly + 4, 78 + jx * .7f - r * .8f + b, ly + 3.8f, 71.5f + jx * .6f - r + b, ly + 7, 70 + jx * .6f - r + b * .8f, ly + 13))
        profile.face()
        profile.smooth(up.copyOfRange(0, 10), move = false)
        profile.smooth(low.copyOfRange(4, low.size) + chin)
    }
}

/** How thick the tongue is at each of its points, from the tip to the root. */
private val THICK = floatArrayOf(4f, 10f, 16f, 21f, 25f, 27f, 28f, 27f, 25f)

private fun blade(top: FloatArray): FloatArray {
    val n = top.size / 2
    val under = ArrayList<Float>()
    for (i in n - 1 downTo 1) {
        val a = 2 * (i - 1)
        val b = 2 * minOf(n - 1, i + 1)
        val dx = top[b] - top[a]
        val dy = top[b + 1] - top[a + 1]
        val long = hypot(dx, dy).coerceAtLeast(.001f)
        under += top[2 * i] - dy / long * THICK[i]
        under += top[2 * i + 1] + dx / long * THICK[i]
    }
    return top + floatArrayOf(286f, 290f, 268f, 300f) + under
}

/** A piece of moving air. */
internal class AirLine(val path: Path, val width: Float, val alpha: Float)

/** The air of a moment: a puff bursts out and curls away, a hiss streams, and m, n and ng go through the nose. */
internal fun airLines(now: MouthMoment, mouth: Offset): List<AirLine> {
    val out = ArrayList<AirLine>()
    fun flow(way: Trail, t: Float, alpha: Float) {
        for (i in 0 until 9) {
            val s = ((t + i / 9f) % 1f + 1f) % 1f
            way.piece(s - .035f, s + .02f)?.let { out += AirLine(it, 4.5f, alpha * minOf(1f, s * 6, (1 - s) * 8)) }
        }
    }
    now.breath?.let { air ->
        val left = max(0f, air.left)
        if (air.t < 1.1f) flow(wayOut(now.pose), now.ms / (if (air.puff) 260 else 420), .95f * left)
        val head = min(1f, air.t * if (air.puff) 2.6f else 3f)
        val tail = if (air.puff) (1 - left) * .75f else 0f
        val x = mouth.x - 9
        for (i in 0..2) {
            val y = mouth.y + (i - 1) * 6
            val line = if (air.puff) when (i) {
                0 -> gust(x, y, 96f, -1, 20f)
                1 -> gust(x, y, 112f, 0, 0f)
                else -> gust(x, y, 90f, 1, 22f)
            } else {
                val length = if (i == 1) 54 else if (i == 0) 44 else 42
                Trail(FloatArray(24) { k ->
                    val n = k / 2
                    if (k % 2 == 0) x - length * n / 11f else mouth.y + (i - 1) * (5 + n * .5f) + sin(n * .9f - now.ms / 38 + i) * 1.8f
                })
            }
            line.piece(tail, head)?.let { out += AirLine(it, if (!air.puff) 4f else if (i == 1) 7.5f else 7f, min(1f, left * 1.3f)) }
        }
    }
    if (now.voiced && now.pose.velum > .4f) flow(THROUGH_NOSE, now.ms / 520, min(1f, (now.pose.velum - .4f) * 3))
    return out.filter { it.alpha > .01f }
}

/** Points x, y, x, y… of which a piece can be drawn, from one share of the length to another. */
private class Trail(private val points: FloatArray) {
    private val at = FloatArray(points.size / 2).also { for (i in 1 until it.size) it[i] = it[i - 1] + hypot(points[2 * i] - points[2 * i - 2], points[2 * i + 1] - points[2 * i - 1]) }

    fun piece(from: Float, to: Float): Path? {
        val a = max(0f, from) * at.last()
        val b = min(1f, to) * at.last()
        if (b - a < 1) return null
        val some = ArrayList<Float>()
        fun point(v: Float) {
            val i = at.indexOfFirst { it >= v }.coerceAtLeast(1)
            val t = (v - at[i - 1]) / (at[i] - at[i - 1]).coerceAtLeast(.001f)
            some += mix(points[2 * i - 2], points[2 * i], t)
            some += mix(points[2 * i - 1], points[2 * i + 1], t)
        }
        point(a)
        for (i in at.indices) if (at[i] > a + 2 && at[i] < b - 2) { some += points[2 * i]; some += points[2 * i + 1] }
        point(b)
        return Path().apply { smooth(some.toFloatArray()) }
    }
}

/** The way of the air through the mouth, between the tongue and the palate, as far as the teeth. */
private fun wayOut(pose: Pose): Trail {
    val way = arrayListOf(299f, 330f, 299f, 270f, 297f, 222f)
    for (x in 282 downTo 134 step 12) {
        val roof = if (x > 250) 160f else heightAt(PALATE, x.toFloat())
        way += x.toFloat()
        way += if (x > 268) 188f else min((roof + heightAt(pose.tongue, x.toFloat())) / 2, roof + 22)
    }
    return Trail(way.toFloatArray())
}

private fun heightAt(line: FloatArray, x: Float): Float {
    for (i in 2 until line.size step 2) {
        val a = line[i - 2]
        val b = line[i]
        if (min(a, b) <= x && x <= max(a, b)) return mix(line[i - 1], line[i + 1], if (a == b) 0f else (x - a) / (b - a))
    }
    return if (x < line[0]) line[1] else line.last()
}

/** A breath that curls at its end: [turn] -1 upwards, 1 downwards, 0 straight. */
private fun gust(x: Float, y: Float, length: Float, turn: Int, spread: Float): Trail {
    val points = ArrayList<Float>()
    for (i in 0..10) {
        val t = i / 10f
        points += x - length * t
        points += y + turn * spread * sin(t * PI.toFloat() / 2) + sin(t * 6) * 1.5f
    }
    if (turn != 0) {
        val ex = points[points.size - 2]
        val ey = points.last()
        var a = .35f
        while (a <= 4.6f) {
            val k = 11 * (1 - a / 11)
            points += ex - sin(a) * k
            points += ey + turn * (11 - cos(a) * k)
            a += .35f
        }
    }
    return Trail(points.toFloatArray())
}

private val THROUGH_NOSE = Trail(
    floatArrayOf(299f, 330f, 300f, 260f, 306f, 190f, 304f, 140f, 270f, 121f, 210f, 115f, 150f, 122f, 112f, 144f, 88f, 164f, 72f, 180f, 52f, 198f, 26f, 210f),
)

/** The lips from the front, in a box of 120 × 80: the only place where smiling and rounding can be told apart. */
internal class LipOutlines(pose: Pose) {
    val lips = Path()
    val opening = Path()

    init {
        val w = 34 + pose.spread * 10 - pose.round * 17
        val gap = pose.lips * 17 * (1 - pose.bite) * (1 - pose.round * .35f)
        val up = 9 + pose.round * 3
        val low = 11 + pose.round * 3
        val x = 60f
        val y = 38f
        val top = y - gap * .5f - up
        val foot = y + gap * .8f + low + 2
        lips.moveTo(x - w, y)
        lips.cubicTo(x - w * .6f, top, x - w * .25f, top - 4, x, top)
        lips.cubicTo(x + w * .25f, top - 4, x + w * .6f, top, x + w, y)
        lips.cubicTo(x + w * .55f, foot, x - w * .55f, foot, x - w, y)
        lips.close()
        val q = w * .8f
        opening.moveTo(x - q, y)
        opening.cubicTo(x - q * .5f, y - gap * .62f, x + q * .5f, y - gap * .62f, x + q, y)
        opening.cubicTo(x + q * .5f, y + gap, x - q * .5f, y + gap, x - q, y)
        opening.close()
    }
}

private val PALATE = floatArrayOf(121f, 205f, 127f, 193f, 137f, 182f, 152f, 170f, 172f, 159f, 198f, 152f, 228f, 151f, 250f, 155f)
private val PALATE_BACK = FloatArray(PALATE.size) { PALATE[PALATE.size - 2 - it / 2 * 2 + it % 2] }

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

private fun Path.lines(vararg points: Float) {
    for (i in points.indices step 2) lineTo(points[i], points[i + 1])
}

/** Curves through whole numbers: two handles and an end each; moved by [dx] and [dy]. */
private fun Path.cubics(vararg p: Int, dx: Float = 0f, dy: Float = 0f) {
    for (i in p.indices step 6) cubicTo(p[i] + dx, p[i + 1] + dy, p[i + 2] + dx, p[i + 3] + dy, p[i + 4] + dx, p[i + 5] + dy)
}

private fun Path.face() {
    moveTo(130f, 0f)
    cubicTo(124f, 26f, 114f, 44f, 109f, 62f)
    cubicTo(105f, 78f, 106f, 90f, 101f, 102f)
    cubicTo(91f, 120f, 62f, 142f, 50f, 153f)
    cubicTo(44f, 160f, 48f, 170f, 60f, 171f)
    cubicTo(70f, 171f, 78f, 171f, 81f, 176f)
}

/** A smooth line through points given as x, y, x, y… */
internal fun Path.smooth(points: FloatArray, closed: Boolean = false, move: Boolean = true) {
    val n = points.size / 2
    fun at(i: Int) = 2 * if (closed) (i + n) % n else i.coerceIn(0, n - 1)
    if (move) moveTo(points[0], points[1])
    for (i in 0 until if (closed) n else n - 1) {
        val a = at(i - 1)
        val b = at(i)
        val c = at(i + 1)
        val e = at(i + 2)
        cubicTo(
            points[b] + (points[c] - points[a]) / 6, points[b + 1] + (points[c + 1] - points[a + 1]) / 6,
            points[c] - (points[e] - points[b]) / 6, points[c + 1] - (points[e + 1] - points[b + 1]) / 6, points[c], points[c + 1],
        )
    }
    if (closed) close()
}
