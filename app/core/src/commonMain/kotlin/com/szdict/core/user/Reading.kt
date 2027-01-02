package com.szdict.core.user

import com.szdict.core.api.DictMode

/** What a finished chapter meant for a word (KNOW-012). */
enum class Met { NEW, AGAIN, NOW_KNOWN, KNOWN }

fun met(knownBefore: Boolean, knownAfter: Boolean, pointsBefore: Int): Met = when {
    knownBefore -> Met.KNOWN
    knownAfter -> Met.NOW_KNOWN
    pointsBefore > 0 -> Met.AGAIN
    else -> Met.NEW
}

/** The parts of [start] until [end] of [text] that were not finished yet on [day], or on no day at all where it is null: a text counts once a day (KNOW-011), however it is divided. */
fun UserData.unread(text: String, mode: DictMode, start: Int, end: Int, day: Int?): List<IntRange> {
    var left = listOf(start until end)
    for (f in finished) if (f.text == text && f.mode == mode && (day == null || f.day == day)) {
        left = left.flatMap { r -> listOf(r.first..minOf(r.last, f.start - 1), maxOf(r.first, f.end)..r.last) }.filter { !it.isEmpty() }
    }
    return left
}

/** One point for each of [words] and the note that the chapter is finished (KNOW-010). */
fun UserData.finishing(chapter: FinishedChapter, words: Collection<UserWord>): List<UserChange> {
    val before = points.associateBy { it.word.key }
    return words.distinctBy { it.key }.map { UserChange.PutPoints(ReadingPoints(it, (before[it.key]?.points ?: 0) + 1, chapter.day)) } + UserChange.PutFinished(chapter)
}

/** What takes [changes], made from this data by [finishing], back. */
fun UserData.undoing(changes: List<UserChange>): List<UserChange> {
    val before = points.associateBy { it.word.key }
    return changes.mapNotNull { c ->
        when (c) {
            is UserChange.PutPoints -> before[c.points.word.key]?.let { UserChange.PutPoints(it) } ?: UserChange.DropPoints(c.points.word.key)
            is UserChange.PutFinished -> UserChange.DropFinished(c.chapter)
            else -> null
        }
    }
}
