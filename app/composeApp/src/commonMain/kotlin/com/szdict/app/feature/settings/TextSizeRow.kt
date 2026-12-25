package com.szdict.app.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.TextSize
import com.szdict.core.api.UiLang
import kotlin.math.roundToInt

internal fun textSizeName(size: TextSize): String = when (size) {
    TextSize.DEFAULT -> "Default"
    TextSize.LARGE -> "Large"
    TextSize.LARGER -> "Larger"
    TextSize.VERY_LARGE -> "Very large"
    TextSize.LARGEST -> "Largest"
}

/** Drawn at the same size whatever is chosen: the letters are the scale. */
private val GlyphSizes = listOf(14.dp, 17.dp, 20.dp, 24.dp, 29.dp)

/** SET-027: one letter per step, small to large, and the name of the chosen one under them. */
@Composable
internal fun TextSizeRow(selected: TextSize, onSelect: (TextSize) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val density = LocalDensity.current
    val glyph = if (strings.lang == UiLang.EN) "A" else "字"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(Modifier.fillMaxWidth(), shape = CircleShape, color = palette.bgSoft, border = BorderStroke(1.dp, palette.border)) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Row(Modifier.selectableGroup()) {
                    TextSize.entries.forEachIndexed { index, size ->
                        val chosen = size == selected
                        val name = strings.text(textSizeName(size))
                        Surface(
                            selected = chosen,
                            onClick = { onSelect(size) },
                            modifier = Modifier.weight(1f).height(52.dp).semantics { contentDescription = name },
                            shape = CircleShape,
                            color = if (chosen) palette.accent else Color.Transparent,
                            contentColor = if (chosen) palette.onAccent else palette.muted,
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                val fontSize = with(density) { GlyphSizes[index].toSp() }
                                Text(glyph, Modifier.clearAndSetSemantics { }, fontSize = fontSize, lineHeight = fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        val note = if (selected == TextSize.DEFAULT) strings.text("Follows your device") else "${(selected.scale * 100).roundToInt()}%"
        Text("${strings.text(textSizeName(selected))} · $note", style = MaterialTheme.typography.bodySmall, color = palette.muted)
    }
}
