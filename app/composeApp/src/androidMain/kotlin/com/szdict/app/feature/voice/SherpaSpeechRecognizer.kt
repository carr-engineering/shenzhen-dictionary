package com.szdict.app.feature.voice

import com.szdict.voice.VoiceEngine
import com.szdict.voice.VoiceEngineConfig
import com.szdict.voice.VoiceEngines
import com.szdict.voice.VoiceModelFiles
import com.szdict.voice.VoiceStream
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * [SpeechRecognizer] over the sherpa-onnx engine of the `:voice` module (ARCH-095). The engine and
 * its streams are confined to one background thread: loading, decoding and releasing all run
 * there, in order, so the model is never released under a running session. [files] says where
 * the model is: in the APK (direct flavour) or in the installed asset pack (Play), null while it
 * is not on the device.
 */
class SherpaSpeechRecognizer(
    private val files: () -> VoiceModelFiles?,
    private val config: VoiceEngineConfig = VoiceEngineConfig(maxUtteranceSeconds = 25f),
) : SpeechRecognizer {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "voice-recognizer").apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()

    // Confined to the recogniser thread.
    private var engine: VoiceEngine? = null
    private var sessions = 0
    private var releasePending = false

    override suspend fun load() {
        withContext(dispatcher) { loadOnThread() }
    }

    override fun release() {
        executor.execute { if (sessions > 0) releasePending = true else releaseOnThread() }
    }

    override fun transcribe(audio: Flow<FloatArray>): Flow<SpeechEvent> = flow {
        val engine = loadOnThread()
        sessions++
        val stream = engine.createStream()
        try {
            var last = ""
            val long = LongUtterance()
            audio.collect { frame ->
                stream.accept(frame)
                val text = stream.text()
                val divided = long.hear(frame) && text.isNotBlank()
                if (divided || stream.isEndpoint()) {
                    // The recogniser's own limit may fall into a word: what was said until here comes first.
                    if (divided) stream.accept(UtteranceEnd.PAUSE)
                    val whole = if (text.isBlank() && !divided) text else stream.close()
                    if (whole.isNotBlank()) emit(SpeechEvent.Committed(whole))
                    emit(SpeechEvent.Endpoint)
                    stream.reset()
                    long.reset()
                    last = ""
                } else if (text != last) {
                    last = text
                    emit(SpeechEvent.Live(text))
                }
            }
            // Stopping commits a non-empty live utterance (VOICE-025).
            stream.accept(UtteranceEnd.PAUSE)
            val text = stream.close()
            if (text.isNotBlank()) emit(SpeechEvent.Committed(text))
        } finally {
            stream.release()
            sessions--
            if (releasePending && sessions == 0) releaseOnThread()
        }
    }.flowOn(dispatcher)

    /** The text of the utterance that ends here, with its last character (see [UtteranceEnd]). */
    private fun VoiceStream.close(): String {
        val before = text()
        accept(UtteranceEnd.SOUND)
        return UtteranceEnd.text(before, text())
    }

    private fun loadOnThread(): VoiceEngine {
        releasePending = false
        engine?.let { return it }
        return try {
            val location = checkNotNull(files()) { "voice model is not on the device" }
            VoiceEngines.open(location, config).also { engine = it }
        } catch (e: Throwable) {
            throw SpeechModelException(cause = e)
        }
    }

    private fun releaseOnThread() {
        releasePending = false
        engine?.release()
        engine = null
    }
}
