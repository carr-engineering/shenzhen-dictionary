package com.szdict.app.benchmark

import com.szdict.app.feature.voice.AudioCapture
import com.szdict.app.feature.voice.ForegroundMonitor
import com.szdict.app.feature.voice.MicPermission
import com.szdict.app.feature.voice.MicPermissionStatus
import com.szdict.app.feature.voice.SpeechEvent
import com.szdict.app.feature.voice.SpeechRecognizer
import com.szdict.app.feature.voice.VoiceModelPack
import com.szdict.app.feature.voice.VoicePackState
import com.szdict.app.feature.voice.VoiceServices
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow

/** Speech without a microphone: [LINES] sentences that arrive a piece at a time, faster than anyone talks. */
internal object BenchmarkVoice {
    const val LINES = 8

    val services = VoiceServices(
        capture = object : AudioCapture { override fun frames(): Flow<FloatArray> = emptyFlow() },
        recognizer = object : SpeechRecognizer {
            override suspend fun load() = Unit
            override fun release() = Unit
            override fun transcribe(audio: Flow<FloatArray>): Flow<SpeechEvent> = flow {
                repeat(LINES) { line ->
                    val text = BenchmarkText.sentence(line)
                    for (end in 2..text.length step 2) {
                        emit(SpeechEvent.Live(text.substring(0, end)))
                        delay(60)
                    }
                    emit(SpeechEvent.Committed(text))
                    emit(SpeechEvent.Endpoint)
                }
            }
        },
        modelPack = object : VoiceModelPack {
            override val state: StateFlow<VoicePackState> = MutableStateFlow(VoicePackState.Present)
            override fun refresh() = Unit
            override fun request() = Unit
        },
        permission = object : MicPermission {
            override fun status() = MicPermissionStatus.GRANTED
            override suspend fun request() = MicPermissionStatus.GRANTED
            override fun openSettings() = Unit
        },
        foreground = object : ForegroundMonitor { override val foreground: StateFlow<Boolean> = MutableStateFlow(true) },
    )
}

internal fun benchmarkVoice(): VoiceServices? = BenchmarkVoice.services
