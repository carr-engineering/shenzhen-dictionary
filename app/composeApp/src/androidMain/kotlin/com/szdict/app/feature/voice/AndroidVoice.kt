package com.szdict.app.feature.voice

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.szdict.app.VoiceDelivery
import com.szdict.voice.VoiceEngines
import com.szdict.voice.VoiceModel
import com.szdict.voice.VoiceModelFiles
import java.io.File
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

/** The Android voice services (registered by `PlatformServices` under [VoiceServices.KEY]). */
object AndroidVoice {
    fun services(context: Context, activities: ActivityTracker, delivery: VoiceDelivery, debug: Boolean): VoiceServices {
        val app = context.applicationContext as Application
        if (debug && DemoVoice.requested(app)) {
            return VoiceServices(DemoVoice.capture, DemoVoice.recognizer, DemoVoice.pack, AndroidMicPermission(app, activities), activities)
        }
        // The flavour's delivery: bundled in the direct APK, an on-demand Play asset pack (VOICE-095).
        val pack = delivery.pack(app, activities)
        return VoiceServices(
            capture = AndroidAudioCapture(app),
            recognizer = SherpaSpeechRecognizer(pack::files),
            modelPack = pack,
            permission = AndroidMicPermission(app, activities),
            foreground = activities,
        )
    }
}

/** A [VoiceModelPack] that also says where the installed model's files are, for the recogniser. */
interface AndroidVoiceModelPack : VoiceModelPack {
    /** The loadable model, or null while it is not on the device. */
    fun files(): VoiceModelFiles?
}

/**
 * Direct-APK delivery (ARCH-142): the model is inside the APK, so there is no download state
 * (VOICE-095). A build without the model or the native library is a build error (VOICE-023); at
 * runtime it degrades to "unavailable". The Play flavour uses an on-demand asset pack instead.
 */
class BundledVoiceModelPack(private val context: Context) : AndroidVoiceModelPack {
    private val _state = MutableStateFlow(read())
    override val state: StateFlow<VoicePackState> = _state
    override val source get() = VoicePackSource.APP

    override fun refresh() {
        _state.value = read()
    }

    override fun request() = refresh()

    override fun files(): VoiceModelFiles? =
        VoiceModelFiles.Assets(context.assets).takeIf { VoiceModel.isBundled(context.assets) }

    private fun read(): VoicePackState =
        if (VoiceEngines.AVAILABLE && VoiceModel.isBundled(context.assets)) VoicePackState.Present
        else VoicePackState.Failed(retryable = false)
}

/** The NeuTTS files on this device (ARCH-210). */
interface BookVoiceFiles : VoiceModelPack {
    /** The folder with the model and the voices, or null while it is not here. May unpack files: not for the main thread. */
    fun directory(): File?
}

/** The direct APK's voices for books: assets, unpacked once per version of the files. */
class BundledBookVoices(private val context: Context, private val versionCode: Int) : BookVoiceFiles {
    private val bundled = runCatching { "neutts-backbone-q8_0.gguf" in context.assets.list(ASSETS).orEmpty() }.getOrDefault(false)
    override val state: StateFlow<VoicePackState> = MutableStateFlow(if (bundled) VoicePackState.Present else VoicePackState.Failed(retryable = false))
    override val source get() = VoicePackSource.APP
    override fun refresh() = Unit
    override fun request() = Unit

    @Synchronized
    override fun directory(): File? {
        if (!bundled) return null
        val version = context.assets.openFd("$ASSETS/neutts-backbone-q8_0.gguf").use { it.length }.toString() + "-" + versionCode
        val out = File(context.noBackupFilesDir, "book-voice")
        val stamp = File(out, "version")
        if (stamp.isFile && stamp.readText() == version) return out
        return runCatching {
            out.deleteRecursively()
            unpack(ASSETS, out)
            stamp.writeText(version)
            out
        }.onFailure { out.deleteRecursively() }.getOrNull()
    }

    private fun unpack(path: String, to: File) {
        val children = context.assets.list(path).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(path).use { input -> to.outputStream().use { input.copyTo(it, 1 shl 18) } }
            return
        }
        to.mkdirs()
        for (child in children) unpack("$path/$child", File(to, child))
    }

    private companion object { const val ASSETS = "book-voice" }
}

/**
 * Follows the app's activities without touching `MainActivity`: which one is in front (to ask for
 * the permission) and whether any is started (VOICE-062). A configuration change is not a background.
 */
class ActivityTracker(app: Application) : ForegroundMonitor, Application.ActivityLifecycleCallbacks {
    private val started = HashSet<Int>()
    private var front = WeakReference<Activity>(null)
    private val _foreground = MutableStateFlow(true)
    override val foreground: StateFlow<Boolean> = _foreground

    val current: ComponentActivity? get() = front.get() as? ComponentActivity

    init {
        app.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        started += System.identityHashCode(activity)
        front = WeakReference(activity)
        _foreground.value = true
    }

    override fun onActivityResumed(activity: Activity) {
        front = WeakReference(activity)
    }

    override fun onActivityStopped(activity: Activity) {
        started -= System.identityHashCode(activity)
        if (started.isEmpty() && !activity.isChangingConfigurations) _foreground.value = false
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (front.get() === activity) front = WeakReference(null)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}

/** `RECORD_AUDIO`, asked at the moment of use through the activity in front (VOICE-010, VOICE-011). */
class AndroidMicPermission(private val context: Context, private val activities: ActivityTracker) : MicPermission {
    private var refusal: MicPermissionStatus? = null
    private var requests = 0

    private val granted: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override fun status(): MicPermissionStatus {
        if (granted) {
            refusal = null
            return MicPermissionStatus.GRANTED
        }
        return refusal ?: MicPermissionStatus.NOT_REQUESTED
    }

    override suspend fun request(): MicPermissionStatus {
        if (granted) return status()
        val activity = activities.current ?: return status()
        val rationaleBefore = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        val askedAt = SystemClock.elapsedRealtime()
        val isGranted = suspendCancellableCoroutine { continuation ->
            val launcher = activity.activityResultRegistry.register(
                "voice-microphone-${requests++}",
                ActivityResultContracts.RequestPermission(),
            ) { result -> if (continuation.isActive) continuation.resume(result) }
            continuation.invokeOnCancellation { launcher.unregister() }
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
        if (isGranted || granted) {
            refusal = null
            return MicPermissionStatus.GRANTED
        }
        // Permanent: the system no longer offers its prompt — it answered at once without showing
        // it, or the user just chose not to be asked again. A dismissed prompt can be shown again.
        val rationaleAfter = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        val answeredAtOnce = SystemClock.elapsedRealtime() - askedAt < PROMPT_SHOWN_MS
        val permanent = !rationaleAfter && (rationaleBefore || answeredAtOnce)
        return (if (permanent) MicPermissionStatus.DENIED_PERMANENTLY else MicPermissionStatus.DENIED).also { refusal = it }
    }

    override fun openSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private companion object {
        const val PROMPT_SHOWN_MS = 350L
    }
}
