package com.szdict.recognition.pronunciation

import android.content.res.AssetManager

/** The scorer in `libpronunciation.so` (`src/nativeInterop/pronunciation`, built by `:core-native`). */
object NativePronunciationNet : PronunciationNet {
    init { System.loadLibrary("pronunciation") }

    external override fun add(bytes: ByteArray, shapes: IntArray, ear: Int, blocks: Int, tones: Int, judges: Int, prior: FloatArray)
    external override fun score(audio: FloatArray, sounds: IntArray, counts: IntArray, wideTone: Int, wideSound: Int): FloatArray?
    external override fun clear()
}

/** The scorer with the networks bundled in the app. Reads 10 MB: not for the main thread. */
fun pronunciationScorer(assets: AssetManager): PronunciationScorer =
    PronunciationScorer(NativePronunciationNet) { name -> assets.open("models/pronunciation/$name").use { it.readBytes() } }
