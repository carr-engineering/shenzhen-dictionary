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
 *
 * Rows also join without a column: a large character beside two rows (蛀 before 牙的 over 成长日记 on a
 * book cover), or two rows that touch. [rows] takes those apart where the region forks.
 */
internal object TangledRegion {
    /** The lines of a region, or [single] when it is one glyph of an uneven shape. */
    class Parts(val strokes: List<IntArray>, val single: Boolean)

    /** A region at most this many times as long as it is thick is one glyph. */
    private const val GLYPH = 2.2
    /** Strokes thinner than this share of the region's thickness, or smaller than this share of its square, are only its ragged edge. */
    private const val EDGE = 0.5
    /** Two rows are at least this share of a row's thickness apart. */
    private const val GAP = 0.25
    /** What joins rows is at most this many times as thick as a row; anything taller is a column. */
    private const val STEM = 3.0
    /** How far [DbPostProcess] grows a long row at its ends, in thicknesses of the row (half its unclip ratio). */
    private const val TRIM = 0.75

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

    /** The usual thickness of the lines in a region of [pixels] (x, y pairs): the shorter of a pixel's runs across and down. */
    fun thickness(pixels: IntArray): Int {
        val n = pixels.size / 2
        if (n == 0) return 0
        val x0 = (0 until n).minOf { pixels[it * 2] }
        val y0 = (0 until n).minOf { pixels[it * 2 + 1] }
        val w = (0 until n).maxOf { pixels[it * 2] } - x0 + 1
        val h = (0 until n).maxOf { pixels[it * 2 + 1] } - y0 + 1
        val inside = BooleanArray(w * h)
        for (i in 0 until n) inside[(pixels[i * 2 + 1] - y0) * w + pixels[i * 2] - x0] = true
        val across = runs(inside, w, h, 1, w)
        val down = runs(inside, h, w, w, 1)
        return IntArray(n) { val p = (pixels[it * 2 + 1] - y0) * w + pixels[it * 2] - x0; minOf(across[p], down[p]) }.also { it.sort() }[n / 2]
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

    /** A piece of a region in which every pixel column has one run of pixels: x, first and last y of each. */
    private class Piece {
        val runs = ArrayList<IntArray>()
        var before = ArrayList<Piece>()
        var after = ArrayList<Piece>()
        /** The rows the piece belongs to, top to bottom. */
        val rows = ArrayList<Int>()
        val middle: Int get() = runs[runs.size / 2].let { it[1] + it[2] }
    }

    /**
     * The rows of a region that forks, top to bottom, each as the x, y pairs of its upper and lower edge;
     * empty when it does not fork or a column joins the rows. A character beside two rows is read before the upper one, or after
     * the lower one; where rows only touch, each keeps its share.
     */
    fun rows(pixels: IntArray): List<IntArray> {
        val n = pixels.size / 2
        if (n == 0) return emptyList()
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

        val columns = (0 until w).map { runsOf(inside, w, h, it) }
        val heights = columns.flatMap { c -> c.map { it[2] - it[1] + 1 } }.sorted()
        val thickness = heights[heights.size / 2]
        // A gap lower than this share of a row is a hole or a notch, not the space between two rows.
        for (c in columns) {
            var i = 1
            while (i < c.size) if (c[i][1] - c[i - 1][2] - 1 < GAP * thickness) { c[i - 1][2] = c[i][2]; c.removeAt(i) } else i++
        }

        var pieces = ArrayList<Piece>()
        var active = emptyList<Piece>()
        for (runs in columns) {
            val touching = runs.map { r -> active.filter { p -> p.runs.last().let { r[1] <= it[2] && it[1] <= r[2] } } }
            val next = ArrayList<Piece>()
            for ((i, run) in runs.withIndex()) {
                val only = touching[i].singleOrNull()?.takeIf { p -> touching.count { p in it } == 1 }
                val piece = only ?: Piece().also { new ->
                    pieces.add(new)
                    for (p in touching[i]) { p.after.add(new); new.before.add(p) }
                }
                piece.runs.add(run)
                next.add(piece)
            }
            active = next
        }

        // Short side pieces are the region's ragged edge: without them, the pieces they parted are one.
        fun join() {
            while (true) {
                val a = pieces.firstOrNull { it.after.size == 1 && it.after[0].before.size == 1 } ?: return
                val b = a.after[0]
                a.runs.addAll(b.runs)
                a.after = b.after
                for (p in b.after) p.before = ArrayList(p.before.map { if (it === b) a else it })
                pieces.remove(b)
            }
        }
        join()
        while (true) {
            val edge = pieces.filter { it.before.isEmpty() != it.after.isEmpty() && it.runs.size < thickness }.minByOrNull { it.runs.size } ?: break
            for (p in edge.before) p.after.remove(edge)
            for (p in edge.after) p.before.remove(edge)
            pieces.remove(edge)
            join()
        }
        val stems = pieces.filter { it.before.size > 1 || it.after.size > 1 }
        if (stems.isEmpty()) return emptyList()
        // Rows joined by a column rather than by a character or by touching: [parts] is for those.
        if (stems.any { stem -> stem.runs.map { it[2] - it[1] + 1 }.sorted().let { it[it.size / 2] } > STEM * thickness }) return emptyList()

        // Pieces in one row share a number.
        val row = IntArray(pieces.size) { it }
        fun find(i: Int): Int { var k = i; while (row[k] != k) k = row[k]; return k }
        fun unite(a: Piece, b: Piece) { row[find(pieces.indexOf(a))] = find(pieces.indexOf(b)) }
        val shared = ArrayList<Piece>()
        for (p in pieces) {
            val before = p.before.sortedBy { it.middle }
            val after = p.after.sortedBy { it.middle }
            when {
                before.size > 1 && after.size == before.size -> { shared.add(p); for (i in before.indices) unite(before[i], after[i]) }
                after.size > 1 -> unite(p, after.first())
                before.size > 1 -> unite(p, before.last())
            }
        }
        for ((i, p) in pieces.withIndex()) if (p in shared) p.before.sortedBy { it.middle }.forEach { p.rows.add(find(pieces.indexOf(it))) } else p.rows.add(find(i))
        // A row that leaves the character to another one starts, once grown to its full size, at the fork.
        val trim = (TRIM * thickness).toInt()
        for ((i, p) in pieces.withIndex()) {
            if (p in shared || p.runs.size <= 3 * trim) continue
            if (p.before.any { it !in shared && find(pieces.indexOf(it)) != find(i) }) repeat(trim) { p.runs.removeAt(0) }
            if (p.after.any { it !in shared && find(pieces.indexOf(it)) != find(i) }) repeat(trim) { p.runs.removeAt(p.runs.size - 1) }
        }
        val out = LinkedHashMap<Int, ArrayList<Int>>()
        for (p in pieces) for ((x, top, bottom) in p.runs) for ((i, r) in p.rows.withIndex()) {
            val points = out.getOrPut(r) { ArrayList() }
            val height = bottom - top + 1
            points.add(x + x0); points.add(top + height * i / p.rows.size + y0)
            points.add(x + x0); points.add(top + height * (i + 1) / p.rows.size - 1 + y0)
        }
        return out.values.map { it.toIntArray() }.sortedBy { r -> (1 until r.size step 2).sumOf { r[it].toDouble() } / (r.size / 2) }
    }

    /** The runs of [inside] in pixel column [x], top to bottom: x, first and last y. */
    private fun runsOf(inside: BooleanArray, w: Int, h: Int, x: Int): ArrayList<IntArray> {
        val out = ArrayList<IntArray>()
        var y = 0
        while (y < h) {
            if (!inside[y * w + x]) { y++; continue }
            val top = y
            while (y < h && inside[y * w + x]) y++
            out.add(intArrayOf(x, top, y - 1))
        }
        return out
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
