package com.szdict.app.feature.books

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.texts
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** While the reader moves the page, not the voice: where it is in the chapter, on the right edge (TXT-135). */
@Composable
internal fun ScrollMark(chapter: ShownChapter, list: LazyListState, size: Float, top: Dp, bottom: Dp, quiet: () -> Boolean) {
    val palette = LocalDictionaryPalette.current
    val scroll = remember(chapter, size) { ChapterScroll(blockLines(chapter.blocks)) }
    var moving by remember { mutableStateOf(false) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress && !quiet() }.collectLatest { if (it) moving = true else { delay(900); moving = false } }
    }
    val alpha = animateFloatAsState(if (moving) 1f else 0f, if (LocalReduceMotion.current) snap() else tween(if (moving) 120 else 400))
    val shown by remember { derivedStateOf { alpha.value > 0f } }
    if (!shown) return
    // Its length is chosen when it appears and then stays: only the place moves.
    val mark = remember(scroll) { mutableStateOf<Mark?>(null) }
    LaunchedEffect(scroll, list) {
        scroll.forget()
        snapshotFlow { list.layoutInfo }.collect { info ->
            val seen = info.visibleItemsInfo.map { SeenBlock(it.index, it.offset, it.size) }
            val end = info.viewportEndOffset - info.afterContentPadding
            if (!scroll.update(seen, end)) return@collect
            mark.value = Mark(scroll.at, mark.value?.share ?: scroll.share(end))
        }
    }
    // Read only while drawing: the page is not composed again for it.
    Canvas(Modifier.fillMaxSize().padding(top = top, bottom = bottom).graphicsLayer { this.alpha = alpha.value }.clearAndSetSemantics { }) {
        val m = mark.value ?: return@Canvas
        if (m.share >= 1f) return@Canvas   // all of it is on the screen
        val length = (this.size.height * m.share).coerceAtLeast(44.dp.toPx()).coerceAtMost(this.size.height)
        val width = 4.dp.toPx()
        drawRoundRect(
            palette.accent.copy(alpha = 0.7f), Offset(this.size.width - width - 4.dp.toPx(), (this.size.height - length) * m.at),
            Size(width, length), CornerRadius(width / 2f),
        )
    }
}

private class Mark(val at: Float, val share: Float)

/** About how many lines each block takes, and the end of the chapter as the last one: only until it has been seen. */
private fun blockLines(blocks: List<Block>): FloatArray = FloatArray(blocks.size + 1) { i ->
    when (val block = blocks.getOrNull(i)) {
        null -> 3f
        is Block.Image -> 10f
        else -> ceil(block.texts.sumOf { it.text.length } / 28f).coerceAtLeast(1f) + 0.5f
    }
}

/** A block on the screen: its top from the top of the text area, and its height, in pixels. */
internal class SeenBlock(val index: Int, val offset: Int, val size: Int)

/**
 * The place of the scroll mark in a chapter. The height of what was never on the screen is only guessed, from
 * [lines], so the place is not worked out anew from the guess each time, which made it jump. It moves on by what the
 * page moved, as a part of what is left in that direction: always the way of the finger, evenly, and at the ends of
 * the chapter exactly at its own ends.
 */
internal class ChapterScroll(private val lines: FloatArray) {
    private val heights = FloatArray(lines.size)
    private var before: List<SeenBlock> = emptyList()
    private var above = 0f
    private var below = 0f

    /** 0 at the start of the chapter, 1 at its end. */
    var at = 0f
        private set

    /** The next place is worked out anew: the page may have moved unseen. */
    fun forget() { before = emptyList() }

    /** [end]: the bottom of the text area, from its top. False when nothing is on the screen. */
    fun update(seen: List<SeenBlock>, end: Int): Boolean {
        val first = seen.firstOrNull() ?: return false
        val last = seen.last()
        for (b in seen) if (b.index in heights.indices) heights[b.index] = b.size.toFloat()
        var known = 0f
        var knownLines = 0f
        for (i in heights.indices) if (heights[i] > 0f) { known += heights[i]; knownLines += lines[i] }
        val line = if (knownLines > 0f) known / knownLines else 1f
        fun height(i: Int) = if (heights[i] > 0f) heights[i] else lines[i] * line
        var over = -first.offset.toFloat()
        for (i in 0 until first.index.coerceAtMost(lines.size)) over += height(i)
        var under = (last.offset + last.size - end).toFloat()
        for (i in last.index + 1 until lines.size) under += height(i)
        above = over.coerceAtLeast(0f)
        below = under.coerceAtLeast(0f)

        val same = before.firstNotNullOfOrNull { b -> seen.firstOrNull { it.index == b.index }?.let { b.offset - it.offset } }
        at = when {
            above < 1f -> 0f
            below < 1f -> 1f
            same == null -> above / (above + below)
            same > 0 -> at + (1f - at) * same / (below + same)
            else -> at - at * abs(same) / (above + abs(same))
        }
        before = seen
        return true
    }

    /** The part of the chapter that a text area of [height] shows. */
    fun share(height: Int): Float = height / (height + above + below).coerceAtLeast(1f)
}
