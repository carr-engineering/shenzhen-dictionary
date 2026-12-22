package com.szdict.recognition.ocr2

import kotlin.concurrent.Volatile
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A processor besides the CPU that can run the text detector: a phone's NPU or GPU. */
internal interface DetectorEngine {
    /** Short and stable; the engine's record is kept under it. */
    val name: String

    /**
     * Loads the detector for one input size. May take long the first time (the chip's own compiler
     * runs), so it is called in the background. Throws when the engine cannot run the detector.
     */
    fun open(height: Int, width: Int): DetectorSession
}

/** The detector loaded for one input size. Calls are never concurrent. */
internal interface DetectorSession {
    /** The `height x width` text probability map of the input written by [fill]. */
    fun run(fill: (FloatSink) -> Unit): FloatArray

    fun close()
}

/** What is remembered about the engines between launches. Used from several threads. */
internal interface EngineRecords {
    fun get(engine: String): String?
    fun set(engine: String, value: String?)
}

/**
 * Records kept as one small text, by the platform's [save]. They hold for one [version] of everything
 * that decides how an engine behaves (app, system): another one starts from nothing.
 */
internal class TextEngineRecords(private val version: String, saved: String?, private val save: (String) -> Unit) : EngineRecords {
    private val values = MutableStateFlow(
        saved?.lines().orEmpty().takeIf { it.firstOrNull() == version }.orEmpty().drop(1)
            .filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') },
    )

    override fun get(engine: String): String? = values.value[engine]

    override fun set(engine: String, value: String?) {
        val now = values.updateAndGet { if (value == null) it - engine else it + (engine to value) }
        save((listOf(version) + now.map { (k, v) -> "$k=$v" }).joinToString("\n"))
    }
}

/**
 * Chooses the processor the text detector runs on.
 *
 * Phones differ too much to trust an engine by its name, so each one is tried on this device first:
 * on a photograph with enough text it runs next to the CPU, and it is used from then on only if it
 * found the same text ([MIN_AGREEMENT]) in clearly less time ([MAX_TIME]). That photograph still gets
 * the CPU's result. The outcome is remembered ([EngineRecords]). An engine that fails, or takes the app
 * down with it, [MAX_FAILED] times without a success in between is given up. Whatever goes wrong, the
 * CPU reads the image.
 *
 * Engines only take the input sizes of [SIZES] and are opened in the background, one at a time; until
 * then the CPU works as if there were none. Not thread-safe, like the networks it belongs to.
 *
 * @param engines the most wanted first.
 */
internal class DetectorEngines(
    engines: List<DetectorEngine>,
    private val records: EngineRecords,
    private val time: TimeSource = TimeSource.Monotonic,
    scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
    private val log: (String) -> Unit = {},
) {
    private class Engine(val engine: DetectorEngine) {
        val sessions = LinkedHashMap<Pair<Int, Int>, Deferred<DetectorSession>>()
        /** Input sizes it could not load, such as one too large for the NPU's memory. */
        val without = HashSet<Pair<Int, Int>>()
        var failures = 0
    }

    /** An engine that cannot load must not cancel the loading of the others. */
    private val scope = scope + SupervisorJob()
    private val opening = Mutex()
    private val engines = engines.filter { usable(it.name) }.mapTo(ArrayList()) { Engine(it) }

    /** The engine that produced the last map; null for the CPU. */
    @Volatile
    var last: String? = null
        private set

    private fun usable(name: String): Boolean {
        if (records.get(name) == REFUSED) return false
        val failed = failed(name)
        if (failed < MAX_FAILED) return true
        log("$name given up after failing $failed times")
        records.set(name, REFUSED)
        return false
    }

    private fun failed(name: String): Int = records.get(name + FAILED)?.toIntOrNull() ?: 0

    /**
     * Runs [block] counted as a failure until it returns, so that the count stands if the engine
     * crashes the app. Being cancelled says nothing about the engine and leaves the count as it was.
     */
    private inline fun <T> counted(name: String, block: () -> T): T {
        val before = failed(name)
        records.set(name + FAILED, (before + 1).toString())
        try {
            return block().also { records.set(name + FAILED, before.takeIf { it > 0 }?.toString()) }
        } catch (e: CancellationException) {
            records.set(name + FAILED, before.takeIf { it > 0 }?.toString())
            throw e
        }
    }

    /** The record of [engine] at [size]: whether it is good there, and failures in a row to load it. */
    private fun record(engine: Engine, size: Pair<Int, Int>) = "${engine.engine.name} ${size.first}x${size.second}"

    /** The best engine for [size]; the next one only gets a turn when it is refused or cannot load the size. */
    private fun engine(size: Pair<Int, Int>): Engine? =
        engines.toList().firstOrNull {
            val record = record(it, size)
            size !in it.without && records.get(record) != REFUSED && failed(record) < MAX_FAILED
        }

    /** Starts loading the size most photographs need. */
    fun prepare() {
        engine(SIZES[2])?.let { session(it, SIZES[2]) }
    }

    /**
     * The input size to use for an image of [height] x [width] because an engine is ready for it, or
     * null to give the CPU the image as it is. Starts loading what is missing.
     */
    fun canvas(height: Int, width: Int): Pair<Int, Int>? {
        val size = SIZES.firstOrNull { (h, w) -> height <= h && width <= w } ?: return null
        val engine = engine(size) ?: return null
        return if (session(engine, size) != null) size else null
    }

    /** Runs the detector on the best engine if it is ready for this size, or on the [cpu]. */
    suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit, cpu: suspend () -> FloatArray): FloatArray {
        last = null
        val size = height to width
        val engine = (if (size in SIZES) engine(size) else null) ?: return cpu()
        val session = session(engine, size) ?: return cpu()
        val name = engine.engine.name
        val record = record(engine, size)
        if (records.get(record) == GOOD) {
            val map = attempt(engine) { session.run(fill) } ?: return cpu()
            if (failed(name) > 0) records.set(name + FAILED, null)
            last = name
            return map
        }
        // The first run includes work done only once.
        attempt(engine) { session.run(fill) } ?: return cpu()
        val start = time.markNow()
        val map = attempt(engine) { session.run(fill) } ?: return cpu()
        val ms = start.elapsedNow().inWholeMicroseconds / 1000.0
        val cpuStart = time.markNow()
        val expected = cpu()
        val cpuMs = cpuStart.elapsedNow().inWholeMicroseconds / 1000.0
        val agreement = agreement(map, expected)
        log("$name on $height x $width: ${ms.toInt()} ms, CPU ${cpuMs.toInt()} ms, agreement $agreement")
        when {
            // Too little text to tell: the next image decides.
            agreement == null -> Unit
            agreement >= MIN_AGREEMENT && ms <= cpuMs * MAX_TIME -> {
                records.set(record, GOOD)
                records.set(name + FAILED, null)
            }
            else -> {
                records.set(record, REFUSED)
                engine.sessions.remove(size)?.let(::release)
            }
        }
        return expected
    }

    /** Runs [block]; null when the engine failed, which ends its use until the next launch once it happens again. */
    private fun attempt(engine: Engine, block: () -> FloatArray): FloatArray? = try {
        counted(engine.engine.name, block).also { engine.failures = 0 }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log("${engine.engine.name} failed: ${e.message}")
        if (++engine.failures >= MAX_FAILURES) drop(engine)
        null
    }

    /** The loaded session, or null while it is still being loaded (which this starts). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun session(engine: Engine, size: Pair<Int, Int>): DetectorSession? {
        val name = record(engine, size)
        val loading = engine.sessions.remove(size) ?: run {
            while (engine.sessions.size >= MAX_SESSIONS) engine.sessions.remove(engine.sessions.keys.first())?.let(::release)
            scope.async {
                opening.withLock { counted(name) { engine.engine.open(size.first, size.second) }.also { records.set(name + FAILED, null) } }
            }
        }
        engine.sessions[size] = loading
        if (!loading.isCompleted) return null
        val failure = loading.getCompletionExceptionOrNull() ?: return loading.getCompleted()
        log("$name cannot load the detector: ${failure.message}")
        engine.sessions.remove(size)
        engine.without += size
        return null
    }

    private fun drop(engine: Engine) {
        engines.remove(engine)
        engine.sessions.values.forEach(::release)
        engine.sessions.clear()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun release(session: Deferred<DetectorSession>) {
        session.invokeOnCompletion { if (it == null) session.getCompleted().close() }
    }

    fun close() {
        for (engine in engines.toList()) drop(engine)
    }

    companion object {
        /** The (height, width) inputs the engines take, smallest first. */
        val SIZES = listOf(1280 to 960, 960 to 1280, 2560 to 1920, 1920 to 2560)

        /**
         * Least overlap of the engine's text pixels with the CPU's. The Hexagon NPU of a Snapdragon 8s
         * Gen 3 reaches 0.99 on dense labels, 0.94 with 8-bit weights; GPUs and Core ML 1.0.
         */
        const val MIN_AGREEMENT = 0.90

        /** Most time an engine may take, as a share of the CPU's. */
        const val MAX_TIME = 0.8

        private const val GOOD = "good"
        private const val REFUSED = "refused"
        /** Suffix of the record that counts failures in a row. */
        private const val FAILED = ".failed"
        private const val MAX_FAILED = 3
        private const val MAX_FAILURES = 2
        private const val MAX_SESSIONS = 2
        private const val TEXT = 0.3f
        private const val MIN_TEXT_PIXELS = 5000

        /** Overlap (intersection over union) of the text pixels, or null when there are too few. */
        fun agreement(a: FloatArray, b: FloatArray): Double? {
            if (a.size != b.size) return 0.0
            var both = 0
            var either = 0
            for (i in a.indices) {
                val inA = a[i] > TEXT
                val inB = b[i] > TEXT
                if (inA && inB) both++
                if (inA || inB) either++
            }
            return if (either < MIN_TEXT_PIXELS) null else both / either.toDouble()
        }
    }
}
