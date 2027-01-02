@file:OptIn(ExperimentalWasmJsInterop::class)

package com.szdict.app.platform

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import com.szdict.app.AppSession
import com.szdict.app.Destination
import com.szdict.app.DetailRoute
import com.szdict.app.WordsPage
import com.szdict.app.isList
import com.szdict.app.feature.hsk.HskStates
import com.szdict.app.feature.search.SearchStateHolder
import com.szdict.app.integration.IncomingAction
import com.szdict.app.integration.IncomingIntents
import com.szdict.app.integration.IncomingRouter
import com.szdict.core.api.DictMode
import com.szdict.core.api.Route
import com.szdict.core.api.Routes
import com.szdict.core.api.Script
import kotlinx.browser.window
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.js.ExperimentalWasmJsInterop

// Browsers limit how often the history may be written (Safari: 100 times in 30 s) and throw beyond it.
private fun jsPush(index: Int, url: String): Unit = js("{ try { history.pushState({ idx: index }, '', url); } catch (e) {} }")
private fun jsReplace(index: Int, url: String): Unit = js("{ try { history.replaceState({ idx: index }, '', url); } catch (e) {} }")
private fun jsStateIndex(): Int = js("(history.state && typeof history.state.idx === 'number') ? history.state.idx : -1")
private fun jsLocation(): String = js("location.pathname + location.search")
private fun jsBack(): Unit = js("{ history.back(); }")
private fun jsGo(delta: Int): Unit = js("{ history.go(delta); }")

/**
 * Routes on Web (GLB-110…112): the address bar and the browser history mirror the destination, the
 * query and the detail stack. The URL the page was opened with is applied through the shared
 * route table; afterwards switching destination and pushing a route add history entries, anything
 * else (query edits, the chosen side, the HSK level in view, a mode change) replaces the current
 * one — and so does selecting another entry in the list while one is shown: the detail has one
 * history entry however many cards were looked at, plus one per step taken inside it — and
 * browser back / forward restore the screen of the entry they land on — popping the
 * detail stack in place when that is all that differs, so the screens underneath keep their
 * state, and pushing the routes of a forward entry back onto what is still there, so going
 * forward to a word opened from another word brings back both.
 */
class WebHistory(private val session: AppSession) {
    /** What a history entry showed: enough to tell a pop from a different screen. */
    private data class Shape(val destination: Destination, val routeKeys: List<Long>)
    private data class State(val shape: Shape, val url: String?)

    /** What a detail route is, without its key: enough to push it again. */
    private sealed interface Spec {
        data class Entry(val entryId: Int, val mode: DictMode, val generation: Long) : Spec
        data class English(val headword: String, val mode: DictMode) : Spec
        data class Lesson(val lessonId: String, val slug: String, val mode: DictMode) : Spec
        data class Hsk(val mode: DictMode) : Spec
        data class Radicals(val mode: DictMode) : Spec
        data class History(val mode: DictMode) : Spec
        data class RadicalCharacters(val number: Int, val mode: DictMode, val found: String?) : Spec
        data object Settings : Spec
        data object Privacy : Spec
        data object Attribution : Spec
        data object Library : Spec
        data class Book(val file: String) : Spec
        data class BookDetails(val file: String?) : Spec
        data class BookWords(val file: String, val page: WordsPage) : Spec
    }

    private val shapes = HashMap<Int, Shape>()
    private val stacks = HashMap<Int, List<Spec>>()
    private var index = 0
    /** The next state change comes from the browser (back / forward), not from the app. */
    private var fromBrowser = false
    /** The URL to write once the browser has gone back to the entry a new selection replaces. */
    private var landing: String? = null
    /** Word URLs of the entries on the stack, by mode, entry and script (GLB-110). */
    private val wordUrls = mutableStateMapOf<String, String>()
    private val resolving = HashSet<String>()

    fun start() {
        index = jsStateIndex().coerceAtLeast(0)
        val opened = Routes.parse(jsLocation(), voiceAvailable = false)
        session.scope.launch {
            snapshotFlow { session.settingsLoaded }.first { it }
            if (opened != Route.Home(null)) IncomingRouter.dispatch(session, IncomingAction.Open(opened))
            fromBrowser = true   // the first state belongs to the entry the page was opened on
            snapshotFlow { state() }.collect(::onState)
        }
        window.addEventListener("popstate", { onPop() })
    }

    private fun state(): State = State(Shape(session.destination, session.routes.map { it.key }), url())

    /** The canonical URL of what is on screen, or null while an entry's word URL is being looked up. */
    private fun url(): String? = when (val top = session.routes.lastOrNull()) {
        is DetailRoute.Entry -> {
            val script = session.settings.value.script(top.mode)
            val id = "${top.mode.routeSegment}:${top.entryId}:$script"
            val url = wordUrls[id]
            if (url == null) resolve(id, top, script)
            url
        }
        is DetailRoute.English -> Routes.build(Route.EnglishWord(top.headword))
        is DetailRoute.Lesson -> Routes.build(Route.Lesson(top.lessonId, top.slug, top.mode))
        is DetailRoute.Hsk -> Routes.build(Route.Hsk(top.mode, HskStates.of(session).level))
        is DetailRoute.History -> Routes.build(Route.History(top.mode))
        is DetailRoute.Radicals -> Routes.build(Route.Radicals(top.mode))
        is DetailRoute.RadicalCharacters -> Routes.build(Route.Radicals(top.mode, top.number))
        is DetailRoute.Privacy -> Routes.build(Route.Privacy)
        is DetailRoute.SettingsRoute, is DetailRoute.Attribution -> Routes.build(Route.Settings)
        // The books are on this device only: their address is the page they belong to.
        is DetailRoute.Library, is DetailRoute.Book, is DetailRoute.BookDetails, is DetailRoute.BookWords -> Routes.build(Route.Reading)
        // Never open on the web (VOICE-100, USER-005).
        is DetailRoute.Pronunciation, is DetailRoute.Saved, is DetailRoute.SavedListPage, is DetailRoute.Cards, is DetailRoute.CardSettings, is DetailRoute.DeckWords -> Routes.build(Route.Home(null))
        null -> when (session.destination) {
            Destination.SEARCH -> {
                val holder = SearchStateHolder.of(session)
                // A linked query that Search has not taken yet: the address keeps naming it.
                if (IncomingIntents.pendingRoute.value is Route.Search) return null
                val mode = holder.linkMode ?: session.mode
                val query = holder.query
                // GLB-112: passages never go into the URL.
                val passage = query.length > MAX_QUERY || '\n' in query || holder.displayed?.result?.chinese?.isSentence == true
                if (query.isBlank() || passage) Routes.build(Route.Home(mode))
                else Routes.build(Route.Search(mode, query.trim()))
            }
            Destination.READING -> Routes.build(Route.Reading)
            Destination.OCR -> Routes.build(Route.Ocr)
            Destination.VOICE, Destination.CARDS -> Routes.build(Route.Home(null))
            Destination.SETTINGS -> Routes.build(Route.Settings)
        }
    }

    private fun resolve(id: String, route: DetailRoute.Entry, script: Script) {
        if (!resolving.add(id)) return
        session.scope.launch {
            val url = runCatching {
                session.dictionary(route.mode).entryCards(listOf(route.entryId), script).firstOrNull()?.let { card ->
                    Routes.build(Routes.word(route.mode, script, card.simplified, card.traditional, card.reading.canonical))
                }
            }.getOrNull()
            resolving.remove(id)
            if (url != null) wordUrls[id] = url
        }
    }

    private fun onState(state: State) {
        val url = state.url ?: return
        val shown = shapes[index]
        if (landing != null) {
            // Still on the way back to the entry being replaced: it takes the latest state when it lands.
            landing = url
            shapes[index] = state.shape
            stacks[index] = specs()
            return
        }
        when {
            fromBrowser || shown == null || shown == state.shape -> jsReplace(index, url)
            // Another entry selected in the list: it takes the place of the detail's history entries.
            replacesSelection(shown, state.shape) -> {
                var base = index
                val kept = shared(shown, state.shape)
                while (base > 0 && shapes[base - 1]?.let { it.destination == shown.destination && it.routeKeys.size > kept && shared(it, shown) >= kept } == true) base--
                if (base == index) jsReplace(index, url)
                else {
                    val steps = base - index
                    index = base
                    landing = url
                    shapes[index] = state.shape
                    stacks[index] = specs()
                    jsGo(steps)
                    return
                }
            }
            // A pop within one destination can match the previous history entry. Reselecting a
            // different destination can restore the same route keys but is a new visit in history.
            shown.destination == state.shape.destination && shapes[index - 1] == state.shape -> {
                index--
                jsBack()
                return
            }
            else -> jsPush(++index, url)
        }
        fromBrowser = false
        shapes[index] = state.shape
        stacks[index] = specs()
    }

    /** How many routes two stacks have in common from the bottom. */
    private fun shared(a: Shape, b: Shape): Int = a.routeKeys.zip(b.routeKeys).takeWhile { (x, y) -> x == y }.size

    /** The stack was replaced from its first route on, or from the one over the list it was chosen in, rather than grown or popped. */
    private fun replacesSelection(shown: Shape, next: Shape): Boolean =
        shown.destination == next.destination && shared(shown, next).let { it < shown.routeKeys.size && it < next.routeKeys.size }

    private fun specs(): List<Spec> = session.routes.mapNotNull { route ->
        when (route) {
            is DetailRoute.Entry -> Spec.Entry(route.entryId, route.mode, route.generation)
            is DetailRoute.English -> Spec.English(route.headword, route.mode)
            is DetailRoute.Lesson -> Spec.Lesson(route.lessonId, route.slug, route.mode)
            is DetailRoute.Hsk -> Spec.Hsk(route.mode)
            is DetailRoute.History -> Spec.History(route.mode)
            is DetailRoute.Radicals -> Spec.Radicals(route.mode)
            is DetailRoute.RadicalCharacters -> Spec.RadicalCharacters(route.number, route.mode, route.found)
            is DetailRoute.SettingsRoute -> Spec.Settings
            is DetailRoute.Privacy -> Spec.Privacy
            is DetailRoute.Attribution -> Spec.Attribution
            is DetailRoute.Library -> Spec.Library
            is DetailRoute.Book -> Spec.Book(route.file)
            is DetailRoute.BookDetails -> Spec.BookDetails(route.file)
            is DetailRoute.BookWords -> Spec.BookWords(route.file, route.page)
            is DetailRoute.Pronunciation, is DetailRoute.Saved, is DetailRoute.SavedListPage, is DetailRoute.Cards, is DetailRoute.CardSettings, is DetailRoute.DeckWords -> null   // never open on the web
        }
    }

    /**
     * Forward (or a jump) to an entry whose stack is known: what the current stack shares with it
     * stays, the rest is popped and the missing routes are pushed again. False when the entry
     * cannot be rebuilt (its entries belong to another data generation) and the URL decides.
     */
    private fun rebuild(shape: Shape, target: List<Spec>): Boolean {
        if (target.any { it is Spec.Entry && it.generation != session.dataGeneration.toLong() }) return false
        if (session.destination != shape.destination) session.selectDestination(shape.destination)
        val current = specs()
        var shared = 0
        while (shared < current.size && shared < target.size && current[shared] == target[shared]) shared++
        while (session.routes.size > shared) session.popRoute(session.routes.last().key)
        for (spec in target.drop(shared)) {
            // What lies right over a list, or at the bottom, is a selection; the ones over it were opened from inside it.
            val nested = session.routes.lastOrNull()?.isList == false
            when (spec) {
                is Spec.Hsk -> session.openHsk(spec.mode)
                is Spec.History -> session.openHistory(spec.mode)
                is Spec.Radicals -> session.openRadicals(spec.mode)
                is Spec.RadicalCharacters -> session.openRadical(spec.number, spec.found, spec.mode)
                is Spec.Entry -> session.openEntry(spec.entryId, spec.mode, nested = nested)
                is Spec.English -> session.openEnglish(spec.headword, nested = nested, mode = spec.mode)
                is Spec.Lesson -> session.openLesson(spec.lessonId, spec.slug, nested = nested, mode = spec.mode)
                Spec.Settings -> session.openSettings()
                Spec.Privacy -> session.openPrivacy()
                Spec.Attribution -> session.openAttribution()
                Spec.Library -> session.openLibrary()
                is Spec.Book -> session.openBook(spec.file)
                is Spec.BookWords -> session.pushBookWords(spec.file, spec.page)
                is Spec.BookDetails -> spec.file?.let(session::openBookDetails)
            }
        }
        return true
    }

    private fun onPop() {
        val target = jsStateIndex().coerceAtLeast(0)
        landing?.let { url ->
            // The app's own step back to the entry a new selection replaces.
            landing = null
            index = target
            jsReplace(index, url)
            return
        }
        index = target
        val shape = shapes[target]
        val current = Shape(session.destination, session.routes.map { it.key })
        if (shape == current) return
        fromBrowser = true
        if (shape != null && shape.destination == current.destination && current.routeKeys.take(shape.routeKeys.size) == shape.routeKeys) {
            // Back within the detail stack: pop to that depth, keeping what is underneath (PROD-056).
            while (session.routes.size > shape.routeKeys.size) session.popRoute(session.routes.last().key)
        } else if (shape != null && shape.routeKeys.isNotEmpty() && stacks[target]?.let { rebuild(shape, it) } == true) {
            // rebuilt in place
        } else {
            IncomingRouter.dispatch(session, IncomingAction.Open(Routes.parse(jsLocation(), voiceAvailable = false)))
        }
        // Nothing changed after all (the URL names what is already shown): the next change is the app's.
        if (Shape(session.destination, session.routes.map { it.key }) == current) fromBrowser = false
    }

    private companion object {
        const val MAX_QUERY = 60
    }
}
