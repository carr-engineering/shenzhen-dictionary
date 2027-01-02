package com.szdict.app.feature.hsk

import com.szdict.app.ui.kit.RailStop
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.GrammarLessonRef
import com.szdict.core.api.GrammarPoint
import com.szdict.core.api.HskCard
import com.szdict.core.api.HskCharCard
import com.szdict.core.api.HskLevelInfo
import com.szdict.core.api.Label
import com.szdict.core.api.Routes
import com.szdict.core.api.Script

/** The lists of one HSK level (HSK-016). */
enum class HskSection { WORDS, CHARACTERS, GRAMMAR }

/** In the place of a level: the grammar lessons that belong to none (HSK-104). */
const val BEYOND_HSK: Int = Routes.BEYOND_HSK

/** What a level of the menu holds (HSK-011, HSK-021): syllabus words, characters and grammar points; null while not known. */
data class HskLevelCount(val level: Int, val words: Int, val characters: Int, val grammar: Int? = null) {
    fun of(section: HskSection): Int? = when (section) {
        HskSection.WORDS -> words
        HskSection.CHARACTERS -> characters
        HskSection.GRAMMAR -> grammar
    }
}

/** What a grid model was built for; a load is the latest only for its identity (HSK-062). */
data class HskIdentity(val mode: DictMode, val script: Script, val section: HskSection, val level: Int, val generation: Int)

sealed interface HskGridItem {
    /** Unique and stable across scrolling (HSK-026); a String so the lazy grid can save it. */
    val key: String

    data class Entry(override val key: String, val card: EntryCard) : HskGridItem

    /** A syllabus category over the grammar points that follow it (HSK-101). */
    data class Category(override val key: String, val name: Label) : HskGridItem

    data class Point(val point: GrammarPoint) : HskGridItem {
        override val key: String get() = keyOf(point.id)

        companion object {
            fun keyOf(pointId: Int) = "g-$pointId"
        }
    }

    /** A lesson that belongs to no level (HSK-104). */
    data class Lesson(val lesson: GrammarLessonRef) : HskGridItem {
        override val key: String get() = keyOf(lesson.id)

        companion object {
            fun keyOf(lessonId: String) = "l-$lessonId"
        }
    }
}

/** The initial a card is filed under: its reading's first letter; `#` when it has no reading. */
fun hskInitial(card: EntryCard): Char =
    card.reading.canonical.trimStart().firstOrNull()?.uppercaseChar()?.takeIf { !card.noReading && it in 'A'..'Z' } ?: '#'

/** One list of one level. Rows keep the dataset's storage order (HSK-030, HSK-032); nothing is sorted here. */
class HskGridModel(
    val identity: HskIdentity,
    val items: List<HskGridItem>,
    /** The initials the list contains, in its order (HSK-017); none for grammar, which is in syllabus order. */
    val letters: List<RailStop> = emptyList(),
)

/** The levels of the menu; levels with nothing to show are omitted (HSK-081). */
fun hskLevelCounts(infos: List<HskLevelInfo>): List<HskLevelCount> =
    infos.map { HskLevelCount(it.level, it.wordCount, it.charCount) }
        .filter { (it.words > 0 || it.characters > 0) && it.level in 1..7 }
        .sortedBy { it.level }

/** [levels] with the number of their grammar points. */
fun withGrammar(levels: List<HskLevelCount>, points: List<GrammarPoint>): List<HskLevelCount> {
    val counts = points.groupingBy { it.level }.eachCount()
    return levels.map { it.copy(grammar = counts[it.level] ?: 0) }
}

fun hskWordItems(cards: List<HskCard>): List<HskGridItem.Entry> =
    cards.map { HskGridItem.Entry("w-${it.key}", it.card) }

fun hskCharItems(cards: List<HskCharCard>): List<HskGridItem.Entry> =
    cards.map { HskGridItem.Entry("c-${it.level}-${it.character}", it.card) }

/** The points of one level in syllabus order, each run of one category under its name (HSK-101). */
fun grammarItems(points: List<GrammarPoint>): List<HskGridItem> = buildList {
    points.forEachIndexed { i, point ->
        if (i == 0 || points[i - 1].category != point.category) add(HskGridItem.Category("gc-${point.id}", point.category))
        add(HskGridItem.Point(point))
    }
}

/** The list of [items] with its letters. A repeated key is dropped rather than crashing the grid (HSK-026, HSK-067). */
fun buildHskGrid(identity: HskIdentity, items: List<HskGridItem>): HskGridModel {
    val seen = HashSet<String>()
    val rows = items.filter { seen.add(it.key) }
    // Rows are already alphabetical (HSK-030).
    val letters = rows.withIndex().mapNotNull { (i, item) -> (item as? HskGridItem.Entry)?.let { hskInitial(it.card) to i } }
        .distinctBy { it.first }.map { (letter, i) -> RailStop(letter.toString(), i) }
    return HskGridModel(identity, rows, letters)
}

/** HSK-020: as many columns of cards, each at least 270 dp wide and 8 dp apart, as fit beside the margins and the rail. */
internal fun hskColumnCount(paneWidthDp: Float): Int = ((paneWidthDp - 16f - 28f + 8f) / (270f + 8f)).toInt().coerceIn(1, 4)

/** Placeholder card heights of the loading skeleton (HSK-063). */
val HskSkeletonHeights: List<Int> = listOf(138, 164, 124, 178, 146, 156, 132, 172)
