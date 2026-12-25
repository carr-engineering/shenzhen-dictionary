package com.szdict.bookvoice

import java.io.File

/** NeuTTS Mini 1 (MED-100): speech from text on this device. Call it from one thread only. */
object NeuTts {
    const val AVAILABLE = true
    const val SAMPLE_RATE = 24_000

    init { System.loadLibrary("szdict_bookvoice") }

    /** Gets the audio as it is made, on the calling thread. */
    abstract class Sink {
        /** 24 kHz mono samples; false stops. */
        abstract fun audio(samples: FloatArray): Boolean
        /** A word's times in seconds; Chinese words come as pinyin. */
        abstract fun word(text: ByteArray, start: Double, end: Double)
    }

    private external fun open(backbone: ByteArray, decoder: ByteArray, data: ByteArray): ByteArray?
    private external fun voice(path: ByteArray, transcript: ByteArray, language: ByteArray): ByteArray?
    private external fun speak(text: ByteArray, language: ByteArray, sink: Sink): ByteArray?
    external fun close()

    /** Loads the model from [dir]; the error, or null. */
    fun load(dir: File, data: File): String? = open(
        File(dir, "neutts-backbone-q8_0.gguf").path.encodeToByteArray(), File(dir, "neutts-decoder-q8_0.gguf").path.encodeToByteArray(), data.path.encodeToByteArray(),
    )?.decodeToString()

    fun choose(voice: File, transcript: String, language: String): String? =
        voice(voice.path.encodeToByteArray(), transcript.encodeToByteArray(), language.encodeToByteArray())?.decodeToString()

    fun say(text: String, language: String, sink: Sink): String? =
        speak(text.encodeToByteArray(), language.encodeToByteArray(), sink)?.decodeToString()
}
