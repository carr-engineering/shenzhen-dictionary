package com.szdict.app

import com.szdict.app.benchmark.BenchmarkDriver
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.snap
import androidx.compose.runtime.State
import kotlin.math.roundToInt
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.IntState
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import com.szdict.app.feature.entry.routesOnceRead
import androidx.compose.ui.platform.LocalDensity
import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.kit.layoutWidth
import com.szdict.app.ui.kit.TextSizeAtMost
import com.szdict.app.ui.kit.WithTextSize
import com.szdict.app.feature.pronunciation.LocalPracticeStage
import com.szdict.app.feature.pronunciation.PracticeStage
import com.szdict.app.feature.pronunciation.needsPracticeStage
import com.szdict.app.ui.kit.LocalNoticePlace
import com.szdict.app.ui.kit.LocalPageLayers
import com.szdict.app.ui.kit.NoticePlace
import com.szdict.app.ui.kit.underNotices
import com.szdict.app.ui.kit.PageLayerHost
import com.szdict.app.ui.kit.PageLayers
import com.szdict.app.ui.kit.LocalTooltipHost
import com.szdict.app.ui.kit.TooltipHostState
import com.szdict.app.ui.kit.popupsKeepThePage
import com.szdict.app.ui.kit.moveTo
import com.szdict.app.ui.kit.orFade
import com.szdict.app.ui.kit.systemReducesMotion
import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.delay
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.szdict.app.feature.entry.EntryDetailScreen
import com.szdict.app.feature.handwriting.HandwritingSheet
import com.szdict.app.feature.hsk.HskScreen
import com.szdict.app.feature.ocr.OcrScreen
import com.szdict.app.feature.books.BookDetailsScreen
import com.szdict.app.feature.books.BookInbox
import com.szdict.app.feature.books.BookLibrary
import com.szdict.app.feature.books.BookReader
import com.szdict.app.feature.books.LibraryScreen
import com.szdict.app.feature.books.ReaderScreen
import com.szdict.app.feature.radicals.RadicalScreen
import com.szdict.app.feature.radicals.RadicalsScreen
import com.szdict.app.feature.reading.ReadingScreen
import com.szdict.app.feature.search.SearchScreen
import com.szdict.app.feature.settings.AttributionScreen
import com.szdict.app.feature.settings.PrivacyScreen
import com.szdict.app.feature.settings.SettingsScreen
import com.szdict.app.feature.voice.VoiceScreen
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.LocalStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.DisplayPrefs
import com.szdict.app.ui.kit.FloatingWordWindow
import com.szdict.app.ui.kit.IconMotionEase
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.LocalSession
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.LocalWordHover
import com.szdict.app.ui.kit.WordHoverOverlay
import com.szdict.app.ui.kit.WordHoverState
import com.szdict.app.ui.kit.WordSheet
import com.szdict.app.ui.kit.imeVisible
import com.szdict.app.ui.kit.startBarPadding
import com.szdict.app.ui.theme.AppearanceFadeHost
import com.szdict.app.ui.theme.DictionaryTheme
import com.szdict.app.ui.theme.BookPageTheme
import com.szdict.app.ui.theme.LocalDictionaryPalette

/**
 * App shell: theme, primary navigation (PROD-050), the list-detail layout (GLB-125), the detail
 * route stack host (ENT-010…), the word and handwriting sheets, and back precedence (PROD-056).
 */
@Composable
fun App(session: AppSession) {
    AppearanceFadeHost { AppContent(session) }
    BenchmarkDriver(session)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun AppContent(session: AppSession) {
    val settings by session.settings.collectAsState()
    val lang = settings.uiLanguage.resolve(session.env.systemLocaleTag())
    val strings = remember(lang) { AppStrings(lang) }
    val knowledge = com.szdict.core.api.DictMode.entries.map { session.desk.knowledge(it) }
    val prefs = remember(settings.passages, settings.toneColors, knowledge) { DisplayPrefs(knowledge = knowledge).with(settings.passages).copy(toneColors = settings.toneColors) }
    // A linked route renders in its own mode (PROD-057); the palette follows what is on screen.
    val visibleMode = session.routeMode()
    val hover = remember(session) { WordHoverState() }
    val tooltips = remember { if (popupsKeepThePage) null else TooltipHostState() }
    val layers = remember { if (popupsKeepThePage) null else PageLayers() }
    val noticePlace = remember { NoticePlace() }
    val stage = remember { PracticeStage() }
    DictionaryTheme(settings.themeMode, visibleMode) {
        WithTextSize(settings.textSize) { CompositionLocalProvider(
            LocalStrings provides strings, LocalDisplayPrefs provides prefs, LocalSession provides session, LocalWordHover provides hover,
            LocalReduceMotion provides systemReducesMotion(),
            LocalTooltipHost provides tooltips,
            LocalPageLayers provides layers,
            LocalNoticePlace provides noticePlace,
            LocalPracticeStage provides stage,
        ) { PageLayerHost(layers, tooltips) {
            val palette = LocalDictionaryPalette.current
            val lastPress = remember { arrayOfNulls<Offset>(1) }
            val watchPress = Modifier.pointerInput(session) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        // Before the texts hear of it: they ask whether the mouse itself moved.
                        event.changes.firstOrNull { it.type == PointerType.Mouse }?.let { hover.pointerAt(it.position) }
                        if (event.type != PointerEventType.Press) continue
                        val press = event.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                        lastPress[0] = press.position
                        session.wordLookupWithMouse = press.type == PointerType.Mouse
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg).then(watchPress).onPreviewKeyEvent { event ->
                if (session.wordSheet != null && event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    session.closeWordSheet()
                    true
                } else false
            }) {
                // Large text needs the room of a second pane: the breakpoints see a narrower window.
                val windowWidth = layoutWidth(maxWidth, LocalDensity.current.fontScale)
                val windowHeight = maxHeight
                val navigation = navigationStyle(windowWidth)
                val compact = navigation == NavigationStyle.BOTTOM_BAR
                val floatingWordChoices = fitsTwoPanes(windowWidth)
                // VOICE-122: what is practised has the whole of a window that is low.
                val onStage = needsPracticeStage(maxWidth, maxHeight)
                SideEffect { stage.wanted = onStage }
                val staged = session.wordSheet?.takeIf { onStage && it.practice != null }
                val floatingRequest = session.wordSheet?.takeIf { floatingWordChoices && staged == null }
                val bottomSheet = session.wordSheet?.takeUnless { floatingWordChoices || staged != null }
                val wordSheetOpen = bottomSheet != null
                val topRoute = session.routes.lastOrNull()
                // Whether the window can hold a side pane here; it is shown only while there is something to put in it.
                val twoPane = usesTwoPanes(windowWidth, windowHeight, session.destination, entryOpen = true) && session.routes.none { it.isBook }
                val sidePaneDestinations = remember(windowWidth, windowHeight) {
                    Destination.entries.filterTo(mutableSetOf()) {
                        usesTwoPanes(windowWidth, windowHeight, it, entryOpen = true)
                    }
                }
                val selectDestination: (Destination) -> Unit = { session.selectDestination(it, sidePaneDestinations) }
                val destinations = remember(session) {
                    navigationDestinations(session.env.voiceAvailable, session.env.settingsIsDestination, session.desk.keepsLearning)
                }
                var handwritingHeight by remember { mutableStateOf(0.dp) }
                if (!session.handwritingVisible) handwritingHeight = 0.dp
                val imeVisible = imeVisible()
                val fullScreenRoute = topRoute != null && (!twoPane || topRoute.isWord != true || session.routes.any { it.isList })
                // ENT-016: a page slides in over the bar, which stays as it was until the page covers it. Were it to leave
                // or come at that time, whatever slides would also grow or shrink, and seem to move at a slant.
                val barWanted = !imeVisible && !session.handwritingVisible && !wordSheetOpen
                val barBefore = remember { booleanArrayOf(barWanted) }
                if (!fullScreenRoute) barBefore[0] = barWanted
                var barCovered by remember { mutableStateOf(false) }
                LaunchedEffect(fullScreenRoute) {
                    barCovered = false
                    if (fullScreenRoute) {
                        delay(BarCoveredMillis)
                        barCovered = true   // back where it belongs when the page is closed
                    }
                }
                val showBottomBar = barBefore[0] || (fullScreenRoute && barCovered)
                val barHeight = remember { mutableIntStateOf(0) }

                // A route that covers the destination takes the focus away from it: no caret handle,
                // keyboard or handwriting sheet of a covered field survives or comes back (GLB-059).
                val focusManager = LocalFocusManager.current
                val softKeyboard = LocalSoftwareKeyboardController.current
                LaunchedEffect(fullScreenRoute) {
                    if (fullScreenRoute) {
                        focusManager.clearFocus(force = true)
                        softKeyboard?.hide()
                        session.handwritingVisible = false
                    }
                }

                LaunchedEffect(session.destination, topRoute?.key) { hover.clear() }
                // The radicals are not kept once closed: their lists, cards and places go, after the page has left the screen.
                val radicalsOpen = session.routes.any { it is DetailRoute.Radicals || it is DetailRoute.RadicalCharacters }
                LaunchedEffect(radicalsOpen) {
                    if (!radicalsOpen) {
                        delay(BarCoveredMillis + 500)
                        com.szdict.app.feature.radicals.RadicalsState.release()
                    }
                }
                // A book is open as long as its page is in the stack; words opened from it lie over it.
                val bookOpen = session.routes.any { it is DetailRoute.Book }
                LaunchedEffect(bookOpen) { if (!bookOpen) BookReader.closeOpen() }
                LaunchedEffect(session) { for (files in BookInbox.files) BookLibrary.of(session).add(files) }
                // Read once the first page stands, so that no page has to wait for it and grow (VOICE-120).
                LaunchedEffect(session) {
                    if (com.szdict.app.feature.pronunciation.PracticeHolder.of(session).available) {
                        delay(1_000)
                        com.szdict.app.feature.pronunciation.PronunciationData.load()
                    }
                }
                // The word sheet takes the bottom of the screen: an open keyboard or handwriting sheet
                // would cover it, so the field gives them up when a word is tapped.
                LaunchedEffect(wordSheetOpen, staged != null) {
                    if (wordSheetOpen || staged != null) {
                        focusManager.clearFocus(force = true)
                        softKeyboard?.hide()
                        session.handwritingVisible = false
                    }
                }

                // Back precedence, innermost first (PROD-056, ARCH-052). Later handlers win.
                BackHandler(enabled = session.routes.isNotEmpty()) { session.routes.lastOrNull()?.let { session.popRoute(it.key) } }
                BackHandler(enabled = session.destination == Destination.OCR && session.ocrReviewBack != null && session.routes.isEmpty()) {
                    session.ocrReviewBack?.invoke()
                }
                BackHandler(enabled = session.handwritingVisible) { session.handwritingVisible = false }
                // A sheet opened from another (a Chinese term of an English word) steps back to it, like its back arrow.
                BackHandler(enabled = session.wordSheet != null) {
                    session.wordSheet?.previous?.let { session.openWordSheet(it) } ?: session.closeWordSheet()
                }

                val covered = staged != null || stage.shown != null
                UnderPages(barHeight, if (covered) Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { } else Modifier, bar = {
                    // Never beside the rail: when the width leaves the compact class the bar is gone in
                    // that frame instead of animating out next to it.
                    if (compact) {
                        AnimatedVisibility(
                            showBottomBar,
                            if (fullScreenRoute) Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { } else Modifier,
                            enter = fadeIn() + expandVertically(), exit = shrinkVertically() + fadeOut(),
                        ) {
                            Box(Modifier.underNotices(!fullScreenRoute)) { AppBottomBar(destinations, session.destination, selectDestination) }
                        }
                    }
                }) {
                    Row(Modifier.fillMaxSize()) {
                        // An open book has the whole window, also under a word opened from it (TXT-130).
                        val railShown = navigation != NavigationStyle.BOTTOM_BAR && !bookOpen
                        val still = LocalReduceMotion.current
                        AnimatedVisibility(
                            railShown,
                            enter = if (still) EnterTransition.None else expandHorizontally(tween(220), expandFrom = Alignment.End),
                            exit = if (still) ExitTransition.None else shrinkHorizontally(tween(220), shrinkTowards = Alignment.End),
                        ) {
                            if (navigation == NavigationStyle.EXPANDED_RAIL) AppExpandedRail(destinations, session.destination, selectDestination)
                            else AppRail(destinations, session.destination, selectDestination)
                        }
                        // Side insets (a camera column beside a portrait screen, a side navigation bar) are
                        // kept clear here once for every page: the rail already pads the start side. Both sides count
                        // as used from here on, or a page's top bar would clear the rail's side a second time.
                        val sideInsets = if (!railShown) WindowInsetsSides.Horizontal else WindowInsetsSides.End
                        // A page that fills the window still colours them (GLB-071).
                        val pageEdges = WindowInsets.safeDrawing.only(sideInsets).asPaddingValues()
                        BoxWithConstraints(
                            Modifier.weight(1f).fillMaxHeight()
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(sideInsets))
                                .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                        ) {
                            val destinationStates = rememberSaveableStateHolder()
                            val routeStates = rememberSaveableStateHolder()
                            // Only permanently removed visits lose their saved tabs and scroll.
                            val liveRoutes = session.liveRouteKeys()
                            val knownRoutes = remember { HashSet<Long>() }
                            SideEffect {
                                (knownRoutes - liveRoutes).forEach { routeStates.removeState("route-$it"); routeStates.removeState("list-$it") }
                                knownRoutes.clear()
                                knownRoutes.addAll(liveRoutes)
                                session.keepPlaces(liveRoutes)
                            }
                            val current = DestinationLayoutState(
                                session.routes.toList(), bottomSheet, handwritingHeight, session.dataGeneration,
                            )
                            AnimatedContent(
                                targetState = session.destination,
                                transitionSpec = { destinationFade() },
                                modifier = Modifier.fillMaxSize(),
                                label = "destination",
                            ) { destination ->
                                val active = destination == session.destination
                                // A departing destination keeps its last layout until the fade ends,
                                // including its entry detail and any open bottom sheet.
                                val last = remember { arrayOf(current) }
                                val layout = if (active) current else last[0]
                                SideEffect { if (active) last[0] = current }
                                DestinationContent(
                                    session, destination, layout, active, windowWidth, windowHeight,
                                    destinationStates, routeStates, barHeight, pageEdges,
                                )
                            }
                            // "Switch to keyboard" in the handwriting sheet: the platform input session restarts
                            // when the interceptor changes, so the keyboard is shown once it has.
                            val keyboardForRequest = LocalSoftwareKeyboardController.current
                            LaunchedEffect(session.keyboardRequest) {
                                if (session.keyboardRequest == 0) return@LaunchedEffect
                                withFrameNanos { }
                                withFrameNanos { }
                                keyboardForRequest?.show()
                            }
                            val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
                            val heightBelowStatusBar = (maxHeight - safeTop).coerceAtLeast(0.dp)
                            // Leave room for the search field and its margins, even on short landscape screens.
                            val handwritingMaxHeight = minOf(heightBelowStatusBar * 0.7f, heightBelowStatusBar - 80.dp).coerceAtLeast(0.dp)
                            androidx.compose.animation.AnimatedVisibility(
                                visible = session.handwritingVisible,
                                enter = slideInVertically { it }.orFade(),
                                exit = slideOutVertically { it }.orFade(),
                                modifier = Modifier.align(Alignment.BottomCenter).heightIn(max = handwritingMaxHeight),
                            ) {
                                HandwritingSheet(session, portrait = maxHeight > maxWidth, onVisibleHeight = { handwritingHeight = it })
                            }
                        }
                    }
                }
                // Over the pages, and under the choices for a word opened from it.
                val closeStaged = { session.wordSheet?.previous?.let { session.openWordSheet(it) } ?: session.closeWordSheet() }
                AnimatedContent(covered, Modifier.fillMaxSize(), { fadeIn(tween(160)) togetherWith fadeOut(tween(160)) }, label = "practice") { open ->
                    if (open) {
                        // What it shows stays while it fades.
                        val last = remember { arrayOfNulls<@Composable () -> Unit>(1) }
                        val now: (@Composable () -> Unit)? = staged?.let { request -> { com.szdict.app.feature.pronunciation.PracticeSheetStage(session, request.practice!!, closeStaged) } } ?: stage.shown
                        if (now != null) last[0] = now
                        last[0]?.invoke()
                    }
                }
                // A word tapped in a book opens in the book's colours (SET-040).
                val bookPage = session.bookLook(settings).takeIf { topRoute is DetailRoute.Book }
                val handoff = if (floatingRequest != null) {
                    remember(session) {
                        if (session.wordLookupWithMouse) hover.handoff(floatingRequest, settings.script(floatingRequest.mode)) else null
                    }
                } else null
                val pinnedBounds = if (floatingRequest != null) {
                    var bounds by remember { mutableStateOf<Rect?>(null) }
                    BookPageTheme(bookPage) {
                        FloatingWordWindow(
                            session, floatingRequest, handoff, lastPress[0],
                            onBounds = { bounds = it }, modifier = Modifier.matchParentSize(),
                        )
                    }
                    bounds
                } else null
                BookPageTheme(bookPage) {
                    WordHoverOverlay(session, hover, handoff, pinnedBounds, Modifier.matchParentSize())
                    com.szdict.app.feature.books.VoiceOfferDialog(session)
                }
                // Material's host shows and announces the notice; it stays for the short toast time (2 s),
                // longer where accessibility settings ask for more time.
                val snackbars = remember { SnackbarHostState() }
                val notice = session.notice
                val accessibility = LocalAccessibilityManager.current
                LaunchedEffect(notice) {
                    if (notice == null) return@LaunchedEffect
                    val showing = launch {
                        val answer = snackbars.showSnackbar(strings.text(notice.key, *notice.arguments.toTypedArray()), notice.action?.let { strings.text(it) }, duration = SnackbarDuration.Indefinite)
                        if (answer == androidx.compose.material3.SnackbarResult.ActionPerformed) { notice.onAction(); session.noticeShown(notice) }
                    }
                    val time = if (notice.action == null) NoticeMillis else ActionMillis
                    delay(accessibility?.calculateRecommendedTimeoutMillis(time, containsText = true, containsControls = notice.action != null) ?: time)
                    showing.cancel()
                    session.noticeShown(notice)
                }
                // Composed from the first notice on: the host builds Material's texts in every language it
                // knows, which the Web would compile and run at each start.
                var noticed by remember { mutableStateOf(false) }
                if (notice != null) SideEffect { noticed = true }
                // GLB-079: at the bottom, above the bar, the keyboard and what else stands there.
                if (noticed || notice != null) {
                    val insets = maxOf(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(), WindowInsets.ime.asPaddingValues().calculateBottomPadding())
                    val feet = with(LocalDensity.current) { noticePlace.height.toDp() }
                    SnackbarHost(
                        snackbars,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = maxOf(insets, feet, handwritingHeight).coerceAtMost(maxHeight * .7f) + 8.dp)
                            .padding(horizontal = 16.dp)
                            .widthIn(max = 420.dp),
                    ) { Snackbar(it) }
                }
                com.szdict.app.ui.kit.WordMarkSheets(session)
            }
        } } }
    }
}

/** How long a window notice stays: Android's short toast time. */
private const val NoticeMillis = 2_000L
/** With something to tap in it. */
private const val ActionMillis = 6_000L

private data class DestinationLayoutState(
    val routes: List<DetailRoute>,
    val wordSheet: WordSheetRequest?,
    val handwritingHeight: Dp,
    val generation: Int,
)

/** The full layout fades as a unit when changing primary destination. */
@Composable
private fun BoxWithConstraintsScope.DestinationContent(
    session: AppSession,
    destination: Destination,
    layout: DestinationLayoutState,
    active: Boolean,
    windowWidth: Dp,
    windowHeight: Dp,
    destinationStates: SaveableStateHolder,
    routeStates: SaveableStateHolder,
    barHeight: IntState,
    pageEdges: PaddingValues,
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val contentWidth = maxWidth
    val contentPx = constraints.maxWidth
    val panes = paneLayout(contentWidth)
    val isOcr = destination == Destination.OCR
    val wordSheetOpen = layout.wordSheet != null
    val topRoute = layout.routes.lastOrNull()
    // The window can hold a side pane here; it opens once there is a word to put in it, and closes with the last one.
    val twoPane = usesTwoPanes(windowWidth, windowHeight, destination, entryOpen = true) && layout.routes.none { it.isBook }
    val fullScreenRoute = topRoute != null && (!twoPane || topRoute.isWord != true || layout.routes.any { it.isList })
    // What the page hosts show: the stack, once the page opened last has been read.
    val routes = routesOnceRead(session, layout.routes)
    val lists = listPanes(routes, wide = fitsTwoPanes(windowWidth))
    // The word the destination's own side pane holds stays while pages of other kinds lie over it: HSK, radicals, pronunciation, settings.
    val destinationWord = destinationWord(routes)
    val sideWanted = twoPane && destinationWord != null
    // How far the side pane has opened: beside the destination's page, and beside an open list page.
    val destinationOpen = sidePaneOpening(sideWanted, twoPane)
    val listOpen = sidePaneOpening(lists?.beside != null, fitsTwoPanes(windowWidth))
    var wordSheetHeight by remember { mutableStateOf(0.dp) }
    if (!wordSheetOpen) wordSheetHeight = 0.dp
    // GLB-077: routes settled over the whole screen; the screen beneath them is then not drawn.
    var coveringRoutes by remember { mutableIntStateOf(0) }
    val sheetInset = maxOf(layout.handwritingHeight, wordSheetHeight)
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp
    val sheetMaxHeight = maxHeight - topInset
    val imageSheetInset = if (isOcr && wordSheetOpen && !fullScreenRoute) {
        wordSheetPeekHeight(sheetMaxHeight)
    } else 0.dp
    val hidden = Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { }
    val outgoing = if (active) Modifier else hidden.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalSheetInset provides sheetInset, LocalPageRoom provides PageRoom(contentWidth, sideWanted)) {
            // The page has the whole width until a word opens beside it.
            Box(
                Modifier.fillMaxSize().above(barHeight).then(outgoing).then(if (fullScreenRoute) hidden else Modifier)
                    .paneDivider(palette.border, panes) { destinationOpen.value }
                    .drawWithContent { if (!(fullScreenRoute && coveringRoutes > 0)) drawContent() },
            ) {
                Box(Modifier.fillMaxSize().listPane(panes) { destinationOpen.value }) {
                    destinationStates.SaveableStateProvider("dest-$destination-${layout.generation}") {
                        when (destination) {
                            Destination.SEARCH -> SearchScreen(session, twoPane)
                            Destination.OCR -> OcrScreen(session, imageSheetInset = imageSheetInset, detailBesideImage = twoPane && topRoute?.isWord == true && !fullScreenRoute)
                            Destination.VOICE -> VoiceScreen(session, active = active)
                            Destination.READING -> ReadingScreen(session)
                            Destination.CARDS -> com.szdict.app.feature.cards.CardsScreen(session)
                            Destination.SETTINGS -> SettingsScreen(session, onBack = null)
                        }
                    }
                }
            }
        }
        StatusBarScrim(Modifier.align(Alignment.TopCenter))
        // Two hosts: the side pane's page, and a page that covers the window. A page that covers leaves the word beside it as it is.
        val top = routes.lastOrNull()
        val listPage = lists?.list?.key
        val besidePage = lists?.beside?.key
        // A window with one pane at a time keeps to one host, as pages slide over each other: a page that leaves must stay on the
        // same layer as the one that arrives, or the leaving one is drawn over it.
        val single = !twoPane && lists == null
        val cover = if (single) null else top?.takeIf { !it.isWord && it.key != listPage && it.key != besidePage }
        val sideRoute = when {
            single -> top
            top == null -> null
            top.isWord || top.key == besidePage -> top
            twoPane -> destinationWord
            else -> null
        }
        // The host stays in the same composition across a resize and while the last entry fades out.
        val lastSide = remember { arrayOfNulls<DetailRoute>(1) }
        if (sideRoute != null) lastSide[0] = sideRoute
        val hostRoute = sideRoute ?: lastSide[0]
        val homes = remember { PageHomes() }
        val sideBySide = twoPane || lists != null
        val sidePane = sideBySide && (hostRoute == null || hostRoute.isWord || (lists != null && hostRoute.isList))
        // Above the list page when it was opened from it; under it while it only stays beneath (it leaves first).
        val aboveList = sideRoute != null && (lists == null || sideRoute.key == top?.key)
        var sideAbove by remember { mutableStateOf(aboveList) }
        LaunchedEffect(aboveList, lists == null) {
            if (aboveList && lists == null) delay(PaneMillis + 40L)
            sideAbove = aboveList
        }
        CompositionLocalProvider(LocalSheetInset provides sheetInset) {
            ListHost(
                session, lists, routes, routeStates, panes, listOpen, pageEdges, onCover = { coveringRoutes += it },
                Modifier.fillMaxSize().zIndex(PageLayer.LIST).then(if (lists != null) outgoing else Modifier),
            )
            // The side pane comes from the right edge as the list page gives it room, and goes back there.
            val sideOpen = if (lists?.beside != null) listOpen else destinationOpen
            val dividerWidth = with(LocalDensity.current) { PaneDivider.roundToPx() }
            DetailHost(
                session, routes, lists?.list, sideRoute, routeStates, homes, sideBySide, edges = if (sidePane) PaddingValues() else pageEdges,
                onCover = { if (!sidePane) coveringRoutes += it },
                (if (sidePane) Modifier.align(Alignment.TopStart)
                    .offset { IntOffset(listSpan(panes, contentPx, sideOpen.value).end + dividerWidth, 0) }
                    .width(panes.detail).fillMaxHeight()
                else Modifier.fillMaxSize()).zIndex(if (sideAbove || single) PageLayer.WORD else PageLayer.DESTINATION)
                    .then(if (cover != null) hidden else Modifier).then(if (sideRoute != null) outgoing else Modifier),
            )
            DetailHost(
                session, routes, null, cover, routeStates, homes, false, edges = pageEdges, onCover = { coveringRoutes += it },
                Modifier.fillMaxSize().zIndex(PageLayer.COVER).then(if (cover != null) outgoing else Modifier),
            )
        }
        val settings by session.settings.collectAsState()
        // What lies over an open book has the colours of its page (SET-040).
        val bookPage = session.bookLook(settings).takeIf { topRoute is DetailRoute.Book }
        layout.wordSheet?.let { request ->
            BookPageTheme(bookPage) {
                WordSheet(
                    session = session,
                    request = request,
                    maxHeight = sheetMaxHeight,
                    onVisibleHeight = { wordSheetHeight = it },
                    modifier = Modifier.align(Alignment.BottomCenter).zIndex(PageLayer.WORD_SHEET).then(outgoing),
                )
            }
        }
    }
}

/** The bottom [bar] with everything else over it: [height] tells what should end above it ([above]); pages cover it. */
@Composable
private fun UnderPages(height: MutableIntState, modifier: Modifier, bar: @Composable () -> Unit, pages: @Composable () -> Unit) {
    Layout(listOf(bar, pages), modifier.fillMaxSize()) { (bars, contents), constraints ->
        val shown = bars.map { it.measure(constraints.copy(minHeight = 0)) }
        height.intValue = shown.maxOfOrNull { it.height } ?: 0
        val over = contents.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            shown.forEach { it.place(0, constraints.maxHeight - it.height) }
            over.forEach { it.place(0, 0) }
        }
    }
}

private fun Modifier.above(bar: IntState) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.offset(vertical = -bar.intValue))
    layout(placeable.width, placeable.height + bar.intValue) { placeable.place(0, 0) }
}

/** How far the side pane has opened, 0 to 1: it comes when [wanted] and goes when it is not; where the window changed ([windowKey]) it is there at once. */
@Composable
private fun sidePaneOpening(wanted: Boolean, windowKey: Any): State<Float> {
    val still = LocalReduceMotion.current
    val before = remember { arrayOf(windowKey) }
    val jump = still || before[0] != windowKey
    before[0] = windowKey
    return animateFloatAsState(if (wanted) 1f else 0f, if (jump) snap() else tween(PaneMillis), label = "side pane")
}

private const val PaneMillis = 220

/** Where the list page stands, in pixels, while the side pane is [open] (0 to 1): the whole width at 0, its share of the pair at 1. */
private class ListSpan(val start: Int, val width: Int) { val end: Int get() = start + width }

private fun Density.listSpan(panes: PaneLayout, full: Int, open: Float) =
    ListSpan((panes.start.toPx() * open).roundToInt(), lerp(full.toFloat(), panes.list.toPx(), open).roundToInt())

/** The list page in its place beside the side pane; read as the pane opens, so that only the layout runs again. */
private fun Modifier.listPane(panes: PaneLayout, open: () -> Float) = layout { measurable, constraints ->
    val span = listSpan(panes, constraints.maxWidth, open())
    val placeable = measurable.measure(Constraints(span.width, span.width, constraints.minHeight, constraints.maxHeight))
    layout(constraints.maxWidth, placeable.height) { placeable.place(span.start, 0) }
}

/** The hairline between the list page and the side pane, while the pane is open. */
private fun Modifier.paneDivider(color: Color, panes: PaneLayout, open: () -> Float) = drawBehind {
    val f = open()
    if (f > 0f) drawRect(color, Offset(listSpan(panes, size.width.roundToInt(), f).end.toFloat(), 0f), Size(PaneDivider.toPx(), size.height))
}

/** After this a page has covered the bar, also one that waited for its entry (ENT-017). */
private const val BarCoveredMillis = 500L

private val RouteMotion.slides get() = this == RouteMotion.FORWARD || this == RouteMotion.BACK

private fun RouteMotion.reduced(reduce: Boolean) = if (reduce && this != RouteMotion.NONE) RouteMotion.FADE else this

/** How one page follows another (ENT-016); [depth]: how high the arriving one is on the stack. */
private fun pageChange(
    motion: RouteMotion,
    across: Int,
    depth: Int,
    /** [ListHost]: the list page; otherwise the side pane. */
    inList: Boolean = false,
    /** The distance between the places of the two panes, in pixels. */
    place: Int = 0,
): androidx.compose.animation.ContentTransform = when (motion) {
    // Forward slides in from the trailing edge; back mirrors.
    RouteMotion.FORWARD -> slideInHorizontally(tween(220)) { it + across } togetherWith slideOutHorizontally(tween(220)) { -it / 8 }
    RouteMotion.BACK -> slideInHorizontally(tween(220)) { -it / 8 } togetherWith slideOutHorizontally(tween(220)) { it + across }
    // A selection in the list, or closing it: the side pane changes quietly in place.
    RouteMotion.FADE -> fadeIn(tween(200)) togetherWith fadeOut(tween(200))
    RouteMotion.NONE -> EnterTransition.None togetherWith ExitTransition.None
    // The panes move over by one place, each page fading as it goes and the one that takes its place fading in, so that
    // nothing jumps: the page that stood beside the list glides to the list's place while it changes into the list's copy of it
    // (its header differs), and the word comes in at the right.
    RouteMotion.SHIFT_FORWARD ->
        if (inList) (slideInHorizontally(tween(PaneMillis)) { place } + fadeIn(tween(PaneMillis))) togetherWith
            (slideOutHorizontally(tween(PaneMillis)) { -place } + fadeOut(tween(PaneMillis)))
        else slideInHorizontally(tween(PaneMillis)) { it + across } togetherWith fadeOut(tween(PaneMillis))
    // And the other way: the list's page glides to the side pane as it changes into that pane's copy of it.
    RouteMotion.SHIFT_BACK ->
        if (inList) (slideInHorizontally(tween(PaneMillis)) { -place } + fadeIn(tween(PaneMillis))) togetherWith
            (slideOutHorizontally(tween(PaneMillis)) { place } + fadeOut(tween(PaneMillis)))
        else fadeIn(tween(PaneMillis)) togetherWith slideOutHorizontally(tween(PaneMillis)) { it + across }
}.apply { targetContentZIndex = depth.toFloat() }

/** A page of the stack: solid, to touches too, with a shadow at its edge while it slides. [onCover] hears of it while it is settled. */
@Composable
private fun androidx.compose.animation.AnimatedVisibilityScope.PageFrame(
    edge: Shape,
    slides: Boolean,
    onCover: (Int) -> Unit,
    look: com.szdict.core.api.BookLook? = null,
    content: @Composable () -> Unit,
) {
    // A route covers the screen only while it is settled: not while it arrives or leaves,
    // when what lies beneath can be seen beside it, or through it where it fades.
    val settled = transition.currentState == EnterExitState.Visible && transition.targetState == EnterExitState.Visible
    DisposableEffect(settled) {
        if (settled) onCover(1)
        onDispose { if (settled) onCover(-1) }
    }
    Box(
        // Its edge has a shadow while it slides: two pages of the same colour would run into each other.
        Modifier.fillMaxSize().graphicsLayer { shape = edge; shadowElevation = if (slides && !settled) 12.dp.toPx() else 0f }
            .pointerInput(Unit) { },
        contentAlignment = Alignment.TopCenter,
    ) {
        BookPageTheme(look) { Box(Modifier.matchParentSize().background(LocalDictionaryPalette.current.bg, edge)) }
        content()
        // Each page brings its own and takes it along when it slides: one for all would have the colour of
        // an open book over the page beside it, and the app's over a book that leaves.
        BookPageTheme(look) { StatusBarScrim() }
    }
}

/** The width by which a page that slides must travel further, and its outline, where its colour goes on under the [edges]. */
@Composable
private fun pageEdge(edges: PaddingValues): Pair<Int, Shape> {
    val direction = LocalLayoutDirection.current
    val left = edges.calculateLeftPadding(direction)
    val right = edges.calculateRightPadding(direction)
    return with(LocalDensity.current) { (left + right).roundToPx() } to remember(left, right) { WiderRectangle(left, right) }
}

/** The list page of a wide window (GLB-127), over the destination: as wide as the window, or beside what was opened from it. */
@Composable
private fun ListHost(
    session: AppSession,
    lists: ListPanes?,
    routes: List<DetailRoute>,
    stateHolder: SaveableStateHolder,
    panes: PaneLayout,
    /** How far the side pane has opened beside the page. */
    open: State<Float>,
    edges: PaddingValues,
    onCover: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDictionaryPalette.current
    val (across, edge) = pageEdge(edges)
    val previous = remember { arrayOf(routes) }
    val before = remember { arrayOf(lists?.list?.key) }
    val stood = remember { arrayOf(lists) }
    val motion = remember { arrayOf(RouteMotion.FORWARD) }
    if (routes.map { it.key } != previous[0].map { it.key }) {
        val was = stood[0]
        motion[0] = when {
            // What stood beside the list takes its place, or the list's page goes beside what it opened.
            lists != null && was != null && was.beside?.key == lists.list.key -> RouteMotion.SHIFT_FORWARD
            lists != null && was != null && lists.beside?.key == was.list.key -> RouteMotion.SHIFT_BACK
            else -> routeMotion(previous[0], routes, twoPane = false)
        }
        previous[0] = routes
    } else if (lists?.list?.key != before[0]) motion[0] = RouteMotion.NONE // The window was turned or resized: the page was there already.
    before[0] = lists?.list?.key
    stood[0] = lists
    val reduceMotion = LocalReduceMotion.current
    val place = with(LocalDensity.current) { (panes.list + PaneDivider).roundToPx() }
    AnimatedContent(
        targetState = lists?.list,
        contentKey = { it?.key ?: 0L },
        transitionSpec = {
            pageChange(motion[0].reduced(reduceMotion), across, routes.indexOfFirst { it.key == targetState?.key } + 1, inList = true, place = place).using(null)
        },
        modifier = modifier.clip(edge),
        label = "lists",
    ) { list ->
        if (list == null) { Box(Modifier.fillMaxSize()); return@AnimatedContent }
        stateHolder.SaveableStateProvider("list-${list.key}") {
            // A page that leaves keeps its place.
            val held = remember { floatArrayOf(0f) }
            val current = lists?.list?.key == list.key
            val opened = { if (current) open.value.also { held[0] = it } else held[0] }
            PageFrame(edge, slides = !reduceMotion && motion[0].slides, onCover) {
                Box(Modifier.fillMaxSize().paneDivider(palette.border, panes, opened)) {
                    Box(Modifier.fillMaxSize().listPane(panes, opened)) {
                        ListPage(session, list, besideList = false) { session.leaveList(list.key) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListPage(session: AppSession, route: DetailRoute, besideList: Boolean, onBack: () -> Unit) {
    when (route) {
        is DetailRoute.Hsk -> HskScreen(session, route, onBack)
        is DetailRoute.Radicals -> RadicalsScreen(session, route, onBack)
        is DetailRoute.History -> com.szdict.app.feature.history.HistoryScreen(session, route, onBack)
        is DetailRoute.RadicalCharacters -> RadicalScreen(session, route, onBack, beside = besideList)
        is DetailRoute.Saved -> com.szdict.app.feature.saved.SavedScreen(session, route, onBack)
        is DetailRoute.SavedListPage -> com.szdict.app.feature.saved.SavedListScreen(session, route, onBack)
        else -> {}
    }
}

/**
 * Which host each page is in. A page belongs to one host at a time: in two, even for one frame, its saved state would be there twice,
 * which ends the app, and the second would not have its scroll position and choices (GLB-050).
 */
@Stable
private class PageHomes {
    private val homes = mutableStateMapOf<Long, Any>()
    private val wanted = mutableStateMapOf<Any, Long>()
    fun want(host: Any, page: Long?) { if (page == null) wanted.remove(host) else if (wanted[host] != page) wanted[host] = page }
    fun wantedElsewhere(page: Long, host: Any): Boolean = wanted.any { it.value == page && it.key !== host }
    fun free(page: Long, host: Any): Boolean = homes[page].let { it == null || it === host }
    fun enter(page: Long, host: Any) { homes[page] = host }
    fun leave(page: Long, host: Any) { if (homes[page] === host) homes.remove(page) }
}

/**
 * Hosts the detail stack: the top route, over the whole screen in single-pane and for the
 * Settings-family routes, over the side pane for entries in two-pane (the caller sizes it). What a page shows
 * keeps clear of the [edges] at its sides, a camera column for one; its colour goes on under them.
 */
@Composable
private fun DetailHost(
    session: AppSession,
    routes: List<DetailRoute>,
    /** The page of [routes] that [ListHost] shows, under this host or beside it. */
    list: DetailRoute?,
    /** The page this host shows. */
    shown: DetailRoute?,
    stateHolder: SaveableStateHolder,
    homes: PageHomes,
    twoPane: Boolean,
    edges: PaddingValues,
    onCover: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val previous = remember { arrayOf(routes) }
    val listBefore = remember { booleanArrayOf(list != null) }
    val listKeyBefore = remember { arrayOf(list?.key) }
    val before = remember { arrayOf(shown?.key) }
    val shownBefore = remember { arrayOf(shown) }
    val motion = remember { arrayOf(RouteMotion.FORWARD) }
    if (routes.map { it.key } != previous[0].map { it.key }) {
        val old = shownBefore[0]
        // Whether a page belongs in the side pane: a word, a page of the list, or nothing yet.
        fun beside(route: DetailRoute?) = route == null || route.isWord || (list != null && route.isList)
        motion[0] = when {
            // The panes move over: what stood beside the list takes its place, or the reverse (radicals and their characters).
            list != null && listKeyBefore[0] != null && list.key != listKeyBefore[0] && old?.key == list.key -> RouteMotion.SHIFT_FORWARD
            list != null && listKeyBefore[0] != null && list.key != listKeyBefore[0] && shown?.key == listKeyBefore[0] -> RouteMotion.SHIFT_BACK
            // A list that comes or goes does the sliding.
            (list != null) != listBefore[0] -> RouteMotion.FADE
            // The side pane itself slides in and out as its first page comes and its last one goes: the page stays in it.
            twoPane && (old == null || shown == null) && beside(old) && beside(shown) -> RouteMotion.FADE
            else -> routeMotion(previous[0], routes, twoPane)
        }
        previous[0] = routes
        listBefore[0] = list != null
    } else if (shown?.key != before[0]) {
        motion[0] = RouteMotion.NONE
        listBefore[0] = list != null
    }
    before[0] = shown?.key
    shownBefore[0] = shown
    listKeyBefore[0] = list?.key
    val reduceMotion = LocalReduceMotion.current
    val (across, edgeToEdge) = pageEdge(edges)
    val host = remember { Any() }
    SideEffect { homes.want(host, shown?.key) }
    DisposableEffect(host) { onDispose { homes.want(host, null) } }
    AnimatedContent(
        targetState = shown,
        contentKey = { it?.key ?: 0L },
        transitionSpec = {
            // The page higher on the stack is on top, also while it leaves: without the index the page that comes
            // back would be drawn over it. Sliding pages are solid, or their texts would mix.
            // GLB-085: a cross-fade in place of every slide.
            pageChange(motion[0].reduced(reduceMotion), across, routes.size)
                // The host has the size it is given. Animating it moved a leaving page up while the bottom bar came back.
                .using(null)
        },
        modifier = modifier.clip(edgeToEdge),
    ) { route ->
        when (route) {
            // Same size as a route, so the host never animates its size; touches pass through it.
            null -> Box(Modifier.fillMaxSize())
            // Turning the phone hands a page to the other host: this one lets go of it at once, and that one waits until it has.
            else -> if (route.key != shown?.key && homes.wantedElsewhere(route.key, host) || !homes.free(route.key, host)) Box(Modifier.fillMaxSize())
            else stateHolder.SaveableStateProvider("route-${route.key}") {
                DisposableEffect(route.key) { homes.enter(route.key, host); onDispose { homes.leave(route.key, host) } }
                // What a page saves is filed under the place of its calls in the composition, which differs between the hosts; in a
                // movable content that place begins at the content itself, so either host finds what the other saved.
                val page = remember { movableContentOf<@Composable () -> Unit> { it() } }
                page {
                    // Nothing reaches the screen it covers. Over the whole of a wide window it keeps the readable width, centred (GLB-067).
                    val settings by session.settings.collectAsState()
                    val look = session.bookLook(settings).takeIf { route is DetailRoute.Book }
                    PageFrame(edgeToEdge, slides = !reduceMotion && motion[0].slides, onCover, look) {
                        Box(if (route.fillsWindow) Modifier.fillMaxSize() else Modifier.widthIn(max = ReadablePaneWidth).fillMaxSize()) {
                            val onBack = { session.popRoute(route.key); Unit }
                            when (route) {
                                is DetailRoute.Entry -> EntryDetailScreen(session, route, twoPane, onBack, onClose = session::closeDetail)
                                is DetailRoute.English -> com.szdict.app.feature.english.EnglishEntryScreen(session, route, twoPane, onBack, onClose = session::closeDetail)
                                is DetailRoute.Lesson -> com.szdict.app.feature.grammar.LessonScreen(session, route, twoPane, onBack, onClose = session::closeDetail)
                                is DetailRoute.SettingsRoute -> SettingsScreen(session, onBack)
                                is DetailRoute.Privacy -> PrivacyScreen(session, onBack)
                                is DetailRoute.Attribution -> AttributionScreen(session, onBack)
                                is DetailRoute.Library -> LibraryScreen(session, onBack)
                                is DetailRoute.Book -> ReaderScreen(session, route.file, onBack)
                                is DetailRoute.BookWords ->
                                    if (route.page == WordsPage.DONE) com.szdict.app.feature.books.ChapterDoneScreen(session, onBack)
                                    else if (route.page == WordsPage.EXPORT) com.szdict.app.feature.books.WordExportScreen(session, route.file, onBack)
                                    else com.szdict.app.feature.books.WordsScreen(session, route.file, list = route.page == WordsPage.LIST, onBack)
                                is DetailRoute.BookDetails -> BookDetailsScreen(session, route.file, onBack)
                                is DetailRoute.Pronunciation -> com.szdict.app.feature.pronunciation.PronunciationScreen(session, route, onBack)
                                is DetailRoute.Cards -> com.szdict.app.feature.cards.RoundScreen(session, route, onBack)
                                is DetailRoute.CardSettings -> com.szdict.app.feature.cards.CardSettingsScreen(session, route, onBack)
                                is DetailRoute.DeckWords -> com.szdict.app.feature.cards.DeckWordsScreen(session, route, onBack)
                                is DetailRoute.Hsk, is DetailRoute.Radicals, is DetailRoute.RadicalCharacters, is DetailRoute.History, is DetailRoute.Saved, is DetailRoute.SavedListPage -> ListPage(session, route, besideList = twoPane, onBack)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The bounds with [left] and [right] added outside them. */
private class WiderRectangle(private val left: Dp, private val right: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        with(density) { Outline.Rectangle(Rect(-left.toPx(), 0f, size.width + right.toPx(), size.height)) }
}

/** GLB-071: a gradient scrim keeps content legible beneath the transparent status bar. */
@Composable
private fun StatusBarScrim(modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(modifier.fillMaxWidth().height(top + 12.dp).background(Brush.verticalGradient(listOf(palette.bg, palette.bg.copy(alpha = 0f)))))
}

/** The destinations of the bar and rails, in order: Voice only where there is a recogniser, the flashcards only where the user's words are kept, Settings only where it is one. */
fun navigationDestinations(voiceAvailable: Boolean, settingsIsDestination: Boolean, flashcards: Boolean): List<Destination> =
    Destination.entries.filter {
        (it != Destination.VOICE || voiceAvailable) && (it != Destination.SETTINGS || settingsIsDestination) && (it != Destination.CARDS || flashcards)
    }

/** Fade through between destinations: the old one out, then the new one in, no movement (~150 ms). */
/** Outlined when unselected, filled when selected. */
private fun icon(destination: Destination, selected: Boolean): ImageVector = when (destination) {
    Destination.SEARCH -> if (selected) Icons.Filled.Search else Icons.Outlined.Search
    Destination.OCR -> if (selected) Icons.Filled.CameraAlt else Icons.Outlined.CameraAlt
    Destination.VOICE -> if (selected) Icons.Filled.Subtitles else Icons.Outlined.Subtitles
    Destination.READING -> if (selected) Icons.AutoMirrored.Filled.MenuBook else Icons.AutoMirrored.Outlined.MenuBook
    Destination.CARDS -> if (selected) Icons.Filled.Style else Icons.Outlined.Style
    Destination.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
}

private fun label(destination: Destination): String = when (destination) {
    Destination.SEARCH -> "Search"
    Destination.OCR -> "OCR"
    Destination.VOICE -> "Subtitles"
    Destination.READING -> "Reading"
    Destination.CARDS -> "Flashcards"
    Destination.SETTINGS -> "Settings"
}

@Composable
private fun AppBottomBar(destinations: List<Destination>, selected: Destination, onSelect: (Destination) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
        TextSizeAtMost(1.2f) { NavigationBar(containerColor = palette.panel, tonalElevation = 0.dp) {
            destinations.forEach { destination ->
                key(destination) {
                    NavigationBarItem(
                        selected = destination == selected,
                        onClick = { onSelect(destination) },
                        icon = { AnimatedDestinationIcon(destination, destination == selected) },
                        label = { Text(strings.text(label(destination))) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedTextColor = palette.accent, unselectedTextColor = palette.muted,
                            indicatorColor = palette.accentSoft,
                        ),
                    )
                }
            }
        } }
    }
}

/** Lift the arriving glyph and dip the departing one, without moving the label or the target. */
@Composable
private fun AnimatedDestinationIcon(destination: Destination, selected: Boolean) {
    val palette = LocalDictionaryPalette.current
    val motion = remember { Animatable(1f) }
    var previousSelection by remember { mutableStateOf(selected) }
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(selected) {
        if (selected != previousSelection) {
            previousSelection = selected
            motion.snapTo(0f)
            motion.moveTo(1f, reduceMotion, tween(if (selected) 300 else 225, easing = IconMotionEase))
        }
    }
    val fill = animateFloatAsState(
        if (selected) 1f else 0f, tween(115, easing = IconMotionEase), label = "destination-fill",
    )
    Box(Modifier.graphicsLayer {
        val pivot = if (selected) .54f else .56f
        val peak = motion.value
        val from = if (selected) 1.5f else 0f
        val atPeak = if (selected) -2.4f else 1.7f
        val fromScale = if (selected) .93f else 1f
        val peakScale = if (selected) 1.09f else .91f
        translationY = (if (peak < pivot) lerp(from, atPeak, peak / pivot)
            else lerp(atPeak, 0f, (peak - pivot) / (1f - pivot))).dp.toPx()
        scaleX = if (peak < pivot) lerp(fromScale, peakScale, peak / pivot)
            else lerp(peakScale, 1f, (peak - pivot) / (1f - pivot))
        scaleY = scaleX
    }) {
        Icon(icon(destination, selected = false), null, Modifier.graphicsLayer { alpha = 1f - fill.value }, tint = palette.muted)
        Icon(icon(destination, selected = true), null, Modifier.graphicsLayer { alpha = fill.value }, tint = palette.accent)
    }
}

@Composable
private fun AppRail(destinations: List<Destination>, selected: Destination, onSelect: (Destination) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    // The panel reaches the window edge; the items keep clear of a cutout (startBarPadding).
    val padding = startBarPadding(RailWidth)
    val direction = LocalLayoutDirection.current
    val start = padding.calculateStartPadding(direction)
    NavigationRail(
        containerColor = palette.panel,
        modifier = Modifier.drawBehind { trailingHairline(palette.border) },
        windowInsets = WindowInsets(
            left = if (direction == LayoutDirection.Ltr) start else 0.dp,
            top = padding.calculateTopPadding(),
            right = if (direction == LayoutDirection.Rtl) start else 0.dp,
            bottom = padding.calculateBottomPadding(),
        ),
    ) {
        destinations.forEach { destination ->
            NavigationRailItem(
                selected = destination == selected,
                onClick = { onSelect(destination) },
                icon = { AnimatedDestinationIcon(destination, destination == selected) },
                label = { TextSizeAtMost(1.3f) { Text(strings.text(label(destination))) } },
                colors = NavigationRailItemDefaults.colors(
                    selectedTextColor = palette.accent,
                    unselectedTextColor = palette.muted,
                    indicatorColor = palette.accentSoft,
                ),
            )
        }
    }
}

/**
 * The rail of a wide window: the app's name, then every destination as its icon with the label
 * beside it. Same panel, accent selection and hairline as the icon rail.
 */
@Composable
private fun AppExpandedRail(destinations: List<Destination>, selected: Destination, onSelect: (Destination) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Column(
        Modifier
            .fillMaxHeight()
            .width(ExpandedRailWidth)
            .background(palette.panel)
            .drawBehind { trailingHairline(palette.border) }
            .padding(startBarPadding(ExpandedRailWidth))
            .padding(horizontal = 12.dp)
            .selectableGroup(),
    ) {
        com.szdict.app.ui.kit.RailHeader()
        destinations.forEach { destination ->
            NavigationDrawerItem(
                label = { Text(strings.text(label(destination)), maxLines = 1) },
                icon = { AnimatedDestinationIcon(destination, destination == selected) },
                selected = destination == selected,
                onClick = { onSelect(destination) },
                modifier = Modifier.height(48.dp.growingWithText()),
                colors = NavigationDrawerItemDefaults.colors(
                    selectedContainerColor = palette.accentSoft,
                    unselectedContainerColor = Color.Transparent,
                    selectedTextColor = palette.accent,
                    unselectedTextColor = palette.muted,
                ),
            )
        }
    }
}

private val ExpandedRailWidth = 220.dp

/** Material's navigation rail is this wide, before any inset. */
private val RailWidth = 80.dp

/** A 1 px line down the trailing edge: the rail is told apart from the page by more than its tone. */
private fun DrawScope.trailingHairline(color: Color) {
    val width = 1.dp.toPx()
    drawRect(color, topLeft = Offset(size.width - width, 0f), size = Size(width, size.height))
}

/** GLB-062: the new destination fades in just after the old one fades out. */
private fun destinationFade(): androidx.compose.animation.ContentTransform =
    fadeIn(tween(90, delayMillis = 60)) togetherWith fadeOut(tween(60))
