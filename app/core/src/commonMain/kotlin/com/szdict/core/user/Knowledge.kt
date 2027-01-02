package com.szdict.core.user

/** What says that a word is known or not (KNOW-001), in the order in which it is asked. */
enum class KnownBy { MARK, FLASHCARDS, LEVEL, READING }

/** [by] is null for a word nothing says anything about: it is not known. */
data class Verdict(val known: Boolean, val by: KnownBy?)

/**
 * What the user knows, for one opened dictionary (KNOW-001): the first of their own mark, the flashcards, and their HSK
 * level or the chapters they read that has an answer decides. Everything is in memory by entry id, so a page of text asks
 * nothing of the disk.
 *
 * [level]: 0 for none, 1–6, and 7 for the 7–9 band. [enough]: the points that make a word known, 0 for never.
 */
class Knowledge(
    val level: Int = 0,
    val enough: Int = 10,
    private val marks: Map<Int, Boolean> = emptyMap(),
    private val cards: Map<Int, Boolean> = emptyMap(),
    private val points: Map<Int, Int> = emptyMap(),
) {
    /** [hsk]: the HSK level of the word itself, null outside HSK. */
    fun verdict(entry: Int, hsk: Int?): Verdict {
        marks[entry]?.let { return Verdict(it, KnownBy.MARK) }
        cards[entry]?.let { return Verdict(it, KnownBy.FLASHCARDS) }
        if (hsk != null && hsk <= level) return Verdict(true, KnownBy.LEVEL)
        if (enough > 0 && points(entry) >= enough) return Verdict(true, KnownBy.READING)
        return Verdict(false, null)
    }

    fun knows(entry: Int, hsk: Int?): Boolean = verdict(entry, hsk).known

    /**
     * The entries behind one card (KNOW-005): known when every different word is, by the first reason that applies to
     * them all in the order of [KnownBy]. [hsk]: the card's lowest level, for it counts as one word of HSK.
     */
    fun verdict(words: List<Int>, hsk: Int?): Verdict {
        val each = words.map { verdict(it, hsk) }
        each.firstOrNull { !it.known }?.let { missing -> return missing }
        return Verdict(each.isNotEmpty(), each.mapNotNull { it.by }.minOrNull())
    }

    fun points(entry: Int): Int = points[entry] ?: 0

    fun mark(entry: Int): Boolean? = marks[entry]

    /** Met in a chapter or asked as a flashcard, but not known yet. */
    fun isLearning(entry: Int, hsk: Int?): Boolean = !knows(entry, hsk) && (points(entry) > 0 || entry in cards || entry in started)

    /** Entries with a flashcard that has been answered but gives no verdict. */
    var started: Set<Int> = emptySet()
        internal set

    companion object {
        val ENOUGH_CHOICES = listOf(5, 10, 20, 0)

        /** What a flashcard says: known when it is kept for three weeks, not known from a miss to the next right answer of a later day, else nothing. */
        fun of(memory: Memory?): Boolean? = when {
            memory == null -> null
            memory.lastWrong -> false
            memory.stability >= Schedule.KNOWN_DAYS -> true
            else -> null
        }

        /** [data] for the entries of one dictionary; [ids] finds the entry of a word, null for one that is gone. */
        fun from(data: UserData, level: Int, enough: Int, ids: Map<String, Int>, inDictionary: (WordKey) -> Boolean): Knowledge {
            val marks = HashMap<Int, Boolean>()
            val newest = HashMap<Int, Long>()
            for (m in data.marks) if (inDictionary(m.word.key)) ids[m.word.key.key]?.let { id ->
                // Two old words that are one entry now: the newest mark counts.
                if (m.at >= (newest[id] ?: Long.MIN_VALUE)) { marks[id] = m.known; newest[id] = m.at }
            }
            val cards = HashMap<Int, Boolean>()
            val started = HashSet<Int>()
            for (c in data.cards) if (c.memory != null && inDictionary(c.word.key)) ids[c.word.key.key]?.let { id ->
                // A card the user took out no longer says that a word is missing: they may have found it too easy.
                of(c.memory)?.let { if (it || c.place != CardPlace.REMOVED) cards[id] = it }
                started += id
            }
            val points = HashMap<Int, Int>()
            for (p in data.points) if (inDictionary(p.word.key)) ids[p.word.key.key]?.let { points[it] = maxOf(points[it] ?: 0, p.points) }
            return Knowledge(level, enough, marks, cards, points).also { it.started = started }
        }
    }
}
