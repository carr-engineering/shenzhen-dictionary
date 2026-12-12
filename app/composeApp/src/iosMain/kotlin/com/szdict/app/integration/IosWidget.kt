package com.szdict.app.integration

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.szdict.app.AppSession
import com.szdict.app.feature.hsk.WidgetProjection
import com.szdict.app.feature.hsk.WidgetReading
import com.szdict.app.i18n.AppStrings
import com.szdict.app.platform.IosAudioPlayer
import com.szdict.app.platform.activatePlaybackSession
import com.szdict.app.platform.deactivatePlaybackSession
import com.szdict.app.platform.IosHost
import com.szdict.app.platform.IosSpeaker
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.theme.DarkDictionaryPalette
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LightDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.core.api.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import platform.Foundation.NSUserDefaults

/**
 * The iOS home-screen widget (SET-060…067; the WidgetKit extension lives in
 * iosApp/SZDictWidget). The extension does not link the shared framework, so the app hands it
 * everything that depends on the settings — dictionary mode, script, tone colours, theme, the
 * resolved palettes and the interface strings — as one JSON value in the App Group's defaults, and
 * asks WidgetKit to reload whenever that value changes (SET-015, SET-062). The extension itself
 * only reads the bundled `<mode>-widget.json` projection and runs the daily pick (SET-063, SET-066).
 */
object IosWidget {
    const val APP_GROUP = "group.com.szdict.app"
    const val KEY = "szdict.widget"

    private var attached: AppSession? = null

    fun attach(session: AppSession, systemLocaleTag: () -> String) {
        if (attached === session) return
        attached = session
        session.scope.launch {
            snapshotFlow { session.settingsLoaded }.first { it }
            session.settings
                .map { appearance(it, systemLocaleTag()) }
                .distinctUntilChanged()
                .collect(::publish)
        }
    }

    private fun publish(value: String) {
        val defaults = NSUserDefaults(suiteName = APP_GROUP)
        if (defaults.stringForKey(KEY) == value) return
        defaults.setObject(value, KEY)
        IosHost.reloadWidgets?.invoke()
    }

    internal fun appearance(settings: Settings, systemLocaleTag: String): String {
        val mode = settings.dictionaryMode
        val strings = AppStrings(settings.uiLanguage.resolve(systemLocaleTag))
        val cantonese = mode == DictMode.CANTONESE
        val json = buildJsonObject {
            put("version", 1)
            put("mode", if (cantonese) "yue" else "zh")
            put("projection", WidgetProjection.assetName(mode))
            put("traditional", settings.script(mode) == Script.TRADITIONAL)
            put("toneColors", settings.toneColors)
            put("theme", settings.themeMode.stored)
            put("light", palette(if (cantonese) LightDictionaryPalette.forCantonese(false) else LightDictionaryPalette))
            put("dark", palette(if (cantonese) DarkDictionaryPalette.forCantonese(true) else DarkDictionaryPalette))
            put("strings", buildJsonObject {
                for (text in STRINGS) put(text, strings.text(text))
                put("levels", JsonArray((1..7).map { JsonPrimitive(hskLevelLabel(it)) }))
            })
        }
        return json.toString()
    }

    private fun palette(p: DictionaryPalette): JsonObject = buildJsonObject {
        put("bg", hex(p.bg))
        put("panel", hex(p.panel))
        put("fg", hex(p.fg))
        put("muted", hex(p.muted))
        put("border", hex(p.border))
        put("accent", hex(p.accent))
        put("tones", JsonArray(p.tones.map { JsonPrimitive(hex(it)) }))
        put("hsk", JsonArray(p.hskColors.map { JsonPrimitive(hex(it)) }))
    }

    private fun hex(color: Color): String = (color.toArgb().toLong() and 0xFFFFFF).toString(16).padStart(6, '0')

    private val STRINGS = listOf(
        "HSK word of the day",
        "Choose HSK levels",
        "Loading today’s word…",
        "Word unavailable",
        "No Cantonese reading",
        "Play pronunciation",
    )

    // --- SET-065: the speaker button --------------------------------------------------------

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player by lazy { IosAudioPlayer() }
    private val speaker by lazy { IosSpeaker() }
    private var job: Job? = null

    /**
     * Plays the word's installed recording, addressed by the projection row's reading — the
     * dictionary database is never opened — or the system voice when no recording is installed
     * (MED-011). [mode] is the projection's route prefix (`zh` / `yue`); [onDone] runs once when
     * playback ends or is replaced.
     *
     * A widget tap starts the app in the background, where playing does not switch the audio
     * session on by itself: it is switched on here and off again afterwards, so other apps' audio
     * comes back. The system voice gets a time limit, since it may never report the end of an
     * utterance it could not start, and the tap would then never finish.
     */
    fun play(mode: String, reading: String, text: String, onDone: () -> Unit) {
        val dictMode = if (mode == "yue") DictMode.CANTONESE else DictMode.MANDARIN
        job?.cancel()
        player.stop()
        speaker.stop()
        val next = scope.launch {
            activatePlaybackSession()
            val clips = resolve(dictMode, reading)
            val played = clips != null && player.play(clips)
            if (!played && text.isNotBlank()) {
                withTimeoutOrNull(SPEECH_LIMIT_MS) {
                    speaker.speak(text, if (dictMode == DictMode.CANTONESE) "zh-HK" else "zh-CN")
                }
            }
            deactivatePlaybackSession()
        }
        next.invokeOnCompletion { onDone() }
        job = next
    }

    private const val SPEECH_LIMIT_MS = 6_000L

    private val extensions = listOf("opus", "m4a", "ogg", "mp3")

    private fun resolve(mode: DictMode, reading: String): List<String>? {
        for (candidate in WidgetReading.clipCandidates(mode, reading)) {
            val paths = candidate.map { stem -> extensions.map { "$stem.$it" }.firstOrNull(player::has) }
            if (paths.isNotEmpty() && paths.none { it == null }) return paths.filterNotNull()
        }
        return null
    }
}
