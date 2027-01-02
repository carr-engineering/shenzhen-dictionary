package com.szdict.app.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.platform.SettingsStorage
import com.szdict.core.api.DictMode
import com.szdict.core.api.SettingsKeys
import com.szdict.core.user.Deck
import com.szdict.core.user.Knowledge
import com.szdict.core.user.ListTakes
import com.szdict.core.user.MAIN_DECK
import com.szdict.core.user.SENTENCES_LIST
import com.szdict.core.user.SavedList
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserData
import com.szdict.core.user.UserValues
import com.szdict.core.user.UserWord
import com.szdict.core.user.WORDS_LIST
import com.szdict.core.user.WordKey
import com.szdict.core.user.movedTo
import com.szdict.core.user.with
import com.szdict.core.user.words
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Days since 1970 where the user is. */
fun today(): Int = com.szdict.app.feature.search.localEpochDay().toInt()

/**
 * The user's own data in the running app (USER-001): read once at the start, changed in memory and written at once, in the
 * order of the taps. Screens read [data] and [knowledge]; both are Compose state. Everything here happens on the UI thread.
 */
class UserDesk(private val session: AppSession, internal val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
    private val store = session.env.userStore
    private val writes = Channel<List<UserChange>>(Channel.UNLIMITED)

    /** Whether marks, lists, points and flashcards are offered here: not on the Web, where the browser may delete them. */
    val keepsLearning: Boolean get() = store.keepsLearning

    var data by mutableStateOf(UserData())
        private set
    /** False until what was stored has been read; nothing is changed before. */
    var loaded by mutableStateOf(false)
        private set

    val history = HistoryDesk(session, this)
    val lists = ListsDesk(session, this)
    val reading = ReadingDesk(session, this)
    val cards = CardsDesk(session, this)

    /** The entries of the stored words, by mode and key, and the other way round. */
    private class Found(val ids: HashMap<String, Int>, val words: HashMap<Int, UserWord>)
    private val found = HashMap<DictMode, Found>()
    private val known = mutableStateMapOf<DictMode, Knowledge>()

    init {
        session.scope.launch {
            val read = try { store.load() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(); UserData() }
            data = read
            if (keepsLearning) withStandards()
            history.load(data)
            loaded = true
            launch { session.settings.map { it.hskLevel to it.pointsToKnow }.distinctUntilChanged().collect { rebuild() } }
            if (keepsLearning) for (mode in DictMode.entries) if (data.words().any { it.mode == mode } || mode == session.mode) find(mode)
        }
        session.scope.launch {
            for (changes in writes) try { store.write(changes) } catch (e: CancellationException) { throw e } catch (e: Exception) { failed() }
        }
    }

    private fun failed() = session.showNotice("Your words could not be saved on this device")

    /** The two lists and the deck everybody has. */
    private fun withStandards() {
        val missing = buildList {
            if (data.lists.none { it.id == WORDS_LIST }) add(UserChange.PutList(SavedList(WORDS_LIST, "", ListTakes.WORDS, feedsFlashcards = true, position = 0)))
            if (data.lists.none { it.id == SENTENCES_LIST }) add(UserChange.PutList(SavedList(SENTENCES_LIST, "", ListTakes.SENTENCES, feedsFlashcards = false, position = 1)))
            if (data.decks.none { it.id == MAIN_DECK }) add(UserChange.PutDeck(Deck(MAIN_DECK, "", 0)))
        }
        if (missing.isNotEmpty()) change(missing)
    }

    /** USER-004: where the stored words are in the dictionary there is now; what a correction moved is stored again under its new key. */
    private suspend fun find(mode: DictMode) {
        val words = data.words().filter { it.mode == mode }
        try {
            val dictionary = session.dictionary(mode)
            val ids = dictionary.findWords(words)
            val now = dictionary.userWords(ids.values)
            val moved = HashMap<WordKey, UserWord>()
            for (w in words) ids[w.key.key]?.let(now::get)?.takeIf { it.key != w.key }?.let { moved[w.key] = it }
            lists.forgetIndex()
            found[mode] = Found(HashMap(now.entries.associate { it.value.key.key to it.key }), HashMap(now))
            if (moved.isNotEmpty()) change(data.movedTo(moved)) else rebuild(mode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No dictionary, no cards to mark: the data stays as it is, for the next start.
        }
    }

    /** Finds the words that came with an imported file. */
    internal suspend fun found() { cards.forget(); for (mode in DictMode.entries) if (data.words().any { it.mode == mode }) find(mode) }

    /** The entry a stored word is today, or null when the dictionary has it no longer. */
    fun entryOf(word: UserWord): Int? = found[word.mode]?.ids?.get(word.key.key)

    /** The words behind [entries] as they are stored. */
    internal suspend fun words(mode: DictMode, entries: Collection<Int>): List<UserWord> {
        val words = session.dictionary(mode).userWords(entries)
        remember(mode, words)
        return entries.mapNotNull(words::get)
    }

    private fun remember(mode: DictMode, words: Map<Int, UserWord>) {
        val f = found.getOrPut(mode) { Found(HashMap(), HashMap()) }
        for ((id, word) in words) { f.ids[word.key.key] = id; f.words[id] = word }
    }

    /** What the user knows of the words of [mode] (KNOW-001). */
    fun knowledge(mode: DictMode = session.mode): Knowledge = known[mode] ?: Knowledge(session.settings.value.hskLevel, session.settings.value.pointsToKnow)

    private fun rebuild() = DictMode.entries.forEach(::rebuild)

    private fun rebuild(mode: DictMode) {
        val s = session.settings.value
        known[mode] = Knowledge.from(data, s.hskLevel, s.pointsToKnow, found[mode]?.ids.orEmpty()) { it.mode == mode }
    }

    /** Applies [changes] and has them written. */
    fun change(changes: List<UserChange>) {
        if (changes.isEmpty()) return
        data = data.with(changes)
        cards.noted(changes)
        writes.trySend(changes)
        if (changes.any { it !is UserChange.PutSearch && it !is UserChange.DropSearch && it !is UserChange.PutOpened && it !is UserChange.DropOpened }) rebuild()
    }

    suspend fun answers() = store.answers()

    private var lastId = 0L
    /** Ids by the clock: one that was given is never given again, so undoing a deletion cannot overwrite something new. */
    fun newId(): Long = maxOf(lastId + 1, clock() * 1000).also { lastId = it }

    /** USER-012: everything goes, and the lists and the deck everybody has are there again, empty. */
    fun deleteEverything() {
        change(listOf(UserChange.ClearAll))
        history.load(data)
        cards.forget()
        withStandards()
        session.updateSettings { it.copy(hskLevel = 0, wordList = 0, sentenceList = 0) }
    }

    companion object {
        fun of(session: AppSession): UserDesk = session.desk
    }
}

/**
 * The settings with those about what the user knows kept in the user's database (USER-003), which a backup of the phone
 * holds: [inner] has all the others.
 */
class SettingsWithUserData(private val inner: SettingsStorage, private val own: UserValues) : SettingsStorage {
    override val values: Flow<Map<String, String>> = inner.values.map { it + runCatching { own.values() }.getOrDefault(emptyMap()) }

    override suspend fun update(changes: Map<String, String?>) {
        inner.update(changes - SettingsKeys.withUserData)
        flushOwn(changes)
    }

    override fun flushBlocking(changes: Map<String, String?>) {
        inner.flushBlocking(changes - SettingsKeys.withUserData)
        flushOwn(changes)
    }

    private fun flushOwn(changes: Map<String, String?>) {
        val mine = changes.filterKeys { it in SettingsKeys.withUserData }.mapValues { it.value.orEmpty() }
        if (mine.isNotEmpty()) own.writeValues(mine)
    }
}
