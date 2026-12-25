package com.szdict.app.feature.search

/** Device-local date as an epoch day, the input of the Word of the Day pick (SRCH-115, SET-063). */
internal expect fun localEpochDay(): Long

/** The device-local epoch day of the moment [millis] after 1970. */
internal expect fun localEpochDay(millis: Long): Long
