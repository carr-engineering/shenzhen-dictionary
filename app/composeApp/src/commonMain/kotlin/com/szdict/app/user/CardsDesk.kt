package com.szdict.app.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.feature.cards.CardRound
import com.szdict.app.feature.search.localEpochDay
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.user.CardAnswer
import com.szdict.core.user.CardPlace
import com.szdict.core.user.Deck
import com.szdict.core.user.DeckSettings
import com.szdict.core.user.Flashcard
import com.szdict.core.user.MAIN_DECK
import com.szdict.core.user.NewWord
import com.szdict.core.user.Round
import com.szdict.core.user.RoundCard
import com.szdict.core.user.SavedList
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserWord
import com.szdict.core.user.WordKey
import com.szdict.core.user.cardsPerDay
import com.szdict.core.user.inReview
import com.szdict.core.user.levelForCards
import com.szdict.core.user.nextWords
import com.szdict.core.user.startedOn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What a deck has for today: [again] cards that come back and [fresh] new words, and what was done. */
class DeckToday(val deck: Deck, val again: List<EntryCard>, val fresh: List<EntryCard>, val round: Round?, val hasCards: Boolean) {
    /** Cards to go: those of the round that was begun, else all that are due. */
    val left: Int get() = round?.queue?.size?.takeIf { round.started || it > 0 } ?: (again.size + fresh.size)
    val begun: Boolean get() = round != null && round.queue.isNotEmpty() && round.started
}

/** The flashcards (CARD-001…): which cards a deck has today, its settings and its round. Marks, lists and points are only read. */
class CardsDesk(private val session: AppSession, private val desk: UserDesk) {
    val decks: List<Deck> get() = desk.data.decks.sortedBy { it.position }
    fun deck(id: Long): Deck? = desk.data.decks.firstOrNull { it.id == id }

    /** A day of the flashcards begins at four in the morning (CARD-023): who learns past midnight is still on the same day. */
    fun day(): Int = localEpochDay(desk.clock() - DAY_BEGINS).toInt()

    /** The deck the page shows. */
    var open by mutableStateOf(MAIN_DECK)

    /** The round on screen, kept while words are opened from it. */
    var round: CardRound? by mutableStateOf(null)
        internal set

    // ---- settings ----

    /** The stored settings of [deck]; [settings] has those that count. */
    fun own(deck: Deck): DeckSettings = DeckSettings.decode(deck.settings, deck.id == MAIN_DECK)
    fun settings(deck: Deck): DeckSettings = own(deck).let { own -> if (deck.id == MAIN_DECK) own else own.beside(deck(MAIN_DECK)?.let(::own) ?: DeckSettings()) }

    fun set(deck: Long, change: (DeckSettings) -> DeckSettings) {
        val d = deck(deck) ?: return
        val own = own(d)
        desk.change(listOf(UserChange.PutDeck(d.copy(settings = change(own).encode()))))
    }

    /** Changes how the cards are asked: in the main deck for the decks that follow it. */
    fun setAsking(deck: Long, change: (DeckSettings) -> DeckSettings) = set(if (deck != MAIN_DECK && deck(deck)?.let(::own)?.asMain == true) MAIN_DECK else deck, change)

    // ---- decks ----

    fun create(name: String): Deck = Deck(desk.newId(), name.trim(), (decks.maxOfOrNull { it.position } ?: 0) + 1).also {
        desk.change(listOf(UserChange.PutDeck(it)))
        open = it.id
    }

    fun rename(deck: Deck, name: String) = desk.change(listOf(UserChange.PutDeck(deck.copy(name = name.trim()))))

    /** The deck and its cards; the answers stay. The result brings both back. */
    fun delete(deck: Deck): () -> Unit {
        val cards = desk.data.cards.filter { it.deck == deck.id }
        desk.change(listOf(UserChange.DropDeck(deck.id)))
        if (open == deck.id) open = MAIN_DECK
        return { desk.change(listOf<UserChange>(UserChange.PutDeck(deck)) + cards.map { UserChange.PutCard(it) }) }
    }

    // ---- sources ----

    /** Lists that can feed a deck: those with words. */
    val lists: List<SavedList> get() = desk.data.lists.filter { it.takes(false) }.sortedBy { it.position }

    /** A list feeds one deck or none (CARD-002). */
    fun feeds(list: SavedList): Deck? = decks.firstOrNull { it.id != MAIN_DECK && list.id in own(it).lists } ?: deck(MAIN_DECK).takeIf { list.feedsFlashcards }
    fun listsOf(deck: Deck): List<SavedList> = lists.filter { feeds(it)?.id == deck.id }

    fun feed(list: SavedList, deck: Long?) {
        val changes = ArrayList<UserChange>()
        if (list.feedsFlashcards != (deck == MAIN_DECK)) changes += UserChange.PutList(list.copy(feedsFlashcards = deck == MAIN_DECK))
        for (d in decks) if (d.id != MAIN_DECK) {
            val own = own(d)
            val now = if (d.id == deck) (own.lists + list.id).distinct() else own.lists - list.id
            if (now != own.lists) changes += UserChange.PutDeck(d.copy(settings = own.copy(lists = now).encode()))
        }
        desk.change(changes)
    }

    /** The words in the lists that feed [deck], the newest first. */
    private fun fedWords(deck: Deck, mode: DictMode): List<UserWord> {
        val lists = listsOf(deck).mapTo(HashSet()) { it.id }
        return desk.data.items.filter { it.list in lists && it.mode == mode && it.word != null }.sortedByDescending { it.at }.mapNotNull { it.word }.distinctBy { it.key }
    }
    fun fed(deck: Deck): Set<WordKey> = DictMode.entries.flatMapTo(HashSet()) { m -> fedWords(deck, m).map { it.key } }

    /** Where a new card of [words] belongs: with the list it is from, or on its own. */
    internal fun placeOf(words: List<UserWord>, deck: Deck): CardPlace = fed(deck).let { fed -> if (words.any { it.key in fed }) CardPlace.FROM_LIST else CardPlace.IN_REVIEW }

    // ---- answers ----

    private var kept: List<CardAnswer>? by mutableStateOf(null)
    /** Every answer there is, read once; null until then. */
    suspend fun answers(): List<CardAnswer> = kept ?: desk.answers().let { read -> kept ?: read.also { kept = it } }
    val answered: List<CardAnswer>? get() = kept
    internal fun noted(changes: List<UserChange>) {
        if (changes.any { it is UserChange.MoveAnswers || it is UserChange.ClearAll }) { kept = null; return }
        val before = kept ?: return
        val gone = changes.filterIsInstance<UserChange.DropAnswer>().mapTo(HashSet()) { it.word to it.at }
        kept = (if (gone.isEmpty()) before else before.filter { (it.word to it.at) !in gone }) + changes.filterIsInstance<UserChange.PutAnswer>().map { it.answer }
    }
    /** Words moved to new keys, were imported or deleted: read them again. */
    internal fun forget() { kept = null }

    // ---- today ----

    private class Sources(val dictionary: Long, val hsk: Map<Int, List<NewWord>>, val common: List<NewWord>)
    private val sources = HashMap<DictMode, Sources>()

    private suspend fun sources(mode: DictMode, from: Int, common: Boolean): Sources {
        val dictionary = session.dictionary(mode)
        val before = sources[mode]?.takeIf { it.dictionary == dictionary.generation }
        val hsk = HashMap(before?.hsk.orEmpty())
        for (level in from..TOP) if (level !in hsk) hsk[level] = dictionary.hskByUse(level)
        return Sources(dictionary.generation, hsk, before?.common?.ifEmpty { null } ?: if (common) dictionary.commonWords() else emptyList()).also { sources[mode] = it }
    }

    /** What [deck] has for today. New words are only looked for when there is no round that goes on. */
    suspend fun today(deck: Deck, mode: DictMode = session.mode): DeckToday {
        val day = day()
        val settings = settings(deck)
        val fed = fed(deck)
        val data = desk.data
        val round = Round.decode(deck.round)?.takeIf { it.day == day && it.mode == mode.datasetName }
        val own = data.cards.filter { it.deck == deck.id && it.word.mode == mode }
        val hasCards = own.any { it.memory != null }
        if (round != null && round.queue.isNotEmpty()) return DeckToday(deck, emptyList(), emptyList(), round, hasCards)

        val mine = own.mapTo(HashSet()) { it.word.key }
        val answers = answers().filter { it.word in mine }
        val done = cardsPerDay(answers)[day] ?: 0
        val room = if (settings.most > 0) (settings.most - done).coerceAtLeast(0) else Int.MAX_VALUE
        val due = data.inReview(deck.id, fed).filter { it.word.mode == mode && it.memory!!.due <= day }.sortedBy { it.memory!!.due }
        val again = cards(mode, due.mapNotNull { desk.entryOf(it.word) }).take(room)
        val wanted = minOf(settings.fresh - startedOn(day, answers), room - again.size)
        val fresh = if (wanted > 0) newWords(deck, settings, mode, wanted) else emptyList()
        return DeckToday(deck, again, fresh, round, hasCards)
    }

    private suspend fun newWords(deck: Deck, settings: DeckSettings, mode: DictMode, wanted: Int): List<EntryCard> {
        val knowledge = desk.knowledge(mode)
        val level = session.settings.value.hskLevel
        val common = settings.commonOn(level)
        val from = (level + 1).coerceAtMost(TOP)
        val s = if (settings.hsk || common) sources(mode, from, common) else null
        // A word is in the deck that started it, and nowhere else.
        val taken = desk.data.cards.filter { it.memory != null || it.place != CardPlace.IN_REVIEW }.mapNotNullTo(HashSet()) { if (it.word.mode == mode) desk.entryOf(it.word) else null }
        val lists = fedWords(deck, mode).mapNotNull(desk::entryOf)
        val chosen = lists.toSet()
        // A few more than wanted: some fall out when their cards are seen.
        val ids = nextWords(
            wanted * 3 + 10, lists, if (settings.hsk) (from..TOP).flatMap { s?.hsk?.get(it).orEmpty() } else emptyList(), if (common) s?.common.orEmpty() else emptyList(),
            taken = { it in taken }, markedKnown = { knowledge.mark(it) == true }, order = settings.order,
        ) { knowledge.knows(it.entry, levelForCards(it.level)) }
        return cards(mode, ids).filter { card ->
            card.memberIds.none { it in taken } && card.definitions.isNotEmpty() && !card.noReading &&
                (card.memberIds.any { it in chosen } || card.definitionTags.firstOrNull().orEmpty().none { it.key in NOT_OFFERED })
        }.take(wanted)
    }

    /** The cards of [entries] in their order, each once: a card may stand for several of them. */
    private suspend fun cards(mode: DictMode, entries: List<Int>): List<EntryCard> {
        if (entries.isEmpty()) return emptyList()
        val at = HashMap<Int, EntryCard>()
        for (part in entries.distinct().chunked(200)) for (card in session.dictionary(mode).entryCards(part, session.settings.value.script(mode))) for (id in card.memberIds + card.id) at[id] = card
        return entries.mapNotNull(at::get).distinctBy { it.id }
    }

    /** Opens the round of [deck], the one that was begun or a new one; [practice]: the cards of today once more. */
    fun start(deck: Deck, practice: Boolean = false, opened: () -> Unit) {
        if (starting || !desk.loaded) return
        starting = true
        session.scope.launch {
            try {
                val mode = session.mode
                val today = today(deck, mode)
                val limit = settings(deck).round.takeIf { it > 0 } ?: Int.MAX_VALUE
                val round: Round
                val cards: Map<String, EntryCard>
                if (today.round != null && today.round.queue.isNotEmpty() && !practice) {
                    round = today.round
                    cards = cardsOf(round.queue.map { it.key } + round.done.map { it.key }, mode)
                } else if (practice) {
                    val mine = desk.data.cards.filter { it.deck == deck.id && it.place != CardPlace.REMOVED }.mapTo(HashSet()) { it.word.key }
                    val keys = answers().filter { it.day == day() && it.word.mode == mode && it.word in mine }.map { it.word.key }.distinct()
                        // Nothing today: the ones seen last.
                        .ifEmpty { desk.data.cards.filter { it.deck == deck.id && it.word.mode == mode && it.memory != null && it.place != CardPlace.REMOVED }.sortedByDescending { it.memory!!.last }.take(20).map { it.word.key.key } }
                    cards = cardsOf(keys, mode)
                    val one = keys.filter { it in cards }.distinctBy { cards.getValue(it).id }.shuffled()
                    round = Round.of(mode, day(), one, emptyList())
                } else {
                    val again = today.again.take(limit)
                    val fresh = today.fresh.take(limit - again.size)
                    cards = (again + fresh).associateBy { it.naturalKey }
                    round = Round.of(mode, day(), again.map { it.naturalKey }, fresh.map { it.naturalKey }, settings(deck).among)
                }
                // Cards the dictionary lost, or that were taken out since.
                val out = desk.data.cards.filter { it.place == CardPlace.REMOVED }.mapTo(HashSet()) { it.word.key.key }
                val queue = round.queue.filter { it.key in cards && it.key !in out }
                if (queue.isEmpty()) { if (round.queue.isNotEmpty()) keep(deck.id, round.copy(queue = queue)); return@launch }
                this@CardsDesk.round = CardRound(session, this@CardsDesk, deck.id, mode, round.copy(queue = queue), cards, practice)
                if (!practice) keep(deck.id, round.copy(queue = queue))
                opened()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.showNotice("The flashcards could not be opened")
            } finally {
                starting = false
            }
        }
    }
    var starting by mutableStateOf(false)
        private set

    /** The cards behind the keys of a round. New words are in no other data yet, so the dictionary is asked by key. */
    private suspend fun cardsOf(keys: List<String>, mode: DictMode): Map<String, EntryCard> {
        val dictionary = session.dictionary(mode)
        val ids = keys.distinct().mapNotNull { key -> dictionary.idForKey(key)?.let { key to it } }.toMap()
        val at = cards(mode, ids.values.toList()).flatMap { c -> (c.memberIds + c.id).map { it to c } }.toMap()
        return ids.mapNotNull { (key, id) -> at[id]?.let { key to it } }.toMap()
    }

    private fun keep(deck: Long, round: Round) { deck(deck)?.let { desk.change(listOf(UserChange.PutDeck(it.copy(round = round.encode())))) } }

    // ---- taking cards out ----

    /** CARD-005: the words leave the flashcards and keep their memory; the result brings them back as they were. */
    fun remove(cards: List<Flashcard>): () -> Unit {
        desk.change(cards.map { UserChange.PutCard(it.copy(place = CardPlace.REMOVED)) })
        return { desk.change(cards.map { UserChange.PutCard(it) }) }
    }

    /** Back into the review, for the user says so: also when no list has the word. */
    fun bringBack(cards: List<Flashcard>) = desk.change(cards.map { UserChange.PutCard(it.copy(place = CardPlace.IN_REVIEW, memory = it.memory?.copy(misses = 0))) })

    private companion object {
        const val DAY_BEGINS = 4 * 3_600_000L
        const val TOP = 7
        /** Labels of words nobody is taught unasked. */
        val NOT_OFFERED = setOf("vulgar", "derogatory")
    }
}
