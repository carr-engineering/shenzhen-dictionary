package com.szdict.recognition.ocr2

/**
 * A text region that is not one line but several joined ones.
 *
 * Where characters stand about as far apart across as down (a menu board set in columns, a table), the
 * detector joins neighbours in both directions, and its region becomes a comb or a corner of rows and
 * columns. Such a region fills little of its rectangle, so the reference pipeline drops all of its
 * characters although the detector is sure of them.
 *
 * Here every pixel is given to the direction in which the region extends further from it, across or
 * down; the connected pixels of one direction are the strokes the region is made of.
 */
internal object TangledRegion {
    /** The lines of a region, or [single] when it is one glyph of an uneven shape. */
    class Parts(val strokes: List<IntArray>, val single: Boolean)

    /** A region at most this many times as long as it is thick is one glyph. */
    private const val GLYPH = 2.2
    /** Strokes thinner than this share of the region's thickness, or smaller than this share of its square, are only its ragged edge. */
    private const val EDGE = 0.5

    /** The pixels (x, y pairs) of the 8-connected region of [text] around ([x], [y]). */
    fun pixels(text: BooleanArray, width: Int, height: Int, x: Int, y: Int, seen: BooleanArray): IntArray {
        var found = IntArray(1024)
        var count = 0
        fun visit(x: Int, y: Int) {
            val p = y * width + x
            if (!text[p] || seen[p]) return
            seen[p] = true
            if (count + 2 > found.size) found = found.copyOf(found.size * 2)
            found[count++] = x
            found[count++] = y
        }
        visit(x, y)
        var next = 0
        while (next < count) {
            val cx = found[next++]
            val cy = found[next++]
            for (yy in maxOf(0, cy - 1)..minOf(height - 1, cy + 1)) for (xx in maxOf(0, cx - 1)..minOf(width - 1, cx + 1)) visit(xx, yy)
        }
        return found.copyOf(count)
    }

    /** Takes the region with the given [pixels] (x, y pairs) apart; its strokes are x, y pairs as well. */
    fun parts(pixels: IntArray): Parts {
        val n = pixels.size / 2
        if (n == 0) return Parts(emptyList(), single = false)
        var x0 = Int.MAX_VALUE
        var y0 = Int.MAX_VALUE
        var x1 = 0
        var y1 = 0
        for (i in 0 until n) {
            x0 = minOf(x0, pixels[i * 2]); x1 = maxOf(x1, pixels[i * 2])
            y0 = minOf(y0, pixels[i * 2 + 1]); y1 = maxOf(y1, pixels[i * 2 + 1])
        }
        val w = x1 - x0 + 1
        val h = y1 - y0 + 1
        val inside = BooleanArray(w * h)
        for (i in 0 until n) inside[(pixels[i * 2 + 1] - y0) * w + pixels[i * 2] - x0] = true
        val across = runs(inside, w, h, 1, w)
        val down = runs(inside, h, w, w, 1)
        // The usual thickness: where strokes cross, the region extends far in both directions.
        val thickness = IntArray(n) { val p = (pixels[it * 2 + 1] - y0) * w + pixels[it * 2] - x0; minOf(across[p], down[p]) }.also { it.sort() }[n / 2]
        if (maxOf(w, h) <= GLYPH * thickness) return Parts(emptyList(), single = true)
        val rows = BooleanArray(w * h) { inside[it] && across[it] >= down[it] }
        val columns = BooleanArray(w * h) { inside[it] && !rows[it] }
        val out = ArrayList<IntArray>()
        for (direction in listOf(rows, columns)) {
            val seen = BooleanArray(w * h)
            for (p in direction.indices) if (direction[p] && !seen[p]) {
                val stroke = pixels(direction, w, h, p % w, p / w, seen)
                val thin = IntArray(stroke.size / 2)
                for (i in stroke.indices step 2) {
                    val q = stroke[i + 1] * w + stroke[i]
                    thin[i / 2] = minOf(across[q], down[q])
                    stroke[i] += x0; stroke[i + 1] += y0
                }
                thin.sort()
                if (thin[thin.size / 2] < EDGE * thickness || stroke.size / 2 < EDGE * thickness * thickness) continue
                out.add(stroke)
            }
        }
        return Parts(out, single = false)
    }

    /** For every pixel the length of the unbroken run through it: [lines] lines of [length] pixels, [step] apart, starting [stride] apart. */
    private fun runs(inside: BooleanArray, length: Int, lines: Int, step: Int, stride: Int): IntArray {
        val out = IntArray(inside.size)
        for (line in 0 until lines) {
            var i = 0
            while (i < length) {
                if (!inside[line * stride + i * step]) { i++; continue }
                var end = i
                while (end < length && inside[line * stride + end * step]) end++
                for (k in i until end) out[line * stride + k * step] = end - i
                i = end
            }
        }
        return out
    }
}
