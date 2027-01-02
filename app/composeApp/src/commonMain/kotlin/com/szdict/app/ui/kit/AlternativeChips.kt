package com.szdict.app.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
/** One chip of the alternatives bar. */
data class AltChoice(
    val text: String,
    /** Shown at this position now. */
    val current: Boolean,
    /** What the recogniser read or heard here; picking it undoes a correction. */
    val recognised: Boolean,
)

/**
 * "Could also be": what the camera or the microphone recognised, then what it may have been, in the word
 * sheet's header slot. The current choice is filled; the recognised one, marked with a dot, undoes a
 * correction. Hidden while there is nothing to choose from.
 */
@Composable
internal fun <T : Any> AlternativeChips(spot: T?, choices: List<AltChoice>, onPick: (T, String) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    var shown by remember { mutableStateOf(choices) }
    var shownSpot by remember { mutableStateOf(spot) }
    if (choices.isNotEmpty()) {
        shown = choices
        shownSpot = spot
    }
    val rowState = rememberLazyListState()
    LaunchedEffect(shownSpot) { rowState.scrollToItem(0) }
    AnimatedVisibility(
        visible = choices.isNotEmpty(),
        enter = (fadeIn(tween(140)) + expandVertically(tween(160))).orFade(),
        exit = (fadeOut(tween(100)) + shrinkVertically(tween(140))).orFade(),
    ) {
        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, bottom = 8.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The label scrolls away with the chips.
            item(key = "label") {
                Text(
                    strings.text("Could also be"),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            itemsIndexed(shown, key = { _, choice -> choice.text }) { index, choice ->
                val label = strings.text("Alternative {0}, {1} of {2}", choice.text, index + 1, shown.size) +
                    if (choice.recognised) ", " + strings.text("recognized") else ""
                // A word takes the room it needs, a character a square.
                Surface(
                    onClick = { shownSpot?.let { onPick(it, choice.text) } },
                    shape = RoundedCornerShape(10.dp),
                    color = if (choice.current) palette.accent else palette.bgSoft,
                    contentColor = if (choice.current) palette.onAccent else palette.fg,
                    border = if (choice.current) null else BorderStroke(1.dp, palette.border),
                    modifier = Modifier.height(40.dp).widthIn(min = 40.dp).semantics {
                        contentDescription = label
                        selected = choice.current
                        role = Role.RadioButton
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            choice.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, maxLines = 1,
                            modifier = if (choice.text.length > 1) Modifier.padding(horizontal = 10.dp) else Modifier,
                        )
                        if (choice.recognised) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(5.dp)
                                    .background(if (choice.current) palette.onAccent else palette.accent, CircleShape),
                            )
                        }
                    }
                }
            }
        }
    }
}
