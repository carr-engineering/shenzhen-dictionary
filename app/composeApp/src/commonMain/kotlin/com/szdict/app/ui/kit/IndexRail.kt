package com.szdict.app.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Width of an index rail, which is also the list's end margin: the rail never covers a card. */
internal val RailWidth = 28.dp
private val ThumbHeight = 52.dp
private val BubbleSize = 56.dp

/** A stop of an index rail (HSK-017): its letter or number and the first item of the list to show for it. */
data class RailStop(val label: String, val index: Int)

/** A long list, for what moves it: its rail, and [KeepInView]. */
internal interface RailList {
    val first: Int
    val position: Pair<Int, Int>
    /** How many items there are, and how many are in view. */
    val count: Int
    val visible: Int
    /** How far the list has scrolled, 0 to 1: by items and the part of the first one that has gone. */
    val progress: Float
    /** Whether all of an item is in view. */
    fun shows(index: Int): Boolean
    suspend fun jumpTo(index: Int)
}

internal fun LazyStaggeredGridState.railList(): RailList = object : RailList {
    override val first get() = firstVisibleItemIndex
    override val position get() = firstVisibleItemIndex to firstVisibleItemScrollOffset
    override val count get() = layoutInfo.totalItemsCount
    override val visible get() = layoutInfo.visibleItemsInfo.size
    override val progress: Float get() {
        val items = layoutInfo.visibleItemsInfo
        val top = items.firstOrNull() ?: return 0f
        val span = (layoutInfo.totalItemsCount - items.size).coerceAtLeast(1)
        val gone = (-top.offset.y).coerceAtLeast(0).toFloat() / top.size.height.coerceAtLeast(1)
        return ((top.index + gone) / span).coerceIn(0f, 1f)
    }
    override fun shows(index: Int) = layoutInfo.visibleItemsInfo.any { it.index == index && it.offset.y >= 0 && it.offset.y + it.size.height <= layoutInfo.viewportEndOffset }
    override suspend fun jumpTo(index: Int) = scrollToItem(index)
}

internal fun LazyGridState.railList(): RailList = object : RailList {
    override val first get() = firstVisibleItemIndex
    override val position get() = firstVisibleItemIndex to firstVisibleItemScrollOffset
    override val count get() = layoutInfo.totalItemsCount
    override val visible get() = layoutInfo.visibleItemsInfo.size
    override val progress: Float get() {
        val items = layoutInfo.visibleItemsInfo
        val top = items.firstOrNull() ?: return 0f
        val span = (layoutInfo.totalItemsCount - items.size).coerceAtLeast(1)
        val gone = (-top.offset.y).coerceAtLeast(0).toFloat() / top.size.height.coerceAtLeast(1)
        return ((top.index + gone) / span).coerceIn(0f, 1f)
    }
    override fun shows(index: Int) = layoutInfo.visibleItemsInfo.any { it.index == index && it.offset.y >= 0 && it.offset.y + it.size.height <= layoutInfo.viewportEndOffset }
    override suspend fun jumpTo(index: Int) = scrollToItem(index)
}

/**
 * A list in a wide window gives up columns for what is opened from it (GLB-127), and its items move: the one that is
 * open, [selected], is brought back into view. [selected] is negative when nothing is.
 */
@Composable
internal fun KeepInView(list: RailList, selected: Int, columns: Int) {
    val before = remember(list) { intArrayOf(columns) }
    LaunchedEffect(list, columns) {
        if (before[0] == columns) return@LaunchedEffect
        before[0] = columns
        withFrameNanos { }   // the items have their new places after the next layout
        if (selected >= 0 && !list.shows(selected)) list.jumpTo(selected)
    }
}

/**
 * The scroll bar at the side of a long list (HSK-017, RAD-003): a thick thumb that shows where the list stands. Pressing or dragging
 * it moves the list, and a bubble beside it names the group the list is at (a letter or a number of strokes). [identity] changes with the list.
 */
@Composable
internal fun IndexRail(
    list: RailList,
    stops: List<RailStop>,
    identity: Any,
    label: String,
    modifier: Modifier = Modifier,
    color: Color = LocalDictionaryPalette.current.accent,
    tint: Color = LocalDictionaryPalette.current.accentSoft,
) {
    if (stops.size < 2) return
    val palette = LocalDictionaryPalette.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    // Whether a drag is going on, how far down the track the thumb is held, and the item the list was asked to show.
    var dragging by remember(identity) { mutableStateOf(false) }
    var held by remember(identity) { mutableFloatStateOf(0f) }
    var target by remember(identity) { mutableIntStateOf(-1) }
    val groupAt: (Int) -> RailStop = { index -> stops.lastOrNull { it.index <= index } ?: stops.first() }
    val current by remember(identity, list, stops) { derivedStateOf { groupAt(if (dragging && target >= 0) target else list.first) } }
    LaunchedEffect(identity, list) {
        snapshotFlow { target }.collectLatest { if (it >= 0) list.jumpTo(it) }
    }
    val thumb = with(density) { ThumbHeight.toPx() }
    val widthNow by animateDpAsState(if (dragging) 14.dp else 8.dp, tween(120), label = "thumb")

    BoxWithConstraints(modifier.width(RailWidth).fillMaxHeight()) {
        val track = constraints.maxHeight.toFloat()
        val travel = (track - thumb).coerceAtLeast(1f)
        val currentList by rememberUpdatedState(list)
        val currentGroups by rememberUpdatedState(groupAt)
        val thumbTop = { if (dragging) held * travel else list.progress * travel }
        Box(
            Modifier.fillMaxSize()
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = current.label
                    val at = stops.indexOf(current).coerceAtLeast(0)
                    progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..stops.lastIndex.toFloat(), (stops.size - 2).coerceAtLeast(0))
                    setProgress { value -> target = stops[value.roundToInt().coerceIn(stops.indices)].index; true }
                }
                .pointerInput(identity, travel) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume() // the pager underneath must not start a swipe
                        val now = currentList
                        val span = (now.count - now.visible).coerceAtLeast(0)
                        val top = now.progress * travel
                        // Held where it was taken, or brought under the finger.
                        val grip = if (down.position.y in top..(top + thumb)) down.position.y - top else thumb / 2
                        var group = currentGroups(now.first)
                        fun follow(y: Float) {
                            held = ((y - grip) / travel).coerceIn(0f, 1f)
                            val index = (held * span).roundToInt()
                            val next = currentGroups(index)
                            if (next != group) { group = next; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            target = index
                        }
                        dragging = true
                        try {
                            follow(down.position.y)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                follow(change.position.y)
                                change.consume()
                            }
                        } finally {
                            dragging = false
                            target = -1
                        }
                    }
                },
        ) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(end = 4.dp)
                    .offset { IntOffset(0, thumbTop().roundToInt()) }
                    .size(widthNow, ThumbHeight)
                    .background(if (dragging) color else palette.muted.copy(alpha = .55f), RoundedCornerShape(50)),
            )
            if (dragging) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd)
                        .offset { IntOffset(-(with(density) { (RailWidth + 8.dp).roundToPx() }), (thumbTop() + (thumb - with(density) { BubbleSize.toPx() }) / 2).roundToInt()) }
                        // The rail is only 28 dp wide; the bubble beside it is measured freely, ending where the rail's edge begins.
                        .wrapContentSize(Alignment.TopEnd, unbounded = true)
                        .defaultMinSize(BubbleSize, BubbleSize),
                    shape = RoundedCornerShape(BubbleSize / 2),
                    color = palette.panel,
                    border = BorderStroke(2.dp, color),
                    shadowElevation = 6.dp,
                ) {
                    Box(Modifier.defaultMinSize(BubbleSize, BubbleSize).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(current.label, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = color, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
