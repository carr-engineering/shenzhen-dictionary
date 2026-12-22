package com.szdict.recognition.ocr2

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** How an NPU or GPU earns, keeps and loses the detector. */
class DetectorEnginesTest {
    private val time = TestTimeSource()
    private val stored = HashMap<String, String>()
    private val records = object : EngineRecords {
        override fun get(engine: String) = stored[engine]
        override fun set(engine: String, value: String?) { if (value == null) stored.remove(engine) else stored[engine] = value }
    }

    private val height = 1280
    private val width = 960

    /** A map with [rows] rows of text. */
    private fun map(rows: Int) = FloatArray(height * width) { if (it / width < rows) 0.9f else 0.01f }
    private val cpuMap = map(100)
    private var cpuRuns = 0

    private inner class Fake(
        override val name: String = "npu",
        val ms: Int = 100,
        val result: () -> FloatArray = { map(99) },
        val opens: (Pair<Int, Int>) -> Unit = {},
    ) : DetectorEngine {
        var runs = 0
        var opened = 0
        var closed = 0
        override fun open(height: Int, width: Int): DetectorSession {
            opens(height to width)
            opened++
            return object : DetectorSession {
                override fun run(fill: (FloatSink) -> Unit): FloatArray {
                    runs++
                    time += ms.milliseconds
                    return result()
                }
                override fun close() { closed++ }
            }
        }
    }

    private fun engines(vararg engines: DetectorEngine) =
        DetectorEngines(engines.toList(), records, time, CoroutineScope(Dispatchers.Unconfined))

    private fun DetectorEngines.scan(cpu: () -> FloatArray = { cpuMap }): FloatArray {
        canvas(height, width)
        var completion: Result<FloatArray>? = null
        val call: suspend () -> FloatArray = {
            detect(height, width, {}) {
                cpuRuns++
                time += 1000.milliseconds
                cpu()
            }
        }
        call.startCoroutine(object : Continuation<FloatArray> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<FloatArray>) { completion = result }
        })
        return checkNotNull(completion).getOrThrow()
    }

    @Test
    fun anEngineIsUsedOnceItMatchedTheCpuInLessTime() {
        val npu = Fake()
        val engines = engines(npu)
        assertSame(cpuMap, engines.scan())
        assertNull(engines.last)
        assertEquals(1, cpuRuns)
        engines.scan()
        assertEquals("npu", engines.last)
        assertEquals(1, cpuRuns)
        // Remembered at the next launch, without another comparison.
        engines(Fake()).also { it.scan() }.let { assertEquals("npu", it.last) }
        assertEquals(1, cpuRuns)
    }

    @Test
    fun anEngineThatFindsOtherTextOrIsNoFasterIsRefusedForGood() {
        for (engine in listOf(Fake(result = { map(80) }), Fake(ms = 900))) {
            stored.clear()
            val engines = engines(engine)
            assertSame(cpuMap, engines.scan())
            assertNull(engines.canvas(height, width))
            assertEquals(1, engine.closed)
            assertNull(engines(engine).canvas(height, width))
            assertEquals(1, engine.opened)
        }
    }

    @Test
    fun anImageWithoutTextDecidesNothing() {
        val npu = Fake(result = { map(0) })
        val engines = engines(npu)
        engines.scan { map(0) }
        assertTrue(stored.isEmpty())
        assertEquals(height to width, engines.canvas(height, width))
    }

    @Test
    fun theNextEngineIsTriedAndUsedWhenTheFirstIsNoGood() {
        val gpu = Fake("gpu", ms = 300)
        val engines = engines(Fake(result = { map(10) }), gpu)
        assertSame(cpuMap, engines.scan())
        assertEquals(1, cpuRuns)
        // The first is gone: the second is compared on the next image and used from then on.
        assertSame(cpuMap, engines.scan())
        assertEquals(2, cpuRuns)
        engines.scan()
        assertEquals("gpu", engines.last)
    }

    @Test
    fun theNextEngineIsNotLoadedWhileTheFirstWorks() {
        val gpu = Fake("gpu")
        val engines = engines(Fake(), gpu)
        engines.prepare()
        repeat(3) { engines.scan() }
        assertEquals("npu", engines.last)
        assertEquals(0, gpu.opened)
    }

    @Test
    fun aSizeThatDoesNotFitGoesToTheNextEngineAndLeavesTheOthers() {
        stored["npu 1280x960"] = "good"
        val full = 1920 to 2560
        var attempts = 0
        val npu = { Fake(opens = { if (it == full) { attempts++; error("out of memory") } }) }
        repeat(4) {
            val gpu = Fake("gpu")
            val engines = engines(npu(), gpu)
            repeat(2) { engines.canvas(full.first, full.second) }
            assertEquals(full, engines.canvas(full.first, full.second))
            assertEquals(1, gpu.opened)
            engines.scan()
            assertEquals("npu", engines.last)
        }
        assertEquals(3, attempts)
    }

    @Test
    fun aFailingEngineLeavesTheImageToTheCpuAndIsGivenUpAfterThreeFailures() {
        val npu = Fake(result = { error("lost the chip") })
        repeat(2) { assertSame(cpuMap, engines(npu).scan()) }
        assertEquals("2", stored["npu.failed"])
        assertSame(cpuMap, engines(npu).scan())
        assertNull(engines(npu).canvas(height, width))
        assertEquals("refused", stored["npu"])
    }

    @Test
    fun anEngineThatCannotLoadIsGivenUpAfterThreeLaunches() {
        val npu = Fake(opens = { error("unsupported") })
        repeat(5) { assertNull(engines(npu).canvas(height, width)) }
        assertEquals("3", stored["npu ${height}x$width.failed"])
    }

    @Test
    fun aCrashWhileRunningCountsAcrossLaunches() {
        // A crash leaves whatever was stored when the run began.
        repeat(3) {
            var during = emptyMap<String, String>()
            engines(Fake(result = { during = stored.toMap(); map(99) })).scan()
            stored.clear()
            stored.putAll(during)
        }
        assertNull(engines(Fake()).canvas(height, width))
    }

    @Test
    fun beingCancelledIsNotAFailure() {
        assertFailsWith<CancellationException> { engines(Fake()).scan { throw CancellationException("closed") } }
        assertTrue(stored.isEmpty())
    }

    @Test
    fun aGoodEngineThatFailsOnceIsStillGood() {
        stored["npu 1280x960"] = "good"
        var fail = true
        val engines = engines(Fake(result = { if (fail) error("busy") else map(99) }))
        assertSame(cpuMap, engines.scan())
        fail = false
        engines.scan()
        assertEquals("npu", engines.last)
        assertEquals(mapOf("npu 1280x960" to "good"), stored.toMap())
    }

    @Test
    fun recordsAreKeptForOneVersionOnly() {
        var saved: String? = null
        TextEngineRecords("app 1", saved) { saved = it }.apply {
            set("npu", "good")
            set("gpu.failed", "1")
            set("gpu.failed", null)
        }
        assertEquals("good", TextEngineRecords("app 1", saved) {}.get("npu"))
        assertNull(TextEngineRecords("app 1", saved) {}.get("gpu.failed"))
        assertNull(TextEngineRecords("app 2", saved) {}.get("npu"))
    }

    @Test
    fun imagesLargerThanEveryCanvasStayOnTheCpu() {
        assertNull(engines(Fake()).canvas(2592, 1920))
        assertEquals(1280 to 960, engines(Fake()).canvas(736, 736))
        assertEquals(1920 to 2560, engines(Fake()).canvas(1920, 2560))
    }
}
