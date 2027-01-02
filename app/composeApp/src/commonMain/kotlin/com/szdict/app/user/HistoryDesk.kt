package com.szdict.app.user

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.core.api.DictMode
import com.szdict.core.user.OpenedWord
import com.szdict.core.user.PastSearch
import com.szdict.core.user.SearchHistory
import com.szdict.core.user.UserChange
import com.szdict.core.user.UserData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The search history in the running app (HIST-001…005): what [SearchHistory] decides, on screen and on the disk. */
class HistoryDesk(private val session: AppSession, private val desk: UserDesk) {
    private val rules = SearchHistory()

    var searches by mutableStateOf<List<PastSearch>>(emptyList())
        private set
    var opened by mutableStateOf<List<OpenedWord>>(emptyList())
        private set

    private val keeps: Boolean get() = desk.loaded && session.settingsLoaded && session.settings.value.keepHistory

    internal fun load(data: UserData) {
        rules.load(data.searches, data.opened)
        show()
    }

    /** The user typed, pasted, wrote or deleted in the search field. */
    fun edited(text: String, composingFrom: Int?) = rules.edited(text, composingFrom)

    fun settled(mode: DictMode, text: String) { if (keeps) apply(rules.settled(mode, text, desk.clock())) }

    fun finished(mode: DictMode, text: String) { if (keeps) apply(rules.finished(mode, text, desk.clock())) }

    /** HIST-005: the page of [entry] was opened. */
    fun wordOpened(mode: DictMode, entry: Int) {
        if (!keeps) return
        session.scope.launch {
            val word = try { desk.words(mode, listOf(entry)).firstOrNull() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (word != null && keeps) apply(rules.open(word, desk.clock()))
        }
    }

    fun remove(search: PastSearch) = apply(rules.remove(search))
    fun remove(word: OpenedWord) = apply(rules.remove(word))
    fun clear() = apply(rules.clear())

    private fun apply(changes: List<UserChange>) {
        if (changes.isEmpty()) return
        desk.change(changes)
        show()
    }

    private fun show() {
        searches = rules.searches
        opened = rules.opened
    }
}
