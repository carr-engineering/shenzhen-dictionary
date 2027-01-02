package com.szdict.app.feature.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.szdict.app.feature.pronunciation.ToneCurve
import com.szdict.app.feature.pronunciation.toneInk
import com.szdict.app.feature.pronunciation.toneName
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.Romanisation

/**
 * From low (1) to high (5), as textbooks draw the tones. The measured lines of the pronunciation pages do not serve here:
 * as small as on a key, a 2nd tone that first sinks a little looks like a 3rd.
 */
private val CantoneseLines = listOf(floatArrayOf(5f, 5f), floatArrayOf(2f, 5f), floatArrayOf(3f, 3f), floatArrayOf(2f, 1f), floatArrayOf(2f, 3f), floatArrayOf(2f, 2f))
private val MandarinLines = listOf(
    floatArrayOf(4.6f, 4.6f), floatArrayOf(2.2f, 2.5f, 3f, 3.8f, 4.9f), floatArrayOf(2.6f, 1.7f, 1.15f, 1f, 1.3f, 2.2f, 3.6f), floatArrayOf(5f, 4.6f, 3.7f, 2.4f, 1f),
)

/** The shape of a [tone] of Mandarin in small; the neutral one is a dot. */
@Composable
internal fun ToneShape(tone: Int, modifier: Modifier = Modifier) {
    val name = appStrings().toneName(tone)
    val ink = toneInk(tone)
    Box(modifier.size(30.dp, 22.dp).semantics { contentDescription = name }, Alignment.Center) {
        if (tone in 1..4) ToneCurve(MandarinLines[tone - 1], ink, Modifier.size(30.dp, 22.dp), 2.6.dp) else Box(Modifier.size(7.dp).background(ink, CircleShape))
    }
}

/**
 * The keys under the field for the reading (CARD-012): each tone by its shape. In Mandarin a key puts the mark on the syllable before
 * the caret; jyutping writes its tones as digits, so there the digit stands beside the shape.
 */
@Composable
internal fun ToneKeys(cantonese: Boolean, value: TextFieldValue, onValue: (TextFieldValue) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        if (cantonese) CantoneseLines.forEachIndexed { i, line ->
            Key(strings.text("Tone {0}", i + 1), { onValue(value.typed("${i + 1}")) }) {
                Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = palette.muted)
                ToneCurve(line, palette.fg, Modifier.size(26.dp, 24.dp), 2.4.dp)
            }
        } else {
            for (tone in 1..4) Key(strings.toneName(tone), { onValue(value.withTone(tone)) }) {
                ToneCurve(MandarinLines[tone - 1], toneInk(tone), Modifier.size(38.dp, 26.dp), 2.8.dp)
            }
            Key("ü", { onValue(value.typed("ü")) }) { Text("ü", style = MaterialTheme.typography.titleMedium, color = palette.fg) }
        }
    }
}

@Composable
private fun RowScope.Key(name: String, onClick: () -> Unit, content: @Composable () -> Unit) = Row(
    Modifier.weight(1f).clip(AnswerShape).background(LocalDictionaryPalette.current.bgSoft).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = name }.heightIn(min = 48.dp),
    Arrangement.Center, Alignment.CenterVertically,
) { Box(Modifier.clearAndSetSemantics { }) { Row(verticalAlignment = Alignment.CenterVertically) { content() } } }

private fun TextFieldValue.typed(key: String): TextFieldValue =
    TextFieldValue(text.replaceRange(selection.min, selection.max, key), TextRange(selection.min + key.length))

private fun TextFieldValue.withTone(tone: Int): TextFieldValue {
    val marked = markTone(text.substring(0, selection.max), tone)
    return TextFieldValue(marked + text.substring(selection.max), TextRange(marked.length))
}

private const val PLAIN = "aeiouü"
private val MARKED = listOf("āáǎà", "ēéěè", "īíǐì", "ōóǒò", "ūúǔù", "ǖǘǚǜ")
private fun plain(c: Char): Char = MARKED.indexOfFirst { c in it }.let { if (it >= 0) PLAIN[it] else if (c == 'v') 'ü' else c }
private val VowelGroups = setOf("ai", "ei", "ao", "ou", "ia", "ie", "iao", "iu", "iou", "io", "ua", "uo", "uai", "ui", "uei", "ue", "üe")

/** [text] with the mark of [tone] on its last syllable, in place of another one there; the same mark again takes it away. Nothing changes without a vowel. */
internal fun markTone(text: String, tone: Int): String {
    val end = text.indexOfLast { plain(it.lowercaseChar()) in PLAIN } + 1
    if (end == 0 || text.substring(end).any { !it.isLetter() }) return text
    var start = end
    while (start > 0 && plain(text[start - 1].lowercaseChar()) in PLAIN) start--
    // Vowels that touch may belong to two syllables, as in nǚ'ér without its apostrophe: the longest end that is one sound.
    if (text.substring(end).startsWith("r", ignoreCase = true) && text[end - 1].lowercaseChar().let(::plain) == 'e') start = end - 1
    while (end - start > 1 && text.substring(start, end).lowercase().map(::plain).joinToString("") !in VowelGroups) start++
    val old = text.substring(start, end)
    val bare = old.map { c -> plain(c.lowercaseChar()).let { if (c.isUpperCase()) it.uppercaseChar() else it } }.joinToString("")
    val marked = Romanisation.pinyinSyllableToMarked(bare + tone)
    return text.substring(0, start) + (if (marked == old) bare else marked) + text.substring(end)
}
