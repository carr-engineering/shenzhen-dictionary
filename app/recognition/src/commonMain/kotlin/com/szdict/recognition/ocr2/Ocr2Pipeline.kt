package com.szdict.recognition.ocr2

import com.szdict.recognition.OcrAlt
import com.szdict.recognition.OcrChar
import com.szdict.recognition.OcrImage
import com.szdict.recognition.OcrLine
import com.szdict.recognition.OcrResult
import com.szdict.recognition.Point
import com.szdict.recognition.Quad
import com.szdict.recognition.ocr.Box
import com.szdict.recognition.ocr.Geometry
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Image OCR with the PP-OCRv4 mobile detector, the PP-OCR orientation classifier and the PP-OCRv6
 * Small recogniser: a Kotlin port of the pipeline that was evaluated (RapidOCR 3.10 driven by
 * `ocr-baseline/tools/benchmark_models.py`, profile "v4"), extended to the app's contract.
 *
 *  1. The image is padded above and below when it is very flat, and enlarged for the detector so
 *     that its shorter side has 736 pixels, by at most a factor of two (sides rounded to multiples of 32).
 *  2. [DbPostProcess] turns the detector's probability map into line boxes.
 *  3. Every box is cut out with a perspective transform at its own size; a crop at least 1.5 times
 *     taller than wide is turned a quarter counter-clockwise, so a vertical column reads left to right.
 *  4. The classifier turns lines that are upside down.
 *  5. The recogniser reads each line on its own, 48 pixels high, [Ocr2Nets.parallelLines] at a time;
 *     lines with a mean character probability under 0.5 are dropped.
 *  6. [CtcAlternatives] gives every character its alternatives and [CharSpans] its extent in the
 *     crop, which is mapped back to the image through the crop's transform.
 *
 * Differences from the reference: a line has only a few columns of padding instead of being padded to
 * the widest of six and at least 320 pixels (the labelled set scores the same, recognition takes about
 * 40 % less time); lines that bend are flattened ([CurvedLine]); regions of joined rows and columns
 * are taken apart ([TangledRegion]); a line the classifier turned but that reads badly is read upright
 * as well; a board set in columns is listed by its columns ([ColumnGrid]); small images are enlarged by at most
 * a factor of two (see [Ocr2Options.detectorMaxGrow]); and, without effect on any reading, character boxes of lines the
 * classifier turned are turned with them (the reference leaves them mirrored), boxes are not
 * truncated to whole pixels, whitespace gets a box, and lines are listed in the app's reading order
 * (columns of a page left to right, rows top to bottom, then vertical columns right to left).
 */
internal class Ocr2Pipeline(
    private val nets: Ocr2Nets,
    /** The recogniser's symbols in class order, without the blank (class 0) and the final space class. */
    labels: List<String>,
    private val options: Ocr2Options = Ocr2Options(),
) {
    /** Milliseconds spent per stage in the last [recognize] call (diagnostics). */
    val timings = LinkedHashMap<String, Double>()

    /** Texts by class index. */
    private val symbols: Array<String> = Array(labels.size + 2) { if (it == 0) "" else if (it <= labels.size) labels[it - 1] else " " }

    private inline fun <T> timed(stage: String, block: () -> T): T {
        val mark = kotlin.time.TimeSource.Monotonic.markNow()
        try {
            return block()
        } finally {
            timings[stage] = (timings[stage] ?: 0.0) + mark.elapsedNow().inWholeMicroseconds / 1000.0
        }
    }

    private class Crop(
        val box: TextBox,
        /** The crop as the recogniser sees it. */
        var image: BgrImage,
        /** Crop (before any turn) to detector-image coordinates. */
        val toImage: CropMap,
        /** Width of the crop before any turn. */
        val cutWidth: Int,
        /** Turned a quarter counter-clockwise because it was tall. */
        val tall: Boolean,
        /** Turned by 180 degrees by the classifier. */
        var flipped: Boolean = false,
        /** Null until read, and for a line in which nothing was read. */
        var reading: Reading? = null,
    )

    private class Reading(val symbols: List<Symbol>, val frames: Int, val aspect: Double, val tensorAspect: Double) {
        val probability: Double = symbols.sumOf { it.probability.toDouble() } / symbols.size
    }

    /**
     * @param onPartial receives everything read so far, in reading order, at intervals while lines are
     *   being read. Called from the coroutine that runs this function.
     * @param checkpoint called between stages and lines; throw from it to cancel.
     */
    suspend fun recognize(image: OcrImage, onPartial: ((OcrResult) -> Unit)? = null, checkpoint: () -> Unit = {}): OcrResult {
        timings.clear()
        var page = timed("prepare") { BgrImage.fromArgb(image) }
        val longest = max(page.width, page.height)
        if (longest > options.maxSide) {
            val shrink = options.maxSide.toDouble() / longest
            page = timed("prepare") { page.resize(max(1, (page.width * shrink).roundToInt()), max(1, (page.height * shrink).roundToInt())) }
        }
        // Tiny images are enlarged; coordinates are scaled back by these ratios.
        var ratioX = 1.0
        var ratioY = 1.0
        if (min(page.width, page.height) < options.minSide) {
            val grow = options.minSide.toDouble() / min(page.width, page.height)
            val w = roundTo32((page.width * grow).toInt())
            val h = roundTo32((page.height * grow).toInt())
            if (w <= 0 || h <= 0) return OcrResult(image.width, image.height, emptyList())
            ratioX = page.width.toDouble() / w
            ratioY = page.height.toDouble() / h
            page = timed("prepare") { page.resize(w, h) }
        }
        val originalWidth = page.width * ratioX
        val originalHeight = page.height * ratioY
        // A very flat image is padded so that the detector sees its text at a workable height.
        var padding = 0
        if (page.height <= FLAT_HEIGHT || page.width.toDouble() / page.height > FLAT_ASPECT) {
            padding = abs(max((page.width / FLAT_ASPECT).toInt(), FLAT_HEIGHT) * 2 - page.height) / 2
            page = timed("prepare") { page.padVertically(padding) }
        }
        checkpoint()

        var lastReport = kotlin.time.TimeSource.Monotonic.markNow()
        fun report(crops: List<Crop>, final: Boolean): OcrResult {
            fun layout(crops: List<Crop>, boardOnly: Boolean) = layout(image, page, crops, ratioX, ratioY, originalWidth, originalHeight, padding, boardOnly)
            // The rows across a board set in columns read well too, but they are not its lines: a board stays as first found.
            val first = crops.filterNot { it.box.again }
            val result = (if (first.size < crops.size) layout(first, boardOnly = true) else null) ?: layout(chosen(crops), boardOnly = false)!!
            if (!final && result.lines.isNotEmpty()) onPartial?.invoke(result)
            lastReport = kotlin.time.TimeSource.Monotonic.markNow()
            return result
        }
        val crops = detect(page, checkpoint).let { boxes -> timed("crop") { boxes.map { cut(page, it) } } }
        checkpoint()
        if (options.classify) classify(crops, checkpoint)
        read(crops, checkpoint) {
            if (onPartial != null && lastReport.elapsedNow().inWholeMilliseconds >= options.reportEveryMs) report(crops, final = false)
        }
        return report(crops, final = true)
    }

    /** Whether a line was read with enough confidence to be reported. */
    private fun accepted(crop: Crop): Boolean {
        val reading = crop.reading ?: return false
        return reading.probability >= (if (crop.box.part) options.partScore else options.textScore) && reading.symbols.any { symbols[it.label].isNotBlank() }
    }

    /** The lines of [crops] that were read, in image coordinates and reading order; null when only a board set in columns is wanted and there is none. */
    private fun layout(
        image: OcrImage, page: BgrImage, crops: List<Crop>,
        ratioX: Double, ratioY: Double, originalWidth: Double, originalHeight: Double, padding: Int, boardOnly: Boolean,
    ): OcrResult? {
        val scaleX = ratioX * image.width / originalWidth
        val scaleY = ratioY * image.height / originalHeight
        val horizontal = ArrayList<OcrLine>()
        // Lines taken out of a tangle, which may be a piece of a glyph that another line has whole.
        val parts = HashSet<OcrLine>()
        val vertical = ArrayList<OcrLine>()
        timed("layout") {
            for (crop in crops) {
                if (!accepted(crop)) continue
                val reading = crop.reading!!
                val texts = reading.symbols.map { symbols[it.label] }
                val spans = CharSpans.compute(
                    texts,
                    IntArray(reading.symbols.size) { reading.symbols[it].frame },
                    reading.frames * reading.aspect / reading.tensorAspect,
                    crop.image.width,
                )
                val point = DoubleArray(2)
                fun toPage(x: Double, y: Double): Point {
                    var cx = x
                    var cy = y
                    if (crop.flipped) { cx = crop.image.width - cx; cy = crop.image.height - cy }
                    if (crop.tall) { val t = cx; cx = crop.cutWidth - cy; cy = t }
                    crop.toImage.apply(cx, cy, point)
                    return Point((point[0] * scaleX).toFloat(), ((point[1] - padding) * scaleY).toFloat())
                }
                val height = crop.image.height.toDouble()
                val chars = reading.symbols.mapIndexed { i, symbol ->
                    val l = spans[i][0]
                    val r = spans[i][1]
                    // Upright glyphs of a column lie on their left side in the turned crop.
                    val quad = if (crop.tall) Quad(toPage(l, height), toPage(l, 0.0), toPage(r, 0.0), toPage(r, height))
                    else Quad(toPage(l, 0.0), toPage(r, 0.0), toPage(r, height), toPage(l, height))
                    // Whitespace is not a reading to offer for a glyph.
                    val candidates = symbol.labels.indices.filter { it == 0 || !symbols[symbol.labels[it]].isBlank() }.take(options.alternatives)
                    OcrChar(
                        text = texts[i],
                        box = quad,
                        confidence = symbol.scores[0],
                        alternatives = candidates.map { OcrAlt(symbols[symbol.labels[it]], symbol.scores[it]) },
                    )
                }
                val p = crop.box.points
                fun corner(i: Int): Point {
                    val x = (p[i * 2] * ratioX).coerceIn(0.0, originalWidth)
                    val y = ((p[i * 2 + 1] - padding) * ratioY).coerceIn(0.0, originalHeight)
                    return Point((x * image.width / originalWidth).toFloat(), (y * image.height / originalHeight).toFloat())
                }
                val quad = if (crop.flipped) Quad(corner(2), corner(3), corner(0), corner(1)) else Quad(corner(0), corner(1), corner(2), corner(3))
                val outline = crop.box.curve?.let { curve ->
                    val w = curve.width.toDouble()
                    val points = (0..OUTLINE_STEPS).map { toPage(w * it / OUTLINE_STEPS, 0.0) } +
                        (OUTLINE_STEPS downTo 0).map { toPage(w * it / OUTLINE_STEPS, height) }
                    points.map { Point(it.x.coerceIn(0f, image.width.toFloat()), it.y.coerceIn(0f, image.height.toFloat())) }
                }
                val line = OcrLine(texts.joinToString(""), quad, chars, vertical = crop.tall, outline = outline.orEmpty())
                (if (crop.tall) vertical else horizontal).add(line)
                if (crop.box.part) parts.add(line)
            }
        }
        for (line in parts) {
            val lines = if (line.vertical) vertical else horizontal
            if (repeats(line, horizontal + vertical)) lines.remove(line)
        }
        // Ordered by the lines' own extents (length x thickness about the centre), so that the rows
        // of a tilted page do not overlap as their upright bounding boxes would. (A column's quad is in
        // image order, so this holds for both kinds.)
        fun bounds(line: OcrLine): Box {
            val q = line.box
            // A line that bends is as thick as its band, not as the rectangle around it.
            if (line.outline.isNotEmpty()) {
                val n = line.outline.size / 2
                val cx = line.outline.sumOf { it.x.toDouble() } / line.outline.size
                val cy = line.outline.sumOf { it.y.toDouble() } / line.outline.size
                val along = hypot(q.topRight.x - q.topLeft.x, q.topRight.y - q.topLeft.y) / 2.0
                val a = line.outline[n / 2]
                val b = line.outline[line.outline.size - 1 - n / 2]
                val across = hypot(a.x - b.x, a.y - b.y) / 2.0
                return Box(cx - along, cy - across, cx + along, cy + across)
            }
            val c = q.center
            val along = hypot(q.topRight.x - q.topLeft.x, q.topRight.y - q.topLeft.y) / 2.0
            val across = hypot(q.bottomLeft.x - q.topLeft.x, q.bottomLeft.y - q.topLeft.y) / 2.0
            return Box(c.x - along, c.y - across, c.x + along, c.y + across)
        }
        val grid = if (options.columns) ColumnGrid.find(horizontal + vertical) else null
        if (boardOnly && grid == null) return null
        val across = grid?.rest?.filterNot { it.vertical } ?: horizontal
        val down = grid?.rest?.filter { it.vertical } ?: vertical
        return OcrResult(image.width, image.height, Geometry.readingOrder(across, false, ::bounds) + grid?.columns.orEmpty() + Geometry.readingOrder(down, true, ::bounds))
    }

    /** Whether every character of [line] lies within a character of another line that is larger or, at the same size, surer, or repeats part of a longer line. */
    private fun repeats(line: OcrLine, lines: List<OcrLine>): Boolean {
        fun size(c: OcrChar): Double {
            val q = c.box
            return min(hypot(q.topRight.x - q.topLeft.x, q.topRight.y - q.topLeft.y), hypot(q.bottomLeft.x - q.topLeft.x, q.bottomLeft.y - q.topLeft.y)).toDouble()
        }
        return line.chars.all { c ->
            val centre = c.box.center
            lines.any { other ->
                other !== line && (
                    other.chars.any { it.box.contains(centre.x, centre.y) && size(it) * it.confidence > size(c) * c.confidence } ||
                        // The same glyphs again, in a line that has more of them.
                        other.chars.size > line.chars.size && other.box.contains(centre.x, centre.y) && other.chars.any { it.text == c.text }
                    )
            }
        }
    }

    private suspend fun detect(page: BgrImage, checkpoint: () -> Unit): List<TextBox> {
        val shorter = min(page.width, page.height)
        val longer = max(page.width, page.height)
        val grow = when {
            shorter < options.detectorMinSide -> min(options.detectorMinSide.toDouble() / shorter, options.detectorMaxGrow)
            longer > options.detectorMaxSide -> options.detectorMaxSide.toDouble() / longer
            else -> 1.0
        }
        val width = roundTo32((page.width * grow).toInt())
        val height = roundTo32((page.height * grow).toInt())
        if (width <= 0 || height <= 0) return emptyList()
        val input = timed("prepare") { page.resize(width, height) }
        val canvas = nets.detectorCanvas(height, width)
        val map = if (canvas == null || canvas == height to width) {
            timed("detect") { nets.detect(height, width) { fill(it, input, 0, width, DETECTOR_TABLES) } }
        } else {
            val (h, w) = canvas
            val filled = timed("prepare") { onCanvas(input, w, h) }
            val all = timed("detect") { nets.detect(h, w) { fill(it, filled, 0, w, DETECTOR_TABLES) } }
            FloatArray(width * height).also { for (y in 0 until height) all.copyInto(it, y * width, y * w, y * w + width) }
        }
        val (boxes, regions) = timed("boxes") {
            val regions = ArrayList<IntArray>()
            val boxes = DbPostProcess.boxes(
                map, width, height, page.width, page.height,
                options.pixelThreshold, options.boxThreshold, options.unclipRatio, options.maxCandidates, options.curves, options.tangles, regions,
            )
            boxes to regions
        }
        if (!options.again || regions.isEmpty()) return boxes
        val more = ArrayList<TextBox>()
        for (i in regions.indices.sortedByDescending { regions[it].size }.take(options.maxLooks)) {
            checkpoint()
            val look = timed("boxes") { SecondLook.at(regions[i], page.width.toDouble() / width, page.height.toDouble() / height, boxes.filter { it.tangle != i }) } ?: continue
            for (box in lookAgain(page, look, i)) {
                // A longer line than the one found first is kept: that one may be a piece of it.
                fun repeated(other: TextBox) = other.tangle != i && SecondLook.alike(box.points, other.points) && (
                    SecondLook.share(box.points, other.points) >= REPEATED ||
                        SecondLook.share(other.points, box.points) >= REPEATED &&
                        DbPostProcess.distance(box.points, 0, 1) < LONGER * DbPostProcess.distance(other.points, 0, 1)
                    )
                if (boxes.none(::repeated) && more.none(::repeated)) more.add(box)
            }
        }
        return boxes + more
    }

    /** The lines in one region of [page], looked at by itself; once more with more of the page around it when one is cut off. */
    private suspend fun lookAgain(page: BgrImage, first: SecondLook, region: Int): List<TextBox> {
        var look = first
        var boxes = boxes(page, look)
        if (boxes.any { look.cutOff(it.points) }) {
            look.wider(boxes.map { it.points })?.let { look = it; boxes = boxes(page, it) }
        }
        return boxes.filterNot { look.cutOff(it.points) }.map { TextBox(look.toPage(it.points), it.score, part = true, tangle = region, again = true) }
    }

    private suspend fun boxes(page: BgrImage, look: SecondLook): List<TextBox> {
        val input = timed("prepare") { look.cut(page) }
        val map = timed("detect again") { nets.detect(look.height, look.width) { fill(it, input, 0, look.width, DETECTOR_TABLES) } }
        return timed("boxes") {
            DbPostProcess.boxes(
                map, look.width, look.height, look.pageWidth, look.pageHeight,
                options.pixelThreshold, options.boxThreshold, options.unclipRatio, options.maxCandidates, curves = false, tangles = false,
            )
        }
    }

    /**
     * The crops to report: of every region looked at twice, the lines of the first look unless
     * the second read clearly more: characters, each counted by its certainty.
     */
    private fun chosen(crops: List<Crop>): List<Crop> {
        val again = crops.filter { it.box.again }.groupBy { it.box.tangle }
        if (again.isEmpty()) return crops
        fun worth(lines: List<Crop>) = lines.filter(::accepted).sumOf { crop ->
            crop.reading!!.symbols.sumOf { if (symbols[it.label].isBlank()) 0.0 else it.probability.toDouble() }
        }
        val dropped = HashSet<Crop>()
        for ((region, second) in again) {
            // A line the first look found only in part belongs to that look.
            val first = crops.filter { a ->
                !a.box.again && (a.box.tangle == region || !a.box.part && second.any { b ->
                    accepted(b) && SecondLook.alike(a.box.points, b.box.points) && SecondLook.share(a.box.points, b.box.points) >= REPEATED
                })
            }
            dropped.addAll(if (worth(second) >= worth(first) + CLEARLY) first else second)
        }
        return crops.filter { it !in dropped }
    }

    private fun cut(page: BgrImage, box: TextBox): Crop {
        box.curve?.let { return Crop(box, page.warp(it), it, it.width, tall = false) }
        val p = box.points
        val width = max(DbPostProcess.distance(p, 0, 1), DbPostProcess.distance(p, 2, 3)).toInt().coerceAtLeast(1)
        val height = max(DbPostProcess.distance(p, 0, 3), DbPostProcess.distance(p, 1, 2)).toInt().coerceAtLeast(1)
        val toImage = Homography.toRectangle(p, width.toDouble(), height.toDouble()).inverse()
        val image = page.warp(toImage, width, height)
        val tall = height.toDouble() / width >= TALL
        return Crop(box, if (tall) image.rotate90() else image, toImage, width, tall)
    }

    private fun aspect(image: BgrImage): Double = image.width / image.height.toDouble()

    private suspend fun classify(crops: List<Crop>, checkpoint: () -> Unit) {
        val order = crops.indices.sortedBy { aspect(crops[it].image) }
        for (start in order.indices step options.batch) {
            checkpoint()
            val batch = order.subList(start, min(order.size, start + options.batch))
            val scores = timed("classify") {
                nets.classify(batch.size) { sink ->
                    for ((n, index) in batch.withIndex()) {
                        val image = crops[index].image
                        val width = min(CLASSIFIER_WIDTH, ceil(LINE_HEIGHT * aspect(image)).toInt()).coerceAtLeast(1)
                        fill(sink, image.resize(width, LINE_HEIGHT), n * 3 * LINE_HEIGHT * CLASSIFIER_WIDTH, CLASSIFIER_WIDTH, LINE_TABLES)
                    }
                }
            }
            for ((n, index) in batch.withIndex()) {
                val turned = scores[n * 2 + 1]
                if (turned > scores[n * 2] && turned > options.classifierThreshold) {
                    val crop = crops[index]
                    crop.image = crop.image.rotate180()
                    crop.flipped = true
                }
            }
        }
    }

    /**
     * Reads [crops], [Ocr2Nets.parallelLines] at a time and the longest first, so that no long line is
     * left running alone at the end. [onRead] follows every line, in the caller's coroutine.
     */
    private suspend fun read(crops: List<Crop>, checkpoint: () -> Unit, onRead: () -> Unit) {
        val order = crops.sortedByDescending { aspect(it.image) }
        timed("recognise") {
            val workers = min(nets.parallelLines, order.size)
            if (workers <= 1) {
                for (crop in order) {
                    checkpoint()
                    readUpright(crop)
                    onRead()
                }
            } else coroutineScope {
                val todo = Channel<Crop>(order.size)
                for (crop in order) todo.trySend(crop)
                todo.close()
                val done = Channel<Unit>(order.size)
                repeat(workers) {
                    launch(Dispatchers.Default) { for (crop in todo) done.send(readUpright(crop)) }
                }
                repeat(order.size) {
                    done.receive()
                    checkpoint()
                    onRead()
                }
            }
        }
    }

    /**
     * Reads [crop]. The classifier sees a long line squeezed to four times its height and then takes
     * some upright ones for turned, so a turned line that reads badly is read the other way as well.
     */
    private suspend fun readUpright(crop: Crop) {
        val turned = read(crop.image)
        crop.reading = turned
        if (!crop.flipped || (turned?.probability ?: 0.0) >= SURE) return
        val image = crop.image.rotate180()
        val upright = read(image) ?: return
        if (turned != null && turned.probability >= upright.probability) return
        crop.image = image
        crop.flipped = false
        crop.reading = upright
    }

    private suspend fun read(image: BgrImage): Reading? {
        val lineWidth = ceil(LINE_HEIGHT * aspect(image)).toInt().coerceAtLeast(1)
        // Whole output frames, and room for the recogniser to see that the line ends.
        val width = ((lineWidth + FRAME - 1) / FRAME * FRAME + LINE_MARGIN).coerceAtLeast(MIN_LINE_WIDTH)
        val output = nets.recognize(1, width) { sink -> fill(sink, image.resize(lineWidth, LINE_HEIGHT), 0, width, LINE_TABLES) }
        val decoded = CtcAlternatives.decode(output.data, 0, output.frames, output.classes, options.alternatives + WHITESPACE_CLASSES)
        return if (decoded.isEmpty()) null else Reading(decoded, output.frames, aspect(image), width / LINE_HEIGHT.toDouble())
    }

    /**
     * Writes [image] as three normalised planes (B, G, R) into a tensor whose rows are [rowWidth]
     * wide, starting at [offset]; columns beyond the image keep the tensor's zeros.
     */
    private fun fill(sink: FloatSink, image: BgrImage, offset: Int, rowWidth: Int, tables: Array<FloatArray>) {
        val row = FloatArray(image.width)
        val data = image.data
        for (channel in 0 until 3) {
            val table = tables[channel]
            val plane = offset + channel * image.height * rowWidth
            for (y in 0 until image.height) {
                var p = y * image.width * 3 + channel
                for (x in 0 until image.width) {
                    row[x] = table[data[p].toInt() and 0xFF]
                    p += 3
                }
                sink.put(plane + y * rowWidth, row, image.width)
            }
        }
    }

    /**
     * [image] in the top left corner of a larger one, continued as its mirror image. The detector
     * weighs its features by their mean over the whole input: an empty border would weaken faint text,
     * a mirrored one keeps the mean.
     */
    private fun onCanvas(image: BgrImage, width: Int, height: Int): BgrImage {
        val out = ByteArray(width * height * 3)
        fun mirrored(i: Int, n: Int): Int = (i % (2 * n)).let { if (it < n) it else 2 * n - 1 - it }
        for (y in 0 until height) {
            val from = mirrored(y, image.height) * image.width * 3
            val to = y * width * 3
            image.data.copyInto(out, to, from, from + image.width * 3)
            for (x in image.width until width) {
                val source = from + mirrored(x, image.width) * 3
                for (c in 0 until 3) out[to + x * 3 + c] = image.data[source + c]
            }
        }
        return BgrImage(width, height, out)
    }

    private companion object {
        const val LINE_HEIGHT = 48
        /** Two boxes show the same line when this share of one lies within the other. */
        const val REPEATED = 0.5
        /** A line at least this many times as long as one found first is not a repetition of it. */
        const val LONGER = 1.3
        /** What the second look at a region must read more than the first, in characters. */
        const val CLEARLY = 0.5
        /** Input columns per output frame of the recogniser. */
        const val FRAME = 8
        /** Empty columns after a line. */
        const val LINE_MARGIN = 16
        const val MIN_LINE_WIDTH = 48
        const val CLASSIFIER_WIDTH = 192
        const val TALL = 1.5
        /** Mean character probability from which a line the classifier turned is not read the other way as well. */
        const val SURE = 0.9
        /** Points of a bent line's outline along each edge, less one. */
        const val OUTLINE_STEPS = 16
        const val FLAT_HEIGHT = 30
        const val FLAT_ASPECT = 8.0

        /** Whitespace symbols of the recogniser (space, ideographic space): decoded on top of the alternatives wanted, then left out. */
        const val WHITESPACE_CLASSES = 2

        /** Nearest multiple of 32, halves to the even multiple. */
        fun roundTo32(v: Int): Int = (round(v / 32.0) * 32).toInt()

        /** The detector's input normalisation: ImageNet mean and deviation applied to B, G, R in that order. */
        val DETECTOR_TABLES: Array<FloatArray> = run {
            val mean = doubleArrayOf(0.485, 0.456, 0.406)
            val deviation = doubleArrayOf(0.229, 0.224, 0.225)
            Array(3) { c -> FloatArray(256) { ((it * (1 / 255.0) - mean[c]) / deviation[c]).toFloat() } }
        }

        /** The classifier's and the recogniser's input range, -1 to 1. */
        val LINE_TABLES: Array<FloatArray> = FloatArray(256) { (it / 255f - 0.5f) / 0.5f }.let { arrayOf(it, it, it) }
    }
}
