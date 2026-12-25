package com.szdict.app.feature.books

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.TextSizeAtMost
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlin.math.roundToInt

/** How hard a book is (TXT-122): the share of its words on each HSK level. */
@Composable
internal fun HskChart(levels: List<Int>, modifier: Modifier = Modifier) {
    val total = levels.sum()
    if (levels.size != 8 || total == 0) return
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
