package com.szdict.core.user

import com.szdict.core.api.DictMode

/**
 * Which of the texts that pass through the search field are searches worth keeping (HIST-001…004): there is no button that
 * says so. A text counts when its results were on screen for a second, when one of them is opened, or when Search is
 * pressed. While it grows it stays one search, and the longer text takes the place of the shorter one. What is left
 * after deleting does not count; what is typed then is a new search.
 *
 * Knows neither the screen nor the disk: every call returns what has to be written.
 */
class SearchHistory(private val limit: Int = LIMIT) {
    var searches: List<PastSearch> = emptyList()
        private set
    var opened: List<OpenedWord> = emptyList()
        private set

    /** The search that is still being typed, and what was kept of the same text before it. */
    private class Growing(val search: PastSearch, val before: PastSearch?)

    private var growing: Growing? = null
    private var text = ""
    private var composing: Int? = null
    private var shortened = false
    private var replaces = false

    fun load(searches: List<PastSearch>, opened: List<OpenedWord>) {
        this.searches = searches.sortedByDescending { it.at }
        this.opened = opened.sortedByDescending { it.at }
    }

    /** The user changed the field to [next]. [composingFrom]: where the letters an input method still works on begin, or null. */
    fun edited(next: String, composingFrom: Int? = null) {
        if (next == text) { composing = composingFrom; return }
        val from = composing
        // `xuexi` becomes 学习: the input method put characters in place of its letters, which is the same search.
        val committed = from != null && from <= text.length && next.startsWith(text.take(from)) && next.length > from &&
            text.drop(from).any { it in 'a'..'z' } && next[from].code >= 0x2E80
        if (committed) replaces = true
        shortened = !committed && text.startsWith(next) || next.isBlank()
        text = next
        composing = composingFrom
        if (next.isBlank()) finish()
    }

    /** The results of [shown] have been on screen for a second. */
    fun settled(mode: DictMode, shown: String, now: Long): List<UserChange> = if (shown != text || shortened) emptyList() else keep(mode, shown, now)

    /** A result of [shown] was opened, or Search was pressed: the search is over, and a longer text is another one. */
    fun finished(mode: DictMode, shown: String, now: Long): List<UserChange> = (if (growing?.search?.text == shown.trim()) emptyList() else keep(mode, shown, now)).also { finish() }

    private fun finish() {
        growing = null
        replaces = false
    }

    private fun keep(mode: DictMode, shown: String, now: Long): List<UserChange> {
        val kept = shown.trim()
        if (kept.isEmpty() || kept.length > MAX_LENGTH) return emptyList()
        val grown = growing?.takeIf { it.search.mode == mode && it.search.text != kept && (replaces || kept.startsWith(it.search.text)) }
        if (growing?.search?.let { it.mode == mode && it.text == kept } == true) return emptyList()
        val changes = ArrayList<UserChange>()
        if (grown != null) {
            drop(mode, grown.search.text)
            changes += grown.before?.let { searches = (searches + it).sortedByDescending { s -> s.at }; UserChange.PutSearch(it) } ?: UserChange.DropSearch(mode, grown.search.text)
        }
        val before = searches.firstOrNull { it.mode == mode && it.text == kept }
        val search = PastSearch(mode, kept, now, (before?.times ?: 0) + 1)
        drop(mode, kept)
        searches = listOf(search) + searches
        changes += UserChange.PutSearch(search)
        growing = Growing(search, before)
        replaces = false
        for (old in searches.drop(limit)) changes += UserChange.DropSearch(old.mode, old.text)
        searches = searches.take(limit)
        return changes
    }

    private fun drop(mode: DictMode, text: String) { searches = searches.filterNot { it.mode == mode && it.text == text } }

    fun open(word: UserWord, now: Long): List<UserChange> {
        val before = opened.firstOrNull { it.word.key == word.key }
        val next = OpenedWord(word, now, (before?.times ?: 0) + 1)
        opened = listOf(next) + opened.filterNot { it.word.key == word.key }
        val changes = listOf(UserChange.PutOpened(next)) + opened.drop(limit).map { UserChange.DropOpened(it.word.key) }
        opened = opened.take(limit)
        return changes
    }

    fun remove(search: PastSearch): List<UserChange> {
        drop(search.mode, search.text)
        if (growing?.search?.text == search.text) finish()
        return listOf(UserChange.DropSearch(search.mode, search.text))
    }

    fun remove(word: OpenedWord): List<UserChange> {
        opened = opened.filterNot { it.word.key == word.word.key }
        return listOf(UserChange.DropOpened(word.word.key))
    }

    fun clear(): List<UserChange> {
        searches = emptyList()
        opened = emptyList()
        finish()
        return listOf(UserChange.ClearHistory)
    }

    companion object {
        const val LIMIT = 1000
        const val MAX_LENGTH = 500
        /** How long results have to be on screen for the search to count. */
        const val SETTLE_MS = 1000L
    }
}
