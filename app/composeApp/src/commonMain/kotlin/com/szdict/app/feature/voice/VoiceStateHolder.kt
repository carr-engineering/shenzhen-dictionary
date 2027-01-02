package com.szdict.app.feature.voice

import com.szdict.app.benchmark.benchmarkVoice
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.ui.kit.AltChoice
import com.szdict.app.feature.conversion.ConversionPair
import com.szdict.app.feature.conversion.ConversionRules
import com.szdict.app.feature.conversion.ConversionSelection
import com.szdict.app.feature.conversion.DetectedKind
import com.szdict.app.feature.conversion.DetectedScript
import com.szdict.app.feature.conversion.ScriptConverter
import com.szdict.app.feature.conversion.ScriptConverters
import com.szdict.app.feature.conversion.ScriptVariant
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.PassageSegment
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.VoiceLanguage
import kotlin.coroutines.CoroutineContext
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One line of the transcript (VOICE-030). [recognised] is what the recogniser heard, [display] what is
 * shown: that text with the user's corrections and its script conversion (VOICE-034, VOICE-044).
 * [passage] is the analysis of [display]. While a newer text is being analysed, the line stays as it
 * is (VOICE-033). [settled]: [display] is all of [recognised], analysed.
 */
@Immutable
data class VoiceUtterance(
    val id: Long,
    val recognised: String,
    val display: String,
    val passage: AnalysedPassage?,
    val settled: Boolean,
)

/** The user's choice of [now] for what the recogniser heard as [was], [at] an offset of its text (VOICE-044). */
internal data class VoicePick(val at: Int, val was: String, val now: String) {
    val end: Int get() = at + was.length
}

internal fun String.withPicks(picks: List<VoicePick>): String {
    var text = this
    // A pick holds as long as the recogniser hears the same there. Both have one length, so offsets stay.
    for (p in picks) if (startsWith(p.was, p.at)) text = text.replaceRange(p.at, p.end, p.now)
    return text
}

enum class VoicePhase {
    IDLE,

    /** Start was tapped; the permission prompt may be showing. */
    STARTING,
    LISTENING,

    /** Capture has ended; the recogniser is committing what it has. */
    STOPPING,
}

enum class VoiceModelState { UNLOADED, LOADING, READY, FAILED }

/** Recoverable failures shown in the status line (GLB-034); [label] is the English text. */
enum class VoiceError(val label: String) {
    MIC_UNAVAILABLE("The microphone is unavailable right now."),
    MODEL_UNAVAILABLE("Voice transcription is unavailable."),
}

/**
 * State of the Voice destination (VOICE-001…VOICE-096). It outlives the screen's composable so the
 * transcript survives destination switches and configuration changes (VOICE-060); nothing is
 * persisted. The screen calls [enter] / [leave]; everything else is driven by the ports.
 *
 * Operation families (VOICE-080): recogniser events are applied in order on the UI thread; the
 * live utterance is converted and analysed latest-only; every committed utterance is analysed by
 * its own job, never superseded by live updates.
 *
 * Call every method from the UI thread of the session's scope. State is Compose snapshot state.
 */
class VoiceStateHolder(
    private val session: AppSession,
    private val services: VoiceServices? = session.env.service(VoiceServices.KEY),
    converter: ScriptConverter? = null,
    private val analysisContext: CoroutineContext = Dispatchers.Default,
) {
    private val converter: ScriptConverter by lazy { converter ?: ScriptConverters.get(session.env) }
    private val scope = session.scope

    /** False on a platform or build without the voice services: the destination is unavailable. */
    val available: Boolean get() = services != null

    // ---- transcript ----

    private val _utterances = mutableStateListOf<VoiceUtterance>()

    /** Committed utterances, oldest first. Their ids and (for a given conversion) offsets never change. */
    val utterances: List<VoiceUtterance> get() = _utterances

    /** The utterance being spoken, or null. */
    var live: VoiceUtterance? by mutableStateOf(null)
        private set

    val isEmpty: Boolean get() = _utterances.isEmpty() && live == null

    // ---- listening ----

    var phase: VoicePhase by mutableStateOf(VoicePhase.IDLE)
        private set
    var modelState: VoiceModelState by mutableStateOf(VoiceModelState.UNLOADED)
        private set
    var packState: VoicePackState by mutableStateOf(services?.modelPack?.state?.value ?: VoicePackState.Failed(retryable = false))
        private set
    var permissionStatus: MicPermissionStatus by mutableStateOf(MicPermissionStatus.NOT_REQUESTED)
        private set
    var error: VoiceError? by mutableStateOf(null)
        private set

    /** Input level 0…1 while listening (VOICE-003). */
    var inputLevel: Float by mutableFloatStateOf(0f)
        private set

    val listening: Boolean get() = phase == VoicePhase.LISTENING

    val canStart: Boolean get() = services != null && packState == VoicePackState.Present && phase == VoicePhase.IDLE
    val canStop: Boolean get() = phase == VoicePhase.STARTING || phase == VoicePhase.LISTENING ||
        (pendingStart && (phase == VoicePhase.STOPPING || packState is VoicePackState.Downloading))
    val showStop: Boolean get() = canStop || phase == VoicePhase.STOPPING
    val hasLanguageSelector: Boolean get() = languagePack != null

    /** What went wrong, for the status line (VOICE-002), or null. */
    val status: String? get() = error?.label

    /** What the microphone is doing, for the one indicator under the transcript (VOICE-043); null when it is off. */
    val activity: String?
        get() = when (phase) {
            VoicePhase.STARTING -> "Preparing…"
            VoicePhase.LISTENING -> if (modelState == VoiceModelState.READY) "Listening…" else "Preparing…"
            VoicePhase.STOPPING -> if (pendingStart) "Preparing…" else "Stopping…"
            VoicePhase.IDLE -> if (packState == VoicePackState.Checking && isEmpty) "Preparing…" else null
        }

    // ---- script conversion (VOICE-096) ----

    /** One script-conversion selection for the whole transcript (VOICE-034). */
    var selection: ConversionSelection by mutableStateOf(defaultSelection())
        private set
    private var userChose = false

    // ---- selection: anchored by (utterance, offset) so it survives every transcript change (VOICE-031) ----

    private data class Anchor(val id: Long, val offset: Int)

    private var anchor: Anchor? by mutableStateOf(null)

    /** The displayed text of the anchor's utterance when the anchor was last placed, to follow revisions (VOICE-041). */
    private var anchorText: String = ""

    // ---- internals ----

    private class Rendered(val display: String, val passage: AnalysedPassage?)

    /** The utterance being spoken as last heard; [live] follows once it is analysed. */
    private class Heard(val id: Long, val text: String)
    private data class LiveRequest(val id: Long, val text: String, val picks: List<VoicePick>, val pair: ConversionPair?)

    private var heard: Heard? = null
    private var liveJob: Job? = null
    private var shownFor: LiveRequest? = null
    private val picks = HashMap<Long, List<VoicePick>>()
    private val commitJobs = HashMap<Long, Job>()
    private var reanalysisJob: Job? = null
    private var nextId = 1L

    private var entered = false
    private var foreground = services?.foreground?.foreground?.value ?: true
    private var pendingStart by mutableStateOf(false)
    private val languagePack = services?.modelPack as? LanguageVoiceModelPack
    private var configuredLanguage: VoiceLanguage? = null
    private var releaseAfterListening = false
    private var listenJob: Job? = null
    private var modelJob: Job? = null
    private var stopSignal: CompletableDeferred<Unit>? = null
    private var lastSound = 0L

    /** The recogniser's current utterance text as reported, and the part of it dropped by `Clear`. */
    private var rawLive = ""
    private var discardPrefix = ""
    private var discardUntilEndpoint = false

    /** The mode and script the transcript was last converted and analysed for. */
    private var analysedFor = session.mode to session.script

    private val jobs: List<Job> = listOfNotNull(
        // A mode or script change re-analyses everything (VOICE-092).
        scope.launch {
            session.settings.map { it.dictionaryMode to it.script }.distinctUntilChanged().collect {
                if (it == analysedFor) return@collect
                analysedFor = it
                if (!userChose) selection = defaultSelection()
                reanalyseAll()
            }
        },
        // Recording and playback are exclusive (VOICE-063, MED-002): playback started elsewhere ends listening.
        scope.launch { session.playing.collect { if (it != null) stopListening() } },
        languagePack?.let {
            scope.launch {
                session.settings.map { it.voiceLanguage }.distinctUntilChanged().collect(::applyLanguage)
            }
        },
        services?.let { s ->
            scope.launch {
                s.modelPack.state.collect { state ->
                    packState = state
                    if (state == VoicePackState.Present) {
                        prepareListening()
                    } else {
                        // The platform removed the pack (VOICE-095): back to the download panel.
                        stopOrRelease()
                        if (state is VoicePackState.Failed && !state.retryable) pendingStart = false
                    }
                }
            }
        },
        services?.let { s ->
            scope.launch {
                s.foreground.foreground.collect { fg ->
                    foreground = fg
                    if (!fg) {
                        pendingStart = false
                        stopOrRelease()   // VOICE-062: no background recording
                    } else if (entered) {
                        refreshPermission()   // VOICE-011: re-checked on every resume
                        preparePack(s.modelPack)
                    }
                }
            }
        },
    )

    // ------------------------------------------------------------------ destination lifecycle

    /** Opens Voice once per destination visit, including across dictionary and layout recompositions. */
    fun enter() {
        val s = services ?: return
        if (entered) return
        applyLanguage(session.settings.value.voiceLanguage)
        entered = true
        pendingStart = session.settings.value.voiceAutoStart
        refreshPermission()
        if (foreground) preparePack(s.modelPack)
    }

    /** The destination was left (VOICE-061): commit, stop the microphone, release the model. */
    fun leave() {
        entered = false
        pendingStart = false
        stopOrRelease()
    }

    fun selectLanguage(language: VoiceLanguage) {
        if (languagePack != null) session.updateSettings { it.copy(voiceLanguage = language) }
    }

    private fun applyLanguage(language: VoiceLanguage) {
        val pack = languagePack ?: return
        if (configuredLanguage == language) return
        configuredLanguage = language
        if (phase == VoicePhase.STARTING || phase == VoicePhase.LISTENING) pendingStart = true
        stopOrRelease()
        pack.selectLanguage(language)
        packState = pack.state.value
        if (entered && foreground) preparePack(pack)
    }

    private fun preparePack(pack: VoiceModelPack) {
        pack.refresh()
        packState = pack.state.value
        if (packState == VoicePackState.Present) prepareListening()
    }

    private fun prepareListening() {
        if (!entered || !foreground || !canStart) return
        ensureModel()
        if (pendingStart) startListening()
    }

    fun refreshPermission() {
        permissionStatus = services?.permission?.status() ?: return
    }

    fun openPermissionSettings() {
        services?.permission?.openSettings()
    }

    /** `Retry` / `Download now` of the download panel (VOICE-095). */
    fun requestModel() {
        services?.modelPack?.request()
    }

    private fun ensureModel() {
        val s = services ?: return
        if (modelState == VoiceModelState.LOADING || modelState == VoiceModelState.READY) return
        modelState = VoiceModelState.LOADING
        modelJob = scope.launch {
            modelState = try {
                s.recognizer.load()
                VoiceModelState.READY
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                VoiceModelState.FAILED
            }
        }
    }

    private fun releaseModel() {
        val s = services ?: return
        modelJob?.cancel()
        modelJob = null
        if (modelState != VoiceModelState.UNLOADED) {
            s.recognizer.release()
            modelState = VoiceModelState.UNLOADED
        }
    }

    /** Ends any session (committing the live utterance) and releases the model once it has ended. */
    private fun stopOrRelease() {
        if (phase == VoicePhase.IDLE) {
            releaseModel()
        } else {
            releaseAfterListening = true
            finishListening()
        }
    }

    // ------------------------------------------------------------------ listening

    fun toggleListening() {
        if (!showStop) return startListening()
        // The button is often tapped on the last syllable, and the microphone hands its sound over in pieces:
        // it stays open a moment longer (VOICE-025).
        lastSound = LAST_SOUND_MS
        stopListening()
    }

    /** Start (VOICE-003): asks for the microphone at this moment of use (VOICE-010), then listens. */
    fun startListening() {
        val s = services ?: return
        if (!canStart || !entered || !foreground) return
        pendingStart = false
        error = null
        phase = VoicePhase.STARTING
        listenJob = scope.launch {
            try {
                var status = s.permission.status()
                if (status != MicPermissionStatus.GRANTED) status = s.permission.request()
                permissionStatus = status
                if (status != MicPermissionStatus.GRANTED || !entered || !foreground) return@launch
                session.stopPlayback()   // VOICE-063
                ensureModel()
                listen(s)
            } finally {
                phase = VoicePhase.IDLE
                inputLevel = 0f
                stopSignal = null
                rawLive = ""
                discardPrefix = ""
                discardUntilEndpoint = false
                if (releaseAfterListening || !entered || !foreground) releaseModel()
                releaseAfterListening = false
                if (pendingStart) prepareListening()
            }
        }
    }

    /** Stop: ends capture at once; the recogniser then commits a non-empty live utterance (VOICE-025). */
    fun stopListening() {
        pendingStart = false
        finishListening()
    }

    /** Hands the microphone to someone else: ends listening and waits until it is closed. It does not start again by itself. */
    suspend fun pause() {
        stopListening()
        withTimeoutOrNull(PAUSE_MS) { androidx.compose.runtime.snapshotFlow { phase }.first { it == VoicePhase.IDLE } }
    }

    private fun finishListening() {
        when (phase) {
            VoicePhase.STARTING -> listenJob?.cancel()
            VoicePhase.LISTENING -> {
                phase = VoicePhase.STOPPING
                inputLevel = 0f
                stopSignal?.complete(Unit)
            }
            else -> Unit
        }
    }

    private suspend fun listen(s: VoiceServices) = coroutineScope {
        val stop = CompletableDeferred<Unit>()
        stopSignal = stop
        lastSound = 0
        phase = VoicePhase.LISTENING
        // Audio is buffered in memory until the model is ready (VOICE-022) and never dropped (VOICE-081).
        val audio = Channel<FloatArray>(Channel.UNLIMITED)
        val pump = launch {
            try {
                s.capture.frames().collect { frame ->
                    if (phase == VoicePhase.LISTENING) inputLevel = maxOf(levelOf(frame), inputLevel * LEVEL_DECAY)
                    audio.send(frame)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = VoiceError.MIC_UNAVAILABLE   // VOICE-012
            } finally {
                audio.close()
                // Ended by a failure or an interruption (VOICE-062): the button returns to Start.
                if (phase == VoicePhase.LISTENING) phase = VoicePhase.STOPPING
                inputLevel = 0f
            }
        }
        val stopper = launch {
            stop.await()
            delay(lastSound)
            pump.cancel()
        }
        try {
            modelJob?.join()
            if (modelState != VoiceModelState.READY) throw SpeechModelException()
            s.recognizer.transcribe(audio.receiveAsFlow()).collect(::onEvent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            modelState = VoiceModelState.FAILED   // the next start loads again (ARCH-122)
            error = VoiceError.MODEL_UNAVAILABLE   // VOICE-023
        } finally {
            stopper.cancel()
            pump.cancel()
        }
    }

    // ------------------------------------------------------------------ recogniser events

    private fun onEvent(event: SpeechEvent) {
        when (event) {
            is SpeechEvent.Live -> {
                rawLive = event.text
                onLive(visible(event.text))
            }
            is SpeechEvent.Committed -> {
                val text = visible(event.text)
                rawLive = ""
                discardPrefix = ""
                discardUntilEndpoint = false
                onCommitted(text)
            }
            SpeechEvent.Endpoint -> {
                rawLive = ""
                discardPrefix = ""
                discardUntilEndpoint = false
                dropLive()
            }
        }
    }

    /** The recogniser's text without what `Clear` removed from the current utterance (VOICE-050). */
    private fun visible(raw: String): String {
        if (discardUntilEndpoint) return ""
        if (discardPrefix.isEmpty()) return raw.trim()
        if (!raw.startsWith(discardPrefix)) {
            // A revised provisional result may contain words the user just cleared.
            discardUntilEndpoint = true
            return ""
        }
        return raw.substring(discardPrefix.length).trim()
    }

    /** A recogniser update of the live utterance. The line changes once, when its words are known (VOICE-033). */
    private fun onLive(text: String) {
        val current = heard
        if (text.isBlank()) {
            if (current != null) dropLive()
            return
        }
        if (current?.text == text) return
        heard = Heard(current?.id ?: nextId++, text)
        analyseLive()
    }

    /**
     * Analyses the newest text of the live utterance, again and again until nothing newer waits. An
     * analysis that has begun is finished and shown: a fast speaker still sees the line grow.
     */
    private fun analyseLive() {
        if (liveJob?.isActive == true) return
        liveJob = scope.launch {
            var done: LiveRequest? = null
            while (true) {
                val h = heard ?: break
                val request = LiveRequest(h.id, h.text, picksOf(h.id), selection.applied)
                if (request == done) break
                val rendered = render(request.text, request.picks, request.pair)
                done = request
                if (heard?.id != h.id) continue
                live = settledUtterance(live?.takeIf { it.id == h.id }, h.id, h.text, rendered)
                shownFor = request
                syncSheet()
            }
        }
    }

    private fun stopLiveAnalysis() {
        liveJob?.cancel()
        liveJob = null
        shownFor = null
    }

    private fun picksOf(id: Long): List<VoicePick> = picks[id].orEmpty()

    /** An endpoint (or stop) closed the utterance: it is frozen and analysed once (VOICE-032). */
    private fun onCommitted(text: String) {
        if (text.isBlank()) {
            dropLive()
            return
        }
        val id = heard?.id ?: nextId++
        val shown = live?.takeIf { it.id == id }
        // The live analysis is reused when it already covers the whole utterance.
        val complete = shown != null && shown.settled && shownFor == LiveRequest(id, text, picksOf(id), selection.applied)
        stopLiveAnalysis()
        heard = null
        live = null
        _utterances += if (complete) shown!! else VoiceUtterance(id, text, shown?.display ?: text.withPicks(picksOf(id)), shown?.passage, settled = false)
        if (complete) findDoubts(id) else analyseCommitted(id, text)
        syncSheet()
    }

    private fun dropLive() {
        val current = heard ?: return
        stopLiveAnalysis()
        heard = null
        live = null
        if (anchor?.id == current.id) closeSheet()
        syncSheet()
    }

    private fun analyseCommitted(id: Long, text: String) {
        val pair = selection.applied
        commitJobs.remove(id)?.cancel()
        commitJobs[id] = scope.launch {
            val rendered = render(text, picksOf(id), pair)
            commitJobs.remove(id)
            replaceCommitted(id, rendered)
        }
    }

    private fun replaceCommitted(id: Long, rendered: Rendered) {
        val index = _utterances.indexOfFirst { it.id == id }
        if (index < 0) return
        val previous = _utterances[index]
        _utterances[index] = settledUtterance(previous, id, previous.recognised, rendered)
        findDoubts(id)
        syncSheet()
    }

    // ------------------------------------------------------------------ doubtful words (VOICE-045)

    /** Of each committed utterance: the text that was judged, and its words that may be others. */
    private val doubts = mutableStateMapOf<Long, Pair<String, List<IntRange>>>()

    /** The words of [utterance] to mark. The line that is still spoken has none: its sentence is not complete. */
    internal fun doubtful(utterance: VoiceUtterance): List<IntRange> {
        val (text, words) = doubts[utterance.id] ?: return emptyList()
        // Offsets agree unless a conversion changed the length.
        return if (text.length == utterance.display.length && text == utterance.recognised.withPicks(picksOf(utterance.id))) words else emptyList()
    }

    private fun findDoubts(id: Long) {
        val text = _utterances.firstOrNull { it.id == id }?.recognised?.withPicks(picksOf(id)) ?: return
        if (doubts[id]?.first == text) return
        scope.launch {
            val words = try {
                withContext(analysisContext) { session.dictionary(spoken).doubtfulWords(text) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return@launch
            }
            if (_utterances.none { it.id == id }) return@launch
            // A word that the user has chosen is not in doubt.
            val chosen = picksOf(id)
            doubts[id] = text to words.filter { w -> chosen.none { it.at <= w.last && w.first < it.end } }
        }
    }

    private fun settledUtterance(previous: VoiceUtterance?, id: Long, text: String, rendered: Rendered): VoiceUtterance {
        // A failed analysis keeps the previous one when it is of the same text (GLB-034).
        val passage = rendered.passage ?: previous?.passage?.takeIf { it.text == rendered.display }
        return VoiceUtterance(id, text, rendered.display, passage, settled = rendered.passage != null)
    }

    private suspend fun converted(text: String, pair: ConversionPair?): String = if (pair == null) text else try {
        converter.convert(text, pair.source, pair.target).text
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        text   // a failed conversion keeps the original on screen (GLB-034)
    }

    /** Corrections, conversion, then analysis of the displayed text, off the UI thread (VOICE-034, VOICE-096). */
    private suspend fun render(text: String, picks: List<VoicePick>, pair: ConversionPair?): Rendered {
        val display = converted(text.withPicks(picks), pair)
        val passage = try {
            withContext(analysisContext) { session.dictionary().analyse(display, SegmentationMode.HANZI) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
        return Rendered(display, passage)
    }

    /** Mode, script, conversion or data changed: every utterance is converted and analysed again (VOICE-032). */
    private fun reanalyseAll() {
        closeSheet()
        alikes.clear()
        commitJobs.values.forEach { it.cancel() }
        commitJobs.clear()
        reanalysisJob?.cancel()
        stopLiveAnalysis()
        analyseLive()
        val pair = selection.applied
        val pending = _utterances.map { it.id to it.recognised }
        if (pending.isEmpty()) return
        reanalysisJob = scope.launch {
            for ((id, text) in pending) replaceCommitted(id, render(text, picksOf(id), pair))
        }
    }

    // ------------------------------------------------------------------ actions

    /** `Clear` (VOICE-050): empties the transcript; listening continues with a fresh live utterance. */
    fun clear() {
        closeSheet()
        commitJobs.values.forEach { it.cancel() }
        commitJobs.clear()
        reanalysisJob?.cancel()
        stopLiveAnalysis()
        _utterances.clear()
        doubts.clear()
        picks.clear()
        alikes.clear()
        heard = null
        live = null
        discardPrefix = rawLive
        // The conversion choice holds until Clear; then the default applies again (VOICE-096).
        userChose = false
        selection = defaultSelection()
    }

    /** The transcript as displayed, one line per utterance, including the live one (VOICE-050). */
    fun transcriptText(): String = lines().joinToString("\n") { it.display }

    suspend fun copy(): Boolean {
        val text = transcriptText()
        return text.isNotBlank() && session.env.clipboard.writeText(text)
    }

    /** The split button's main action: convert, or show the original. */
    fun toggleConversion() {
        if (!isEmpty) changeConversion(selection.toggled(session.script, session.mode))
    }

    /** `Convert` in the conversion dialog. */
    fun convert(source: ScriptVariant, target: ScriptVariant) {
        if (!isEmpty && ConversionRules.isTargetEnabled(source, target)) changeConversion(selection.confirmedWith(source, target))
    }

    private fun changeConversion(next: ConversionSelection) {
        userChose = true
        if (next == selection) return
        selection = next
        reanalyseAll()
    }

    /**
     * On by default when the user's script is Traditional: `s2hk` in Cantonese mode, `s2t` in
     * Mandarin mode (VOICE-096). The recognised text is always treated as Simplified.
     */
    private fun defaultSelection(): ConversionSelection {
        val recognised = ConversionSelection(detected = DetectedScript(DetectedKind.SIMPLIFIED, ScriptVariant.SIMPLIFIED, true))
        if (session.script != Script.TRADITIONAL) return recognised
        val target = ConversionRules.defaultTarget(ScriptVariant.SIMPLIFIED, session.mode)
        return recognised.copy(applied = ConversionPair(ScriptVariant.SIMPLIFIED, target))
    }

    // ------------------------------------------------------------------ word sheet (VOICE-040…042)

    /** A character of [utteranceId] was tapped. */
    fun onTap(utteranceId: Long, offset: Int) {
        val target = Anchor(utteranceId, offset)
        if (anchor == target && session.wordSheet?.owner === this && !session.wordLookupWithMouse) {
            anchor = null
            session.closeWordSheet()
            return
        }
        val (passage, base) = transcriptPassage(target) ?: return
        anchor = target
        anchorText = passage.text.substring(base, base + lineLength(passage.text, base))
        session.openWordSheet(
            WordSheetRequest(
                owner = this,
                passage = passage,
                offset = base + offset,
                mode = passage.mode,
                onSelectionChanged = ::onSheetMoved,
                headerExtra = { VoiceAlternatives(this) },
            ),
        )
    }

    /** The selected offset inside [utterance], or null. */
    fun selectedOffset(utterance: VoiceUtterance): Int? {
        val selected = anchor ?: return null
        if (selected.id != utterance.id || session.wordSheet?.owner !== this) return null
        return selected.offset.takeIf { it < utterance.display.length }
    }

    /** Stepping moved the selection; it may have crossed into another utterance (VOICE-042). */
    private fun onSheetMoved(offset: Int) {
        var base = 0
        for (line in lines()) {
            if (offset < base + line.display.length) {
                anchor = Anchor(line.id, offset - base)
                anchorText = line.display
                return
            }
            base += line.display.length + 1
        }
    }

    /**
     * The sheet looks at the whole transcript as one passage — utterances joined by line breaks —
     * so stepping crosses utterances in order. Committed text never moves, and the live utterance
     * is last, so the sheet is simply handed the new passage as the transcript grows and stays
     * open, refreshing in place (VOICE-041, VOICE-094).
     */
    private fun syncSheet() {
        val sheet = session.wordSheet
        if (sheet == null || sheet.owner !== this) {
            anchor = null
            return
        }
        var selected = anchor ?: return
        // The sheet closes only when the selected utterance is gone. When the recogniser revised it,
        // the selection follows to the character now in the same place (OffsetRemap).
        val line = lines().firstOrNull { it.id == selected.id }
        if (line == null) {
            closeSheet()
            return
        }
        if (line.display != anchorText) {
            val moved = OffsetRemap.map(anchorText, line.display, selected.offset)
            if (moved == null) {
                closeSheet()
                return
            }
            selected = Anchor(selected.id, moved)
            anchor = selected
            anchorText = line.display
        }
        // Its line is waiting for an analysis: keep the sheet as it is until the analysis arrives.
        val (passage, base) = transcriptPassage(selected) ?: return
        val offset = base + selected.offset
        if (offset != sheet.offset || passage != sheet.passage) {
            session.openWordSheet(sheet.copy(passage = passage, offset = offset))
        }
    }

    private fun closeSheet() {
        anchor = null
        anchorText = ""
        session.closeWordSheetOf(this)
    }

    // ------------------------------------------------------------------ "Could also be" (VOICE-044)

    /** A stretch of what was heard whose word the user may change. */
    internal data class Spot(val id: Long, val at: Int, val was: String)

    private class Alike(val text: String, val shown: String)

    /** By the sounds of the language that was spoken, whatever the dictionary on screen. */
    private val spoken: DictMode get() = if (configuredLanguage == VoiceLanguage.CANTONESE) DictMode.CANTONESE else DictMode.MANDARIN

    /** For each spot asked for: first what was heard, then what sounds the same. */
    private val alikes = mutableStateMapOf<Spot, List<Alike>>()

    private fun recognisedOf(id: Long): String? = heard?.takeIf { it.id == id }?.text ?: _utterances.firstOrNull { it.id == id }?.recognised

    /** The spot of the selected character: the choice made there before, else the word it is in. */
    internal val spot: Spot?
        get() {
            val selected = anchor ?: return null
            val line = lines().firstOrNull { it.id == selected.id } ?: return null
            val text = line.recognised
            // Offsets of the screen and of what was heard agree unless a conversion changed the length.
            if (line.display.length > text.length || (line.settled && line.display.length != text.length)) return null
            picksOf(line.id).firstOrNull { selected.offset in it.at until it.end && text.startsWith(it.was, it.at) }?.let { return Spot(line.id, it.at, it.was) }
            val word = line.passage?.segmentAt(selected.offset)?.takeIf { it.matched && it.end <= text.length } ?: return null
            return Spot(line.id, word.start, text.substring(word.start, word.end))
        }

    internal fun alternatives(spot: Spot): List<AltChoice> {
        val found = alikes[spot] ?: return emptyList()
        if (found.size < 2) return emptyList()
        val now = recognisedOf(spot.id)?.withPicks(picksOf(spot.id))?.substring(spot.at, spot.at + spot.was.length)
        return found.map { AltChoice(it.shown, current = it.text == now, recognised = it.text == spot.was) }
    }

    internal suspend fun loadAlternatives(spot: Spot) {
        if (spot in alikes) return
        val text = recognisedOf(spot.id)?.withPicks(picksOf(spot.id).filter { it.end <= spot.at || it.at >= spot.at + spot.was.length }) ?: return
        val pair = selection.applied
        val found = try {
            withContext(analysisContext) { session.dictionary(spoken).soundAlikes(text, spot.at, spot.at + spot.was.length) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return
        }
        val all = (listOf(spot.was) + found.filter { it.length == spot.was.length }).distinct().map { Alike(it, converted(it, pair)) }
        if (pair == selection.applied) alikes[spot] = all.distinctBy { it.shown }
    }

    /** Puts [shown], one of the [alternatives], in the place of [spot]; what was heard undoes the choice. */
    internal fun pickAlternative(spot: Spot, shown: String) {
        val text = alikes[spot]?.firstOrNull { it.shown == shown }?.text ?: return
        val end = spot.at + spot.was.length
        val others = picksOf(spot.id).filter { it.end <= spot.at || it.at >= end }
        val next = if (text == spot.was) others else others + VoicePick(spot.at, spot.was, text)
        if (next == picksOf(spot.id)) return
        picks[spot.id] = next
        if (heard?.id == spot.id) analyseLive() else recognisedOf(spot.id)?.let { analyseCommitted(spot.id, it) }
    }

    private fun lineLength(text: String, base: Int): Int = text.indexOf('\n', base).let { if (it < 0) text.length else it } - base

    private fun lines(): List<VoiceUtterance> = live?.let { _utterances + it } ?: _utterances

    /** The transcript passage and the base offset of [target]'s utterance in it, or null when it cannot be selected. */
    private fun transcriptPassage(target: Anchor): Pair<AnalysedPassage, Int>? {
        val lines = lines()
        val line = lines.firstOrNull { it.id == target.id } ?: return null
        val template = line.passage ?: return null
        if (target.offset >= line.display.length) return null
        val text = StringBuilder()
        val segments = ArrayList<PassageSegment>()
        val covered = ArrayList<Int>()
        val english = ArrayList<com.szdict.core.api.EnglishSegment>()
        var targetBase = 0
        for ((index, each) in lines.withIndex()) {
            if (index > 0) text.append('\n')
            val base = text.length
            if (each.id == target.id) targetBase = base
            text.append(each.display)
            // An analysis from another mode or data generation (mid re-analysis) contributes text only.
            val passage = each.passage?.takeIf {
                it.text == each.display && it.mode == template.mode && it.generation == template.generation
            } ?: continue
            for (s in passage.segments) segments += if (base == 0) s else s.copy(start = s.start + base)
            for (o in passage.coveredOffsets) covered += o + base
            for (e in passage.english) english += e.shifted(base)
        }
        return AnalysedPassage(text.toString(), template.mode, template.segmentation, template.generation, segments, covered, english) to targetBase
    }

    fun close() {
        leave()
        listenJob?.cancel()
        jobs.forEach { it.cancel() }
        commitJobs.values.forEach { it.cancel() }
        reanalysisJob?.cancel()
        stopLiveAnalysis()
        closeSheet()
    }

    companion object {
        private const val LEVEL_DECAY = 0.82f
        private const val LAST_SOUND_MS = 300L

        /** The longest wait for the last words before the microphone is taken over. */
        private const val PAUSE_MS = 1_500L
        private var current: VoiceStateHolder? = null

        /** The holder of [session], created on first use and kept for the life of the process. */
        fun of(session: AppSession): VoiceStateHolder {
            current?.let { if (it.session === session) return it else it.close() }
            return VoiceStateHolder(session, benchmarkVoice() ?: session.env.service(VoiceServices.KEY)).also { current = it }
        }

        /** Loudness of a frame mapped to 0…1 over a 50 dB range. */
        internal fun levelOf(frame: FloatArray): Float {
            if (frame.isEmpty()) return 0f
            var sum = 0.0
            for (s in frame) sum += s * s
            val rms = sqrt(sum / frame.size)
            if (rms <= 1e-6) return 0f
            return ((20 * log10(rms) + 55) / 50).toFloat().coerceIn(0f, 1f)
        }
    }
}
