@file:OptIn(ExperimentalForeignApi::class)

package com.szdict.app.integration

import com.szdict.app.feature.hsk.WidgetPick
import com.szdict.app.feature.hsk.WidgetProjection
import com.szdict.app.feature.hsk.WidgetRow
import com.szdict.app.feature.settings.NewWidgetLevelMask
import com.szdict.app.feature.settings.WidgetShelf
import com.szdict.app.platform.IosBundle
import com.szdict.app.platform.readFileBytes
import com.szdict.core.api.DailyPick
import com.szdict.core.api.DictMode
import kotlin.coroutines.resume
import kotlin.math.floor
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUserDefaults
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMT
import platform.Foundation.timeIntervalSince1970

/** Implemented by the Swift host, which asks WidgetKit (it has no Objective-C API) how many HSK word widgets are placed. */
interface WidgetCounter {
    fun count(done: WidgetCountCallback)
}

interface WidgetCountCallback {
    fun done(count: Int)
}

/**
 * SET-026 on iOS: the count comes from WidgetKit's current configurations (every size, Lock Screen
 * included). iOS has no way for an app to add a widget, so the card shows a three-step guide.
 */
internal class IosWidgetShelf : WidgetShelf {
    private val defaults = NSUserDefaults.standardUserDefaults

    override suspend fun count(): Int {
        val counter = counter ?: return 0
        val placed = suspendCancellableCoroutine { continuation ->
            counter.count(object : WidgetCountCallback {
                override fun done(count: Int) { if (continuation.isActive) continuation.resume(count) }
            })
        }
        if (placed > 0 && !everPlaced) defaults.setBool(true, EVER_PLACED)
        return placed
    }

    override val canAdd: Boolean get() = false

    override fun add(): Boolean = false

    override val appLabel: String
        get() = (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleDisplayName") as? String) ?: "SZ Dict"

    override val everPlaced: Boolean get() = defaults.boolForKey(EVER_PLACED)

    override fun recordVisit(): Int {
        val visits = defaults.integerForKey(VISITS).toInt() + 1
        defaults.setInteger(visits.toLong(), VISITS)
        return visits
    }

    override suspend fun sample(mode: DictMode): WidgetRow? {
        val bytes = readFileBytes(IosBundle.path("data/" + WidgetProjection.assetName(mode))) ?: return null
        val rows = WidgetProjection.parse(bytes.decodeToString())?.rows ?: return null
        // The local calendar day, as the widget extension's own pick counts it.
        val local = NSDate().timeIntervalSince1970 + NSTimeZone.localTimeZone.secondsFromGMT.toDouble()
        val day = floor(local / 86_400.0).toLong()
        val hour = floor((local - day * 86_400.0) / 3_600.0).toInt()
        return WidgetPick.pick(rows, NewWidgetLevelMask, DailyPick.slot(day, hour, DailyPick.DAY_HOURS))
    }

    companion object {
        /** Installed by the Swift host through `setWidgetCounter`. */
        var counter: WidgetCounter? = null
        private const val EVER_PLACED = "szdict.widgetCard.everPlaced"
        private const val VISITS = "szdict.widgetCard.visitsWithoutWidget"
    }
}
