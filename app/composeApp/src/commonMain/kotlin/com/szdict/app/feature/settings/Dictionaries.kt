package com.szdict.app.feature.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.szdict.app.feature.voice.DownloadRow
import com.szdict.app.feature.voice.formatSize
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette

/**
 * A dictionary of the `Dictionaries` section (SET-038) and its files, relative to the data directory. The first file is the
 * dictionary itself; the others are otherwise downloaded when a feature first needs them (ARCH-143).
 */
enum class DictionaryDownload(val title: String, val use: String, val files: List<String>) {
    MANDARIN("Mandarin", "Chinese–English, with example sentences and grammar",
        listOf("mandarin.db", "mandarin-lm.db", "packs/sentences.db", "packs/grammar.db", "packs/decomposition.db")),
    CANTONESE("Cantonese", "Cantonese–English, with example sentences and grammar",
        listOf("cantonese.db", "cantonese-lm.db", "packs/sentences-yue.db", "packs/grammar.db", "packs/decomposition.db")),
    ENGLISH("English", "English–Chinese", listOf("packs/english.db")),
}

sealed interface DictionaryDownloadState {
    data object Checking : DictionaryDownloadState
    data object Stored : DictionaryDownloadState

    /** [remainingBytes] are still to download, null when unknown; [partly] when the dictionary itself is here and only extra parts are not. */
    data class Missing(val remainingBytes: Long?, val partly: Boolean) : DictionaryDownloadState
    data class Downloading(val progress: Float?) : DictionaryDownloadState
    data object Failed : DictionaryDownloadState

    /** The browser gives this page no storage: a private window, a full disk, or another tab that holds it. */
    data class Unavailable(val partly: Boolean) : DictionaryDownloadState
}

/** The platform's downloadable dictionaries: Web only, the other apps contain them. */
interface DictionaryDownloads {
    /** Reads snapshot state, so a composition follows it. */
    fun state(dictionary: DictionaryDownload): DictionaryDownloadState

    /** Reads again what is stored; downloads nothing. */
    fun refresh()
    fun download(dictionary: DictionaryDownload)

    companion object { const val KEY = "settings.dictionaries" }
}

/** What the store knows. [sizes] is empty while the manifest cannot be fetched; [loaded] has the bytes of the running downloads. */
internal class DictionaryFiles(
    /** Dictionaries whose button was pressed. The others say nothing of a shared file that comes with one of these. */
    val asked: Set<DictionaryDownload>,
    val stored: Set<String>,
    val sizes: Map<String, Long>,
    val loaded: Map<String, Long>,
    /** Files asked for in Settings that have not arrived or failed yet. */
    val requested: Set<String>,
    /** Files that arrived since the running request began: they stay in its progress, which so never goes back. */
    val arrived: Set<String>,
    val failed: Set<String>,
    val persistent: Boolean,
)

private val SharedFiles = DictionaryDownload.entries.flatMap { it.files }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys

internal fun dictionaryState(dictionary: DictionaryDownload, files: DictionaryFiles): DictionaryDownloadState {
    // A file the manifest does not list is not part of this release.
    val missing = dictionary.files.filter { it !in files.stored && (files.sizes.isEmpty() || it in files.sizes) }
    if (missing.isEmpty()) return DictionaryDownloadState.Stored
    if (!files.persistent) return DictionaryDownloadState.Unavailable(partly = dictionary.files.first() in files.stored)
    val asked = dictionary in files.asked
    val running = if (asked) missing.filter { it in files.requested || it in files.loaded }
        else missing.filter { it in files.loaded && it !in SharedFiles }
    if (running.isNotEmpty()) {
        val counted = running + dictionary.files.filter { it in files.arrived && it !in running }
        val total = counted.sumOf { files.sizes[it] ?: 0 }
        val loaded = counted.sumOf { (if (it in files.arrived) files.sizes[it] else files.loaded[it]) ?: 0 }
        return DictionaryDownloadState.Downloading(if (total > 0) (loaded.toFloat() / total).coerceIn(0f, 1f) else null)
    }
    if (asked && missing.any { it in files.failed }) return DictionaryDownloadState.Failed
    return DictionaryDownloadState.Missing(
        remainingBytes = missing.sumOf { files.sizes[it] ?: 0 }.takeIf { it > 0 },
        partly = dictionary.files.first() in files.stored,
    )
}

/** The status under a dictionary's name, and its button's label when it has one. */
internal fun dictionaryLine(strings: AppStrings, state: DictionaryDownloadState): Pair<String, String?> = when (state) {
    DictionaryDownloadState.Checking -> strings.text("Checking…") to null
    DictionaryDownloadState.Stored -> strings.text("Downloaded") to null
    is DictionaryDownloadState.Missing -> {
        val size = state.remainingBytes?.let(::formatSize)
        when {
            state.partly && size != null -> strings.text("Partly downloaded, {0} left", size)
            state.partly -> strings.text("Partly downloaded")
            size != null -> strings.text("Not downloaded, {0}", size)
            else -> strings.text("Not downloaded")
        } to "Download"
    }
    is DictionaryDownloadState.Downloading ->
        (state.progress?.let { strings.text("Downloading… {0}%", (it * 100).toInt()) } ?: strings.text("Downloading…")) to null
    DictionaryDownloadState.Failed -> strings.text("The download failed") to "Retry"
    is DictionaryDownloadState.Unavailable -> strings.text(
        if (state.partly) "Partly downloaded. To download the rest, close other tabs of this site or free some space, then reload."
        else "Cannot be stored in this tab. Close other tabs of this site or free some space, then reload.",
    ) to null
}

/** SET-038: which dictionaries this browser has stored, and the button to download the others. */
@Composable
internal fun DictionariesSection(downloads: DictionaryDownloads) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    LaunchedEffect(downloads) { downloads.refresh() }
    SettingsSection(
        strings.text("Downloaded dictionaries"),
        strings.text("Kept in this browser, so that they work offline. Parts that are missing are also downloaded when you first need them."),
        padded = false,
    ) {
        DictionaryDownload.entries.forEachIndexed { index, dictionary ->
            if (index > 0) HorizontalDivider(color = palette.border)
            val state = downloads.state(dictionary)
            val (status, action) = dictionaryLine(strings, state)
            val title = strings.text(dictionary.title)
            DownloadRow(
                title = title,
                use = strings.text(dictionary.use),
                status = status,
                action = action?.let(strings::text),
                spokenName = title,
                downloading = state is DictionaryDownloadState.Downloading,
                progress = (state as? DictionaryDownloadState.Downloading)?.progress,
                modifier = Modifier.padding(16.dp),
            ) { downloads.download(dictionary) }
        }
    }
}
