package com.szdict.app.feature.hsk

import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.core.api.DictMode
import com.szdict.core.api.GrammarPoint
import com.szdict.core.api.Script
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Session-scoped HSK state: the chosen level and list (HSK-011, HSK-016), one cached list and scroll position for each
 * (HSK-061, HSK-070), and latest-only loading (HSK-062). It lives as long as the session, so leaving and
 * returning to the page — or a configuration change — rebuilds nothing.
 * Nothing here is persisted across launches (HSK-071, SET-014).
 */
class HskState internal constructor(private val session: AppSession) {
    var section by mutableStateOf(HskSection.WORDS)

    /** 1–7 (HSK 7–9), or [BEYOND_HSK]. */
    var level by mutableStateOf(1)

    /** The levels with their counts; null until they are read. */
    var levels by mutableStateOf<List<HskLevelCount>?>(null)
        private set

    /** How many lessons belong to no level; null until known, or without the grammar pack. */
    var beyond by mutableStateOf<Int?>(null)
        private set

    class Slot internal constructor() {
        var model by mutableStateOf<HskGridModel?>(null)
            internal set
        var loading by mutableStateOf(false)
            internal set
        var error by mutableStateOf<String?>(null)
            internal set
        val grid = LazyStaggeredGridState()
        /** Cards whose "words within" footer (ENT-073) or list of lessons (HSK-101) is open, by grid key. */
        val insideExpanded = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
        /** An item to bring to the top once the grid has it. */
        internal var pendingKey by mutableStateOf<String?>(null)
        internal var wanted: HskIdentity? = null
        internal var job: Job? = null
    }

    private val slots = HashMap<Pair<HskSection, Int>, Slot>()
    private var counted: Pair<DictMode, Int>? = null

    fun slot(section: HskSection = this.section, level: Int = this.level): Slot =
        slots.getOrPut((if (level == BEYOND_HSK) HskSection.GRAMMAR else section) to level) { Slot() }

    /** Opens the page for a route (`/{mode}/hsk[/{level}]`, GLB-110); without a level it stays at the one chosen last. */
    fun openRoute(mode: DictMode, level: Int?) {
        session.openHsk(mode)
        if (level == null) return
        this.level = level
        section = HskSection.WORDS
    }

    /** The list that lesson [lessonId] is in (GLB-110): the grammar of its level, or the lessons outside HSK. */
    fun openLessons(mode: DictMode, lessonId: String) {
        session.openHsk(mode)
        section = HskSection.GRAMMAR
        session.scope.launch {
            val points = runCatching { session.dictionary(mode).grammarPoints() }.getOrNull() ?: return@launch
            val point = points.firstOrNull { p -> p.lessons.any { it.id == lessonId } }
            level = point?.level ?: BEYOND_HSK
            slot().pendingKey = if (point != null) HskGridItem.Point.keyOf(point.id) else HskGridItem.Lesson.keyOf(lessonId)
        }
    }

    /** Shows [point] among the grammar of its level (HSK-102); [beside]: in the list the lesson stands beside. */
    fun showGrammarPoint(point: GrammarPoint, mode: DictMode, beside: Boolean) {
        val stays = beside && session.routes.getOrNull(session.selectionBase() - 1) is DetailRoute.Hsk
        if (!stays) session.openHsk(mode)
        level = point.level
        section = HskSection.GRAMMAR
        slot().pendingKey = HskGridItem.Point.keyOf(point.id)
    }

    /** Reads how much there is of everything: the words and characters first, the page can be used with these. */
    suspend fun count(mode: DictMode, generation: Int) {
        if (counted == mode to generation && levels != null && beyond != null) return
        counted = mode to generation
        val dictionary = session.dictionary(mode)
        try {
            val known = hskLevelCounts(dictionary.hskLevels())
            levels = known
            if (known.none { it.level == level } && level != BEYOND_HSK) known.firstOrNull()?.let { level = it.level }
            levels = withGrammar(known, dictionary.grammarPoints())
            beyond = dictionary.grammarBeyondHsk().size
        } catch (e: CancellationException) {
            counted = null
            throw e
        } catch (e: Exception) {
            counted = null   // without the grammar pack there are no numbers for it; its list says what is wrong
        }
    }

    /** Starts (or keeps) the load for this identity; a newer identity supersedes an in-flight one. */
    fun ensure(section: HskSection, level: Int, mode: DictMode, script: Script) {
        val slot = slot(section, level)
        val identity = HskIdentity(mode, script, section, level, session.dataGeneration)
        if (slot.wanted == identity && (slot.job?.isActive == true || slot.model?.identity == identity)) return
        slot.job?.cancel()
        slot.wanted = identity
        slot.loading = true
        slot.error = null
        slot.job = session.scope.launch {
            try {
                val items = items(identity)
                if (slot.wanted == identity) slot.model = buildHskGrid(identity, items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (slot.wanted == identity) slot.error = e.message ?: e.toString()
            } finally {
                if (slot.wanted == identity) slot.loading = false
            }
        }
    }

    private suspend fun items(identity: HskIdentity): List<HskGridItem> {
        val dictionary = session.dictionary(identity.mode)
        val range = identity.level..identity.level
        return when {
            identity.level == BEYOND_HSK -> dictionary.grammarBeyondHsk().map { HskGridItem.Lesson(it) }
            identity.section == HskSection.WORDS -> hskWordItems(dictionary.hsk(range, identity.script))
            identity.section == HskSection.CHARACTERS -> hskCharItems(dictionary.hskChars(range, identity.script))
            else -> grammarItems(dictionary.grammarPoints().filter { it.level == identity.level })
        }
    }
}

/** One [HskState] per session (there is one session per process). */
object HskStates {
    private var owner: AppSession? = null
    private var state: HskState? = null

    fun of(session: AppSession): HskState {
        val current = state
        if (current != null && owner === session) return current
        return HskState(session).also { owner = session; state = it }
    }
}
