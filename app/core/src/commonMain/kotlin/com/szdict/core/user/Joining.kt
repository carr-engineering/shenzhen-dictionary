package com.szdict.core.user

import com.szdict.core.api.DictMode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Ids of the lists everybody has (LIST-001), and of the main deck (CARD-001). */
const val WORDS_LIST = 1L
const val SENTENCES_LIST = 2L
const val MAIN_DECK = 1L

/** Which of two flashcards of one word is kept: the one answered last, then one that was answered at all. */
private fun later(a: Flashcard, b: Flashcard): Flashcard = if ((b.memory?.last ?: -1) > (a.memory?.last ?: -1)) b else a

/** What moves the words of [moved], from the key they were kept under to the entry they are now (USER-004). Where both have data they are joined like in an import. */
fun UserData.movedTo(moved: Map<WordKey, UserWord>): List<UserChange> {
    if (moved.isEmpty()) return emptyList()
    val changes = ArrayList<UserChange>()
    val marks = marks.associateByTo(HashMap()) { it.word.key }
    val points = points.associateByTo(HashMap()) { it.word.key }
    val cards = cards.associateByTo(HashMap()) { it.word.key }
    val opened = opened.associateByTo(HashMap()) { it.word.key }
    for ((old, word) in moved) {
        marks[old]?.let { mark ->
            val kept = mark.copy(word = word).let { own -> marks[word.key]?.takeIf { it.at > own.at } ?: own }
            marks[word.key] = kept
            changes += UserChange.DropMark(old); changes += UserChange.PutMark(kept)
        }
        points[old]?.let { p ->
            val kept = p.copy(word = word).let { own -> points[word.key]?.takeIf { it.points > own.points } ?: own }
            points[word.key] = kept
            changes += UserChange.DropPoints(old); changes += UserChange.PutPoints(kept)
        }
        cards[old]?.let { card ->
            val kept = card.copy(word = word).let { own -> cards[word.key]?.let { later(own, it) } ?: own }
            cards[word.key] = kept
            changes += UserChange.DropCard(old); changes += UserChange.PutCard(kept); changes += UserChange.MoveAnswers(old, word.key)
        }
        opened[old]?.let { o ->
            val kept = o.copy(word = word).let { own -> opened[word.key]?.takeIf { it.at > own.at } ?: own }
            opened[word.key] = kept
            changes += UserChange.DropOpened(old); changes += UserChange.PutOpened(kept)
        }
    }
    val inList = items.mapNotNullTo(HashSet()) { i -> i.word?.let { i.list to it.key } }
    for (item in items) {
        val word = item.word?.let { moved[it.key] } ?: continue
        changes += if (inList.add(item.list to word.key)) UserChange.PutItem(item.copy(word = word)) else UserChange.DropItem(item.id)
    }
    return changes
}

/** Every word the data speaks of. */
fun UserData.words(): Set<UserWord> = HashSet<UserWord>().also { all ->
    opened.mapTo(all) { it.word }
    items.mapNotNullTo(all) { it.word }
    marks.mapTo(all) { it.word }
    points.mapTo(all) { it.word }
    cards.mapTo(all) { it.word }
}

// ---- the exported file (USER-010) ----

/** How far a book was read: the book is known by its [fingerprint], not by its name. */
@Serializable
data class BookPlace(val fingerprint: String, val title: String, val chapter: Int, val block: Int, val offset: Int, val progress: Float, val opened: Long)

/** What an exported file holds. The search history is never in it: others may see the file. */
class UserFile(val data: UserData, val answers: List<CardAnswer>, val hskLevel: Int, val books: List<BookPlace>, val exportedAt: Long) {
    fun encode(): String = Json.encodeToString(
        FileDto.serializer(),
        FileDto(
            exported = exportedAt, hskLevel = hskLevel,
            lists = data.lists.map { l -> ListDto(l.id, l.name, l.takes.stored, l.feedsFlashcards, l.position, data.items.filter { it.list == l.id }.map { i -> ItemDto(i.mode.datasetName, i.word?.dto(), i.sentence, i.source, i.at) }) },
            marks = data.marks.map { MarkDto(it.word.dto(), it.known, it.at) },
            points = data.points.map { PointsDto(it.word.dto(), it.points, it.lastDay) },
            finished = data.finished.map { FinishedDto(it.text, it.mode.datasetName, it.start, it.end, it.day) },
            decks = data.decks.map { d ->
                DeckDto(d.id, d.name, d.position, d.settings, data.cards.filter { it.deck == d.id }.map { c ->
                    CardDto(c.word.dto(), c.place.stored, c.memory?.let { MemoryDto(it.stability, it.difficulty, it.due, it.last, it.lastWrong, it.misses) })
                })
            },
            answers = answers.map { AnswerDto(it.word.mode.datasetName, it.word.key, it.at, it.day, it.way.stored, it.grade.rating, it.counted) },
            books = books,
        ),
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Null for a file that is not one of these, or is damaged. */
        fun decode(text: String): UserFile? {
            val f = try { json.decodeFromString(FileDto.serializer(), text.removePrefix("\uFEFF")) } catch (e: IllegalArgumentException) { return null }
            if (f.format != FORMAT) return null
            val items = ArrayList<SavedItem>()
            val cards = ArrayList<Flashcard>()
            return UserFile(
                UserData(
                    lists = f.lists.map { l ->
                        for (i in l.items) mode(i.dictionary)?.let { m -> if (i.word != null || i.sentence != null) items += SavedItem(items.size + 1L, l.id, m, i.word?.word(), i.sentence, i.source, i.at) }
                        SavedList(l.id, l.name, ListTakes.entries.firstOrNull { it.stored == l.takes } ?: ListTakes.BOTH, l.feedsFlashcards, l.position)
                    },
                    items = items,
                    marks = f.marks.mapNotNull { m -> m.word.word()?.let { KnownMark(it, m.known, m.at) } },
                    points = f.points.mapNotNull { p -> p.word.word()?.let { ReadingPoints(it, p.points, p.lastDay) } },
                    finished = f.finished.mapNotNull { c -> mode(c.dictionary)?.let { FinishedChapter(c.text, it, c.start, c.end, c.day) } },
                    decks = f.decks.map { d ->
                        for (c in d.cards) c.word.word()?.let { w ->
                            cards += Flashcard(w, d.id, c.memory?.let { Memory(it.stability, it.difficulty, it.due, it.last, it.lastWrong, it.misses) }, CardPlace.entries.firstOrNull { it.stored == c.place } ?: CardPlace.IN_REVIEW)
                        }
                        Deck(d.id, d.name, d.position, d.settings)
                    },
                    cards = cards,
                ),
                f.answers.mapNotNull { a ->
                    mode(a.dictionary)?.let { m ->
                        CardAnswer(WordKey(m, a.key), a.at, a.day, AnswerWay.entries.firstOrNull { it.stored == a.way } ?: AnswerWay.TURNED, Grade.entries.firstOrNull { it.rating == a.grade } ?: Grade.GOOD, a.counted)
                    }
                },
                f.hskLevel.coerceIn(0, 7), f.books, f.exported,
            )
        }

        private fun mode(name: String) = DictMode.entries.firstOrNull { it.datasetName == name }
        private fun UserWord.dto() = WordDto(key.mode.datasetName, key.key, traditional, simplified, reading)
        private fun WordDto.word() = mode(dictionary)?.let { UserWord(WordKey(it, key), traditional, simplified, reading) }
    }
}

/**
 * What adds [file] to this data (USER-011): nothing is deleted, and importing a file twice changes nothing the second time. Lists and decks
 * of one name are joined; of two marks the newest stays, of points the larger number, of flashcards the one answered last. [newId] gives ids for what is new.
 */
fun UserData.adding(file: UserFile, answers: List<CardAnswer>, newId: () -> Long): List<UserChange> {
    val other = file.data
    val changes = ArrayList<UserChange>()
    val listIds = HashMap<Long, Long>()
    for (l in other.lists) {
        val same = lists.firstOrNull { it.id == l.id && l.id <= SENTENCES_LIST } ?: lists.firstOrNull { if (l.name.isBlank()) it.name.isBlank() && it.takes == l.takes else it.name == l.name }
        listIds[l.id] = same?.id ?: newId().also { changes += UserChange.PutList(l.copy(id = it, position = (lists.maxOfOrNull { o -> o.position } ?: 0) + 1 + l.position)) }
    }
    val words = HashSet<Pair<Long, WordKey>>()
    val sentences = HashSet<Pair<Long, String>>()
    for (i in items) { i.word?.let { words += i.list to it.key }; i.sentence?.let { sentences += i.list to it } }
    for (i in other.items) {
        val list = listIds[i.list] ?: continue
        val fresh = i.word?.let { words.add(list to it.key) } ?: i.sentence?.let { sentences.add(list to it) } ?: false
        if (fresh) changes += UserChange.PutItem(i.copy(id = newId(), list = list))
    }
    val marks = marks.associateBy { it.word.key }
    for (m in other.marks) if (marks[m.word.key].let { it == null || it.at < m.at }) changes += UserChange.PutMark(m)
    val points = points.associateBy { it.word.key }
    for (p in other.points) if (points[p.word.key].let { it == null || it.points < p.points }) changes += UserChange.PutPoints(p)
    val finished = finished.toHashSet()
    for (c in other.finished) if (finished.add(c)) changes += UserChange.PutFinished(c)
    val deckIds = HashMap<Long, Long>()
    for (d in other.decks) {
        val same = decks.firstOrNull { it.id == d.id && d.id == MAIN_DECK } ?: decks.firstOrNull { it.name == d.name }
        // The lists that feed a deck have other ids here.
        val settings = if (d.settings.isBlank()) "" else DeckSettings.decode(d.settings, d.id == MAIN_DECK).let { s -> s.copy(lists = s.lists.mapNotNull { listIds[it] }).encode() }
        deckIds[d.id] = same?.id ?: newId().also { changes += UserChange.PutDeck(d.copy(id = it, position = (decks.maxOfOrNull { o -> o.position } ?: 0) + 1 + d.position, settings = settings)) }
        // Flashcards that were not set up on this device are asked as they were on the other one.
        if (same != null && same.id == MAIN_DECK && !DeckSettings.decode(same.settings, true).ready && DeckSettings.decode(settings, true).ready) changes += UserChange.PutDeck(same.copy(settings = settings))
    }
    val cards = cards.associateBy { it.word.key }
    for (c in other.cards) {
        val deck = deckIds[c.deck] ?: continue
        val own = cards[c.word.key]
        if (own == null || later(own, c) !== own) changes += UserChange.PutCard(c.copy(deck = own?.deck ?: deck))
    }
    val known = answers.mapTo(HashSet()) { it.word to it.at }
    for (a in file.answers) if (known.add(a.word to a.at)) changes += UserChange.PutAnswer(a)
    return changes
}

private const val FORMAT = "szdict-user-data"

@Serializable private class WordDto(@SerialName("d") val dictionary: String, @SerialName("k") val key: String, @SerialName("t") val traditional: String, @SerialName("s") val simplified: String, @SerialName("r") val reading: String)
@Serializable private class ItemDto(val dictionary: String, val word: WordDto? = null, val sentence: String? = null, val source: String = "", val at: Long)
@Serializable private class ListDto(val id: Long, val name: String, val takes: String, val feedsFlashcards: Boolean, val position: Int, val items: List<ItemDto>)
@Serializable private class MarkDto(val word: WordDto, val known: Boolean, val at: Long)
@Serializable private class PointsDto(val word: WordDto, val points: Int, val lastDay: Int)
@Serializable private class FinishedDto(val text: String, val dictionary: String, val start: Int, val end: Int, val day: Int)
@Serializable private class MemoryDto(val stability: Double, val difficulty: Double, val due: Int, val last: Int, val lastWrong: Boolean = false, val misses: Int = 0)
@Serializable private class CardDto(val word: WordDto, val place: String, val memory: MemoryDto? = null)
@Serializable private class DeckDto(val id: Long, val name: String, val position: Int, val settings: String = "", val cards: List<CardDto>)
@Serializable private class AnswerDto(val dictionary: String, val key: String, val at: Long, val day: Int, val way: String, val grade: Int, val counted: Boolean)
@Serializable private class FileDto(
    val format: String = FORMAT, val version: Int = 1, val exported: Long, val hskLevel: Int = 0, val lists: List<ListDto> = emptyList(), val marks: List<MarkDto> = emptyList(),
    val points: List<PointsDto> = emptyList(), val finished: List<FinishedDto> = emptyList(), val decks: List<DeckDto> = emptyList(), val answers: List<AnswerDto> = emptyList(), val books: List<BookPlace> = emptyList(),
)
