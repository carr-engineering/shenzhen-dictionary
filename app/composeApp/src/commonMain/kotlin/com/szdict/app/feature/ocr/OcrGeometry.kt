package com.szdict.app.feature.ocr

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.szdict.recognition.OcrChar
import com.szdict.recognition.OcrLine
import com.szdict.recognition.Quad
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** A recognised symbol: index of its line and of the symbol within the line (stable under corrections). */
data class CharRef(val line: Int, val char: Int)

private fun isBlank(codePoint: Char) = codePoint == ' ' || codePoint == '\t' || codePoint == '\r' || codePoint == '\n' || codePoint == '　'

/** UTF-16 offset inside [text] of its first non-whitespace code point, or null (CAM-065). */
fun firstSelectableOffset(text: String): Int? {
    for (i in text.indices) if (!isBlank(text[i])) return i
    return null
}

/** A symbol without usable geometry is ignored for hit-testing (CAM-122). */
fun Quad.hasArea(): Boolean {
    val p = points
    var twiceArea = 0f
    for (i in 0 until 4) {
        val a = p[i]
        val b = p[(i + 1) % 4]
        twiceArea += a.x * b.y - b.x * a.y
    }
    return abs(twiceArea) > 1e-3f
}

/** Whether ([x], [y]) lies on the line: inside its outline when it bends, its box otherwise. */
fun OcrLine.covers(x: Float, y: Float): Boolean {
    if (outline.isEmpty()) return box.hasArea() && box.contains(x, y)
    var inside = false
    var previous = outline.last()
    for (p in outline) {
        if ((p.y > y) != (previous.y > y) && x < (previous.x - p.x) * (y - p.y) / (previous.y - p.y) + p.x) inside = !inside
        previous = p
    }
    return inside
}

/** Whether at least half of [other]'s symbols lie on this line. */
fun OcrLine.coversMostOf(other: OcrLine): Boolean =
    other.chars.count { c -> c.box.center.let { covers(it.x, it.y) } } * 2 >= other.chars.size

/**
 * The selectable symbol at ([x], [y]) in image pixels (CAM-065): a point inside a symbol's quad
 * wins at once (convex containment with the quad's own winding, so rotated text works); otherwise
 * the nearest symbol centre within [slop] image pixels; whitespace-only symbols are never returned.
 */
fun hitTestChar(lines: List<OcrLine>, x: Float, y: Float, slop: Float): CharRef? {
    var nearest: CharRef? = null
    var nearestDistance = slop
    for ((lineIndex, line) in lines.withIndex()) {
        for ((charIndex, char) in line.chars.withIndex()) {
            if (firstSelectableOffset(char.text) == null || !char.box.hasArea()) continue
            if (char.box.contains(x, y)) return CharRef(lineIndex, charIndex)
            val c = char.box.center
            val distance = sqrt((c.x - x) * (c.x - x) + (c.y - y) * (c.y - y))
            if (distance < nearestDistance) {
                nearestDistance = distance
                nearest = CharRef(lineIndex, charIndex)
            }
        }
    }
    return nearest
}

/** One glyph per line at the tap. A line covering the point may supply a near miss. */
internal fun tapCandidates(lines: List<OcrLine>, point: Offset, slop: Float): List<CharRef> {
    data class Hit(val ref: CharRef, val exact: Boolean, val distance: Float)

    val hits = lines.mapIndexedNotNull { lineIndex, line ->
        val coversPoint = line.covers(point.x, point.y)
        var nearest: Hit? = null
        for ((charIndex, char) in line.chars.withIndex()) {
            if (firstSelectableOffset(char.text) == null || !char.box.hasArea()) continue
            val ref = CharRef(lineIndex, charIndex)
            if (char.box.contains(point.x, point.y)) return@mapIndexedNotNull Hit(ref, true, 0f)
            if (!coversPoint) continue
            val center = char.box.center
            val distance = (Offset(center.x, center.y) - point).getDistance()
            if (distance < (nearest?.distance ?: slop)) nearest = Hit(ref, false, distance)
        }
        nearest
    }
    if (hits.size < 2) return listOfNotNull(hitTestChar(lines, point.x, point.y, slop))
    return hits.sortedWith(compareBy<Hit>({ !it.exact }, { it.distance }, { it.ref.line })).map { it.ref }
}

/** Keep the original hit order until the pointer leaves the overlap or the selection changes. */
internal class OcrTapCycle {
    private data class Run(
        val anchorInRoot: Offset,
        val anchorInImage: Offset,
        val viewport: ImageViewport,
        val candidates: List<CharRef>,
        val index: Int = 0,
    )

    private var run by mutableStateOf<Run?>(null)

    fun isActive(selected: CharRef?): Boolean = run?.let { it.candidates[it.index] == selected } == true

    fun repeats(
        selected: CharRef?,
        tap: Offset,
        tapInRoot: Offset,
        candidates: List<CharRef>,
        viewport: ImageViewport,
        zoom: Float,
        translation: Offset,
        radius: Float,
    ): Boolean {
        val previous = run ?: return false
        if (!isActive(selected)) return false
        val projected = viewport.toView(previous.anchorInImage, zoom, translation)
        val sameCandidates = candidates.size == previous.candidates.size && candidates.containsAll(previous.candidates)
        // Opening the sheet can shrink or re-fit the viewer. Accept the initial screen spot as well.
        return (sameCandidates && (tap - projected).getDistance() <= radius) ||
            (viewport !== previous.viewport && (tapInRoot - previous.anchorInRoot).getDistance() <= radius)
    }

    fun start(tapInRoot: Offset, point: Offset, viewport: ImageViewport, candidates: List<CharRef>): CharRef? {
        run = if (candidates.size > 1) Run(tapInRoot, point, viewport, candidates) else null
        return candidates.firstOrNull()
    }

    fun advance(selected: CharRef?): CharRef? {
        val previous = run ?: return null
        if (!isActive(selected)) return null
        val index = (previous.index + 1) % previous.candidates.size
        run = previous.copy(index = index)
        return previous.candidates[index]
    }

    fun reset() { run = null }
}

/** Keep the line aligned with its original top edge and clear of the selected glyph's outline. */
internal fun paddedLineOutline(line: List<Offset>, glyph: Rect, gap: Float): List<Offset> {
    val edge = line[1] - line[0]
    val length = edge.getDistance()
    val across = if (length > 0f) edge / length else Offset(1f, 0f)
    val down = Offset(-across.y, across.x)
    val enclosing = line + listOf(glyph.topLeft, glyph.topRight, glyph.bottomRight, glyph.bottomLeft)
    fun Offset.project(axis: Offset) = x * axis.x + y * axis.y
    val left = enclosing.minOf { it.project(across) } - gap
    val right = enclosing.maxOf { it.project(across) } + gap
    val top = enclosing.minOf { it.project(down) } - gap
    val bottom = enclosing.maxOf { it.project(down) } + gap
    return listOf(
        across * left + down * top,
        across * right + down * top,
        across * right + down * bottom,
        across * left + down * bottom,
    )
}

/** The [outline] of a line that bends (upper edge, then back along the lower one), [gap] wider on every side. */
internal fun paddedCurveOutline(outline: List<Offset>, gap: Float): List<Offset> {
    val n = outline.size / 2
    fun unit(o: Offset) = o.getDistance().let { if (it > 0f) o / it else Offset.Zero }
    val upper = ArrayList<Offset>(n)
    val lower = ArrayList<Offset>(n)
    for (i in 0 until n) {
        val top = outline[i]
        val bottom = outline[outline.size - 1 - i]
        val up = unit(top - bottom) * gap
        val end = when (i) {
            0 -> unit(outline[0] - outline[1]) * gap
            n - 1 -> unit(outline[n - 1] - outline[n - 2]) * gap
            else -> Offset.Zero
        }
        upper += top + up + end
        lower += bottom - up + end
    }
    return upper + lower.asReversed()
}

/**
 * A character whose runner-up reading is close to the best one: worth a second look, so the
 * overlay marks it. Scores are a ranking aid (8-bit logits), hence the generous margins.
 */
fun OcrChar.isUncertain(): Boolean {
    if (firstSelectableOffset(text) == null) return false
    val best = alternatives.getOrNull(0) ?: return false
    val second = alternatives.getOrNull(1) ?: return false
    return second.score >= 0.2f && second.score >= 0.5f * best.score
}

/**
 * The image view's coordinate chain (CAM-062…CAM-065):
 * image px --(fit scale s0, letterbox b)--> fit box px --(zoom z about the top-left, translation t)--> view px,
 * so an image point p lands at `(b + p·s0)·z + t`.
 */
class ImageViewport(val imageWidth: Int, val imageHeight: Int, val viewWidth: Float, val viewHeight: Float) {
    val valid: Boolean get() = imageWidth > 0 && imageHeight > 0 && viewWidth > 0f && viewHeight > 0f
    val fitScale: Float get() = if (!valid) 0f else min(viewWidth / imageWidth, viewHeight / imageHeight)
    val letterbox: Offset get() = Offset((viewWidth - imageWidth * fitScale) / 2f, (viewHeight - imageHeight * fitScale) / 2f)

    fun toView(image: Offset, zoom: Float, translation: Offset): Offset = (letterbox + image * fitScale) * zoom + translation

    fun toImage(view: Offset, zoom: Float, translation: Offset): Offset = ((view - translation) / zoom - letterbox) / fitScale

    /** Keeps the zoomed content covering the viewport: no rubber-band gaps (CAM-063). */
    fun clamp(translation: Offset, zoom: Float): Offset = Offset(
        translation.x.coerceIn(viewWidth * (1f - zoom), 0f),
        translation.y.coerceIn(viewHeight * (1f - zoom), 0f),
    )

    /** Pinch: the centroid stays under the fingers while the zoom changes, then the pan is applied. */
    fun transform(zoom: Float, translation: Offset, centroid: Offset, pan: Offset, factor: Float): Pair<Float, Offset> {
        val next = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val scaled = centroid - (centroid - translation) * (next / zoom)
        return next to clamp(scaled + pan, next)
    }

    /** Double-tap: 1x ↔ 2.5x toward the tapped point (CAM-064). */
    fun doubleTap(zoom: Float, tap: Offset): Pair<Float, Offset> =
        if (zoom > MIN_ZOOM) MIN_ZOOM to Offset.Zero
        else DOUBLE_TAP_ZOOM to clamp(tap * (1f - DOUBLE_TAP_ZOOM), DOUBLE_TAP_ZOOM)

    /** Translation that brings [image] to the viewport centre at [zoom], clamped (CAM-067). */
    fun centreOn(image: Offset, zoom: Float): Offset =
        clamp(Offset(viewWidth / 2f, viewHeight / 2f) - (letterbox + image * fitScale) * zoom, zoom)

    /** Preserve the zoomed centre when space changes, panning only enough to keep a selection visible. */
    internal fun translationAfterResize(
        previous: ImageViewport,
        zoom: Float,
        translation: Offset,
        selected: Offset?,
    ): Offset {
        if (!valid) return translation
        if (!previous.valid) return clamp(translation, zoom)
        val previousCentre = Offset(previous.viewWidth / 2f, previous.viewHeight / 2f)
        val centred = centreOn(previous.toImage(previousCentre, zoom, translation), zoom)
        if (selected == null) return centred
        val position = toView(selected, zoom, centred)
        val gap = min(viewWidth, viewHeight) * 0.08f
        val visible = Offset(position.x.coerceIn(gap, viewWidth - gap), position.y.coerceIn(gap, viewHeight - gap))
        return clamp(centred + visible - position, zoom)
    }

    /** Hit-test tolerance in image pixels for a constant on-screen [slopPx] (CAM-065). */
    fun slop(slopPx: Float, zoom: Float): Float = slopPx / (zoom * fitScale)

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 8f
        const val DOUBLE_TAP_ZOOM = 2.5f
    }
}
