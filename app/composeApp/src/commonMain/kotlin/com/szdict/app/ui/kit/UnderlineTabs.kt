package com.szdict.app.ui.kit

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
