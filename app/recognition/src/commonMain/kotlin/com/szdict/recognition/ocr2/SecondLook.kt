package com.szdict.recognition.ocr2

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A region in which the detector joined several lines, cut out for a second look: turned so that its
 * text is level and scaled so that its characters have the size the detector separates best.
 *
 * The detector sees a whole photograph at one scale. Large characters then run into the line below, the
 * more so when the page lies at an angle (a book cover with a title in two rows). The cut-out is small,
 * so looking again costs a few hundredths of the first pass.
 *
 * Cut-out position (x, y) shows the page at `origin + (x · along + y · across) / scale`.
 */
internal class SecondLook private constructor(
    private val alongX: Double,
    private val alongY: Double,
    private val originX: Double,
    private val originY: Double,
    private val scale: Double,
    /** Size of the detector's input. */
    val width: Int,
    val height: Int,
) {
    /** Size of the cut-out in page pixels. */
    val pageWidth: Int = (width / scale).roundToInt()
    val pageHeight: Int = (height / scale).roundToInt()

    /** The detector's input, cut out of [page]. */
    fun cut(page: BgrImage): BgrImage {
        val step = 1 / scale
        if (step <= 1.2) {
            return page.warp(Homography(doubleArrayOf(alongX * step, -alongY * step, originX, alongY * step, alongX * step, originY, 0.0, 0.0, 1.0)), width, height)
        }
        // Reduced: every pixel is the mean of the page pixels it covers.
        val n = ceil(step).toInt()
        val out = ByteArray(width * height * 3)
        for (y in 0 until height) for (x in 0 until width) {
            var b = 0
            var g = 0
            var r = 0
            for (j in 0 until n) for (i in 0 until n) {
                val u = (x + (i + 0.5) / n) * step
                val v = (y + (j + 0.5) / n) * step
                val px = (originX + u * alongX - v * alongY).toInt().coerceIn(0, page.width - 1)
                val py = (originY + u * alongY + v * alongX).toInt().coerceIn(0, page.height - 1)
                val p = (py * page.width + px) * 3
                b += page.data[p].toInt() and 0xFF
                g += page.data[p + 1].toInt() and 0xFF
                r += page.data[p + 2].toInt() and 0xFF
            }
            val o = (y * width + x) * 3
            out[o] = (b / (n * n)).toByte()
            out[o + 1] = (g / (n * n)).toByte()
            out[o + 2] = (r / (n * n)).toByte()
        }
        return BgrImage(width, height, out)
    }

    /**
     * A box found in the cut-out ([points] in units of page pixels, from its corner) on the page, with
     * its corners in the order of the level text.
     */
    fun toPage(points: FloatArray): FloatArray = FloatArray(8) {
        val u = points[it / 2 * 2]
        val v = points[it / 2 * 2 + 1]
        (if (it % 2 == 0) originX + u * alongX - v * alongY else originY + u * alongY + v * alongX).toFloat()
    }

    /** Whether a box found in the cut-out reaches its edge, where its line may go on. */
    fun cutOff(points: FloatArray): Boolean = left(points) || right(points) || above(points) || below(points)

    private fun left(p: FloatArray) = (0 until 4).any { p[it * 2] <= 1 }
    private fun right(p: FloatArray) = (0 until 4).any { p[it * 2] >= pageWidth - 2 }
    private fun above(p: FloatArray) = (0 until 4).any { p[it * 2 + 1] <= 1 }
    private fun below(p: FloatArray) = (0 until 4).any { p[it * 2 + 1] >= pageHeight - 2 }

    /** The same look with more of the page wherever one of [boxes] is cut off; null when it would be too large. */
    fun wider(boxes: List<FloatArray>): SecondLook? {
        val l = if (boxes.any(::left)) WIDER else 0
        val r = if (boxes.any(::right)) WIDER else 0
        val a = if (boxes.any(::above)) WIDER else 0
        val b = if (boxes.any(::below)) WIDER else 0
        val w = width + l + r
        val h = height + a + b
        if (w.toLong() * h > MAX_PIXELS) return null
        val u = -l / scale
        val v = -a / scale
        return SecondLook(alongX, alongY, originX + u * alongX - v * alongY, originY + u * alongY + v * alongX, scale, w, h)
    }

    companion object {
        /** Thickness of a text kernel in the cut-out, in pixels: characters about 40 pixels high. */
        private const val KERNEL = 16.0
        private const val MAX_GROW = 2.0
        /** Kernels thinner than this on the page are too small to gain from a second look. */
        private const val MIN_KERNEL = 8.0
        /** Page around the region, in thicknesses of its kernels. */
        private const val MARGIN = 2.0
        /** Added to a side at which a line is cut off, in pixels of the cut-out: two characters. */
        private const val WIDER = 96
        private const val MAX_PIXELS = 512 * 1024
        /** Lines this near, in lengths of the region, tell how its text lies. */
        private const val NEAR = 1.2
        private const val NEIGHBOURS = 5

        /**
         * The second look at the region with the given [pixels] (x, y pairs of the first pass's map);
         * null when there is nothing to gain.
         *
         * @param scaleX page pixels per map pixel.
         * @param others what the first pass found elsewhere on the page.
         */
        fun at(pixels: IntArray, scaleX: Double, scaleY: Double, others: List<TextBox>): SecondLook? {
            val rect = DbPostProcess.minAreaRect(pixels) ?: return null
            val thickness = TangledRegion.thickness(pixels) * min(scaleX, scaleY)
            if (thickness < MIN_KERNEL) return null
            val c = rect.corners
            val middleX = (c[0] + c[4]) / 2 * scaleX
            val middleY = (c[1] + c[5]) / 2 * scaleY
            val reach = NEAR * max(hypot(c[2] - c[0], c[3] - c[1]), hypot(c[4] - c[2], c[5] - c[3])) * max(scaleX, scaleY)

            fun away(b: TextBox) = hypot((b.points[0] + b.points[4]) / 2 - middleX, (b.points[1] + b.points[5]) / 2 - middleY)
            val angles = others
                .filter { !it.part && DbPostProcess.distance(it.points, 0, 1) > 2 * DbPostProcess.distance(it.points, 0, 3) && away(it) < reach }
                .sortedBy(::away).take(NEIGHBOURS)
                .map { atan2((it.points[3] - it.points[1]).toDouble(), (it.points[2] - it.points[0]).toDouble()) }.sorted()
            var angle = if (angles.isNotEmpty()) angles[angles.size / 2] else {
                val first = hypot(c[2] - c[0], c[3] - c[1]) >= hypot(c[4] - c[2], c[5] - c[3])
                if (first) atan2((c[3] - c[1]) * scaleY, (c[2] - c[0]) * scaleX) else atan2((c[5] - c[3]) * scaleY, (c[4] - c[2]) * scaleX)
            }
            // The side nearest to level: nothing tells more about a region without lines around it.
            while (angle > PI / 4) angle -= PI / 2
            while (angle < -PI / 4) angle += PI / 2

            val ax = cos(angle)
            val ay = sin(angle)
            var u0 = Double.MAX_VALUE
            var u1 = -Double.MAX_VALUE
            var v0 = Double.MAX_VALUE
            var v1 = -Double.MAX_VALUE
            fun include(x: Double, y: Double) {
                val u = x * ax + y * ay
                val v = y * ax - x * ay
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            for (i in pixels.indices step 2) include(pixels[i] * scaleX, pixels[i + 1] * scaleY)
            // The rest of a line may have been found on its own: then it is seen whole.
            val margin = MARGIN * thickness
            val reached = doubleArrayOf(u0 - margin, u1 + margin, v0 - margin, v1 + margin)
            for (line in others) {
                if (line.part) continue
                val size = min(DbPostProcess.distance(line.points, 0, 1), DbPostProcess.distance(line.points, 0, 3))
                if (size < 1.2 * thickness || size > 5 * thickness) continue
                val inside = covered(line.points) { x, y -> x * ax + y * ay in reached[0]..reached[1] && y * ax - x * ay in reached[2]..reached[3] }
                if (inside > 0) for (i in 0 until 4) include(line.points[i * 2].toDouble(), line.points[i * 2 + 1].toDouble())
            }

            val scale = min(MAX_GROW, KERNEL / thickness)
            val width = max(64, ceil((u1 - u0 + 2 * margin) * scale / 32).toInt() * 32)
            val height = max(64, ceil((v1 - v0 + 2 * margin) * scale / 32).toInt() * 32)
            if (width.toLong() * height > MAX_PIXELS) return null
            val u = (u0 + u1) / 2 - width / scale / 2
            val v = (v0 + v1) / 2 - height / scale / 2
            return SecondLook(ax, ay, u * ax - v * ay, u * ay + v * ax, scale, width, height)
        }

        /** The share of [box] that lies within [other]. */
        fun share(box: FloatArray, other: FloatArray): Double = covered(box) { x, y ->
            val sides = (0 until 4).map {
                val a = it * 2
                val b = (it + 1) % 4 * 2
                (other[b] - other[a]) * (y - other[a + 1]) - (other[b + 1] - other[a + 1]) * (x - other[a])
            }
            sides.all { it >= 0 } || sides.all { it <= 0 }
        }

        /** The share of [box] for which [inside] holds. */
        private fun covered(box: FloatArray, inside: (x: Double, y: Double) -> Boolean): Double {
            var count = 0
            for (i in 0 until STEPS) for (j in 0 until STEPS) {
                val s = (i + 0.5) / STEPS
                val t = (j + 0.5) / STEPS
                fun at(k: Int) = (box[k] * (1 - s) + box[2 + k] * s) * (1 - t) + (box[6 + k] * (1 - s) + box[4 + k] * s) * t
                if (inside(at(0), at(1))) count++
            }
            return count.toDouble() / (STEPS * STEPS)
        }

        private const val STEPS = 8

        /** Whether two boxes hold text of about the same size. */
        fun alike(a: FloatArray, b: FloatArray): Boolean {
            val x = min(DbPostProcess.distance(a, 0, 1), DbPostProcess.distance(a, 0, 3))
            val y = min(DbPostProcess.distance(b, 0, 1), DbPostProcess.distance(b, 0, 3))
            return abs(x - y) <= 0.5 * max(x, y)
        }
    }
}
