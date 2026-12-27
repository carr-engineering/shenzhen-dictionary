package com.szdict.app.feature.voice

import android.content.Context
import java.io.File
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow

/**
 * Store screenshots only, in debug builds: while `files/demo-transcript` exists, Voice shows the
 * scripted transcript the iOS app has in `DemoSpeech` instead of recognising the microphone
 * (`store/graphics/capture/android.py`): the English one when the file says `en`, the Mandarin one otherwise.
 */
internal object DemoVoice {
    private var lines = MANDARIN

    fun requested(context: Context): Boolean {
        val file = File(context.filesDir, "demo-transcript")
        if (!file.exists()) return false
        lines = if (file.readText().trim() == "en") ENGLISH else MANDARIN
        return true
    }

    val capture = object : AudioCapture {
        override fun frames(): Flow<FloatArray> = flow { awaitCancellation() }
    }

    val recognizer = object : SpeechRecognizer {
        override suspend fun load() = Unit
        override fun release() = Unit
        override fun transcribe(audio: Flow<FloatArray>): Flow<SpeechEvent> = flow {
            for (line in lines) {
                delay(300)
                emit(SpeechEvent.Committed(line))
                emit(SpeechEvent.Endpoint)
            }
            audio.collect {}
        }
    }

    val pack = object : VoiceModelPack {
        override val state: StateFlow<VoicePackState> = MutableStateFlow(VoicePackState.Present)
        override val source get() = VoicePackSource.APP
        override fun refresh() = Unit
        override fun request() = Unit
    }
}

private val MANDARIN = listOf(
    "深圳位于广东省南部，毗邻香港。",
    "一九七九年这里还是一个边陲小镇，",
    "一九八零年深圳经济特区正式成立，",
    "成为中国改革开放的窗口。",
    "如今这座城市已经成为全球重要的科技创新中心。",
)

private val ENGLISH = listOf(
    "So we're a bit behind schedule on the launch.",
    "The client wants to see a revised quote.",
    "Can we confirm before the deadline?",
)
