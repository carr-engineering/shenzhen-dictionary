package com.szdict.bookvoice

import java.io.File

/** A build without the NeuTTS library: books are read by the system's voice. */
object NeuTts {
    const val AVAILABLE = false
    const val SAMPLE_RATE = 24_000

    abstract class Sink {
        abstract fun audio(samples: FloatArray): Boolean
        abstract fun word(text: ByteArray, start: Double, end: Double)
    }

    fun close() = Unit
    fun load(dir: File, data: File): String? = "not in this build"
    fun choose(voice: File, transcript: String, language: String): String? = "not in this build"
    fun say(text: String, language: String, sink: Sink): String? = "not in this build"
}
