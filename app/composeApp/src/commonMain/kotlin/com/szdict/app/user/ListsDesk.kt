package com.szdict.app.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.core.api.DictMode
import com.szdict.core.user.KnownMark
import com.szdict.core.user.ListTakes
import com.szdict.core.user.SENTENCES_LIST
import com.szdict.core.user.SavedItem
import com.szdict.core.user.SavedList
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserWord
import com.szdict.core.user.WORDS_LIST
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The word behind a tick: [entries] are marked, and the card is known when each of [words] is. */
data class Marked(val mode: DictMode, val entries: List<Int>, val words: List<Int>, val level: Int?, val name: String)

/** What a star saves: the entries of a word card, or a [sentence] with where it is from. */
data class Saving(val mode: DictMode, val name: String, val entries: List<Int> = emptyList(), val sentence: String? = null, val source: String = "")

/** The user's marks and lists (KNOW-002, LIST-001…): what a tap on the tick or the star changes. */
class ListsDesk(private val session: AppSession, private val desk: UserDesk) {
    val all: List<SavedList> get() = desk.data.lists

    /** Where the star saves to. */
    fun standard(sentence: Boolean): SavedList? {
        val s = session.settings.value
        val takes = all.filter { it.takes(sentence) }
        return takes.firstOrNull { it.id == if (sentence) s.sentenceList else s.wordList } ?: takes.firstOrNull { it.id == if (sentence) SENTENCES_LIST else WORDS_LIST } ?: takes.firstOrNull()
    }

    fun makeStandard(list: SavedList, sentence: Boolean) = session.updateSettings { if (sentence) it.copy(sentenceList = list.id) else it.copy(wordList = list.id) }

    fun itemsOf(list: Long): List<SavedItem> = desk.data.items.filter { it.list == list }

    /** The ids of the lists any of [entries] is in. */
    fun listsWith(mode: DictMode, entries: Collection<Int>): Set<Long> = index(mode).let { at -> entries.flatMapTo(HashSet()) { at[it].orEmpty() } }

    private var indexed: Pair<List<SavedItem>, Map<DictMode, Map<Int, Set<Long>>>>? = null
    /** Made once for the items there are: a page of cards asks for every card. */
    private fun index(mode: DictMode): Map<Int, Set<Long>> {
        val items = desk.data.items
        val kept = indexed?.takeIf { it.first === items } ?: run {
            val out = DictMode.entries.associateWith { HashMap<Int, HashSet<Long>>() }
            for (i in items) i.word?.let(desk::entryOf)?.let { out.getValue(i.mode).getOrPut(it) { HashSet() } += i.list }
            (items to out).also { if (desk.loaded) indexed = it }
        }
        return kept.second.getValue(mode)
    }
    internal fun forgetIndex() { indexed = null }

    fun hasSentence(text: String): Set<Long> = desk.data.items.filter { it.sentence == text }.mapTo(HashSet()) { it.list }

    fun listsWith(what: Saving): Set<Long> = what.sentence?.let(::hasSentence) ?: listsWith(what.mode, what.entries)

    // ---- what the cards ask for ----

    /** What the sheet with the lists is open for. */
    var choosing by mutableStateOf<Saving?>(null)
    /** The word whose tick was held. */
    var explaining by mutableStateOf<Marked?>(null)

    /** Writes [act] for the words behind [entries], once it is known how they are stored. */
    private fun withWords(mode: DictMode, entries: List<Int>, act: (List<UserWord>) -> Unit) {
        if (!desk.loaded) return
        session.scope.launch {
            val words = try { desk.words(mode, entries) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
            if (words.isEmpty()) return@launch
            indexed = null
            act(words)
        }
    }

    fun toggleKnown(word: Marked) {
        val known = !desk.knowledge(word.mode).verdict(word.words, word.level).known
        withWords(word.mode, word.entries) { words ->
            mark(words, known)
            session.showNotice(if (known) "{0} is marked as known" else "{0} is marked as not known", listOf(word.name))
        }
    }

    fun forgetMark(word: Marked) = withWords(word.mode, word.entries) { mark(it, null) }

    /** The star: into the standard list, and out again when it is in no other; with several lists the user chooses. */
    fun toggleSaved(what: Saving, name: (SavedList) -> String) {
        val within = listsWith(what)
        if (within.size > 1) { choosing = what; return }
        val list = all.firstOrNull { it.id == within.singleOrNull() } ?: standard(what.sentence != null) ?: return
        if (within.isEmpty()) put(what, list.id, true) { session.showNotice("{0} saved in {1}", listOf(short(what.name), name(list)), "Change") { choosing = what } }
        else put(what, list.id, false) { undo -> session.showNotice("{0} removed from {1}", listOf(short(what.name), name(list)), "Undo", onAction = undo) }
    }

    private fun short(text: String) = if (text.length <= 14) text else text.take(12) + "…"

    /** Puts [what] into [list] or takes it out. */
    fun put(what: Saving, list: Long, into: Boolean, done: (undo: () -> Unit) -> Unit = {}) {
        val sentence = what.sentence
        if (sentence != null) {
            if (desk.loaded) done(if (into) addSentence(sentence, what.mode, what.source, list) else remove(itemsOf(list).filter { it.sentence == sentence }))
        } else withWords(what.mode, what.entries) { done(if (into) add(it, list) else remove(it, list)) }
    }

    // ---- changing ----

    /** KNOW-002: the user says whether they know the words; null takes their word back. */
    fun mark(words: List<UserWord>, known: Boolean?) =
        desk.change(words.map { if (known == null) UserChange.DropMark(it.key) else UserChange.PutMark(KnownMark(it, known, desk.clock())) })

    /** Puts the words that are not in [list] yet into it; the answer undoes it. */
    fun add(words: List<UserWord>, list: Long): () -> Unit {
        val there = itemsOf(list).mapNotNullTo(HashSet()) { it.word?.key }
        return put(words.distinctBy { it.key }.filter { it.key !in there }.map { SavedItem(desk.newId(), list, it.mode, it, at = desk.clock()) })
    }

    fun addSentence(text: String, mode: DictMode, source: String, list: Long): () -> Unit =
        if (list in hasSentence(text)) ({}) else put(listOf(SavedItem(desk.newId(), list, mode, sentence = text, source = source, at = desk.clock())))

    private fun put(items: List<SavedItem>): () -> Unit {
        desk.change(items.map { UserChange.PutItem(it) })
        return { desk.change(items.map { UserChange.DropItem(it.id) }) }
    }

    fun remove(items: List<SavedItem>): () -> Unit {
        desk.change(items.map { UserChange.DropItem(it.id) })
        return { desk.change(items.map { UserChange.PutItem(it) }) }
    }

    fun remove(words: List<UserWord>, list: Long): () -> Unit {
        val keys = words.mapTo(HashSet()) { it.key }
        return remove(itemsOf(list).filter { it.word?.key in keys })
    }

    fun create(name: String, takes: ListTakes = ListTakes.BOTH): SavedList =
        SavedList(desk.newId(), name.trim(), takes, feedsFlashcards = true, position = (all.maxOfOrNull { it.position } ?: 0) + 1).also { desk.change(listOf(UserChange.PutList(it))) }

    fun put(list: SavedList) = desk.change(listOf(UserChange.PutList(list)))

    /** LIST-006: the list and what is in it; marks stay. The answer brings both back. */
    fun delete(list: SavedList): () -> Unit {
        val items = itemsOf(list.id)
        desk.change(listOf(UserChange.DropList(list.id)))
        return { desk.change(listOf<UserChange>(UserChange.PutList(list)) + items.map { UserChange.PutItem(it) }) }
    }
}

fun SavedList.takes(sentence: Boolean): Boolean = takes == ListTakes.BOTH || takes == (if (sentence) ListTakes.SENTENCES else ListTakes.WORDS)
/** The two lists everybody has stay. */
val SavedList.isStandard: Boolean get() = id == WORDS_LIST || id == SENTENCES_LIST
