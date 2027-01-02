package com.szdict.app.ui.kit

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.TextRange
import kotlin.coroutines.cancellation.CancellationException

/**
 * The Chinese of an example sentence, on a word's page and in a grammar lesson: a tap opens the sheet of the
 * words at that place in the sentence, a long press selects text (MED-043, MED-044, ENT-161).
 * [owner] is the page, [analysed] its sentences read so far, so scrolling back does not analyse them again.
 */
@Composable
internal fun SentenceText(
    session: AppSession,
    mode: DictMode,
    owner: String,
    text: String,
    analysed: MutableMap<String, AnalysedPassage>,
    toneColors: Boolean,
    lineHeight: TextUnit,
    highlights: List<TextRange> = emptyList(),
) {
    val palette = LocalDictionaryPalette.current
    // Read again when the language model arrives (Web, ARCH-143): it chooses among the readings.
    val arrivals by session.companionArrivals.collectAsState()
    val key = if (arrivals == 0) text else "$arrivals\n$text"
    var passage by remember(text) { mutableStateOf(analysed[key]) }
    LaunchedEffect(key) {
        analysed[key]?.let { passage = it; return@LaunchedEffect }
        passage = try {
            session.dictionary(mode).analyse(text, SegmentationMode.HANZI).also { analysed[key] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            passage   // The sentence stays readable.
        }
    }
    val current = passage
    val selected = session.selectionFor(owner, current)
    val shown = remember(text, highlights, current, selected, toneColors, palette) {
        sentenceAnnotatedString(text, highlights, current, selected, toneColors, palette) { offset ->
            current?.let { session.toggleWordSheet(WordSheetRequest(owner, it, it.normaliseOffset(offset), mode, nested = true)) }
        }
    }
    SelectionContainer {
        var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
        LinkedText(
            shown,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = lineHeight),
            color = palette.fg,
            onTextLayout = { layout = it },
            textModifier = Modifier.wordHover(current) { position ->
                val source = current ?: return@wordHover null
                layout?.takeIf { it.layoutInput.text.length == source.text.length }?.let { wordHoverHit(it, source, position) }
            },
        )
    }
}

/**
 * Tone colours from the analysed [passage] when present, [highlights] marked (every occurrence of the
 * headword, MED-042), and one tap range per Hanzi (MED-043).
 */
internal fun sentenceAnnotatedString(
    text: String,
    highlights: List<TextRange>,
    passage: AnalysedPassage?,
    selected: Int?,
    toneColors: Boolean,
    palette: DictionaryPalette,
    onTap: (Int) -> Unit,
): AnnotatedString = buildAnnotatedString {
    val read = passage?.takeIf { it.text == text }
    if (read != null) append(passageAnnotatedString(read, null, DisplayPrefs(toneColors, showPronunciation = false), palette, ruby = false)) else append(text)
    for (range in highlights) {
        val start = range.start.coerceIn(0, text.length)
        val end = range.end.coerceIn(start, text.length)
        if (end > start) addStyle(SpanStyle(background = palette.hlBg), start, end)
    }
    if (read == null) return@buildAnnotatedString
    for (offset in sentenceTapOffsets(text, read.coveredOffsets)) {
        addLink(
            // Explicit empty styles: a character keeps its tone colour and gets no link decoration.
            LinkAnnotation.Clickable(tag = "example-hanzi-$offset", styles = TextLinkStyles(style = SpanStyle()), linkInteractionListener = { onTap(offset) }),
            offset, offset + codePointLength(text, offset),
        )
    }
    selected?.takeIf { it in text.indices }?.let {
        addStyle(SpanStyle(background = palette.accentSoft), it, it + codePointLength(text, it))
    }
}

/** Tap targets of a sentence: every Hanzi code-point start, covered or not (MED-043). */
internal fun sentenceTapOffsets(text: String, covered: List<Int>): List<Int> {
    val out = ArrayList<Int>()
    val coveredSet = covered.toHashSet()
    var i = 0
    while (i < text.length) {
        val len = if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) 2 else 1
        val cp = if (len == 2) 0x10000 + ((text[i].code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) else text[i].code
        if (i in coveredSet || isHanziCodePoint(cp)) out += i
        i += len
    }
    return out
}

internal fun isHanziCodePoint(cp: Int): Boolean =
    cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF || cp in 0x20000..0x323AF || cp in 0xF900..0xFAFF || cp == 0x3007
