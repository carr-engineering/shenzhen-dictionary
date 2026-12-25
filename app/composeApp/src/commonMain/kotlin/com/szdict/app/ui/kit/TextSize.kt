package com.szdict.app.ui.kit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.szdict.core.api.TextSize
import kotlin.math.roundToInt

/** SET-027: the app's own text size goes no further than this; a larger system size is kept. */
internal const val MaxTextScale = 2f

/** The scale without the hair's breadth WebFont.kt adds to have text shaped again. */
private fun plain(scale: Float): Float = ((scale * 100).roundToInt() / 100f).coerceAtLeast(0.01f)

/** The text scale of [size] on a device whose own is [system]. */
internal fun textScale(system: Float, size: TextSize): Float =
    system * size.scale.coerceAtMost((MaxTextScale / plain(system)).coerceAtLeast(1f))

/** Draws [content] with the text size the person chose, on top of the system's. */
@Composable
internal fun WithTextSize(size: TextSize, content: @Composable () -> Unit) {
    val system = LocalDensity.current
    // The default keeps the system's own object: Android's scales large text less than small.
    val density = remember(system, size) { if (size == TextSize.DEFAULT) system else Density(system.density, textScale(system.fontScale, size)) }
    CompositionLocalProvider(LocalDensity provides density, content = content)
}

/** For labels in a bar of fixed size: their text grows to [max] and no further. */
@Composable
internal fun TextSizeAtMost(max: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val capped = remember(density, max) {
        val scale = plain(density.fontScale)
        if (scale <= max) density else Density(density.density, density.fontScale * max / scale)
    }
    CompositionLocalProvider(LocalDensity provides capped, content = content)
}

/** A platform dialog or menu starts again from the system's text size: this hands it the app's. */
@Composable
internal fun keepTextSize(content: @Composable () -> Unit): @Composable () -> Unit {
    val density = LocalDensity.current
    return { CompositionLocalProvider(LocalDensity provides density, content = content) }
}

/** The height of a control [this] high at the normal size, whose line of text is [line] high. */
@Composable
internal fun Dp.growingWithText(line: Dp = 20.dp): Dp = this + line * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)

/**
 * One-line labels that share a row in equal parts: [content] gets the one style all of them fit in.
 * They grow with the text size as far as there is room, never below about the normal size.
 */
@Composable
internal fun FittingLabels(
    labels: List<String>,
    style: TextStyle,
    /** What of each part is not text: its padding on both sides and the gap to the next. */
    taken: Dp,
    modifier: Modifier = Modifier,
    content: @Composable (TextStyle) -> Unit,
) {
    val scale = plain(LocalDensity.current.fontScale)
    if (scale <= 1f || labels.isEmpty()) return Box(modifier, propagateMinConstraints = true) { content(style) }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val room = with(LocalDensity.current) { (maxWidth / labels.size - taken).toPx() }
        val fitted = remember(labels, style, room, scale, measurer) {
            val widest = labels.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }
            // Two per cent to spare: glyph widths round.
            val part = (room * 0.98f / widest.coerceAtLeast(1)).coerceIn(0.9f / scale, 1f)
            if (part == 1f) style else style.copy(
                fontSize = style.fontSize * part,
                letterSpacing = if (style.letterSpacing.isSpecified) style.letterSpacing * part else style.letterSpacing,
            )
        }
        content(fitted)
    }
}

/**
 * The width a layout may count on: larger text needs more room, so panes and the wide rail give way
 * earlier. Half the growth is taken off, as cards also wrap.
 */
internal fun layoutWidth(window: Dp, textScale: Float): Dp = window / (1f + (textScale - 1f).coerceAtLeast(0f) * 0.5f)
