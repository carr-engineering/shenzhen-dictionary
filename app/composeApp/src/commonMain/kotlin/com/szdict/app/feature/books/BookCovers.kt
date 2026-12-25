package com.szdict.app.feature.books

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

/** [bytes] as a picture no larger than [limit] on its longer side; null when they are no picture. */
internal fun decodePicture(bytes: ByteArray, limit: Int): ImageBitmap? {
    val full = try { bytes.decodeToImageBitmap() } catch (_: Throwable) { return null }
    val longest = maxOf(full.width, full.height)
    if (longest <= limit || longest == 0) return full
    val scale = limit.toFloat() / longest
    val size = IntSize((full.width * scale).roundToInt().coerceAtLeast(1), (full.height * scale).roundToInt().coerceAtLeast(1))
    val out = ImageBitmap(size.width, size.height)
    Canvas(out).drawImageRect(full, IntOffset.Zero, IntSize(full.width, full.height), IntOffset.Zero, size, Paint().apply { filterQuality = FilterQuality.Medium })
    return out
}

/** Cover pictures at the size the app shows, the last ones used. */
internal object BookCovers {
    private const val LIMIT = 900
    private const val KEPT = 24
    private val pictures = LinkedHashMap<String, ImageBitmap?>()

    fun cached(key: String): ImageBitmap? = pictures[key]

    fun forget(file: String) { pictures.keys.filter { it.startsWith("$file|") }.forEach { pictures.remove(it) } }

    suspend fun load(library: BookLibrary, book: BookRecord): ImageBitmap? {
        if (book.cover == CoverKind.TITLE) return null
        val key = key(book)
        if (key in pictures) return pictures[key]
        val bytes = library.coverBytes(book)
        val picture = withContext(Dispatchers.Default) { bytes?.let { decodePicture(it, LIMIT) } }
        pictures[key] = picture
        while (pictures.size > KEPT) pictures.remove(pictures.keys.first())
        return picture
    }

    fun key(book: BookRecord) = "${book.file}|${book.cover}"
}

/** The picture on [book]'s cover once it is read, or null. */
@Composable
internal fun rememberCover(library: BookLibrary, book: BookRecord): ImageBitmap? {
    val version = library.coverVersion
    var picture by remember(book.file, book.cover, version) { mutableStateOf(if (book.cover == CoverKind.TITLE) null else BookCovers.cached(BookCovers.key(book))) }
    LaunchedEffect(book.file, book.cover, version) { picture = BookCovers.load(library, book) }
    return picture
}

/**
 * Up to five colours of a cover (TXT-121), the most common first, each dark enough for white letters. Counted in
 * a coarse colour cube over a small copy of the picture.
 */
internal suspend fun coverColors(bytes: ByteArray): List<Int> = withContext(Dispatchers.Default) {
    val small = decodePicture(bytes, 64) ?: return@withContext emptyList()
    val pixels = IntArray(small.width * small.height)
    small.readPixels(pixels)
    paletteOf(pixels)
}

internal fun paletteOf(pixels: IntArray): List<Int> {
    class Box { var n = 0; var r = 0L; var g = 0L; var b = 0L }
    val boxes = HashMap<Int, Box>()
    for (p in pixels) {
        if (p ushr 24 < 128) continue
        val r = p shr 16 and 0xFF
        val g = p shr 8 and 0xFF
        val b = p and 0xFF
        val box = boxes.getOrPut((r shr 5 shl 6) or (g shr 5 shl 3) or (b shr 5)) { Box() }
        box.n++; box.r += r; box.g += g; box.b += b
    }
    val colors = boxes.values.map { x -> Triple((x.r / x.n).toInt(), (x.g / x.n).toInt(), (x.b / x.n).toInt()) to x.n }
        // A strong colour of a small part says more about a cover than its white paper.
        .sortedByDescending { (c, n) -> n * (0.25f + saturation(c)) }
    val out = ArrayList<Triple<Int, Int, Int>>()
    for ((c, _) in colors) {
        val dark = darkened(c)
        if (out.none { distance(it, dark) < 48 }) out += dark
        if (out.size == 5) break
    }
    return out.map { (r, g, b) -> (r shl 16) or (g shl 8) or b }
}

private fun saturation(c: Triple<Int, Int, Int>): Float {
    val hi = maxOf(c.first, c.second, c.third)
    return if (hi == 0) 0f else (hi - minOf(c.first, c.second, c.third)).toFloat() / hi
}

/** White text on it has a contrast of at least 4.5. */
private fun darkened(c: Triple<Int, Int, Int>): Triple<Int, Int, Int> {
    var k = 1f
    var x = c
    while (1.05f / (luminance(x) + 0.05f) < 5f && k > 0.05f) {
        k -= 0.05f
        x = Triple((c.first * k).toInt(), (c.second * k).toInt(), (c.third * k).toInt())
    }
    return x
}

private fun luminance(c: Triple<Int, Int, Int>): Float {
    fun part(v: Int): Float { val s = v / 255f; return if (s <= 0.03928f) s / 12.92f else kotlin.math.exp(2.4f * kotlin.math.ln((s + 0.055f) / 1.055f)) }
    return 0.2126f * part(c.first) + 0.7152f * part(c.second) + 0.0722f * part(c.third)
}

private fun distance(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Int =
    kotlin.math.abs(a.first - b.first) + kotlin.math.abs(a.second - b.second) + kotlin.math.abs(a.third - b.third)
