package com.szdict.app.integration.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.szdict.app.feature.hsk.WidgetPick
import com.szdict.app.feature.hsk.WidgetRow
import com.szdict.app.feature.settings.NewWidgetLevelMask
import com.szdict.app.feature.settings.WidgetShelf
import com.szdict.core.api.DailyPick
import com.szdict.core.api.DictMode

/**
 * SET-026 on Android: counts placed HSK word widgets from the system's own list, and adds one
 * through the launcher's pin sheet (the Tone colours style, first in the picker, SET-069).
 */
internal class AndroidWidgetShelf(context: Context) : WidgetShelf {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override suspend fun count(): Int {
        val placed = HskWidgetUpdater.placedIds(app).size
        if (placed > 0 && !everPlaced) prefs.edit().putBoolean(EVER_PLACED, true).apply()
        return placed
    }

    override val canAdd: Boolean
        get() = runCatching { AppWidgetManager.getInstance(app).isRequestPinAppWidgetSupported }.getOrDefault(false)

    override fun add(): Boolean = runCatching {
        AppWidgetManager.getInstance(app).requestPinAppWidget(ComponentName(app, HskBigCharacterWidgetReceiver::class.java), null, null)
    }.getOrDefault(false)

    override val appLabel: String get() = app.applicationInfo.loadLabel(app.packageManager).toString()

    override val everPlaced: Boolean get() = prefs.getBoolean(EVER_PLACED, false)

    override fun recordVisit(): Int {
        val visits = prefs.getInt(VISITS, 0) + 1
        prefs.edit().putInt(VISITS, visits).apply()
        return visits
    }

    override suspend fun sample(mode: DictMode): WidgetRow? =
        WidgetProjectionStore.load(app, mode)?.let { WidgetPick.pick(it.rows, NewWidgetLevelMask, HskWidgetUpdater.currentSlot(DailyPick.DAY_HOURS)) }

    private companion object {
        const val PREFS = "settings_widget_card"
        const val EVER_PLACED = "ever_placed"
        const val VISITS = "visits_without_widget"
    }
}
