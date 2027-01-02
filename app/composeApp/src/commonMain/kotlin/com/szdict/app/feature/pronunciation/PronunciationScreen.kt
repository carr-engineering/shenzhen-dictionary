package com.szdict.app.feature.pronunciation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollable2DState
import androidx.compose.foundation.gestures.scrollable2D
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import com.szdict.app.DetailRoute
import com.szdict.app.PracticeRequest
import com.szdict.app.ui.kit.LocalReduceMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.feature.settings.RouteScaffold
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.OutlinedActionButton
import com.szdict.app.ui.kit.PlayButton
import com.szdict.app.ui.kit.SectionLabel
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.UiLang
import com.szdict.recognition.pronunciation.SoundState

/** VOICE-110: every syllable in one chart; tapping one opens its sound, with its tones, to hear and to say. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PronunciationScreen(session: AppSession, route: DetailRoute.Pronunciation, onBack: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val data = rememberPronunciationData()
    val holder = remember(session) { PracticeHolder.of(session) }
    val scope = rememberCoroutineScope()
    /** The open sound, `qi1`. */
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val panel = remember { SoundPanelState() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The sound stands beside the chart, or in a panel over it.
        val low = maxHeight < 480.dp
        val wide = maxWidth >= if (low) 560.dp else 720.dp
        val beside = if (maxWidth >= 1100.dp) 448.dp else if (low) (maxWidth * .5f).coerceIn(300.dp, 384.dp) else 384.dp
        val picture = if (low) 62.dp else (maxHeight * .24f).coerceIn(150.dp, 214.dp)
        val open = !wide && picked != null
        val close: () -> Unit = {
            if (session.playing.value is PracticeHolder.SoundKey) session.stopPlayback()
            scope.launch { panel.height.animateTo(0f, tween(220)); picked = null }
        }
        val pick: (String) -> Unit = { picked = it }
        // A tap on the chart says the syllable too, with the mouth of the pane.
        val openSound: (String) -> Unit = { syllable ->
            picked = syllable
            if (data != null) holder.playSyllable(syllable, mouth = mouthName(route.key), plan = data.mouthPlan(syllable))
        }
        BackHandler(enabled = open) { close() }
        RouteScaffold(strings.text("Pronunciation"), { if (open) close() else onBack() }, wide = wide) { _ ->
            if (data != null) {
                if (wide) Row(Modifier.fillMaxSize()) {
                    Chart(session, data, (picked ?: FIRST).toneless, openSound, 0.dp, Modifier.weight(1f))
                    Box(Modifier.width(1.dp).fillMaxHeight().background(palette.border))
                    val syllable = picked ?: FIRST
                    SoundPane(
                        session, data, route.key, syllable, pick, picture, full = !low, low = low,
                        Modifier.width(beside).fillMaxHeight().background(palette.panel),
                    )
                } else BoxWithConstraints(Modifier.fillMaxSize()) {
                    // The rows around the open syllable stay in view above it.
                    val half = (maxHeight - 126.dp).coerceIn(280.dp, 648.dp).coerceAtMost(maxHeight)
                    // The chart gives way once the panel covers it, not before.
                    val halfPx = with(LocalDensity.current) { half.toPx() }
                    val up by remember(halfPx) { derivedStateOf { panel.height.value >= halfPx - 2 } }
                    Chart(session, data, picked?.toneless.takeIf { open }, openSound, if (open && up) half - 18.dp else 0.dp, Modifier.fillMaxSize())
                    picked?.let { syllable ->
                        SoundPanel(panel, half, maxHeight, close, Modifier.align(Alignment.BottomCenter)) { drag, handle ->
                            // The result needs the whole page.
                            val last = holder.lastAt(route.key)
                            val before = remember { last }
                            LaunchedEffect(last) { if (last !== before) panel.large = true }
                            SoundPane(session, data, route.key, syllable, pick, if (half < 600.dp) 116.dp else 140.dp, full = panel.large, low = low, Modifier.fillMaxSize(), drag, handle = handle)
                        }
                    }
                }
            }
        }
    }
}

/** What a wide window shows beside the chart at first. */
private const val FIRST = "qi1"

/** How high the panel of the open sound is, in pixels. */
internal class SoundPanelState { val height = Animatable(0f); var large by mutableStateOf(false) }

/** VOICE-112: the open sound over the lower part of the chart. Its head drags it up to the whole page, or down to close it. */
@Composable
private fun SoundPanel(state: SoundPanelState, half: Dp, full: Dp, onClose: () -> Unit, modifier: Modifier, content: @Composable (Modifier, @Composable () -> Unit) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val scope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    val density = LocalDensity.current
    val halfPx = with(density) { half.toPx() }
    val fullPx = with(density) { full.toPx() }
    LaunchedEffect(halfPx, fullPx, state.large) { (if (state.large) fullPx else halfPx).let { if (still) state.height.snapTo(it) else state.height.animateTo(it, tween(300)) } }
    DisposableEffect(state) { onDispose { state.large = false } }
    val drag = rememberDraggableState { by -> scope.launch { state.height.snapTo((state.height.value - by).coerceIn(0f, fullPx)) } }
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    Surface(
        modifier.fillMaxWidth().layout { measurable, constraints ->
            val high = state.height.value.roundToInt().coerceIn(0, constraints.maxHeight)
            // Not squeezed while it opens and closes: its lower end is out of sight.
            val placed = measurable.measure(constraints.copy(minHeight = 0, maxHeight = maxOf(high, halfPx.roundToInt().coerceAtMost(constraints.maxHeight))))
            layout(placed.width, high) { placed.place(0, 0) }
        },
        shape = shape, color = palette.panel, contentColor = palette.fg, border = BorderStroke(1.dp, palette.border), shadowElevation = 8.dp,
    ) {
        val name = strings.text(if (state.large) "Make smaller" else "Make larger")
        content(
            Modifier.draggable(drag, Orientation.Vertical, onDragStopped = { velocity ->
                val aim = state.height.value - velocity * .15f
                when {
                    aim < halfPx * .6f -> onClose()
                    else -> {
                        val large = aim > (halfPx + fullPx) / 2
                        state.large = large
                        state.height.animateTo(if (large) fullPx else halfPx, tween(220))
                    }
                }
            }),
        ) {
            Box(Modifier.fillMaxWidth().height(24.dp).clickable(onClickLabel = name) { state.large = !state.large }.semantics { contentDescription = name; role = Role.Button }, Alignment.Center) {
                Box(Modifier.size(38.dp, 4.dp).background(palette.fg.copy(alpha = .22f), CircleShape))
            }
        }
    }
}

// ---------------------------------------------------------------------- chart

private val HeadWidth = 44.dp
private val HeadHeight = 38.dp
/** The space after a consonant that ends a group: lips, tip, back, flat, curled. */
private val GroupGap = 8.dp
private val CellHeight = 46.dp
/** A wider gap after these consonants: lips, tip, back, flat, curled. */
private val GroupEnds = setOf("", "f", "l", "h", "x", "r")

/** The chart of every syllable, one table that scrolls both ways under its headings. [selected]: the open syllable. The lower [covered] of it lies under the panel. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chart(session: AppSession, data: PronunciationData, selected: String?, onPick: (String) -> Unit, covered: Dp, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val settings by session.settings.collectAsState()
    val progress = remember(settings.practiceResults) { PracticeProgress.decode(settings.practiceResults) }
    val finals = remember(data) { data.groups.flatMap { it.second } }
    val rows = remember(finals) { data.rows.filter { row -> finals.any { data.syllable(row, it) != null } } }
    val across = rememberScrollState()
    val down = rememberLazyListState()
    val row = remember(rows, selected) { rows.indexOfFirst { r -> selected != null && finals.any { data.syllable(r, it) == selected } } }
    val column = remember(finals, selected) { finals.indexOfFirst { f -> row >= 0 && data.syllable(rows[row], f) == selected } }
    val scope = rememberCoroutineScope()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val band = palette.border.copy(alpha = .5f).compositeOver(palette.bg)
    // The table reaches the edges of the screen; a syllable is marked where it stands, with no caption.
    BoxWithConstraints(modifier) {
        // Wider than the screen, it scrolls sideways under its headings.
        val cell = ((maxWidth - HeadWidth) / finals.size).coerceIn(56.dp, 84.dp)
        val density = LocalDensity.current
        LaunchedEffect(row, column, covered) {
            if (row < 0) return@LaunchedEffect
            // Once the panel has taken its place.
            repeat(2) { withFrameNanos { } }
            val seen = down.layoutInfo.let { info -> info.visibleItemsInfo.any { it.index == row && it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset - info.afterContentPadding } }
            if (!seen) down.animateScrollToItem((row - 1).coerceAtLeast(0))
            val cellPx = with(density) { cell.toPx() }
            val left = column * cellPx
            val room = across.viewportSize
            if (left < across.value || left + cellPx > across.value + room) across.animateScrollTo((left - (room - cellPx) / 2).roundToInt().coerceAtLeast(0))
        }
        // One drag moves the table both ways at once, so that it follows the finger diagonally. The two scrollers below only
        // follow it (they take no gestures of their own), which also keeps the headings fixed at the edges.
        val drag = rememberScrollable2DState { delta ->
            val x = across.dispatchRawDelta(-delta.x)
            val y = down.dispatchRawDelta(-delta.y)
            androidx.compose.ui.geometry.Offset(-x, -y)
        }
        Column(
            Modifier.padding(bottom = covered).scrollable2D(drag).semantics {
                // What the two scrollers would say on their own, for those who move by their screen reader.
                horizontalScrollAxisRange = ScrollAxisRange({ across.value.toFloat() }, { across.maxValue.toFloat() })
                verticalScrollAxisRange = ScrollAxisRange({ down.firstVisibleItemIndex.toFloat() }, { (rows.size - 1).toFloat() })
                scrollBy { x, y ->
                    scope.launch { across.scrollBy(x); down.scrollBy(y) }
                    true
                }
            },
        ) {
            // The headings are a band of their own, a line between each two of them and one under the row and beside the column.
            Row(Modifier.fillMaxWidth().height(HeadHeight).background(band)) {
                Box(Modifier.width(HeadWidth).fillMaxHeight().drawBehind { line(palette.border, right = true, bottom = true) })
                Row(Modifier.weight(1f).fillMaxHeight().horizontalScroll(across, enabled = false)) {
                    finals.forEachIndexed { i, f -> Head(soundLabel(f), i == column, Modifier.width(cell).fillMaxHeight(), band, right = true) }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
            LazyColumn(Modifier.weight(1f), down, contentPadding = PaddingValues(bottom = 8.dp + if (covered == 0.dp) bottom else 0.dp), userScrollEnabled = false) {
                itemsIndexed(rows, key = { _, r -> r }) { n, r ->
                    val gap = if (r in GroupEnds) GroupGap else 0.dp
                    Row(Modifier.fillMaxWidth().height(CellHeight + gap), verticalAlignment = Alignment.Top) {
                        // The column of consonants is styled like the row of vowels: the same band, and a line between each two and beside it.
                        Head(r, n == row, Modifier.width(HeadWidth).fillMaxHeight(), band, right = true, bottom = true)
                        Row(Modifier.weight(1f).horizontalScroll(across, enabled = false)) {
                            for (f in finals) {
                                val syllable = remember(r, f) { data.syllable(r, f) }
                                if (syllable == null) Box(Modifier.size(cell, CellHeight)) else Cell(syllable, progress.cell(syllable), syllable == selected, cell) { onPick(syllable + data.tones(syllable).first()) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A consonant or a vowel at the edge of the chart; [on] for those of the open syllable. A line closes it on the [right] or at the [bottom]. */
@Composable
private fun Head(text: String, on: Boolean, modifier: Modifier, base: Color, right: Boolean = false, bottom: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    Box(
        modifier.background(base).background(if (on) palette.accentSoft else Color.Transparent).drawBehind { line(palette.border, right, bottom) },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, textAlign = TextAlign.Center, color = if (on) palette.accent else palette.fg, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** A hairline along the right and the bottom edge of a heading. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.line(color: Color, right: Boolean, bottom: Boolean) {
    val width = 1.dp.toPx()
    if (right) drawRect(color, androidx.compose.ui.geometry.Offset(size.width - width, 0f), androidx.compose.ui.geometry.Size(width, size.height))
    if (bottom) drawRect(color, androidx.compose.ui.geometry.Offset(0f, size.height - width), androidx.compose.ui.geometry.Size(size.width, width))
}

@Composable
private fun Cell(syllable: String, state: SoundState?, on: Boolean, width: Dp, open: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val written = syllable.replace('v', 'ü')
    val name = if (state == null) written else written + ", " + strings.text(stateName(state))
    val shape = RoundedCornerShape(9.dp)
    Box(
        Modifier.size(width, CellHeight).padding(2.dp).clip(shape)
            .background(if (on) palette.accent else if (state != null) palette.wash(state) else palette.bgSoft)
            .clickable(onClick = open).clearAndSetSemantics { contentDescription = name; selected = on; role = Role.Button; onClick(null) { open(); true } },
        contentAlignment = Alignment.Center,
    ) {
        Text(written, fontSize = if (written.length > 5) 13.sp else 15.sp, maxLines = 1, softWrap = false, color = if (on) palette.onAccent else palette.fg)
        if (state != null) Box(Modifier.align(Alignment.TopEnd).padding(3.dp)) { StateMark(state, 10.dp, if (on) palette.onAccent else palette.ink(state)) }
    }
}

// ---------------------------------------------------------------------- tones

/** A word for each pair of tones: 1st + 1st, 1st + 2nd… to 4th + neutral. Simplified, traditional, pinyin. */
internal val TonePairs: List<List<String>> = """
    今天 今天 jin1 tian1|中国 中國 zhong1 guo2|身体 身體 shen1 ti3|高兴 高興 gao1 xing4|妈妈 媽媽 ma1 ma5
    明天 明天 ming2 tian1|学习 學習 xue2 xi2|牛奶 牛奶 niu2 nai3|学校 學校 xue2 xiao4|名字 名字 ming2 zi5
    老师 老師 lao3 shi1|起床 起床 qi3 chuang2|你好 你好 ni3 hao3|马上 馬上 ma3 shang4|我们 我們 wo3 men5
    汽车 汽車 qi4 che1|地图 地圖 di4 tu2|电影 電影 dian4 ying3|再见 再見 zai4 jian4|爸爸 爸爸 ba4 ba5
""".trimIndent().split('\n', '|').map { it.trim().split(' ') }
