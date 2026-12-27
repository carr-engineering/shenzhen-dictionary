package com.szdict.app.feature.books

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.voice.DownloadBar
import com.szdict.app.feature.voice.VoiceModelPack
import com.szdict.app.feature.voice.VoicePackState
import com.szdict.app.feature.voice.formatSize
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppAlertDialog
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Reading aloud was asked for while the natural voices are not on the device; [read] starts it (MED-113). */
internal class VoiceOffer(val pack: VoiceModelPack, val read: () -> Unit)

/**
 * The question whether to download the natural voices (MED-113). It comes when somebody starts reading a book or a
 * photo aloud, until they say no; while the download runs, the same tap shows its progress. The platform does the
 * download, so closing the question or leaving the page changes nothing about it.
 */
internal class VoiceOffers(private val session: AppSession) {
    private val pack: VoiceModelPack? get() = session.env.service<BookSpeech>(BookSpeech.KEY)?.pack

    /** The question on screen, or null. */
    var open by mutableStateOf<VoiceOffer?>(null)
        private set
    /** The user is not waiting for this download: the system's voice reads until it is done. */
    private var systemMeanwhile = false
    private var waiting: Job? = null

    /** Calls [read] now, or once the question is answered. */
    fun readAloud(chinese: Boolean, read: () -> Unit) {
        val pack = pack
        if (pack == null || !asks(pack, chinese)) read() else open = VoiceOffer(pack, read)
    }

    private fun asks(pack: VoiceModelPack, chinese: Boolean): Boolean {
        // Cantonese is read by the system's voice in any case.
        if (chinese && session.settings.value.dictionaryMode == DictMode.CANTONESE) return false
        val declined = session.settings.value.naturalVoicesDeclined
        return when (val state = pack.state.value) {
            is VoicePackState.Missing -> !declined
            is VoicePackState.Downloading -> !systemMeanwhile
            is VoicePackState.Failed -> {
                // Perhaps there was no connection when the platform was last asked.
                if (!state.retryable) pack.refresh()
                state.retryable && !declined && !systemMeanwhile
            }
            VoicePackState.Checking, VoicePackState.Present -> false
        }
    }

    /** Starts the download, or goes on with one that waits for Wi-Fi. A second tap does not start a second one. */
    fun download() {
        val pack = pack ?: return
        systemMeanwhile = false
        val state = pack.state.value
        if (state is VoicePackState.Downloading && !state.waitingForWifi) return
        pack.request()
        if (waiting?.isActive == true) return
        waiting = session.scope.launch {
            val end = pack.state.first { it is VoicePackState.Present || it is VoicePackState.Failed }
            // With the question on screen its text and button say so.
            if (end is VoicePackState.Present && open == null) session.showNotice("The natural voices are ready")
        }
    }

    /** `No thanks`: never asked again; Settings has the download (SET-036). */
    fun decline() {
        session.updateSettings { it.copy(naturalVoicesDeclined = true) }
        answer()
    }

    /** The system's voice reads now, and the download goes on. */
    fun readMeanwhile() {
        systemMeanwhile = true
        answer()
    }

    fun listen() = answer()

    /** Closed without an answer: nothing is read, and the next tap asks again. */
    fun close() { open = null }

    private fun answer() {
        val offer = open ?: return
        open = null
        offer.read()
    }

    /** Deletes the voices in Settings (SET-036). Whoever does that is not asked to download them again. */
    fun delete() {
        val pack = pack ?: return
        session.interruptBook?.invoke()
        session.stopPlayback()
        session.env.service<BookSpeech>(BookSpeech.KEY)?.stop()
        session.updateSettings { it.copy(naturalVoicesDeclined = true) }
        pack.remove()
    }
}

@Composable
internal fun VoiceOfferDialog(session: AppSession) {
    val offers = session.voiceOffers
    val offer = offers.open ?: return
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val state by offer.pack.state.collectAsState()
    val now = state
    @Composable fun Answer(label: String, main: Boolean, onClick: () -> Unit) =
        TextButton(onClick) { Text(strings.text(label), color = if (main) palette.accent else palette.fg) }
    AppAlertDialog(
        onDismissRequest = offers::close,
        title = {
            Text(
                strings.text(
                    when {
                        now is VoicePackState.Present -> "The natural voices are ready"
                        now is VoicePackState.Downloading -> "Downloading the natural voices"
                        now is VoicePackState.Failed -> "Could not download the voices."
                        else -> "Download the natural voices?"
                    },
                ),
            )
        },
        text = {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (now) {
                    VoicePackState.Present -> Text(strings.text("You can change the voice in Settings."))
                    is VoicePackState.Downloading -> {
                        if (now.waitingForWifi) Text(strings.text("Waiting for Wi-Fi"))
                        else {
                            now.progress?.let { Text(strings.text("{0}% downloaded", (it * 100).toInt().coerceIn(0, 100))) }
                            DownloadBar(now.progress)
                        }
                        Text(strings.text("You can close this. The download goes on."))
                    }
                    is VoicePackState.Failed -> Text(strings.text("Check your connection and the free space on this device."))
                    else -> {
                        val size = (now as? VoicePackState.Missing)?.sizeBytes?.takeIf { it > 0 }
                        Text(strings.text("They sound much more like a person than the system voice and work without a connection."))
                        Text(if (size != null) strings.text("One download of {0}. You can also do this later in Settings.", formatSize(size)) else strings.text("You can also do this later in Settings."))
                    }
                }
            }
        },
        dismissButton = {
            when (now) {
                VoicePackState.Present -> Answer("Close", false, offers::close)
                is VoicePackState.Downloading, is VoicePackState.Failed -> Answer("Use the system voice", false, offers::readMeanwhile)
                else -> Answer("No thanks", false, offers::decline)
            }
        },
        confirmButton = {
            when (now) {
                VoicePackState.Present -> Answer("Listen", true, offers::listen)
                is VoicePackState.Downloading -> if (now.waitingForWifi) Answer("Download now", true, offers::download) else Answer("Close", true, offers::close)
                is VoicePackState.Failed -> Answer("Retry", true, offers::download)
                else -> Answer("Download", true, offers::download)
            }
        },
    )
}
