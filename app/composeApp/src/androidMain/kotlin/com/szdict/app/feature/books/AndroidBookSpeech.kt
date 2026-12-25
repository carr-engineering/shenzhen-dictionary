package com.szdict.app.feature.books

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.szdict.app.feature.voice.ActivityTracker
import com.szdict.app.feature.voice.BookVoiceFiles
import com.szdict.app.feature.voice.VoiceDelivery
import com.szdict.app.feature.voice.VoiceModelPack
import com.szdict.app.feature.voice.VoicePackState
import com.szdict.bookvoice.NeuTts
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Reads books aloud with NeuTTS where its files are on the device, else with the system's voice (MED-100). */
class AndroidBookSpeech(context: Context, activities: ActivityTracker) : BookSpeech {
    private val app = context.applicationContext as Application
    private val files: BookVoiceFiles? = if (NeuTts.AVAILABLE) VoiceDelivery.bookVoices(app, activities) { dir -> REQUIRED.all { File(dir, it).isFile } } else null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _voices = MutableStateFlow<List<BookVoice>>(emptyList())
    override val voices: StateFlow<List<BookVoice>> = _voices
    override val pack: VoiceModelPack? = files
    private val neuTts by lazy { NeuTtsReader(files!!) }
    private val system by lazy { SystemReader(app) }

    init {
        if (files != null) scope.launch {
            files.state.collect { state ->
                _voices.value = if (state is VoicePackState.Present) neuTtsVoices(VOICES) else emptyList()
            }
        }
        files?.refresh()
    }

    override suspend fun speak(sentence: String, following: List<String>, voice: BookVoice?, languageTag: String, speed: Float, pause: Int, onRange: (SpokenRange) -> Unit): Boolean {
        if (voice != null && files != null) {
            val heard = neuTts.speak(sentence, following, voice, speed * BookSpeech.NEUTTS_NORMAL, pause, onRange)
            if (heard != null) return heard
            // The model does not run on this device: from now on the system's voice reads.
            _voices.value = emptyList()
        }
        return system.speak(sentence, languageTag, speed * BookSpeech.SYSTEM_NORMAL, onRange).also { if (it) delay((pause / speed).toLong()) }
    }

    override fun stop() {
        if (files != null) neuTts.stop()
        system.stop()
    }

    private companion object {
        val REQUIRED = listOf("neutts-backbone-q8_0.gguf", "neutts-decoder-q8_0.gguf", "neutts-data/zh_g2p.bin", "voices/voices.json")
        val VOICES = mapOf("mei" to "zh", "hao" to "zh", "wei" to "zh", "amelia" to "en", "oscar" to "en")
    }
}

/** Makes the speech a sentence or two ahead on one thread and plays it without a gap, stretched to the wanted speed. */
private class NeuTtsReader(private val files: BookVoiceFiles) {
    private class Clip(val text: String, val voice: BookVoice) {
        val chunks = LinkedBlockingQueue<FloatArray>()
        val words = SpokenWords()
        @Volatile var done = false
        @Volatile var failed = false
        @Volatile var wanted = true
        @Volatile var frames = 0L
    }

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "book-voice").apply { priority = Thread.NORM_PRIORITY + 1 } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val clips = LinkedHashMap<String, Clip>()
    private var loaded = false
    private var openVoice: String? = null
    private var transcripts: Map<String, String> = emptyMap()
    private var closing: Job? = null

    private var track: AudioTrack? = null
    private var written = 0L

    private fun clip(text: String, voice: BookVoice): Clip = synchronized(clips) {
        val key = voice.id + "\n" + text
        clips.getOrPut(key) { Clip(text, voice).also { clip -> scope.launch { make(clip) } } }.also { it.wanted = true }
    }

    /** On the worker: the model, the voice, and the speech of one clip. */
    private fun make(clip: Clip) {
        if (!clip.wanted) { clip.failed = true; clip.done = true; return }
        val pauses = PhrasePauses(NeuTts.SAMPLE_RATE, { clip.frames += it.size; clip.chunks.add(it) }, clip.words::add)
        val error = runCatching {
            prepare(clip.voice) ?: NeuTts.say(clip.text, if (clip.voice.chinese) "zh" else "en", object : NeuTts.Sink() {
                override fun audio(samples: FloatArray): Boolean {
                    pauses.audio(samples)
                    return clip.wanted
                }
                override fun word(text: ByteArray, start: Double, end: Double) = pauses.word(text.decodeToString(), start, end)
            })
        }.getOrElse { it.toString() }
        pauses.finish()
        if (error != null) {
            Log.w("BookVoice", error)
            clip.failed = clip.frames == 0L
        }
        clip.words.complete = true
        clip.done = true
    }

    private fun prepare(voice: BookVoice): String? {
        if (!loaded) {
            val dir = files.directory() ?: return "the files are not on this device"
            NeuTts.load(dir, File(dir, "neutts-data"))?.let { return it }
            transcripts = Json.parseToJsonElement(File(dir, "voices/voices.json").readText()).jsonObject.mapValues { it.value.jsonObject.getValue("transcript").jsonPrimitive.content }
            loaded = true
            openVoice = null
        }
        if (openVoice != voice.id) {
            openVoice = null
            val dir = files.directory() ?: return "the files are not on this device"
            NeuTts.choose(File(dir, "voices/${voice.id}.mtv"), transcripts[voice.id].orEmpty(), if (voice.chinese) "zh" else "en")?.let { return it }
            openVoice = voice.id
        }
        return null
    }

    /** True when heard, false when this text cannot be said, null when the model does not run. */
    suspend fun speak(text: String, following: List<String>, voice: BookVoice, speed: Float, pause: Int, onRange: (SpokenRange) -> Unit): Boolean? = withContext(Dispatchers.IO) {
        closing?.cancel()
        val clip = clip(text, voice)
        val coming = following.map { clip(it, voice) }
        // What nobody will hear any more is dropped.
        synchronized(clips) {
            clips.values.removeAll { old -> (old !== clip && old !in coming).also { if (it) old.wanted = false } }
        }
        val out = track(speed) ?: return@withContext null
        val units = SpokenUnits(text)
        val base = written
        val rate = NeuTts.SAMPLE_RATE
        var last = -1
        fun report() {
            val heard = head(out) - base
            val word = clip.words.indexAt(heard.toDouble() / rate)
            if (heard > 0 && word >= 0 && word != last) { last = word; units.at(word, clip.words.count)?.let(onRange) }
        }
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val chunk = clip.chunks.poll()
                if (chunk == null) {
                    if (clip.done && clip.chunks.isEmpty()) break
                    report()
                    delay(15)
                    continue
                }
                var at = 0
                while (at < chunk.size) {
                    currentCoroutineContext().ensureActive()
                    val n = out.write(chunk, at, minOf(chunk.size - at, rate / 20), AudioTrack.WRITE_NON_BLOCKING)
                    if (n < 0) return@withContext false
                    at += n
                    written += n
                    if (n == 0) { report(); delay(15) }
                }
            }
            if (clip.failed) return@withContext if (loaded) false else null
            // A breath between two sentences.
            val silence = FloatArray(rate * pause / 1000)
            var at = 0
            while (at < silence.size) {
                val n = out.write(silence, at, silence.size - at, AudioTrack.WRITE_NON_BLOCKING)
                if (n < 0) return@withContext false
                at += n
                written += n
                if (n == 0) { report(); delay(15) }
            }
            // The next sentence is written while the end of this one still sounds.
            while (head(out) < written - rate / 10) { currentCoroutineContext().ensureActive(); report(); delay(15) }
            true
        } finally {
            synchronized(clips) { clips.values.remove(clip) }
        }
    }

    /** Stopping releases the track on another thread; the sentence is over then. */
    private fun head(track: AudioTrack): Long =
        try { track.playbackHeadPosition.toLong() and 0xffffffffL } catch (e: IllegalStateException) { throw CancellationException("stopped") }

    private fun track(speed: Float): AudioTrack? = runCatching {
        val current = track ?: AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(NeuTts.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(NeuTts.SAMPLE_RATE * 4 / 2, AudioTrack.getMinBufferSize(NeuTts.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT) * 2))
            .setTransferMode(AudioTrack.MODE_STREAM).build().also { track = it; written = 0; it.play() }
        if (current.playbackParams.speed != speed) current.playbackParams = current.playbackParams.setSpeed(speed).setPitch(1f)
        current
    }.getOrNull()

    fun stop() {
        track?.let { runCatching { it.pause(); it.flush(); it.release() } }
        track = null
        // A minute later the model leaves the memory.
        closing?.cancel()
        closing = scope.launch {
            delay(60_000)
            synchronized(clips) { clips.values.forEach { it.wanted = false }; clips.clear() }
            if (loaded) NeuTts.close()
            loaded = false
            openVoice = null
        }
    }
}

/** The system's text-to-speech, which says itself what it is reading. */
private class SystemReader(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null
    private class Call(val done: (Boolean) -> Unit, val range: (Int, Int) -> Unit)
    private val calls = ConcurrentHashMap<String, Call>()

    private suspend fun engine(): TextToSpeech? {
        ready?.let { return if (it.await()) tts else null }
        val up = CompletableDeferred<Boolean>()
        ready = up
        withContext(Dispatchers.Main) {
            tts = TextToSpeech(context) { up.complete(it == TextToSpeech.SUCCESS) }
            tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) { calls.remove(id)?.done?.invoke(true) }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { calls.remove(id)?.done?.invoke(false) }
                override fun onStop(id: String?, interrupted: Boolean) { calls.remove(id)?.done?.invoke(false) }
                override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) { calls[id]?.range?.invoke(start, end) }
            })
        }
        if (up.await()) return tts
        ready = null   // tried again next time
        return null
    }

    suspend fun speak(text: String, languageTag: String, speed: Float, onRange: (SpokenRange) -> Unit): Boolean {
        val engine = engine() ?: return false
        if (engine.setLanguage(Locale.forLanguageTag(languageTag)) < TextToSpeech.LANG_AVAILABLE) {
            // Any Chinese voice rather than silence; English has no such stand-in.
            if (!languageTag.startsWith("zh") || engine.setLanguage(Locale.CHINESE) < TextToSpeech.LANG_AVAILABLE) return false
        }
        engine.setSpeechRate(speed)
        val id = "book" + System.nanoTime()
        return suspendCancellableCoroutine { cont ->
            calls[id] = Call({ ok -> if (cont.isActive) cont.resume(ok) }, { a, b -> if (cont.isActive) onRange(SpokenRange(a.coerceIn(0, text.length), b.coerceIn(0, text.length))) })
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id) != TextToSpeech.SUCCESS) { calls.remove(id); if (cont.isActive) cont.resume(false) }
            cont.invokeOnCancellation { calls.remove(id); engine.stop() }
        }
    }

    fun stop() { tts?.stop() }
}
