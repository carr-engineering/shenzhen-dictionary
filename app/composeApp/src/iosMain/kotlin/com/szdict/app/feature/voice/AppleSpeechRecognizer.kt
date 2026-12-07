@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.szdict.app.feature.voice

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import platform.Foundation.NSData
import platform.Foundation.create

// SpeechAnalyzer's Swift APIs are hosted in iosApp. These interfaces cross the Kotlin/Native bridge on the main thread.
interface AppleSpeechBackend {
    fun prepare(localeTag: String, download: Boolean, listener: AppleSpeechAssetListener)
    fun open(localeTag: String, listener: AppleSpeechTranscriptListener): AppleSpeechSession
}

interface AppleSpeechSession {
    fun append(samples: NSData)
    fun finish()
    fun cancel()
}

enum class AppleSpeechAssetStatus { MISSING, DOWNLOADING, READY, UNSUPPORTED, FAILED }

interface AppleSpeechAssetListener {
    fun onStatus(status: AppleSpeechAssetStatus, progress: Double)
}

interface AppleSpeechTranscriptListener {
    fun onResult(text: String, isFinal: Boolean)
    fun onFinished(success: Boolean)
}

internal fun appleVoiceAssets(backend: AppleSpeechBackend): LanguageVoiceAssets =
    LanguageVoiceAssets { language, download, report ->
        backend.prepare(language.localeTag, download, object : AppleSpeechAssetListener {
            override fun onStatus(status: AppleSpeechAssetStatus, progress: Double) {
                report(when (status) {
                    AppleSpeechAssetStatus.MISSING -> VoicePackState.Missing(sizeBytes = null)
                    AppleSpeechAssetStatus.DOWNLOADING -> VoicePackState.Downloading(progress.takeIf { it in 0.0..1.0 }?.toFloat())
                    AppleSpeechAssetStatus.READY -> VoicePackState.Present
                    AppleSpeechAssetStatus.UNSUPPORTED -> VoicePackState.Failed(retryable = false)
                    AppleSpeechAssetStatus.FAILED -> VoicePackState.Failed()
                })
            }
        })
    }

internal class AppleSpeechRecognizer(
    private val backend: AppleSpeechBackend,
    private val pack: LanguageVoiceAssets,
) : SpeechRecognizer {
    override suspend fun load() {
        if (pack.state.value != VoicePackState.Present) throw SpeechModelException()
    }

    override fun release() = Unit // The platform manages the model assets.

    override fun transcribe(audio: Flow<FloatArray>): Flow<SpeechEvent> = callbackFlow {
        val session = backend.open(pack.language.localeTag, object : AppleSpeechTranscriptListener {
            override fun onResult(text: String, isFinal: Boolean) {
                if (isFinal) {
                    if (text.isNotBlank()) trySend(SpeechEvent.Committed(text))
                    trySend(SpeechEvent.Endpoint)
                } else {
                    trySend(SpeechEvent.Live(text))
                }
            }

            override fun onFinished(success: Boolean) {
                close(if (success) null else SpeechModelException())
            }
        })
        val pump = launch {
            audio.collect { samples ->
                if (samples.isNotEmpty()) {
                    session.append(samples.usePinned {
                        NSData.create(bytes = it.addressOf(0), length = samples.size.toULong() * Float.SIZE_BYTES.toULong())
                    })
                }
            }
            session.finish()
        }
        awaitClose {
            pump.cancel()
            session.cancel()
        }
    }.buffer(Channel.UNLIMITED)
}
