package com.szdict.app.feature.books

import com.szdict.app.feature.voice.VoiceModelPack
import com.szdict.app.feature.voice.VoicePackSource
import com.szdict.app.feature.voice.VoicePackState
import com.szdict.app.platform.IosBundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import platform.Foundation.NSFileManager

enum class HostedVoicesState { MISSING, DOWNLOADING, READY, FAILED }

interface HostedVoicesListener {
    /** [progress] is negative while there is no figure; [bytes] is the size of a missing download, 0 when it is not known. */
    fun onState(state: HostedVoicesState, progress: Double, bytes: Long)
}

/**
 * The voices as an asset pack that Apple hosts, through the Swift host (iosApp/SZDict/BookVoicePack.swift, ARCH-212).
 * Everything but [directory] is called, and answers, on the main thread.
 */
interface HostedVoicesBackend {
    fun refresh(listener: HostedVoicesListener)
    fun download(listener: HostedVoicesListener)
    fun remove(listener: HostedVoicesListener)
    /** The folder with the model, or null while it is not here. */
    fun directory(): String?
}

/** The NeuTTS files on this device (ARCH-210). */
internal interface IosVoiceFiles : VoiceModelPack {
    fun directory(): String?

    companion object {
        const val DIR = "book-voice"
        /** Staged instead of the files where the App Store delivers them (`hostedBookVoice` in composeApp/build.gradle.kts). */
        private const val HOSTED = "book-voice-hosted"

        /** The voices in the app itself, else those the App Store has for it, else none. */
        fun find(hosted: HostedVoicesBackend?): IosVoiceFiles? = when {
            complete(IosBundle.path(DIR)) -> BundledVoices
            hosted != null && IosBundle.exists(HOSTED) -> HostedVoices(hosted)
            else -> null
        }

        fun complete(directory: String): Boolean =
            listOf("neutts-backbone-q8_0.gguf", "neutts-decoder-q8_0.gguf", "neutts-data/zh_g2p.bin", "voices/voices.json")
                .all { NSFileManager.defaultManager.fileExistsAtPath("$directory/$it") }
    }
}

private object BundledVoices : IosVoiceFiles {
    override val state: StateFlow<VoicePackState> = MutableStateFlow(VoicePackState.Present)
    override val source get() = VoicePackSource.APP
    override fun refresh() = Unit
    override fun request() = Unit
    override fun directory() = IosBundle.path(IosVoiceFiles.DIR)
}

private class HostedVoices(private val backend: HostedVoicesBackend) : IosVoiceFiles, HostedVoicesListener {
    private val _state = MutableStateFlow<VoicePackState>(VoicePackState.Checking)
    override val state: StateFlow<VoicePackState> = _state

    override fun refresh() {
        // A download reports by itself.
        if (_state.value !is VoicePackState.Downloading) backend.refresh(this)
    }

    override fun request() {
        if (_state.value is VoicePackState.Downloading || _state.value is VoicePackState.Present) return
        _state.value = VoicePackState.Downloading(null)
        backend.download(this)
    }

    override fun remove() {
        _state.value = VoicePackState.Checking
        backend.remove(this)
    }

    override fun directory(): String? = backend.directory()?.takeIf(IosVoiceFiles::complete)

    override fun onState(state: HostedVoicesState, progress: Double, bytes: Long) {
        _state.value = when (state) {
            HostedVoicesState.MISSING -> VoicePackState.Missing(bytes.takeIf { it > 0 })
            HostedVoicesState.DOWNLOADING -> VoicePackState.Downloading(progress.takeIf { it in 0.0..1.0 }?.toFloat())
            HostedVoicesState.READY -> if (directory() != null) VoicePackState.Present else VoicePackState.Failed()
            HostedVoicesState.FAILED -> VoicePackState.Failed()
        }
    }
}
