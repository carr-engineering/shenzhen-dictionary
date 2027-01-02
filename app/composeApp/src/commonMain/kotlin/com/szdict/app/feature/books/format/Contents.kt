package com.szdict.app.feature.books.format

/** A line of the table of contents (TXT-138): it leads to [block] of [chapter]; [level] 0 is the outermost. */
data class ContentsEntry(val title: String, val level: Int, val chapter: Int, val block: Int = 0)

/**
 * A title the file names, at block [at] of the whole book. [level]: how deep it stands, in the file's own steps.
 * [linked]: false for a heading over others that leads nowhere itself. [cuts]: a chapter begins here.
 */
internal class Point(val at: Int, val title: String, val level: Int = 0, val linked: Boolean = true, val cuts: Boolean = true)

/** The contents list of chapters that begin at the blocks [starts]: every point, and the chapters no point names. */
internal fun contentsOf(chapters: List<Chapter>, starts: List<Int>, points: List<Point>): List<ContentsEntry> {
    val sorted = points.sortedBy { it.at }
    val out = ArrayList<ContentsEntry>()
    // The file's levels may skip steps or begin deep: what counts is under which line another one stands.
    val above = ArrayList<Int>()
    fun add(title: String, level: Int, chapter: Int, block: Int) {
        while (above.isNotEmpty() && above.last() >= level) above.removeAt(above.lastIndex)
        val entry = ContentsEntry(title, above.size, chapter, block)
        if (out.lastOrNull() == entry) { above += level; return }
        out += entry
        above += level
    }
    // Text before the first title stands beside the outermost ones, not over them.
    var level = sorted.minOfOrNull { it.level } ?: 0
    // Both lists are in the order of the text; a long book has thousands of each.
    var next = 0
    chapters.forEachIndexed { i, chapter ->
        while (next < sorted.size && sorted[next].at < starts[i]) next++
        val own = ArrayList<Point>()
        while (next < sorted.size && sorted[next].at < starts[i] + chapter.blocks.size) own += sorted[next++]
        if (own.isEmpty()) add(chapter.title, level, i, 0)
        for (p in own) {
            add(p.title, p.level, i, p.at - starts[i])
            if (p.cuts) level = p.level
        }
    }
    return out
}

/** What stands under what in a contents list, and which lines are seen while only some sections are open. */
class ContentsTree(val entries: List<ContentsEntry>) {
    private val parents = IntArray(entries.size).also { out ->
        val above = ArrayList<Int>()
        entries.forEachIndexed { i, e ->
            while (above.isNotEmpty() && entries[above.last()].level >= e.level) above.removeAt(above.lastIndex)
            out[i] = above.lastOrNull() ?: -1
            above += i
        }
    }

    /** The lines with others under them. */
    val sections: Set<Int> = parents.filterTo(LinkedHashSet()) { it >= 0 }

    /** The lines [i] stands under, the nearest first. */
    fun above(i: Int): List<Int> = generateSequence(parents.getOrNull(i)) { parents[it] }.takeWhile { it >= 0 }.toList()

    fun visible(open: Set<Int>): List<Int> {
        val seen = BooleanArray(entries.size)
        for (i in entries.indices) seen[i] = parents[i] < 0 || seen[parents[i]] && parents[i] in open
        return entries.indices.filter { seen[it] }
    }

    /** The line that holds [block] of [chapter]: the last one before it. */
    fun at(chapter: Int, block: Int): Int =
        entries.indexOfLast { it.chapter < chapter || it.chapter == chapter && it.block <= block }.coerceAtLeast(0)
}
