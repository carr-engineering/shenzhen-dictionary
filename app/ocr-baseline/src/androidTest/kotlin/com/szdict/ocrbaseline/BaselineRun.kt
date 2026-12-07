package com.szdict.ocrbaseline

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Point
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.szdict.recognition.OcrResult
import com.szdict.recognition.Quad
import com.szdict.recognition.Recognizers
import com.szdict.recognition.toOcrImage
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.max

/**
 * Runs ML Kit (the baseline) and this project's recogniser on every image of a device directory and
 * writes one `<image>.json` per image holding both results. Driven by `tools/ocr-eval/run_device.sh`.
 *
 * Instrumentation arguments: `imageDir` (default `/data/local/tmp/ocr-eval`), `maxSide` (longest
 * side both engines see, default 2560 as in the app, CAM-026), `engines` (`mlkit,ours`).
 */
@RunWith(AndroidJUnit4::class)
class BaselineRun {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val arguments = InstrumentationRegistry.getArguments()

    /** Files pushed with adb belong to the shell user: read them through it. */
    private fun shell(command: String): ByteArray =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    /** Factor the last decoded image was shrunk by (1 when it fitted). */
    private var sourceScale = 1.0

    private fun decode(bytes: ByteArray, maxSide: Int): Bitmap {
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
            ?: error("Cannot decode image")
        val matrix = Matrix()
        val longest = max(raw.width, raw.height)
        sourceScale = if (longest > maxSide) maxSide.toDouble() / longest else 1.0
        if (longest > maxSide) matrix.postScale(maxSide.toFloat() / longest, maxSide.toFloat() / longest)
        runCatching { ExifInterface(ByteArrayInputStream(bytes)) }.getOrNull()?.let { exif ->
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postScale(-1f, 1f); matrix.postRotate(270f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postScale(-1f, 1f); matrix.postRotate(90f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            }
        }
        return if (matrix.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    }

    private fun box(points: Array<Point>?): JSONArray = JSONArray().apply { points?.forEach { put(it.x); put(it.y) } }

    private fun box(quad: Quad): JSONArray = JSONArray().apply { quad.points.forEach { put(it.x.toDouble()); put(it.y.toDouble()) } }

    private fun json(text: Text): JSONArray = JSONArray().apply {
        for (block in text.textBlocks) put(JSONObject().apply {
            put("box", box(block.cornerPoints))
            put("lines", JSONArray().apply {
                for (line in block.lines) put(JSONObject().apply {
                    put("text", line.text)
                    put("box", box(line.cornerPoints))
                    put("conf", line.confidence.toDouble())
                    put("angle", line.angle.toDouble())
                    put("lang", line.recognizedLanguage)
                    put("elements", JSONArray().apply {
                        for (element in line.elements) put(JSONObject().apply {
                            put("text", element.text)
                            put("box", box(element.cornerPoints))
                            put("symbols", JSONArray().apply {
                                for (symbol in element.symbols) put(JSONObject().apply {
                                    put("text", symbol.text)
                                    put("box", box(symbol.cornerPoints))
                                    put("conf", symbol.confidence.toDouble())
                                })
                            })
                        })
                    })
                })
            })
        })
    }

    private fun json(result: OcrResult): JSONArray = JSONArray().apply {
        for (line in result.lines) put(JSONObject().apply {
            put("text", line.text)
            put("box", box(line.box))
            put("vertical", line.vertical)
            put("chars", JSONArray().apply {
                for (c in line.chars) put(JSONObject().apply {
                    put("text", c.text)
                    put("box", box(c.box))
                    put("conf", c.confidence.toDouble())
                    put("alts", JSONArray().apply { for (a in c.alternatives) put(JSONArray().put(a.text).put(a.score.toDouble())) })
                })
            })
        })
    }

    @Test
    fun recogniseDirectory() {
        val context = instrumentation.context
        val imageDir = arguments.getString("imageDir") ?: "/data/local/tmp/ocr-eval"
        val maxSide = (arguments.getString("maxSide") ?: "2560").toInt()
        val engines = (arguments.getString("engines") ?: "mlkit,ours").split(',').toSet()
        val outDir = File(arguments.getString("additionalTestOutputDir") ?: context.getExternalFilesDir(null)!!.path, "ocr-eval").apply { mkdirs() }
        val names = shell("ls $imageDir").decodeToString().lines().map { it.trim() }
            .filter { it.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp") }.sorted()
        check(names.isNotEmpty()) { "No images in $imageDir" }

        runCatching { MlKit.initialize(context) }
        val mlkit = if ("mlkit" in engines) TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) else null
        val ours = if ("ours" in engines) Recognizers.text(context) else null
        val traceNative = arguments.getString("traceNative") == "true"
        if (traceNative) {
            check(mlkit != null) { "Native tracing requires the ML Kit reference" }
            // Loading is lazy: complete an unscored warmup before finding the native library.
            val warm = decode(shell("cat $imageDir/${names.first()}"), maxSide)
            Tasks.await(mlkit.process(InputImage.fromBitmap(warm, 0)))
            warm.recycle()
            val traceDir = File(outDir, "native-traces").apply { mkdirs() }
            val traceMode = when (arguments.getString("traceMode")) {
                "piecewise-fit" -> 14
                "postfit-nms" -> 13
                "rectangle-fit" -> 12
                "ransac" -> 11
                "textflow" -> 10
                "textflow-clusters" -> 9
                "textflow-components" -> 8
                "hough" -> 7
                "gray-probe" -> 6
                "grouping" -> 5
                "suppression" -> 4
                "decoder" -> 3
                "detector" -> 2
                "tensors" -> 1
                else -> 0
            }
            val traceStatus = NativeTrace.install(traceDir.path, traceMode)
            check(traceStatus == "installed") { "Native trace installation failed: $traceStatus" }
        }
        try {
            for (name in names) {
                if (traceNative) NativeTrace.setTag(name)
                val bitmap = decode(shell("cat $imageDir/$name"), maxSide)
                // Dataset ground truth is in source pixels: "scale" maps it to the pixels both engines saw.
                val out = JSONObject().put("file", name).put("width", bitmap.width).put("height", bitmap.height)
                    .put("scale", sourceScale)
                if (mlkit != null) {
                    val start = SystemClock.elapsedRealtime()
                    val text = Tasks.await(mlkit.process(InputImage.fromBitmap(bitmap, 0)))
                    out.put("mlkit", JSONObject().put("ms", SystemClock.elapsedRealtime() - start).put("blocks", json(text)))
                }
                if (ours != null) {
                    val image = bitmap.toOcrImage()
                    val start = SystemClock.elapsedRealtime()
                    val result = runBlocking { ours.recognize(image) }
                    out.put("ours", JSONObject().put("ms", SystemClock.elapsedRealtime() - start).put("lines", json(result)))
                }
                File(outDir, "$name.json").writeText(out.toString())
                Log.i("OcrBaseline", "$name ${bitmap.width}x${bitmap.height} done")
                bitmap.recycle()
            }
        } finally {
            if (traceNative) NativeTrace.uninstall()
            mlkit?.close()
            ours?.close()
        }
        Log.i("OcrBaseline", "results in $outDir")
    }
}
