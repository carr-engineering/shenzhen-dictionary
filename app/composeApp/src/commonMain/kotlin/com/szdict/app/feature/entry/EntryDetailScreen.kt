package com.szdict.app.feature.entry

import com.szdict.app.benchmark.ProbeAction
import com.szdict.app.benchmark.ProbeReady
import com.szdict.app.benchmark.ProbeScroll
import kotlinx.coroutines.withTimeoutOrNull
import engineering.carr.strokes.data.StrokeOrderProvider
import engineering.carr.strokes.core.StrokeOrder
import com.szdict.app.ui.kit.moveToPage
import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import com.szdict.app.feature.pronunciation.PracticeBarHeight
import com.szdict.app.feature.pronunciation.PronunciationData
import com.szdict.app.feature.pronunciation.SayDock
import com.szdict.app.feature.pronunciation.Saying
import com.szdict.app.feature.pronunciation.LocalPracticeStage
import com.szdict.app.feature.pronunciation.OnPracticeStage
import com.szdict.app.feature.pronunciation.SayStage
import com.szdict.app.feature.pronunciation.SpeakTab
import com.szdict.app.feature.pronunciation.practiceAvailable
import com.szdict.app.feature.pronunciation.rememberPronunciationData
import com.szdict.app.feature.pronunciation.rememberSaying
import com.szdict.app.feature.pronunciation.wordToSay
import com.szdict.app.ui.kit.WithTooltip
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.SheetTerm
import com.szdict.app.WordSheetRequest
import com.szdict.app.openTerm
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.CHIP_BAR_ALPHA
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.UnderlineTabs
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictException
import com.szdict.core.api.EntryCard
import com.szdict.core.api.EntryDetail
import com.szdict.core.api.Route
import com.szdict.core.api.Routes
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import com.szdict.app.feature.entry.practice.buildPracticeSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The word page (docs/04): one route of the detail stack. Loads the entry for the route's mode,
 * shows a skeleton / content / error (ENT-017), and keeps all per-visit state route-scoped: the
 * shell hosts this inside a `SaveableStateProvider` keyed by the route key (GLB-051).
 */
@Composable
fun EntryDetailScreen(
    session: AppSession,
    route: DetailRoute.Entry,
    twoPane: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Kept as it was while the route animates out of the stack.
    var showBack by remember(route.key) { mutableStateOf(session.showsBack(route, twoPane)) }
    if (session.routes.any { it.key == route.key }) showBack = session.showsBack(route, twoPane)
    val frame = EntryFrameState(twoPane, showBack, onBack, onClose)
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val script = settings.script(route.mode)
    val cache = remember(route.key) { EntryRouteCache.of(route.key) }
    var load by remember(route.key) {
        mutableStateOf<EntryLoad>(cache.derived?.detail?.let { EntryLoad.Ready(it) } ?: EntryLoad.Loading)
    }
    var refreshing by remember(route.key) { mutableStateOf(false) }
    val provider = rememberStrokeProvider()

    // Latest-only: a new key cancels the running read, so a stale result never lands (ENT-092).
    LaunchedEffect(route.key, route.entryId, route.mode, script) {
        val shown = (load as? EntryLoad.Ready)?.detail
        if (shown != null && shown.script == script && shown.mode == route.mode) return@LaunchedEffect
        if (route.generation != session.dataGeneration.toLong()) {   // GLB-044: ids are dataset-scoped
            load = EntryLoad.Error(strings.text("Unable to load entry"))
            return@LaunchedEffect
        }
        // Previous content stays while re-fetching; the bar shows only for slow refreshes (GLB-033).
        val bar = if (shown != null) launch { delay(150); refreshing = true } else null
        load = try {
            cache.firstRead?.join()   // begun before the page was shown
            EntryLoad.Ready(
                cache.derived?.detail?.takeIf { it.script == script && it.mode == route.mode }
                    ?: cache.read(session, route, script, provider),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: DictException) {
            EntryLoad.Error(strings.text("Unable to load entry") + ": " + e.error.message)
        } catch (e: Exception) {
            EntryLoad.Error(strings.text("Unable to load entry") + (e.message?.let { ": $it" } ?: ""))
        }
        bar?.cancel()
        if (refreshing) {
            delay(300)
            refreshing = false
        }
    }

    val top = session.routes.lastOrNull()?.key == route.key
    if (top) ProbeReady("entry", load is EntryLoad.Ready)
    // HIST-005: once for each visit, when there is a page to see.
    var recorded by rememberSaveable(route.key) { mutableStateOf(false) }
    val readable = top && load is EntryLoad.Ready && session.desk.loaded
    LaunchedEffect(readable) { if (readable && !recorded) { recorded = true; session.desk.history.wordOpened(route.mode, route.entryId) } }

    // The last ready content keeps rendering during the cross-fade to another state.
    var lastReady by remember(route.key) { mutableStateOf((load as? EntryLoad.Ready)?.detail) }
    (load as? EntryLoad.Ready)?.let { lastReady = it.detail }

    // ENT-018: the skeleton appears only when loading takes longer than a moment; an entry ready
    // within it shows at once, with no cross-fade (GLB-076).
    var skeletonDue by remember(route.key) { mutableStateOf(false) }
    val loading = load == EntryLoad.Loading
    LaunchedEffect(route.key, loading) {
        if (loading) {
            delay(SKELETON_DELAY_MS)
            skeletonDue = true
        }
    }
    val stateKind = when (load) {
        EntryLoad.Loading -> if (skeletonDue) 0 else 3
        is EntryLoad.Ready -> 1
        is EntryLoad.Error -> 2
    }
    AnimatedContent(
        targetState = stateKind,
        // ENT-016: a cross-fade, never a slide; none at all into or out of the short blank wait.
        transitionSpec = {
            if (initialState == 3 || targetState == 3) EnterTransition.None togetherWith ExitTransition.None
            else fadeIn(tween(180)) togetherWith fadeOut(tween(120))
        },
        modifier = modifier.fillMaxSize(),
        label = "entry-content-state",
    ) { kind ->
        Box {
        when (kind) {
            1 -> lastReady?.let { detail ->
                EntryReady(session, route, detail, cache.derivedFor(detail), cache, script, refreshing, frame)
            }
            2 -> EntryFrame(title = null, frame = frame) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        (load as? EntryLoad.Error)?.message ?: strings.text("Unable to load entry"),
                        style = MaterialTheme.typography.titleMedium,
                        color = LocalDictionaryPalette.current.muted,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            3 -> EntryFrame(title = null, frame = frame) { Box(Modifier.fillMaxSize()) }
            else -> EntryFrame(title = null, frame = frame) { LoadingSkeleton() }
        }
        }
    }
}

/** All forms of the characters of a headword whose strokes its page shows. */
private fun strokeKeysOf(detail: EntryDetail): List<String> = detail.characters.flatMap { contextualForms(it, detail.card) }.distinct()

private suspend fun EntryRouteCache.loadStrokes(provider: StrokeOrderProvider, keys: List<String>): Map<String, StrokeOrder> {
    val loaded = loadStrokeOrders(provider, keys)
    strokes = loaded
    strokesFor = keys
    return loaded
}

/**
 * Reads the entry of [route]. The strokes (they decide on a tab), lessons and examples come with the definitions if
 * they are quick: the page is laid out once. What takes longer follows in its section.
 */
private suspend fun EntryRouteCache.read(
    session: AppSession,
    route: DetailRoute.Entry,
    script: Script,
    provider: StrokeOrderProvider,
): EntryDetail {
    val dictionary = session.dictionary(route.mode)
    val detail = dictionary.entryOverview(route.entryId, script)
    val derived = derivedFor(detail)
    withTimeoutOrNull(EXTRAS_WAIT_MS) {
        launch { derived.loadGrammar(dictionary) }
        launch { derived.loadExamples(dictionary) }
        launch { loadStrokes(provider, strokeKeysOf(detail)) }
        if (session.practiceAvailable(route.mode)) launch { PronunciationData.load() }
    }
    return detail
}

/**
 * [routes], but a word page that is opened joins them when its entry has been read, or after [OPEN_WAIT_MS]: laying it
 * out is the longest frame, and belongs before the slide, not in it (ENT-017).
 */
@Composable
internal fun routesOnceRead(session: AppSession, routes: List<DetailRoute>): List<DetailRoute> {
    val scope = rememberCoroutineScope()
    val provider = rememberStrokeProvider()
    var shown by remember { mutableStateOf(routes) }
    val opened = (routes.lastOrNull() as? DetailRoute.Entry)?.takeIf { top -> shown.none { it.key == top.key } }
    val waits = opened != null && opened.generation == session.dataGeneration.toLong() && !EntryRouteCache.isLoaded(opened.key)
    LaunchedEffect(routes) {
        if (opened != null && waits) {
            val cache = EntryRouteCache.of(opened.key)
            val read = scope.launch {
                try {
                    cache.read(session, opened, session.settings.value.script(opened.mode), provider)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The page reads it again and shows the error.
                }
            }
            cache.firstRead = read
            withTimeoutOrNull(OPEN_WAIT_MS) { read.join() }
        }
        shown = routes
    }
    return if (waits) shown else routes
}

private const val OPEN_WAIT_MS = 100L
private const val SKELETON_DELAY_MS = 150L
private const val EXTRAS_WAIT_MS = 60L

/** What the app bar of a route offers: back only where there is something to go back to, close in two-pane. */
internal class EntryFrameState(val twoPane: Boolean, val showBack: Boolean, val onBack: () -> Unit, val onClose: () -> Unit)

/**
 * App bar with working back (and close when two-pane) around every content state (ENT-017).
 * With [behindBar] the bar is translucent and [content] fills the page to its top edge; the height the
 * bar covers is passed to it, to start its content below (ENT-160). Without, that height is 0.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryFrame(
    title: String?,
    frame: EntryFrameState,
    titleVisible: Boolean = false,
    /** An app bar action before Close (a loaded entry's Share). */
    action: (@Composable () -> Unit)? = null,
    behindBar: Boolean = false,
    content: @Composable (top: Dp) -> Unit,
) {
    val twoPane = frame.twoPane
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val barColor = if (behindBar) palette.bg.copy(alpha = CHIP_BAR_ALPHA) else palette.bg
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // Opaque: the side pane's placeholder and the entry leaving beneath must never show through.
        containerColor = palette.bg,
        // Bottom excluded on purpose: pages pad it themselves so content scrolls beneath the
        // transparent navigation bar (ENT-091).
        // The sides are kept clear by the app shell for every page. Taking them here as well padded them
        // twice once Scaffold lost track of what the shell had consumed (after a theme change, on iOS).
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        topBar = {
            val titleContent: @Composable () -> Unit = {
                AnimatedVisibility(visible = titleVisible && title != null, enter = fadeIn(), exit = fadeOut()) {
                    Text(title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val closeButton: @Composable () -> Unit = {
                if (twoPane) WithTooltip(strings.text("Close detail")) {
                    IconButton(onClick = frame.onClose) { Icon(Icons.Rounded.Close, contentDescription = strings.text("Close detail"), tint = palette.muted) }
                }
            }
            if (frame.showBack) {
                TopAppBar(
                    expandedHeight = if (twoPane) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight,
                    // Its own default takes the sides too; see contentWindowInsets above.
                    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
                    title = titleContent,
                    navigationIcon = {
                        WithTooltip(strings.text("Back")) {
                            IconButton(onClick = frame.onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.text("Back")) }
                        }
                    },
                    actions = {
                        action?.invoke()
                        closeButton()
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = barColor,
                        titleContentColor = palette.fg,
                        navigationIconContentColor = palette.muted,
                        actionIconContentColor = palette.muted,
                    ),
                )
            } else {
                // A Material app bar reserves the navigation slot even when it is empty, which pushed the title
                // right of the pane's content inset; without an icon the title starts at the 16 dp inset.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(barColor)
                        // What scrolls behind the bar is not tapped through it.
                        .pointerInput(Unit) { }
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                        .height(if (twoPane) 48.dp else TopAppBarDefaults.TopAppBarExpandedHeight)
                        .padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        CompositionLocalProvider(LocalContentColor provides palette.fg) {
                            ProvideTextStyle(MaterialTheme.typography.titleLarge, titleContent)
                        }
                    }
                    if (action != null) CompositionLocalProvider(LocalContentColor provides palette.muted, action)
                    closeButton()
                    if (!twoPane) Spacer(Modifier.width(4.dp))
                }
            }
        },
    ) { padding ->
        if (behindBar) Box(Modifier.fillMaxSize()) { content(padding.calculateTopPadding()) }
        else Box(Modifier.fillMaxSize().padding(padding)) { content(0.dp) }
    }
}

/** ENT-018: approximates the real header. */
@Composable
private fun LoadingSkeleton() {
    val palette = LocalDictionaryPalette.current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("entry-detail-loading-skeleton")) {
        Spacer(Modifier.height(12.dp))
        SkeletonBar(126.dp, 42.dp)
        Spacer(Modifier.height(8.dp))
        SkeletonBar(152.dp, 18.dp)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(3) { Box(Modifier.weight(1f).height(30.dp).clip(MaterialTheme.shapes.small).background(palette.bgSoft)) }
        }
        Spacer(Modifier.height(24.dp))
        listOf(0.92f, 0.78f, 0.64f).forEachIndexed { index, fraction ->
            Box(Modifier.fillMaxWidth(fraction).height(14.dp).clip(MaterialTheme.shapes.extraSmall).background(palette.bgSoft))
            if (index < 2) Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun SkeletonBar(width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier.width(width).height(height).clip(MaterialTheme.shapes.small).background(LocalDictionaryPalette.current.bgSoft))
}

/** Callbacks and context shared by the tabs of one route. */
@Stable
internal class EntryActions(
    val session: AppSession,
    val route: DetailRoute.Entry,
    val script: Script,
    /** Opens the term sheet at one of a paragraph's Chinese texts (ENT-054). */
    val onTerm: (terms: List<SheetTerm>, index: Int) -> Unit,
    val openEntry: (Int) -> Unit,
    /** Opens the word-candidate sheet with fixed rows (ENT-054, ENT-122). */
    val openCards: (title: String, form: String, cards: List<EntryCard>) -> Unit,
) {
    val sheetOwner: String get() = "entry-${route.key}"
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun EntryReady(
    session: AppSession,
    route: DetailRoute.Entry,
    detail: EntryDetail,
    derived: EntryDerived,
    cache: EntryRouteCache,
    script: Script,
    refreshing: Boolean,
    frame: EntryFrameState,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val scope = rememberCoroutineScope()

    // ---- optional assets: stroke graphics of the displayed headword (ENT-030, ENT-108) ----
    val provider = rememberStrokeProvider()
    // Align all forms of a merged headword by Unicode scalar. Additional Unihan forms load
    // when a card comes into view, so opening a definition never waits on decomposition data.
    val strokeKeys = remember(detail.characters, detail.card) { strokeKeysOf(detail) }
    var strokes by remember(route.key, strokeKeys) { mutableStateOf(cache.strokes.takeIf { cache.strokesFor == strokeKeys }) }
    LaunchedEffect(strokeKeys) {
        if (cache.strokesFor == strokeKeys && cache.strokes != null) {
            strokes = cache.strokes
            return@LaunchedEffect
        }
        strokes = cache.loadStrokes(provider, strokeKeys)
    }
    val strokeCards = remember(strokes, detail.characters) {
        detail.characters.filter { it in strokes.orEmpty() }
    }
    val sounds = if (session.practiceAvailable(route.mode)) rememberPronunciationData() else null
    val word = remember(sounds, detail.card, script) { sounds?.wordToSay(detail.card, script) }
    val say = if (word != null) rememberSaying(session, sounds!!, route.key, word.text) else null
    val tabs = remember(strokeCards.isNotEmpty(), say != null) { entryTabs(strokeCards.isNotEmpty(), say != null) }
    // The DICT tab's Parts section: none for a headword without Hanzi (Latin-only entries).
    val parts = if (!hasPartsSection(detail.characters)) null else PartsStates.of(derived) {
        PartsState(
            characters = detail.characters,
            loadParts = { session.dictionary(route.mode).characterParts(it, script, detail.id) },
            loadAppears = { c, offset, limit -> session.dictionary(route.mode).appearsIn(c, script, offset, limit) },
            loadRadical = { c, offset, limit -> session.dictionary(route.mode).charactersByRadical(c, script, offset, limit) },
        )
    }

    // ---- definition references (ENT-054, ENT-095: only the latest lookup survives) ----
    var lookupStatus by remember(route.key) { mutableStateOf<String?>(null) }
    val lookupJob = remember(route.key) { arrayOfNulls<Job>(1) }
    val openCards: (String, String, List<EntryCard>) -> Unit = { title, form, cards ->
        scope.launch {
            val generation = runCatching { session.dictionary(route.mode).generation }.getOrDefault(0L)
            session.openWordSheet(
                WordSheetRequest(
                    owner = "entry-${route.key}",
                    passage = AnalysedPassage.empty(form, route.mode, SegmentationMode.HANZI, generation),
                    offset = 0,
                    mode = route.mode,
                    fixedTitle = title,
                    fixedCards = cards,
                    nested = true,
                ),
            )
        }
    }
    val actions = remember(route.key, script, strings) {
        EntryActions(
            session = session,
            route = route,
            script = script,
            onTerm = { terms, index ->
                lookupJob[0]?.cancel()
                lookupStatus = null
                // ENT-054: the same grouped sheet as a Chinese term of an English card (ENT-155).
                lookupJob[0] = scope.launch {
                    try {
                        if (!session.openTerm("entry-${route.key}", route.mode, script, terms, index)) {
                            terms[index].ref?.targetId?.let { session.openEntry(it, route.mode, nested = true) }
                                ?: run { lookupStatus = strings.text("No dictionary entry") }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lookupStatus = strings.text("Unable to load word choices") + (e.message?.let { ": $it" } ?: "")
                    }
                }
            },
            openEntry = { id -> session.openEntry(id, route.mode, nested = true) },
            openCards = openCards,
        )
    }

    // ---- route-scoped UI state (ENT-023, ENT-033) ----
    val headerState = rememberSaveable(saver = CollapsingHeaderState.Saver) { CollapsingHeaderState() }
    var savedTab by rememberSaveable { mutableStateOf(EntryTab.DICT.name) }
    val dictList = rememberLazyListState()
    val strokesList = rememberLazyListState()
    val wordsList = rememberLazyListState()
    val speakList = rememberLazyListState()
    ProbeScroll("entry", dictList)
    val titleVisible by remember { derivedStateOf { headerState.collapseFraction > 0.95f } }
    // Columns of the "Appears in" grid follow the page width (two until it is known: a phone).
    var pageWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val appearsColumns = if (pageWidthPx == 0) 2 else appearsColumns(with(density) { pageWidthPx.toDp().value })

    val headerScroll = rememberScrollableState { headerState.scrollBy(it) }
    val scrollableHeader = Modifier.scrollable(headerScroll, Orientation.Vertical)

    // The word URL in the viewer's script (GLB-110): a reader of the other script who opens it gets
    // the same entry when it is the only one, or Search for the headword when several share it.
    val shareUrl = remember(route.mode, detail.script, detail.card.id) {
        Routes.url(Routes.word(route.mode, detail.script, detail.card.simplified, detail.card.traditional, detail.card.reading.canonical))
    }
    // MED-092: the practice sheet, drawn on the device from its own dictionary and strokes (no
    // network); Web, with no printer service, opens szdict.com's.
    val printSheet: () -> Unit = {
        val printer = session.env.services[ENTRY_SERVICE_PRACTICE_SHEET] as? PracticeSheetPrinter
        val locale = session.env.systemLocaleTag()
        if (printer == null) {
            session.env.links.open(practiceSheetUrl(shareUrl, locale))
        } else {
            val orders = strokes.orEmpty()
            scope.launch {
                val sheet = withContext(Dispatchers.Default) {
                    buildPracticeSheet(detail, orders, session.dictionary(route.mode), shareUrl)
                }
                if (sheet != null) printer.print(sheet, sheetPaper(locale))
            }
        }
    }
    EntryFrame(
        title = detail.card.headword,
        frame = frame,
        titleVisible = titleVisible,
        action = { com.szdict.app.ui.kit.CardMarks(detail.card, size = 48); EntryShareButton(shareUrl, detail.card.headword, chineseShareText(detail.card, appStrings().lang)) },
    ) {
        // The header also scrolls with what the tab lists leave: mouse wheel and trackpad deltas reach a
        // list only while it can scroll itself, so at its top they would never expand a part-collapsed
        // header through the list's nested scroll (ENT-022).
        Box(Modifier.fillMaxSize().clipToBounds().then(scrollableHeader)) {
            Column(Modifier.collapsingHeader(headerState)) {
                EntryHeader(
                    session = session,
                    route = route,
                    detail = detail,
                    assetsLoading = strokes == null,
                    status = lookupStatus,
                    modifier = Modifier.fillMaxWidth().then(scrollableHeader).onSizeChanged { headerState.updateHeaderHeight(it.height) },
                )
                // ENT-035: a pager must never outlive the tab list its item provider was built for.
                key(tabs) {
                    val pagerState = rememberPagerState(initialPage = pageForTab(tabs, restoredTab(tabs, savedTab))) { tabs.size }
                    LaunchedEffect(pagerState, tabs) {
                        // ENT-034: the route tab is authoritative over the pager's own saved page.
                        val restored = pageForTab(tabs, restoredTab(tabs, savedTab))
                        if (pagerState.currentPage != restored) pagerState.scrollToPage(restored)
                        // Only later page changes are the user's: the first emission is the restored page,
                        // which must not overwrite a saved STROKES tab while stroke data is still loading.
                        snapshotFlow { pagerState.settledPage }.drop(1).collect { page -> tabs.getOrNull(page)?.let { savedTab = it.name } }
                    }
                    val reduceMotion = LocalReduceMotion.current
                    ProbeAction("entry.tab") { index -> scope.launch { pagerState.moveToPage(index, reduceMotion) } }
                    UnderlineTabs(
                        labels = tabs.map { it.label },
                        selectedIndex = pagerState.currentPage.coerceIn(0, tabs.lastIndex),
                        indicatorPosition = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                        modifier = scrollableHeader,
                        onSelect = { index ->
                            tabs.getOrNull(index)?.let { tab ->
                                savedTab = tab.name
                                scope.launch { pagerState.moveToPage(index, reduceMotion) }
                            }
                        },
                    )
                    SpeakCollapse(headerState, tabs.getOrNull(pagerState.targetPage) == EntryTab.SPEAK)
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f).fillMaxWidth().onSizeChanged { pageWidthPx = it.width },
                        // Here a swipe is for the timeline, wherever it begins: the tabs are tapped (VOICE-120).
                        userScrollEnabled = tabs.getOrNull(pagerState.settledPage) != EntryTab.SPEAK,
                        key = { tabKey(tabs, it) },
                        verticalAlignment = Alignment.Top,
                    ) { page ->
                        when (tabs.getOrNull(page)) {
                            EntryTab.DICT -> TabPage(dictList, headerState) { dictTabItems(detail, derived, parts, actions, dictList, appearsColumns, strokes.orEmpty()) }
                            EntryTab.STROKES -> TabPage(strokesList, headerState) {
                                item(key = "strokes") {
                                    if (parts != null) StrokesTab(
                                        cards = strokeCards.map { parts.explorers.getValue(it) },
                                        word = detail.card, actions = actions, orders = strokes.orEmpty(),
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        onPrint = printSheet,
                                    )
                                }
                            }
                            EntryTab.SPEAK -> if (say != null) {
                                val meaning = word?.meaning ?: detail.card.definitions.take(3).joinToString("; ")
                                if (LocalPracticeStage.current?.wanted != true) SpeakPage(speakList, headerState, say, meaning)
                                else if (pagerState.settledPage == page) {
                                    val close: () -> Unit = {
                                        savedTab = EntryTab.DICT.name
                                        scope.launch { pagerState.scrollToPage(pageForTab(tabs, EntryTab.DICT)) }
                                    }
                                    BackHandler(onBack = close)
                                    OnPracticeStage { SayStage(say, meaning, close) }
                                }
                            }
                            EntryTab.WORDS -> TabPage(wordsList, headerState) { wordsTabItems(derived, actions, strings, wordsList) }
                            null -> Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            if (refreshing) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
            }
        }
    }
}

/** The page of `SPEAK` needs the height: the header folds away as it opens, and is back on the other tabs as it was (VOICE-120). */
@Composable
private fun SpeakCollapse(header: CollapsingHeaderState, speaks: Boolean) {
    val still = LocalReduceMotion.current
    var before by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(speaks, header.headerHeightPx > 0f) {
        if (header.headerHeightPx <= 0f) return@LaunchedEffect
        val to = if (speaks) { if (before == null) before = header.collapsePx; header.headerHeightPx } else (before ?: return@LaunchedEffect).also { before = null }
        if (still) header.scrollBy(header.collapsePx - to)
        else animate(header.collapsePx, to, animationSpec = tween(220)) { now, _ -> header.scrollBy(header.collapsePx - now) }
    }
}

@Composable
private fun SpeakPage(state: LazyListState, header: CollapsingHeaderState, say: Saying, meaning: String?) {
    val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding() + LocalSheetInset.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The header is folded away here, so the whole pager is in view.
        val room = maxHeight - bottom - PracticeBarHeight
        TabPage(state, header, PracticeBarHeight) { item(key = "speak") { SpeakTab(say, meaning, room) } }
        // The pager reaches below the window by what of the header is in view.
        Box(
            Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, (header.collapsePx - header.headerHeightPx).roundToInt()) }
                .fillMaxWidth().background(LocalDictionaryPalette.current.bg).padding(bottom = bottom),
            Alignment.Center,
        ) { SayDock(say) }
    }
}

/** One tab page: its own lazy list, padded past the navigation bar and any open sheet (ENT-091), and past [foot], what stands at its foot. */
@Composable
private fun TabPage(state: LazyListState, header: CollapsingHeaderState, foot: Dp = 0.dp, content: LazyListScope.() -> Unit) {
    val bottomInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier = Modifier.fillMaxSize().nestedScroll(header.connection),
        state = state,
        contentPadding = PaddingValues(bottom = (if (foot > 0.dp) foot + 8.dp else 24.dp) + bottomInset + LocalSheetInset.current),
        content = content,
    )
}

/**
 * Collapse state shared by every tab (ENT-022): upward scroll shrinks the header first, downward
 * scroll at list top restores it. Vertical only — horizontal deltas belong to the pager (ENT-090).
 */
@Stable
internal class CollapsingHeaderState(initialCollapse: Float = 0f) {
    var headerHeightPx by mutableFloatStateOf(0f)
        private set
    var collapsePx by mutableFloatStateOf(initialCollapse)
        private set
    private var restoredPx = initialCollapse

    val collapseFraction: Float
        get() = if (headerHeightPx <= 0f) 0f else (collapsePx / headerHeightPx).coerceIn(0f, 1f)

    fun updateHeaderHeight(height: Int) {
        headerHeightPx = height.toFloat()
        // The restored collapse is applied once the header has been measured (ENT-023).
        collapsePx = (if (restoredPx > 0f) restoredPx else collapsePx).coerceIn(0f, headerHeightPx)
        restoredPx = 0f
    }

    fun scrollBy(delta: Float): Float {
        val previous = collapsePx
        collapsePx = (previous - delta).coerceIn(0f, headerHeightPx)
        return previous - collapsePx
    }

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            Offset(0f, if (available.y < 0f) scrollBy(available.y) else 0f)

        // The header comes back only for a finger that keeps pulling down at the top of the list. What is left of a fling
        // that reaches the top (a side effect, not the finger) must not open it: that was the bar unfolding on its own.
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            Offset(0f, if (available.y > 0f && source == NestedScrollSource.UserInput) scrollBy(available.y) else 0f)
    }

    companion object {
        val Saver = Saver<CollapsingHeaderState, Float>(save = { it.collapsePx }, restore = { CollapsingHeaderState(it) })
    }
}

/**
 * Placement-only collapse (ENT-022): the child is measured taller by the expanded header height so
 * the pager keeps a constant measured height, then translated by the collapse amount.
 */
private fun Modifier.collapsingHeader(state: CollapsingHeaderState): Modifier = layout { measurable, constraints ->
    val extra = state.headerHeightPx.roundToInt()
    val placeable = measurable.measure(constraints.copy(minHeight = constraints.maxHeight + extra, maxHeight = constraints.maxHeight + extra))
    layout(placeable.width, constraints.maxHeight) { placeable.place(0, -state.collapsePx.roundToInt()) }
}

/**
 * The message shared with a Chinese entry's link: the headword (and its other-script form), its
 * reading, then each numbered definition led by its sense tags in the interface language
 * (`1. Classifier for flowers, clouds etc`).
 */
internal fun chineseShareText(card: com.szdict.core.api.EntryCard, lang: com.szdict.core.api.UiLang): String = buildString {
    append(card.headword)
    card.alternateForms.firstOrNull()?.takeIf { it != card.headword }?.let { append(" (").append(it).append(')') }
    if (!card.noReading && card.reading.display.isNotBlank()) append(' ').append(card.reading.display)
    card.definitions.forEachIndexed { i, def ->
        val tags = card.definitionTags.getOrNull(i).orEmpty().joinToString("") { it.text(lang) + " " }
        append('\n')
        if (card.definitions.size > 1) append(i + 1).append(". ")
        append(tags).append(def)
    }
}
