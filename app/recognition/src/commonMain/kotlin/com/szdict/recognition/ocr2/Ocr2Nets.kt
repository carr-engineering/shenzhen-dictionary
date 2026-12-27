package com.szdict.recognition.ocr2

/** A zero-initialised float tensor being filled by the pipeline, in the runtime's own memory. */
internal interface FloatSink {
    /** Copies `source[0 until count]` to elements `offset until offset + count`. */
    fun put(offset: Int, source: FloatArray, count: Int)
}

/** The recogniser's output for one batch: `batch x frames x classes` probabilities, row-major. */
internal class RecognitionOutput(val data: FloatArray, val frames: Int, val classes: Int)

/**
 * The three neural graphs of the pipeline: PP-OCRv4 mobile detector, PP-OCR mobile v2.0 orientation
 * classifier and PP-OCRv6 Small recogniser, all float32 NCHW with channels in B, G, R order.
 * Implemented with ONNX Runtime on Android (Java API) and iOS (C API); everything else is plain Kotlin.
 * Calls may suspend so a browser backend can await inference in a worker. Native backends run
 * their existing synchronous sessions inside these calls. Not thread-safe except for [parallelLines];
 * the recogniser serialises images.
 */
internal interface Ocr2Nets {
    /** `[1, 3, height, width]` (both multiples of 32) -> the `height x width` text probability map. */
    suspend fun detect(height: Int, width: Int, fill: (FloatSink) -> Unit): FloatArray

    /**
     * The (height, width) to call [detect] with for an image of this size, when a processor that only
     * takes fixed sizes will run it ([DetectorEngines]); null to pass the image as it is. The pipeline
     * fills the rest of the canvas.
     */
    fun detectorCanvas(height: Int, width: Int): Pair<Int, Int>? = null

    /** `[batch, 3, 48, 192]` -> `batch x 2` probabilities of the line being upright / turned by 180 degrees. */
    suspend fun classify(batch: Int, fill: (FloatSink) -> Unit): FloatArray

    /**
     * How many [recognize] calls may run at once, from any thread. The other calls are never made
     * concurrently.
     */
    val parallelLines: Int get() = 1

    /** `[batch, 3, 48, width]` -> per-frame class probabilities; class 0 is the CTC blank. */
    suspend fun recognize(batch: Int, width: Int, fill: (FloatSink) -> Unit): RecognitionOutput

    fun close()
}

/**
 * Parameters of the pipeline. The defaults are the evaluated configuration (RapidOCR 3.10 with the
 * PP-OCRv4 detector profile, see `ocr-baseline/tools/benchmark_models.py`) with one addition,
 * [detectorMaxGrow]; change them only together with a new evaluation.
 */
internal class Ocr2Options(
    /** Number of candidates kept per character (including the top-1). */
    val alternatives: Int = 8,
    /** The image is reduced to this many pixels on its longer side before anything else. */
    val maxSide: Int = 2560,
    /** Images whose shorter side is below this are enlarged to it. */
    val minSide: Int = 30,
    /** The detector sees the image enlarged so that its shorter side is at least this long. */
    val detectorMinSide: Int = 736,
    /**
     * ... but never by more than this factor. The evaluated configuration has no such limit
     * (`Double.MAX_VALUE`): it enlarges a 208 x 53 crop of four characters to 2880 x 736, where the
     * detector no longer sees them as one line. With the limit the labelled set scores the same or
     * slightly better on every measure (line F 59.0 against 58.3 %, Han top-1 86.9 against 86.6 %).
     */
    val detectorMaxGrow: Double = 2.0,
    /**
     * The detector sees the image reduced so that its longer side is at most this long;
     * lines are still cut from the full image for the recogniser. No limit by default.
     */
    val detectorMaxSide: Int = Int.MAX_VALUE,
    /** Probability above which a pixel of the detector's map is text. */
    val pixelThreshold: Float = 0.3f,
    /** Mean probability inside a candidate box under which it is dropped. */
    val boxThreshold: Float = 0.6f,
    /** How far a text kernel is grown back to the full line: offset = area x ratio / perimeter. */
    val unclipRatio: Double = 1.5,
    val maxCandidates: Int = 1000,
    /** Whether lines are checked for being upside down. */
    val classify: Boolean = true,
    /** Probability of "turned by 180 degrees" above which a line is turned back. */
    val classifierThreshold: Float = 0.9f,
    /** Lines whose mean character probability is below this are dropped. */
    val textScore: Float = 0.5f,
    /** The same for lines recovered from a region the box threshold rejects. */
    val partScore: Float = 0.75f,
    /** Lines per classifier batch. */
    val batch: Int = 6,
    /** Whether lines that bend are scored along their curve and flattened ([CurvedLine]). */
    val curves: Boolean = true,
    /** Whether a region of joined rows and columns is split into its lines ([TangledRegion]). */
    val tangles: Boolean = true,
    /** Whether such a region is also looked at again, level and at a better scale, and the better reading kept ([SecondLook]). */
    val again: Boolean = true,
    /** At most this many regions of an image, the largest first. */
    val maxLooks: Int = 12,
    /** Whether a board set in columns is listed column by column ([ColumnGrid]). */
    val columns: Boolean = true,
    /** Lines read so far are reported at most this often while reading. */
    val reportEveryMs: Long = 1500,
)
