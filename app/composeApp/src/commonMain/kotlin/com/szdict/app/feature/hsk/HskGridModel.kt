package com.szdict.app.feature.hsk

import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.GrammarPoint
import com.szdict.core.api.HskCard
import com.szdict.core.api.HskCharCard
import com.szdict.core.api.HskLevelInfo
import com.szdict.core.api.Label
import com.szdict.core.api.Script

/** The views of the HSK destination (HSK-016). */
enum class HskSection { WORDS, CHARACTERS, GRAMMAR }

/** The views offered in [mode]: grammar lessons teach Mandarin, so Cantonese has none (HSK-100). */
fun hskSections(mode: DictMode): List<HskSection> =
    HskSection.entries.filter { it != HskSection.GRAMMAR || mode == DictMode.MANDARIN }

/** A level of the selector and its header count (HSK-011, HSK-021): syllabus words, characters or grammar points. */
data class HskLevelCount(val level: Int, val count: Int)

/** What a grid model was built for; a load is the latest only for its identity (HSK-062). */
data class HskIdentity(val mode: DictMode, val script: Script, val section: HskSection, val generation: Int)

sealed interface HskGridItem {
    /** Unique and stable across scrolling (HSK-026); a String so the lazy grid can save it. */
    val key: String
    val level: Int

    data class LevelHeader(override val level: Int, val count: Int) : HskGridItem {
        override val key: String get() = "header-$level"
    }

    data class Entry(override val key: String, override val level: Int, val card: EntryCard) : HskGridItem

    /** A syllabus category over the grammar points that follow it (HSK-101). */
    data class Category(override val key: String, override val level: Int, val name: Label) : HskGridItem

    data class Point(override val level: Int, val point: GrammarPoint) : HskGridItem {
        override val key: String get() = keyOf(point.id)

        companion object {
            fun keyOf(pointId: Int) = "g-$pointId"
        }
    }
}

/** A stop of the A–Z rail (HSK-017): an initial and the first grid item to show for it. */
data class HskLetterStop(val letter: Char, val index: Int)

/** The initial a card is filed under: its reading's first letter; `#` when it has no reading. */
fun hskInitial(card: EntryCard): Char =
    card.reading.canonical.trimStart().firstOrNull()?.uppercaseChar()?.takeIf { !card.noReading && it in 'A'..'Z' } ?: '#'

/**
 * The flattened grid (HSK-010): every loaded level in ascending order, each introduced by a
 * full-width header. Rows keep the dataset's storage order (HSK-030, HSK-032); nothing is sorted here.
 */
class HskGridModel(
    val identity: HskIdentity,
    /** Every non-empty level of the dataset, for the selector — loaded or not. */
    val levels: List<HskLevelCount>,
    val items: List<HskGridItem>,
    val headerIndexByLevel: Map<Int, Int>,
    /** True once every level of [levels] has been loaded. */
    val complete: Boolean,
    /** Per loaded level, the initials it contains, in grid order (HSK-017). */
    val lettersByLevel: Map<Int, List<HskLetterStop>> = emptyMap(),
) {
    fun levelAt(index: Int): Int? = items.getOrNull(index)?.level ?: levels.firstOrNull()?.level
}

/** Selector levels of the words or characters view; levels with nothing to show are omitted (HSK-081). */
fun hskLevelCounts(infos: List<HskLevelInfo>, section: HskSection): List<HskLevelCount> =
    infos.map { HskLevelCount(it.level, if (section == HskSection.CHARACTERS) it.charCount else it.wordCount) }
        .filter { it.count > 0 && it.level in 1..7 }
        .sortedBy { it.level }

fun hskWordItems(cards: List<HskCard>): List<HskGridItem.Entry> =
    cards.map { HskGridItem.Entry("w-${it.key}", it.level, it.card) }

fun hskCharItems(cards: List<HskCharCard>): List<HskGridItem.Entry> =
    cards.map { HskGridItem.Entry("c-${it.level}-${it.character}", it.level, it.card) }

fun grammarLevelCounts(points: List<GrammarPoint>): List<HskLevelCount> =
    points.groupingBy { it.level }.eachCount().map { (level, count) -> HskLevelCount(level, count) }.sortedBy { it.level }

/** The points of one level in syllabus order, each run of one category under its name (HSK-101). */
fun grammarItems(points: List<GrammarPoint>): List<HskGridItem> = buildList {
    points.forEachIndexed { i, point ->
        if (i == 0 || points[i - 1].category != point.category) add(HskGridItem.Category("gc-${point.id}", point.level, point.category))
        add(HskGridItem.Point(point.level, point))
    }
}

/**
 * Groups [loaded] entries under their level headers. A level that is loaded but empty gets no
 * header (HSK-081); a level not loaded yet is simply absent until its rows arrive. A repeated key
 * is dropped rather than crashing the grid (HSK-026, HSK-067).
 */
fun buildHskGrid(
    identity: HskIdentity,
    levels: List<HskLevelCount>,
    loaded: Map<Int, List<HskGridItem>>,
): HskGridModel {
    val items = ArrayList<HskGridItem>()
    val headers = LinkedHashMap<Int, Int>()
    val letters = HashMap<Int, List<HskLetterStop>>()
    val seen = HashSet<String>()
    for (level in levels) {
        val entries = loaded[level.level]?.filter { it.level == level.level && seen.add(it.key) } ?: continue
        if (entries.isEmpty()) continue
        val header = items.size
        headers[level.level] = header
        // Rows are already alphabetical (HSK-030); the first letter also brings the level's header.
        letters[level.level] = entries.withIndex().mapNotNull { (i, item) -> (item as? HskGridItem.Entry)?.let { hskInitial(it.card) to i } }
            .distinctBy { it.first }
            .mapIndexed { n, (letter, i) -> HskLetterStop(letter, if (n == 0) header else header + 1 + i) }
        items += HskGridItem.LevelHeader(level.level, level.count)
        items += entries
    }
    val shown = levels.filter { loaded[it.level]?.isEmpty() != true }
    return HskGridModel(identity, shown, items, headers, complete = levels.all { it.level in loaded }, lettersByLevel = letters)
}

/** HSK-020: two 270 dp cards, an 8 dp gap, and two 16 dp margins. */
internal fun hskColumnCount(paneWidthDp: Float, twoPane: Boolean): Int =
    if (twoPane && paneWidthDp >= 580f) 2 else 1

/** Placeholder card heights of the loading skeleton (HSK-063). */
val HskSkeletonHeights: List<Int> = listOf(138, 164, 124, 178, 146, 156, 132, 172)
