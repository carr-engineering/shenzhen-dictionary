package com.szdict.app.feature.search

import kotlin.math.floor
import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMT
import platform.Foundation.timeIntervalSince1970

/** Set by `setDemoEpochDay` from the Debug host for store screenshots; null everywhere else. */
internal var demoEpochDay: Long? = null

internal actual fun localEpochDay(): Long {
    demoEpochDay?.let { return it }
    val now = NSDate()
    val local = now.timeIntervalSince1970 + NSTimeZone.localTimeZone.secondsFromGMTForDate(now).toDouble()
    return floor(local / 86_400.0).toLong()
}

internal actual fun localEpochDay(millis: Long): Long {
    val date = NSDate(timeIntervalSinceReferenceDate = millis / 1000.0 - 978_307_200.0)
    return floor((millis / 1000.0 + NSTimeZone.localTimeZone.secondsFromGMTForDate(date).toDouble()) / 86_400.0).toLong()
}
