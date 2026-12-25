package com.szdict.app.feature.search

import java.time.LocalDate

internal actual fun localEpochDay(): Long = LocalDate.now().toEpochDay()

internal actual fun localEpochDay(millis: Long): Long =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
