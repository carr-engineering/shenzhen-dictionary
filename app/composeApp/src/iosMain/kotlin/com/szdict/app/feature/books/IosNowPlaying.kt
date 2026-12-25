@file:OptIn(ExperimentalForeignApi::class)

package com.szdict.app.feature.books

import androidx.compose.ui.graphics.asSkiaBitmap
import com.szdict.app.platform.deactivatePlaybackSession
import com.szdict.app.platform.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionOptionKey
import platform.AVFAudio.AVAudioSessionInterruptionOptionShouldResume
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.AVAudioSessionRouteChangeReasonOldDeviceUnavailable
import platform.AVFAudio.setActive
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSString
import platform.MediaPlayer.MPMediaItemArtwork
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyArtwork
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPNowPlayingPlaybackStatePaused
import platform.MediaPlayer.MPNowPlayingPlaybackStatePlaying
import platform.MediaPlayer.MPRemoteCommand
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.UIColor
import platform.UIKit.UIFont
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIImage
import platform.UIKit.UIRectFill
import platform.UIKit.drawInRect

/** Lock screen, Control Centre and headphone buttons while a book is read (MED-104); other sound pauses it (MED-105). */
class IosNowPlaying : NowPlaying {
    private var commands: NowPlaying.Commands? = null
    private var playing = false
    private var resumeAfter = false
    private var active = false
    private var art: Pair<NowPlaying.Info, MPMediaItemArtwork>? = null
    private val center get() = MPNowPlayingInfoCenter.defaultCenter()

    init {
        val remote = MPRemoteCommandCenter.sharedCommandCenter()
        on(remote.playCommand) { it.play() }
        on(remote.pauseCommand) { it.pause() }
        on(remote.togglePlayPauseCommand) { if (playing) it.pause() else it.play() }
        on(remote.nextTrackCommand) { it.next() }
        on(remote.previousTrackCommand) { it.previous() }
        observe(AVAudioSessionInterruptionNotification) { info ->
            val type = (info?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
            if (type == AVAudioSessionInterruptionTypeBegan) {
                active = false
                if (playing) { commands?.pause(); resumeAfter = true }
            } else if (resumeAfter) {
                resumeAfter = false
                val options = (info?.get(AVAudioSessionInterruptionOptionKey) as? NSNumber)?.unsignedLongValue ?: 0uL
                if (options and AVAudioSessionInterruptionOptionShouldResume != 0uL) commands?.play()
            }
        }
        observe(AVAudioSessionRouteChangeNotification) { info ->
            // Unplugged headphones must not start talking to the room.
            val reason = (info?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedLongValue
            if (reason == AVAudioSessionRouteChangeReasonOldDeviceUnavailable && playing) commands?.pause()
        }
    }

    private fun on(command: MPRemoteCommand, action: (NowPlaying.Commands) -> Unit) {
        command.enabled = false
        command.addTargetWithHandler { resumeAfter = false; commands?.let(action); MPRemoteCommandHandlerStatusSuccess }
    }

    private fun observe(name: String?, action: (Map<Any?, *>?) -> Unit) {
        NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { note: NSNotification? -> action(note?.userInfo) }
    }

    private fun enable(on: Boolean) = with(MPRemoteCommandCenter.sharedCommandCenter()) {
        for (c in listOf<MPRemoteCommand>(playCommand, pauseCommand, togglePlayPauseCommand, nextTrackCommand, previousTrackCommand)) c.enabled = on
    }

    private fun activate() {
        if (active) return
        // The system shows its controls only for sound that does not mix with other apps'.
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, mode = AVAudioSessionModeSpokenAudio, options = 0uL, error = null)
        session.setActive(true, error = null)
        active = true
    }

    override fun show(info: NowPlaying.Info, commands: NowPlaying.Commands) {
        this.commands = commands
        playing = info.playing
        if (playing) activate()
        enable(true)
        center.nowPlayingInfo = mapOf(
            MPMediaItemPropertyTitle to info.title,
            MPMediaItemPropertyArtist to info.subtitle,
            MPMediaItemPropertyArtwork to artwork(info),
            MPNowPlayingInfoPropertyPlaybackRate to if (info.playing) 1.0 else 0.0,
        )
        center.playbackState = if (info.playing) MPNowPlayingPlaybackStatePlaying else MPNowPlayingPlaybackStatePaused
    }

    override fun clear() {
        playing = false
        resumeAfter = false
        enable(false)
        center.nowPlayingInfo = null
        if (!active) return
        active = false
        // Words spoken elsewhere in the app mix with music again.
        deactivatePlaybackSession()
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, withOptions = AVAudioSessionCategoryOptionMixWithOthers, error = null)
    }

    /** The cover, or the title on the book's colour as in the library. */
    private fun artwork(info: NowPlaying.Info): MPMediaItemArtwork {
        art?.let { (of, made) -> if (of.cover === info.cover && of.color == info.color && of.subtitle == info.subtitle) return made }
        val image = info.cover?.let { cover ->
            Image.makeFromBitmap(cover.asSkiaBitmap()).encodeToData(EncodedImageFormat.JPEG, 90)?.bytes?.toNSData()?.let { UIImage(data = it) }
        } ?: UIGraphicsImageRenderer(size = CGSizeMake(300.0, 300.0)).imageWithActions { _ ->
            fun part(shift: Int) = ((info.color shr shift) and 0xFF) / 255.0
            UIColor(red = part(16), green = part(8), blue = part(0), alpha = 1.0).setFill()
            UIRectFill(CGRectMake(0.0, 0.0, 300.0, 300.0))
            @Suppress("CAST_NEVER_SUCCEEDS")
            (info.subtitle.substringBefore(" · ").take(12) as NSString).drawInRect(
                CGRectMake(28.0, 40.0, 244.0, 240.0),
                withAttributes = mapOf(NSFontAttributeName to UIFont.boldSystemFontOfSize(52.0), NSForegroundColorAttributeName to UIColor.whiteColor),
            )
        }
        return MPMediaItemArtwork(boundsSize = image.size) { _ -> image }.also { art = info to it }
    }
}
