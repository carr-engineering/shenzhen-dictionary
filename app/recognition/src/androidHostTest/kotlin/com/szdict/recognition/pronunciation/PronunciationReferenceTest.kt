package com.szdict.recognition.pronunciation

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Assume

/**
 * The port says the same as the original app (`android/check.sh` of the shenzhen-pronunciation repository). Its recordings are not
 * ours to publish, so this runs only where PRONUNCIATION_CHECK names a folder with the output of `android/data.py <folder> --check`
 * and `libpronunciation.dylib`, built from `src/nativeInterop/pronunciation` for this computer.
 */
class PronunciationReferenceTest {
    @Test
    fun verdictsMatchTheOriginal() {
        val dir = System.getenv("PRONUNCIATION_CHECK")?.let(::File)
        Assume.assumeTrue(dir != null)
        val scorer = PronunciationScorer(NativePronunciationNet) { File("src/androidMain/assets/models/pronunciation/$it").readBytes() }
        var verdicts = 0
        var other = 0
        val apart = ArrayList<Double>()
        var ms = 0L
        var seconds = 0.0
        val limits = listOf(.4, .2, .2)
        val chances = File(dir, "chances.txt").readLines().associate { line -> line.split('\t').let { it[0] to it[1] } }
        for (line in File(dir, "check.txt").readLines()) {
            val (id, texts) = line.split('\t')
            val bytes = ByteBuffer.wrap(File(dir, "$id.f32").readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val audio = FloatArray(bytes.remaining()).also { bytes.get(it) }
            val before = System.nanoTime()
            val result = scorer.score(audio, texts.split(' ').map { it.split('/') })!!
            ms += (System.nanoTime() - before) / 1_000_000
            seconds += audio.size / 16_000.0
            assertTrue(result.finished, id)
            chances.getValue(id).split(' ').forEachIndexed { i, cells ->
                val s = result.syllables[i]
                cells.split('/').zip(listOf(s.tone, s.initial, s.final)).forEachIndexed { kind, (cell, part) ->
                    if (cell == "-") return@forEachIndexed
                    verdicts++
                    apart += abs(part!!.chance - cell.toDouble())
                    if (part.chance > limits[kind] != cell.toDouble() > limits[kind]) other++
                }
            }
        }
        apart.sort()
        println("$verdicts verdicts, $other differ; chances ${apart[apart.size / 2]} apart at the middle, ${apart[apart.size * 95 / 100]} at 95%; $ms ms for ${seconds.toInt()} s")
        assertTrue(verdicts > 100 && other <= verdicts * 0.03, "$other of $verdicts differ")
        assertEquals(0, NativePronunciationNet.score(FloatArray(100), intArrayOf(1), intArrayOf(1), 1, 1)?.size ?: 0)
    }
}
