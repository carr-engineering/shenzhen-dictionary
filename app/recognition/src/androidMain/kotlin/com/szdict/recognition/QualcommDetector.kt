package com.szdict.recognition

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtEpDevice
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Build
import android.os.Process
import android.system.Os
import android.util.Log
import com.szdict.recognition.ocr2.DetectorEngine
import com.szdict.recognition.ocr2.DetectorEngines
import com.szdict.recognition.ocr2.DetectorSession
import com.szdict.recognition.ocr2.FloatSink
import com.szdict.recognition.ocr2.TextEngineRecords
import dalvik.system.BaseDexClassLoader
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The Hexagon (NPU) generation of the chips the NPU add-ons are delivered to (`app/qualcomm`). */
internal object QualcommChips {
    /**
     * `Build.SOC_MODEL` -> generation: the chips Qualcomm's compiler names that run 16-bit
     * convolutions (V73 and later). The Play Store delivers the add-on by the same list
     * (`androidApp/device_targeting_config.xml`; QualcommChipsTest compares them).
     */
    val HEXAGON = mapOf(
        "SM6650" to 73, "SM7550" to 73, "SM7635" to 73, "SM7675" to 73, "SM7750" to 73,
        "SM8550" to 73, "SM8635" to 73, "SM8735" to 73,
        "SM8650" to 75,
        "SM8750" to 79,
        "SM8845" to 81, "SM8850" to 81,
    )

    /** The generation for a model name, which may carry a variant suffix (`SM8550P`, `SM8750-AC`). */
    fun hexagon(model: String): Int? = HEXAGON[model.uppercase().take(6)]
}

/**
 * The text detector on a Qualcomm phone's NPU or GPU, with Qualcomm's QNN execution provider: an
 * ONNX Runtime plugin in the add-on `:qualcomm_runtime`, which only Qualcomm phones get. Without the
 * add-on there is no engine and the CPU works as on any other phone.
 */
internal class QualcommRuntime private constructor(private val context: Context, private val plugin: String) {
    val environment: OrtEnvironment = OrtEnvironment.getEnvironment()

    /**
     * Runs the session of [options] on the processor of the library `backend_path` in [settings]: a
     * name without a path. The plugin looks for `libQnnSystem.so` next to a path, but that one is in
     * another add-on than the NPU's; by name Android finds both.
     */
    fun addTo(options: OrtSession.SessionOptions, settings: Map<String, String>) {
        val device = synchronized(QualcommRuntime) {
            device ?: run {
                environment.registerExecutionProviderLibrary("$PROVIDER.virtual", plugin)
                environment.registerExecutionProviderLibrary(PROVIDER, plugin)
                environment.epDevices.first { it.epName == PROVIDER }.also { device = it }
            }
        }
        options.addExecutionProvider(listOf(device), settings)
    }

    fun library(name: String): String? = library(context, name)

    companion object {
        /**
         * The name the plugin is registered by, twice. ONNX Runtime 1.24 knows no processor but the CPU
         * on Android; a registration that ends in `.virtual` allows plugins to name one themselves. But
         * the plugin writes its registration into the models it compiles and reads only those of this
         * exact name, so the second one is used. It names a single device, for the NPU and the GPU.
         */
        private const val PROVIDER = "QNNExecutionProvider"

        /** The plugin's device, once it is registered (once in a process). */
        private var device: OrtEpDevice? = null

        /** Null where the add-on is not installed. */
        fun find(context: Context): QualcommRuntime? = library(context, "onnxruntime_providers_qnn")?.let { QualcommRuntime(context, it) }

        /** The path of a library of the app or its installed modules, possibly inside an APK (`….apk!/lib/…`). */
        fun library(context: Context, name: String): String? = (context.classLoader as? BaseDexClassLoader)?.findLibrary(name)
    }
}

/** A session of the detector at a fixed input size. */
private class QnnSession(private val environment: OrtEnvironment, private val session: OrtSession, private val height: Int, private val width: Int) : DetectorSession {
    private val input = ByteBuffer.allocateDirect(3 * height * width * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    override fun run(fill: (FloatSink) -> Unit): FloatArray {
        // The canvas is always written in full, so nothing of the last image remains.
        fill(object : FloatSink {
            override fun put(offset: Int, source: FloatArray, count: Int) {
                input.position(offset)
                input.put(source, 0, count)
            }
        })
        input.rewind()
        OnnxTensor.createTensor(environment, input, longArrayOf(1, 3, height.toLong(), width.toLong())).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { result ->
                val map = (result[0] as OnnxTensor).floatBuffer
                return FloatArray(height * width).also { map.get(it) }
            }
        }
    }

    override fun close() = session.close()
}

private inline fun options(block: OrtSession.SessionOptions.() -> Unit): OrtSession.SessionOptions = OrtSession.SessionOptions().apply {
    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    // Part of the graph on the CPU would be slower than all of it: better no session at all.
    addConfigEntry("session.disable_cpu_ep_fallback", "1")
    block()
}

private fun OrtSession.SessionOptions.fix(height: Int, width: Int) {
    setSymbolicDimensionValue("p2o.DynamicDimension.0", 1)
    setSymbolicDimensionValue("p2o.DynamicDimension.1", height.toLong())
    setSymbolicDimensionValue("p2o.DynamicDimension.2", width.toLong())
}

/** The app's own float detector on the Adreno GPU: the CPU's result in about a third of the time (Snapdragon 8s Gen 3). */
internal class QualcommGpuDetector(private val runtime: QualcommRuntime, private val model: () -> ByteBuffer) : DetectorEngine {
    override val name = "qualcomm-gpu"

    override fun open(height: Int, width: Int): DetectorSession {
        options {
            fix(height, width)
            runtime.addTo(this, mapOf("backend_path" to "libQnnGpu.so"))
        }.use { return QnnSession(runtime.environment, runtime.environment.createSession(model(), it), height, width) }
    }
}

/**
 * The detector on the Hexagon NPU, which computes in 16-bit whole numbers: another file than the
 * CPU's (made by `ocr-baseline/tools/pack_npu_detector.py`; the one with 8-bit weights is for the full
 * landscape size, which does not fit otherwise). It has to be compiled for the chip's generation and
 * each input size, and then loads in under half a second. The add-on of a generation brings it compiled
 * (V73; `tools/compile-qualcomm-detector.sh`), or the phone gets the compiler (`:qualcomm_compiler`)
 * and compiles it once, 10 to 50 s for each size; that result is kept in [directory].
 */
internal class QualcommNpuDetector(private val context: Context, private val runtime: QualcommRuntime, private val hexagon: Int, private val directory: File) : DetectorEngine {
    override val name = "qualcomm-npu"

    private val settings by lazy {
        installSkeleton()
        mapOf("backend_path" to "libQnnHtp.so", "htp_performance_mode" to "burst")
    }

    override fun open(height: Int, width: Int): DetectorSession {
        val name = "det-${height}x$width.onnx"
        val assets = context.assets
        val delivered = if (name in assets.list(MODELS).orEmpty()) assets.loadModel("$MODELS/$name") else null
        val compiled = File(directory, name)
        if (delivered == null && !compiled.exists()) compile(height, width, compiled)
        options { runtime.addTo(this, settings) }.use {
            val environment = runtime.environment
            val session = if (delivered != null) environment.createSession(delivered, it) else environment.createSession(compiled.path, it)
            return QnnSession(environment, session, height, width)
        }
    }

    private fun compile(height: Int, width: Int, target: File) {
        val part = File(directory, "part-${target.name}")
        part.delete()
        val priority = Process.getThreadPriority(Process.myTid())
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            val name = if (height == 1920 && width == 2560) "det-npu-w8.onnx" else "det-npu.onnx"
            val model = context.assets.open("$MODELS/$name").use { it.readBytes() }
            options {
                fix(height, width)
                addConfigEntry("ep.context_enable", "1")
                addConfigEntry("ep.context_embed_mode", "1")
                addConfigEntry("ep.context_file_path", part.path)
                runtime.addTo(this, settings + ("htp_graph_finalization_optimization_mode" to "3"))
            }.use { runtime.environment.createSession(model, it).close() }
        } finally {
            Process.setThreadPriority(priority)
        }
        check(part.renameTo(target)) { "Cannot keep $target" }
    }

    /** The NPU loads its own half of the runtime from a directory, which it cannot do from inside an APK. */
    private fun installSkeleton() {
        val name = "QnnHtpV${hexagon}Skel"
        val installed = checkNotNull(runtime.library(name)) { "lib$name.so is not installed" }
        val folder = if ("!/" !in installed) File(installed).parentFile!! else {
            val target = File(directory, "lib$name.so")
            if (!target.exists()) {
                val part = File(directory, "part-${target.name}")
                val (apk, entry) = installed.split("!/", limit = 2)
                java.util.zip.ZipFile(apk).use { zip -> zip.getInputStream(zip.getEntry(entry)).use { from -> part.outputStream().use { from.copyTo(it) } } }
                check(part.renameTo(target)) { "Cannot keep $target" }
            }
            directory
        }
        Os.setenv("ADSP_LIBRARY_PATH", folder.path, true)
    }

    private companion object {
        const val MODELS = "models/ocr2-npu"
    }
}

/**
 * The engines this phone has besides the CPU, the NPU first; null when there are none. What they
 * compile and their records belong to one version of the app and the system.
 */
internal fun qualcommEngines(context: Context, detector: () -> ByteBuffer): DetectorEngines? {
    val runtime = QualcommRuntime.find(context) ?: return null
    return try {
        val directory = File(context.noBackupFilesDir, "ocr-qualcomm")
        val file = File(directory, "engines.txt")
        val version = "${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime} ${Build.FINGERPRINT}"
        var saved = file.takeIf { it.exists() }?.readText()
        if (saved?.lines()?.firstOrNull() != version) {
            directory.deleteRecursively()
            saved = null
        }
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create $directory" }
        val lock = Any()
        val records = TextEngineRecords(version, saved) { text ->
            synchronized(lock) {
                val part = File(directory, "engines.part")
                part.writeText(text)
                part.renameTo(file)
            }
        }
        if (saved == null) file.writeText(version)
        val hexagon = if (Build.VERSION.SDK_INT >= 31) QualcommChips.hexagon(Build.SOC_MODEL) else null
        val npu = if (hexagon != null && runtime.library("QnnHtp") != null) QualcommNpuDetector(context, runtime, hexagon, directory) else null
        DetectorEngines(listOfNotNull(npu, QualcommGpuDetector(runtime, detector)), records, log = { Log.i("OcrDetector", it) })
    } catch (e: Exception) {
        Log.w("OcrDetector", "Qualcomm engines unavailable", e)
        null
    }
}
