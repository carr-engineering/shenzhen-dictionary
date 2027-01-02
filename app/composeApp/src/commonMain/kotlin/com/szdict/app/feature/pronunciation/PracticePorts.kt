package com.szdict.app.feature.pronunciation

import com.szdict.app.feature.voice.AudioCapture
import com.szdict.app.feature.voice.ForegroundMonitor
import com.szdict.app.feature.voice.MicPermission
import com.szdict.recognition.pronunciation.PronunciationScorer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow

/** Something to hear: a recording of the app, or the learner's own voice as 16 kHz samples. */
sealed interface PracticeSound {
    data class Clip(val path: String) : PracticeSound
    class Voice(val samples: FloatArray) : PracticeSound
}

/** Plays one sound at a time and knows where in it the ear is, so that the drawn mouth keeps in step (ARCH-216). */
interface PracticePlayer {
    /** Returns when it has ended, false if it could not be played; cancelling stops it. [speed] changes the length, not the pitch. */
    suspend fun play(sound: PracticeSound, speed: Float = 1f): Boolean

    /** Where the sound is, in ms of the recording; null while nothing sounds. */
    fun position(): Float?
}

/** What the pronunciation pages need from the platform. Absent where there is no practice. */
class PronunciationServices(
    val player: PracticePlayer,
    val capture: AudioCapture,
    val permission: MicPermission,
    val foreground: ForegroundMonitor,
    /** Reads the networks: not for the main thread. */
    val scorer: () -> PronunciationScorer,
) {
    companion object {
        const val KEY = "pronunciation"
    }
}

/** 16 kHz mono samples as a WAV file in memory, which every system player reads. */
internal fun wav(samples: FloatArray, rate: Int = 16_000): ByteArray {
    val out = ByteArray(44 + samples.size * 2)
    fun int(at: Int, value: Int, bytes: Int = 4) { for (i in 0 until bytes) out[at + i] = (value shr (8 * i)).toByte() }
    "RIFF".encodeToByteArray().copyInto(out, 0)
    int(4, 36 + samples.size * 2)
    "WAVEfmt ".encodeToByteArray().copyInto(out, 8)
    int(16, 16); int(20, 1, 2); int(22, 1, 2); int(24, rate); int(28, rate * 2); int(32, 2, 2); int(34, 16, 2)
    "data".encodeToByteArray().copyInto(out, 36)
    int(40, samples.size * 2)
    samples.forEachIndexed { i, s -> int(44 + 2 * i, (s.coerceIn(-1f, 1f) * 32767).toInt(), 2) }
    return out
}

/** Debug builds only: a WAV file (16 kHz, mono, 16 bits) in place of the microphone, then silence, to try practice where nobody speaks. */
internal class RecordedCapture(private val file: () -> ByteArray?) : AudioCapture {
    override fun frames() = flow {
        val bytes = file() ?: return@flow
        val samples = FloatArray((bytes.size - 44) / 2) { ((bytes[44 + 2 * it].toInt() and 0xff) or (bytes[45 + 2 * it].toInt() shl 8)) / 32768f }
        var at = 0
        while (true) {
            emit(FloatArray(FRAME) { samples.getOrElse(at + it) { i -> if (i % 2 == 0) 1e-5f else -1e-5f } })
            at += FRAME
            delay(FRAME / 16L)
        }
    }

    private companion object { const val FRAME = 800 }
}
