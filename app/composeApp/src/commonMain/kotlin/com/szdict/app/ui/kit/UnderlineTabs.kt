package com.szdict.app.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.util.lerp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette

/**
 * Underline-style tab strip (web `.entry-tabs`): letter-spaced uppercase
 * labels over a 2dp baseline, active tab in accent with an accent underline.
 */
@Composable
fun UnderlineTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    indicatorPosition: () -> Float = { selectedIndex.toFloat() },
) {
    val palette = LocalDictionaryPalette.current
    val tabGap = 4.dp
    val strings = appStrings()
    val names = labels.map { strings.text(it).uppercase() }
    val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
    FittingLabels(names, labelStyle, taken = 8.dp + tabGap, modifier = modifier.fillMaxWidth()) { style ->
        Row(
            modifier = Modifier.fillMaxWidth().drawWithContent {
                drawContent()
                val height = 2.dp.toPx()
                val gap = tabGap.roundToPx()
                val top = size.height - height
                drawRect(palette.border, Offset(0f, top), Size(size.width, height))
                if (labels.isNotEmpty()) {
                    val width = (size.width - gap * (labels.size - 1)) / labels.size
                    val position = indicatorPosition().coerceIn(0f, labels.lastIndex.toFloat())
                    val start = position * (width + gap)
                    val left = if (layoutDirection == LayoutDirection.Ltr) start else size.width - start - width
                    drawRect(palette.accent, Offset(left, top), Size(width, height))
                }
            },
            horizontalArrangement = Arrangement.spacedBy(tabGap),
        ) {
            names.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Column(
                    modifier = Modifier.weight(1f).clickable { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = label,
                        // One line: four tabs share a 360 dp phone width.
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        maxLines = 1,
                        softWrap = false,
                        style = style,
                        color = if (selected) palette.accent else palette.muted
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

/** A tab and how many items its list has; the number is left out while it is not known. */
class CountedTab(val label: String, val count: Int?)

/**
 * The tabs of a list page (HSK-016), each with the number of its items. They are as wide as what they say, with the room
 * that is left shared out evenly, so that a long name and a large number fit a narrow phone too.
 */
@Composable
fun CountedTabs(
    tabs: List<CountedTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    indicatorPosition: () -> Float = { selectedIndex.toFloat() },
) {
    val palette = LocalDictionaryPalette.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labels = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val numbers = MaterialTheme.typography.labelSmall
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val full = constraints.maxWidth.toFloat()
        // What of a tab is not text: its padding, the gap and the pill around the number.
        val (style, number, widths) = remember(tabs.map { it.label to it.count }, labels, numbers, full, density, measurer) {
            fun width(text: String, style: TextStyle) = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toFloat()
            val fixed = tabs.map { with(density) { (12.dp + if (it.count == null) 0.dp else 20.dp).toPx() } }
            val text = tabs.map { width(it.label, labels) + (it.count?.let { n -> width(grouped(n), numbers) } ?: 0f) }
            val part = ((full - fixed.sum()) * 0.98f / text.sum().coerceAtLeast(1f)).coerceIn(0.7f, 1f)
            val natural = tabs.indices.map { fixed[it] + text[it] * part }
            val spare = ((full - natural.sum()) / tabs.size).coerceAtLeast(0f)
            Triple(labels.copy(fontSize = labels.fontSize * part), numbers.copy(fontSize = numbers.fontSize * part), natural.map { it + spare })
        }
        Row(
            Modifier.fillMaxWidth().selectableGroup().drawWithContent {
                drawContent()
                val height = 2.dp.toPx()
                val position = indicatorPosition().coerceIn(0f, tabs.lastIndex.toFloat())
                val from = position.toInt().coerceAtMost((tabs.lastIndex - 1).coerceAtLeast(0))
                val to = (from + 1).coerceAtMost(tabs.lastIndex)
                fun start(i: Int) = widths.take(i).sum()
                val start = lerp(start(from), start(to), position - from)
                val width = lerp(widths[from], widths[to], position - from)
                val left = if (layoutDirection == LayoutDirection.Ltr) start else size.width - start - width
                drawRect(palette.accent, Offset(left, size.height - height), Size(width, height))
            },
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedIndex
                Row(
                    Modifier.weight(widths[index].coerceAtLeast(1f)).heightIn(min = 44.dp).selectable(selected, role = Role.Tab) { onSelect(index) },
                    Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
                ) {
                    Text(tab.label, maxLines = 1, softWrap = false, style = style, color = if (selected) palette.accent else palette.muted)
                    tab.count?.let {
                        Text(
                            grouped(it), Modifier.background(if (selected) palette.accentSoft else palette.bgSoft, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
                            maxLines = 1, softWrap = false, style = number, color = if (selected) palette.accent else palette.muted,
                        )
                    }
                }
            }
        }
    }
}
