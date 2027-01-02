package com.szdict.app.platform

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import com.szdict.app.feature.pronunciation.PracticePlayer
import com.szdict.app.feature.pronunciation.PracticeSound
import com.szdict.app.feature.pronunciation.PronunciationServices
import com.szdict.app.feature.pronunciation.RecordedCapture
import com.szdict.app.feature.pronunciation.wav
import com.szdict.app.feature.voice.ActivityTracker
import com.szdict.app.feature.voice.AndroidAudioCapture
import com.szdict.app.feature.voice.AndroidMicPermission
import com.szdict.recognition.pronunciation.pronunciationScorer
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

internal fun androidPronunciation(context: Context, activities: ActivityTracker, debug: Boolean): PronunciationServices {
    val app = context.applicationContext as Application
    val demo = File(app.filesDir, "demo-recording.wav")
    return PronunciationServices(
        player = AndroidPracticePlayer(app),
        capture = if (debug && demo.exists()) RecordedCapture { demo.readBytes() } else AndroidAudioCapture(app),
        permission = AndroidMicPermission(app, activities),
        foreground = activities,
    ) { pronunciationScorer(app.assets) }
}

/** [PracticePlayer] over `MediaPlayer`, which slows speech down without lowering it. */
private class AndroidPracticePlayer(private val context: Context) : PracticePlayer {
    private var current: MediaPlayer? = null

    override fun position(): Float? = current?.let { runCatching { if (it.isPlaying) it.currentPosition.toFloat() else null }.getOrNull() }

    override suspend fun play(sound: PracticeSound, speed: Float): Boolean = suspendCancellableCoroutine { cont ->
        val player = MediaPlayer()
        fun end(ok: Boolean) {
            if (current === player) current = null
            runCatching { player.release() }
            if (cont.isActive) cont.resume(ok)
        }
        try {
            when (sound) {
                is PracticeSound.Clip -> context.assets.openFd(AUDIO_ROOT + sound.path).use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                is PracticeSound.Voice -> player.setDataSource(BytesSource(wav(sound.samples)))
            }
            player.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            player.setOnCompletionListener { end(true) }
            player.setOnErrorListener { _, _, _ -> end(false); true }
            player.setOnPreparedListener {
                current = player
                // Setting a speed also starts the player.
                if (speed != 1f) player.playbackParams = player.playbackParams.setSpeed(speed).setPitch(1f)
                player.start()
            }
            player.prepareAsync()
        } catch (e: Exception) {
            end(false)
        }
        cont.invokeOnCancellation { end(false) }
    }

    private class BytesSource(private val bytes: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val n = minOf(size, bytes.size - position.toInt())
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }

        override fun getSize(): Long = bytes.size.toLong()
        override fun close() = Unit
    }
}
