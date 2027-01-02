package com.szdict.app

import androidx.compose.ui.unit.dp
import com.szdict.app.platform.Clipboard
import com.szdict.app.platform.LinkOpener
import com.szdict.app.platform.NoAudioPlayer
import com.szdict.app.platform.NoSpeaker
import com.szdict.app.platform.SettingsStorage
import com.szdict.app.platform.Translator
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.Dictionary
import com.szdict.core.api.FakeDictionary
import com.szdict.core.api.GrammarRun
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.TermGroup
import com.szdict.core.api.TermLookup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The detail stack: a list selection replaces it, navigation inside the detail pushes (ENT-010…016). */
@OptIn(ExperimentalCoroutinesApi::class)
class DetailStackTest {
    private fun TestScope.session(open: (DictMode) -> Dictionary = { FakeDictionary(it) }): AppSession {
        val env = AppEnv(
            openDictionary = { open(it) },
            settingsStorage = object : SettingsStorage {
                override val values: Flow<Map<String, String>> = flowOf(emptyMap())
                override suspend fun update(changes: Map<String, String?>) {}
                override fun flushBlocking(changes: Map<String, String?>) {}
            },
            audio = NoAudioPlayer,
            speaker = NoSpeaker,
            clipboard = object : Clipboard {
                override val hasText: Flow<Boolean> = flowOf(false)
                override fun refresh() {}
                override fun readText(): String? = null
                override suspend fun writeText(text: String) = true
            },
            translator = object : Translator { override fun translate(text: String, sourceLanguageTag: String) {} },
            links = object : LinkOpener { override fun open(url: String) {} },
        )
        return AppSession(env, TestScope(UnconfinedTestDispatcher(testScheduler)))
    }

    @Test
    fun aLessonOpensInTheStackInTheModeOfThePageUnderIt() = runTest {
        val session = session()
        session.openEntry(1, DictMode.CANTONESE)
        session.openLesson("ao4j4x", "using-ba", nested = true)
        session.openLesson("ao4j4x", "using-ba", nested = true)   // the same lesson again: no second page
        assertEquals(2, session.routes.size)
        assertEquals(DictMode.CANTONESE, session.routeMode())
        assertTrue(session.routes.last().isWord)
        // Chosen in a list, it replaces the stack like an entry.
        session.openLesson("6ylfy0", "")
        assertEquals("6ylfy0", (session.routes.single() as DetailRoute.Lesson).lessonId)
    }

    private fun AppSession.entryIds() = routes.map { (it as DetailRoute.Entry).entryId }

    @Test
    fun selectingInTheListReplacesTheWholeStack() = runTest {
        val session = session()
        session.openEntry(1)
        session.openEntry(2)
        session.openEntry(3)
        assertEquals(listOf(3), session.entryIds())

        // Whatever was opened from inside the detail goes with the selection it belonged to.
        session.openEntry(4, nested = true)
        session.openEntry(5, nested = true)
        assertEquals(listOf(3, 4, 5), session.entryIds())
        session.openEntry(6)
        assertEquals(listOf(6), session.entryIds())
        // Every visit has its own key (GLB-051).
        assertEquals(session.routes.map { it.key }.toSet().size, session.routes.size)
    }

    @Test
    fun navigationInsideTheDetailPushesAndPopsBackToTheSelection() = runTest {
        val session = session()
        session.openEntry(1, DictMode.CANTONESE)
        session.openEntry(2, nested = true)
        // ENT-010: a nested route inherits the mode of the route it was opened from.
        assertEquals(DictMode.CANTONESE, (session.routes.last() as DetailRoute.Entry).mode)
        // ENT-013: the entry already on top is not pushed again.
        session.openEntry(2, nested = true)
        assertEquals(listOf(1, 2), session.entryIds())
        assertTrue(session.popRoute(session.routes.last().key))
        assertEquals(listOf(1), session.entryIds())
        assertTrue(session.popRoute(session.routes.last().key))
        assertTrue(session.routes.isEmpty())
    }

    @Test
    fun twoPaneDestinationsRestoreSeparateStacksWithTheSameVisitKeys() = runTest {
        val session = session()
        val sidePanes = setOf(Destination.SEARCH, Destination.READING)
        session.selectDestination(Destination.SEARCH, sidePanes)
        session.openEntry(1)
        session.openEntry(2, nested = true)
        val searchRoutes = session.routes.toList()
        val passage = AnalysedPassage.empty("你好", DictMode.MANDARIN, SegmentationMode.HANZI, 0L)
        session.openWordSheet(WordSheetRequest("search", passage, 0, DictMode.MANDARIN))

        session.selectDestination(Destination.READING, sidePanes)
        assertTrue(session.routes.isEmpty())
        assertNull(session.wordSheet)
        assertEquals(searchRoutes.map { it.key }.toSet(), session.liveRouteKeys())
        session.openEntry(3)
        val readingRoute = session.routes.single()

        session.selectDestination(Destination.SEARCH, sidePanes)
        assertSame(searchRoutes[1], session.routes.last())
        assertTrue(session.popRoute(searchRoutes[1].key))
        assertSame(searchRoutes[0], session.routes.single())
        assertEquals(setOf(searchRoutes[0].key, readingRoute.key), session.liveRouteKeys())

        session.selectDestination(Destination.READING, sidePanes)
        assertSame(readingRoute, session.routes.single())
    }

    @Test
    fun compactNavigationAndModeChangesDoNotRestoreSavedDetails() = runTest {
        val session = session()
        val sidePanes = setOf(Destination.SEARCH, Destination.READING)
        session.selectDestination(Destination.SEARCH, sidePanes)
        session.openEntry(1)
        session.selectDestination(Destination.READING, sidePanes)
        session.selectDestination(Destination.SEARCH)
        assertTrue(session.liveRouteKeys().isEmpty())

        session.openEntry(2)
        session.selectDestination(Destination.READING, sidePanes)
        session.openEntry(3)
        session.updateSettings { it.copy(dictionaryMode = DictMode.CANTONESE) }
        assertTrue(session.liveRouteKeys().isEmpty())
        session.selectDestination(Destination.SEARCH, sidePanes)
        assertTrue(session.routes.isEmpty())
    }

    /** GLB-127: what is chosen in a list replaces what was chosen in it before; the list stays. */
    @Test
    fun aSelectionInAListPageLeavesTheListOpen() = runTest {
        val session = session()
        session.openHsk()
        val list = session.routes.single()
        session.openEntry(1)
        session.openEntry(2, nested = true)
        assertTrue(session.showsBack(session.routes.last(), twoPane = true))
        session.openEntry(3)
        assertEquals(listOf(list, session.routes.last()), session.routes.toList())
        assertEquals(3, (session.routes.last() as DetailRoute.Entry).entryId)
        // Beside its list a lone selection has the close button alone.
        assertFalse(session.showsBack(session.routes.last(), twoPane = true))
        assertTrue(session.showsBack(session.routes.last(), twoPane = false))
        session.openLesson("ao4j4x", "using-ba")
        session.openEntry(4, nested = true)
        session.closeDetail()
        assertSame(list, session.routes.single())
        // The list again, from a page opened in it: one list.
        session.openEntry(1)
        session.openHsk(DictMode.CANTONESE)
        assertEquals(DictMode.CANTONESE, (session.routes.single() as DetailRoute.Hsk).mode)
        assertEquals(list.key, session.routes.single().key)
    }

    @Test
    fun aListOpenedFromAWordReturnsToIt() = runTest {
        val session = session()
        session.openEntry(1)
        val word = session.routes.single()
        session.openHsk()
        session.openEntry(2)
        session.leaveList(session.routes[1].key)
        assertSame(word, session.routes.single())
    }

    @Test
    fun anotherRadicalTakesThePlaceOfTheOneOpen() = runTest {
        val session = session()
        session.openRadicals()
        val list = session.routes.single()
        session.openRadical(85, found = "没")
        session.openEntry(1)
        session.openRadical(9)
        assertEquals(2, session.routes.size)
        assertSame(list, session.routes.first())
        assertEquals(9, (session.routes.last() as DetailRoute.RadicalCharacters).number)
        session.openEntry(1)
        session.closeDetail()
        assertTrue(session.routes.last() is DetailRoute.RadicalCharacters)
        session.selectDestination(Destination.SEARCH)
        assertTrue(session.routes.isEmpty())
    }

    @Test
    fun listPagesStandBesideWhatIsOpenedFromThem() {
        val hsk = DetailRoute.Hsk(1, DictMode.MANDARIN)
        val word = DetailRoute.Entry(2, 7, DictMode.MANDARIN, 0)
        val deeper = DetailRoute.Entry(3, 8, DictMode.MANDARIN, 0)
        val radicals = DetailRoute.Radicals(4, DictMode.MANDARIN)
        val water = DetailRoute.RadicalCharacters(5, 85, DictMode.MANDARIN)
        assertNull(listPanes(listOf(word), wide = true))
        assertNull(listPanes(listOf(hsk, word), wide = false))
        assertEquals(ListPanes(hsk, null), listPanes(listOf(hsk), wide = true))
        assertEquals(ListPanes(hsk, null), listPanes(listOf(word, hsk), wide = true))
        assertEquals(ListPanes(hsk, deeper), listPanes(listOf(hsk, word, deeper), wide = true))
        assertEquals(ListPanes(radicals, null), listPanes(listOf(radicals), wide = true))
        // The characters move over once one of them is open.
        assertEquals(ListPanes(radicals, water), listPanes(listOf(radicals, water), wide = true))
        assertEquals(ListPanes(water, word), listPanes(listOf(radicals, water, word), wide = true))
    }

    @Test
    fun selectingTheEntryOnTopKeepsItsVisitAndDropsWhatWasUnderIt() = runTest {
        val session = session()
        session.openEntry(1)
        val first = session.routes.single()
        session.openEntry(1)
        assertSame(first, session.routes.single())

        session.openEntry(2, nested = true)
        val top = session.routes.last()
        session.openEntry(2)
        assertSame(top, session.routes.single())
    }

    @Test
    fun rowsOfASheetFollowWhereTheSheetWasOpened() = runTest {
        val session = session()
        val passage = AnalysedPassage.empty("你好", DictMode.MANDARIN, SegmentationMode.HANZI, 0L)
        // A sheet over a passage of the list pane: its rows are selections.
        assertFalse(WordSheetRequest("list", passage, 0, DictMode.MANDARIN).nested)
        // A sheet opened from the entry itself: its rows go on top of that entry.
        session.openEntry(1)
        val sheet = WordSheetRequest("entry-1", passage, 0, DictMode.MANDARIN, nested = true)
        session.openWordSheet(sheet)
        session.openEntry(2, sheet.mode, nested = sheet.nested)
        assertEquals(listOf(1, 2), session.entryIds())
        assertNull(session.wordSheet)
    }

    @Test
    fun mouseRetapKeepsTheLookupOpenAndTouchRetapClosesIt() = runTest {
        val session = session()
        val passage = AnalysedPassage.empty("你好", DictMode.MANDARIN, SegmentationMode.HANZI, 0L)
        val request = WordSheetRequest("list", passage, 0, DictMode.MANDARIN)

        session.wordLookupWithMouse = true
        session.toggleWordSheet(request)
        session.toggleWordSheet(request)
        assertEquals(0, session.wordSheet?.offset)

        session.wordLookupWithMouse = false
        session.toggleWordSheet(request.copy(offset = 1))
        assertEquals(1, session.wordSheet?.offset)

        session.closeWordSheet()
        session.toggleWordSheet(request)
        session.toggleWordSheet(request)
        assertNull(session.wordSheet)
    }

    @Test
    fun backArrowOnlyWhereThereIsSomethingToGoBackTo() = runTest {
        val session = session()
        session.openEntry(1)
        val selection = session.routes.single()
        // Single pane: always. Two panes: a lone selection has the close button alone.
        assertTrue(session.showsBack(selection, twoPane = false))
        assertFalse(session.showsBack(selection, twoPane = true))

        session.openEntry(2, nested = true)
        val nested = session.routes.last()
        assertTrue(session.showsBack(nested, twoPane = true))
        assertFalse(session.showsBack(selection, twoPane = true))

        session.popRoute(nested.key)
        assertFalse(session.showsBack(session.routes.single(), twoPane = true))

        // Settings-family routes cover the whole screen and always go back.
        session.openSettings()
        assertTrue(session.showsBack(session.routes.last(), twoPane = true))
    }

    @Test
    fun onlyNavigationInsideTheStackSlides() {
        fun entry(key: Long) = DetailRoute.Entry(key, key.toInt(), DictMode.MANDARIN, 0L)
        val a = entry(1); val b = entry(2); val c = entry(3)
        val settings = DetailRoute.SettingsRoute(9)

        // Two panes: selections and closing the last one cross-fade in place.
        assertEquals(RouteMotion.FADE, routeMotion(emptyList(), listOf(a), twoPane = true))
        assertEquals(RouteMotion.FADE, routeMotion(listOf(a), listOf(b), twoPane = true))
        assertEquals(RouteMotion.FADE, routeMotion(listOf(a, c), listOf(b), twoPane = true))
        assertEquals(RouteMotion.FADE, routeMotion(listOf(a), emptyList(), twoPane = true))
        assertEquals(RouteMotion.FADE, routeMotion(listOf(a, c), emptyList(), twoPane = true))
        // Inside the side panel the stack still slides.
        assertEquals(RouteMotion.FORWARD, routeMotion(listOf(a), listOf(a, c), twoPane = true))
        assertEquals(RouteMotion.BACK, routeMotion(listOf(a, c), listOf(a), twoPane = true))
        // Full-screen routes slide in two-pane too.
        assertEquals(RouteMotion.FORWARD, routeMotion(emptyList(), listOf(settings), twoPane = true))
        assertEquals(RouteMotion.BACK, routeMotion(listOf(settings), emptyList(), twoPane = true))
        assertEquals(RouteMotion.FORWARD, routeMotion(listOf(a), listOf(a, settings), twoPane = true))

        // Single pane is unchanged: forward in, back out.
        assertEquals(RouteMotion.FORWARD, routeMotion(emptyList(), listOf(a), twoPane = false))
        assertEquals(RouteMotion.FORWARD, routeMotion(listOf(a), listOf(a, c), twoPane = false))
        assertEquals(RouteMotion.BACK, routeMotion(listOf(a, c), listOf(a), twoPane = false))
        assertEquals(RouteMotion.BACK, routeMotion(listOf(a), emptyList(), twoPane = false))
    }

    @Test
    fun wideWindowsKeepReadablePanesAndGetTheExpandedRail() {
        assertEquals(NavigationStyle.BOTTOM_BAR, navigationStyle(599.dp))
        assertEquals(NavigationStyle.RAIL, navigationStyle(600.dp))
        assertEquals(NavigationStyle.RAIL, navigationStyle(1199.dp))
        assertEquals(NavigationStyle.EXPANDED_RAIL, navigationStyle(1200.dp))
        assertFalse(fitsTwoPanes(TwoPaneMinWidth - 1.dp))
        assertTrue(fitsTwoPanes(TwoPaneMinWidth))
        assertEquals(760.dp, TwoPaneMinWidth)
        assertFalse(fitsTwoPanes(740.dp))

        // A landscape phone beside the rail, then a desktop window.
        assertEquals(PaneLayout(0.dp, 340.dp, 340.dp), paneLayout(681.dp))
        assertEquals(PaneLayout(0.dp, 500.dp, 500.dp), paneLayout(1001.dp))
        // Both panes stop growing at the same width, and the pair stays centred.
        val wide = paneLayout(2301.dp)
        assertEquals(PaneLayout(550.dp, 600.dp, 600.dp), wide)
        assertEquals(1151.dp, wide.detailStart)
    }
    @Test
    fun voiceOffersASecondPaneBeforeAnEntryIsSelected() {
        assertFalse(usesTwoPanes(440.dp, 820.dp, Destination.VOICE, entryOpen = false))
        assertTrue(usesTwoPanes(900.dp, 560.dp, Destination.VOICE, entryOpen = false))
        assertTrue(usesTwoPanes(820.dp, 1050.dp, Destination.VOICE, entryOpen = false))
    }

    @Test
    fun ocrSplitsOnlyForAnEntryInWideLandscape() {
        assertFalse(usesTwoPanes(940.dp, 600.dp, Destination.OCR, entryOpen = false))
        assertTrue(usesTwoPanes(940.dp, 600.dp, Destination.OCR, entryOpen = true))
        assertFalse(usesTwoPanes(740.dp, 480.dp, Destination.OCR, entryOpen = true))
        assertFalse(usesTwoPanes(820.dp, 1050.dp, Destination.OCR, entryOpen = true))
    }

    @Test
    fun wordSheetPeekFitsTheAvailableHeight() {
        assertEquals(256.dp, wordSheetPeekHeight(700.dp))
        assertEquals(200.dp, wordSheetPeekHeight(200.dp))
        assertEquals(0.dp, wordSheetPeekHeight((-8).dp))
    }


    /** ENT-155: a page's sheet closes with the page; one that opened the page comes back with Back. */
    @Test
    fun poppingAPageClosesItsSheetAndRestoresTheOneItCameFrom() = runTest {
        val session = session()
        val passage = AnalysedPassage.empty("一", DictMode.MANDARIN, SegmentationMode.HANZI, 0L)
        session.openEntry(1)
        val sheet = WordSheetRequest("entry", passage, 0, DictMode.MANDARIN, nested = true, restoreOnBack = true)
        session.openWordSheet(sheet)
        session.openWordSheetEntry(sheet, 2)
        assertNull(session.wordSheet)
        session.openWordSheet(sheet.copy(owner = "entry-2"))

        assertTrue(session.popRoute(session.routes.last().key))
        assertEquals(listOf(1), session.entryIds())
        assertSame(sheet, session.wordSheet)
        assertTrue(session.popRoute(session.routes.last().key))
        assertNull(session.wordSheet)
    }

    /** ENT-161: a word of a lesson shows its choices, its own entry first, also when there is only one. */
    @Test
    fun aLessonWordShowsItsChoicesEvenAnOnlyOne() = runTest {
        // 好 is entries 3 (hǎo) and 4 (hào) of the fake dictionary, 我 entry 5, 我们 entry 6.
        fun word(text: String, own: Int) = SheetTerm(text, text, word = GrammarRun.Word(text, text, own.toString()))
        val dictionary = object : Dictionary by FakeDictionary() {
            override suspend fun grammarWordId(word: GrammarRun.Word): Int? = word.naturalKey?.toInt()
            override suspend fun englishTerm(term: String, script: Script): TermLookup = when (term) {
                "好" -> TermLookup(term, entryCards(listOf(3, 4), script), emptyList())
                "我们" -> TermLookup(term, entryCards(listOf(6), script), listOf(TermGroup("我", entryCards(listOf(5), script))))
                else -> TermLookup(term, entryCards(listOf(5), script), emptyList())
            }
        }
        val session = session { dictionary }
        session.openLesson("ao4j4x", "using-ba")
        val terms = listOf(word("好", 4), word("我们", 6), word("我", 5))

        assertEquals(listOf(4, 3), dictionary.lookupTerm(terms[0], Script.SIMPLIFIED).exact.map { it.id })
        assertTrue(session.openTerm("lesson", DictMode.MANDARIN, Script.SIMPLIFIED, terms, 1))
        assertEquals(1, session.wordSheet?.term?.index)
        assertEquals(1, session.routes.size)

        assertTrue(session.openTerm("lesson", DictMode.MANDARIN, Script.SIMPLIFIED, terms, 2))
        assertEquals(2, session.wordSheet?.term?.index)
        assertEquals(1, session.routes.size)
    }

    /** GLB-127: turning the phone moves a list page to another host; its tab and place come along until the page is closed. */
    @Test
    fun aListPageKeepsItsPlacesUntilItIsClosed() = runTest {
        val session = session()
        session.openHistory()
        val key = session.routes.single().key
        session.placesOf(key).tab = 1
        session.keepPlaces(session.liveRouteKeys())
        assertEquals(1, session.placesOf(key).tab)
        assertSame(session.placesOf(key).list(1), session.placesOf(key).list(1))
        session.popRoute(key)
        session.keepPlaces(session.liveRouteKeys())
        assertEquals(0, session.placesOf(key).tab)
    }

    /** TXT-040: on a phone the choices of a tapped word open over the page it is on, not behind it. */
    @Test
    fun theWordSheetLiesOverEveryPage() {
        val pages = listOf(PageLayer.DESTINATION, PageLayer.LIST, PageLayer.WORD, PageLayer.COVER)
        assertEquals(pages.sorted().distinct(), pages)
        assertTrue(PageLayer.WORD_SHEET > pages.max())
    }
}
