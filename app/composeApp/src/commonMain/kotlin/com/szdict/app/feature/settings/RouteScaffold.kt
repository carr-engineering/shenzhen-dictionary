package com.szdict.app.feature.settings

import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.kit.WithTooltip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.rememberTextMeasurer
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette

/** Readable content width of the Settings-family routes (GLB-067). */
internal val ReadableWidth: Dp = 720.dp

/**
 * Frame of a pushed full-screen route (SET-005, SET-090): a top bar with a back/up control and
 * the title, drawn below the status bar, over a single centred pane of readable width.
 * [content] fills the whole width, so that it scrolls from the sides of a wide window too, and keeps what it shows
 * `side` away from both edges.
 */
@Composable
internal fun RouteScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** At the end of the top bar. */
    action: (@Composable () -> Unit)? = null,
    /** The top bar is as wide as the window, for a page that is, too. */
    wide: Boolean = false,
    /** In place of the title's text, for a title that is a control. */
    heading: (@Composable () -> Unit)? = null,
    /** Under the bar, above its line: tabs or a search field. */
    below: (@Composable () -> Unit)? = null,
    /** How wide the bar grows; [content] gets its side margins for the readable width in any case. */
    barWidth: Dp = if (wide) Dp.Infinity else ReadableWidth,
    /** The bar with the title and the back arrow folds away as the content scrolls up, and comes back as it scrolls down; [below] stays. */
    collapsing: Boolean = false,
    content: @Composable (side: Dp) -> Unit,
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val fold = remember { BarFold() }
    Column(modifier.fillMaxSize().background(palette.bg).then(if (collapsing) Modifier.nestedScroll(fold) else Modifier)) {
        Box(Modifier.fillMaxWidth().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Row(
                // Under the status bar, which stays: only the bar itself folds.
                (if (collapsing) Modifier.foldedBy(fold) else Modifier).widthIn(max = barWidth).fillMaxWidth().height(56.dp.growingWithText(28.dp)).padding(start = 8.dp, end = if (action != null) 12.dp else 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) WithTooltip(strings.text("Back")) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = strings.text("Back"), tint = palette.fg)
                    }
                }
                if (heading != null) Box(Modifier.weight(1f)) { heading() }
                else BoxWithConstraints(Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 16.dp)) {
                    val style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                    val measurer = rememberTextMeasurer()
                    // A little smaller beside what stands at the end of the bar, before it is cut.
                    val part = remember(title, style, constraints.maxWidth, measurer) {
                        (constraints.maxWidth * 0.98f / measurer.measure(title, style, softWrap = false, maxLines = 1).size.width.coerceAtLeast(1)).coerceIn(0.75f, 1f)
                    }
                    Text(
                        title,
                        style = style.copy(fontSize = style.fontSize * part),
                        color = palette.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                action?.invoke()
            }
        }
        below?.invoke()
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            content((maxWidth - ReadableWidth).coerceAtLeast(0.dp) / 2 + 20.dp)
        }
    }
}

/** How far the bar of a [RouteScaffold] has folded up: 0 when whole, [-height][height] when gone. Follows the scroll of what lies under it. */
private class BarFold : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
    var height = 0f

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (height > 0f) offset = (offset + available.y).coerceIn(-height, 0f)
        return Offset.Zero
    }

    /** Where the scroll ended, the bar is whole or gone, not half. */
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (height > 0f && offset != 0f && offset != -height) {
            animate(offset, if (offset > -height / 2) 0f else -height) { value, _ -> offset = value }
        }
        return Velocity.Zero
    }
}

/** The bar as high as it is left, its content moving up and fading out with it. */
private fun Modifier.foldedBy(fold: BarFold): Modifier = clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    fold.height = placeable.height.toFloat()
    val shown = (placeable.height + fold.offset.roundToInt()).coerceAtLeast(0)
    layout(placeable.width, shown) { placeable.place(0, fold.offset.roundToInt()) }
}.graphicsLayer { alpha = if (fold.height > 0f) 1f + fold.offset / fold.height else 1f }
