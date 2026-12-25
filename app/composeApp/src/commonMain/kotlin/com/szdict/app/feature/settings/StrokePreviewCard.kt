package com.szdict.app.feature.settings

import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.szdict.app.feature.entry.loadStrokeOrders
import com.szdict.app.feature.entry.rememberStrokeProvider
import com.szdict.app.feature.entry.strokeAnimationConfig
import com.szdict.app.feature.entry.strokeStyle
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.TonedReadingText
import com.szdict.app.ui.kit.codePointStrings
import com.szdict.app.ui.kit.tonedHanzi
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.DictMode
import com.szdict.core.api.Reading
import com.szdict.core.api.Settings
import engineering.carr.strokes.compose.StrokeOrderCanvas
import engineering.carr.strokes.compose.rememberStrokeOrderController
import engineering.carr.strokes.core.StrokeOrder
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** SET-025: the idiom the preview writes. It has the four Mandarin tones in order, so tone colours show the whole palette. */
internal const val PreviewWord = "山明水秀"

internal val MandarinPreviewReading = Reading("shān míng shuǐ xiù", "shan1 ming2 shui3 xiu4", listOf("shan", "ming", "shui", "xiu"), listOf(1, 2, 3, 4))
internal val CantonesePreviewReading = Reading("saan1 ming4 seoi2 sau3", "saan1 ming4 seoi2 sau3", listOf("saan", "ming", "seoi", "sau"), listOf(1, 4, 2, 3))

/** Pause after each character, and a longer one before the word starts again. */
private const val CharacterPauseMillis = 450L
private const val WordPauseMillis = 1_600L

/**
 * SET-025: a live preview at the head of Characters and tones. It writes [PreviewWord] one
 * character at a time, over and over, with the person's tone colours and stroke
 * speed, and underlines the character being written. Tone colours apply to the text.
 * A new speed starts the current character again at that speed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StrokePreviewCard(settings: Settings, modifier: Modifier = Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val provider = rememberStrokeProvider()
    val orders by produceState<Map<String, StrokeOrder>>(emptyMap(), provider) {
        value = loadStrokeOrders(provider, codePointStrings(PreviewWord))
    }
    val characters = codePointStrings(PreviewWord)
    var index by remember { mutableIntStateOf(0) }
    var replays by remember { mutableIntStateOf(0) }
    val reduceMotion = LocalReduceMotion.current
    val reading = if (settings.dictionaryMode == DictMode.CANTONESE) CantonesePreviewReading else MandarinPreviewReading

    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        // Beside the drawing where the word and its reading fit, else under it (GLB-082).
        FlowRow(
            Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(112.dp)
                    .background(palette.bg, RoundedCornerShape(10.dp))
                    .border(1.dp, palette.border, RoundedCornerShape(10.dp)),
            ) {
                val order = orders[characters[index]]
                if (order != null) {
                    val controller = rememberStrokeOrderController(order, strokeAnimationConfig(settings.strokeSpeed))
                    LaunchedEffect(controller, replays, reduceMotion) {
                        // GLB-085: nothing moves by itself; Replay writes the word once.
                        if (reduceMotion && replays == 0) { controller.showFullCharacter(); return@LaunchedEffect }
                        controller.stop()
                        controller.play()
                        snapshotFlow { controller.isAnimating }.first { !it }
                        val last = index == characters.lastIndex
                        if (reduceMotion && last) return@LaunchedEffect
                        delay(if (last) WordPauseMillis else CharacterPauseMillis)
                        index = if (last) 0 else index + 1
                    }
                    val label = strings.text("Stroke order of {0}", order.character)
                    StrokeOrderCanvas(
                        controller = controller,
                        modifier = Modifier.fillMaxSize().padding(4.dp).semantics { contentDescription = label },
                        style = strokeStyle(),
                    )
                } else if (orders.isNotEmpty()) {
                    // A character without stroke data is skipped.
                    LaunchedEffect(index) { index = if (index == characters.lastIndex) 0 else index + 1 }
                }
            }
            Column {
                val toned = tonedHanzi(PreviewWord, reading, settings.toneColors, palette)
                val headword = buildAnnotatedString {
                    append(toned)
                    addStyle(SpanStyle(textDecoration = TextDecoration.Underline), index, index + 1)
                }
                Text(headword, style = MaterialTheme.typography.headlineSmall, color = palette.fg, maxLines = 1)
                TonedReadingText(reading, settings.toneColors, MaterialTheme.typography.bodyLarge, color = palette.fg)
                Text(strings.text("enchanting scenery"), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { index = 0; replays++ },
                    modifier = Modifier.heightIn(min = 36.dp),
                    contentPadding = PaddingValues(start = 10.dp, end = 14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.fg),
                    border = BorderStroke(1.dp, palette.border),
                ) {
                    Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.text("Replay"), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
