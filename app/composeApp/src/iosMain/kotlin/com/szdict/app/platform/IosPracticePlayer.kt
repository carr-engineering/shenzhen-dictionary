@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package com.szdict.app.platform

import com.szdict.app.feature.pronunciation.PracticePlayer
import com.szdict.app.feature.pronunciation.PracticeSound
import com.szdict.app.feature.pronunciation.PronunciationServices
import com.szdict.app.feature.pronunciation.RecordedCapture
import com.szdict.app.feature.pronunciation.wav
import com.szdict.app.feature.voice.IosAudioCapture
import com.szdict.app.feature.voice.IosForegroundMonitor
import com.szdict.app.feature.voice.IosMicPermission
import com.szdict.recognition.pronunciation.NativePronunciationNet
import com.szdict.recognition.pronunciation.PronunciationScorer
import kotlin.coroutines.resume
import kotlin.experimental.ExperimentalNativeApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioPlayerDelegateProtocol
import platform.Foundation.NSError
import platform.Foundation.NSUserDefaults
import platform.darwin.NSObject

internal fun iosPronunciation(): PronunciationServices {
    // `-DemoRecording <file>`: see RecordedCapture.
    val demo = if (Platform.isDebugBinary) NSUserDefaults.standardUserDefaults.stringForKey("DemoRecording") else null
    return PronunciationServices(
        player = IosPracticePlayer(IosBundle.path("data/packs/audio")),
        capture = if (demo != null) RecordedCapture { readFileBytes(demo) } else IosAudioCapture(),
        permission = IosMicPermission(),
        foreground = IosForegroundMonitor(),
    ) {
        PronunciationScorer(NativePronunciationNet) { name ->
            readFileBytes(IosBundle.path("models/pronunciation/$name")) ?: error("missing: $name")
        }
    }
}

/** [PracticePlayer] over `AVAudioPlayer`, whose rate changes the speed and keeps the pitch. */
private class IosPracticePlayer(private val root: String) : PracticePlayer {
    private var current: AVAudioPlayer? = null
    private var delegate: NSObject? = null

    override fun position(): Float? = current?.takeIf { it.isPlaying() }?.let { (it.currentTime * 1000).toFloat() }

    override suspend fun play(sound: PracticeSound, speed: Float): Boolean = withContext(Dispatchers.Main.immediate) {
        val bytes = when (sound) {
            is PracticeSound.Clip -> readFileBytes("$root/${sound.path}")?.let(::oggOpusToCaf)
            is PracticeSound.Voice -> wav(sound.samples)
        }
        suspendCancellableCoroutine { cont ->
            val player = bytes?.let { runCatching { AVAudioPlayer(data = it.toNSData(), error = null) }.getOrNull() }
            if (player == null) { cont.resume(false); return@suspendCancellableCoroutine }
            fun end(ok: Boolean) {
                if (current === player) { current = null; delegate = null }
                if (cont.isActive) cont.resume(ok)
            }
            val listener = object : NSObject(), AVAudioPlayerDelegateProtocol {
                override fun audioPlayerDidFinishPlaying(player: AVAudioPlayer, successfully: Boolean) = end(successfully)
                override fun audioPlayerDecodeErrorDidOccur(player: AVAudioPlayer, error: NSError?) = end(false)
            }
            player.delegate = listener
            player.enableRate = true
            current = player
            delegate = listener   // the player holds it weakly
            preparePlaybackSession()
            player.prepareToPlay()
            player.rate = speed
            if (!player.play()) end(false)
            cont.invokeOnCancellation {
                runOnMain {
                    player.delegate = null
                    player.stop()
                    if (current === player) { current = null; delegate = null }
                }
            }
        }
    }
}
