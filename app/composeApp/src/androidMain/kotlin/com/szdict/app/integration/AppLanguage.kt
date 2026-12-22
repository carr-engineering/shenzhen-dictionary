package com.szdict.app.integration

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.os.LocaleListCompat
import com.szdict.app.AppSession
import com.szdict.app.ui.theme.AfterAppearanceFadeMillis
import com.szdict.core.api.UiLanguageSetting
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Per-app language (SET-018, GLB-102). On Android 13+ the `ui_language` setting and the system's
 * per-app language screen are one choice: an in-app change is written to [LocaleManager], and a
 * change made in system settings is read back into the setting when the activity is created or told
 * of the new locale.
 * Older versions apply the setting in-app only.
 */
object AppLanguage {
    private val shipped = arrayOf("en", "zh-Hans", "zh-Hant")
    /** Counts locale changes, so that a composition which read [deviceLocaleTag] follows them. */
    private var localeChanges by mutableIntStateOf(0)

    /**
     * The device's preferred language among those the app has (GLB-101). On Android 13+ it is read
     * past the app's own language: after `System` is chosen, the process still has the old one until
     * the system has delivered the change.
     */
    fun deviceLocaleTag(context: Context): String {
        localeChanges
        val locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { context.getSystemService(LocaleManager::class.java)?.systemLocales?.getFirstMatch(shipped) }.getOrNull()
        } else null
        return (locale ?: LocaleListCompat.getAdjustedDefault()[0])?.toLanguageTag() ?: "en"
    }

    /** The activity is not recreated for a locale change; this does what its creation did. */
    fun onConfigurationChanged(activity: Activity, session: AppSession) {
        localeChanges++
        attach(activity, session)
    }

    fun apply(context: Context, setting: UiLanguageSetting) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        val wanted = if (setting == UiLanguageSetting.SYSTEM) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(setting.stored)
        if (manager.applicationLocales != wanted) runCatching { manager.applicationLocales = wanted }
    }

    private var watching: AppSession? = null
    /** A language chosen in the app has not reached the system yet: until then the setting is right. */
    private var unwritten = false

    /** Writes a waiting choice at once; also when the app stops, since the system's value wins at the next start. */
    fun flush(context: Context, session: AppSession) {
        if (!unwritten) return
        unwritten = false
        apply(context, session.settings.value.uiLanguage)
    }

    /**
     * Reads the system's per-app language into the setting once settings have loaded (the system
     * screen wins: it may have changed while the app was not running), then starts writing in-app
     * changes back to the system.
     */
    fun attach(activity: Activity, session: AppSession) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val context = activity.applicationContext
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        session.scope.launch {
            snapshotFlow { session.settingsLoaded }.first { it }
            val system = fromLocales(runCatching { manager.applicationLocales.toLanguageTags() }.getOrDefault(""))
            if (!unwritten && system != session.settings.value.uiLanguage) session.updateSettings { it.copy(uiLanguage = system) }
            if (watching === session) return@launch
            watching = session
            session.settings.map { it.uiLanguage }.distinctUntilChanged().drop(1).collectLatest {
                unwritten = true
                // The system answers with a configuration change for the whole activity.
                delay(AfterAppearanceFadeMillis)
                flush(context, session)
            }
        }
    }

    /** Maps the system's per-app locale list (language tags, comma separated; empty = follow system). */
    fun fromLocales(tags: String): UiLanguageSetting {
        val first = tags.split(',').firstOrNull { it.isNotBlank() }?.trim() ?: return UiLanguageSetting.SYSTEM
        return when (UiLanguageSetting.SYSTEM.resolve(first).tag) {
            "zh-Hans" -> UiLanguageSetting.ZH_HANS
            "zh-Hant" -> UiLanguageSetting.ZH_HANT
            else -> UiLanguageSetting.EN
        }
    }
}
