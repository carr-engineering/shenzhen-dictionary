package com.szdict.recognition

import com.szdict.recognition.ocr2.FloatSink
import com.szdict.recognition.ocr2.Ocr2Nets
import com.szdict.recognition.ocr2.Ocr2Pipeline
import com.szdict.recognition.ocr2.RecognitionOutput
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Reading several lines at once gives the lines of reading them in turn. */
class Ocr2ParallelTest {
    /** Eight rows of different length; the text read is the number of "字" that fits the line's width. */
    private class Rows(override val parallelLines: Int, private val failing: Boolean = false) : Ocr2Nets {
        private val running = AtomicInteger()
        val most = AtomicInteger()

        override suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit) = FloatArray(width * height) { i ->
            val row = i / width / 80
            if (row < 8 && i / width % 80 in 20..49 && i % width in 40..(240 + row * 40)) 0.95f else 0.01f
        }

        override suspend fun classify(batch: Int, fill: (FloatSink) -> Unit) = FloatArray(batch * 2) { if (it % 2 == 0) 1f else 0f }

        override suspend fun recognize(batch: Int, width: Int, fill: (FloatSink) -> Unit): RecognitionOutput {
            val now = running.incrementAndGet()
            most.updateAndGet { maxOf(it, now) }
            Thread.sleep(20)
            running.decrementAndGet()
            if (failing) error("inference failed")
            val frames = width / 8
            return RecognitionOutput(FloatArray(frames * 3) { val c = if (it / 3 % 4 == 2) 1 else 0; if (it % 3 == c) 0.9f else 0.05f }, frames, 3)
        }

        override fun close() = Unit
    }

    private val image = OcrImage(736, 736, IntArray(736 * 736) { -1 })

    @Test
    fun parallelLinesKeepTheirTextAndOrder() = runBlocking {
        val alone = Rows(1)
        val together = Rows(4)
        val expected = Ocr2Pipeline(alone, listOf("字")).recognize(image)
        assertEquals(8, expected.lines.size)
        assertEquals(expected, Ocr2Pipeline(together, listOf("字")).recognize(image))
        assertEquals(1, alone.most.get())
        assertTrue(together.most.get() in 2..4)
    }

    @Test
    fun aFailedLineFailsTheCall() {
        assertFailsWith<IllegalStateException> { runBlocking { Ocr2Pipeline(Rows(4, failing = true), listOf("字")).recognize(image) } }
    }
}
