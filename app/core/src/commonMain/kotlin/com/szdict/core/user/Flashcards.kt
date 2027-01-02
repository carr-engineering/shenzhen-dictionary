package com.szdict.core.user

import com.szdict.core.api.DictMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

/** Which new words come first. */
enum class WordOrder { LISTS, HSK, MIXED }
/** What a card shows. */
enum class CardFront { MEANING, SOUND, CHARACTERS }
/** Where the new words of a round stand. */
enum class NewAmong { BETWEEN, FIRST, LAST }
enum class ThenAlso { PINYIN, SAY, NOTHING }
enum class Pace(val retention: Double) { LESS(0.8), NORMAL(0.9), MORE(0.95) }

/** How a deck is asked (CARD-030), stored with it. [ready]: the user has seen the first page that sets it up. */
@Serializable
data class DeckSettings(
    val ready: Boolean = false,
    /** New words a day. */
    val fresh: Int = 5,
    /** Cards in one round and in one day; 0 for no limit. */
    val round: Int = 0,
    val most: Int = 0,
    val hsk: Boolean = true,
    /** The most used words; null: from HSK 6 on. */
    val common: Boolean? = null,
    /** The lists that feed a deck other than the main one, which takes those set to "Use for flashcards". */
    val lists: List<Long> = emptyList(),
    /** Such a deck is asked like the main one, and only its sources are its own. */
    val asMain: Boolean = true,
    val order: WordOrder = WordOrder.LISTS,
    val front: CardFront = CardFront.MEANING,
    val way: AnswerWay = AnswerWay.WRITTEN,
    val then: ThenAlso = ThenAlso.PINYIN,
    val tones: Boolean = false,
    val play: Boolean = true,
    /** Says how many characters the word has, whichever way it is answered. */
    val length: Boolean = true,
    /** What is practised after a mistake. */
    val pick: Boolean = false,
    val write: Boolean = true,
    val say: Boolean = true,
    /** A missed card returns at the end of the round and not two cards later. */
    val returnsLast: Boolean = false,
    /** Misses after which a word is put aside; 0: never. */
    val aside: Int = Schedule.MISSES_UNTIL_ASIDE,
    /** A new word is shown before it is asked. */
    val showsNew: Boolean = false,
    val among: NewAmong = NewAmong.BETWEEN,
    /** The longest break in days; 0 for no limit. */
    val longest: Int = 0,
    val pace: Pace = Pace.NORMAL,
) {
    fun encode(): String = json.encodeToString(serializer(), this)
    fun commonOn(level: Int): Boolean = common ?: (level >= COMMON_FROM)
    val schedule: Schedule get() = Schedule(pace.retention, longest)

    /** The settings that count for a deck that is not the main one, whose are [main]. */
    fun beside(main: DeckSettings): DeckSettings = if (!asMain) this else main.copy(ready = true, hsk = hsk, common = common, lists = lists, asMain = true)

    /** Cards a day once words come back, about ten for each new one, and the minutes they take. */
    fun load(): Pair<Int, Int> {
        val cards = (fresh * when (pace) { Pace.LESS -> 7; Pace.NORMAL -> 10; Pace.MORE -> 16 } + 2) / 5 * 5
        val most = if (most > 0) minOf(most, cards) else cards
        val writes = way == AnswerWay.WRITTEN || way == AnswerWay.TYPED
        val seconds = when (way) { AnswerWay.WRITTEN -> 20; AnswerWay.TYPED -> 12; AnswerWay.SAID -> 10; AnswerWay.TURNED -> 7 } + if (writes && then != ThenAlso.NOTHING) 6 else 0
        return most to ((most * seconds + 30) / 60).coerceAtLeast(1)
    }

    companion object {
        const val COMMON_FROM = 6
        /** A new deck takes words from its lists only. */
        val OTHER = DeckSettings(ready = true, hsk = false, common = false)
        fun decode(text: String, main: Boolean = true): DeckSettings =
            if (text.isBlank()) (if (main) DeckSettings() else OTHER) else try { json.decodeFromString(serializer(), text) } catch (e: IllegalArgumentException) { if (main) DeckSettings() else OTHER }
    }
}

/** One card of a round, by the key of its word. */
@Serializable
data class RoundCard(val key: String, val fresh: Boolean = false, val shown: Boolean = false, val missed: Boolean = false)

/** A card that is done in this round. */
@Serializable
data class RoundDone(val key: String, val missed: Boolean, val due: Int)

/**
 * The cards of one sitting (CARD-010), stored after every answer. It lives for its [day]: on the next one the dates of
 * the words make a new round, so nothing of it is lost.
 */
@Serializable
data class Round(val mode: String, val day: Int, val queue: List<RoundCard>, val done: List<RoundDone> = emptyList()) {
    val all: Int get() = queue.size + done.size
    val started: Boolean get() = done.isNotEmpty() || queue.any { it.shown || it.missed }

    /** The first card was right; [due]: the day it comes back. */
    fun right(due: Int): Round = queue.first().let { copy(queue = queue.drop(1), done = done + RoundDone(it.key, it.missed, due)) }

    /** The first card was missed, or shown because it is new: it returns two cards later, or at the end when it is to be [last]. */
    fun later(missed: Boolean, last: Boolean = false): Round {
        val first = queue.first()
        val rest = queue.drop(1).toMutableList()
        rest.add(if (last) rest.size else minOf(RETURN, rest.size), first.copy(shown = true, missed = first.missed || missed))
        return copy(queue = rest)
    }

    fun without(key: String): Round = copy(queue = queue.filterNot { it.key == key }, done = done.filterNot { it.key == key })

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private const val RETURN = 2

        fun decode(text: String): Round? = if (text.isBlank()) null else try { json.decodeFromString(serializer(), text) } catch (e: IllegalArgumentException) { null }

        /** New words stand between the ones that come back: one after every two. */
        fun of(mode: DictMode, day: Int, due: List<String>, fresh: List<String>, among: NewAmong = NewAmong.BETWEEN): Round {
            val queue = ArrayList<RoundCard>()
            val new = ArrayDeque(if (among == NewAmong.BETWEEN) fresh else emptyList())
            if (among != NewAmong.BETWEEN) {
                val old = due.map { RoundCard(it) }
                val news = fresh.map { RoundCard(it, fresh = true) }
                return Round(mode.datasetName, day, if (among == NewAmong.FIRST) news + old else old + news)
            }
            due.forEachIndexed { i, key -> queue += RoundCard(key); if (i % 2 == 1) new.removeFirstOrNull()?.let { queue += RoundCard(it, fresh = true) } }
            new.mapTo(queue) { RoundCard(it, fresh = true) }
            return Round(mode.datasetName, day, queue)
        }
    }
}

/** A word that may become a flashcard: its entry and its HSK level, null outside HSK. */
data class NewWord(val entry: Int, val level: Int?)

/**
 * The next [count] new words (CARD-003): first those of [lists], then in turn a word of HSK and a common one, each the
 * most used that is left. [knows] is asked for the words the user did not choose; [markedKnown] for those in their lists,
 * which only their own tick keeps out; [taken] for those that are cards already.
 */
fun nextWords(count: Int, lists: List<Int>, hsk: List<NewWord>, common: List<NewWord>, taken: (Int) -> Boolean, markedKnown: (Int) -> Boolean, order: WordOrder = WordOrder.LISTS, knows: (NewWord) -> Boolean): List<Int> {
    val own = lists.asSequence().filter { !taken(it) && !markedKnown(it) }
    val (levels, used) = listOf(hsk, common).map { list -> list.asSequence().filter { !taken(it.entry) && !knows(it) }.map { it.entry } }
    val others = inTurn(levels, used)
    return when (order) {
        WordOrder.LISTS -> own + others
        WordOrder.HSK -> others + own
        WordOrder.MIXED -> inTurn(own, others)
    }.distinct().take(count).toList()
}

/** One of [a], one of [b] and so on; what both have comes once, and the other goes on with its next. */
private fun inTurn(a: Sequence<Int>, b: Sequence<Int>): Sequence<Int> = sequence {
    val seen = HashSet<Int>()
    val sources = listOf(a.iterator(), b.iterator())
    while (sources.any { it.hasNext() }) for (s in sources) while (s.hasNext()) { val next = s.next(); if (seen.add(next)) { yield(next); break } }
}

/** Whether a level says that the user knows the word. Few people know all of HSK 7–9, so that level alone says nothing. */
fun levelForCards(level: Int?): Int? = level?.takeIf { it < 7 }

/** The cards of [deck] that are in review: a card that came from a list is, as long as a list of [fed] has its word. */
fun UserData.inReview(deck: Long, fed: Set<WordKey>): List<Flashcard> =
    cards.filter { it.deck == deck && it.memory != null && (it.place == CardPlace.IN_REVIEW || it.place == CardPlace.FROM_LIST && it.word.key in fed) }

/** What a flashcard becomes by an answer: for all entries of the card, whose earliest date counts (CARD-021). */
class Answered(val changes: List<UserChange>, val undo: List<UserChange>, val memory: Memory, val aside: Boolean)

/**
 * One answer to the card of [words]. Only the first of a [day] moves the date; what comes after it in the round is practice
 * and is only noted. [place]: where a new card belongs.
 */
fun UserData.answering(words: List<UserWord>, deck: Long, place: CardPlace, schedule: Schedule, grade: Grade, way: AnswerWay, at: Long, day: Int, asideAfter: Int = Schedule.MISSES_UNTIL_ASIDE): Answered {
    val before = words.associateWith { w -> cards.firstOrNull { it.word.key == w.key } }
    val memory = before.values.mapNotNull { it?.memory }.minByOrNull { it.due }
    val counted = memory == null || memory.last < day
    val next = if (counted) schedule.after(memory, grade, day) else memory!!
    val aside = counted && asideAfter > 0 && next.misses >= asideAfter && next.misses > (memory?.misses ?: 0)
    val changes = ArrayList<UserChange>()
    val undo = ArrayList<UserChange>()
    for ((word, card) in before) {
        if (counted) {
            val now = Flashcard(word, card?.deck ?: deck, next, if (aside) CardPlace.PUT_ASIDE else card?.place?.takeIf { it == CardPlace.FROM_LIST || it == CardPlace.IN_REVIEW } ?: place)
            changes += UserChange.PutCard(now)
            undo += if (card != null) UserChange.PutCard(card) else UserChange.DropCard(word.key)
        }
        changes += UserChange.PutAnswer(CardAnswer(word.key, at, day, way, grade, counted))
        undo += UserChange.DropAnswer(word.key, at)
    }
    return Answered(changes, undo, next, aside)
}

/** Cards answered on each day, a card with several entries once; repeats within a round are not counted. */
fun cardsPerDay(answers: List<CardAnswer>): Map<Int, Int> =
    answers.filter { it.counted }.groupBy { it.day }.mapValues { (_, day) -> day.distinctBy { it.at }.size }

/** New words started on [day]: the ones whose first answer was on it. */
fun startedOn(day: Int, answers: List<CardAnswer>): Int {
    val earlier = answers.filter { it.day < day }.mapTo(HashSet()) { it.word }
    return answers.filter { it.day == day && it.counted && it.word !in earlier }.distinctBy { it.at }.size
}

// ---- how it sounds ----

/** What was typed for a reading (CARD-012). [wrong]: the syllables whose tone is another; [missing]: those without one. */
class TypedReading(val letters: Boolean, val wrong: List<Int> = emptyList(), val missing: List<Int> = emptyList()) {
    val tones: Boolean get() = wrong.isEmpty() && missing.isEmpty()
}

private val MARKS = HashMap<Char, Pair<Char, Int>>().apply {
    for ((base, marked) in mapOf('a' to "āáǎà", 'e' to "ēéěè", 'i' to "īíǐì", 'o' to "ōóǒò", 'u' to "ūúǔù", 'ü' to "ǖǘǚǜ", 'm' to "\u0000ḿ", 'n' to "\u0000ńňǹ")) marked.forEachIndexed { i, c -> if (c != '\u0000') put(c, base to i + 1) }
}

/**
 * Compares [typed] with the numbered syllables of a reading ("da4", "xue2"): with tone marks, digits or none, with or
 * without spaces. [neutral]: the tone that need not be typed, 5 for Mandarin.
 */
fun typedReading(typed: String, syllables: List<String>, tones: List<Int>, neutral: Int = 5): TypedReading {
    val signs = ArrayList<Pair<Char, Int>>()
    for (raw in typed.lowercase().replace("u:", "ü")) when {
        raw in "̄́̌̀" -> if (signs.isNotEmpty()) signs[signs.lastIndex] = signs.last().first to "̄́̌̀".indexOf(raw) + 1
        raw == '̈' -> if (signs.isNotEmpty()) signs[signs.lastIndex] = 'ü' to signs.last().second
        raw == 'v' -> signs += 'ü' to 0
        raw.isLetterOrDigit() -> signs += MARKS[raw] ?: (raw to 0)
    }
    val wrong = ArrayList<Int>()
    val missing = ArrayList<Int>()
    var at = 0
    for ((i, syllable) in syllables.withIndex()) {
        var tone = 0
        for (c in syllable.lowercase().replace("u:", "ü").replace('v', 'ü')) {
            if (!c.isLetterOrDigit()) continue
            val s = signs.getOrNull(at)
            if (s == null || s.first != c) return TypedReading(false)
            if (s.second > 0) tone = s.second
            at++
        }
        signs.getOrNull(at)?.first?.digitToIntOrNull()?.let { tone = if (it == 0) neutral else it; at++ }
        val want = tones.getOrElse(i) { 0 }
        // "nar3" for 哪儿: the digit behind the r belongs to the syllable before it.
        if (i > 0 && syllable.lowercase() == "r" && want == neutral && tone != 0 && missing.remove(i - 1)) { if (tone != tones[i - 1]) wrong += i - 1; continue }
        if (want == 0) continue
        if (tone == 0) { if (want != neutral) missing += i } else if (tone != want) wrong += i
    }
    return if (at == signs.size) TypedReading(true, wrong, missing) else TypedReading(false)
}
