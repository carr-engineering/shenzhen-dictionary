package com.szdict.app.feature.books

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.szdict.app.MainActivity
import com.szdict.app.R
import com.szdict.app.feature.voice.ActivityTracker
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * The media controls while a book is read (MED-104): a media session with its notification on the lock screen, kept
 * alive by [BookPlaybackService] so that the voice goes on with the screen off. Other sound pauses it (MED-105).
 */
class AndroidNowPlaying(context: Context, private val activities: ActivityTracker) : NowPlaying {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var session: MediaSession? = null
    private var commands: NowPlaying.Commands? = null
    private var info: NowPlaying.Info? = null
    private var art: Pair<NowPlaying.Info, Bitmap>? = null
    private var focused = false
    private var resumeOnFocus = false
    private var noisy: BroadcastReceiver? = null

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        // Speech under another sound cannot be followed: it stops instead of getting quieter.
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) { resumeOnFocus = false; commands?.play() }
                AudioManager.AUDIOFOCUS_LOSS -> { focused = false; resumeOnFocus = false; commands?.pause() }
                else -> if (info?.playing == true) { commands?.pause(); resumeOnFocus = true }
            }
        }, main)
        .build()

    private val notifications = app.getSystemService(NotificationManager::class.java)
    override val allowed = MutableStateFlow(notifications.areNotificationsEnabled())
    private var asked = false
    private var requests = 0

    init {
        // Changed in the system's settings meanwhile.
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch { activities.foreground.collect { if (it) refresh() } }
    }

    private fun refresh() {
        val now = notifications.areNotificationsEnabled()
        if (now == allowed.value) return
        allowed.value = now
        // One that was posted while they were off is not shown by itself.
        if (now) BookPlaybackService.running?.update(this)
    }

    override suspend fun ask() {
        val activity = activities.current ?: return
        if (asked || Build.VERSION.SDK_INT < 33 || allowed.value) return
        asked = true
        // Refused once: not asked again unless the user wants it (allow).
        if (ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)) return
        request(activity)
    }

    override suspend fun allow() {
        val activity = activities.current ?: return
        val from = SystemClock.elapsedRealtime()
        if (Build.VERSION.SDK_INT >= 33 && !granted()) {
            request(activity)
            // An answer without a question: the system does not ask any more.
            if (granted() || SystemClock.elapsedRealtime() - from > 400) return
        }
        runCatching { activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)) }
    }

    private fun granted() = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @RequiresApi(33)
    private suspend fun request(activity: ComponentActivity) {
        suspendCancellableCoroutine { continuation ->
            lateinit var launcher: ActivityResultLauncher<String>
            launcher = activity.activityResultRegistry.register("book-notifications-${requests++}", ActivityResultContracts.RequestPermission()) {
                launcher.unregister()
                if (continuation.isActive) continuation.resume(Unit)
            }
            continuation.invokeOnCancellation { launcher.unregister() }
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        refresh()
    }

    override fun show(info: NowPlaying.Info, commands: NowPlaying.Commands) {
        this.commands = commands
        this.info = info
        current = this
        val session = session ?: create().also { session = it }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, info.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, info.subtitle)
                .putBitmap(MediaMetadata.METADATA_KEY_ART, artwork(info))
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                // The length of a book in minutes is not known, so none is claimed.
                .setState(if (info.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (info.playing) 1f else 0f)
                .build(),
        )
        session.isActive = true
        if (info.playing) {
            if (!focused) focused = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            listenForUnplugging(true)
            if (BookPlaybackService.running == null) runCatching { ContextCompat.startForegroundService(app, Intent(app, BookPlaybackService::class.java)) }
        } else {
            listenForUnplugging(false)
        }
        BookPlaybackService.running?.update(this)
    }

    override fun clear() {
        info = null
        listenForUnplugging(false)
        if (focused) audio.abandonAudioFocusRequest(focus)
        focused = false
        resumeOnFocus = false
        BookPlaybackService.running?.end()
        session?.release()
        session = null
    }

    private fun create() = MediaSession(app, "szdict-book").apply {
        setSessionActivity(PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() { resumeOnFocus = false; commands?.play() }
            override fun onPause() { resumeOnFocus = false; commands?.pause() }
            override fun onStop() { commands?.pause(); clear() }
            override fun onSkipToNext() { commands?.next() }
            override fun onSkipToPrevious() { commands?.previous() }
        }, main)
    }

    /** Unplugged headphones must not start talking to the room. */
    private fun listenForUnplugging(on: Boolean) {
        if (on && noisy == null) {
            noisy = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { commands?.pause() } }
            ContextCompat.registerReceiver(app, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        } else if (!on) noisy?.let { app.unregisterReceiver(it); noisy = null }
    }

    /** The cover, or the title on the book's colour as in the library. */
    private fun artwork(info: NowPlaying.Info): Bitmap {
        art?.let { (of, bitmap) -> if (of.cover === info.cover && of.color == info.color && of.book == info.book) return bitmap }
        val bitmap = info.cover?.asAndroidBitmap() ?: Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888).also { b ->
            val canvas = Canvas(b)
            canvas.drawColor(0xFF000000.toInt() or info.color)
            val title = info.book.take(8)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; textSize = 84f; isFakeBoldText = true }
            val lines = title.chunked(if (title.length > 3) (title.length + 1) / 2 else title.length.coerceAtLeast(1))
            lines.forEachIndexed { i, line ->
                paint.textSize = minOf(84f, 84f * 330f / paint.apply { textSize = 84f }.measureText(line).coerceAtLeast(1f))
                canvas.drawText(line, 192f, 192f + 30f + (i - (lines.size - 1) / 2f) * 100f, paint)
            }
        }
        art = info to bitmap
        return bitmap
    }

    internal fun notification(service: Context): Notification? {
        val info = info ?: return null
        val session = session ?: return null
        val manager = service.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, service.getString(R.string.book_playback_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        fun action(icon: Int, label: Int, key: Int) = Notification.Action.Builder(
            Icon.createWithResource(service, icon), service.getString(label),
            PendingIntent.getService(service, key, Intent(service, BookPlaybackService::class.java).putExtra(KEY, key), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        return Notification.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.ic_book_playback)
            .setContentTitle(info.title).setContentText(info.subtitle)
            .setLargeIcon(artwork(info))
            .setContentIntent(session.controller.sessionActivity)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true).setShowWhen(false).setOngoing(info.playing)
            .addAction(action(R.drawable.ic_media_previous, R.string.previous_sentence, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
            .addAction(if (info.playing) action(R.drawable.ic_media_pause, R.string.pause, KeyEvent.KEYCODE_MEDIA_PAUSE) else action(R.drawable.ic_media_play, R.string.play, KeyEvent.KEYCODE_MEDIA_PLAY))
            .addAction(action(R.drawable.ic_media_next, R.string.next_sentence, KeyEvent.KEYCODE_MEDIA_NEXT))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    internal val isPlaying: Boolean get() = info?.playing == true

    internal fun key(code: Int) {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> commands?.previous()
            KeyEvent.KEYCODE_MEDIA_NEXT -> commands?.next()
            KeyEvent.KEYCODE_MEDIA_PLAY -> commands?.play()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> commands?.pause()
        }
    }

    companion object {
        const val CHANNEL = "book-playback"
        const val KEY = "key"
        const val NOTIFICATION = 41
        internal var current: AndroidNowPlaying? = null
    }
}

/** Keeps the app running while a book is read with the screen off; its notification is the media player. */
class BookPlaybackService : Service() {
    private val main = Handler(Looper.getMainLooper())
    /** A paused book gives the system its memory back after ten minutes; its notification stays until then. */
    private val idle = Runnable { end() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = this
        val playing = AndroidNowPlaying.current
        intent?.getIntExtra(AndroidNowPlaying.KEY, 0)?.takeIf { it != 0 }?.let { playing?.key(it) }
        if (playing == null || !update(playing)) end()
        return START_NOT_STICKY
    }

    fun update(from: AndroidNowPlaying): Boolean {
        val notification = from.notification(this) ?: return false
        main.removeCallbacks(idle)
        if (!from.isPlaying) main.postDelayed(idle, 10 * 60_000L)
        return runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(AndroidNowPlaying.NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(AndroidNowPlaying.NOTIFICATION, notification)
        }.isSuccess
    }

    fun end() {
        main.removeCallbacks(idle)
        running = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Swiped out of Recents: a playing book goes on, a paused one ends. */
    override fun onTaskRemoved(rootIntent: Intent?) { if (AndroidNowPlaying.current?.isPlaying != true) end() }

    override fun onDestroy() {
        main.removeCallbacks(idle)
        if (running === this) running = null
        super.onDestroy()
    }

    companion object {
        internal var running: BookPlaybackService? = null
    }
}
