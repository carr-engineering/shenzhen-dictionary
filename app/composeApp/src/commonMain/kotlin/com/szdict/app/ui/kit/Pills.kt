package com.szdict.app.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette

/**
 * Header nav pill (web `.tabs button`): quiet text, accent-soft wash when active.
 */
@Composable
fun NavPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalDictionaryPalette.current
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (selected) palette.accentSoft else Color.Transparent,
            contentColor = if (selected) palette.accent else palette.muted
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
        }
    }
}

/**
 * Joined segmented pill control (web `.result-tabs` / `.mode-toggle`):
 * one bordered rounded container, active segment = solid accent.
 */
@Composable
fun SegmentedPillRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Segments share the width equally (the control should then be given a width, e.g. fillMaxWidth). */
    equalWidth: Boolean = false,
    /** Minimum height of every segment, the tap target. */
    minHeight: Dp = 0.dp,
    /** Fractional selection for a pager-backed control. */
    indicatorPosition: (() -> Float)? = null,
) {
    val palette = LocalDictionaryPalette.current
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = palette.bgSoft,
        border = BorderStroke(1.dp, palette.border)
    ) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            val widths = remember(options) { mutableStateMapOf<Int, Int>() }
            val indicator = if (indicatorPosition == null) Modifier else Modifier.drawBehind {
                if (options.isEmpty() || widths.size != options.size) return@drawBehind
                val position = indicatorPosition().coerceIn(0f, options.lastIndex.toFloat())
                val index = position.toInt()
                val fraction = position - index
                val start = (0 until index).sumOf { widths.getValue(it) }.toFloat()
                val currentWidth = widths.getValue(index).toFloat()
                val nextWidth = widths[index + 1]?.toFloat() ?: currentWidth
                val width = lerp(currentWidth, nextWidth, fraction)
                val offset = start + currentWidth * fraction
                val left = if (layoutDirection == LayoutDirection.Ltr) offset else size.width - offset - width
                drawRoundRect(palette.accent, Offset(left, 0f), Size(width, size.height), CornerRadius(size.height / 2f))
            }
            val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
            val segments: @Composable (TextStyle) -> Unit = { style ->
                Row(indicator) {
                    options.forEachIndexed { index, label ->
                        val selected = index == selectedIndex
                        Surface(
                            onClick = { onSelect(index) },
                            modifier = (if (equalWidth) Modifier.weight(1f) else Modifier)
                                .heightIn(min = minHeight)
                                .semantics { this.selected = selected }
                                .then(if (indicatorPosition == null) Modifier else Modifier.onSizeChanged { widths[index] = it.width }),
                            shape = CircleShape,
                            color = if (selected && indicatorPosition == null) palette.accent else Color.Transparent,
                            contentColor = if (selected) palette.onAccent else palette.muted
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    modifier = Modifier.padding(horizontal = if (equalWidth) 4.dp else 16.dp, vertical = 8.dp),
                                    style = style,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
            if (equalWidth) FittingLabels(options, labelStyle, taken = 32.dp, content = segments) else segments(labelStyle)
        }
    }
}

/**
 * Outlined HSK level pills (web `.hsk-badge`): 1.5dp border in the level color,
 * no fill, "HSK 1".."HSK 7–9".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HskBadge(
    levels: List<Int>,
    compact: Boolean = false,
    posLabels: Map<Int, String> = emptyMap(),
    modifier: Modifier = Modifier,
    characterLevel: Int? = null,
    /** The entry-detail header: a character level adds "Character" to that level's classes. */
    characterClasses: Boolean = false,
) {
    if (levels.isEmpty() && characterLevel == null) return
    val palette = LocalDictionaryPalette.current
    // HSK-041, HSK-098: the character's level is one more level among the word's, in ascending
    // order and merged into the word badge of the same level. Only where the badges carry parts of
    // speech (the entry-detail header) does "Character" appear, as one more class of that level.
    val merged = (levels + listOfNotNull(characterLevel)).distinct().sorted()
    val characterClass = appStrings().text("Character")
    val labels = if (!characterClasses) posLabels else merged.associateWith { level ->
        listOfNotNull(posLabels[level], characterClass.takeIf { level == characterLevel }).joinToString(" & ").ifEmpty { null }
    }.filterValues { it != null }.mapValues { it.value!! }
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        merged.forEach { level ->
            HskPill(hskBadgeLabel(level = level, posLabel = labels[level]), palette.hsk(level))
        }
    }
}

@Composable
private fun HskPill(text: String, color: Color) {
    Text(
        text = text,
        modifier = Modifier.border(1.5.dp, color, CircleShape).padding(horizontal = 8.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp,
        color = color,
        maxLines = 1,
    )
}

fun hskLevelLabel(level: Int): String =
    if (level == 7) "HSK 7–9" else "HSK $level"

fun hskBadgeLabel(level: Int, posLabel: String? = null): String {
    val levelLabel = hskLevelLabel(level)
    return when {
        posLabel != null -> "$levelLabel • $posLabel"
        else -> levelLabel
    }
}

/**
 * Small neutral count chip shown next to section labels (web `.section-count`).
 */
@Composable
fun CountChip(count: Int) {
    val palette = LocalDictionaryPalette.current
    Surface(
        shape = CircleShape,
        color = palette.bgSoft,
        contentColor = palette.muted
    ) {
        Text(
            text = "$count",
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

/** 1001 as 1,001. */
internal fun grouped(n: Int): String = n.toString().reversed().chunked(3).joinToString(",").reversed()
