package com.szdict.recognition.ocr2

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Where the pixels of a line's crop lie in the image it is cut from. */
internal interface CropMap {
    /** Writes the image position of crop position ([x], [y]) to `out[offset]`, `out[offset + 1]`. */
    fun apply(x: Double, y: Double, out: DoubleArray, offset: Int = 0)
}

/**
 * A text line that bends, such as print around a bottle: a centre line with a constant thickness.
 *
 * The reference pipeline knows straight boxes only. A bent line fills little of its minimum-area
 * rectangle, so its mean probability there falls under the box threshold and the line is lost although
 * the detector is sure of it (0.3 to 0.5 inside the rectangle against 0.97 along the line on bottle
 * labels); and a straight crop shows the recogniser slanted glyphs among parts of the lines above and
 * below. Here the line is scored along its curve and its crop is flattened.
 *
 * The centre line is a cubic over the kernel's long axis, continued straight beyond its ends. Crop
 * columns follow it at equal arc length; crop rows run across it, halfway between the direction across
 * the whole line (print on an upright cylinder, whose glyphs stay upright) and the curve's own normal
 * (text set along an arc).
 */
internal class CurvedLine private constructor(
    /** Mean text probability along the line. */
    val score: Float,
    /** Size of the flattened crop in image pixels. */
    val width: Int,
    val height: Int,
    // Centre line and across vectors at every whole crop column, 0..width.
    private val centreX: DoubleArray,
    private val centreY: DoubleArray,
    private val acrossX: DoubleArray,
    private val acrossY: DoubleArray,
    /** Corners of the straight rectangle around the whole line, in image pixels. */
    val enclosing: DoubleArray,
) : CropMap {
    override fun apply(x: Double, y: Double, out: DoubleArray, offset: Int) {
        val i = floor(x).toInt().coerceIn(0, width - 1)
        // Not limited to 0..1: positions beyond the ends continue straight.
        val f = x - i
        val v = y - height / 2.0
        out[offset] = centreX[i] + (centreX[i + 1] - centreX[i]) * f + (acrossX[i] + (acrossX[i + 1] - acrossX[i]) * f) * v
        out[offset + 1] = centreY[i] + (centreY[i + 1] - centreY[i]) * f + (acrossY[i] + (acrossY[i + 1] - acrossY[i]) * f) * v
    }

    companion object {
        /** A line is bent when its rectangle is at least this many times as thick as the line itself. */
        const val BENT = 1.35
        /** Shorter kernels (in thicknesses) have no reliable curve. */
        private const val MIN_LENGTH = 4.0
        /** Largest deviation of the kernel from a smooth curve, in thicknesses: more is not one line. */
        private const val MAX_DEVIATION = 0.2
        /** Width of the kernel slices the centre line is measured in, in map pixels. */
        private const val SLICE = 2.0
        /** Share of the curve's own normal in the direction of the crop's rows. */
        private const val NORMAL_SHARE = 0.5

        /**
         * The curve of the text kernel with the given [border] (x, y pairs of map pixels) and
         * minimum-area rectangle, grown to the full line as [DbPostProcess.unclip] grows a rectangle;
         * null for a kernel that is straight, short, upright (a column) or not one smooth line.
         *
         * @param scaleX image pixels per map pixel.
         * @param bent how many times as thick as the line its rectangle must be.
         */
        fun fit(
            border: IntArray, rect: DbPostProcess.Rect,
            map: FloatArray, mapWidth: Int, mapHeight: Int,
            scaleX: Double, scaleY: Double, unclipRatio: Double, bent: Double = BENT,
        ): CurvedLine? {
            val c = rect.corners
            // The long axis (a), pointing right, and the axis across it (b), pointing down.
            var ax = c[2] - c[0]
            var ay = c[3] - c[1]
            val side = sqrt(ax * ax + ay * ay)
            val otherX = c[4] - c[2]
            val otherY = c[5] - c[3]
            val other = sqrt(otherX * otherX + otherY * otherY)
            if (other > side) { ax = otherX; ay = otherY }
            val length = max(side, other)
            if (length < MIN_LENGTH * DbPostProcess.MIN_SIZE || length < 2 * min(side, other)) return null
            ax /= length; ay /= length
            if (ax < 0) { ax = -ax; ay = -ay }
            if (abs(ay) > ax) return null
            val bx = -ay
            val by = ax
            val ox = (c[0] + c[2] + c[4] + c[6]) / 4
            val oy = (c[1] + c[3] + c[5] + c[7]) / 4

            // Upper and lower edge of every slice across the long axis.
            val slices = ceil(length / SLICE).toInt() + 1
            val low = DoubleArray(slices) { Double.MAX_VALUE }
            val high = DoubleArray(slices) { -Double.MAX_VALUE }
            for (i in 0 until border.size / 2) {
                val dx = border[i * 2] - ox
                val dy = border[i * 2 + 1] - oy
                val k = ((dx * ax + dy * ay + length / 2) / SLICE).toInt().coerceIn(0, slices - 1)
                val v = dx * bx + dy * by
                if (v < low[k]) low[k] = v
                if (v > high[k]) high[k] = v
            }
            val extents = (0 until slices).filter { high[it] > low[it] }.map { high[it] - low[it] }.sorted()
            if (extents.size < slices / 2) return null
            val thickness = extents[extents.size / 2] + 1
            if (min(side, other) + 1 < bent * thickness || length < MIN_LENGTH * thickness) return null

            // Least-squares cubic through the slices' centres; the rounded ends say nothing about the centre.
            val skip = (thickness / 2 / SLICE).toInt()
            val used = (skip until slices - skip).filter { high[it] - low[it] + 1 >= thickness / 2 }
            if (used.size < 6) return null
            fun position(k: Int) = ((k + 0.5) * SLICE - length / 2) / (length / 2)
            val cubic = polynomial(DoubleArray(used.size) { position(used[it]) }, DoubleArray(used.size) { (low[used[it]] + high[used[it]]) / 2 }, 3) ?: return null
            val first = position(used.first()) * length / 2
            val last = position(used.last()) * length / 2
            fun slope(u: Double): Double {
                val s = u.coerceIn(first, last) / (length / 2)
                return (cubic[1] + s * (2 * cubic[2] + s * 3 * cubic[3])) / (length / 2)
            }
            fun centre(u: Double): Double {
                val inside = u.coerceIn(first, last)
                val s = inside / (length / 2)
                return cubic[0] + s * (cubic[1] + s * (cubic[2] + s * cubic[3])) + (u - inside) * slope(inside)
            }
            var deviation = 0.0
            for (k in used) { val d = centre(position(k) * length / 2) - (low[k] + high[k]) / 2; deviation += d * d }
            if (sqrt(deviation / used.size) > MAX_DEVIATION * thickness) return null

            // Mean probability inside the bent kernel.
            var sum = 0.0
            var count = 0
            val half = thickness / 2
            var u = -length / 2
            while (u <= length / 2) {
                val m = centre(u)
                var v = -half + 0.5
                while (v < half) {
                    val x = (ox + u * ax + (m + v) * bx + 0.5).toInt()
                    val y = (oy + u * ay + (m + v) * by + 0.5).toInt()
                    if (x in 0 until mapWidth && y in 0 until mapHeight) { sum += map[y * mapWidth + x]; count++ }
                    v += 1.0
                }
                u += 1.0
            }
            if (count == 0) return null

            // Grown like a straight kernel of the same length and thickness.
            val grow = length * thickness * unclipRatio / (2 * (length + thickness))
            val from = -length / 2 - grow
            val to = length / 2 + grow
            val reach = half + grow
            // The centre line in image pixels, densely, then at equal arc length.
            val steps = ceil(to - from).toInt().coerceAtLeast(1)
            val px = DoubleArray(steps + 1)
            val py = DoubleArray(steps + 1)
            val at = DoubleArray(steps + 1)
            var top = Double.MAX_VALUE
            var bottom = -Double.MAX_VALUE
            for (i in 0..steps) {
                val p = from + (to - from) * i / steps
                val m = centre(p)
                top = min(top, m); bottom = max(bottom, m)
                px[i] = (ox + p * ax + m * bx) * scaleX
                py[i] = (oy + p * ay + m * by) * scaleY
                if (i > 0) at[i] = at[i - 1] + sqrt((px[i] - px[i - 1]) * (px[i] - px[i - 1]) + (py[i] - py[i - 1]) * (py[i] - py[i - 1]))
            }
            val width = at[steps].toInt().coerceAtLeast(1)
            val height = (2 * reach * (scaleX * abs(bx) + scaleY * abs(by)) / (abs(bx) + abs(by))).toInt().coerceAtLeast(1)
            val cx = DoubleArray(width + 1)
            val cy = DoubleArray(width + 1)
            val nx = DoubleArray(width + 1)
            val ny = DoubleArray(width + 1)
            var j = 0
            for (i in 0..width) {
                val s = at[steps] * i / width
                while (j < steps - 1 && at[j + 1] < s) j++
                val f = (s - at[j]) / (at[j + 1] - at[j])
                cx[i] = px[j] + (px[j + 1] - px[j]) * f
                cy[i] = py[j] + (py[j + 1] - py[j]) * f
                // Across the whole line, turned part of the way to the curve's normal.
                val slope = slope(from + (to - from) * (j + f) / steps)
                val turn = kotlin.math.atan(slope) * NORMAL_SHARE
                val dx = bx * cos(turn) - ax * sin(turn)
                val dy = by * cos(turn) - ay * sin(turn)
                nx[i] = dx
                ny[i] = dy
            }
            val enclosing = DoubleArray(8)
            for ((i, corner) in listOf(from to top - reach, to to top - reach, to to bottom + reach, from to bottom + reach).withIndex()) {
                enclosing[i * 2] = (ox + corner.first * ax + corner.second * bx) * scaleX
                enclosing[i * 2 + 1] = (oy + corner.first * ay + corner.second * by) * scaleY
            }
            return CurvedLine((sum / count).toFloat(), width, height, cx, cy, nx, ny, enclosing)
        }

        /** Coefficients (constant first) of the least-squares polynomial of [degree] through the points, or null when they do not determine one. */
        internal fun polynomial(x: DoubleArray, y: DoubleArray, degree: Int): DoubleArray? {
            val n = degree + 1
            val a = Array(n) { DoubleArray(n + 1) }
            for (i in x.indices) {
                val powers = DoubleArray(n)
                var p = 1.0
                for (k in 0 until n) { powers[k] = p; p *= x[i] }
                for (r in 0 until n) {
                    for (k in 0 until n) a[r][k] += powers[r] * powers[k]
                    a[r][n] += powers[r] * y[i]
                }
            }
            for (col in 0 until n) {
                val pivot = (col until n).maxByOrNull { abs(a[it][col]) }!!
                if (abs(a[pivot][col]) < 1e-9) return null
                val swap = a[col]; a[col] = a[pivot]; a[pivot] = swap
                for (r in 0 until n) if (r != col) {
                    val f = a[r][col] / a[col][col]
                    for (k in col..n) a[r][k] -= f * a[col][k]
                }
            }
            return DoubleArray(n) { a[it][n] / a[it][it] }
        }
    }
}
