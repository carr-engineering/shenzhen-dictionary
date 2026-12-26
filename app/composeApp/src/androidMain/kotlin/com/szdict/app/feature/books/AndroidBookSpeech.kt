package com.szdict.app.feature.books

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.Process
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
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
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

    override suspend fun speak(sentence: String, following: List<SpokenPiece>, voice: BookVoice?, languageTag: String, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit): Boolean {
        if (voice != null && files != null) {
            val heard = neuTts.speak(sentence, following, voice, speed * BookSpeech.NEUTTS_NORMAL, pause, onSilence, onRange)
            if (heard != null) return heard
            // The model does not run on this device: from now on the system's voice reads.
            _voices.value = emptyList()
        }
        val began = System.nanoTime()
        if (!system.speak(sentence, languageTag, speed * BookSpeech.SYSTEM_NORMAL, onRange)) return false
        val quiet = pause.real(speed, ((System.nanoTime() - began) / 1_000_000).toInt())
        onSilence(quiet)
        delay(quiet.toLong())
        return true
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

/**
 * Makes the speech half a minute ahead on one thread and plays it on another, stretched to the wanted speed. Neither
 * waits for the thread that draws: however busy the app is, the sound goes on (MED-107).
 */
private class NeuTtsReader(private val files: BookVoiceFiles) {
    private class Clip(val text: String, val voice: BookVoice) : SpeechFeed.Source {
        private val chunks = ArrayList<FloatArray>()
        val words = SpokenWords()
        @Volatile override var done = false
        @Volatile var failed = false
        @Volatile var wanted = true
        @Volatile var frames = 0L
        fun add(chunk: FloatArray) { synchronized(chunks) { chunks.add(chunk) }; frames += chunk.size }
        override fun chunk(index: Int): FloatArray? = synchronized(chunks) { chunks.getOrNull(index) }
    }

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "book-voice").apply { priority = Thread.NORM_PRIORITY + 1 } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + worker)
    private val clips = LinkedHashMap<String, Clip>()
    private var loaded = false
    private var openVoice: String? = null
    private var transcripts: Map<String, String> = emptyMap()
    private var closing: Job? = null

    /** Guards [output] and everything in it. */
    private val lock = Object()
    private var output: Output? = null

    private fun clip(text: String, voice: BookVoice): Clip = synchronized(clips) {
        val key = voice.id + "\n" + text
        clips.getOrPut(key) { Clip(text, voice).also { clip -> scope.launch { make(clip) } } }
    }

    /** On the worker: the model, the voice, and the speech of one clip. */
    private fun make(clip: Clip) {
        if (!clip.wanted) { clip.failed = true; clip.done = true; return }
        val pauses = PhrasePauses(NeuTts.SAMPLE_RATE, clip::add, clip.words::add)
        val began = System.nanoTime()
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
            Log.w(TAG, error)
            clip.failed = clip.frames == 0L
        }
        clip.words.complete = true
        clip.done = true
        Log.i(TAG, "made ${clip.frames * 1000 / NeuTts.SAMPLE_RATE} ms in ${(System.nanoTime() - began) / 1_000_000} ms")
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
    suspend fun speak(text: String, following: List<SpokenPiece>, voice: BookVoice, speed: Float, pause: Silence, onSilence: (Int) -> Unit, onRange: (SpokenRange) -> Unit): Boolean? = withContext(Dispatchers.Default) {
        closing?.cancel()
        val clip = clip(text, voice)
        // What the system's voice says does not go through here: nothing behind it may be written yet.
        val next = listOf(clip to pause) + following.takeWhile { it.voice != null }.map { clip(it.text, it.voice!!) to it.pause }
        // What nobody will hear any more is dropped.
        synchronized(clips) {
            clips.values.removeAll { old -> next.none { it.first === old }.also { if (it) old.wanted = false } }
        }
        val (out, item) = synchronized(lock) {
            val going = output?.takeIf { it.speed == speed && !it.feed.broken }
            val items = going?.feed?.follow(next)
            if (going != null && items != null) going to items.first()
            else {
                output?.close()
                val fresh = runCatching { Output(speed) }.getOrNull()
                output = fresh
                if (fresh == null) null to null else fresh to fresh.feed.follow(next)!!.first()
            }.also { lock.notifyAll() }
        }
        if (out == null || item == null) return@withContext null
        val units = SpokenUnits(text)
        val rate = NeuTts.SAMPLE_RATE
        var last = -1
        var silent = false
        while (true) {
            ensureActive()
            if (clip.done && clip.failed) return@withContext if (loaded) false else null
            val (played, start, end) = synchronized(lock) {
                // Stopping closes the output; the sentence is over then.
                if (output !== out) throw CancellationException("stopped")
                if (out.feed.broken) return@withContext false
                Triple(out.played(), item.start, item.end)
            }
            if (start >= 0 && played > start) {
                val word = clip.words.indexAt((played - start).toDouble() / rate)
                if (word >= 0 && word != last) { last = word; units.at(word, clip.words.count)?.let(onRange) }
            }
            val quiet = item.quiet
            if (!silent && quiet >= 0 && start >= 0 && played >= start + item.speech) { silent = true; onSilence((quiet / speed * 1000 / rate).toInt()) }
            // The next sentence is on its way already: it does not matter how long the caller takes.
            if (end in 0..played + rate / 10) break
            delay(20)
        }
        synchronized(lock) { item.heard = true }
        true
    }

    /** The sound card, and what goes to it. Used under [lock] only. */
    private class Output(val speed: Float) : SpeechFeed.Out {
        private val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(NeuTts.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(NeuTts.SAMPLE_RATE * 4 * BUFFER_SECONDS)
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        val feed = SpeechFeed(NeuTts.SAMPLE_RATE, this, speed)

        init {
            track.playbackParams = track.playbackParams.setSpeed(speed).setPitch(1f)
            // The system would wait for a full buffer before the first sound.
            if (Build.VERSION.SDK_INT >= 31) track.setStartThresholdInFrames(NeuTts.SAMPLE_RATE / 10)
            else track.setBufferSizeInFrames(NeuTts.SAMPLE_RATE * SpeechFeed.START / 1000)
        }

        override fun write(samples: FloatArray, from: Int, count: Int): Int = track.write(samples, from, count, AudioTrack.WRITE_NON_BLOCKING)
        override fun played(): Long = track.playbackHeadPosition.toLong() and 0xffffffffL
        override fun play() {
            track.play()
            if (Build.VERSION.SDK_INT < 31) track.setBufferSizeInFrames(track.bufferCapacityInFrames)
        }
        override fun hold() = track.pause()

        fun close() {
            Log.i(TAG, "played ${played() * 1000 / NeuTts.SAMPLE_RATE} ms, waited ${feed.waits} times, underruns ${track.underrunCount}")
            runCatching { track.pause(); track.flush() }
            track.release()
        }
    }

    init {
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            while (true) {
                synchronized(lock) {
                    while (output?.feed?.idle != false) lock.wait()
                    runCatching { output?.feed?.step() }.onFailure { Log.w(TAG, it); output?.close(); output = null }
                }
                Thread.sleep(10)
            }
        }, "book-audio").apply { isDaemon = true }.start()
    }

    fun stop() {
        synchronized(lock) { output?.close(); output = null }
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

    private companion object {
        const val TAG = "BookVoice"
        /** At 0.7 of the voice's pace nearly six seconds in which the rest of the phone may be busy. */
        const val BUFFER_SECONDS = 4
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
