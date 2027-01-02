package com.szdict.app.feature.pronunciation

import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The mouth as a person's, in a box of 416 × 246 from -66, 78. Two kinds of things are drawn: what is cut through the middle (lips,
 * front teeth, palate, tongue, chin) and what lies behind the cut (the other half of the teeth, which curves away from the eye, and
 * the vault above it). Every shape runs on under the next one, so no end is in sight. A port of `design/pronunciation/human.mjs`.
 */
internal enum class MouthInk { SKIN, THROAT, DARK, LIP_FAR, VAULT, VAULT_LOW, CHEEK, GAP, COLLAR, LIP, LINE, TOOTH, GUM, TONGUE, SHINE, TOP, STREAM, BREATH, CROWN, SHADE }

/** A filled shape, or a line where [width] is not 0. [back]: how far away a tooth is, 0 to 5. */
internal class MouthLayer(val ink: MouthInk, val shape: Outline, val width: Float = 0f, val alpha: Float = 1f, val back: Int = 0)

/** A path as numbers, so that it can also be compared with the design. */
internal class Outline {
    val kinds = ArrayList<Char>()
    var numbers = FloatArray(128)
        private set
    var count = 0
        private set

    private fun add(kind: Char, vararg v: Float) {
        kinds += kind
        if (count + v.size > numbers.size) numbers = numbers.copyOf(numbers.size * 2)
        v.copyInto(numbers, count)
        count += v.size
    }

    fun move(x: Float, y: Float) = add('M', x, y)
    fun line(x: Float, y: Float) = add('L', x, y)
    fun curve(a: Float, b: Float, c: Float, d: Float, x: Float, y: Float) = add('C', a, b, c, d, x, y)
    fun lines(vararg p: Float) { for (i in p.indices step 2) line(p[i], p[i + 1]) }
    fun close() { kinds += 'Z' }

    /** A smooth line through points given as x, y, x, y… */
    fun smooth(p: FloatArray, closed: Boolean = false, move: Boolean = true): Outline {
        val n = p.size / 2
        fun at(i: Int) = 2 * if (closed) (i + n) % n else i.coerceIn(0, n - 1)
        if (move) move(p[0], p[1])
        for (i in 0 until if (closed) n else n - 1) {
            val a = at(i - 1); val b = at(i); val c = at(i + 1); val e = at(i + 2)
            curve(p[b] + (p[c] - p[a]) / 6, p[b + 1] + (p[c + 1] - p[a + 1]) / 6, p[c] - (p[e] - p[b]) / 6, p[c + 1] - (p[e + 1] - p[b + 1]) / 6, p[c], p[c + 1])
        }
        if (closed) close()
        return this
    }

    fun path(): Path = Path().also { out ->
        var i = 0
        for (kind in kinds) when (kind) {
            'M' -> { out.moveTo(numbers[i], numbers[i + 1]); i += 2 }
            'L' -> { out.lineTo(numbers[i], numbers[i + 1]); i += 2 }
            'C' -> { out.cubicTo(numbers[i], numbers[i + 1], numbers[i + 2], numbers[i + 3], numbers[i + 4], numbers[i + 5]); i += 6 }
            else -> out.close()
        }
    }
}

private fun closed(vararg p: Float) = Outline().smooth(p, closed = true)
private fun polygon(a: FloatArray, b: FloatArray) = Outline().apply {
    move(a[0], a[1])
    for (i in 2 until a.size step 2) line(a[i], a[i + 1])
    for (i in b.size - 2 downTo 0 step 2) line(b[i], b[i + 1])
    close()
}
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun FloatArray.backwards() = FloatArray(size) { this[size - 2 - it / 2 * 2 + it % 2] }

/** How far the jaw goes down. */
private const val OPEN = 15f
/** The size of a millimetre of the teeth. */
private const val MM = 2.35f

/** The same position with the jaw less far down: the tongue comes up with it. */
private fun nearer(p: Pose): Pose {
    val up = p.jaw * 9
    return p.withTongue(
        FloatArray(p.tongue.size) { if (it % 2 == 0) p.tongue[it] else p.tongue[it] - up * ((p.tongue[it] - 175) / 45).coerceIn(0f, 1f) },
        FloatArray(p.under.size) { if (it % 2 == 0) p.under[it] else p.under[it] - up - 3 },
    )
}

/** Points close together along the curve that [Outline.smooth] draws. */
private fun dense(p: FloatArray, k: Int = 8): FloatArray {
    val n = p.size / 2
    val out = FloatArray(((n - 1) * k + 1) * 2)
    var o = 0
    for (i in 0 until n - 1) {
        val a = 2 * max(0, i - 1); val b = 2 * i; val c = 2 * (i + 1); val d = 2 * min(n - 1, i + 2)
        for (j in 0 until k) {
            val t = j / k.toFloat()
            for (q in 0..1) out[o++] = .5f * (2 * p[b + q] + (p[c + q] - p[a + q]) * t + (2 * p[a + q] - 5 * p[b + q] + 4 * p[c + q] - p[d + q]) * t * t + (3 * p[b + q] - p[a + q] - 3 * p[c + q] + p[d + q]) * t * t * t)
        }
    }
    out[o++] = p[p.size - 2]
    out[o] = p[p.size - 1]
    return out
}

/** The points of [q] moved sideways by [off] of each. */
private inline fun beside(q: FloatArray, off: (Int) -> Float): FloatArray {
    val n = q.size / 2
    val out = FloatArray(q.size)
    for (i in 0 until n) {
        val a = 2 * max(0, i - 1)
        val b = 2 * min(n - 1, i + 1)
        val dx = q[b] - q[a]
        val dy = q[b + 1] - q[a + 1]
        val long = hypot(dx, dy).let { if (it == 0f) 1f else it }
        val w = off(i)
        out[2 * i] = q[2 * i] - dy / long * w
        out[2 * i + 1] = q[2 * i + 1] + dx / long * w
    }
    return out
}

/** A band along one side of a line, thin at both ends, that starts [from] inside the line. */
private fun band(points: FloatArray, thick: Float, from: Float = 0f): Outline {
    val q = dense(points)
    val n = q.size / 2
    return polygon(beside(q) { from }, beside(q) { from + thick * max(0f, sin(PI.toFloat() * it / (n - 1))).pow(.6f) })
}

/** A line as a pen draws it: it grows out of nothing and thins out to nothing, over [a] and [b] of its length. */
private fun pen(points: FloatArray, width: Float, a: Float, b: Float): Outline {
    val q = dense(points)
    val n = q.size / 2
    val along = FloatArray(n)
    for (i in 1 until n) along[i] = along[i - 1] + hypot(q[2 * i] - q[2 * i - 2], q[2 * i + 1] - q[2 * i - 1])
    val all = along.last().let { if (it == 0f) 1f else it }
    fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    fun half(i: Int) = width / 2 * (if (a > 0) ease(along[i] / all / a) else 1f) * (if (b > 0) ease((1 - along[i] / all) / b) else 1f)
    return polygon(beside(q) { half(it) }, beside(q) { -half(it) })
}

// ---------------------------------------------------------------- the other half of the teeth

/** In mm: where a tooth starts and ends along the cut, how far it is from the eye, and how high its crown is. [edge]: its lower end. */
private class Tooth(val from: Float, val till: Float, val away: Float, val high: Float, val edge: FloatArray, val neck: Float = .1f)

private val FLAT = floatArrayOf(.9f, .1f, .66f, 0f, .3f, 0f, .08f, .1f)
private val POINT = floatArrayOf(.9f, .24f, .62f, .05f, .46f, 0f, .3f, .05f, .07f, .22f)
private val ONE = floatArrayOf(.92f, .2f, .68f, .02f, .42f, 0f, .1f, .18f)
private val TWO = floatArrayOf(.95f, .2f, .8f, .02f, .64f, .03f, .51f, .16f, .37f, .02f, .2f, 0f, .04f, .18f)
private val ARCH = listOf(
    Tooth(3.2f, 8.4f, 11f, 8.8f, FLAT), Tooth(8.3f, 15.2f, 15.5f, 9.6f, POINT), Tooth(15.2f, 21.8f, 19.5f, 7.8f, ONE), Tooth(21.9f, 28.2f, 22.5f, 7.2f, ONE),
    Tooth(28.4f, 38.6f, 26f, 6.7f, TWO, .07f), Tooth(38.9f, 48.4f, 29.5f, 6.1f, TWO, .07f),
)

/** The teeth of one jaw from the back to the front, and the line of the gum from the front to the back. */
private class Row(val teeth: List<MouthLayer>, val margin: FloatArray)

/** [way]: 1 for the upper teeth, -1 for the lower ones. */
private fun row(x0: Float, bite: Float, way: Int, drop: (Float) -> Float = { 0f }): Row {
    val teeth = ArrayList<List<MouthLayer>>()
    var margin = FloatArray(0)
    for (t in ARCH) {
        // Things further away are smaller.
        val s = 1 / (1 + t.away / 125)
        fun place(mm: Float) = 190 + (x0 + mm * MM - 190) * mix(1f, s, .35f)
        val left = place(t.from)
        val right = place(t.till)
        val wide = right - left
        val down = drop((left + right) / 2)
        fun y(k: Float) = bite + down - way * t.high * MM * s * k
        fun c(k: Float) = left + wide * k
        val edge = FloatArray(t.edge.size) { if (it % 2 == 0) c(t.edge[it]) else y(t.edge[it]) }
        val crown = floatArrayOf(c(t.neck), y(.96f), c(.5f), y(1.16f), c(1 - t.neck), y(.96f), c(1.01f), y(.55f)) + edge + floatArrayOf(c(-.01f), y(.55f))
        val far = (t.away - 11) / 18.5f
        val shade = (far * 5).roundToInt().coerceIn(0, 5)
        val shape = Outline().smooth(crown, closed = true)
        teeth.add(0, listOf(
            MouthLayer(MouthInk.GAP, shape, 1f), MouthLayer(MouthInk.CROWN, shape, back = shade),
            MouthLayer(MouthInk.SHADE, band(floatArrayOf(c(1 - t.neck), y(1f), c(1.01f), y(.55f), edge[0], edge[1]), wide * .24f), back = shade),
        ))
        margin += floatArrayOf(c(.02f), y(.9f), c(.5f), y(1.06f))
        if (t.away < 12) margin = floatArrayOf(c(-1f), y(1f)) + margin
        if (t.away > 29) margin += floatArrayOf(c(1f), y(.92f))
    }
    return Row(teeth.flatten(), margin)
}

// ---------------------------------------------------------------- the face

private val HEAD = floatArrayOf(104f, 20f, 103f, 48f, 98.5f, 77f, 88f, 104f, 73f, 125f, 61f, 139f, 55.5f, 150f, 57f, 161f, 65f, 166.5f, 74f, 167f)
private val NOSE = closed(
    67f, 164f, 72f, 155f, 86f, 142f, 106f, 126f, 132f, 110f, 166f, 101f, 206f, 98f, 248f, 99f, 286f, 102f, 311f, 109f, 323f, 124f, 326f, 150f, 325f, 200f, 323f, 260f, 322f, 400f, 268f, 400f,
    262f, 250f, 258f, 160f, 247f, 147f, 239f, 136f, 224f, 132f, 200f, 131f, 164f, 137f, 132f, 148f, 108f, 157f, 90f, 163f, 77f, 165.5f,
)
private val UPPER_TOOTH = Outline().apply {
    move(101.5f, 188f)
    curve(98f, 196f, 96.5f, 205f, 97.5f, 211.5f)
    curve(98.5f, 217f, 103.5f, 217.5f, 106.5f, 212.5f)
    curve(110f, 206f, 114f, 199f, 115.5f, 188f)
    close()
}
private val UPPER_TEETH = row(103f, 214f, 1)

/** Between the teeth and the gum. */
private fun collar(margin: FloatArray, k: Float): Outline {
    val n = margin.size / 2
    val back = margin.backwards()
    return Outline().smooth(margin + FloatArray(margin.size) { val i = it / 2; if (it % 2 == 0) back[it] - (if (i > 0) 0 else 2) else back[it] - k * min(1f, .6f + i / 6f) }, closed = true).also { check(n > 1) }
}

private val VAULT = Outline().smooth(floatArrayOf(112f, 190f, 135f, 165f, 180f, 146f, 235f, 148f, 262f, 160f, 258f, 184f, 240f, 200f) + UPPER_TEETH.margin.backwards(), closed = true)
private val UPPER_COLLAR = collar(UPPER_TEETH.margin, 7f)

/** Everything to draw at one moment, in order. */
internal fun mouthLayers(now: MouthMoment): List<MouthLayer> {
    val p = nearer(now.pose)
    val out = ArrayList<MouthLayer>(70)
    fun add(ink: MouthInk, shape: Outline, width: Float = 0f, alpha: Float = 1f) { out += MouthLayer(ink, shape, width, alpha) }
    val j = p.jaw * OPEN
    val jx = p.jaw * 3
    val r = p.round * 12
    val b = p.bite * 11
    val v = p.velum

    // Lips and chin, each as one line that starts and ends out of sight behind the teeth.
    val gap = p.lips * 10 * (1 - p.bite)
    val shut = max(0f, 1 - p.lips * 12)
    val middle = 207 + j * .4f
    val uy = mix(middle - gap * .5f, 207.5f, shut * .5f)
    val ly = mix(max(middle + gap * .5f, 210 + j * .85f), uy, shut) - p.bite * (j + 3)
    val up = floatArrayOf(
        80f, 171f, 78.5f - r * .25f, 178f, 74.5f - r * .65f, 186 - p.lips, 68.5f - r, uy - 11, 66.5f - r, uy - 5.5f, 70.5f - r * .9f, uy - 1, 80 - r * .6f, uy - .2f, 91 - r * .2f, uy - 4, 100f, 196f, 106f, 184f,
    )
    val low = floatArrayOf(
        108 + jx, 228 + j, 100 + jx, ly + 12 + b * .1f, 90 + jx - r * .3f + b * .5f, ly + 3.5f, 79 + jx * .7f - r * .8f + b, ly + .2f, 71 + jx * .6f - r + b, ly + 2.5f,
        68.5f + jx * .6f - r + b * .8f, ly + 8.5f, 73 + jx * .8f - r * .7f + b * .4f, ly + 16, 80 + jx * .9f - r * .2f, ly + 23,
    )
    val chin = floatArrayOf(
        82 + jx, 243 + j * .97f, 78 + jx, 255 + j, 77 + jx, 270 + j, 86 + jx, 287 + j, 110 + jx, 300 + j * .9f, 152f, 310 + j * .7f, 190f, 323 + j * .4f, 212f, 346f, 220f, 380f,
    )

    // The roof of the mouth in one piece: gum, hard palate and the soft palate at its end, which moves.
    val roof = closed(
        97f, 193f, 99f, 184f, 110f, 172f, 131f, 157f, 161f, 145f, 200f, 138.5f, 240f, 139f, 270f, mix(146f, 152f, v), mix(294f, 288f, v), mix(152f, 180f, v), mix(312f, 293f, v), mix(147f, 204f, v),
        mix(319f, 289f, v), mix(153f, 213f, v), mix(311f, 279f, v), mix(166f, 200f, v), mix(289f, 267f, v), mix(172f, 180f, v), 263f, 165f, 240f, 156f, 212f, 151.5f, 186f, 154.5f, 163f, 163f,
        146f, 175f, 135f, 188f, 126f, 196.5f, 117f, 198f, 109f, 195f, 102f, 197f,
    )
    val lower = row(106 + jx, 212.5f, -1) { x -> j * (1 - (x - 105) / 430) }
    val upEnd = UPPER_TEETH.margin.let { it[it.size - 2] to it[it.size - 1] }
    val lowEnd = lower.margin.let { it[it.size - 2] to it[it.size - 1] }
    // Behind the last teeth the cheek runs down from the upper to the lower gum.
    val cheek = closed(
        upEnd.first + 1, upEnd.second - 9, upEnd.first + 15, upEnd.second - 15, 244f, 176f, 251f, 160f, 266f, 158f, 269f, 184f, 268f, 214f, 262f, 250f, 240f, 276f, 205f, lowEnd.second + 14,
        lowEnd.first - 6, lowEnd.second, 226f, mix(upEnd.second, lowEnd.second, .62f), 226f, mix(upEnd.second, lowEnd.second, .38f), upEnd.first - 4, upEnd.second,
    )
    val mouth = closed(
        104f, 200f, 112f, 180f, 140f, 158f, 190f, 142f, 244f, 146f, 264f, 158f, 273f, 182f, 278f, 210f, 282f, 250f, 280f, 310f, 200f, 312f, 134 + jx, 276 + j, 110 + jx, 236 + j, 102 + jx * .5f, 214 + j * .5f,
    )
    // Between the lips the eye sees the other half of the lips, which goes back to the corner of the mouth.
    val between = (uy + ly) / 2
    val lipFar = closed(
        74 - r * .8f, uy - 4, 79 - r * .7f + jx * .3f, between, 75 - r * .8f + jx, ly + 5, 92 + jx, ly + 13, 104 + jx, 236 + j, 112 + jx, 228 + j, 115 + jx * .5f, between, 111f, 196f, 100f, 189f,
    )
    val lowerTooth = Outline().apply {
        fun c(vararg q: Float) = curve(q[0] + jx, q[1] + j, q[2] + jx, q[3] + j, q[4] + jx, q[5] + j)
        move(105 + jx, 252 + j)
        c(102f, 241f, 101.5f, 229f, 103f, 219.5f)
        c(104.5f, 214f, 109f, 214f, 111.5f, 219.5f)
        c(115f, 229f, 118.5f, 240f, 121f, 252f)
        close()
    }
    // Gum and floor of the mouth in one piece, which runs on under the tongue.
    val floor = closed(
        98 + jx, 250 + j, 100.5f + jx, 241 + j, 108 + jx, 239.5f + j, 117 + jx, 237 + j, 127 + jx, 243 + j, 137 + jx, 257 + j, 153 + jx, 268 + j * .9f, 182f, 276 + j * .7f, 226f, 290f, 250f, 306f,
        214f, 308 + j * .2f, 176f, 300 + j * .5f, 140 + jx, 288 + j, 114 + jx, 274 + j, 102 + jx, 262 + j,
    )
    val lowGum = Outline().smooth(lower.margin + floatArrayOf(235f, 262f, 150f, 276 + j, 110 + jx, 254 + j), closed = true)

    // The tongue with a round tip.
    val t = p.tongue
    val tl = hypot(t[0] - t[2], t[1] - t[3]).let { if (it == 0f) 1f else it }
    val dx = (t[0] - t[2]) / tl
    val dy = (t[1] - t[3]) / tl
    val wl = hypot(dy, .8f - dx)
    val wx = dy / wl
    val wy = (.8f - dx) / wl
    fun px(along: Float, down: Float) = t[0] - dx * along + wx * down
    fun py(along: Float, down: Float) = t[1] - dy * along + wy * down
    val near = min(5.5f, tl * .48f)
    val under = p.under.copyOf()
    under[0] = mix(t[0] + 1, px(3.5f, 14f), .7f)
    under[1] = mix(min(p.under[1], t[1] + 10), py(3.5f, 14f), .7f)
    under[2] = mix(under[2], (under[0] + under[4]) / 2, .6f)
    under[3] = mix(under[3], (under[1] + under[5]) / 2, .6f)
    val top = floatArrayOf(px(.4f, near * 1.8f), py(.4f, near * 1.8f), px(near * .35f, near * .65f), py(near * .35f, near * .65f), px(near * 1.2f, .1f), py(near * 1.2f, .1f)) + t.copyOfRange(2, t.size)
    val tongue = Outline().smooth(top + floatArrayOf(289f, 302f, 290f, 400f, 244f, 400f, 228f, 334f, 204f, 306 + j * .2f, 177f, 288 + j * .5f) + under.backwards(), closed = true)

    val head = Outline().smooth(HEAD).smooth(HEAD.copyOfRange(HEAD.size - 2, HEAD.size) + up.copyOfRange(0, 4), move = false).apply { lines(112f, 190f, 322f, 190f, 322f, 420f, 440f, 420f, 440f, 20f); close() }
    val chinSkin = Outline().smooth(low + chin).apply {
        lines(300f, 420f, 288f, 330f, 244f, 298f)
        curve(206f, 292 + j * .3f, 140 + jx, 276 + j, 112 + jx, 256 + j)
        close()
    }
    val upLip = up.copyOfRange(6, 16) + floatArrayOf(90 - r * .3f, uy - 8, 82 - r * .5f, uy - 13)
    val lowLip = low.copyOfRange(4, 14) + floatArrayOf(84 + jx - r * .4f + b * .3f, ly + 16, 91 + jx - r * .3f + b * .4f, ly + 10)

    add(MouthInk.SKIN, head)
    add(MouthInk.THROAT, NOSE)
    add(MouthInk.DARK, mouth)
    add(MouthInk.LIP_FAR, lipFar)
    add(MouthInk.VAULT, VAULT)
    add(MouthInk.CHEEK, cheek)
    out += UPPER_TEETH.teeth
    add(MouthInk.COLLAR, UPPER_COLLAR)
    add(MouthInk.VAULT_LOW, lowGum)
    out += lower.teeth
    add(MouthInk.COLLAR, collar(lower.margin, -7f))
    add(MouthInk.SKIN, Outline().smooth(up).apply { lines(108f, 172f, 82f, 170f); close() })
    add(MouthInk.SKIN, chinSkin)
    add(MouthInk.LIP, Outline().smooth(upLip, closed = true))
    add(MouthInk.LIP, Outline().smooth(lowLip, closed = true))
    add(MouthInk.LINE, pen(HEAD + up.copyOfRange(0, 18), 2f, 0f, .07f))
    add(MouthInk.LINE, pen(low.copyOfRange(2, low.size) + chin, 2f, .1f, 0f))
    add(MouthInk.TOOTH, UPPER_TOOTH)
    add(MouthInk.GUM, roof)
    add(MouthInk.TOOTH, lowerTooth)
    add(MouthInk.GUM, floor)
    add(MouthInk.TONGUE, tongue)
    add(MouthInk.SHINE, band(t.copyOfRange(2, 16), 6f, 4.5f), alpha = .6f)
    add(MouthInk.TOP, pen(under.copyOfRange(0, 2) + top, 3f, .3f, .4f))
    air(now, p, 70 - p.round * 13, out)
    return out
}

// ---------------------------------------------------------------- air

/** The air of a moment: a puff bursts out and curls away, a hiss streams, and m, n and ng go through the nose. */
private fun air(now: MouthMoment, p: Pose, lipX: Float, out: MutableList<MouthLayer>) {
    fun flow(way: Trail, t: Float, alpha: Float, nose: Boolean) {
        for (i in 0 until 9) {
            val s = ((t + i / 9f) % 1f + 1f) % 1f
            val a = alpha * minOf(1f, s * 6, (1 - s) * 8)
            // In front of the nose it is seen against the page.
            if (a > .01f) way.piece(s - .035f, s + .02f)?.let { out += MouthLayer(if (nose && it.numbers[0] < 78) MouthInk.BREATH else MouthInk.STREAM, it, 4.5f, a) }
        }
    }
    now.breath?.let { air ->
        val left = max(0f, air.left)
        if (air.t < 1.1f) flow(wayOut(p), now.ms / (if (air.puff) 260 else 420), .95f * left, nose = false)
        val head = min(1f, air.t * if (air.puff) 2.6f else 3f)
        val tail = if (air.puff) (1 - left) * .75f else 0f
        val j = p.jaw * 24
        val gap = p.lips * 11 * (1 - p.bite)
        val shut = max(0f, 1 - p.lips * 12)
        val mid = 207 + j * .35f
        val uy = mix(mid - gap * .5f, 207f, shut * .5f)
        val ly = mix(max(mid + gap * .5f, 211 + j * .9f), uy, shut) - p.bite * (j + 4)
        val x = lipX - 9
        val y = (uy + ly) / 2
        for (i in 0..2) {
            val line = if (air.puff) when (i) {
                0 -> gust(x, y - 6, 96f, -1, 20f)
                1 -> gust(x, y, 112f, 0, 0f)
                else -> gust(x, y + 6, 90f, 1, 22f)
            } else {
                val length = if (i == 1) 54 else if (i == 0) 44 else 42
                Trail(FloatArray(24) { k -> val n = k / 2; if (k % 2 == 0) x - length * n / 11f else y + (i - 1) * (5 + n * .5f) + sin(n * .9f - now.ms / 38) * 1.8f })
            }
            val a = min(1f, left * 1.3f)
            if (a > .01f) line.piece(tail, head)?.let { out += MouthLayer(MouthInk.BREATH, it, if (!air.puff) 4f else if (i == 1) 7.5f else 7f, a) }
        }
    }
    if (now.voiced && p.velum > .4f) flow(THROUGH_NOSE, now.ms / 520, min(1f, (p.velum - .4f) * 3), nose = true)
}

/** Points x, y, x, y… of which a piece can be drawn, from one share of the length to another. */
private class Trail(private val points: FloatArray) {
    private val at = FloatArray(points.size / 2).also { for (i in 1 until it.size) it[i] = it[i - 1] + hypot(points[2 * i] - points[2 * i - 2], points[2 * i + 1] - points[2 * i - 1]) }

    fun piece(from: Float, to: Float): Outline? {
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
        return Outline().smooth(some.toFloatArray())
    }
}

private val PALATE = floatArrayOf(121f, 205f, 127f, 193f, 137f, 182f, 152f, 170f, 172f, 159f, 198f, 152f, 228f, 151f, 250f, 155f)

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

private val THROUGH_NOSE = Trail(floatArrayOf(299f, 330f, 300f, 260f, 306f, 190f, 304f, 140f, 270f, 117f, 210f, 114f, 150f, 120f, 112f, 137f, 86f, 153f, 68f, 168f, 52f, 184f, 34f, 196f, 14f, 206f))
