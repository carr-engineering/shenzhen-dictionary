package com.szdict.voice

/** Built without the sherpa-onnx library (see tools/fetch-voice-model.sh): no engine. */
object VoiceEngines {
    const val AVAILABLE = false

    fun open(files: VoiceModelFiles, config: VoiceEngineConfig = VoiceEngineConfig()): VoiceEngine =
        throw UnsupportedOperationException("built without sherpa-onnx")
}
