package com.szdict.app.feature.hsk

import com.szdict.app.ui.kit.moveToPage
import com.szdict.app.ui.kit.moveToItem
import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.Destination
import com.szdict.app.DetailRoute
import com.szdict.app.feature.grammar.GrammarPointCard
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.CardAudio
import com.szdict.app.ui.kit.EntryCardView
import com.szdict.app.ui.kit.FollowSelectedChip
import com.szdict.app.ui.kit.InsideWordsState
import com.szdict.app.ui.kit.NavChip
import com.szdict.app.ui.kit.ChipBarHorizontalPadding
import com.szdict.app.ui.kit.ChipBarVerticalPadding
import com.szdict.app.ui.kit.TranslucentChipBar
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.SectionHeading
import com.szdict.app.ui.kit.SectionLabel
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import kotlinx.coroutines.launch

internal enum class HskPhase { LOADING, EMPTY, CONTENT }

internal fun hskPhase(loading: Boolean, model: HskGridModel?): HskPhase = when {
    model != null && model.items.isNotEmpty() -> HskPhase.CONTENT
    loading -> HskPhase.LOADING
    else -> HskPhase.EMPTY
}

/**
 * The HSK destination (HSK-001…): a Words / Characters / Grammar switch, a floating level selector and a
 * level-tinted masonry grid of shared entry cards, in the dataset's storage order.
 */
@Composable
fun HskScreen(session: AppSession, twoPane: Boolean, modifier: Modifier = Modifier) {
    val state = remember(session) { HskStates.of(session) }
    val settings by session.settings.collectAsState()
    val mode = state.linkMode ?: settings.dictionaryMode
    val script = settings.script(mode)
    val sections = HskSection.entries
    val pager = rememberPagerState(initialPage = state.section.ordinal) { sections.size }
    LaunchedEffect(state.section) {
        val page = state.section.ordinal
        if (pager.currentPage != page) pager.scrollToPage(page)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { state.section = HskSection.entries[it] }
    }
    val section = sections[pager.currentPage]
    val generation = session.dataGeneration

    val slot = state.slot(section)
    val model = slot.model
    val phase = hskPhase(slot.loading, model)
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerHeight = with(LocalDensity.current) { headerHeightPx.toDp() }
    val canScrollUp = phase == HskPhase.CONTENT && slot.grid.canScrollBackward

    // Chip navigation (HSK-012): the tapped chip stays selected while its scroll animation runs.
    val scope = rememberCoroutineScope()
    var requestedLevel by remember(section) { mutableStateOf<Int?>(null) }
    var navigationRequest by remember { mutableIntStateOf(0) }
    val topLevel by remember(model, slot) { derivedStateOf { model?.levelAt(slot.grid.firstVisibleItemIndex) } }
    val routeLevel by remember(model, slot, section) {
        derivedStateOf { if (section == HskSection.WORDS && slot.grid.firstVisibleItemIndex > 0) model?.levelAt(slot.grid.firstVisibleItemIndex) else null }
    }
    LaunchedEffect(routeLevel) { state.shownLevel = routeLevel }

    // Deep-linked level, or a chip tapped before its level finished loading.
    val pending = slot.pendingLevel
    LaunchedEffect(slot, pending, model) {
        val target = pending?.let { model?.headerIndexByLevel?.get(it) }
        if (pending != null && target != null) {
            slot.grid.scrollToItem(target)
            slot.pendingLevel = null
            requestedLevel = null
        } else if (pending != null && model?.complete == true) {
            slot.pendingLevel = null
            requestedLevel = null
        }
    }

    // HSK-102: a grammar point opened from one of its lessons.
    val pendingKey = slot.pendingKey
    LaunchedEffect(slot, pendingKey, model) {
        if (pendingKey == null || model == null) return@LaunchedEffect
        val target = model.items.indexOfFirst { it.key == pendingKey }
        if (target >= 0) slot.grid.scrollToItem(target)
        if (target >= 0 || model.complete) slot.pendingKey = null
    }

    // PROD-053: tapping the selected destination again scrolls the grid to the top.
    val reselect = session.reselect.value
    val reselectAtEntry = remember { reselect }
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(reselect) {
        if (reselect != reselectAtEntry && reselect.second == Destination.HSK) slot.grid.moveToItem(0, reduceMotion)
    }

    Box(modifier.fillMaxSize()) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val pageSection = HskSection.entries[page]
            val pageSlot = state.slot(pageSection)
            val pageModel = pageSlot.model
            // HSK-060/061: start loading when the page enters the pager and reuse its cached grid.
            LaunchedEffect(pageSection, mode, script, generation) { state.ensure(pageSection, mode, script) }
            HskPage(session, pageSlot, pageModel, pageSection, script, headerHeight, twoPane)
        }
        HskHeader(
            sections = sections,
            section = section,
            sectionPosition = { pager.currentPage + pager.currentPageOffsetFraction },
            onSection = { next -> scope.launch { pager.moveToPage(next.ordinal, reduceMotion) } },
            levels = model?.levels,
            selectedLevel = requestedLevel ?: topLevel,
            linkMode = state.linkMode,
            canScrollUp = canScrollUp,
            onHeight = { headerHeightPx = it },
            onLevel = { level ->
                val target = model?.headerIndexByLevel?.get(level)
                val request = ++navigationRequest
                requestedLevel = level
                if (target == null) {
                    slot.pendingLevel = level
                } else {
                    scope.launch {
                        try {
                            // The grid's top content padding already reserves the header.
                            slot.grid.moveToItem(target, reduceMotion)
                        } finally {
                            if (navigationRequest == request) requestedLevel = null
                        }
                    }
                }
            },
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun HskPage(session: AppSession, slot: HskState.Slot, model: HskGridModel?, section: HskSection, script: Script, headerHeight: Dp, twoPane: Boolean) {
    val phase = hskPhase(slot.loading || slot.wanted == null, model)
    AnimatedVisibility(phase == HskPhase.LOADING, enter = EnterTransition.None, exit = fadeOut(tween(120))) {
        HskSkeleton(headerHeight, twoPane)
    }
    AnimatedVisibility(phase != HskPhase.LOADING, enter = fadeIn(tween(200)), exit = ExitTransition.None) {
        if (phase == HskPhase.CONTENT && model != null) {
            HskGrid(session, slot, model, section, script, headerHeight, twoPane)
        } else {
            // HSK-064
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                Text(
                    slot.error?.let { appStrings().text(if (section == HskSection.GRAMMAR) "Unable to load grammar" else "Unable to load HSK words") } ?: appStrings().text("No HSK data"),
                    style = MaterialTheme.typography.titleMedium,
                    color = LocalDictionaryPalette.current.muted,
                )
            }
        }
    }
}

@Composable
private fun HskGrid(session: AppSession, slot: HskState.Slot, model: HskGridModel, section: HskSection, script: Script, headerHeight: Dp, twoPane: Boolean) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val mode = model.identity.mode
    // GLB-030: a superseded grid stays visible but inert until its replacement arrives (HSK-085).
    val stale = slot.loading && slot.wanted != model.identity
    val playing by session.playing.collectAsState()
    val selectedId = (session.routes.lastOrNull() as? DetailRoute.Entry)?.takeIf { it.mode == mode }?.entryId
    val bottomInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = hskColumnCount(maxWidth.value, twoPane)
        // Grammar points are in syllabus order, not alphabetical: no A–Z rail (HSK-017).
        val rail = section != HskSection.GRAMMAR
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(columns),
            state = slot.grid,
            modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = if (rail) HskRailWidth else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalItemSpacing = 0.dp,
            // HSK-014
            contentPadding = PaddingValues(top = headerHeight + 4.dp, bottom = bottomInset + 16.dp + LocalSheetInset.current),
        ) {
            items(
                count = model.items.size,
                key = { model.items[it].key },
                contentType = { model.items[it]::class },
                span = {
                    when (model.items[it]) {
                        is HskGridItem.LevelHeader, is HskGridItem.Category -> StaggeredGridItemSpan.FullLine
                        is HskGridItem.Entry, is HskGridItem.Point -> StaggeredGridItemSpan.SingleLane
                    }
                },
            ) { index ->
                when (val item = model.items[index]) {
                    is HskGridItem.LevelHeader -> Column {
                        Spacer(Modifier.height(16.dp))
                        SectionHeading(
                            strings.text(
                                when (section) {
                                    HskSection.WORDS -> "{0} words"
                                    HskSection.CHARACTERS -> "{0} characters"
                                    HskSection.GRAMMAR -> "{0} grammar"
                                },
                                hskLevelLabel(item.level),
                            ),
                            item.count,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    is HskGridItem.Category -> SectionLabel(
                        item.name.text(strings.lang),
                        modifier = Modifier.padding(top = if (model.items.getOrNull(index - 1) is HskGridItem.LevelHeader) 0.dp else 12.dp, bottom = 4.dp),
                    )
                    is HskGridItem.Point -> GrammarPointCard(
                        item.point, script,
                        expanded = slot.insideExpanded[item.key] == true,
                        onExpand = { slot.insideExpanded[item.key] = true },
                        onOpen = { session.openLesson(it.id, it.slug, mode = mode) },
                    )
                    is HskGridItem.Entry -> {
                        val card = item.card
                        EntryCardView(
                            card = card,
                            onClick = { if (!stale) session.openEntry(card.id, mode) },
                            selected = card.id == selectedId,
                            containerColor = palette.hskTint(item.level),
                            // HSK-025/066: the plan is resolved when played; hidden readings never hide the button.
                            audio = CardAudio(playing == card.id) { if (!stale) session.play(card.id, card.audio, mode) },
                            // ENT-073: the same "words within" footer as every other card.
                            inside = InsideWordsState(
                                expanded = slot.insideExpanded[item.key] == true,
                                onToggle = { slot.insideExpanded[item.key] = slot.insideExpanded[item.key] != true },
                                load = { session.dictionary(mode).insideWords(card.id, session.settings.value.script(mode)) },
                                onOpen = { row -> if (!stale) session.openEntry(row.id, mode) },
                                audio = { row -> CardAudio(playing == row.id) { if (!stale) session.play(row.id, row.audio, mode) } },
                            ),
                        )
                    }
                }
            }
        }
        if (rail) HskLetterRail(
            slot.grid, model,
            Modifier.align(Alignment.TopEnd)
                .padding(top = headerHeight + 8.dp, bottom = bottomInset + 8.dp + LocalSheetInset.current),
        )
    }
}

/** Floating selector surface (HSK-011…016): translucent, with a bottom-only shadow (GLB-074). */
@Composable
private fun HskHeader(
    sections: List<HskSection>,
    section: HskSection,
    sectionPosition: () -> Float,
    onSection: (HskSection) -> Unit,
    levels: List<HskLevelCount>?,
    selectedLevel: Int?,
    linkMode: DictMode?,
    canScrollUp: Boolean,
    onHeight: (Int) -> Unit,
    onLevel: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val chipRow = rememberLazyListState()
    val leading = if (linkMode != null) 2 else 1
    // Keep the selected chip in view as the grid scrolls through the levels.
    FollowSelectedChip(chipRow, selected = levels?.indexOfFirst { it.level == selectedLevel } ?: -1, leading = leading, chipCount = levels?.size ?: 0)
    TranslucentChipBar(scrolledUnder = canScrollUp, modifier = modifier, onBarHeight = onHeight) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(vertical = ChipBarVerticalPadding), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                state = chipRow,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = ChipBarHorizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "section") {
                    SegmentedPillRow(
                        options = sections.map {
                            strings.text(
                                when (it) {
                                    HskSection.WORDS -> "Words"
                                    HskSection.CHARACTERS -> "Characters"
                                    HskSection.GRAMMAR -> "Grammar"
                                },
                            )
                        },
                        selectedIndex = section.ordinal,
                        indicatorPosition = sectionPosition,
                        onSelect = { onSection(sections[it]) },
                    )
                }
                if (linkMode != null) {
                    // GLB-110: a link-mode screen indicates that it differs from the persisted mode.
                    item(key = "mode") {
                        Text(
                            if (linkMode == DictMode.CANTONESE) "粵語" else "中文",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.background(palette.accentSoft, CircleShape).padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                if (levels == null) {
                    // HSK-063: three grey chip placeholders while the first load runs.
                    items(3, key = { "placeholder-$it" }) {
                        Surface(Modifier.width(92.dp).height(36.dp), shape = RoundedCornerShape(12.dp), color = palette.bgSoft,
                            border = BorderStroke(1.dp, palette.border)) {}
                    }
                } else {
                    items(levels, key = { "level-${it.level}" }) { level ->
                        LevelChip(level, selected = level.level == selectedLevel, onClick = { onLevel(level.level) })
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelChip(level: HskLevelCount, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    NavChip(hskLevelLabel(level.level), level.count, selected, onClick, color = palette.hsk(level.level), selectedFill = palette.hskTint(level.level))
}

/** Shape-matched loading placeholder (HSK-063): cards of varied heights, not scrollable. */
@Composable
private fun HskSkeleton(headerHeight: Dp, twoPane: Boolean) {
    val bottomInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    val statusTop = WindowInsets.safeDrawing.only(WindowInsetsSides.Top).asPaddingValues().calculateTopPadding()
    val top = if (headerHeight > 0.dp) headerHeight else statusTop + 56.dp
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(hskColumnCount(maxWidth.value, twoPane)),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = HskRailWidth),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalItemSpacing = 0.dp,
            contentPadding = PaddingValues(top = top + 4.dp, bottom = bottomInset + 16.dp),
        ) {
            item(span = StaggeredGridItemSpan.FullLine) {
                Column {
                    Spacer(Modifier.height(16.dp))
                    SkeletonBar(0.18f, 20.dp)
                    Spacer(Modifier.height(8.dp))
                }
            }
            items(HskSkeletonHeights.size, key = { "skeleton-$it" }) { SkeletonCard(HskSkeletonHeights[it].dp) }
        }
    }
}

@Composable
private fun SkeletonCard(height: Dp) {
    val palette = LocalDictionaryPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(height),
        shape = MaterialTheme.shapes.medium,
        color = palette.panel,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkeletonBar(0.5f, 25.dp)
            SkeletonBar(0.35f, 15.dp)
            Spacer(Modifier.height(4.dp))
            SkeletonBar(0.9f, 13.dp)
            SkeletonBar(0.72f, 13.dp)
            Spacer(Modifier.weight(1f))
            SkeletonBar(0.28f, 18.dp)
        }
    }
}

@Composable
private fun SkeletonBar(widthFraction: Float, height: Dp) {
    Box(Modifier.fillMaxWidth(widthFraction).height(height).background(LocalDictionaryPalette.current.bgSoft, CircleShape))
}
