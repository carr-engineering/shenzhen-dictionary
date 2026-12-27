package com.szdict.recognition.ocr2

import com.szdict.recognition.OcrImage
import com.szdict.recognition.OcrLine
import com.szdict.recognition.OcrResult
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The pipeline's geometry and bookkeeping around scripted networks. */
class Ocr2PipelineTest {
    /** Scripted graphs complete immediately; actual suspension is controlled explicitly below. */
    private fun runImmediate(block: suspend () -> Unit) {
        var completion: Result<Unit>? = null
        block.startCoroutine(object : Continuation<Unit> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<Unit>) { completion = result }
        })
        checkNotNull(completion) { "Scripted test did not complete" }.getOrThrow()
    }

    private class Gate {
        private var pending: Continuation<Unit>? = null
        suspend fun await() = suspendCoroutine<Unit> { pending = it }
        fun release() {
            val continuation = checkNotNull(pending)
            pending = null
            continuation.resume(Unit)
        }
    }

    /**
     * Networks that "detect" the given kernels (x0, y0, x1, y1 in detector pixels, inclusive), call
     * every line upright or turned as [turned] says, and read "你好" then a space and "A" at fixed frames.
     */
    private class Scripted(val kernels: List<IntArray>, val turned: Boolean = false, val probability: Float = 0.9f) : Ocr2Nets {
        var detectorSize = 0 to 0
        val recogniserCalls = ArrayList<Pair<Int, Int>>()
        var closed = false

        private val sink = object : FloatSink {
            override fun put(offset: Int, source: FloatArray, count: Int) = Unit
        }

        override suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit): FloatArray {
            fill(sink)
            detectorSize = width to height
            return FloatArray(width * height) { i ->
                val x = i % width
                val y = i / width
                if (kernels.any { x in it[0]..it[2] && y in it[1]..it[3] }) 0.95f else 0.01f
            }
        }

        override suspend fun classify(batch: Int, fill: (FloatSink) -> Unit): FloatArray {
            fill(sink)
            return FloatArray(batch * 2) { if ((it % 2 == 1) == turned) 0.99f else 0.01f }
        }

        override suspend fun recognize(batch: Int, width: Int, fill: (FloatSink) -> Unit): RecognitionOutput {
            fill(sink)
            recogniserCalls.add(batch to width)
            val frames = width / 8
            val data = FloatArray(batch * frames * CLASSES)
            for (n in 0 until batch) for (t in 0 until frames) {
                val symbol = when (t) { 3 -> 1; 8 -> 2; 11 -> 4; 14 -> 3; else -> 0 }
                val base = (n * frames + t) * CLASSES
                // The rest of the mass: 60 % on another symbol, 40 % on the blank (all of it on a blank frame).
                data[base + symbol] = probability
                data[base + if (symbol == 1) 2 else 1] += (1f - probability) * 0.6f
                data[base] += (1f - probability) * 0.4f
            }
            return RecognitionOutput(data, frames, CLASSES)
        }

        override fun close() { closed = true }

        companion object { const val CLASSES = 5 }
    }

    // Classes: 0 blank, 1 你, 2 好, 3 A, 4 the space the pipeline appends.
    private val labels = listOf("你", "好", "A")

    private fun white(width: Int, height: Int) = OcrImage(width, height, IntArray(width * height) { -1 })

    private fun OcrLine.xs() = chars.map { it.box.center.x }
    private fun OcrLine.ys() = chars.map { it.box.center.y }

    @Test
    fun aLineIsReadWithBoxesInImageCoordinates() = runImmediate {
        val nets = Scripted(listOf(intArrayOf(100, 300, 499, 339)))
        val pipeline = Ocr2Pipeline(nets, labels)
        val result = pipeline.recognize(white(736, 736))
        assertEquals(736 to 736, nets.detectorSize)
        val line = result.lines.single()
        assertEquals("你好 A", line.text)
        assertEquals(false, line.vertical)
        // The 400 x 40 kernel grown by area x 1.5 / perimeter = 26.6 pixels.
        assertEquals(73f, line.box.topLeft.x, 1.5f)
        assertEquals(273f, line.box.topLeft.y, 1.5f)
        assertEquals(526f, line.box.bottomRight.x, 1.5f)
        assertEquals(366f, line.box.bottomRight.y, 1.5f)
        assertEquals(4, line.chars.size)
        assertEquals(line.xs().sorted(), line.xs())
        for (c in line.chars) {
            assertTrue(c.box.topLeft.x >= line.box.topLeft.x - 1 && c.box.topRight.x <= line.box.topRight.x + 1, "inside the line: ${c.box}")
            assertEquals(line.box.topLeft.y, c.box.topLeft.y, 1f)
            assertEquals(line.box.bottomLeft.y, c.box.bottomLeft.y, 1f)
            assertEquals(c.text, c.alternatives.first().text)
            assertEquals(c.confidence, c.alternatives.first().score)
        }
        // The line fills 453 / 93 x 48 = 234 columns, 29.2 frames of 8 (padded to 32):
        // frame 3 is centred 3.5 x 453 / 29.2 = 54 pixels into the line.
        assertEquals(73f + 54f, line.chars[0].box.center.x, 3f)
        assertEquals(listOf("你", "好"), line.chars[0].alternatives.take(2).map { it.text })
        // 0.9 of the frame's mass, 0.04 of which is the blank's.
        assertEquals(0.9f / 0.96f, line.chars[0].confidence, 1e-5f)
        assertEquals(0.06f / 0.96f, line.chars[0].alternatives[1].score, 1e-5f)
        // The space lies between its neighbours.
        assertEquals(" ", line.chars[2].text)
        assertTrue(line.chars[2].box.topLeft.x >= line.chars[1].box.topRight.x - 0.01f && line.chars[2].box.topRight.x <= line.chars[3].box.topLeft.x + 0.01f)
        assertEquals(listOf(1 to 256), nets.recogniserCalls) // 234 rounded up to whole frames, and 16
        assertTrue(pipeline.timings.keys.containsAll(listOf("detect", "classify", "recognise")))
    }

    @Test
    fun aTurnedLineKeepsItsGlyphRelativeCorners() = runImmediate {
        val result = Ocr2Pipeline(Scripted(listOf(intArrayOf(100, 300, 499, 339)), turned = true), labels).recognize(white(736, 736))
        val line = result.lines.single()
        assertEquals("你好 A", line.text)
        // Read right to left in the image, the quad turned with the text.
        assertEquals(line.xs().sortedDescending(), line.xs())
        assertTrue(line.box.topLeft.x > line.box.bottomRight.x && line.box.topLeft.y > line.box.bottomRight.y)
        val first = line.chars.first().box
        assertTrue(first.topLeft.x > first.topRight.x && first.topLeft.y > first.bottomLeft.y)
        assertTrue(first.center.x > 400f)
    }

    @Test
    fun aTallBoxIsAColumnReadTopToBottom() = runImmediate {
        val result = Ocr2Pipeline(Scripted(listOf(intArrayOf(300, 100, 339, 499))), labels).recognize(white(736, 736))
        val line = result.lines.single()
        assertEquals(true, line.vertical)
        assertEquals(line.ys().sorted(), line.ys())
        // Upright glyphs: corners in image order.
        val first = line.chars.first().box
        assertTrue(first.topLeft.x < first.topRight.x && first.topLeft.y < first.bottomLeft.y)
        assertEquals(273f, first.topLeft.x, 1.5f)
        assertEquals(366f, first.topRight.x, 1.5f)
        assertTrue(line.box.topLeft.y < line.box.bottomLeft.y)
    }

    @Test
    fun smallImagesAreEnlargedForTheDetectorAndBoxesScaledBack() = runImmediate {
        // 368 x 176 is doubled: the kernel is given in detector pixels.
        val nets = Scripted(listOf(intArrayOf(100, 200, 499, 239)))
        val result = Ocr2Pipeline(nets, labels).recognize(white(368, 176))
        assertEquals(736 to 352, nets.detectorSize)
        val line = result.lines.single()
        assertEquals(73f / 2, line.box.topLeft.x, 1f)
        assertEquals(173f / 2, line.box.topLeft.y, 1f)
        assertEquals(526f / 2, line.box.bottomRight.x, 1f)
        assertTrue(line.chars.all { it.box.center.x < 368f && it.box.center.y < 176f })
    }

    @Test
    fun flatImagesArePaddedAndBoxesMovedBack() = runImmediate {
        // 800 x 60 (wider than 8:1) gets (max(800 / 8, 30) x 2 - 60) / 2 = 70 black rows above and
        // below; the 800 x 200 result is doubled for the detector (400 rows rounded to 384).
        val nets = Scripted(listOf(intArrayOf(200, 180, 1000, 200)))
        val result = Ocr2Pipeline(nets, labels).recognize(white(800, 60))
        assertEquals(1600 to 384, nets.detectorSize)
        val line = result.lines.single()
        assertTrue(line.box.topLeft.y >= 0f && line.box.bottomLeft.y <= 60f, "inside the image: ${line.box}")
        assertEquals(30f, line.box.center.y, 4f)
    }

    @Test
    fun unsureAndEmptyLinesAreDropped() = runImmediate {
        assertTrue(Ocr2Pipeline(Scripted(listOf(intArrayOf(100, 300, 499, 339)), probability = 0.45f), labels).recognize(white(736, 736)).lines.isEmpty())
        assertTrue(Ocr2Pipeline(Scripted(emptyList()), labels).recognize(white(736, 736)).lines.isEmpty())
    }

    @Test
    fun linesAreReadAtTheirOwnWidthAndColumnsFollowRows() = runImmediate {
        val kernels = ArrayList<IntArray>()
        // Seven rows of growing length and one column at the right.
        for (i in 0 until 7) kernels.add(intArrayOf(40, 40 + i * 90, 240 + i * 50, 69 + i * 90))
        kernels.add(intArrayOf(680, 100, 709, 500))
        val nets = Scripted(kernels)
        val result = Ocr2Pipeline(nets, labels).recognize(white(736, 736))
        assertEquals(8, result.lines.size)
        assertEquals(listOf(false, false, false, false, false, false, false, true), result.lines.map { it.vertical })
        assertEquals(result.lines.take(7).map { it.box.topLeft.y }.sorted(), result.lines.take(7).map { it.box.topLeft.y })
        // One line per call, at its own width, the longest first.
        assertEquals(List(8) { 1 }, nets.recogniserCalls.map { it.first })
        val widths = nets.recogniserCalls.map { it.second }
        assertEquals(widths.sortedDescending(), widths)
        assertTrue(widths.toSet().size > 4)
        assertTrue(widths.all { it % 8 == 0 })
    }

    @Test
    fun rowsAndAColumnJoinedByTheDetectorAreReadApart() = runImmediate {
        // Two rows joined by a column at their left end, as on a menu board.
        val kernels = listOf(intArrayOf(100, 200, 599, 229), intArrayOf(100, 230, 129, 469), intArrayOf(100, 470, 599, 499))
        val nets = Scripted(kernels)
        val lines = Ocr2Pipeline(nets, labels).recognize(white(736, 736)).lines
        val rows = lines.filter { !it.vertical }.sortedBy { it.box.center.y }
        assertEquals(2, rows.size)
        assertEquals(215f, rows[0].box.center.y, 4f)
        assertEquals(485f, rows[1].box.center.y, 4f)
        assertTrue(rows.all { it.box.topRight.x - it.box.topLeft.x > 480 })
        assertEquals(115f, lines.single { it.vertical }.box.center.x, 4f)
        assertEquals(0, Ocr2Pipeline(nets, labels, Ocr2Options(tangles = false)).recognize(white(736, 736)).lines.size)
    }

    @Test
    fun rowsJoinedByTheCharacterBesideThemAreFoundApart() {
        // A large character before two rows, as in a book title: it goes with the upper one.
        val kernels = listOf(intArrayOf(90, 215, 149, 284), intArrayOf(140, 200, 450, 229), intArrayOf(140, 270, 600, 299))
        val map = FloatArray(736 * 736) { i -> if (kernels.any { i % 736 in it[0]..it[2] && i / 736 in it[1]..it[3] }) 0.95f else 0.01f }
        fun boxes(tangles: Boolean) = DbPostProcess.boxes(map, 736, 736, 736, 736, 0.3f, 0.6f, 1.5, 1000, tangles = tangles)
        val (upper, lower) = boxes(tangles = true).also { assertEquals(2, it.size) }.sortedBy { it.points[1] }
        assertTrue(upper.part && lower.part)
        assertTrue(upper.points[0] < 90, "the upper row starts with the character")
        assertTrue(lower.points[0] in 140f..160f, "the lower row leaves the character out")
        assertTrue(upper.points[2] in 450f..520f)
        assertTrue(lower.points[2] > 600)
        assertEquals(0, boxes(tangles = false).size)
    }

    @Test
    fun joinedRowsAreLookedAtAgainAndTheBetterReadingKept() = runImmediate {
        // On the whole page two rows are one block; looked at by themselves they come apart.
        val joined = listOf(intArrayOf(200, 300, 500, 325), intArrayOf(200, 326, 240, 414), intArrayOf(200, 415, 500, 440))
        fun nets(second: List<IntArray>, unsure: Float) = object : Ocr2Nets by Scripted(joined) {
            val whole = Scripted(joined)
            val sizes = ArrayList<Pair<Int, Int>>()
            override suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit): FloatArray {
                sizes.add(width to height)
                return (if (height == 736) whole else Scripted(second)).detect(height, width, fill)
            }
            // The longer lines of the second look are read well, those of the first not well enough to report.
            override suspend fun recognize(batch: Int, width: Int, fill: (FloatSink) -> Unit) =
                Scripted(emptyList(), probability = if (width > 240) 0.9f else unsure).recognize(batch, width, fill)
        }
        val apart = nets(listOf(intArrayOf(30, 24, 150, 30), intArrayOf(30, 60, 150, 66)), unsure = 0.6f)
        val lines = Ocr2Pipeline(apart, labels).recognize(white(736, 736)).lines
        assertEquals(2, apart.sizes.size)
        assertTrue(apart.sizes[1].first * apart.sizes[1].second < 736 * 736 / 8)
        assertEquals(2, lines.size)
        assertTrue(lines.all { !it.vertical })
        // Nothing found the second time: the first look stands.
        val nothing = Ocr2Pipeline(nets(emptyList(), unsure = 0.9f), labels).recognize(white(736, 736)).lines
        val once = Ocr2Pipeline(nets(emptyList(), unsure = 0.9f), labels, Ocr2Options(again = false)).recognize(white(736, 736)).lines
        assertEquals(once.map { it.text to it.box }, nothing.map { it.text to it.box })
        assertTrue(once.isNotEmpty())
    }

    @Test
    fun aRegionWithoutAForkHasNoRows() {
        // A bar with a hole and a ragged edge.
        val points = ArrayList<Int>()
        for (y in 0 until 30) for (x in 0 until 300) if (!(x in 100..109 && y in 12..16)) { points.add(x); points.add(y) }
        for (y in 30 until 34) for (x in 200 until 206) { points.add(x); points.add(y) }
        assertEquals(0, TangledRegion.rows(points.toIntArray()).size)
        assertEquals(0, TangledRegion.rows(IntArray(0)).size)
    }

    @Test
    fun aLineWronglyTakenForTurnedIsReadUpright() = runImmediate {
        var reads = 0
        val scripted = Scripted(listOf(intArrayOf(100, 300, 499, 339)), turned = true)
        val nets = object : Ocr2Nets by scripted {
            // Nothing can be read in the turned crop, which comes first.
            override suspend fun recognize(batch: Int, width: Int, fill: (FloatSink) -> Unit): RecognitionOutput {
                val output = scripted.recognize(batch, width, fill)
                if (reads++ > 0) return output
                return RecognitionOutput(FloatArray(output.data.size) { if (it % output.classes == 0) 1f else 0f }, output.frames, output.classes)
            }
        }
        val line = Ocr2Pipeline(nets, labels).recognize(white(736, 736)).lines.single()
        assertEquals("你好 A", line.text)
        assertEquals(2, reads)
        assertEquals(line.xs().sorted(), line.xs())
    }

    @Test
    fun linesReadSoFarAreReportedWhileReading() = runImmediate {
        val kernels = List(4) { intArrayOf(100, 100 + it * 120, 499, 139 + it * 120) }
        val partial = ArrayList<OcrResult>()
        val result = Ocr2Pipeline(Scripted(kernels), labels, Ocr2Options(reportEveryMs = 0)).recognize(white(736, 736), partial::add)
        assertEquals(listOf(1, 2, 3, 4), partial.map { it.lines.size })
        assertEquals(result, partial.last())
    }

    @Test
    fun aBentLineIsReadAlongItsCurve() = runImmediate {
        // A 600-pixel arc, 24 thick, that sags by 60 pixels: far more than its own thickness.
        val nets = object : Ocr2Nets by Scripted(emptyList()) {
            override suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit) = FloatArray(width * height) { i ->
                val x = i % width
                val y = i / width
                if (x in 60..660 && kotlin.math.abs(y - sag(x)) <= 12) 0.95f else 0.01f
            }
        }
        val line = Ocr2Pipeline(nets, labels).recognize(white(736, 736)).lines.single()
        assertEquals("你好 A", line.text)
        assertEquals(34, line.outline.size)
        // Every character lies on the arc, not on the chord.
        for (c in line.chars) assertEquals(sag(c.box.center.x.toInt()), c.box.center.y.toDouble(), 3.0)
        assertTrue(line.outline.all { line.box.contains(it.x, it.y) || kotlin.math.abs(it.y - line.box.center.y) < 90 })
        // Without curves the rectangle is mostly background and the line is lost.
        assertTrue(Ocr2Pipeline(nets, labels, Ocr2Options(curves = false)).recognize(white(736, 736)).lines.isEmpty())
    }

    private fun sag(x: Int): Double = 400 - 60 * ((x - 360) / 300.0) * ((x - 360) / 300.0)

    @Test
    fun aFixedCanvasContinuesTheImageMirroredAndKeepsTheBoxes() = runImmediate {
        val kernels = listOf(intArrayOf(100, 300, 499, 339))
        val scripted = Scripted(kernels)
        var row = FloatArray(0)
        val nets = object : Ocr2Nets by scripted {
            override fun detectorCanvas(height: Int, width: Int) = 1280 to 960
            override suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit): FloatArray {
                val input = FloatArray(3 * height * width)
                fill(object : FloatSink {
                    override fun put(offset: Int, source: FloatArray, count: Int) { source.copyInto(input, offset, 0, count) }
                })
                row = input.copyOfRange(0, width)
                // The last row of the canvas is a mirrored copy as well.
                assertEquals(row[0], input[(height - 1) * width], 1e-6f)
                return scripted.detect(height, width) {}
            }
        }
        // The left half black: the canvas repeats it at the far end, after the white half twice over.
        val page = OcrImage(736, 736, IntArray(736 * 736) { if (it % 736 < 368) 0xFF000000.toInt() else -1 })
        val result = Ocr2Pipeline(nets, labels).recognize(page)
        assertEquals(960 to 1280, scripted.detectorSize)
        assertEquals(960, row.size)
        assertEquals(row[735], row[736], 1e-6f)
        assertEquals(row[735], row[959], 1e-6f)
        assertTrue(row[0] < row[735])
        assertEquals(Ocr2Pipeline(Scripted(kernels), labels).recognize(page), result)
    }

    @Test
    fun theCheckpointCancelsBetweenStages() = runImmediate {
        val nets = Scripted(listOf(intArrayOf(100, 300, 499, 339)))
        var calls = 0
        assertFailsWith<IllegalStateException> {
            Ocr2Pipeline(nets, labels).recognize(white(736, 736)) { if (++calls == 3) error("cancelled") }
        }
        assertTrue(nets.recogniserCalls.isEmpty())
    }

    @Test
    fun modelCallsCanSuspendWithoutLosingTheLineOrAlternatives() = runImmediate {
        val kernels = listOf(intArrayOf(100, 300, 499, 339))
        val scripted = Scripted(kernels)
        val detector = Gate()
        val classifier = Gate()
        val recogniser = Gate()
        val calls = ArrayList<String>()
        val nets = object : Ocr2Nets by scripted {
            override suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit): FloatArray {
                calls.add("detect")
                detector.await()
                return scripted.detect(height, width, fill)
            }

            override suspend fun classify(batch: Int, fill: (FloatSink) -> Unit): FloatArray {
                calls.add("classify")
                classifier.await()
                return scripted.classify(batch, fill)
            }

            override suspend fun recognize(batch: Int, width: Int, fill: (FloatSink) -> Unit): RecognitionOutput {
                calls.add("recognize")
                recogniser.await()
                return scripted.recognize(batch, width, fill)
            }
        }
        var completion: Result<OcrResult>? = null
        val recognize: suspend () -> OcrResult = { Ocr2Pipeline(nets, labels).recognize(white(736, 736)) }
        recognize.startCoroutine(object : Continuation<OcrResult> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<OcrResult>) { completion = result }
        })
        assertEquals(listOf("detect"), calls)
        assertEquals(null, completion)
        detector.release()
        assertEquals(listOf("detect", "classify"), calls)
        assertEquals(null, completion)
        classifier.release()
        assertEquals(listOf("detect", "classify", "recognize"), calls)
        assertTrue(scripted.recogniserCalls.isEmpty())
        assertEquals(null, completion)
        recogniser.release()
        val expected = Ocr2Pipeline(Scripted(kernels), labels).recognize(white(736, 736))
        assertEquals(expected, checkNotNull(completion).getOrThrow())
    }
}
