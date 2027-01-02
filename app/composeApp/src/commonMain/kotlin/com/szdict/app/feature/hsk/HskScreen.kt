package com.szdict.app.feature.hsk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.feature.grammar.GrammarPointCard
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.AppMenu
import com.szdict.app.ui.kit.CardAudio
import com.szdict.app.ui.kit.CountedTab
import com.szdict.app.ui.kit.CountedTabs
import com.szdict.app.ui.kit.EntryCardView
import com.szdict.app.ui.kit.IndexRail
import com.szdict.app.ui.kit.InsideWordsState
import com.szdict.app.ui.kit.KeepInView
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.RailWidth
import com.szdict.app.ui.kit.SectionLabel
import com.szdict.app.ui.kit.focusReturnsHere
import com.szdict.app.ui.kit.grouped
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.kit.moveToPage
import com.szdict.app.ui.kit.railList
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.Script
import com.szdict.core.api.plainText
import kotlinx.coroutines.launch

internal enum class HskPhase { LOADING, EMPTY, CONTENT }

internal fun hskPhase(loading: Boolean, model: HskGridModel?): HskPhase = when {
    model != null && model.items.isNotEmpty() -> HskPhase.CONTENT
    loading -> HskPhase.LOADING
    else -> HskPhase.EMPTY
}

/** Widest a list page grows: four columns of cards. */
internal val ListPageWidth = 1200.dp

/**
 * The HSK page (HSK-001…): one level at a time, chosen from the title's menu, with its words, characters and grammar
 * as level-tinted cards in the dataset's storage order. The last choice of the menu is the grammar outside HSK.
 */
@Composable
fun HskScreen(session: AppSession, route: DetailRoute.Hsk, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state = remember(session) { HskStates.of(session) }
    val settings by session.settings.collectAsState()
    val strings = appStrings()
    val mode = route.mode
    val script = settings.script(mode)
    val generation = session.dataGeneration
    val sections = HskSection.entries
    val level = state.level
    // Starts on the section the page stands on: a remembered one would be that of the other host after the window was turned.
    val pager = remember(state) { PagerState(state.section.ordinal) { sections.size } }
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(mode, generation) { state.count(mode, generation) }
    LaunchedEffect(state.section, level == BEYOND_HSK) {
        val page = state.section.ordinal
        if (pager.currentPage != page) pager.scrollToPage(page)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { state.section = HskSection.entries[it] }
    }
    RouteScaffold(
        title = "", onBack = onBack, modifier = modifier, barWidth = ListPageWidth,
        // Swiping the lists up leaves the tabs alone on top; swiping down brings the title and the way back.
        collapsing = true,
        heading = { LevelMenu(state.levels, state.beyond, level, onLevel = { state.level = it }) },
        // GLB-110: a page linked to in the other language says so.
        action = if (mode == session.mode) null else { { ModeChip(mode) } },
        below = if (level == BEYOND_HSK) null else { {
            val count = state.levels?.firstOrNull { it.level == level }
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp), contentAlignment = Alignment.TopCenter) {
                CountedTabs(
                    sections.map { CountedTab(strings.text(it.label), count?.of(it)) },
                    selectedIndex = pager.currentPage,
                    onSelect = { page -> scope.launch { pager.moveToPage(page, reduceMotion) } },
                    modifier = Modifier.widthIn(max = ListPageWidth),
                    indicatorPosition = { pager.currentPage + pager.currentPageOffsetFraction },
                )
            }
        } },
    ) { _ ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val page = Modifier.widthIn(max = ListPageWidth)
            if (level == BEYOND_HSK) HskPage(session, state, HskSection.GRAMMAR, level, mode, script, generation, page)
            else HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { index ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    HskPage(session, state, HskSection.entries[index], level, mode, script, generation, page)
                }
            }
        }
    }
}

private val HskSection.label: String get() = when (this) {
    HskSection.WORDS -> "Words"
    HskSection.CHARACTERS -> "Characters"
    HskSection.GRAMMAR -> "Grammar"
}

/** The title of the page, which opens the menu of levels (HSK-011): each in its colour with the number of its words. */
@Composable
private fun LevelMenu(levels: List<HskLevelCount>?, beyond: Int?, level: Int, onLevel: (Int) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    var open by remember { mutableStateOf(false) }
    val name = if (level == BEYOND_HSK) strings.text("More grammar") else hskLevelLabel(level)
    val turned by animateFloatAsState(if (open) 180f else 0f, tween(160), label = "level-menu")
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(10.dp))
                .focusReturnsHere(open)
                .clickable(onClickLabel = strings.text("Choose a level"), role = Role.DropdownList) { open = true }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(22.dp).graphicsLayer { rotationZ = turned }, tint = palette.muted)
        }
        AppMenu(open, { open = false }, shape = RoundedCornerShape(16.dp)) {
            levels.orEmpty().forEach { entry ->
                LevelRow(hskLevelLabel(entry.level), entry.words, palette.hsk(entry.level), palette.hskTint(entry.level), entry.level == level) { open = false; onLevel(entry.level) }
            }
            if (beyond != null && beyond > 0) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = palette.border)
                LevelRow(strings.text("More grammar"), beyond, palette.fg, palette.bgSoft, level == BEYOND_HSK) { open = false; onLevel(BEYOND_HSK) }
            }
        }
    }
}

@Composable
private fun LevelRow(name: String, count: Int, color: Color, tint: Color, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Row(
        Modifier.fillMaxWidth().widthIn(min = 200.dp).background(if (selected) tint else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 46.dp).padding(horizontal = 16.dp),
        Arrangement.spacedBy(24.dp), Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
        Text(grouped(count), style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1)
    }
}

@Composable
internal fun ModeChip(mode: DictMode) {
    val palette = LocalDictionaryPalette.current
    Text(
        if (mode == DictMode.CANTONESE) "粵語" else "中文",
        Modifier.background(palette.accentSoft, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = palette.accent,
    )
}

/** One list of one level, with its own place. */
@Composable
private fun HskPage(
    session: AppSession, state: HskState, section: HskSection, level: Int, mode: DictMode, script: Script, generation: Int, modifier: Modifier,
) {
    val slot = state.slot(section, level)
    // HSK-060/061: start loading when the list is first shown and reuse it after that.
    LaunchedEffect(section, level, mode, script, generation) { state.ensure(section, level, mode, script) }
    val model = slot.model
    val phase = hskPhase(slot.loading || slot.wanted == null, model)
    // HSK-102: a grammar point opened from one of its lessons.
    val pendingKey = slot.pendingKey
    LaunchedEffect(slot, pendingKey, model) {
        if (pendingKey == null || model == null) return@LaunchedEffect
        val target = model.items.indexOfFirst { it.key == pendingKey }
        if (target >= 0) slot.grid.scrollToItem(target)
        slot.pendingKey = null
    }
    key(slot) {
        Box(modifier.fillMaxSize()) {
            AnimatedVisibility(phase == HskPhase.LOADING, enter = EnterTransition.None, exit = fadeOut(tween(120))) { HskSkeleton() }
            AnimatedVisibility(phase != HskPhase.LOADING, enter = fadeIn(tween(200)), exit = ExitTransition.None) {
                if (phase == HskPhase.CONTENT && model != null) HskGrid(session, slot, model, section, level, script)
                else Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {   // HSK-064
                    Text(
                        appStrings().text(if (slot.error == null) "No HSK data" else if (section == HskSection.GRAMMAR) "Unable to load grammar" else "Unable to load HSK words"),
                        style = MaterialTheme.typography.titleMedium,
                        color = LocalDictionaryPalette.current.muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun HskGrid(session: AppSession, slot: HskState.Slot, model: HskGridModel, section: HskSection, level: Int, script: Script) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val mode = model.identity.mode
    // GLB-030: a superseded grid stays visible but inert until its replacement arrives (HSK-085).
    val stale = slot.loading && slot.wanted != model.identity
    val playing by session.playing.collectAsState()
    val top = session.routes.lastOrNull()
    val selectedId = (top as? DetailRoute.Entry)?.takeIf { it.mode == mode }?.entryId
    val bottomInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = hskColumnCount(maxWidth.value)
        val list = remember(slot) { slot.grid.railList() }
        KeepInView(list, remember(model, top) {
            model.items.indexOfFirst {
                when (it) {
                    is HskGridItem.Entry -> it.card.id == selectedId
                    is HskGridItem.Point -> top is DetailRoute.Lesson && it.point.lessons.any { lesson -> lesson.id == top.lessonId }
                    is HskGridItem.Lesson -> top is DetailRoute.Lesson && it.lesson.id == top.lessonId
                    is HskGridItem.Category -> false
                }
            }
        }, columns)
        // Grammar is not in alphabetical order, or has letters of no use: no A–Z rail (HSK-017).
        val rail = model.letters.size > 1
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(columns),
            state = slot.grid,
            modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = if (rail) RailWidth else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalItemSpacing = 0.dp,
            // HSK-014
            contentPadding = PaddingValues(top = if (section == HskSection.WORDS) WordsKnownHeight else 8.dp, bottom = bottomInset + 16.dp + LocalSheetInset.current),
        ) {
            items(
                count = model.items.size,
                key = { model.items[it].key },
                contentType = { model.items[it]::class },
                span = { if (model.items[it] is HskGridItem.Category) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane },
            ) { index ->
                when (val item = model.items[index]) {
                    is HskGridItem.Category -> SectionLabel(
                        item.name.text(strings.lang), modifier = Modifier.padding(top = if (index == 0) 4.dp else 12.dp, bottom = 4.dp),
                    )
                    is HskGridItem.Point -> GrammarPointCard(
                        item.point, script,
                        expanded = slot.insideExpanded[item.key] == true,
                        onExpand = { slot.insideExpanded[item.key] = true },
                        onOpen = { session.openLesson(it.id, it.slug, mode = mode) },
                    )
                    is HskGridItem.Lesson -> LessonRow(
                        item.lesson.title.plainText(script), selected = (top as? DetailRoute.Lesson)?.lessonId == item.lesson.id,
                    ) { session.openLesson(item.lesson.id, item.lesson.slug, mode = mode) }
                    is HskGridItem.Entry -> {
                        val card = item.card
                        EntryCardView(
                            card = card,
                            onClick = { if (!stale) session.openEntry(card.id, mode) },
                            selected = card.id == selectedId,
                            containerColor = palette.hskTint(level),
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
        // Above the first card, and gone with it: an item of its own would shift the places the letters jump to.
        if (section == HskSection.WORDS) Box(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = if (rail) RailWidth else 16.dp).height(WordsKnownHeight)
                .graphicsLayer { translationY = if (slot.grid.firstVisibleItemIndex == 0) -slot.grid.firstVisibleItemScrollOffset.toFloat() else -size.height * 2 },
        ) { WordsKnown(session, model) }
        if (rail) IndexRail(
            list, model.letters, model.identity, strings.text("Jump to letter"),
            Modifier.align(Alignment.TopEnd).padding(top = 8.dp, bottom = bottomInset + 8.dp + LocalSheetInset.current),
            color = palette.hsk(level), tint = palette.hskTint(level),
        )
    }
}

private val WordsKnownHeight = 40.dp

/** HSK-106: how many words of the level the user knows, and how many there are. */
@Composable
private fun WordsKnown(session: AppSession, model: HskGridModel) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val knowledge = session.desk.knowledge(model.identity.mode)
    val known = remember(model, knowledge) {
        model.items.count { it is HskGridItem.Entry && knowledge.verdict(it.card.wordIds.ifEmpty { listOf(it.card.id) }, model.identity.level).known }
    }
    Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(strings.text("{0} words known", grouped(known)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = palette.hsk(model.identity.level))
        Text(strings.text("{0} in total", grouped(model.items.count { it is HskGridItem.Entry })), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
    }
}

/** A lesson outside HSK (HSK-104): its title alone, over a hairline. */
@Composable
private fun LessonRow(title: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (selected) palette.accentSoft else Color.Transparent).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = palette.fg)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.muted)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
    }
}

/** Shape-matched loading placeholder (HSK-063): cards of varied heights, not scrollable. */
@Composable
private fun HskSkeleton() {
    val bottomInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(hskColumnCount(maxWidth.value)),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = RailWidth),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalItemSpacing = 0.dp,
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomInset + 16.dp),
        ) {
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
