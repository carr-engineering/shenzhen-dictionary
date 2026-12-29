package com.szdict.app.feature.voice

import android.app.Application
import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.play.core.assetpacks.AssetPackManagerFactory
import com.google.android.play.core.assetpacks.AssetPackState
import com.google.android.play.core.assetpacks.AssetPackStateUpdateListener
import com.google.android.play.core.assetpacks.model.AssetPackStatus
import com.szdict.app.VoiceDelivery
import com.szdict.voice.VoiceModel
import com.szdict.voice.VoiceModelFiles
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The Play build's voice model: the on-demand asset pack `voicepack` (VOICE-095, ARCH-142). */
internal object FlavorVoiceDelivery : VoiceDelivery {
    override fun pack(app: Application, activities: ActivityTracker): AndroidVoiceModelPack = PlayVoiceModelPack(app, activities)

    /** The voices for books: the asset pack `bookvoices` (ARCH-210). */
    override fun bookVoices(app: Application, activities: ActivityTracker, complete: (File) -> Boolean): BookVoiceFiles =
        PlayBookVoices(app, activities, complete)
}

/**
 * The voice model as an on-demand Play Asset Delivery pack (VOICE-095). The Play Store downloads
 * and stores it; the app only asks for it after the user taps `Download model`, follows its state
 * and reads the installed files. The app declares no network permission and sends nothing (VOICE-021).
 *
 * A pack over 200 MB waits for Wi-Fi on mobile data: `Download now` then opens Play's own
 * confirmation dialog, which the app never bypasses. If the Play Store later removes the pack
 * (app data cleared), [refresh] finds it missing and Voice offers the download again.
 */
class PlayVoiceModelPack(context: Context, activities: ActivityTracker) :
    PlayPack(context, activities, PACK, VoiceModel.ASSET_DIR, VoiceModel::isComplete), AndroidVoiceModelPack {
    override fun files(): VoiceModelFiles? = installedDir()?.let { VoiceModelFiles.Directory(it) }

    companion object {
        /** voicepack/build.gradle.kts `packName`. */
        const val PACK = "voicepack"
    }
}

private class PlayBookVoices(context: Context, activities: ActivityTracker, complete: (File) -> Boolean) :
    PlayPack(context, activities, "bookvoices", "book-voice", complete), BookVoiceFiles {
    override fun directory(): File? = installedDir()
}

/** One on-demand asset pack: [pack] holds the files in the folder [folder], all there when [complete] says so. */
abstract class PlayPack(
    context: Context, private val activities: ActivityTracker,
    private val pack: String, private val folder: String, private val complete: (File) -> Boolean,
) : VoiceModelPack {
    private val manager = AssetPackManagerFactory.getInstance(context.applicationContext)
    private val _state = MutableStateFlow<VoicePackState>(VoicePackState.Checking)
    override val state: StateFlow<VoicePackState> = _state

    /** The last status Play reported, to decide what `Download now` / `Download model` does. */
    private var status = AssetPackStatus.UNKNOWN
    private var confirmations = 0

    // Play calls listeners on the main thread. Registered when Voice first asks, not at app start.
    private val listener = AssetPackStateUpdateListener { update -> if (update.name() == pack) apply(update) }
    private var listening = false

    override fun refresh() {
        listen()
        if (installedDir() != null) {
            status = AssetPackStatus.COMPLETED
            _state.value = VoicePackState.Present
            return
        }
        // A download in progress keeps showing its progress while Play answers.
        if (_state.value !is VoicePackState.Downloading) _state.value = VoicePackState.Checking
        manager.getPackStates(listOf(pack))
            .addOnSuccessListener { states -> states.packStates()[pack]?.let(::apply) ?: unavailable() }
            // No Play Store, or the app was not installed from Google Play.
            .addOnFailureListener { unavailable() }
    }

    override fun request() {
        listen()
        when (status) {
            AssetPackStatus.WAITING_FOR_WIFI, AssetPackStatus.REQUIRES_USER_CONFIRMATION -> confirm()
            AssetPackStatus.PENDING, AssetPackStatus.DOWNLOADING, AssetPackStatus.TRANSFERRING -> Unit
            else -> {
                // Already here, not only when Play answers: a second tap must not ask twice.
                status = AssetPackStatus.PENDING
                _state.value = VoicePackState.Downloading(progress = null)
                manager.fetch(listOf(pack))
                    .addOnSuccessListener { states -> states.packStates()[pack]?.let(::apply) }
                    .addOnFailureListener { failed() }
            }
        }
    }

    /** Play deletes the files; the next answer about the pack is that it is not installed (SET-036). */
    override fun remove() {
        listen()
        status = AssetPackStatus.UNKNOWN
        _state.value = VoicePackState.Checking
        manager.removePack(pack).addOnCompleteListener { refresh() }
    }

    private fun apply(update: AssetPackState) {
        status = update.status()
        _state.value = when (status) {
            AssetPackStatus.COMPLETED -> if (installedDir() != null) VoicePackState.Present else VoicePackState.Failed(retryable = true)
            AssetPackStatus.PENDING -> VoicePackState.Downloading(progress = null)
            AssetPackStatus.DOWNLOADING -> VoicePackState.Downloading(progress(update))
            // Play moves the downloaded files into place; nearly done.
            AssetPackStatus.TRANSFERRING -> VoicePackState.Downloading(progress = update.transferProgressPercentage() / 100f)
            AssetPackStatus.WAITING_FOR_WIFI -> VoicePackState.Downloading(progress(update), waitingForWifi = true)
            // Play needs the user's consent first (for example an app not installed from Play):
            // `Download model` then shows Play's dialog.
            AssetPackStatus.REQUIRES_USER_CONFIRMATION -> VoicePackState.Missing(update.totalBytesToDownload().takeIf { it > 0 })
            AssetPackStatus.FAILED, AssetPackStatus.CANCELED -> VoicePackState.Failed(retryable = true)
            else -> VoicePackState.Missing(update.totalBytesToDownload().takeIf { it > 0 })
        }
    }

    /** Play's own dialog: mobile-data download, or the consent Play asks for (VOICE-095). */
    private fun confirm() {
        val activity = activities.current ?: return
        var launcher: ActivityResultLauncher<IntentSenderRequest>? = null
        launcher = activity.activityResultRegistry.register(
            "$pack-confirmation-${confirmations++}",
            ActivityResultContracts.StartIntentSenderForResult(),
        ) {
            launcher?.unregister()
            refresh()
        }
        val shown = if (status == AssetPackStatus.WAITING_FOR_WIFI) manager.showCellularDataConfirmation(launcher)
        else manager.showConfirmationDialog(launcher)
        if (!shown) {
            launcher.unregister()
            refresh()
        }
    }

    private fun listen() {
        if (listening) return
        manager.registerListener(listener)
        listening = true
    }

    protected fun installedDir(): File? =
        manager.getPackLocation(pack)?.assetsPath()
            ?.let { File(it, folder) }
            ?.takeIf(complete)

    private fun progress(pack: AssetPackState): Float? =
        pack.totalBytesToDownload().takeIf { it > 0 }?.let { pack.bytesDownloaded().toFloat() / it }

    private fun failed() {
        status = AssetPackStatus.FAILED
        _state.value = VoicePackState.Failed(retryable = true)
    }

    /** Play cannot deliver the pack at all: Voice is unavailable, as in a build without the model. */
    private fun unavailable() {
        status = AssetPackStatus.UNKNOWN
        _state.value = VoicePackState.Failed(retryable = false)
    }
}
