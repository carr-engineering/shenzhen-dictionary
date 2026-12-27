@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)

package com.szdict.app.feature.books

import com.szdict.app.feature.voice.VoiceModelPack
import com.szdict.app.feature.voice.VoicePackState
import com.szdict.app.platform.preparePlaybackSession
import com.szdict.app.platform.readFileBytes
import com.szdict.app.platform.runOnMain
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlin.time.TimeSource
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioEngineConfigurationChangeNotification
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioPCMBuffer
import platform.AVFAudio.AVAudioPlayerNode
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.Foundation.NSLog
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSRange
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.NSObject
import platform.posix.memcpy

/** NeuTTS as the Swift host calls it (iosApp/SZDict/BookVoice.swift). Every call comes from one thread; an error is returned as text. */
interface NeuTtsEngine {
    fun open(directory: String): String?
    fun chooseVoice(path: String, transcript: String, language: String): String?
    fun say(text: String, language: String, listener: NeuTtsListener): String?
    fun close()
}

interface NeuTtsListener {
    /** [count] floats, 24 kHz mono, valid during the call; false stops. */
    fun onAudio(samples: COpaquePointer, count: Int): Boolean
    fun onWord(text: String, start: Double, end: Double)
}

/** Reads books aloud with NeuTTS where the app has its files, else with the system's voice (MED-100). */
class IosBookSpeech : BookSpeech {
    private val files: IosVoiceFiles? = if (engine == null) null else IosVoiceFiles.find(hosted)
    private val reader = files?.let { NeuTtsReader(engine!!, it) }
    private val _voices = MutableStateFlow(voicesFor(files?.state?.value))
    override val voices: StateFlow<List<BookVoice>> = _voices
    override val pack: VoiceModelPack? = files
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val system by lazy { SystemReader() }

    init {
        if (files != null) {
            scope.launch { files.state.collect { _voices.value = voicesFor(it) } }
            files.refresh()
        }
    }

    private fun voicesFor(state: VoicePackState?): List<BookVoice> = if (state is VoicePackState.Present) neuTtsVoices(VOICES) else emptyList()

    override suspend fun speak(sentence: String, following: List<SpokenPiece>, voice: BookVoice?, languageTag: String, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit): Boolean {
        preparePlaybackSession()
        if (voice != null && reader != null) {
            val heard = reader.speak(sentence, following, voice, speed * BookSpeech.NEUTTS_NORMAL, pause, onSilence, onRange)
            if (heard != null) return heard
            _voices.value = emptyList()   // the model does not run here: the system's voice reads
        }
        val mark = TimeSource.Monotonic.markNow()
        if (!system.speak(sentence, languageTag, speed * BookSpeech.SYSTEM_NORMAL, onRange)) return false
        val quiet = pause.real(speed, mark.elapsedNow().inWholeMilliseconds.toInt())
        onSilence(quiet)
        waitAwake(quiet.toLong())
        return true
    }

    override fun stop() {
        reader?.stop()
        system.stop()
    }

    companion object {
        private val VOICES = mapOf("mei" to "zh", "hao" to "zh", "wei" to "zh", "amelia" to "en", "oscar" to "en")
        /** Set by the Swift host before the session exists, when the app was built with NeuTTS. */
        var engine: NeuTtsEngine? = null
        /** Set with [engine]; used where the app does not carry the voices itself. */
        var hosted: HostedVoicesBackend? = null
    }
}

private const val RATE = 24_000

/** Nothing sounds during a pause of the system's voice: in the background the app would be put to sleep in it. */
private suspend fun waitAwake(ms: Long) {
    val app = UIApplication.sharedApplication
    var task = UIBackgroundTaskInvalid
    fun end() { if (task != UIBackgroundTaskInvalid) { app.endBackgroundTask(task); task = UIBackgroundTaskInvalid } }
    if (ms > 1_000) task = app.beginBackgroundTaskWithExpirationHandler { end() }
    try { delay(ms) } finally { end() }
}

private class NeuTtsReader(private val engine: NeuTtsEngine, private val files: IosVoiceFiles) {
    private class Clip(val text: String, val voice: BookVoice) {
        /** Written by the voice's thread only; [size] says how many may be read. */
        val chunks = ArrayList<FloatArray>()
        @Volatile var size = 0
        val words = SpokenWords()
        @Volatile var done = false
        @Volatile var wanted = true
    }

    private val worker = newSingleThreadContext("book-voice")
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val clips = LinkedHashMap<String, Clip>()   // main thread only
    private var closing: Job? = null

    // The voice's thread only.
    private var loaded = false
    private var openVoice: String? = null
    private var transcripts: Map<String, String> = emptyMap()
    @Volatile private var broken = false

    // The main thread only.
    private var audio: Output? = null

    private fun clip(text: String, voice: BookVoice): Clip =
        clips.getOrPut(voice.id + "\n" + text) { Clip(text, voice).also { clip -> scope.launch { make(clip) } } }

    private fun make(clip: Clip) {
        if (!clip.wanted) { clip.done = true; return }
        val pauses = PhrasePauses(RATE, { clip.chunks.add(it); clip.size = clip.chunks.size }, clip.words::add)
        val error = prepare(clip.voice) ?: engine.say(clip.text, if (clip.voice.chinese) "zh" else "en", object : NeuTtsListener {
            override fun onAudio(samples: COpaquePointer, count: Int): Boolean {
                val chunk = FloatArray(count)
                if (count > 0) chunk.usePinned { memcpy(it.addressOf(0), samples, (count * 4).convert()) }
                pauses.audio(chunk)
                return clip.wanted
            }
            override fun onWord(text: String, start: Double, end: Double) = pauses.word(text, start, end)
        })
        pauses.finish()
        if (error != null) NSLog("BookVoice: %s", error)
        // Voices that were just deleted come back as new files: that is no broken model.
        broken = !loaded && files.state.value is VoicePackState.Present
        clip.words.complete = true
        clip.done = true
    }

    private fun prepare(voice: BookVoice): String? {
        val dir = files.directory() ?: return "the files are not on this device"
        if (!loaded) {
            engine.open(dir)?.let { return it }
            transcripts = readFileBytes("$dir/voices/voices.json")?.let { bytes ->
                Json.parseToJsonElement(bytes.decodeToString()).jsonObject.mapValues { it.value.jsonObject.getValue("transcript").jsonPrimitive.content }
            }.orEmpty()
            loaded = true
            openVoice = null
        }
        if (openVoice != voice.id) {
            openVoice = null
            engine.chooseVoice("$dir/voices/${voice.id}.mtv", transcripts[voice.id].orEmpty(), if (voice.chinese) "zh" else "en")?.let { return it }
            openVoice = voice.id
        }
        return null
    }

    /** True when heard, false when this text cannot be said, null when the model does not run. */
    suspend fun speak(text: String, following: List<SpokenPiece>, voice: BookVoice, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit): Boolean? = withContext(Dispatchers.Main.immediate) {
        closing?.cancel()
        val clip = clip(text, voice)
        val coming = following.mapNotNull { piece -> piece.voice?.let { clip(piece.text, it) } }
        // What nobody will hear any more is dropped.
        clips.values.removeAll { old -> (old !== clip && old !in coming).also { if (it) old.wanted = false } }
        val units = SpokenUnits(text)
        // Other headphones or a phone call take the output away; then the sentence starts again on a new one.
        repeat(3) {
            val out = audio?.takeIf { it.usable } ?: Output.open().also { audio = it } ?: return@withContext false
            out.setSpeed(speed)
            val base = out.scheduled
            var next = 0
            var last = -1
            var quiet = 0
            var silent = false
            while (out.usable) {
                currentCoroutineContext().ensureActive()
                while (next < clip.size) out.schedule(clip.chunks[next++])
                val heard = out.heard() - base
                val word = clip.words.indexAt(heard.toDouble() / RATE)
                if (heard > 0 && word >= 0 && word != last) { last = word; units.at(word, clip.words.count)?.let(onRange) }
                if (clip.done && next == clip.size) {
                    if (next == 0) return@withContext if (broken) null else false
                    if (out.closedBy !== clip) {
                        quiet = pause.own(speed, ((out.scheduled - base) * 1000 / RATE).toInt())
                        out.finish((RATE.toLong() * quiet / 1000).toInt())
                        out.closedBy = clip
                    }
                    if (!silent && heard >= out.scheduled - base - RATE.toLong() * quiet / 1000) { silent = true; onSilence((quiet / speed).toInt()) }
                    // The next sentence is put behind this one before the pause is over.
                    if (out.heard() >= out.scheduled - RATE / 10) return@withContext true
                }
                delay(15)
            }
        }
        false
    }

    fun stop() {
        runOnMain {
            audio?.close()
            audio = null
            closing?.cancel()
            closing = scope.launch {
                delay(60_000)
                withContext(Dispatchers.Main) { clips.values.forEach { it.wanted = false }; clips.clear() }
                if (loaded) engine.close()
                loaded = false
                openVoice = null
            }
        }
    }

    /** One player, fed with speech at the wanted speed; counts in the voice's own time. */
    private class Output(private val engine: AVAudioEngine, private val player: AVAudioPlayerNode, private val format: AVAudioFormat) {
        private val stretch = SpeechStretch(RATE, 1f)
        /** How far the player's clock is ahead of the speech: it goes on while it has nothing to play. */
        private var ahead = 0L
        var scheduled = 0L
            private set
        var usable = true
            private set
        /** The clip whose pause was already put behind it. */
        var closedBy: Any? = null
        private val observer = NSNotificationCenter.defaultCenter.addObserverForName(AVAudioEngineConfigurationChangeNotification, engine, NSOperationQueue.mainQueue) { close() }

        fun setSpeed(speed: Float) { stretch.speed = speed }

        fun schedule(samples: FloatArray) {
            scheduled += samples.size
            val before = stretch.made
            play(stretch.add(samples), before)
        }

        /** The end of a sentence, with [silence] samples behind it. */
        fun finish(silence: Int) {
            scheduled += silence
            val before = stretch.made
            play(stretch.finish(silence), before)
        }

        private fun play(samples: FloatArray, before: Long) {
            if (samples.isEmpty() || !usable) return
            ahead = maxOf(ahead, clock() - before)
            val buffer = AVAudioPCMBuffer(pCMFormat = format, frameCapacity = samples.size.convert())
            buffer.frameLength = samples.size.convert()
            val target = buffer.floatChannelData?.get(0) ?: return
            samples.usePinned { memcpy(target, it.addressOf(0), (samples.size * 4).convert()) }
            player.scheduleBuffer(buffer, completionHandler = null)
        }

        fun heard(): Long = stretch.source((clock() - ahead).coerceIn(0, stretch.made)).coerceAtMost(scheduled)

        private fun clock(): Long {
            val now = player.lastRenderTime ?: return 0
            val time = player.playerTimeForNodeTime(now) ?: return 0
            return time.sampleTime
        }

        fun close() {
            if (!usable) return
            usable = false
            NSNotificationCenter.defaultCenter.removeObserver(observer)
            player.stop()
            engine.stop()
        }

        companion object {
            fun open(): Output? {
                val engine = AVAudioEngine()
                val player = AVAudioPlayerNode()
                val format = AVAudioFormat(standardFormatWithSampleRate = RATE.toDouble(), channels = 1u)
                engine.attachNode(player)
                engine.connect(player, engine.mainMixerNode, format)
                engine.prepare()
                if (!engine.startAndReturnError(null)) return null
                player.play()
                return Output(engine, player, format)
            }
        }
    }
}

private class SpeechDelegate(private val onEnd: (AVSpeechUtterance, Boolean) -> Unit, private val onWord: (AVSpeechUtterance, Int, Int) -> Unit) : NSObject(), AVSpeechSynthesizerDelegateProtocol {
    @kotlinx.cinterop.ObjCSignatureOverride
    override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) = onEnd(didFinishSpeechUtterance, true)

    @kotlinx.cinterop.ObjCSignatureOverride
    override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) = onEnd(didCancelSpeechUtterance, false)

    override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, willSpeakRangeOfSpeechString: CValue<NSRange>, utterance: AVSpeechUtterance) =
        willSpeakRangeOfSpeechString.useContents { onWord(utterance, location.toInt(), length.toInt()) }
}

/** The system's voices, which say themselves what they are reading. */
private class SystemReader {
    private class Call(val done: (Boolean) -> Unit, val range: (Int, Int) -> Unit)
    private val calls = HashMap<AVSpeechUtterance, Call>()   // main thread only
    private val delegate = SpeechDelegate({ u, ok -> calls.remove(u)?.done?.invoke(ok) }, { u, at, n -> calls[u]?.range?.invoke(at, n) })
    private val synthesizer by lazy { AVSpeechSynthesizer().also { it.delegate = delegate } }

    suspend fun speak(text: String, languageTag: String, speed: Float, onRange: (SpokenRange) -> Unit): Boolean = withContext(Dispatchers.Main.immediate) {
        val voice = AVSpeechSynthesisVoice.voiceWithLanguage(languageTag)
            ?: (if (languageTag.startsWith("zh")) AVSpeechSynthesisVoice.voiceWithLanguage("zh-CN") else null)
            ?: return@withContext false
        val utterance = AVSpeechUtterance.speechUtteranceWithString(text)
        utterance.voice = voice
        utterance.rate = AVSpeechUtteranceDefaultSpeechRate * speed
        suspendCancellableCoroutine { cont ->
            calls[utterance] = Call(
                { ok -> if (cont.isActive) cont.resume(ok) },
                { at, n -> if (cont.isActive) onRange(SpokenRange(at.coerceIn(0, text.length), (at + n).coerceIn(0, text.length))) },
            )
            if (synthesizer.isSpeaking()) synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            synthesizer.speakUtterance(utterance)
            cont.invokeOnCancellation {
                runOnMain {
                    if (calls.remove(utterance) != null) synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
                }
            }
        }
    }

    fun stop() { runOnMain { if (synthesizer.isSpeaking()) synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate) } }
}
