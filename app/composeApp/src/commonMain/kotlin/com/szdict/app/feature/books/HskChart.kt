package com.szdict.app.feature.books

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.TextSizeAtMost
import com.szdict.app.ui.kit.orFade
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlin.math.roundToInt

/** How hard a book is (TXT-122): the share of its words on each HSK level. */
@Composable
internal fun HskChart(levels: List<Int>, modifier: Modifier = Modifier) {
    Unfolding(levels.takeIf { it.size == 8 && it.sum() > 0 }) { Chart(it, modifier) }
}

/** Shows [content] as soon as there is a [value]: at once when it is there from the start, else it unfolds. */
@Composable
internal fun <T : Any> Unfolding(value: T?, content: @Composable (T) -> Unit) {
    val state = remember { MutableTransitionState(value != null) }
    state.targetState = value != null
    val last = remember { mutableStateOf(value) }
    if (value != null) last.value = value
    AnimatedVisibility(
        state,
        enter = (expandVertically(tween(320, easing = FastOutSlowInEasing), Alignment.Top) + fadeIn(tween(240, delayMillis = 80))).orFade(),
        exit = (shrinkVertically(tween(240, easing = FastOutSlowInEasing), Alignment.Top) + fadeOut(tween(140))).orFade(),
    ) { last.value?.let { content(it) } }
}

/**
 * How many different words or characters there are of each level, with [some] of them in full colour and what
 * [all] has on top of it, the ones used once, lighter. Shares are of what is shown.
 */
@Composable
internal fun LevelBars(title: String, some: List<Int>, all: List<Int>?) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val shown = all ?: some
    val total = shown.sum().coerceAtLeast(1)
    val most = shown.max().coerceAtLeast(1)
    val names = listOf("1", "2", "3", "4", "5", "6", "7–9", strings.text("Other"))
    fun label(n: Int) = (n * 100f / total).let { if (it > 0f && it < 0.5f) "<1%" else "${it.roundToInt()}%" }
    val spoken = title + ": " + names.indices.joinToString(", ") { (if (it < 7) "HSK ${names[it]}" else names[it]) + " " + label(shown[it]) + " (${shown[it]})" }
    TextSizeAtMost(1.3f) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            for (i in shown.indices) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val color = if (i < 7) palette.accent else palette.muted
                val height by animateDpAsState((96.dp * (shown[i].toFloat() / most)).coerceAtLeast(3.dp), tween(260, easing = FastOutSlowInEasing))
                val full by animateFloatAsState(if (shown[i] == 0) 1f else some[i].toFloat() / shown[i], tween(260, easing = FastOutSlowInEasing))
                Text(label(shown[i]), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, softWrap = false)
                Box(
                    Modifier.padding(vertical = 3.dp).fillMaxWidth().height(height).clip(RoundedCornerShape(4.dp)).drawBehind {
                        drawRect(color.copy(alpha = 0.35f))
                        drawRect(color, Offset(0f, size.height * (1f - full)), Size(size.width, size.height * full))
                    },
                )
                Text(names[i], style = MaterialTheme.typography.labelMedium, color = palette.muted, maxLines = 1, softWrap = false)
                Text(shown[i].toString(), style = MaterialTheme.typography.labelSmall, color = palette.muted, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun Chart(levels: List<Int>, modifier: Modifier) {
    val total = levels.sum()
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val shares = levels.map { it * 100f / total }
    val most = shares.max()
    val names = listOf("1", "2", "3", "4", "5", "6", "7–9", strings.text("Other"))
    val title = strings.text("Words by HSK level")
    fun label(share: Float) = if (share > 0f && share < 0.5f) "<1%" else "${share.roundToInt()}%"
    val spoken = title + ": " + names.indices.joinToString(", ") { (if (it < 7) "HSK ${names[it]}" else names[it]) + " " + label(shares[it]) }
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.fg)
        TextSizeAtMost(1.3f) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                for (i in shares.indices) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label(shares[i]), style = MaterialTheme.typography.labelMedium, color = palette.fg, maxLines = 1, softWrap = false)
                    Box(
                        Modifier.padding(vertical = 3.dp).fillMaxWidth().height((52.dp * (shares[i] / most)).coerceAtLeast(3.dp))
                            .background(if (i < 7) palette.accent else palette.muted, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 2.dp, bottomEnd = 2.dp)),
                    )
                    Text(names[i], style = MaterialTheme.typography.labelMedium, color = palette.muted, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
