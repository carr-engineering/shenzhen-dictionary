package com.szdict.app.integration.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.appwidget.compose
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.szdict.app.feature.hsk.WidgetProjection
import com.szdict.app.feature.hsk.WidgetPick
import com.szdict.app.feature.hsk.WidgetRow
import kotlinx.serialization.json.Json
import com.szdict.app.platform.DataStoreSettingsStorage
import com.szdict.core.api.DailyPick
import com.szdict.core.api.DictMode
import com.szdict.core.api.Settings
import com.szdict.core.api.SettingsCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.SoftReference
import java.time.LocalDateTime
import java.time.ZoneId

/** Per-instance level mask (SET-061, HSK-072): bit 0 = HSK 1 … bit 6 = HSK 7-9. */
internal val WidgetLevelMaskKey = intPreferencesKey("hsk_level_mask")

/** Per-instance update interval in hours (SET-063): one of [DailyPick.INTERVALS]; absent means daily. */
internal val WidgetIntervalKey = intPreferencesKey("update_interval_hours")


/**
 * Per-instance word variant (SET-063): where in the shared deck this widget reads, so widgets with
 * the same levels and interval show different words. Given at configuration; absent means 0.
 */
internal val WidgetVariantKey = intPreferencesKey("word_variant")

/** Per-instance pronunciation visibility (SET-062): absent means shown. */
internal val WidgetShowReadingKey = booleanPreferencesKey("show_reading")

/** Bumped to recompose a live widget session on a date, time or settings change (SET-067). */
internal val WidgetRefreshTickKey = longPreferencesKey("refresh_tick")

/**
 * Reads the widget projection asset (`assets/data/<mode>-widget.json`, DATA-130) — never the
 * dictionary database (SET-066). The parsed rows are held softly so the widget host's memory stays
 * bounded; a missing or malformed asset yields null and the widget shows `Word unavailable`.
 */
internal object WidgetProjectionStore {
    private val mutex = Mutex()
    private val cache = HashMap<DictMode, SoftReference<WidgetProjection>>()

    suspend fun load(context: Context, mode: DictMode): WidgetProjection? {
        cache[mode]?.get()?.let { return it }
        return mutex.withLock {
            cache[mode]?.get() ?: withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open("data/" + WidgetProjection.assetName(mode)).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }.getOrNull()?.let(WidgetProjection::parse)
            }?.also { cache[mode] = SoftReference(it) }
        }
    }
}

/**
 * The word each widget shows, kept per widget with what it was picked for (mode, levels, interval,
 * time slot, app install), so a redraw within the same slot — a refresh, a settings change, the
 * process starting again — shows it at once instead of parsing the whole projection first.
 */
internal object WidgetRowCache {
    private const val PREFS = "hsk_widget_rows"
    private val json = Json { ignoreUnknownKeys = true }

    fun key(context: Context, mode: DictMode, levelMask: Int, intervalHours: Int, slot: Long, variant: Int): String {
        val installed = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        return "${mode.name}|$levelMask|$intervalHours|$slot|$variant|$installed"
    }

    fun get(context: Context, appWidgetId: Int, key: String): WidgetRow? {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("row_$appWidgetId", null) ?: return null
        val (storedKey, body) = stored.split('\n', limit = 2).takeIf { it.size == 2 } ?: return null
        if (storedKey != key) return null
        return runCatching { json.decodeFromString<WidgetRow>(body) }.getOrNull()
    }

    fun put(context: Context, appWidgetId: Int, key: String, row: WidgetRow) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("row_$appWidgetId", key + "\n" + json.encodeToString(WidgetRow.serializer(), row)).apply()
    }
}

/** The word a widget shows for a mode, levels, interval and slot; null when none matches. */
internal class PickedWord(val row: WidgetRow?)

internal object WidgetWord {
    /** The widget's word: the one it kept for the same pick, else picked from the projection and kept. */
    suspend fun pick(context: Context, appWidgetId: Int, mode: DictMode, levelMask: Int, intervalHours: Int, slot: Long, variant: Int): PickedWord {
        if (levelMask == 0) return PickedWord(null)
        val key = WidgetRowCache.key(context, mode, levelMask, intervalHours, slot, variant)
        WidgetRowCache.get(context, appWidgetId, key)?.let { return PickedWord(it) }
        val row = WidgetProjectionStore.load(context, mode)?.let { WidgetPick.pick(it.rows, levelMask, slot, intervalHours, variant) }
        if (row != null) WidgetRowCache.put(context, appWidgetId, key, row)
        return PickedWord(row)
    }
}

internal object WidgetSettings {
    fun flow(context: Context): Flow<Settings> =
        DataStoreSettingsStorage(context.applicationContext).values.map(SettingsCodec::decode)

    suspend fun current(context: Context): Settings = runCatching { flow(context).first() }.getOrDefault(Settings())

    fun systemLocaleTag(context: Context): String = context.resources.configuration.locales[0]?.toLanguageTag() ?: "en"
}

/** Refreshes every widget instance and keeps a refresh scheduled for the next word change. */
object HskWidgetUpdater {
    const val ACTION_REFRESH = "com.szdict.app.action.WIDGET_REFRESH"

    /**
     * Draws every placed widget and hands it to the launcher directly, inside the caller's broadcast
     * or activity: some systems pause a background app within a second or two, before Glance's own
     * background session gets to publish, which left widgets on `Loading` for long stretches.
     */
    /** Every placed SZ Dict widget, with the style of its picker entry. */
    internal fun placedIds(context: Context): List<Pair<Int, WidgetStyle>> {
        val manager = AppWidgetManager.getInstance(context)
        return Providers.flatMap { (receiver, style) ->
            manager.getAppWidgetIds(ComponentName(context, receiver)).map { it to style }
        }
    }

    /**
     * SET-063: the variant for widget [appWidgetId] once set to [levelMask] and [intervalHours]: the
     * one it has if no other placed widget with the same levels and interval uses it, else the lowest
     * one none of them uses. Only configured widgets count, so an abandoned placement holds none, and
     * a widget keeps its variant when another is added or removed.
     */
    internal suspend fun freeVariant(context: Context, appWidgetId: Int, levelMask: Int, intervalHours: Int): Int {
        val glance = GlanceAppWidgetManager(context)
        suspend fun state(id: Int) = runCatching { getAppWidgetState(context, PreferencesGlanceStateDefinition, glance.getGlanceIdBy(id)) }.getOrNull()
        val taken = placedIds(context).map { it.first }.filter { it != appWidgetId }.mapNotNull { id ->
            val other = state(id) ?: return@mapNotNull null
            val mask = other[WidgetLevelMaskKey] ?: return@mapNotNull null
            if (mask != levelMask || interval(other[WidgetIntervalKey]) != intervalHours) null else other[WidgetVariantKey] ?: 0
        }.toSet()
        val own = state(appWidgetId)?.get(WidgetVariantKey)
        if (own != null && own !in taken) return own
        return generateSequence(0) { it + 1 }.first { it !in taken }
    }

    private val Providers: List<Pair<Class<*>, WidgetStyle>> = listOf(
        HskBigCharacterWidgetReceiver::class.java to WidgetStyle.WATERMARK,
        HskMaterialWidgetReceiver::class.java to WidgetStyle.MATERIAL,
    )

    @OptIn(ExperimentalGlanceApi::class)
    suspend fun refreshAll(context: Context) {
        val app = context.applicationContext
        runCatching {
            val glance = GlanceAppWidgetManager(app)
            val manager = AppWidgetManager.getInstance(app)
            // From the system's own list: Glance's class-name registry can be stale after an update
            // (release builds rename classes), and then finds no widgets at all.
            val placed = placedIds(app)
            val ids = placed.map { glance.getGlanceIdBy(it.first) }
            var shortest = DailyPick.DAY_HOURS
            for (id in ids) {
                val interval = runCatching { getAppWidgetState(app, PreferencesGlanceStateDefinition, id)[WidgetIntervalKey] }.getOrNull()
                shortest = minOf(shortest, interval(interval))
                updateAppWidgetState(app, id) { it[WidgetRefreshTickKey] = System.currentTimeMillis() }
                val widget = HskWidget(placed.first { it.first == glance.getAppWidgetId(id) }.second)
                // With the launcher's options: the meanings are measured at the width it reports (fitWidth).
                val appWidgetId = glance.getAppWidgetId(id)
                runCatching { manager.updateAppWidget(appWidgetId, widget.compose(app, id, options = manager.getAppWidgetOptions(appWidgetId))) }
                    .onFailure { widget.update(app, id) }
            }
            if (ids.isNotEmpty()) {
                rememberShortestInterval(app, shortest)
                scheduleNext(app)
            }
        }
    }

    /** A stored interval, or daily when it is absent or not one of [DailyPick.INTERVALS]. */
    fun interval(stored: Int?): Int = stored?.takeIf { it in DailyPick.INTERVALS } ?: DailyPick.DAY_HOURS

    /** The time slot a widget with [intervalHours] shows now (SET-063), on the device's local clock. */
    fun currentSlot(intervalHours: Int): Long {
        val now = LocalDateTime.now()
        return DailyPick.slot(now.toLocalDate().toEpochDay(), now.hour, intervalHours)
    }

    /** The shortest interval of all placed widgets, kept so a synchronous broadcast can schedule from it. */
    fun rememberShortestInterval(context: Context, hours: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(SHORTEST_KEY, interval(hours)).apply()
    }

    /**
     * SET-067: the date-changed broadcast is not delivered to manifest receivers, so an inexact
     * alarm (no permission needed) refreshes shortly after the next slot starts: the next local
     * midnight for daily widgets, the next whole multiple of the shortest interval otherwise. Some
     * systems delete a frozen background app's alarms, and hold its jobs too (a vivo on Android 16
     * logs `Reason=frozen` within a minute of the app leaving the screen); there the system's own
     * half-hourly widget update (`updatePeriodMillis`) is what changes the word.
     */
    fun scheduleNext(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val hours = interval(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(SHORTEST_KEY, DailyPick.DAY_HOURS))
        val now = LocalDateTime.now()
        val nextHour = (now.hour / hours + 1) * hours
        val start = if (nextHour >= DailyPick.DAY_HOURS) now.toLocalDate().plusDays(1).atStartOfDay() else now.toLocalDate().atTime(nextHour, 0)
        val next = start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + 5_000
        // A bounded window: a plain inexact alarm may be deferred by an hour or more.
        runCatching { alarms.setWindow(AlarmManager.RTC, next, 10 * 60_000L, refreshIntent(context)) }
    }

    fun cancelScheduled(context: Context) {
        runCatching { context.getSystemService(AlarmManager::class.java)?.cancel(refreshIntent(context)) }
    }

    /**
     * Addressed to a receiver the manifest declares: an explicit broadcast to the abstract
     * [HskWidgetReceiver] has no component to start, so the alarm fired into nothing. The Big
     * character receiver is always enabled, whichever styles are placed, and refreshes them all.
     */
    private fun refreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, HskBigCharacterWidgetReceiver::class.java).setAction(ACTION_REFRESH),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private const val PREFS = "hsk_widget"
    private const val SHORTEST_KEY = "shortest_interval_hours"
}
