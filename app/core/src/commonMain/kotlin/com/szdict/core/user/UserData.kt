package com.szdict.core.user

import com.szdict.core.api.DictMode
import com.szdict.core.api.Script

/** One entry of one dictionary by its permanent key (DATA-014): ids change with every dictionary, keys do not. */
data class WordKey(val mode: DictMode, val key: String)

/**
 * A dictionary entry as the user's data keeps it: its [key], and its text, by which it is found again when a
 * correction of the dictionary changed the key (USER-004).
 */
data class UserWord(val key: WordKey, val traditional: String, val simplified: String, val reading: String) {
    val mode: DictMode get() = key.mode
}

/** A search that was made (HIST-001). [at]: milliseconds since 1970. */
data class PastSearch(val mode: DictMode, val text: String, val at: Long, val times: Int = 1)

/** A word whose page was opened (HIST-005). */
data class OpenedWord(val word: UserWord, val at: Long, val times: Int = 1)

enum class ListTakes(val stored: String) { WORDS("words"), SENTENCES("sentences"), BOTH("both") }

/** A list of saved things (LIST-001). A blank [name] is one of the two lists everybody has, named by the app in its language. */
data class SavedList(val id: Long, val name: String, val takes: ListTakes, val feedsFlashcards: Boolean, val position: Int)

/** What is in a list: a [word], or a [sentence] with where it came from. */
data class SavedItem(val id: Long, val list: Long, val mode: DictMode, val word: UserWord? = null, val sentence: String? = null, val source: String = "", val at: Long)

/** How many cards the saved words are in the user's script: spellings that the script writes alike are one (LIST-002). */
fun Iterable<SavedItem>.wordCount(script: (DictMode) -> Script): Int = mapNotNullTo(HashSet()) { item ->
    item.word?.let { Triple(it.mode, if (script(it.mode) == Script.SIMPLIFIED) it.simplified else it.traditional, it.reading) }
}.size

/** The user's own word on whether they know a word (KNOW-002). */
data class KnownMark(val word: UserWord, val known: Boolean, val at: Long)

/** How often a word was met in finished chapters (KNOW-010). [lastDay]: days since 1970. */
data class ReadingPoints(val word: UserWord, val points: Int, val lastDay: Int)

/** A part of a [text] that was read to its end: [start] until [end] are places in the text, so a new division into parts keeps it. */
data class FinishedChapter(val text: String, val mode: DictMode, val start: Int, val end: Int, val day: Int)

/** A deck of flashcards (CARD-001). [settings] and [round] are written by the flashcards themselves. */
data class Deck(val id: Long, val name: String, val position: Int, val settings: String = "", val round: String = "")

/** [FROM_LIST]: in review as long as a list that feeds its deck has the word; taken out of it, the card rests with its memory (CARD-004). */
enum class CardPlace(val stored: String) { IN_REVIEW("review"), FROM_LIST("list"), PUT_ASIDE("aside"), REMOVED("removed") }

/** What the schedule knows of a card that has been answered (CARD-020); [due] and [last] are days since 1970. */
data class Memory(val stability: Double, val difficulty: Double, val due: Int, val last: Int, val lastWrong: Boolean = false, val misses: Int = 0)

/** A word that is a flashcard. Without a [memory] it was never answered. */
data class Flashcard(val word: UserWord, val deck: Long, val memory: Memory? = null, val place: CardPlace = CardPlace.IN_REVIEW)

enum class AnswerWay(val stored: String) { WRITTEN("written"), TYPED("typed"), SAID("said"), TURNED("turned") }

/** One answer to a flashcard; [counted] is the first of its day, the one that moved the date. */
data class CardAnswer(val word: WordKey, val at: Long, val day: Int, val way: AnswerWay, val grade: Grade, val counted: Boolean)

/** Everything the user's data holds but the answers, which only the progress page and the export read. */
data class UserData(
    val searches: List<PastSearch> = emptyList(),
    val opened: List<OpenedWord> = emptyList(),
    val lists: List<SavedList> = emptyList(),
    val items: List<SavedItem> = emptyList(),
    val marks: List<KnownMark> = emptyList(),
    val points: List<ReadingPoints> = emptyList(),
    val finished: List<FinishedChapter> = emptyList(),
    val decks: List<Deck> = emptyList(),
    val cards: List<Flashcard> = emptyList(),
)

/** One change of the user's data. Changes that belong together are written together, all or none ([UserStore.write]). */
sealed interface UserChange {
    data class PutSearch(val search: PastSearch) : UserChange
    data class DropSearch(val mode: DictMode, val text: String) : UserChange
    data class PutOpened(val opened: OpenedWord) : UserChange
    data class DropOpened(val word: WordKey) : UserChange
    data object ClearHistory : UserChange

    data class PutList(val list: SavedList) : UserChange
    /** The list and what is in it. */
    data class DropList(val id: Long) : UserChange
    data class PutItem(val item: SavedItem) : UserChange
    data class DropItem(val id: Long) : UserChange

    data class PutMark(val mark: KnownMark) : UserChange
    data class DropMark(val word: WordKey) : UserChange
    data class PutPoints(val points: ReadingPoints) : UserChange
    data class DropPoints(val word: WordKey) : UserChange
    data class PutFinished(val chapter: FinishedChapter) : UserChange
    data class DropFinished(val chapter: FinishedChapter) : UserChange

    data class PutDeck(val deck: Deck) : UserChange
    data class DropDeck(val id: Long) : UserChange
    data class PutCard(val card: Flashcard) : UserChange
    data class DropCard(val word: WordKey) : UserChange
    data class PutAnswer(val answer: CardAnswer) : UserChange
    data class DropAnswer(val word: WordKey, val at: Long) : UserChange
    /** The answers of a word whose key a correction of the dictionary changed. */
    data class MoveAnswers(val from: WordKey, val to: WordKey) : UserChange

    data class PutValue(val name: String, val value: String) : UserChange
    data object ClearAll : UserChange
}

/**
 * Where the user's data is kept (USER-001), apart from the dictionaries: a database file on Android and iOS, the
 * browser's database on the Web, which may delete it and therefore only ever holds the history ([keepsLearning]).
 */
interface UserStore {
    /** Whether marks, lists, points and flashcards are kept here. */
    val keepsLearning: Boolean

    suspend fun load(): UserData

    suspend fun answers(): List<CardAnswer>

    /** Writes all of [changes] or none of them, and returns once they are safe. */
    suspend fun write(changes: List<UserChange>)
}

/** Single values kept with the user's data, so that a backup of it has them (USER-003): what the user set about what they know. */
interface UserValues {
    suspend fun values(): Map<String, String>
    /** On the calling thread, for the moment the app is put away. A blank value is kept as one. */
    fun writeValues(values: Map<String, String>)
}

/** Keeps nothing beyond the process: previews, tests, and a browser without a database. */
class MemoryUserStore(override val keepsLearning: Boolean = true, private var data: UserData = UserData()) : UserStore {
    val values = LinkedHashMap<String, String>()
    private val answers = ArrayList<CardAnswer>()

    override suspend fun load(): UserData = data
    override suspend fun answers(): List<CardAnswer> = answers.toList()

    override suspend fun write(changes: List<UserChange>) {
        for (c in changes) {
            when (c) {
                is UserChange.PutValue -> values[c.name] = c.value
                is UserChange.PutAnswer -> answers += c.answer
                is UserChange.DropAnswer -> answers.removeAll { it.word == c.word && it.at == c.at }
                is UserChange.MoveAnswers -> for (i in answers.indices) if (answers[i].word == c.from) answers[i] = answers[i].copy(word = c.to)
                UserChange.ClearAll -> answers.clear()
                else -> {}
            }
        }
        data = data.with(changes)
    }
}

private inline fun <T> List<T>.put(item: T, same: (T) -> Boolean): List<T> {
    val at = indexOfFirst(same)
    return if (at < 0) this + item else toMutableList().also { it[at] = item }
}

/** The data after [changes], as [UserStore.load] would give it. */
fun UserData.with(changes: List<UserChange>): UserData {
    if (changes.size < 20) return changes.fold(this) { data, change -> data.with(change) }
    // A chapter or an imported file changes thousands of words: by key, not by going through the lists for each.
    val marks = marks.associateByTo(LinkedHashMap()) { it.word.key }
    val points = points.associateByTo(LinkedHashMap()) { it.word.key }
    val cards = cards.associateByTo(LinkedHashMap()) { it.word.key }
    val items = items.associateByTo(LinkedHashMap()) { it.id }
    fun whole(d: UserData) = d.copy(marks = marks.values.toList(), points = points.values.toList(), cards = cards.values.toList(), items = items.values.toList())
    fun reset(d: UserData) {
        marks.clear(); d.marks.forEach { marks[it.word.key] = it }
        points.clear(); d.points.forEach { points[it.word.key] = it }
        cards.clear(); d.cards.forEach { cards[it.word.key] = it }
        items.clear(); d.items.forEach { items[it.id] = it }
    }
    var data = this
    for (c in changes) when (c) {
        is UserChange.PutMark -> marks[c.mark.word.key] = c.mark
        is UserChange.DropMark -> marks.remove(c.word)
        is UserChange.PutPoints -> points[c.points.word.key] = c.points
        is UserChange.DropPoints -> points.remove(c.word)
        is UserChange.PutCard -> cards[c.card.word.key] = c.card
        is UserChange.DropCard -> cards.remove(c.word)
        is UserChange.PutItem -> items[c.item.id] = c.item
        is UserChange.DropItem -> items.remove(c.id)
        is UserChange.DropList, is UserChange.DropDeck, UserChange.ClearAll -> { data = whole(data).with(c); reset(data) }
        else -> data = data.with(c)
    }
    return whole(data)
}

/** The data after [change], as [UserStore.load] would give it. */
fun UserData.with(change: UserChange): UserData = when (change) {
    is UserChange.PutSearch -> copy(searches = searches.put(change.search) { it.mode == change.search.mode && it.text == change.search.text })
    is UserChange.DropSearch -> copy(searches = searches.filterNot { it.mode == change.mode && it.text == change.text })
    is UserChange.PutOpened -> copy(opened = opened.put(change.opened) { it.word.key == change.opened.word.key })
    is UserChange.DropOpened -> copy(opened = opened.filterNot { it.word.key == change.word })
    UserChange.ClearHistory -> copy(searches = emptyList(), opened = emptyList())
    is UserChange.PutList -> copy(lists = lists.put(change.list) { it.id == change.list.id })
    is UserChange.DropList -> copy(lists = lists.filterNot { it.id == change.id }, items = items.filterNot { it.list == change.id })
    is UserChange.PutItem -> copy(items = items.put(change.item) { it.id == change.item.id })
    is UserChange.DropItem -> copy(items = items.filterNot { it.id == change.id })
    is UserChange.PutMark -> copy(marks = marks.put(change.mark) { it.word.key == change.mark.word.key })
    is UserChange.DropMark -> copy(marks = marks.filterNot { it.word.key == change.word })
    is UserChange.PutPoints -> copy(points = points.put(change.points) { it.word.key == change.points.word.key })
    is UserChange.DropPoints -> copy(points = points.filterNot { it.word.key == change.word })
    is UserChange.PutFinished -> copy(finished = finished + change.chapter)
    is UserChange.DropFinished -> copy(finished = finished - change.chapter)
    is UserChange.PutDeck -> copy(decks = decks.put(change.deck) { it.id == change.deck.id })
    is UserChange.DropDeck -> copy(decks = decks.filterNot { it.id == change.id }, cards = cards.filterNot { it.deck == change.id })
    is UserChange.PutCard -> copy(cards = cards.put(change.card) { it.word.key == change.card.word.key })
    is UserChange.DropCard -> copy(cards = cards.filterNot { it.word.key == change.word })
    UserChange.ClearAll -> UserData()
    is UserChange.PutValue, is UserChange.PutAnswer, is UserChange.DropAnswer, is UserChange.MoveAnswers -> this
}
