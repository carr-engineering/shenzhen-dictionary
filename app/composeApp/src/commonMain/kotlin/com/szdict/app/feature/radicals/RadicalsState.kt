package com.szdict.app.feature.radicals

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.ui.kit.RailStop
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Radical
import com.szdict.core.api.RadicalCharacter
import com.szdict.core.api.Script
import kotlinx.coroutines.CancellationException

/** A row of the radicals or of one radical's characters: a heading, or what is listed under it. */
internal sealed interface RadicalRow<out T> {
    data class Heading(val label: String, val count: Int) : RadicalRow<Nothing>
    data class Item<T>(val item: T) : RadicalRow<T>
}

/** Rows with the stops of the rail beside them. */
internal class RadicalRows<T>(val rows: List<RadicalRow<T>>, val stops: List<RailStop>)

/** [items] in runs of the same label, each under its heading. [before]: how many rows of the list come first. */
internal fun <T> radicalRows(items: List<T>, before: Int = 0, label: (T) -> String): RadicalRows<T> {
    val rows = ArrayList<RadicalRow<T>>()
    val stops = ArrayList<RailStop>()
    for ((name, run) in items.groupBy(label)) {
        stops += RailStop(name, before + rows.size)
        rows += RadicalRow.Heading(name, run.size)
        run.mapTo(rows) { RadicalRow.Item(it) }
    }
    return RadicalRows(rows, stops)
}

/** The letter a radical is listed under (RAD-002); `#` for one without a reading. */
internal fun Radical.letter(): String =
    reading.syllables.firstOrNull()?.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' }?.toString() ?: "#"

/** From A to Z by reading, then tone; those without a reading last. */
internal val ByLetter: Comparator<Radical> = compareBy(
    { it.letter() == "#" }, { it.reading.syllables.firstOrNull().orEmpty() }, { it.reading.tones.firstOrNull() ?: 0 }, { it.number },
)
internal val ByStrokes: Comparator<Radical> = compareBy({ it.strokes }, { it.number })

/**
 * The radicals [query] asks for (RAD-004): by a character, which is the radical, a form of it or filed under it ([filed]),
 * or by the beginning of a word of its name or of its reading without the tone.
 */
internal fun matching(radicals: List<Radical>, query: String, filed: Map<String, List<Int>>): List<Radical> {
    val text = query.trim().lowercase()
    if (text.isEmpty()) return radicals
    if (text.any { it.code >= 0x2E80 }) return radicals.filter { r -> filed.values.any { r.number in it } || r.form in text || r.otherForms.any { it in text } }
    val plain = text.filter { it.isLetter() || it == ' ' }.replace('ü', 'v')
    if (plain.isBlank()) return emptyList()
    return radicals.filter { r ->
        r.reading.syllables.any { it.lowercase().replace("u:", "v").replace('ü', 'v').startsWith(plain) } ||
            r.name.startsWith(plain) || r.name.split(' ', '(', ')', '-').any { it.startsWith(plain) }
    }
}

/** Session-scoped state of the radicals and of each radical that was opened (RAD-001, RAD-010): what was read, and where each list stands. */
internal class RadicalsState(private val session: AppSession) {
    data class Identity(val mode: DictMode, val script: Script, val generation: Int)

    /** In groups of stroke counts in place of letters (RAD-002). */
    var byStrokes by mutableStateOf(false)
    var query by mutableStateOf("")
    var grid by mutableStateOf(LazyGridState())
        private set
    private var visit = -1L

    /** A new visit to the page starts with an empty field; coming back to it does not. */
    fun open(routeKey: Long) {
        if (visit == routeKey) return
        visit = routeKey
        if (query.isNotEmpty()) grid.requestScrollToItem(0)
        query = ""
    }

    var radicals by mutableStateOf<List<Radical>?>(null)
        private set
    private var identity by mutableStateOf<Identity?>(null)
    var error by mutableStateOf(false)
        private set
    /** For each character of [query]: the radicals it is filed under. */
    var filed by mutableStateOf<Map<String, List<Int>>>(emptyMap())
        private set

    /** One radical's characters. Their cards are read as they come into view. */
    inner class Page(val number: Int) {
        val grid = LazyGridState()
        var characters by mutableStateOf<List<RadicalCharacter>?>(null)
            private set
        val cards = mutableStateMapOf<Int, EntryCard>()
        private var loaded: Identity? = null
        /** The character it was opened for, until the list stands at it. */
        var pending by mutableStateOf<String?>(null)
        var highlighted by mutableStateOf<String?>(null)

        suspend fun load(wanted: Identity) {
            if (loaded == wanted) return
            val read = guarded { session.dictionary(wanted.mode).radicalCharacters(number, wanted.script) } ?: return
            cards.clear()
            loaded = wanted
            characters = read
        }

        suspend fun read(ids: List<Int>) {
            val wanted = loaded ?: return
            val missing = ids.filter { it !in cards }
            if (missing.isEmpty()) return
            val read = guarded { session.dictionary(wanted.mode).plainCards(missing, wanted.script) } ?: return
            if (loaded == wanted) read.forEach { cards[it.id] = it }
        }
    }

    private val pages = HashMap<Int, Page>()

    /** The pages are closed: what was read and where each list stood goes, and the next visit starts afresh. */
    fun release() {
        pages.clear()
        radicals = null
        identity = null
        filed = emptyMap()
        query = ""
        visit = -1L
        grid = LazyGridState()
    }
    fun page(number: Int): Page = pages.getOrPut(number) { Page(number) }

    suspend fun load(wanted: Identity) {
        if (identity == wanted && radicals != null) return
        radicals = guarded { session.dictionary(wanted.mode).radicals(wanted.script) } ?: return
        identity = wanted
    }

    suspend fun find(wanted: Identity) {
        val text = query
        filed = if (text.none { it.code >= 0x2E80 }) emptyMap() else guarded { session.dictionary(wanted.mode).radicalsOf(text, wanted.script) } ?: emptyMap()
    }

    private suspend fun <T> guarded(read: suspend () -> T): T? = try {
        read().also { error = false }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        error = true
        null
    }

    companion object {
        private var owner: AppSession? = null
        private var state: RadicalsState? = null

        /** Lets go of what the pages hold, once they have been closed for a while. */
        fun release() { state?.release() }

        /** One per session (there is one session per process). */
        fun of(session: AppSession): RadicalsState {
            val current = state
            if (current != null && owner === session) return current
            return RadicalsState(session).also { owner = session; state = it }
        }
    }
}
