package com.szdict.app.feature.hsk

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Width of the letter rail, which is also the grid's end margin: the rail never covers a card. */
internal val HskRailWidth = 28.dp
private val MaxSlot = 22.dp
private val MinLetterPitch = 13.dp
private val BubbleSize = 56.dp

/**
 * The A–Z rail (HSK-017): the initials present in the level at the top of the grid. Pressing or
 * dragging jumps the grid to a letter; scrolling the grid moves the marked letter. The level does not
 * change during a drag.
 */
@Composable
internal fun HskLetterRail(grid: LazyStaggeredGridState, model: HskGridModel, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val label = appStrings().text("Jump to letter")
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    // The level a drag started in, the letter picked, and where the grid came to rest for it.
    var dragLevel by remember(model.identity) { mutableStateOf<Int?>(null) }
    var picked by remember(model.identity) { mutableStateOf<HskLetterStop?>(null) }
    var pickedAt by remember(model.identity) { mutableStateOf<Pair<Int, Int>?>(null) }
    // Counts picks: the same letter picked again after scrolling away must jump again.
    var request by remember(model.identity) { mutableIntStateOf(0) }

    val topLevel by remember(model, grid) { derivedStateOf { model.levelAt(grid.firstVisibleItemIndex) } }
    val level = dragLevel ?: topLevel ?: return
    val stops = model.lettersByLevel[level].orEmpty()
    if (stops.size < 2) return
    // A letter near the end of the grid cannot reach the top, and in two columns its neighbour may share
    // the first row: the picked letter stays marked until the grid moves again.
    val current by remember(model, grid, stops) {
        derivedStateOf {
            picked?.takeIf { it in stops && (dragLevel != null || pickedAt == null || pickedAt == grid.position()) }
                ?: stops.lastOrNull { it.index <= grid.firstVisibleItemIndex } ?: stops.first()
        }
    }
    LaunchedEffect(model.identity, grid) {
        snapshotFlow { request to picked }.collectLatest { (_, stop) ->
            if (stop != null) {
                grid.scrollToItem(stop.index)
                pickedAt = grid.position()
            }
        }
    }
    val pick: (HskLetterStop) -> Unit = { stop ->
        if (picked != stop || pickedAt != grid.position()) {
            if (current != stop) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            pickedAt = null
            picked = stop
            request++
        }
    }

    BoxWithConstraints(modifier.width(HskRailWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
        val slot = minOf(MaxSlot, maxHeight / stops.size)
        // On a short screen only every nth letter is drawn; every letter can still be reached.
        val step = ceil(MinLetterPitch / slot).toInt().coerceAtLeast(1)
        val slotPx = with(density) { slot.toPx() }
        val currentStops by rememberUpdatedState(stops)
        val currentLevel by rememberUpdatedState(level)
        val currentSlot by rememberUpdatedState(slotPx)
        val currentPick by rememberUpdatedState(pick)
        val at = stops.indexOf(current).coerceAtLeast(0)
        Box(
            Modifier.fillMaxWidth().height(slot * stops.size)
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = "${hskLevelLabel(level)} ${current.letter}"
                    progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..stops.lastIndex.toFloat(), (stops.size - 2).coerceAtLeast(0))
                    setProgress { value -> pick(stops[value.roundToInt().coerceIn(stops.indices)]); true }
                }
                .pointerInput(model.identity) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume() // the pager underneath must not start a swipe
                        val letters = currentStops
                        fun follow(y: Float) = currentPick(letters[(y / currentSlot).toInt().coerceIn(letters.indices)])
                        dragLevel = currentLevel
                        try {
                            follow(down.position.y)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                follow(change.position.y)
                                change.consume()
                            }
                        } finally {
                            dragLevel = null
                        }
                    }
                },
        ) {
            Column {
                stops.forEachIndexed { i, stop ->
                    Box(Modifier.fillMaxWidth().height(slot), contentAlignment = Alignment.Center) {
                        val marked = i == at
                        if (marked) Box(Modifier.requiredSize(18.dp).background(palette.hskTint(level), CircleShape))
                        if (marked || (i % step == 0 && (step == 1 || kotlin.math.abs(i - at) >= step))) {
                            Text(
                                stop.letter.toString(),
                                // The rail has a fixed pitch, so its letters do not grow with the font scale.
                                fontSize = with(density) { 11.dp.toSp() },
                                lineHeight = with(density) { 13.dp.toSp() },
                                fontWeight = if (marked) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (marked) palette.hsk(level) else palette.muted,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            if (dragLevel != null) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd)
                        .offset(x = -(HskRailWidth + 12.dp), y = slot * at + slot / 2 - BubbleSize / 2)
                        .requiredSize(BubbleSize),
                    shape = CircleShape,
                    color = palette.panel,
                    border = BorderStroke(2.dp, palette.hsk(level)),
                    shadowElevation = 6.dp,
                ) {
                    Box(Modifier.size(BubbleSize), contentAlignment = Alignment.Center) {
                        Text(current.letter.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = palette.hsk(level))
                    }
                }
            }
        }
    }
}

private fun LazyStaggeredGridState.position(): Pair<Int, Int> = firstVisibleItemIndex to firstVisibleItemScrollOffset
