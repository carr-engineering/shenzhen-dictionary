package com.szdict.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.szdict.app.platform.AudioPlayer
import com.szdict.app.platform.Clipboard
import com.szdict.app.platform.LinkOpener
import com.szdict.app.platform.SettingsStorage
import com.szdict.app.platform.Speaker
import com.szdict.app.platform.Translator
import com.szdict.app.feature.books.BookSpeech
import com.szdict.app.feature.books.BookStudy
import com.szdict.app.feature.books.Turns
import com.szdict.app.feature.books.readSentences
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.AudioClipKind
import com.szdict.core.api.AudioPlan
import com.szdict.core.api.BookLook
import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.EntryCard
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.Script
import com.szdict.core.api.Settings
import com.szdict.core.api.SettingsCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Platform capabilities injected at the app layer (ARCH-090). Feature code uses only this. */
class AppEnv(
    /** Opens (or returns the cached) engine for a mode. Throws DictException when unavailable. */
    val openDictionary: suspend (DictMode) -> Dictionary,
    val settingsStorage: SettingsStorage,
    val audio: AudioPlayer,
    val speaker: Speaker,
    val clipboard: Clipboard,
    val translator: Translator,
    val links: LinkOpener,
    /** Platform-specific services looked up by feature modules (recognisers, camera, voice…). */
    val services: Map<String, Any> = emptyMap(),
    val voiceAvailable: Boolean = true,
    /** Settings is a primary destination (Web, where there is room for six) rather than a page opened from Search. */
    val settingsIsDestination: Boolean = false,
    val systemLocaleTag: () -> String = { "en" },
    val appVersion: String = "",
    val appPlatform: AppPlatform = AppPlatform.ANDROID,
    /** Where the user's own data is kept (USER-001). */
    val userStore: com.szdict.core.user.UserStore = com.szdict.core.user.MemoryUserStore(),
) {
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> service(key: String): T? = services[key] as? T
}

enum class AppPlatform(val appLabel: String) {
    ANDROID("Android app"), IOS("iOS app"), WEB("Web app"),
}

enum class Destination { SEARCH, OCR, VOICE, READING, CARDS, SETTINGS }

/** One route of the detail stack (ENT-010, SET-005, ARCH-199). [key] is unique per visit (GLB-051). */
sealed interface DetailRoute {
    val key: Long

    data class Entry(override val key: Long, val entryId: Int, val mode: DictMode, val generation: Long) : DetailRoute
    /** An English headword (ENT-154): one page, the same in both modes. */
    data class English(override val key: Long, val headword: String, val mode: DictMode) : DetailRoute
    /** A grammar lesson (ENT-160). It teaches Mandarin in both modes; its words open in [mode]. [slug] is for the address only. */
    data class Lesson(override val key: Long, val lessonId: String, val slug: String, val mode: DictMode) : DetailRoute
    data class SettingsRoute(override val key: Long) : DetailRoute
    data class Privacy(override val key: Long) : DetailRoute
    data class Attribution(override val key: Long) : DetailRoute
    /** Every book of the user (TXT-124). */
    data class Library(override val key: Long) : DetailRoute
    /** An open book (TXT-130); [file] is its name in the library. */
    data class Book(override val key: Long, val file: String) : DetailRoute
    /** The details of a book: of the one about to be added when [file] is null (TXT-121). */
    data class BookDetails(override val key: Long, val file: String?) : DetailRoute
    /** The words of a book to study (TXT-140): the overview, or on a page of its own the list, in a narrow window, or the export. */
    data class BookWords(override val key: Long, val file: String, val page: WordsPage) : DetailRoute
    /** Pronunciation practice (VOICE-110): the chart, the tones and sentences to say. */
    data class Pronunciation(override val key: Long) : DetailRoute
    /** The HSK lists (HSK-001); which level and which of its lists is kept by the session. */
    data class Hsk(override val key: Long, val mode: DictMode) : DetailRoute
    /** Past searches and opened words (HIST-006). */
    data class History(override val key: Long, val mode: DictMode) : DetailRoute
    /** The user's lists (LIST-004), and one of them (LIST-005). */
    data class Saved(override val key: Long) : DetailRoute
    data class SavedListPage(override val key: Long, val list: Long) : DetailRoute
    /** A round of flashcards (CARD-010), how a deck is asked (CARD-030), and its words (CARD-005). */
    data class Cards(override val key: Long) : DetailRoute
    data class CardSettings(override val key: Long, val deck: Long) : DetailRoute
    data class DeckWords(override val key: Long, val deck: Long) : DetailRoute

    /** The 214 radicals (RAD-001). */
    data class Radicals(override val key: Long, val mode: DictMode) : DetailRoute
    /** What is filed under radical [number] (RAD-010); [found] is the character it was opened for. */
    data class RadicalCharacters(override val key: Long, val number: Int, val mode: DictMode, val found: String? = null) : DetailRoute
}

/**
 * The open word-candidate sheet (TXT-040): which passage and character it is showing. [owner]
 * identifies the surface holding the passage so only that surface highlights the selection.
 */
data class WordSheetRequest(
    val owner: Any,
    val passage: AnalysedPassage,
    val offset: Int,
    val mode: DictMode,
    /** Called when stepping moves the selection (camera pans to the glyph, GLB-058). */
    val onSelectionChanged: ((Int) -> Unit)? = null,
    /** Rows given directly instead of a passage lookup (definition-link disambiguation, ENT-054). */
    val fixedTitle: String? = null,
    val fixedCards: List<EntryCard>? = null,
    /** Opened from inside the detail pane: its rows push onto the detail stack instead of replacing it. */
    val nested: Boolean = false,
    /** Extra content under the sheet header, provided by the surface that owns the passage (OCR alternatives). */
    val headerExtra: (@Composable () -> Unit)? = null,
    /** The term sheet of a Chinese term of an English card or a definition (ENT-155) instead of a passage lookup. */
    val term: TermSheet? = null,
    /** The sheet under this one: its back arrow returns there (a term opened from an English sheet). */
    val previous: WordSheetRequest? = null,
    /** Opening a row closes the sheet; Back from that page opens it again (ENT-155, ENT-059). */
    val restoreOnBack: Boolean = false,
    /** The sentence around an offset of [passage], for the row at the foot of the sheet (TXT-136). */
    val sentence: ((Int) -> SheetSentence?)? = null,
    /** Something to say (VOICE-121): the sheet scores it in place of the words. */
    val practice: PracticeRequest? = null,
)

/** A sentence to say, or a word with its [pinyin] (`xing1`, `qi1`) and what it means. */
data class PracticeRequest(val text: String, val pinyin: List<String> = emptyList(), val meaning: String? = null)

/** A sentence to hear, translate or copy: its [text] in the script on screen, and which language that is (`zh-CN`, `zh-TW`, `yue`, `en`). */
data class SheetSentence(val text: String, val languageTag: String)

/** The language of a Chinese text on screen, as a translator names it (MED-030). */
internal fun AppSession.chineseTag(simplified: Boolean): String = when {
    mode == DictMode.CANTONESE -> "yue"
    simplified -> "zh-CN"
    else -> "zh-TW"
}

/**
 * One Chinese text the term sheet shows (ENT-155): [lookup] is what is looked up, [text] what the title
 * says. [ref]: it is a reference of a Chinese definition, whose reading puts its entry first (ENT-054).
 * [word]: it is a word of a grammar lesson, whose own entry comes first (ENT-161).
 */
data class SheetTerm(
    val text: String,
    val lookup: String,
    val ref: com.szdict.core.api.Segment.Ref? = null,
    val word: com.szdict.core.api.GrammarRun.Word? = null,
)

/** The term sheet's place in [terms], the Chinese terms of one English card ([cardId]) or one definition: the arrows step through them. */
data class TermSheet(val terms: List<SheetTerm>, val index: Int, val cardId: Int? = null) {
    constructor(card: com.szdict.core.api.EnglishCard, index: Int) : this(card.terms.map { SheetTerm(it.text, it.lookup) }, index, card.id)

    val term: SheetTerm? get() = terms.getOrNull(index)
}

/** What the term sheet lists for [term]: its entries, a reference's or a lesson word's own one first, then the words at each character. */
internal suspend fun com.szdict.core.api.Dictionary.lookupTerm(term: SheetTerm, script: com.szdict.core.api.Script): com.szdict.core.api.TermLookup {
    val found = englishTerm(term.lookup, script)
    term.word?.let { word ->
        val own = grammarWordId(word)
        return found.copy(exact = found.exact.sortedBy { if (it.id == own) 0 else 1 })
    }
    val ref = term.ref ?: return found
    val matches = resolveReference(ref.traditional, ref.simplified, ref.readingCanonical, script).matches
    if (matches.isEmpty()) return found
    return found.copy(exact = matches.sortedBy { if (it.id == ref.targetId) 0 else 1 })
}

/**
 * A tap on the Chinese text [index] of [terms] (ENT-054, ENT-161): the term sheet with the entries spelled
 * like it and the words within it, also when there is only one: a small text is easily missed, and the
 * sheet's arrows lead to its neighbours. False when the dictionary has none.
 */
internal suspend fun AppSession.openTerm(owner: Any, mode: DictMode, script: com.szdict.core.api.Script, terms: List<SheetTerm>, index: Int): Boolean {
    val dictionary = dictionary(mode)
    val found = dictionary.lookupTerm(terms[index], script)
    if (found.exact.isEmpty() && found.groups.all { it.cards.isEmpty() }) return false
    openWordSheet(
        WordSheetRequest(
            owner = owner,
            passage = AnalysedPassage.empty(terms[index].text, mode, SegmentationMode.HANZI, dictionary.generation),
            offset = 0, mode = mode, nested = true,
            term = TermSheet(terms, index), restoreOnBack = true,
        ),
    )
    return true
}

/** Detail routes about the dictionary's content (Chinese entry, English headword, grammar lesson): the side pane hosts them (GLB-125). */
val DetailRoute.isWord: Boolean get() = this is DetailRoute.Entry || this is DetailRoute.English || this is DetailRoute.Lesson

/**
 * Pages that list words or characters, opened from the first page (SRCH-116). In a wide window such a page has the whole
 * width until something of it is opened, and that stands beside it ([listPanes]).
 */
val DetailRoute.isList: Boolean get() = this is DetailRoute.Hsk || this is DetailRoute.Radicals || this is DetailRoute.RadicalCharacters || this is DetailRoute.History ||
    this is DetailRoute.Saved || this is DetailRoute.SavedListPage

/** [DONE]: the words of a chapter that was just finished (KNOW-012). */
enum class WordsPage { NUMBERS, LIST, EXPORT, DONE }

/** The library and an open book take the whole window; words opened from them lie over them, never beside the Reading page. */
val DetailRoute.isBook: Boolean get() = this is DetailRoute.Library || this is DetailRoute.Book || this is DetailRoute.BookDetails || this is DetailRoute.BookWords

/** Routes that take the whole window and keep the readable width themselves, so that they scroll from its sides too (GLB-067). */
val DetailRoute.fillsWindow: Boolean get() = isBook || this is DetailRoute.SettingsRoute || this is DetailRoute.Privacy || this is DetailRoute.Attribution ||
    this is DetailRoute.Pronunciation || this is DetailRoute.Cards || this is DetailRoute.CardSettings || this is DetailRoute.DeckWords || isList

/**
 * Cross-feature session state (ARCH-041): settings stream, dictionaries per mode, the detail route
 * stack (ARCH-042), the word sheet, single-owner playback, and navigation signals.
 * All mutation happens on the main thread.
 */
class AppSession(val env: AppEnv, val scope: CoroutineScope) {
    // ---- settings ----
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    var settingsLoaded by mutableStateOf(false)
        private set
    private var userEditedBeforeLoad = false
    private var persisted: Map<String, String> = emptyMap()
    private var persistJob: Job? = null

    /** SET-045: a page colour that is being tried out; books and what lies over them show it in place of the chosen one. */
    var triedLook by mutableStateOf<BookLook?>(null)
    fun bookLook(settings: Settings): BookLook = triedLook ?: settings.bookLook

    val mode: DictMode get() = _settings.value.dictionaryMode
    val script: Script get() = _settings.value.script

    init {
        scope.launch {
            val stored = runCatching { env.settingsStorage.values.first() }.getOrDefault(emptyMap())
            persisted = stored
            val loaded = SettingsCodec.decode(stored)
            // SRCH-142: input typed before settings loaded wins over the restored query.
            _settings.value = if (userEditedBeforeLoad) {
                loaded.withLastQuery(loaded.dictionaryMode, _settings.value.lastSearchQuery)
            } else loaded
            settingsLoaded = true
        }
    }

    /** Applies [transform]; persists the difference (debounced for the query, ARCH-112). */
    fun updateSettings(debounceMs: Long = 0, transform: (Settings) -> Settings) {
        val old = _settings.value
        val new = transform(old)
        if (new == old) return
        if (!settingsLoaded) userEditedBeforeLoad = true
        _settings.value = new
        if (new.dictionaryMode != old.dictionaryMode) onModeChanged()
        persistJob?.cancel()
        persistJob = scope.launch {
            if (debounceMs > 0) delay(debounceMs)
            flushSettings()
        }
    }

    private suspend fun flushSettings() {
        val changes = pendingChanges()
        if (changes.isEmpty()) return
        runCatching { env.settingsStorage.update(changes) }
        persisted = persisted + changes
    }

    private fun pendingChanges(): Map<String, String> =
        SettingsCodec.encode(_settings.value).filter { (k, v) -> persisted[k] != v }

    /** Lifecycle stop: flush immediately (SRCH-140). */
    fun flushNow() {
        persistJob?.cancel()
        val changes = pendingChanges()
        if (changes.isEmpty()) return
        runCatching { env.settingsStorage.flushBlocking(changes) }
        persisted = persisted + changes
    }

    /** The user's marks, lists, history and flashcards. */
    val desk: com.szdict.app.user.UserDesk by lazy { com.szdict.app.user.UserDesk(this) }

    // ---- dictionaries ----
    private class DictionarySlot {
        val mutex = Mutex()
        var dictionary: Dictionary? = null
    }

    private val dictionaries = DictMode.entries.associateWith { DictionarySlot() }

    /** The engine for [mode] (default: the user's mode). Opening is a file open + metadata read (ARCH-131). */
    suspend fun dictionary(mode: DictMode = this.mode): Dictionary {
        val slot = dictionaries.getValue(mode)
        return slot.mutex.withLock {
            slot.dictionary ?: env.openDictionary(mode).also { opened ->
                slot.dictionary = opened
                scope.launch { opened.companionGeneration.drop(1).collect { companionArrivals.value++ } }
            }
        }
    }

    /**
     * Bumps when data a dictionary fetches on first need arrived (the language model on Web,
     * ARCH-143): Search and Reading then run what they show again, so combinations and the better
     * segmentation appear without another keystroke. Never changes on mobile.
     */
    val companionArrivals = MutableStateFlow(0)

    /** Bumped on a real mode change (GLB-044); requests carry it as part of their identity. */
    var dataGeneration by mutableIntStateOf(0)
        private set

    private fun onModeChanged() {
        dataGeneration++
        // Entry ids are dataset-scoped (ENT-093); Settings stays open over the refreshed Search (SET-005).
        routes.removeAll { it is DetailRoute.Entry }
        routes.forEachIndexed { i, route ->
            when (route) {
                is DetailRoute.Hsk -> routes[i] = route.copy(mode = mode)
                is DetailRoute.Radicals -> routes[i] = route.copy(mode = mode)
                is DetailRoute.History -> routes[i] = route.copy(mode = mode)
                is DetailRoute.RadicalCharacters -> routes[i] = route.copy(mode = mode)
                else -> {}
            }
        }
        retainedEntryStacks.clear()
        closeWordSheet(userDismissed = false)
        handwritingVisible = false   // HW-024
        stopPlayback()
    }

    // ---- primary navigation ----
    var destination by mutableStateOf(Destination.SEARCH)
        private set

    /** Incremented when the selected destination is tapped again (PROD-053); screens scroll to top. */
    val reselect = mutableStateOf(0 to Destination.SEARCH)

    fun selectDestination(target: Destination, sidePaneDestinations: Set<Destination> = emptySet()) {
        // Beside the rail of a wide window: the destination's own page again, from a list opened over it (PROD-053).
        if (target == destination && routes.any { it.isList }) {
            closeWordSheet(userDismissed = false)
            clearRoutes()
            return
        }
        if (target == destination) {
            reselect.value = (reselect.value.first + 1) to target
            return
        }
        if (destination in sidePaneDestinations) {
            val entries = routes.filter { it is DetailRoute.Entry || it is DetailRoute.Lesson || it.isList }
            if (entries.isNotEmpty()) retainedEntryStacks[destination] = entries
        }
        val retained = retainedEntryStacks.remove(target)
        destination = target
        routes.clear()
        if (retained != null && target in sidePaneDestinations) routes.addAll(retained)
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
    }

    // ---- detail route stack (state, not a navigator: ARCH-042) ----
    val routes = mutableStateListOf<DetailRoute>()
    private val retainedEntryStacks = mutableStateMapOf<Destination, List<DetailRoute>>()
    private var nextRouteKey = 1L

    /** Visits in either the active stack or a side pane the user can return to. */
    private val pagePlaces = HashMap<Long, PagePlaces>()

    /** The places of the list page [key], the same in either of its hosts. */
    internal fun placesOf(key: Long): PagePlaces = pagePlaces.getOrPut(key) { PagePlaces() }

    /** Forgets those of pages that are closed. */
    internal fun keepPlaces(live: Set<Long>) { pagePlaces.keys.retainAll(live) }

    internal fun liveRouteKeys(): Set<Long> = buildSet {
        routes.forEach { add(it.key) }
        retainedEntryStacks.values.forEach { entries -> entries.forEach { add(it.key) } }
    }

    /**
     * Shows an entry. A selection made outside the detail pane (a result card, an HSK card, a row
     * of a sheet opened from a list passage, a link) **replaces** whatever was opened before it, down
     * to the list it was chosen in ([isList]), if it was; only navigation inside the detail pane ([nested]: definition links, related words, parts,
     * rows of a sheet opened from the entry) pushes onto it.
     */
    fun openEntry(entryId: Int, mode: DictMode = routeMode(), nested: Boolean = false) {
        val top = routes.lastOrNull()
        val same = top is DetailRoute.Entry && top.entryId == entryId && top.mode == mode   // ENT-013
        val base = selectionBase()
        if (same && (nested || routes.lastIndex == base)) return
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        when {
            nested -> routes += DetailRoute.Entry(nextRouteKey++, entryId, mode, dataGeneration.toLong())
            // The entry already on top stays as it is (its tab, its scroll); what was under it goes.
            same -> routes.removeRange(base, routes.lastIndex)
            else -> select(DetailRoute.Entry(nextRouteKey++, entryId, mode, dataGeneration.toLong()))
        }
    }

    /** Where in [routes] a selection goes: over the list it is made in, or at the bottom. */
    internal fun selectionBase(): Int = routes.indexOfLast { it.isList } + 1

    /** Puts [route] at [base] in place of all from there on. One write, so nothing ever observes the stack without either. */
    private fun select(route: DetailRoute, base: Int = selectionBase()) {
        if (base > routes.lastIndex) routes += route
        else {
            routes[base] = route
            if (routes.lastIndex > base) routes.removeRange(base + 1, routes.size)
        }
    }

    /**
     * Opens the English page of [headword] (ENT-154): pushed over the current page when [nested],
     * else replacing the stack like [openEntry].
     */
    fun openEnglish(headword: String, nested: Boolean = false, mode: DictMode = routeMode()) {
        val top = routes.lastOrNull()
        if (top is DetailRoute.English && top.headword == headword) return
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        val route = DetailRoute.English(nextRouteKey++, headword, mode)
        if (nested) routes += route else select(route)
    }

    /** Opens a grammar lesson (ENT-160): pushed over the current page when [nested], else replacing the stack like [openEntry]. */
    fun openLesson(lessonId: String, slug: String, nested: Boolean = false, mode: DictMode = routeMode()) {
        val top = routes.lastOrNull()
        if (top is DetailRoute.Lesson && top.lessonId == lessonId && top.mode == mode && (nested || routes.lastIndex == selectionBase())) return
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        val route = DetailRoute.Lesson(nextRouteKey++, lessonId, slug, mode)
        if (nested) routes += route else select(route)
    }

    /** The HSK lists, over the page they are opened from; where they are open already, what lies over them goes. */
    fun openHsk(mode: DictMode = routeMode()) {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        val at = routes.indexOfLast { it is DetailRoute.Hsk }
        if (at < 0) { routes += DetailRoute.Hsk(nextRouteKey++, mode); return }
        if (routes.lastIndex > at) routes.removeRange(at + 1, routes.size)
        val open = routes[at] as DetailRoute.Hsk
        if (open.mode != mode) routes[at] = open.copy(mode = mode)
    }

    fun openRadicals(mode: DictMode = routeMode()) {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        val at = routes.indexOfLast { it is DetailRoute.Radicals }
        if (at < 0) { routes += DetailRoute.Radicals(nextRouteKey++, mode); return }
        // Open already, like the HSK lists: what lies over it goes, and a second tap opens nothing more.
        if (routes.lastIndex > at) routes.removeRange(at + 1, routes.size)
        val open = routes[at] as DetailRoute.Radicals
        if (open.mode != mode) routes[at] = open.copy(mode = mode)
    }

    fun openHistory(mode: DictMode = this.mode) {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        openOnce({ it is DetailRoute.History }) { DetailRoute.History(it, mode) }
    }

    fun openSaved() {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        openOnce({ it is DetailRoute.Saved }) { DetailRoute.Saved(it) }
    }

    /** One list of the user's, in place of another one that is open. */
    fun openSavedList(list: Long) {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        val lists = routes.indexOfLast { it is DetailRoute.Saved }
        select(DetailRoute.SavedListPage(nextRouteKey++, list), base = if (lists < 0) routes.size else lists + 1)
    }

    fun openCards() = openCardPage({ it is DetailRoute.Cards }) { DetailRoute.Cards(it) }
    fun openCardSettings(deck: Long) = openCardPage({ it is DetailRoute.CardSettings }) { DetailRoute.CardSettings(it, deck) }
    fun openDeckWords(deck: Long) = openCardPage({ it is DetailRoute.DeckWords }) { DetailRoute.DeckWords(it, deck) }
    private fun openCardPage(isOpen: (DetailRoute) -> Boolean, create: (Long) -> DetailRoute) {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        openOnce(isOpen, create)
    }

    /** Puts a page of the kind [isOpen] finds on top of the stack, unless it is there: a second tap on its button opens nothing more. */
    private inline fun openOnce(isOpen: (DetailRoute) -> Boolean, create: (Long) -> DetailRoute) {
        val at = routes.indexOfLast(isOpen)
        if (at < 0) routes += create(nextRouteKey++)
        else if (routes.lastIndex > at) routes.removeRange(at + 1, routes.size)
    }

    /** The characters of radical [number], in place of another radical chosen in the same list; [found]: the one to show. */
    fun openRadical(number: Int, found: String? = null, mode: DictMode = routeMode()) {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        val list = routes.indexOfLast { it is DetailRoute.Radicals }
        select(DetailRoute.RadicalCharacters(nextRouteKey++, number, mode, found), base = if (list < 0) routes.size else list + 1)
    }

    /**
     * Whether [route] shows a navigate-up arrow. Single pane: always. Two panes: only when there is
     * something under it in the side panel — a lone selection has the close button alone.
     */
    fun showsBack(route: DetailRoute, twoPane: Boolean): Boolean =
        !twoPane || !route.isWord || routes.indexOfFirst { it.key == route.key }.let { at -> at > 0 && !routes[at - 1].isList }

    /** A route pushed from another route inherits that route's mode (ENT-010). */
    fun routeMode(): DictMode = when (val top = routes.lastOrNull()) {
        is DetailRoute.Entry -> top.mode
        is DetailRoute.English -> top.mode
        is DetailRoute.Lesson -> top.mode
        is DetailRoute.Hsk -> top.mode
        is DetailRoute.Radicals -> top.mode
        is DetailRoute.History -> top.mode
        is DetailRoute.RadicalCharacters -> top.mode
        else -> mode
    }

    fun openSettings() {
        if (env.settingsIsDestination) { selectDestination(Destination.SETTINGS); return }
        handwritingVisible = false
        openOnce({ it is DetailRoute.SettingsRoute }) { DetailRoute.SettingsRoute(it) }
    }
    fun openPrivacy() = openOnce({ it is DetailRoute.Privacy }) { DetailRoute.Privacy(it) }
    fun openAttribution() = openOnce({ it is DetailRoute.Attribution }) { DetailRoute.Attribution(it) }

    fun openPronunciation() {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        openOnce({ it is DetailRoute.Pronunciation }) { DetailRoute.Pronunciation(it) }
    }

    /** The practice sheet; opened from the word sheet, its back arrow returns there. */
    fun openPractice(request: PracticeRequest) = openWordSheet(
        WordSheetRequest(
            owner = "practice", passage = AnalysedPassage.empty(request.text, DictMode.MANDARIN, com.szdict.core.api.SegmentationMode.HANZI, -1), offset = 0,
            mode = DictMode.MANDARIN, nested = routes.isNotEmpty(), previous = wordSheet, fixedCards = emptyList(), practice = request,
        ),
    )

    fun openLibrary() {
        if (routes.lastOrNull() is DetailRoute.Library) return
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        routes += DetailRoute.Library(nextRouteKey++)
    }

    /** The details of [file], or of the book that was just read in and is not in the library yet. */
    fun openBookDetails(file: String?) {
        if (file == null) {
            destination = Destination.READING
            routes.removeAll { !it.isBook || it is DetailRoute.BookDetails }
        }
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        routes += DetailRoute.BookDetails(nextRouteKey++, file)
    }

    /** The words of [file] to study: of [chapter], where the user is reading, or of the whole book. */
    fun openBookWords(file: String, chapter: Int?) {
        BookStudy.of(this, file).open(chapter, here = chapter)
        pushBookWords(file, WordsPage.NUMBERS)
    }

    internal fun pushBookWords(file: String, page: WordsPage) {
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        routes += DetailRoute.BookWords(nextRouteKey++, file, page)
    }

    /** Opens a book over the page it was chosen on; another open book goes. */
    fun openBook(file: String) {
        if ((routes.lastOrNull() as? DetailRoute.Book)?.file == file) return
        closeWordSheet(userDismissed = false)
        handwritingVisible = false
        routes.removeAll { it !is DetailRoute.Library }
        routes += DetailRoute.Book(nextRouteKey++, file)
    }

    /** Guarded pop (ENT-014): only if [key] is still the top route. */
    fun popRoute(key: Long): Boolean {
        if (routes.lastOrNull()?.key != key) return false
        routes.removeAt(routes.lastIndex)
        // A sheet opened from the page goes with it (the page's own back arrow stays reachable above it).
        if (wordSheet?.nested == true) closeWordSheet(userDismissed = false)
        // ENT-155: back from a page opened out of a term or English sheet shows that sheet again.
        sheetsUnder.remove(key)?.let { openWordSheet(it) }
        return true
    }

    fun clearRoutes() {
        routes.clear()
        sheetsUnder.clear()
    }

    /** The back arrow of the list page [key] in a wide window: what was opened from a radical goes first, and the radicals stand beside it again. */
    fun leaveList(key: Long) {
        val at = routes.indexOfFirst { it.key == key }
        if (at < 0) return
        if (at < routes.lastIndex && routes[at] is DetailRoute.RadicalCharacters) return closeDetail()
        while (routes.lastIndex > at) sheetsUnder.remove(routes.removeAt(routes.lastIndex).key)
        popRoute(key)
    }

    /** Closes what stands beside a list, which stays; without one, every page. */
    fun closeDetail() {
        val base = selectionBase()
        if (base == 0) return clearRoutes()
        while (routes.size > base) sheetsUnder.remove(routes.removeAt(routes.lastIndex).key)
        if (wordSheet?.nested == true) closeWordSheet(userDismissed = false)
    }

    /** Sheets to show again when the route of that key is popped (ENT-155). */
    private val sheetsUnder = HashMap<Long, WordSheetRequest>()

    /** Opens [headword]'s English page from [request]'s sheet; Back returns to the sheet when it asks to. */
    fun openWordSheetEnglish(request: WordSheetRequest, headword: String) {
        if (wordSheet !== request) return
        closeWordSheet(userDismissed = false)
        openEnglish(headword, nested = request.nested || routes.isNotEmpty())
        if (request.restoreOnBack) routes.lastOrNull()?.let { sheetsUnder[it.key] = request }
    }

    // ---- word-candidate sheet ----
    var wordSheet by mutableStateOf<WordSheetRequest?>(null)
        private set
    internal var wordLookupWithMouse = false
    private var handwritingHiddenBySheet = false

    fun toggleWordSheet(request: WordSheetRequest) {
        if (!wordLookupWithMouse && selectionFor(request.owner, request.passage) == request.offset) closeWordSheet()
        else openWordSheet(request)
    }

    fun openWordSheet(request: WordSheetRequest) {
        if (handwritingVisible) {           // TXT-047
            handwritingVisible = false
            handwritingHiddenBySheet = true
        }
        wordSheet = request
    }

    internal fun openWordSheetEntry(request: WordSheetRequest, entryId: Int) {
        if (wordSheet !== request) return
        closeWordSheet(userDismissed = false)
        openEntry(entryId, request.mode, nested = request.nested || (request.restoreOnBack && routes.isNotEmpty()))
        if (request.restoreOnBack) routes.lastOrNull()?.let { sheetsUnder[it.key] = request }
    }

    fun moveWordSheet(offset: Int) {
        val current = wordSheet ?: return
        wordSheet = current.copy(offset = offset)
        current.onSelectionChanged?.invoke(offset)
    }

    /** Selected offset for [owner]'s passage, or null when the sheet shows another surface. */
    fun selectionFor(owner: Any, passage: AnalysedPassage?): Int? {
        val sheet = wordSheet ?: return null
        return if (sheet.owner == owner && sheet.passage === passage) sheet.offset else null
    }

    fun closeWordSheet(userDismissed: Boolean = true) {
        if (wordSheet == null) return
        wordSheet = null
        if (handwritingHiddenBySheet && userDismissed) handwritingVisible = true
        handwritingHiddenBySheet = false
    }

    /** Close the sheet if it belongs to [owner] (the passage changed, TXT-045). */
    fun closeWordSheetOf(owner: Any) {
        if (wordSheet?.owner == owner) closeWordSheet(userDismissed = false)
    }

    // ---- handwriting sheet (HW-010…): owned by whichever field opened it ----
    var handwritingVisible by mutableStateOf(false)
    /** Receives a committed candidate / a delete request from the handwriting sheet. */
    var handwritingSink: HandwritingSink? by mutableStateOf(null)

    /** Bumped when the soft keyboard should come up for the field that keeps focus (shell shows it, see App). */
    var keyboardRequest by mutableIntStateOf(0)
        private set

    /**
     * The handwriting sheet's "Switch to keyboard": the setting becomes keyboard, the sheet closes and the
     * keyboard is requested for whichever field was receiving handwriting (it keeps its focus).
     */
    fun switchHandwritingToKeyboard() {
        updateSettings { it.copy(inputMethod = com.szdict.core.api.InputMethod.KEYBOARD) }
        handwritingVisible = false
        keyboardRequest++
    }

    // ---- OCR review back handling (PROD-056 item 3) ----
    var ocrReviewBack: (() -> Boolean)? by mutableStateOf(null)

    // ---- playback: one owner, never overlapping (MED-002) ----
    private val _playing = MutableStateFlow<Any?>(null)
    /** Key of what is playing now (an entry id, a sentence id…), or null. */
    val playing: StateFlow<Any?> = _playing.asStateFlow()
    private var playJob: Job? = null
    /** The short notice for the window's snackbar, or null. Each call to [showNotice] makes a new one. */
    var notice by mutableStateOf<Notice?>(null)
        private set

    /** Shows [key]'s text as the window's notice, replacing any notice on screen; with an [action], it stays longer. */
    fun showNotice(key: String, arguments: List<String> = emptyList(), action: String? = null, onAction: () -> Unit = {}) {
        notice = Notice(key, arguments, action, onAction)
    }

    /** Called by the shell once [shown] has left the screen. */
    fun noticeShown(shown: Notice) {
        if (notice === shown) notice = null
    }

    /** The question whether to download the natural voices (MED-113). */
    internal val voiceOffers = com.szdict.app.feature.books.VoiceOffers(this)

    /** Pauses the book that is read aloud; anything else that plays calls it first (MED-002). */
    var interruptBook: (() -> Unit)? = null

    private fun canPlayAudibly(): Boolean {
        interruptBook?.invoke()
        if (env.audio.isOutputMuted()) {
            showNotice(VolumeNotice)
            return false
        }
        if (notice?.key == VolumeNotice) notice = null
        return true
    }

    /** Everything that is said by a voice waits here until the one before has fallen silent. */
    internal val voiceTurns = Turns(scope)
    private var sentence = false

    fun stopPlayback() {
        playJob?.cancel()
        playJob = null
        if (sentence) env.service<BookSpeech>(BookSpeech.KEY)?.stop()
        sentence = false
        env.audio.stop()
        env.speaker.stop()
        _playing.value = null
    }

    /** Plays an entry's recording, falling back to TTS when there is none (MED-011). Tapping again stops. */
    fun play(key: Any, plan: AudioPlan, mode: DictMode = routeMode()) {
        if (_playing.value == key) { stopPlayback(); return }
        stopPlayback()
        if (!canPlayAudibly()) return
        _playing.value = key
        playJob = scope.launch {
            try {
                val clips = clipPaths(plan, mode)
                val played = clips != null && env.audio.play(clips)
                if (!played && plan.ttsText.isNotBlank()) env.speaker.speak(plan.ttsText, ttsTag(mode))
            } finally {
                if (_playing.value == key) _playing.value = null
            }
        }
    }

    /** Plays something of a page's own as [key], until [sound] returns. Tapping again stops. */
    internal fun perform(key: Any, sound: suspend () -> Unit) {
        if (_playing.value == key) { stopPlayback(); return }
        stopPlayback()
        if (!canPlayAudibly()) return
        _playing.value = key
        playJob = scope.launch { try { sound() } finally { if (_playing.value == key) _playing.value = null } }
    }

    /**
     * Reads a sentence or a passage aloud with the voice, speed and pauses of the settings (MED-020, MED-111). Tapping again stops.
     * [languageTag]: what is known about the text; else it is Chinese in the script of the settings. [pace]: slower than usual, where below
     * 1. [onHeard]: the character that is heard now.
     */
    fun speak(key: Any, text: String, mode: DictMode = routeMode(), languageTag: String? = null, pace: Float = 1f, onHeard: (Int) -> Unit = {}) {
        if (_playing.value == key) { stopPlayback(); return }
        stopPlayback()
        if (text.isBlank() || !canPlayAudibly()) return
        _playing.value = key
        sentence = true
        playJob = voiceTurns.start {
            try { readSentences(text, mode, languageTag?.takeIf { mode != DictMode.CANTONESE || it == "en" } ?: ttsTag(mode), pace, onHeard) } finally { if (_playing.value == key) _playing.value = null }
        }
    }

    /**
     * Plays an English headword (MED-090): its generated clip where the platform has one
     * (`packs/audio-en/…`, Web), else the platform's English voice. Tapping again stops.
     */
    fun playEnglish(word: String) {
        val key = EnglishAudioKey(word)
        if (_playing.value == key) { stopPlayback(); return }
        stopPlayback()
        if (!canPlayAudibly()) return
        _playing.value = key
        playJob = scope.launch {
            try {
                val clip = englishClipPath(word)
                val played = clip != null && env.audio.has(clip) && env.audio.play(listOf(clip))
                if (!played) env.speaker.speak(word, "en-US")
            } finally {
                if (_playing.value == key) _playing.value = null
            }
        }
    }

    /** MED-022: Cantonese → zh-HK; Mandarin follows the script (zh-TW for Traditional). */
    private fun ttsTag(mode: DictMode) = when {
        mode == DictMode.CANTONESE -> "zh-HK"
        _settings.value.script(mode) == Script.TRADITIONAL -> "zh-TW"
        else -> "zh-CN"
    }

    private fun clipPaths(plan: AudioPlan, mode: DictMode): List<String>? {
        if (plan.clips.isEmpty()) return null
        val out = ArrayList<String>()
        for (clip in plan.clips) out += clipPath(clip, mode) ?: return null
        return out
    }

    /** The recording of [clip], or null if there is none. */
    internal fun clipPath(clip: com.szdict.core.api.AudioClip, mode: DictMode): String? {
        val dir = when {
            mode == DictMode.CANTONESE -> "yue-syl"
            clip.kind == AudioClipKind.WORD -> "cmn-word"
            else -> "cmn-syl"
        }
        return AUDIO_EXTENSIONS.map { "$dir/${clip.key}.$it" }.firstOrNull { env.audio.has(it) }
    }

    companion object {
        private val AUDIO_EXTENSIONS = listOf("m4a", "opus", "ogg", "mp3")
    }
}

/** Playback key of an English headword (MED-090). */
data class EnglishAudioKey(val word: String)

/**
 * The asset path of [word]'s generated English clip (SCHEMA `packs/english.db`, Audio list):
 * `en/<slug[:2]>/<slug>.ogg`, slug = NFKD → ASCII, lower case, runs of anything but a–z0–9 → `_`.
 */
fun englishClipPath(word: String): String? {
    val sb = StringBuilder()
    var under = false
    for (ch in englishAscii(word).lowercase()) {
        if (ch in 'a'..'z' || ch in '0'..'9') {
            if (under && sb.isNotEmpty()) sb.append('_')
            under = false
            sb.append(ch)
        } else under = true
    }
    val slug = sb.toString()
    if (slug.isEmpty()) return null
    return "en/${slug.take(2)}/$slug.ogg"
}

/** NFKD then ASCII for the Latin letters a source headword uses (accents dropped). */
private fun englishAscii(s: String): String = buildString {
    for (c in s) {
        val base = ACCENTED.indexOf(c)
        append(if (base >= 0) PLAIN[base] else c)
    }
}

private const val ACCENTED = "àáâãäåāăąçćĉċčďèéêëēĕėęěĝğġģĥìíîïĩīĭįıĵķĺļľłñńņňòóôõöøōŏőŕŗřśŝşšţťùúûüũūŭůűųŵýÿŷźżžÀÁÂÃÄÅĀĂĄÇĆĈĊČĎÈÉÊËĒĔĖĘĚĜĞĠĢĤÌÍÎÏĨĪĬĮİĴĶĹĻĽŁÑŃŅŇÒÓÔÕÖØŌŎŐŔŖŘŚŜŞŠŢŤÙÚÛÜŨŪŬŮŰŲŴÝŸŶŹŻŽ"
private const val PLAIN = "aaaaaaaaacccccdeeeeeeeeegggghiiiiiiiiijkllllnnnnooooooooorrrssssttuuuuuuuuuuwyyyzzzAAAAAAAAACCCCCDEEEEEEEEEGGGGHIIIIIIIIIJKLLLLNNNNOOOOOOOOORRRSSSSTTUUUUUUUUUUWYYYZZZ"

interface HandwritingSink {
    fun insert(text: String)
    fun deleteBackward()
}

/** The notice shown when audio would play with the output muted. */
private const val VolumeNotice = "Please increase the volume"

/** One showing of a notice; a new instance shows the same text again. */
class Notice(val key: String, val arguments: List<String> = emptyList(), val action: String? = null, val onAction: () -> Unit = {})
