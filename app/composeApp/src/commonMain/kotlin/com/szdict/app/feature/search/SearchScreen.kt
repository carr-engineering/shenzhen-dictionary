package com.szdict.app.feature.search

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.szdict.app.feature.pronunciation.practiceAvailable
import com.szdict.app.benchmark.ProbeScroll
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import com.szdict.app.ui.kit.moveToItem
import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.layout.Arrangement
import com.szdict.app.LocalPageRoom
import com.szdict.app.TwoColumnMinWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.szdict.app.AppSession
import com.szdict.app.Destination
import com.szdict.app.DetailRoute
import com.szdict.app.WordSheetRequest
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.CardAudio
import com.szdict.app.ui.kit.EntryCardGroup
import com.szdict.app.ui.kit.EntryCardView
import com.szdict.app.ui.kit.InertRow
import com.szdict.app.ui.kit.PunctuationRow
import com.szdict.app.ui.kit.InsideWordsState
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.PronunciationToggle
import com.szdict.app.ui.kit.SectionLabel
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.EntryCard
import com.szdict.core.api.InputMethod
import com.szdict.core.api.Script
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.EnglishCard
import com.szdict.core.api.QueryKind
import com.szdict.core.api.SegmentationMode
import com.szdict.app.TermSheet
import com.szdict.app.ui.kit.EnglishCardActions
import com.szdict.app.ui.kit.TermReadings
import com.szdict.app.ui.kit.EnglishCardView
import com.szdict.app.ui.kit.englishAudio
import com.szdict.core.api.SectionKind
import com.szdict.core.api.WordGroup
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Playback key of the passage card's sentence (MED-021). */
private data class SentenceKey(val text: String)

/** Rows before the end of the hydrated window at which the next window is requested (SRCH-073). */
private const val PREFETCH = 12

/**
 * Search destination (docs/03 §7–§12): floating search control, one joined result list in
 * sections (English, Pinyin, In Chinese definitions; SRCH-024) with a scroll-following section row,
 * and the empty state.
 */
@Composable
fun SearchScreen(session: AppSession, twoPane: Boolean, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val holder = remember(session) { SearchStateHolder.of(session) }
    val resultList = rememberLazyStaggeredGridState()
    ProbeScroll("search", resultList)
    val emptyList = rememberLazyStaggeredGridState()
    // Two columns where the page has the width for them, and one as soon as a word opens beside it.
    val room = LocalPageRoom.current
    val columns = if (twoPane && room.restWidth >= TwoColumnMinWidth && !room.sideOpen) 2 else 1
    var requestedCell by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(holder) {
        holder.onScrollToTop = {
            resultList.requestScrollToItem(0)
            emptyList.requestScrollToItem(0)
            requestedCell = null
        }
        holder.isAtTop = { !resultList.canScrollBackward }
        holder.start()
        onDispose {
            // The holder outlives the screen; only what points at this composition is released.
            holder.onScrollToTop = null
            holder.isAtTop = null
            holder.cancelCombinationLookup()
            session.closeWordSheetOf(holder)
            if (session.handwritingSink === holder.handwritingSink) session.handwritingSink = null
        }
    }

    val settings by session.settings.collectAsState()
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldFocus = remember { FocusRequester() }
    val exitAnchor = remember { FocusRequester() }
    // Only a stop while the focus is put there: Tab never lands on this invisible place.
    var parking by remember { mutableStateOf(false) }
    val handwriting = settings.inputMethod == InputMethod.HANDWRITING
    val cantonese = settings.dictionaryMode == DictMode.CANTONESE

    val displayed = holder.displayed
    // The outgoing results stay drawable while they cross-fade to the empty state (SRCH-112).
    val lastShown = remember { arrayOfNulls<DisplayedSearch>(1) }
    if (displayed != null) lastShown[0] = displayed
    val shown = displayed ?: lastShown[0]
    val resultsVisible = displayed != null

    // ---- input method (HW-003, HW-004, SRCH-121, SRCH-122) ----
    var keyboardShowTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(keyboardShowTick) {
        if (keyboardShowTick == 0) return@LaunchedEffect
        // The platform input session restarts when the interceptor changes; show once it has.
        withFrameNanos { }
        withFrameNanos { }
        keyboard?.show()
    }
    // The sheet may be shown without the field having been tapped (the window turned, a word sheet closed): whatever
    // is chosen in it then goes to this field, with or without focus, as long as no other field has claimed the sheet.
    LaunchedEffect(session.handwritingVisible, session.handwritingSink, session.destination) {
        if (session.handwritingVisible && session.handwritingSink == null && session.destination == Destination.SEARCH) {
            session.handwritingSink = holder.handwritingSink
        }
    }
    val showHandwriting = {
        session.handwritingSink = holder.handwritingSink
        keyboard?.hide()
        session.handwritingVisible = true
    }
    val showCurrentMethod = { if (handwriting) showHandwriting() else { keyboard?.show(); Unit } }
    val leaveField = {
        parking = true
        runCatching { exitAnchor.requestFocus() }
        keyboard?.hide()
        session.handwritingVisible = false
    }
    val openEntry: (EntryCard) -> Unit = { card ->
        holder.cancelCombinationLookup()
        holder.finishSearch()
        leaveField()
        session.openEntry(card.id, holder.linkMode ?: session.mode)
    }
    val openEnglish: (String) -> Unit = { word ->
        holder.cancelCombinationLookup()
        holder.finishSearch()
        leaveField()
        session.openEnglish(word, mode = holder.linkMode ?: session.mode)
    }

    // ---- clipboard (SRCH-124) ----
    val clipboard = session.env.clipboard
    val canPaste by clipboard.hasText.collectAsState(initial = false)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) { if (windowFocused) clipboard.refresh() }

    // ---- Word of the Day follows the local date (SRCH-115) ----
    LaunchedEffect(holder) {
        while (true) {
            delay(30_000)
            holder.refreshDay()
        }
    }

    val hasError = holder.error != null
    val plan = remember(shown, hasError, cantonese) { shown?.let { buildJoinedPlan(it, hasError, cantonese) } }
    val activeList: () -> LazyStaggeredGridState = { if (holder.displayed != null) resultList else emptyList }
    // SRCH-091: the selected cell follows the list (the last section whose start is at or above the
    // top); a tapped cell stays selected while the list cannot scroll any further.
    val cells = plan?.cells.orEmpty()
    val spyCell by remember(plan) {
        derivedStateOf {
            val first = resultList.firstVisibleItemIndex
            cells.indexOfLast { it.itemIndex <= first }.coerceAtLeast(0)
        }
    }
    LaunchedEffect(plan) { requestedCell = null }
    LaunchedEffect(resultList, plan) {
        snapshotFlow { Triple(spyCell, resultList.canScrollForward, resultList.isScrollInProgress) }.collect { (spy, more, moving) ->
            val requested = requestedCell ?: return@collect
            if (!moving && more && spy != requested) requestedCell = null
        }
    }
    val selectedCell = requestedCell?.takeIf { !resultList.canScrollForward || it == spyCell } ?: spyCell
    val elevated by remember { derivedStateOf { activeList().canScrollBackward } }

    // ---- reselect: scroll to top (PROD-053) ----
    val reselect = session.reselect.value
    val initialReselect = remember { reselect }
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(reselect) {
        if (reselect == initialReselect || reselect.second != Destination.SEARCH) return@LaunchedEffect
        val list = activeList()
        when (searchReselectAction(!list.canScrollBackward, session.settings.value.inputMethod)) {
            SearchReselectAction.SCROLL_TO_TOP -> list.moveToItem(0, reduceMotion)
            SearchReselectAction.OPEN_HANDWRITING -> {
                runCatching { fieldFocus.requestFocus() }
                showHandwriting()
            }
            SearchReselectAction.FOCUS_KEYBOARD -> {
                runCatching { fieldFocus.requestFocus() }
                keyboardShowTick++
            }
        }
    }

    // ---- insets (GLB-072, GLB-073) ----
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(56.dp) }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val contentPadding = PaddingValues(
        start = 16.dp, end = 16.dp,
        top = statusTop + 12.dp + headerHeight + 8.dp,
        bottom = 24.dp + maxOf(LocalSheetInset.current, imeBottom, navBottom),
    )

    val playing = session.playing.collectAsState()
    val selectedId = if (twoPane) (session.routes.lastOrNull() as? DetailRoute.Entry)?.entryId else null
    val selectedEnglish = if (twoPane) (session.routes.lastOrNull() as? DetailRoute.English)?.headword else null
    val context = remember(holder, session, playing, selectedId, selectedEnglish, openEntry) {
        CardContext(holder, session, playing, selectedId, openEntry, openEnglish, selectedEnglish)
    }

    Box(modifier.fillMaxSize()) {
        // Focus parks here when a result is opened, so no input method reopens on return (GLB-059).
        Box(
            Modifier.size(1.dp).focusRequester(exitAnchor)
                .onFocusChanged { if (!it.isFocused) parking = false }
                .focusProperties { canFocus = parking }
                .focusable(),
        )

        Crossfade(targetState = resultsVisible, modifier = Modifier.fillMaxSize(), animationSpec = tween(180), label = "search-empty-results") { results ->
            if (results) {
                if (shown != null && plan != null) {
                    ResultPage(
                        shown = shown,
                        plan = plan,
                        listState = resultList,
                        columns = columns,
                        contentPadding = contentPadding,
                        error = holder.error,
                        context = context,
                        onCombinationTap = { word, choices ->
                            holder.openCombinationWord(shown, word, choices, strings.text("Words at 「{0}」", word.headword), leaveField)
                        },
                        onPassageTap = { offset ->
                            val passage = shown.result.chinese.passage
                            if (passage != null) {
                                holder.cancelCombinationLookup()
                                keyboard?.hide()
                                session.toggleWordSheet(WordSheetRequest(holder, passage, offset, shown.mode))
                            }
                        },
                    )
                }
            } else {
                EmptyStatePage(holder, emptyList, columns, contentPadding, cantonese, context, onLeave = leaveField)
            }
        }

        SearchControl(
            field = holder.input,
            onFieldChange = holder::onFieldChange,
            cantonese = cantonese,
            handwriting = handwriting,
            canPaste = canPaste,
            indicatorVisible = holder.query.isNotBlank() && (resultsVisible || holder.searching),
            cells = if (resultsVisible) cells else emptyList(),
            countsShown = holder.countsCurrent,
            selectedCell = selectedCell,
            elevated = elevated,
            fieldFocus = fieldFocus,
            onFieldFocused = { if (handwriting) showHandwriting() },
            onFieldTapped = showCurrentMethod,
            onPaste = {
                // No usable text: only refresh availability so the button disappears (SRCH-124).
                clipboard.read { text, denied ->
                    if (text.isNullOrBlank()) {
                        clipboard.refresh()
                        holder.onPasteUnavailable(denied)
                    } else holder.paste(text)
                }
            },
            onClear = {
                holder.clear()
                runCatching { fieldFocus.requestFocus() }
                showCurrentMethod()
            },
            onToggleInputMethod = {
                val next = if (handwriting) InputMethod.KEYBOARD else InputMethod.HANDWRITING
                session.updateSettings { it.copy(inputMethod = next) }
                runCatching { fieldFocus.requestFocus() }
                if (next == InputMethod.HANDWRITING) {
                    showHandwriting()
                } else {
                    session.handwritingVisible = false
                    keyboardShowTick++
                }
            },
            onImeSearch = { holder.finishSearch(); keyboard?.hide() },   // SRCH-120
            onCell = { index ->
                val cell = cells.getOrNull(index)
                if (cell != null) {
                    requestedCell = index
                    scope.launch { resultList.moveToItem(cell.itemIndex, reduceMotion) }
                }
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .onSizeChanged { headerHeight = with(density) { it.height.toDp() } }
                .zIndex(2f)
                // Drawn over the results, read before them.
                .semantics { isTraversalGroup = true; traversalIndex = -1f },
        )
    }
}

/** What every card on the screen needs: audio, selection, navigation and expander state. */
internal class CardContext(
    val holder: SearchStateHolder,
    val session: AppSession,
    private val playing: State<Any?>,
    val selectedId: Int?,
    val open: (EntryCard) -> Unit,
    val openEnglish: (String) -> Unit = {},
    val selectedEnglish: String? = null,
) {
    /** English cards (ENT-151): the header opens the English page, a Chinese term its term sheet (ENT-155). */
    val english: EnglishCardActions by lazy {
        EnglishCardActions(
            onOpen = { openEnglish(it.headword) },
            onTerm = { card, part ->
                val passage = holder.displayed?.result?.chinese?.passage
                    ?: AnalysedPassage(card.headword, holder.linkMode ?: session.mode, SegmentationMode.HANZI, 0, emptyList(), emptyList())
                session.openWordSheet(
                    WordSheetRequest(
                        owner = SearchTermOwner, passage = passage, offset = -1, mode = holder.linkMode ?: session.mode,
                        term = TermSheet(card, part.index), restoreOnBack = true,
                    ),
                )
            },
            onWord = openEnglish,
            audio = { englishAudio(session, it.headword, playing.value) },
            highlighted = { card -> session.wordSheet?.term?.takeIf { it.cardId == card.id }?.index },
            readings = TermReadings(session, holder.linkMode ?: session.mode),
            within = { word -> session.dictionary(holder.linkMode ?: session.mode).englishLookup(word).firstOrNull() },
        )
    }

    val playingKey: Any? get() = playing.value

    val audio: (EntryCard) -> CardAudio? = { card ->
        CardAudio(playing = playing.value == card.id) { session.play(card.id, card.audio, holder.linkMode ?: session.mode) }
    }

    fun insideExpanded(card: EntryCard): Boolean = holder.insideExpanded[InsideKey(card.headword, card.insideCount)] == true

    /** Inside-words expander for [card] (SRCH-105); rows come from [entryId]'s `within` list. */
    fun inside(card: EntryCard, entryId: Int = card.id, word: String = card.headword): InsideWordsState? {
        if (card.insideCount <= 0) return null
        val key = InsideKey(word, card.insideCount)
        return InsideWordsState(
            expanded = holder.insideExpanded[key] == true,
            onToggle = { holder.toggleInside(key) },
            load = { holder.insideWords(entryId) },
            onOpen = open,   // SRCH-131: the row's entry, not the parent
            audio = audio,
        )
    }
}

// ---- joined plan: the list items and where each section starts ----

internal sealed interface Block {
    val count: Int get() = 1

    data object Error : Block
    data object NoMatches : Block
    data object Passage : Block
    data object Capped : Block
    /** A top-level section's heading (SRCH-024): ENGLISH, PINYIN “…”, IN CHINESE DEFINITIONS, WORDS. */
    class Top(val key: String, val label: String, val total: Int, val arg: String? = null) : Block
    class English(val cards: List<EnglishCard>) : Block { override val count get() = cards.size }
    class Header(val state: SectionState, val label: String) : Block
    class Groups(val state: SectionState) : Block { override val count get() = state.section.groups.size }
    class Combinations(val state: SectionState) : Block { override val count get() = state.section.combinations.size }
    class Rows(val state: SectionState) : Block { override val count get() = state.total }
}

internal class JoinedPlan(val blocks: List<Block>, val cells: List<CategoryChip>, val sentence: Boolean)

/** Section-label key for sections that carry one (SRCH-102, SRCH-064, SRCH-076); null = unlabelled. */
private fun headerLabel(kind: SectionKind, afterCombinations: Boolean, sources: Int): String? = when (kind) {
    SectionKind.GROUPS, SectionKind.MATCHES, SectionKind.ENGLISH -> null
    SectionKind.MORE_MATCHES -> if (afterCombinations) "More matches" else null
    SectionKind.COMBINATIONS -> "Combinations"
    SectionKind.PATTERN -> "Pattern"
    SectionKind.STARTS_WITH -> "Starts"
    SectionKind.CONTAINS -> "Contains"
    SectionKind.RELATED -> "Related matches"
    SectionKind.ENGLISH_CC_CANTO -> "Cantonese (CC-Canto)".takeIf { sources > 1 }
    SectionKind.ENGLISH_CC_CEDICT -> "Mandarin (CC-CEDICT)".takeIf { sources > 1 }
    SectionKind.ENGLISH_UNIHAN -> "Unicode (Unihan)".takeIf { sources > 1 }
}

private fun chipLabel(kind: SectionKind, sentence: Boolean): String = when (kind) {
    SectionKind.GROUPS -> if (sentence) "Words" else "Exact"
    SectionKind.MATCHES, SectionKind.ENGLISH -> "Exact"
    SectionKind.COMBINATIONS -> "Combinations"
    SectionKind.MORE_MATCHES, SectionKind.STARTS_WITH -> "Starts"
    SectionKind.PATTERN -> "Pattern"
    SectionKind.CONTAINS -> "Contains"
    SectionKind.RELATED -> "Related"
    SectionKind.ENGLISH_CC_CANTO -> "CC-Canto"
    SectionKind.ENGLISH_CC_CEDICT -> "CC-CEDICT"
    SectionKind.ENGLISH_UNIHAN -> "Unicode (Unihan)"
}

private fun SideState.shownSections() =
    sections.filter { it.total > 0 || it.section.groups.isNotEmpty() || it.section.combinations.isNotEmpty() }

/**
 * The joined result list (SRCH-024): ENGLISH (exact headwords and forms), PINYIN “query” (the
 * Chinese results) and IN CHINESE DEFINITIONS (gloss matches, by source), in that order when the
 * query is an English headword, Pinyin first otherwise; an empty section is left out. In sentence
 * mode: SENTENCE (the passage card) and WORDS. The cells of the section row (SRCH-091) are the
 * top-level sections; with a single one they are its categories (Exact, Starts, Contains…).
 */
internal fun buildJoinedPlan(shown: DisplayedSearch, hasError: Boolean, cantonese: Boolean): JoinedPlan {
    val result = shown.result
    val zh = shown.chinese
    val en = shown.english
    val sentence = zh.result.isSentence
    val blocks = ArrayList<Block>()
    val tops = ArrayList<CategoryChip>()
    val subs = ArrayList<CategoryChip>()
    var index = 0
    fun add(block: Block) { blocks += block; index += block.count }
    if (hasError) add(Block.Error)

    fun addSide(side: SideState, sentenceSide: Boolean) {
        var previous: SectionKind? = null
        val shownSections = side.shownSections()
        val sources = shownSections.count { it.section.kind.name.startsWith("ENGLISH_") }
        for (state in shownSections) {
            val kind = state.section.kind
            val anchor = index
            headerLabel(kind, previous == SectionKind.COMBINATIONS, sources)?.let { add(Block.Header(state, it)) }
            val count = when (kind) {
                SectionKind.GROUPS -> { add(Block.Groups(state)); state.section.groups.size }
                SectionKind.COMBINATIONS -> { add(Block.Combinations(state)); state.section.combinations.size }
                else -> { add(Block.Rows(state)); state.section.count }
            }
            subs += CategoryChip(chipLabel(kind, sentenceSide), count, anchor)
            previous = kind
        }
    }

    val zhSections = zh.shownSections()
    val enSections = en.shownSections()
    if (sentence) {
        if (zh.result.passage != null) {
            tops += CategoryChip("Sentence", -1, index)
            add(Block.Passage)
        }
        val words = zhSections.firstOrNull { it.section.kind == SectionKind.GROUPS }?.section?.groups?.size ?: 0
        tops += CategoryChip("Words", words, index)
        add(Block.Top("words", "Words", words))
        addSide(zh, true)
        if (enSections.isNotEmpty()) {
            tops += CategoryChip("Definitions", en.result.count, index)
            add(Block.Top("definitions", "In Chinese definitions", en.result.count))
            addSide(en, false)
        }
    } else {
        val english = result.englishExact
        if (english.isEmpty() && zhSections.isEmpty() && enSections.isEmpty()) {
            return JoinedPlan(listOfNotNull(Block.Error.takeIf { hasError }, Block.NoMatches), emptyList(), false)   // SRCH-113
        }
        val romanised = result.kind == QueryKind.ROMANISATION || result.kind == QueryKind.LATIN
        val chineseTitle = if (!romanised) "Chinese" else if (cantonese) "Jyutping “{0}”" else "Pinyin “{0}”"
        val chineseChip = if (romanised) (if (cantonese) "Jyutping" else "Pinyin") else "Chinese"
        val parts = buildList {
            if (english.isNotEmpty()) add("english")
            if (zhSections.isNotEmpty()) add("chinese")
        }.let { if (result.englishFirst) it else it.sortedBy { k -> if (k == "chinese") 0 else 1 } }
        val single = parts.size + (if (enSections.isNotEmpty()) 1 else 0) == 1
        // The Chinese count is what the section lists: a combination-only answer is not "0".
        val zhCount = zh.result.count.takeIf { it > 0 }
            ?: zhSections.sumOf { if (it.section.kind == SectionKind.COMBINATIONS) it.section.combinations.size else it.section.count }
        for (part in parts) {
            when (part) {
                "english" -> {
                    tops += CategoryChip("English", english.size, index)
                    add(Block.Top("english", "English", english.size))
                    add(Block.English(english))
                }
                else -> {
                    tops += CategoryChip(chineseChip, zhCount, index)
                    // A query that only ever had Chinese results keeps today's unlabelled list.
                    if (!single) add(Block.Top("chinese", chineseTitle, zhCount, result.displayText.trim()))
                    addSide(zh, false)
                }
            }
        }
        if (enSections.isNotEmpty()) {
            tops += CategoryChip("Definitions", en.result.count, index)
            add(Block.Top("definitions", "In Chinese definitions", en.result.count))
            addSide(en, false)
        }
    }
    if (zh.result.capped || en.result.capped) add(Block.Capped)
    // SRCH-091: the sections and their categories, as chips in list order; a category that starts
    // right under its section's heading is that section's own chip.
    val merged = if (tops.size <= 1) subs
    else (tops + subs.filter { sub -> tops.none { it.itemIndex == sub.itemIndex - 1 || it.itemIndex == sub.itemIndex } })
        .sortedBy { it.itemIndex }
    val cells = if (merged.size > 1) merged else emptyList()
    return JoinedPlan(blocks, cells, sentence)
}

private fun errorLine(strings: AppStrings, error: SearchError): String =
    strings.text("Unable to search") + (error.detail?.let { ": $it" } ?: "")   // GLB-034

@Composable
private fun sectionTitle(block: Block.Header, shown: DisplayedSearch): String {
    val strings = appStrings()
    val section = block.state.section
    val word = section.labelArg ?: shown.result.displayText
    return when (section.kind) {
        SectionKind.PATTERN -> strings.text(
            if (shown.mode == DictMode.CANTONESE) "Hanzi + Jyutping pattern matches" else "Hanzi + Pinyin pattern matches",
        )
        SectionKind.STARTS_WITH -> strings.text("Starts with 「{0}」", word)
        SectionKind.CONTAINS -> strings.text("Contains 「{0}」 elsewhere", word)
        else -> strings.text(block.label)
    }
}

// ---- result page ----

@Composable
private fun ResultPage(
    shown: DisplayedSearch,
    plan: JoinedPlan,
    listState: LazyStaggeredGridState,
    columns: Int,
    contentPadding: PaddingValues,
    error: SearchError?,
    context: CardContext,
    onCombinationTap: (EntryCard, List<Int>) -> Unit,
    onPassageTap: (Int) -> Unit,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val session = context.session
    // A sentence reads in one column; the lists of cards in as many as there are.
    val lane = if (plan.sentence) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane
    val full = StaggeredGridItemSpan.FullLine
    LazyVerticalStaggeredGrid(
        StaggeredGridCells.Fixed(columns), Modifier.fillMaxSize(), listState, contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        plan.blocks.forEach { block ->
            when (block) {
                Block.NoMatches -> item(key = "none", contentType = "message", span = full) {
                    // SRCH-113: the error text if any, otherwise `No matches`; nothing about the other page.
                    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                        Text(
                            error?.let { errorLine(strings, it) } ?: strings.text("No matches"),
                            style = MaterialTheme.typography.titleMedium, color = palette.muted, textAlign = TextAlign.Center,
                        )
                    }
                }
                Block.Error -> item(key = "error", contentType = "message", span = full) {
                    // SRCH-172: the previous results stay; the failure is stated inline above them.
                    Text(
                        error?.let { errorLine(strings, it) }.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium, color = palette.accent,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                Block.Passage -> item(key = "passage", contentType = "passage", span = full) {
                    val passage = shown.chinese.result.passage ?: return@item
                    val text = passage.text
                    PassageCard(
                        passage = passage,
                        selectedOffset = session.selectionFor(context.holder, passage),
                        speaking = context.playingKey == SentenceKey(text),
                        onTap = onPassageTap,
                        onSpeak = { session.speak(SentenceKey(text), text, shown.mode) },
                        onTranslate = { session.env.translator.translate(text, translateTag(shown.mode, shown.result.script)) },
                        onCopy = { session.env.clipboard.writeText(text) },
                        trailing = { PronunciationToggle(session) },
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Block.Capped -> item(key = "capped", contentType = "message", span = full) {
                    Text(
                        strings.text("Showing the first {0} results", shown.chinese.result.sections.sumOf { it.refs.size.coerceAtLeast(it.cards.size) }),
                        style = MaterialTheme.typography.bodySmall, color = palette.muted,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                is Block.Top -> item(key = "top:" + block.key, contentType = "top", span = full) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        com.szdict.app.ui.kit.SectionHeading(strings.text(block.label, block.arg), block.total.takeIf { it >= 0 })
                        Spacer(Modifier.height(4.dp))
                    }
                }
                is Block.English -> items(count = block.cards.size, key = { "en:" + block.cards[it].id }, contentType = { "english" }, span = { lane }) { index ->
                    val card = block.cards[index]
                    EnglishCardView(card, context.english, selected = card.headword == context.selectedEnglish)
                }
                is Block.Header -> item(key = "h:${block.state.side.ordinal}:${block.state.section.key}", contentType = "header", span = full) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        SectionLabel(
                            text = sectionTitle(block, shown),
                            count = if (block.state.section.kind == SectionKind.COMBINATIONS) block.state.section.combinations.size else block.state.section.count,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
                is Block.Groups -> {
                    val groups = block.state.section.groups
                    items(
                        count = groups.size, key = { "g:${block.state.section.key}:$it" }, contentType = { "group" },
                        span = { if (groups[it].compact || groups[it].inert || groups[it].cards.isEmpty()) full else lane },
                    ) { index ->
                        GroupRow(groups[index], plan.sentence, context)
                    }
                }
                is Block.Combinations -> {
                    val combinations = block.state.section.combinations
                    if (context.holder.combinationChoicesFailed) {
                        item(key = "combination-choices-error", contentType = "message", span = full) {
                            Text(
                                strings.text("Unable to load word choices"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.accent,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    }
                    items(count = combinations.size, key = { "c:${block.state.section.key}:$it" }, contentType = { "combination" }, span = { lane }) { index ->
                        CombinationCard(combinations[index], context.selectedId, onCombinationTap)
                    }
                }
                is Block.Rows -> sectionRows(block.state, context, lane)
            }
        }
    }
}

/** Ranked rows of one section, hydrated in windows as the list scrolls (SRCH-073, SRCH-152). */
private fun LazyStaggeredGridScope.sectionRows(state: SectionState, context: CardContext, lane: StaggeredGridItemSpan) {
    items(count = state.total, key = { state.key(it) }, contentType = { "card" }, span = { lane }) { index ->
        val loaded = state.cards.size
        if (loaded < state.total && index + PREFETCH >= loaded) {
            LaunchedEffect(state, loaded) { context.holder.loadMore(state) }
        }
        if (index >= loaded) {
            CardPlaceholder()
        } else {
            val card = state.cards[index]
            if (card != null) {
                // Remembered, so that a card that is the same in the next result is not drawn again.
                val audio = remember(context, card, context.playingKey == card.id) { context.audio(card) }
                val inside = remember(context, card, context.insideExpanded(card)) { context.inside(card) }
                EntryCardView(
                    card = card,
                    onClick = { context.open(card) },
                    selected = card.id == context.selectedId,   // SRCH-096
                    audio = audio,
                    inside = inside,
                )
            }
        }
    }
}

/** One exact or segmented group (SRCH-033, SRCH-098, SRCH-099, SRCH-103). */
@Composable
private fun GroupRow(group: WordGroup, sentence: Boolean, context: CardContext) {
    // SRCH-098: punctuation and an unmatched foreign word are compact muted rows sized to their text.
    if (group.compact) {
        PunctuationRow(group.text)
        return
    }
    group.englishCard?.let { card ->
        EnglishCardView(card, context.english, selected = card.headword == context.selectedEnglish)
        return
    }
    if (group.inert || group.cards.isEmpty()) {
        InertRow(group.text)
        return
    }
    // One inside-words button per headword, after its last card, fed by the group's sub-spans.
    val insideOf = group.insideOf
    val cards = remember(group) {
        group.cards.dropLast(1) + group.cards.last().copy(insideCount = if (insideOf != null) group.insideCount else 0)
    }
    val inside = if (insideOf != null) context.inside(cards.last(), insideOf, group.text) else null
    if (sentence && cards.size > 1) {
        EntryCardGroup(cards, context.open, selectedId = context.selectedId, audio = context.audio, inside = inside)
    } else {
        Column {
            cards.forEachIndexed { index, card ->
                EntryCardView(
                    card = card,
                    onClick = { context.open(card) },
                    selected = card.id == context.selectedId,
                    audio = context.audio(card),
                    inside = if (index == cards.lastIndex) inside else null,
                )
            }
        }
    }
}

/** MED-030 source language: `zh-CN` Simplified Mandarin, `zh-TW` Traditional Mandarin, `yue` Cantonese. */
private fun translateTag(mode: DictMode, script: Script): String = when {
    mode == DictMode.CANTONESE -> "yue"
    script == Script.SIMPLIFIED -> "zh-CN"
    else -> "zh-TW"
}

// ---- empty state (SRCH-110…116) ----

@Composable
private fun EmptyStatePage(
    holder: SearchStateHolder,
    listState: LazyStaggeredGridState,
    columns: Int,
    contentPadding: PaddingValues,
    cantonese: Boolean,
    context: CardContext,
    onLeave: () -> Unit,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val wordOfDay = holder.wordOfDay
    val popular = holder.popular
    val error = holder.error ?: holder.emptyError
    val session = context.session
    val practice = session.practiceAvailable()
    val pages = remember(session, practice, onLeave) {
        fun page(icon: ImageVector, name: String, open: () -> Unit) = PageCard(icon, name) { onLeave(); open() }
        buildList {
            add(page(Icons.Outlined.School, "HSK") { session.openHsk(session.mode) })
            add(page(Icons.Outlined.GridView, "Radicals") { session.openRadicals(session.mode) })
            if (session.desk.keepsLearning) add(page(Icons.Outlined.StarBorder, "Saved", session::openSaved))
            add(page(Icons.Outlined.History, "History") { session.openHistory() })
            if (practice) add(page(Icons.Outlined.GraphicEq, "Pronunciation", session::openPronunciation))
            if (!session.env.settingsIsDestination) add(page(Icons.Outlined.Settings, "Settings", session::openSettings))
        }
    }
    val full = StaggeredGridItemSpan.FullLine
    LazyVerticalStaggeredGrid(
        StaggeredGridCells.Fixed(columns), Modifier.fillMaxSize(), listState, contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "hint", contentType = "hint", span = full) {
            Column {
                Text(
                    strings.text(
                        if (cantonese) "Type English, Jyutping (neihou, nh or nei5 hou2), Hanzi, or paste a sentence."
                        else "Type English, Pinyin (nihao, nh, ni3hao3 or nǐ hǎo), Hanzi, or paste a sentence.",
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = palette.muted,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                if (error != null) {
                    Text(errorLine(strings, error), style = MaterialTheme.typography.bodyMedium, color = palette.accent,
                        modifier = Modifier.padding(bottom = 8.dp))
                }
                holder.notice?.let { notice ->
                    Text(strings.text(notice), style = MaterialTheme.typography.bodyMedium, color = palette.accent,
                        modifier = Modifier.padding(bottom = 8.dp))
                }
            }
        }
        // The word of the day and the pages: side by side, each with half the width, and one above the other as a word opens.
        item(key = "home", contentType = "home", span = full) {
            HomeTop(
                sideBySide = columns > 1,
                hasWord = wordOfDay != null,
                word = {
                    if (wordOfDay != null) Column {
                        EmptyHeading("Word of the Day")
                        EntryCardView(
                            card = wordOfDay,
                            onClick = { context.open(wordOfDay) },
                            selected = wordOfDay.id == context.selectedId,
                            audio = context.audio(wordOfDay),
                            inside = context.inside(wordOfDay),
                        )
                    }
                },
                pages = { PageCards(pages, Modifier) },
            )
        }
        if (popular.isNotEmpty()) {
            item(key = "popular", contentType = "heading", span = full) { EmptyHeading("Popular words") }
            items(count = popular.size, key = { "p:${popular[it].id}" }, contentType = { "card" }, span = { StaggeredGridItemSpan.SingleLane }) { index ->
                val card = popular[index]
                EntryCardView(
                    card = card,
                    onClick = { context.open(card) },
                    selected = card.id == context.selectedId,
                    audio = context.audio(card),
                    inside = context.inside(card),
                )
            }
        }
    }
}
