package com.szdict.app.feature.voice

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.settings.SettingsSection
import com.szdict.app.feature.books.BookSpeech
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppAlertDialog
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.VoiceLanguage

/** One model of the `Downloaded models` section (SET-036). [language] is set where the system has a model for each. */
internal class VoiceModelEntry(val kind: Kind, val pack: VoiceModelPack, val language: VoiceLanguage? = null) {
    enum class Kind(val title: String, val use: String) {
        READING("Natural voices", "Read aloud in Mandarin and English"),
        RECOGNITION("Speech recognition", "Turns speech into text in Subtitles"),
    }
}

/** The models this device can have: none on Web, one for recognition on Android and one per language on iOS. */
internal fun AppSession.voiceModels(): List<VoiceModelEntry> = buildList {
    env.service<BookSpeech>(BookSpeech.KEY)?.pack?.let { add(VoiceModelEntry(VoiceModelEntry.Kind.READING, it)) }
    when (val pack = env.service<VoiceServices>(VoiceServices.KEY)?.modelPack) {
        null -> Unit
        is LanguageVoiceModelPack -> VoiceLanguage.entries.forEach { add(VoiceModelEntry(VoiceModelEntry.Kind.RECOGNITION, pack.pack(it), it)) }
        else -> add(VoiceModelEntry(VoiceModelEntry.Kind.RECOGNITION, pack))
    }
}

/** What the panel says about a model, and the button beside it. */
internal data class VoiceModelLine(val status: String, val action: Action?) {
    enum class Action(val label: String) { DOWNLOAD("Download"), DOWNLOAD_NOW("Download now"), RETRY("Retry"), DELETE("Delete") }
}

internal fun voiceModelLine(strings: AppStrings, state: VoicePackState, source: VoicePackSource): VoiceModelLine = when (state) {
    VoicePackState.Checking -> VoiceModelLine(strings.text("Checking…"), null)
    VoicePackState.Present -> when (source) {
        VoicePackSource.DOWNLOAD -> VoiceModelLine(strings.text("Downloaded"), VoiceModelLine.Action.DELETE)
        VoicePackSource.APP -> VoiceModelLine(strings.text("Included in the app"), null)
        VoicePackSource.SYSTEM -> VoiceModelLine(strings.text("Downloaded, managed by the system"), null)
    }
    is VoicePackState.Missing -> VoiceModelLine(
        state.sizeBytes?.takeIf { it > 0 }?.let { strings.text("Not downloaded, {0}", formatSize(it)) } ?: strings.text("Not downloaded"),
        VoiceModelLine.Action.DOWNLOAD,
    )
    is VoicePackState.Downloading -> when {
        state.waitingForWifi -> VoiceModelLine(strings.text("Waiting for Wi-Fi"), VoiceModelLine.Action.DOWNLOAD_NOW)
        state.progress != null -> VoiceModelLine(strings.text("Downloading… {0}%", (state.progress * 100).toInt().coerceIn(0, 100)), null)
        else -> VoiceModelLine(strings.text("Downloading…"), null)
    }
    is VoicePackState.Failed ->
        if (state.retryable) VoiceModelLine(strings.text("The download failed"), VoiceModelLine.Action.RETRY)
        else VoiceModelLine(strings.text("Not available on this device"), null)
}

/**
 * SET-036: the models this device can download, in a card of their own: whether each is here, and the button to download or
 * delete it. Where the system has a model for each language, the languages are rows under one title.
 */
@Composable
internal fun DownloadedModelsSection(session: AppSession) {
    val models = remember(session) { session.voiceModels() }
    if (models.isEmpty()) return
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    LaunchedEffect(models) { models.forEach { it.pack.refresh() } }
    SettingsSection(strings.text("Downloaded models"), strings.text("Larger parts of the app that you download only if you want them. They then work offline."), padded = false) {
        models.groupBy { it.kind }.entries.forEachIndexed { index, (kind, entries) ->
            if (index > 0) HorizontalDivider(color = palette.border)
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (entries.any { it.language != null }) {
                    Column {
                        Text(strings.text(kind.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = palette.fg)
                        Text(strings.text(kind.use), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                    }
                }
                for (model in entries) VoiceModelRow(session, model)
            }
        }
    }
}

@Composable
private fun VoiceModelRow(session: AppSession, model: VoiceModelEntry) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val state by model.pack.state.collectAsState()
    val line = voiceModelLine(strings, state, model.pack.source)
    val name = strings.text(model.kind.title)
    val language = model.language?.let { strings.text(it.label) }
    var deleting by remember { mutableStateOf(false) }
    val running = (state as? VoicePackState.Downloading)?.takeIf { !it.waitingForWifi }
    DownloadRow(
        title = language ?: name,
        use = if (language == null) strings.text(model.kind.use) else null,
        status = line.status,
        action = line.action?.let { strings.text(it.label) },
        spokenName = language?.let { strings.text("{0}: {1}", name, it) } ?: name,
        downloading = running != null,
        progress = running?.progress,
    ) {
        if (line.action == VoiceModelLine.Action.DELETE) deleting = true
        else if (model.kind == VoiceModelEntry.Kind.READING) session.voiceOffers.download()
        else model.pack.request()
    }
    if (deleting) AppAlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(strings.text("Delete this model?")) },
        text = {
            Text(
                strings.text(
                    if (model.kind == VoiceModelEntry.Kind.READING) "The system voice will read aloud instead. You can download the natural voices again here."
                    else "Subtitles will not work until you download the model again.",
                ),
            )
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(strings.text("Cancel"), color = palette.fg) } },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                if (model.kind == VoiceModelEntry.Kind.READING) session.voiceOffers.delete() else model.pack.remove()
            }) { Text(strings.text("Delete"), color = palette.accent) }
        },
    )
}

/** Something to download, in a card of Settings: its name, [use] and status, its one button, and the progress of a running download. */
@Composable
internal fun DownloadRow(
    title: String,
    use: String?,
    status: String,
    action: String?,
    spokenName: String,
    downloading: Boolean,
    progress: Float?,
    modifier: Modifier = Modifier,
    onAction: () -> Unit,
) {
    val palette = LocalDictionaryPalette.current
    Column(modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (use != null) FontWeight.SemiBold else null, color = palette.fg)
                if (use != null) Text(use, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                Text(status, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
            }
            if (action != null) OutlinedButton(onClick = onAction, colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg)) {
                Text(action, Modifier.clearAndSetSemantics { contentDescription = "$action, $spokenName" })
            }
        }
        if (downloading) DownloadBar(progress)
    }
}

/** A download's progress; without a figure from the platform the bar only moves. */
@Composable
internal fun DownloadBar(progress: Float?, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    if (progress == null) LinearProgressIndicator(modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.border)
    else LinearProgressIndicator({ progress.coerceIn(0f, 1f) }, modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.border)
}
