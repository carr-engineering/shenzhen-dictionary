package com.szdict.app.ui.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.EntryCard
import com.szdict.core.api.Script
import com.szdict.core.user.UserWord

/**
 * One word of a list of the user's: its characters, reading and first meanings over a hairline. [card] is null while it is
 * read, and for a word the dictionary has no longer ([gone]), which shows as it was stored.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WordRow(
    word: UserWord, card: EntryCard?, script: Script, gone: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    selected: Boolean = false, note: String? = null, onLongClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {},
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val tones = LocalDisplayPrefs.current.toneColors
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (selected) palette.accentSoft else Color.Transparent)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).combinedClickable(enabled = !gone || onLongClick != null, onLongClick = onLongClick, onClick = onClick)
                    .heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                    val text = card?.headword ?: if (script == Script.SIMPLIFIED) word.simplified else word.traditional
                    if (card != null) {
                        TonedHanziText(card.headword, card.reading, tones && card.toneColourable, MaterialTheme.typography.titleMedium, color = palette.fg, modifier = Modifier.alignByBaseline())
                        TonedReadingText(card.reading, tones, MaterialTheme.typography.bodyMedium, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
                    } else Text(text, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium, color = palette.fg)
                }
                val line = when {
                    gone -> strings.text("No longer in the dictionary")
                    card != null -> card.definitions.joinToString("; ")
                    else -> ""
                }
                Text(line, style = MaterialTheme.typography.bodyMedium, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailing()
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.border))
    }
}
