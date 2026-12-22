package com.szdict.app.feature.entry.practice

/** The sheet's three faces of Source Sans 3, the app's own font (bundled, so nothing to download). */
enum class SheetFont { REGULAR, SEMIBOLD, BOLD }

/**
 * A path in page millimetres, y down from the page's top-left corner. Verbs: 0 move, 1 line,
 * 2 cubic, 3 close; [coords] holds 2, 2, 6 and 0 numbers for them.
 */
class SheetPath {
    private var verbList = ByteArray(16)
    private var coordList = FloatArray(64)
    var verbCount = 0
        private set
    private var coordCount = 0

    val verbs: ByteArray get() = verbList
    val coords: FloatArray get() = coordList

    private fun add(verb: Int, vararg values: Float) {
        if (verbCount == verbList.size) verbList = verbList.copyOf(verbList.size * 2)
        verbList[verbCount++] = verb.toByte()
        while (coordCount + values.size > coordList.size) coordList = coordList.copyOf(coordList.size * 2)
        values.copyInto(coordList, coordCount)
        coordCount += values.size
    }

    fun moveTo(x: Float, y: Float) = add(0, x, y)
    fun lineTo(x: Float, y: Float) = add(1, x, y)
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) = add(2, x1, y1, x2, y2, x, y)
    fun close() = add(3)

    fun rect(x: Float, y: Float, w: Float, h: Float) {
        moveTo(x, y); lineTo(x + w, y); lineTo(x + w, y + h); lineTo(x, y + h); close()
    }

    fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
        val k = r * KAPPA
        moveTo(x + r, y)
        lineTo(x + w - r, y); cubicTo(x + w - r + k, y, x + w, y + r - k, x + w, y + r)
        lineTo(x + w, y + h - r); cubicTo(x + w, y + h - r + k, x + w - r + k, y + h, x + w - r, y + h)
        lineTo(x + r, y + h); cubicTo(x + r - k, y + h, x, y + h - r + k, x, y + h - r)
        lineTo(x, y + r); cubicTo(x, y + r - k, x + r - k, y, x + r, y)
        close()
    }

    fun circle(cx: Float, cy: Float, r: Float) = roundRect(cx - r, cy - r, 2 * r, 2 * r, r)

    /** Calls the matching function for each verb, in order. */
    inline fun replay(move: (Float, Float) -> Unit, line: (Float, Float) -> Unit, cubic: (Float, Float, Float, Float, Float, Float) -> Unit, close: () -> Unit) {
        var c = 0
        val v = verbs
        val p = coords
        for (i in 0 until verbCount) {
            when (v[i].toInt()) {
                0 -> { move(p[c], p[c + 1]); c += 2 }
                1 -> { line(p[c], p[c + 1]); c += 2 }
                2 -> { cubic(p[c], p[c + 1], p[c + 2], p[c + 3], p[c + 4], p[c + 5]); c += 6 }
                else -> close()
            }
        }
    }

    private companion object {
        const val KAPPA = 0.5522848f
    }
}

/**
 * What a platform PDF writer offers the practice sheet (MED-092): Android's PdfDocument, iOS's
 * UIGraphicsPDFRenderer. Every length is in millimetres from the page's top-left corner, y down;
 * text sizes are in points. Colours are 0xAARRGGBB.
 */
interface SheetCanvas {
    fun beginPage()
    fun endPage()
    fun fill(path: SheetPath, color: Long, alpha: Float = 1f, evenOdd: Boolean = false)
    fun stroke(path: SheetPath, color: Long, width: Float, dash: FloatArray? = null, round: Boolean = false)
    /** [text] with its baseline at [baseline]. Han characters never reach it (they are drawn from strokes). */
    fun text(x: Float, baseline: Float, text: String, font: SheetFont, sizePt: Float, color: Long)
    fun textWidth(text: String, font: SheetFont, sizePt: Float): Float
    /** The font's ascent per point of size, in points (positive). */
    fun ascent(font: SheetFont): Float
    /** The font's descent per point of size, in points (negative). */
    fun descent(font: SheetFont): Float
    /** A link over the rectangle, where the format has them. */
    fun link(url: String, x: Float, y: Float, w: Float, h: Float) {}
}
