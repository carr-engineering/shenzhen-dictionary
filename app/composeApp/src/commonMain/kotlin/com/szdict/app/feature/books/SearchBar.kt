package com.szdict.app.feature.books

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.growingWithText
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** How long the icon is on its way, in milliseconds. */
private const val TRAVEL = 420

/**
 * A page title that turns into a search field (TXT-124): the magnifier travels from the right to the left and
 * becomes the back arrow on its way, and goes back when the search is closed.
 */
@Composable
internal fun TitleOrSearch(
    title: String, hint: String, searching: Boolean, query: String, onQuery: (String) -> Unit, onSearch: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val reduce = LocalReduceMotion.current
    val progress by animateFloatAsState(if (searching) 1f else 0f, if (reduce) tween(160) else tween(TRAVEL, easing = FastOutSlowInEasing))
    // The icon wipes the title away and uncovers the search field behind it. Both start where the back button ends.
    fun wipe(search: Boolean) = if (reduce) Modifier else Modifier.drawWithContent {
        val slot = 48.dp.toPx()
        val icon = size.width + slot / 2 - (size.width + slot) * progress
        val reach = 16.dp.toPx() * if (search) 1f - progress else progress
        if (search) clipRect(left = icon + reach) { this@drawWithContent.drawContent() } else clipRect(right = icon - reach) { this@drawWithContent.drawContent() }
    }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp.growingWithText(28.dp)), verticalAlignment = Alignment.CenterVertically) {
            // The page's own arrow makes room for the one that arrives.
            WithTooltip(strings.text("Back")) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, strings.text("Back"), Modifier.graphicsLayer { alpha = if (reduce) 1f else (1f - progress * 3f).coerceIn(0f, 1f) }, tint = palette.fg)
                }
            }
            AnimatedContent(
                searching, Modifier.weight(1f), contentAlignment = Alignment.CenterStart,
                transitionSpec = {
                    if (reduce) fadeIn(tween(160)) togetherWith fadeOut(tween(110))
                    else EnterTransition.None togetherWith fadeOut(snap(delayMillis = TRAVEL))
                },
            ) { search ->
                if (search) {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    val style = MaterialTheme.typography.titleMedium.copy(color = palette.fg)
                    BasicTextField(
                        query, onQuery, wipe(true).fillMaxWidth().padding(horizontal = 8.dp).focusRequester(focus), singleLine = true, textStyle = style, cursorBrush = SolidColor(palette.accent),
                        decorationBox = { inner -> Box { if (query.isEmpty()) Text(hint, style = style, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis); inner() } },
                    )
                } else Text(
                    title, wipe(false).fillMaxWidth().padding(start = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = palette.fg,
                )
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                // Its icon is drawn over the row, where it can move.
                if (!searching) WithTooltip(hint) { IconButton(onClick = onSearch, Modifier.semantics { contentDescription = hint }) {} }
                androidx.compose.animation.AnimatedVisibility(searching && query.isNotEmpty(), enter = fadeIn(tween(160)), exit = fadeOut(tween(110))) {
                    WithTooltip(strings.text("Clear")) { IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, strings.text("Clear"), tint = palette.fg) } }
                }
            }
        }
        Canvas(Modifier.matchParentSize()) {
            val slot = 48.dp.toPx()
            if (reduce) searchToBack(0f, Offset(size.width - slot / 2, size.height / 2), palette.fg.copy(alpha = palette.fg.alpha * (1f - progress)))
            else searchToBack(progress, Offset(size.width - slot / 2 - (size.width - slot) * progress, size.height / 2), palette.fg)
        }
    }
}

/**
 * The magnifier at [t] 0 and the back arrow at 1, in the proportions of the icons of 24 dp. The handle is the
 * shaft: it turns level and grows, while the glass is unwound from where it meets the handle and the head of the
 * arrow is drawn from the same point.
 */
private fun DrawScope.searchToBack(t: Float, center: Offset, color: Color) {
    val unit = 1.dp.toPx()
    fun at(p: Offset) = center + (p - Offset(12f, 12f)) * unit
    val width = 2f * unit
    val joint = lerp(Offset(13.4f, 13.4f), Offset(5f, 12f), t)
    val end = lerp(Offset(19.2f, 19.2f), Offset(19f, 12f), t)
    drawLine(color, at(joint), at(end), width, StrokeCap.Round)
    val turn = atan2(end.y - joint.y, end.x - joint.x)
    val glass = (1f - t / 0.65f).coerceIn(0f, 1f)
    if (glass > 0f) {
        val radius = 5.5f
        val middle = joint - Offset(cos(turn), sin(turn)) * radius
        drawArc(
            color, turn * 180f / PI.toFloat(), -360f * glass, useCenter = false,
            topLeft = at(middle - Offset(radius, radius)), size = Size(radius * 2 * unit, radius * 2 * unit), style = Stroke(width, cap = StrokeCap.Round),
        )
    }
    val head = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f) * 9.2f
    if (head > 0f) for (side in listOf(-1f, 1f)) {
        val angle = turn + side * PI.toFloat() / 4f
        drawLine(color, at(joint), at(joint + Offset(cos(angle), sin(angle)) * head), width, StrokeCap.Round)
    }
}
