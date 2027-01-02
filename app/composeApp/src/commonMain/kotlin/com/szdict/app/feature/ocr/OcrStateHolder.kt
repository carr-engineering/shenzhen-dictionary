package com.szdict.app.feature.ocr

import com.szdict.app.ui.kit.wordRangeAt
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.szdict.app.AppSession
import com.szdict.app.ui.kit.AltChoice
import com.szdict.app.SheetSentence
import com.szdict.app.chineseTag
import com.szdict.app.feature.books.BookPlayer
import com.szdict.app.feature.books.SentenceRef
import com.szdict.app.feature.books.SpokenText
import com.szdict.app.feature.books.TextKey
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.WordSheetRequest
import com.szdict.app.ui.kit.WordLookup
import com.szdict.app.feature.conversion.ConversionNotice
import com.szdict.app.feature.conversion.ConversionPair
import com.szdict.app.feature.conversion.ConversionSelection
import com.szdict.app.feature.conversion.DetectedKind
import com.szdict.app.feature.conversion.DetectedScript
import com.szdict.app.feature.conversion.ScriptConverter
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.app.feature.conversion.analyseChunked
import com.szdict.app.feature.reading.TranslateText
import com.szdict.app.integration.IncomingIntents
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.LatestOnly
import com.szdict.core.api.Route
import com.szdict.core.api.ScoredText
import com.szdict.core.api.Script
import com.szdict.recognition.OcrLine
import com.szdict.recognition.OcrResult
import com.szdict.recognition.TextRecognizer
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The image under review (CAM-004) with the camera's encoded original when it can be saved (CAM-074). */
class OcrCapture(val id: Long, val image: WorkingImage, val origin: ImageOrigin, val original: ByteArray?) {
    val source: CaptureSource get() = origin.source
}


/** Asks the views to bring a character into view after stepping (CAM-067, CAM-070). */
data class OcrFocusRequest(val id: Int, val line: Int, val ref: CharRef?, val zoomIn: Boolean = false)

/**
 * State of the OCR destination (CAM-001…CAM-135). It outlives the screen's composable, so the
 * capture, its recognition result, corrections, the Image/Text choice, zoom/pan, the text list
 * position, the conversion and the flash state survive destination switches and configuration
 * changes (CAM-008, CAM-093); nothing is persisted across launches. The camera itself is owned by
 * the composable and released with it.
 *
 * Every image input — shutter, picker, share, drop, paste — enters through [submit].
 */
class OcrStateHolder(
    private val session: AppSession,
    private val platform: OcrPlatform? = OcrPlatform.of(session.env),
    private val converter: ScriptConverter = ScriptConverters.get(session.env),
    private val workContext: CoroutineContext = Dispatchers.Default,
    private val recognitionTimeoutMs: Long = 20_000,
) {
    // ---- capture phase ----

    /** The origin whose image is being decoded (shutter spinner for the camera, centred spinner otherwise). */
    var decoding: ImageOrigin? by mutableStateOf(null)
        private set

    /** A picked / shared / dropped / pasted image is decoding or failed to decode (CAM-040, CAM-042). */
    var galleryPending: Boolean by mutableStateOf(false)
        private set

    /** Capture or decode error (English key), shown below the frame or in the decode error state. */
    var inputError: String? by mutableStateOf(null)
        private set

    var flash: FlashMode by mutableStateOf(FlashMode.OFF)
    var captureEffect: CaptureEffect? by mutableStateOf(null)

    // ---- review phase ----

    var capture: OcrCapture? by mutableStateOf(null)
        private set
    var recognising: Boolean by mutableStateOf(false)
        private set

    /** English key plus optional detail (CAM-056). */
    var recognitionError: Pair<String, String?>? by mutableStateOf(null)
        private set

    /** CAM-056: the time limit ended the recognition with some lines read; true for a few seconds. */
    var incomplete: Boolean by mutableStateOf(false)
        private set

    /** CAM-054: nothing recognised contains Hanzi. */
    var noChinese: Boolean by mutableStateOf(false)
        private set

    /** An English photo has words to tap as well, so it is not reported as empty. */
    val reportsNoChinese: Boolean
        get() = noChinese && !recognising && !busy && review?.passage?.english.isNullOrEmpty()

    /** The lines on screen, corrections applied; consistent with [review]. */
    var lines: List<CorrectedLine> by mutableStateOf(emptyList())
        private set

    /** The recognised text (corrections applied) and its analysis; null until the first analysis completes. */
    var review: ReviewText? by mutableStateOf(null)
        private set

    /** The script-converted text shown in the Text view while a conversion is applied (CAM-135). */
    var convertedReview: ReviewText? by mutableStateOf(null)
        private set

    var conversion: ConversionSelection by mutableStateOf(ConversionSelection.None)
        private set
    var conversionNotice: ConversionNotice? by mutableStateOf(null)
        private set

    // ---- reading aloud (MED-110) ----

    /** What a voice reads: the recognised lines, joined to sentences. Null before the first analysis. */
    var spoken: PhotoText? by mutableStateOf(null)
        private set
    private var convertedSpoken: PhotoText? = null

    private val source = object : SpokenText {
        override val chinese get() = spoken?.text?.let(::looksChinese) != false
        override fun chinese(sentence: SentenceRef) = spoken?.chinese(sentence) != false
        override val shownScript get() = if (originalSimplified()) ScriptVariant.SIMPLIFIED else ScriptVariant.TRADITIONAL
        override val page get() = spoken
        override fun sentences() = spoken?.sentences.orEmpty()
        override fun voiceText(key: TextKey) = spoken?.text
        override suspend fun readings(key: TextKey) = spoken?.readings
        override fun heard(sentence: SentenceRef, offset: Int, atEnd: Boolean) {
            if (atEnd) return
            // The place that is read comes into view, unless it is there already.
            val line = spoken?.parts(sentence)?.firstOrNull() ?: return
            val row = line.line + 1   // under the card with all text
            if (viewMode == OcrViewMode.TEXT && listState.layoutInfo.visibleItemsInfo.let { all -> all.any { it.index == row } && all.last().index != row }) return
            focusRequest = OcrFocusRequest(++focusId, line.line, lines.getOrNull(line.line)?.charIndexAt(line.start)?.let { CharRef(line.line, it) })
        }
    }
    val player = BookPlayer(session, source)

    /** Whether there is something to read aloud, and all of it was recognised. */
    val canRead: Boolean get() = player.available && !recognising && spoken?.sentences?.isNotEmpty() == true

    /** The word reading would start with, while its sheet is open. */
    val lookedUpWord: String?
        get() {
            val sheet = session.wordSheet?.takeIf { it.owner === this } ?: return null
            val p = sheet.passage
            val word = p.segmentAt(sheet.offset)?.takeIf { it.matched } ?: return p.englishWordAt(sheet.offset)?.let { p.text.substring(it.start, it.end) } ?: p.text.getOrNull(sheet.offset)?.toString()
            return p.text.substring(word.start, word.end)
        }

    fun toggleReading() {
        if (player.playing) { player.pause(); return }
        val text = spoken
        val chinese = text?.sentences?.any { text.chinese(it) } ?: true
        session.voiceOffers.readAloud(chinese, ::startReading)
    }

    private fun startReading() {
        val looksUp = session.wordSheet?.owner === this
        if (looksUp || player.marked && player.current != null) player.start(null) else player.start(spoken?.sentences?.firstOrNull())
        if (looksUp) session.closeWordSheetOf(this)
    }

    /** The sentence that is read, or else the one of the word that is looked up. */
    val shownSentence: SentenceRef?
        get() {
            player.current?.takeIf { player.playing || player.marked }?.let { return it }
            val sheet = session.wordSheet?.takeIf { it.owner === this } ?: return null
            val text = spoken ?: return null
            return text.sentenceAt(text.indexOf(originalOffset(sheet.passage, sheet.offset) ?: return null))
        }

    /** The voice, on the lines: line and character, with the part of it that is over. Null while it is silent. */
    val voicePlace: Pair<LinePart, Float>?
        get() {
            val text = spoken ?: return null
            if (!(player.playing && player.waiting == null || player.marked && !player.playing && session.wordSheet == null)) return null
            if (player.current == null) return null
            val index = player.position.toInt()
            val offset = text.offsetOf(index)
            val line = text.review.lineAt(offset)
            val at = offset - text.review.lineStart(line)
            return LinePart(line, at, at + 1) to (player.position - index)
        }

    /** [offset] of the text on screen in the recognised text; converted text has the same lines. */
    private fun originalOffset(passage: AnalysedPassage, offset: Int): Int? {
        val original = review ?: return null
        if (passage === original.passage) return offset
        val shown = convertedReview?.takeIf { it.passage === passage } ?: return null
        val line = shown.lineAt(offset)
        val length = original.texts.getOrNull(line)?.length ?: return null
        return original.lineStart(line) + (offset - shown.lineStart(line)).coerceIn(0, maxOf(0, length - 1))
    }

    private fun lookUp(target: ReviewText, offset: Int, start: Boolean) {
        val text = spoken ?: return
        val index = text.indexOf(originalOffset(target.passage, offset) ?: return)
        val word = target.passage.segmentAt(offset)?.takeIf { it.matched }?.start ?: target.passage.englishWordAt(offset)?.start ?: offset
        val from = text.indexOf(originalOffset(target.passage, word) ?: return)
        val sentence = text.sentenceAt(index) ?: return
        if (start) player.tapped(sentence, from) else player.moved(sentence, from)
    }

    /** The sentence at [offset] of [target], in the script [target] is in (TXT-136). */
    private fun sentenceOf(target: ReviewText, offset: Int): SheetSentence? {
        val converted = target !== review
        val text = (if (converted) convertedSpoken else spoken)?.takeIf { it.review === target } ?: return null
        val sentence = text.sentenceAt(text.indexOf(offset))?.takeIf { text.indexOf(offset) in it.start until it.end } ?: return null
        val said = text.textOf(sentence)
        return SheetSentence(said, if (text.chinese(sentence)) translateSourceTag(converted) else "en")
    }

    /** An analysis / conversion pass is running (in-place progress, GLB-033). */
    var busy: Boolean by mutableStateOf(false)
        private set

    var viewMode: OcrViewMode by mutableStateOf(OcrViewMode.IMAGE)
        private set
    var saveState: SaveState by mutableStateOf(SaveState.IDLE)
        private set

    /** Brief inline message (English key): save confirmation, `That file is not an image.`… */
    var notice: String? by mutableStateOf(null)
        private set

    /** Polite announcement for assistive technologies (`Image dropped`, `Image pasted`; GLB-084). */
    var announcement: String? by mutableStateOf(null)
        private set

    // Image view transform, retained across destination switches (CAM-008), reset per image (CAM-068).
    var zoom: Float by mutableFloatStateOf(ImageViewport.MIN_ZOOM)
    var translation: Offset by mutableStateOf(Offset.Zero)

    /** Text list position, retained like the zoom; a new capture starts at the top. */
    var listState: LazyListState by mutableStateOf(LazyListState())
        private set

    var focusRequest: OcrFocusRequest? by mutableStateOf(null)
        private set

    /** True the first time [request] is taken: a returning screen never replays an old pan or scroll. */
    fun takeFocus(request: OcrFocusRequest): Boolean {
        if (request.id <= handledFocus) return false
        handledFocus = request.id
        return true
    }

    val inReview: Boolean get() = capture != null
    val ocrLines: List<OcrLine> get() = lines.map { it.original }

    /** The review the Text view shows: converted while a conversion is applied. */
    val textReview: ReviewText? get() = convertedReview ?: review
    val showingConverted: Boolean get() = convertedReview != null
    val conversionEnabled: Boolean get() = lines.any { it.text.isNotBlank() }

    // ---- internals ----

    private var inputGeneration = 0L
    private var textGeneration = 0L
    private var pendingLines: List<CorrectedLine> = emptyList()
    private var linePassages: List<AnalysedPassage?> = emptyList()
    private var convertedLines: List<ConvertedLine?> = emptyList()
    private var rebuildJob: Job? = null
    private var noticeJob: Job? = null
    private var focusId = 0
    private var handledFocus = 0
    private var recognizer: TextRecognizer? = null
    private val rankedAlternatives = mutableStateMapOf<CharRef, List<String>>()

    private class ConvertedLine(val source: String, val pair: ConversionPair, val text: String, val passage: AnalysedPassage?)
    private class RecognitionTimeout : Exception("timeout")

    /** @property complete false when the time limit ended the recognition. */
    private class Recognised(val result: OcrResult, val complete: Boolean)

    private val recognition = LatestOnly<OcrCapture, Recognised>(session.scope, ::recognise, ::onRecognised)

    private val jobs: List<Job> = listOf(
        // A shared image is consumed once (CAM-043, SET-055).
        session.scope.launch {
            IncomingIntents.pendingImageUri.filterNotNull().collect {
                IncomingIntents.consumeImageUri()?.let { uri -> submit(ImageInput(ImageOrigin.SHARE, ImageRef.Uri(uri))) }
            }
        },
        // The `Open camera` shortcut and the /ocr link select the live feed, discarding any capture (CAM-002).
        session.scope.launch {
            IncomingIntents.pendingRoute.filterNotNull().collect {
                if (IncomingIntents.consumeRouteIf { it == Route.Ocr } != null) backToInput()
            }
        },
        // A dictionary-mode change re-runs the analysis against the new dataset (CAM-057).
        session.scope.launch {
            session.settings.map { it.dictionaryMode }.distinctUntilChanged().drop(1).collect {
                rankedAlternatives.clear()
                if (capture != null && pendingLines.isNotEmpty()) rebuild()
            }
        },
        // The language model arrived (Web, ARCH-143): the lines are read again with it.
        session.scope.launch {
            session.companionArrivals.drop(1).collect { if (capture != null && pendingLines.isNotEmpty()) rebuild(fresh = true) }
        },
    )

    // ---- image inputs: one path (CAM-130) ----

    /** Starts a new capture from any input, replacing the previous one (CAM-003). */
    fun submit(input: ImageInput) {
        val generation = ++inputGeneration
        discard()
        decoding = input.origin
        galleryPending = input.origin.source == CaptureSource.GALLERY
        syncBack()
        session.scope.launch {
            val image = try {
                platform?.decode(input.ref)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                null
            }
            if (generation != inputGeneration) {
                image?.release()
                return@launch
            }
            decoding = null
            if (image == null) {
                inputError = input.origin.decodeError
                return@launch
            }
            galleryPending = false
            val original = (input.ref as? ImageRef.Encoded)?.bytes?.takeIf { input.origin == ImageOrigin.CAMERA }
            val next = OcrCapture(generation, image, input.origin, original)
            capture = next
            recognising = true
            syncBack()
            recognition.submit(next)
            // CAM-081, CAM-084: never waits for, or delays, the recognition.
            if (original != null && session.settings.value.cameraAutoSave) savePhoto()
        }
    }

    /** The shutter's encoded output. */
    fun onCameraCaptured(jpeg: ByteArray) = submit(ImageInput(ImageOrigin.CAMERA, ImageRef.Encoded(jpeg)))

    fun onCameraError() {
        if (capture == null && !galleryPending) inputError = "Could not take a photo. Try again."
    }

    fun onPicked(uri: String) = submit(ImageInput(ImageOrigin.PICK, ImageRef.Uri(uri)))

    /** A drop anywhere on the destination (CAM-131); [uri] is null when the dropped items hold no image. */
    fun onDropped(uri: String?) {
        if (uri == null) {
            showNotice("That file is not an image.")
            return
        }
        submit(ImageInput(ImageOrigin.DROP, ImageRef.Uri(uri)))
        announcement = "Image dropped"
    }

    /** An explicit paste (CAM-132): the clipboard is read only here. Returns false when it holds no image. */
    fun paste(): Boolean {
        val uri = platform?.clipboardImage()
        if (uri == null) {
            showNotice("No image on the clipboard.")
            return false
        }
        submit(ImageInput(ImageOrigin.PASTE, ImageRef.Uri(uri)))
        announcement = "Image pasted"
        return true
    }

    fun clipboardHasImage(): Boolean = platform?.clipboardImage() != null

    /** Web: images come with the browser's `paste` event, so Ctrl/Cmd+V is left to the browser (CAM-132). */
    val pasteByEvent: Boolean get() = platform?.pasteByEvent == true

    /** While the destination is shown, a platform paste event feeds the same path as [paste]. */
    fun listenForPaste(listening: Boolean) {
        platform?.setPasteListener(if (listening) ::onPasteEvent else null)
    }

    private fun onPasteEvent(uri: String?) {
        if (session.routes.isNotEmpty()) return   // the paste was meant for the page covering the destination
        if (uri == null) {
            showNotice("No image on the clipboard.")
            return
        }
        submit(ImageInput(ImageOrigin.PASTE, ImageRef.Uri(uri)))
        announcement = "Image pasted"
    }

    // ---- recogniser model fetched on first use (Web, CAM-134) ----

    val modelDownload: ModelDownload? get() = platform?.modelDownload

    /** The destination was opened: models are fetched (Web) and loaded, so the first photograph does not wait for them. */
    fun prepareRecognizer() {
        val platform = platform ?: return
        platform.prepareRecognizer()
        session.scope.launch {
            try {
                engine().prepare()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // The recognition reports it.
            }
        }
    }

    private fun engine(): TextRecognizer =
        recognizer ?: (platform?.createRecognizer() ?: error("Text recognition is unavailable")).also { recognizer = it }

    fun retryModelDownload() {
        platform?.retryModelDownload()
    }

    /**
     * `Retake`, `Camera`, system Back and a re-tap of the destination (CAM-009, CAM-100): back to
     * the live feed, discarding the capture. Returns false when already on the input screen.
     */
    fun backToInput(): Boolean {
        val had = capture != null || galleryPending
        inputGeneration++
        discard()
        syncBack()
        return had
    }

    private fun discard() {
        session.closeWordSheetOf(this)
        silence()
        recognition.invalidate()
        textGeneration++
        rebuildJob?.cancel()
        capture?.image?.release()
        capture = null
        decoding = null
        galleryPending = false
        inputError = null
        recognising = false
        recognitionError = null
        incomplete = false
        noChinese = false
        pendingLines = emptyList()
        linePassages = emptyList()
        convertedLines = emptyList()
        lines = emptyList()
        review = null
        convertedReview = null
        conversion = ConversionSelection.None
        conversionNotice = null
        busy = false
        saveState = SaveState.IDLE
        notice = null
        zoom = ImageViewport.MIN_ZOOM
        translation = Offset.Zero
        listState = LazyListState()
        focusRequest = null
        rankedAlternatives.clear()
    }

    private fun syncBack() {
        session.ocrReviewBack = if (capture != null || galleryPending) ::backToInput else null
    }

    // ---- recognition (CAM-050…CAM-056): latest-only, 20 s timeout ----

    private suspend fun recognise(target: OcrCapture): Recognised {
        val engine = engine()
        // A model download is not recognition time (CAM-051): the image waits for it, however long it takes.
        platform?.awaitRecognizer()
        var latest: OcrResult? = null
        val complete = withTimeoutOrNull(recognitionTimeoutMs) {
            val image = withContext(workContext) { target.image.toOcrImage() }
            engine.recognize(image) { partial ->
                latest = partial
                // From a background thread; dropped when it arrives after the final result.
                session.scope.launch { if (capture === target && recognising) show(partial) }
            }
        }
        return Recognised(complete ?: latest ?: throw RecognitionTimeout(), complete != null)
    }

    private fun onRecognised(target: OcrCapture, result: Result<Recognised>) {
        if (capture !== target) return
        recognising = false
        val value = result.getOrNull()
        if (value == null) {
            val error = result.exceptionOrNull()
            recognitionError = if (error is RecognitionTimeout) {
                "Text recognition timed out. Try a smaller or clearer image." to null
            } else {
                "Unable to recognize text" to error?.message
            }
            return
        }
        show(value.result)
        if (!value.complete) {
            incomplete = true
            session.scope.launch {
                delay(INCOMPLETE_NOTICE_MS)
                if (capture === target) incomplete = false
            }
        }
    }

    /** Puts a partial or final [result] on screen; the lines shown so far give way to its lines in one step. */
    private fun show(result: OcrResult) {
        // CAM-054: lines with no characters are dropped.
        val next = keepingLinesInUse(result.lines.filter { it.chars.isNotEmpty() && it.text.isNotEmpty() }.map { CorrectedLine(it) })
        noChinese = next.none { it.hasHanzi }
        val shown = pendingLines
        if (next.size == shown.size && next.indices.all { next[it].original == shown[it].original }) return
        pendingLines = next
        if (shown.isEmpty()) lines = next   // plain text until the first analysis completes
        if (next.isNotEmpty()) {
            rebuild()
        } else {
            textGeneration++
            rebuildJob?.cancel()
            busy = false
            linePassages = emptyList()
            convertedLines = emptyList()
            lines = emptyList()
            review = null
            convertedReview = null
            silence()
        }
    }

    private fun silence() {
        if (player.current != null) player.reset()
        spoken = null
        convertedSpoken = null
    }

    /**
     * [next] with the lines the user has corrected or is looking up left as they are: such a line
     * replaces the new lines at its place. It gives way only to a longer line that contains it.
     */
    private fun keepingLinesInUse(next: List<CorrectedLine>): List<CorrectedLine> {
        val lookedUp = selected?.let { lines.getOrNull(it.line) }?.original
        val out = next.toMutableList()
        for (line in pendingLines) {
            if (!line.corrected && line.original !== lookedUp) continue
            val replaced = out.indices.filter { out[it].original == line.original || line.original.coversMostOf(out[it].original) }
            if (replaced.isNotEmpty()) {
                out[replaced.first()] = line
                for (i in replaced.drop(1).asReversed()) out.removeAt(i)
            } else if (out.none { it.original.coversMostOf(line.original) }) {
                val y = line.original.box.center.y
                val below = out.indexOfFirst { it.original.box.center.y > y }
                out.add(if (below < 0) out.size else below, line)
            }
        }
        return out
    }

    /** Position of the [line] on screen in [target], where a later update may have moved it; null when it is gone. */
    private fun indexIn(target: List<CorrectedLine>, line: CorrectedLine?): Int? {
        val original = line?.original ?: return null
        return target.indexOfFirst { it.original === original }.takeIf { it >= 0 }
            ?: target.indexOfFirst { it.original == original }.takeIf { it >= 0 }
    }

    // ---- analysis, corrections and conversion ----

    private class Rebuilt(
        val dictionary: Dictionary,
        val passages: List<AnalysedPassage?>,
        val detected: DetectedScript?,
        val converted: List<ConvertedLine?>?,
        val notice: ConversionNotice?,
    )

    /**
     * Brings the analyses in line with [pendingLines] and the conversion selection. Latest-only;
     * a line whose text, dataset and conversion are unchanged keeps its analysis, so correcting one
     * character re-analyses that line alone. Then the lines of a paragraph are read together (TXT-027). [fresh]: every
     * line is analysed again.
     */
    private fun rebuild(fresh: Boolean = false) {
        val generation = ++textGeneration
        val target = pendingLines
        val applied = conversion.applied
        // By text: a later partial result may have moved the lines.
        val oldPassages = if (fresh) emptyMap() else linePassages.filterNotNull().associateBy { it.text }
        val oldConverted = if (fresh) emptyMap() else convertedLines.filterNotNull().associateBy { it.source }
        busy = true
        rebuildJob?.cancel()
        rebuildJob = session.scope.launch {
            val rebuilt = try {
                val dictionary = session.dictionary()
                withContext(workContext) {
                    val passages = target.map { line ->
                        oldPassages[line.text]?.takeIf { it.generation == dictionary.generation && it.mode == dictionary.mode }
                            ?: analyse(dictionary, line.text)
                    }.let { together(dictionary, target, it) }
                    val detected = try {
                        converter.detect(target.joinToString("\n") { it.text })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        null
                    }
                    var notice: ConversionNotice? = null
                    var converted: List<ConvertedLine?>? = null
                    if (applied != null) {
                        try {
                            // Each line is converted separately so line boundaries are kept (CAM-135).
                            converted = target.map { line ->
                                val old = oldConverted[line.text]
                                if (old != null && old.pair == applied &&
                                    old.passage?.let { it.generation == dictionary.generation && it.mode == dictionary.mode } == true
                                ) old
                                else {
                                    val text = converter.convert(line.text, applied.source, applied.target).text
                                    ConvertedLine(line.text, applied, text, analyse(dictionary, text))
                                }
                            }.let { lines ->
                                val read = together(dictionary, target, lines.map { it.passage })
                                lines.mapIndexed { i, line -> ConvertedLine(line.source, line.pair, line.text, read[i]) }
                            }
                            if (converted.indices.all { converted[it]?.text == target[it].text }) notice = ConversionNotice.NOTHING_TO_CONVERT
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            converted = null
                            notice = ConversionNotice.FAILED
                        }
                    }
                    Rebuilt(dictionary, passages, detected, converted, notice)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                null
            }
            if (generation != textGeneration) return@launch
            busy = false
            if (rebuilt == null) return@launch   // CAM-055: the lines stay as plain text
            apply(target, rebuilt)
        }
    }

    /** The [passages] of [target] with the words chosen from whole sentences, also where one runs over several lines. */
    private suspend fun together(dictionary: Dictionary, target: List<CorrectedLine>, passages: List<AnalysedPassage?>): List<AnalysedPassage?> {
        val out = passages.toMutableList()
        var from = 0
        while (from < target.size) {
            var to = from + 1
            while (to < target.size && passages[to - 1] != null && passages[to] != null && PhotoText.runsOn(target[to - 1].original, target[to].original)) to++
            if (to - from > 1) try {
                dictionary.readTogether(passages.subList(from, to).filterNotNull()).forEachIndexed { i, p -> out[from + i] = p }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Each line keeps its own reading.
            }
            from = to
        }
        return out
    }

    private suspend fun analyse(dictionary: Dictionary, text: String): AnalysedPassage? = try {
        dictionary.analyseChunked(text)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        null
    }

    private fun apply(target: List<CorrectedLine>, rebuilt: Rebuilt) {
        val previous = review
        val previousSelection = selected
        val previousLines = lines
        val dictionary = rebuilt.dictionary
        val next = ReviewText(target.map { it.text }, rebuilt.passages, dictionary.mode, dictionary.generation)
        linePassages = rebuilt.passages
        lines = target
        review = next
        if (rankedAlternatives.isNotEmpty() && previousLines.indices.any { previousLines[it].original !== target.getOrNull(it)?.original }) {
            val ranked = rankedAlternatives.toMap()
            rankedAlternatives.clear()
            for ((ref, texts) in ranked) indexIn(target, previousLines.getOrNull(ref.line))?.let { rankedAlternatives[CharRef(it, ref.char)] = texts }
        }

        var selection = conversion.withDetection(rebuilt.detected)
        if (rebuilt.notice == ConversionNotice.FAILED) selection = selection.showingOriginal()   // GLB-034
        conversion = selection
        conversionNotice = rebuilt.notice
        val converted = rebuilt.converted
        convertedLines = converted ?: emptyList()
        convertedReview = if (converted != null && selection.isConverted) {
            ReviewText(converted.map { it?.text ?: "" }, converted.map { it?.passage }, dictionary.mode, dictionary.generation)
        } else null

        val said = PhotoText(next, target.map { it.original })
        // A corrected character changes no sentence: the voice keeps its place.
        if (player.current != null && spoken?.sentences != said.sentences) player.reset()
        spoken = said
        convertedSpoken = convertedReview?.let { PhotoText(it, target.map { line -> line.original }) }

        // Keep the word sheet on the same character of the re-analysed line.
        val sheet = session.wordSheet
        if (sheet != null && sheet.owner === this) {
            val index = previousSelection?.let { indexIn(target, previousLines.getOrNull(it.line)) }
            if (previous != null && sheet.passage === previous.passage && previousSelection != null && index != null) {
                val line = target[index]
                val offset = next.lineStart(index) + (line.selectableOffset(previousSelection.char) ?: line.charStart(previousSelection.char))
                session.openWordSheet(sheet.copy(passage = next.passage, offset = offset, onSelectionChanged = { moved -> onStepped(next, moved) }, sentence = { at -> sentenceOf(next, at) }))
            } else {
                session.closeWordSheetOf(this)
            }
        }
    }

    // ---- selection and the word sheet (CAM-065…CAM-070) ----

    /** The selected symbol of the original lines, or null (also null while a converted line is selected). */
    val selected: CharRef?
        get() {
            val current = review ?: return null
            val offset = session.selectionFor(this, current.passage) ?: return null
            val line = current.lineAt(offset)
            val char = lines.getOrNull(line)?.charIndexAt(offset - current.lineStart(line)) ?: return null
            return CharRef(line, char)
        }

    /** What the photo marks for [selected]: a whole English word, or the one symbol. */
    internal val marked: List<CharRef>
        get() = selected?.let(::markedAround).orEmpty()

    internal fun markedAround(ref: CharRef): List<CharRef> =
        lines.getOrNull(ref.line)?.marked(ref.char)?.map { CharRef(ref.line, it) }.orEmpty()

    /** Selected offset inside text-view line [line], in the text that view shows. */
    fun selectedOffsetIn(line: Int): Int? {
        val current = textReview ?: return null
        val offset = session.selectionFor(this, current.passage) ?: return null
        return if (current.lineAt(offset) == line) offset - current.lineStart(line) else null
    }

    /** A tap on a glyph of the image (always the original lines, CAM-135). */
    fun tapChar(ref: CharRef, keepOpen: Boolean = false, overlapExtra: (@Composable () -> Unit)? = null) {
        val current = review ?: return
        val offset = imageWordOffset(ref, current) ?: return
        open(current, offset, keepOpen, overlapExtra)
    }

    /** Move between overlapping image hits without stepping or panning the viewer. */
    internal fun selectOverlapChar(ref: CharRef) {
        val current = review ?: return
        if (busy && current.passage.mode != session.mode) return
        val sheet = session.wordSheet ?: return
        if (sheet.owner !== this || sheet.passage !== current.passage) return
        val offset = imageWordOffset(ref, current) ?: return
        session.openWordSheet(sheet.copy(offset = offset))
    }

    internal fun hoverChar(ref: CharRef): WordLookup? {
        val current = review ?: return null
        if (busy && current.passage.mode != session.mode) return null
        return imageWordOffset(ref, current)?.let { WordLookup(current.passage, it) }
    }

    /** The symbols of the word around [ref] on its line, itself included. */
    internal fun wordAround(ref: CharRef): List<CharRef> {
        val current = review ?: return emptyList()
        val offset = imageWordOffset(ref, current) ?: return emptyList()
        val line = lines.getOrNull(ref.line) ?: return emptyList()
        return wordRangeAt(current.passage, offset).mapNotNull { line.charIndexAt(it - current.lineStart(ref.line)) }.distinct().map { CharRef(ref.line, it) }
    }

    private fun imageWordOffset(ref: CharRef, current: ReviewText): Int? {
        val line = lines.getOrNull(ref.line) ?: return null
        val offset = line.selectableOffset(ref.char) ?: return null
        return current.lineStart(ref.line) + offset
    }

    /** A tap on a character of a text-view line; [offset] is relative to that line's displayed text. */
    fun tapText(line: Int, offset: Int) {
        val current = textReview ?: return
        open(current, current.lineStart(line) + offset)
    }

    /** The alternatives of the selected character, shown by the word sheet under its header. */
    private val alternativesRow: @Composable () -> Unit = { AlternativesRow(this) }

    private fun open(
        target: ReviewText,
        offset: Int,
        keepOpen: Boolean = false,
        overlapExtra: (@Composable () -> Unit)? = null,
    ) {
        // CAM-057: taps are ignored until the analysis matches the current dataset.
        if (busy && target.passage.mode != session.mode) return
        val request = WordSheetRequest(
            owner = this,
            passage = target.passage,
            offset = offset,
            mode = target.passage.mode,
            onSelectionChanged = { moved -> onStepped(target, moved) },
            sentence = { at -> sentenceOf(target, at) },
            headerExtra = if (overlapExtra == null) alternativesRow else {
                {
                    overlapExtra()
                    alternativesRow()
                }
            },
        )
        lookUp(target, offset, start = true)
        if (keepOpen) session.openWordSheet(request) else session.toggleWordSheet(request)
    }

    private fun onStepped(target: ReviewText, offset: Int) {
        lookUp(target, offset, start = false)
        val line = target.lineAt(offset)
        val ref = if (target === review) lines.getOrNull(line)?.charIndexAt(offset - target.lineStart(line))?.let { CharRef(line, it) } else null
        focusRequest = OcrFocusRequest(++focusId, line, ref)
    }

    fun changeViewMode(mode: OcrViewMode) {
        if (mode == viewMode) return
        // CAM-135: switching views while converted clears the selection (the passages differ).
        val ref = selected
        focusRequest = when {
            ref == null -> null
            mode == OcrViewMode.TEXT -> OcrFocusRequest(++focusId, ref.line, null)
            else -> OcrFocusRequest(++focusId, ref.line, ref, zoomIn = true)
        }
        if (showingConverted) session.closeWordSheetOf(this)
        viewMode = mode
    }

    // ---- per-character alternatives ----

    /**
     * The original recognised reading at [ref] comes first, followed by alternatives filtered to
     * dataset characters, in the recogniser's order ([Dictionary.characterAlternatives]).
     * The current reading is also included. Empty until [loadAlternatives] has ranked the candidates,
     * and when there is nothing to choose from.
     */
    fun alternatives(ref: CharRef): List<AltChoice> {
        val ranked = rankedAlternatives[ref] ?: return emptyList()
        val line = lines.getOrNull(ref.line) ?: return emptyList()
        val recognised = line.original.chars.getOrNull(ref.char)?.text ?: return emptyList()
        val current = line.chars[ref.char]
        val texts = linkedSetOf(recognised)
        texts += ranked
        texts += current
        if (texts.size < 2) return emptyList()
        return texts.map { AltChoice(it, current = it == current, recognised = it == recognised) }
    }

    fun loadAlternatives(ref: CharRef) {
        if (rankedAlternatives.containsKey(ref)) return
        val char = lines.getOrNull(ref.line)?.original?.chars?.getOrNull(ref.char) ?: return
        val owner = capture ?: return
        session.scope.launch {
            val raw = char.alternatives.map { ScoredText(it.text, it.score.toDouble()) }
            val ranked = try {
                session.dictionary().characterAlternatives(raw).map { it.text }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                raw.map { it.text }
            }
            if (capture === owner) rankedAlternatives[ref] = ranked.take(MAX_ALTERNATIVES)
        }
    }

    /**
     * Replaces the character at [ref] with [text] (one of its alternatives; the recognised reading
     * undoes the correction). The line is re-analysed and the selection stays on that position.
     */
    fun pickAlternative(ref: CharRef, text: String) {
        val index = indexIn(pendingLines, lines.getOrNull(ref.line)) ?: return
        val line = pendingLines[index]
        val next = line.withPick(ref.char, text)
        if (next === line) return
        pendingLines = pendingLines.toMutableList().also { it[index] = next }
        noChinese = pendingLines.none { it.hasHanzi }
        rebuild()
    }

    // ---- script conversion of the recognised text (CAM-135) ----

    fun toggleConversion() {
        if (!conversionEnabled) return
        changeConversion(conversion.toggled(session.script, session.mode))
    }

    fun convert(source: ScriptVariant, target: ScriptVariant) {
        if (!conversionEnabled) return
        changeConversion(conversion.confirmedWith(source, target))
    }

    private fun changeConversion(next: ConversionSelection) {
        conversion = next
        conversionNotice = null
        session.closeWordSheetOf(this)
        if (!next.isConverted) convertedReview = null
        rebuild()
    }

    // ---- sentence actions on the displayed text (MED-020) ----

    /** Displayed text of line [line], or of the whole capture when null. */
    fun displayedText(line: Int?): String {
        val current = textReview
        return when {
            current == null -> if (line == null) lines.joinToString("\n") { it.text } else lines.getOrNull(line)?.text ?: ""
            line == null -> current.text
            else -> current.texts.getOrNull(line) ?: ""
        }
    }

    fun playbackKey(line: Int?): Any = PlaybackKey(this, line, displayedText(line))

    fun togglePlayback(line: Int?) {
        val text = displayedText(line).trim()
        if (text.isNotEmpty()) session.speak(playbackKey(line), text, session.mode)
    }

    fun translate(line: Int?) {
        val capped = TranslateText.cap(displayedText(line))
        if (capped.text.isEmpty()) return
        if (capped.truncated) showNotice("Only the first part was sent to translate.")
        session.env.translator.translate(capped.text, translateSourceTag())
    }

    suspend fun copy(line: Int?): Boolean {
        val text = displayedText(line).trim()
        return text.isNotEmpty() && session.env.clipboard.writeText(text)
    }

    private fun translateSourceTag(converted: Boolean = convertedReview != null): String {
        val applied = conversion.applied
        return session.chineseTag(if (converted && applied != null) applied.target.isSimplified else originalSimplified())
    }

    /** Whether the photo's own text is Simplified; the script of the settings where it does not show. */
    private fun originalSimplified(): Boolean = when (conversion.detected?.kind) {
        DetectedKind.SIMPLIFIED -> true
        DetectedKind.TRADITIONAL -> false
        else -> session.script == Script.SIMPLIFIED
    }

    // ---- save photo (CAM-071…CAM-084) ----

    val canSave: Boolean get() = capture?.original != null

    /** Saves the original capture once; a second call for the same capture writes nothing (CAM-072, CAM-128). */
    fun savePhoto() {
        val target = capture ?: return
        val bytes = target.original ?: return
        if (saveState == SaveState.SAVING || saveState == SaveState.SAVED) return
        val writer = platform ?: return
        saveState = SaveState.SAVING
        session.scope.launch {
            val saved = try {
                writer.savePhoto(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                false
            }
            if (capture !== target) return@launch
            saveState = if (saved) SaveState.SAVED else SaveState.FAILED
            showNotice(if (saved) writer.savedMessage else "Could not save the photo.")
        }
    }

    private fun showNotice(text: String) {
        notice = text
        noticeJob?.cancel()
        noticeJob = session.scope.launch {
            delay(NOTICE_MS)
            if (notice == text) notice = null
        }
    }

    fun close() {
        jobs.forEach { it.cancel() }
        inputGeneration++
        discard()
        syncBack()
        recognition.close()
        recognizer?.close()   // CAM-092
        recognizer = null
    }

    private data class PlaybackKey(val owner: Any, val line: Int?, val text: String)

    companion object {
        private const val NOTICE_MS = 3_000L
        private const val INCOMPLETE_NOTICE_MS = 6_000L
        const val MAX_ALTERNATIVES = 10
        private var current: OcrStateHolder? = null

        /** The holder of [session], created on first use and kept for the life of the process. */
        fun of(session: AppSession): OcrStateHolder {
            current?.let { if (it.session === session) return it else it.close() }
            return OcrStateHolder(session).also { current = it }
        }
    }
}
