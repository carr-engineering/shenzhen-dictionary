package com.szdict.app.feature.entry

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.EnglishWord
import com.szdict.app.ui.kit.dottedUnderlines
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.TextLayoutResult

// Annotation tag Compose Foundation uses for inline content (`appendInlineContent`).
private const val INLINE_CONTENT_TAG = "androidx.compose.foundation.text.inlineContent"

/** Turns a [Prose] plan into styled text: bold numbers, link ranges, hidden readings, tag slots. */
internal fun proseAnnotatedString(
    prose: Prose,
    palette: DictionaryPalette,
    showReadings: Boolean,
    terms: List<ProseTerm>,
    selectedTerm: Int?,
    onTerm: ((Int) -> Unit)?,
    english: List<EnglishWord> = emptyList(),
    selectedEnglish: Int? = null,
    onEnglish: ((EnglishWord) -> Unit)? = null,
): AnnotatedString = buildAnnotatedString {
    append(prose.text)
    // ENT-059: English words of the gloss that are English headwords open their Words-at sheet.
    if (onEnglish != null) english.forEach { word ->
        addLink(
            LinkAnnotation.Clickable(
                tag = "english-${word.start}",
                styles = TextLinkStyles(style = SpanStyle(background = if (word.start == selectedEnglish) palette.hlBg else Color.Unspecified)),
                linkInteractionListener = { onEnglish(word) },
            ),
            word.start, word.end,
        )
    }
    val linkStyle = SpanStyle(color = palette.accent, textDecoration = TextDecoration.Underline)
    // ENT-053: references and plain Hanzi alike open the term sheet.
    terms.forEachIndexed { index, term ->
        val style = if (index == selectedTerm) linkStyle.copy(background = palette.hlBg) else linkStyle
        if (onTerm == null) addStyle(style, term.start, term.end)
        else addLink(LinkAnnotation.Clickable("definition-term-$index", TextLinkStyles(style = style)) { onTerm(index) }, term.start, term.end)
    }
    prose.spans.forEachIndexed { index, span ->
        when (span.kind) {
            ProseSpanKind.NUMBER -> addStyle(SpanStyle(color = palette.fg, fontWeight = FontWeight.Bold), span.start, span.end)
            ProseSpanKind.LINK -> if (span.ref == null) addStyle(linkStyle, span.start, span.end)
            // GLB-120: not drawn, width kept, so lines wrap identically in both states.
            ProseSpanKind.READING -> if (!showReadings) addStyle(SpanStyle(color = Color.Transparent), span.start, span.end)
            ProseSpanKind.TAG -> addStringAnnotation(INLINE_CONTENT_TAG, "tag-$index", span.start, span.end)
        }
    }
}

/**
 * A definition paragraph (ENT-051…053, ENT-058): tap targets in accent with underline, long press
 * selects text without following the link (GLB-056), tags drawn as small outlined labels.
 */
@Composable
internal fun ProseText(
    prose: Prose,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalDictionaryPalette.current.fg,
    /** The Chinese texts of the paragraph ([proseTerms]), each opening the term sheet through [onTerm]. */
    terms: List<ProseTerm> = emptyList(),
    selectedTerm: Int? = null,
    onTerm: ((Int) -> Unit)? = null,
    selectable: Boolean = true,
    /** English headwords in the text (ENT-059): dotted amber underline, each opens [onEnglish]. */
    english: List<EnglishWord> = emptyList(),
    selectedEnglish: Int? = null,
    onEnglish: ((EnglishWord) -> Unit)? = null,
) {
    val palette = LocalDictionaryPalette.current
    // Readings inside definitions are always shown: the pronunciation toggle is about passages.
    val showReadings = true
    val currentOnTerm = rememberUpdatedState(onTerm)
    val hasLinks = onTerm != null
    val currentOnEnglish = rememberUpdatedState(onEnglish)
    val linkedEnglish = remember(prose, english) {
        // Never inside a reference, a reading or the sense number.
        english.filter { w -> prose.spans.none { it.kind != ProseSpanKind.TAG && it.start < w.end && w.start < it.end } && w.end <= prose.text.length }
    }
    val hasEnglish = onEnglish != null && linkedEnglish.isNotEmpty()
    val text = remember(prose, palette, showReadings, terms, selectedTerm, hasLinks, linkedEnglish, selectedEnglish, hasEnglish) {
        proseAnnotatedString(
            prose, palette, showReadings, terms, selectedTerm, if (hasLinks) { i -> currentOnTerm.value?.invoke(i) } else null,
            linkedEnglish, selectedEnglish, if (hasEnglish) { w -> currentOnEnglish.value?.invoke(w) } else null,
        )
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val englishRanges = remember(linkedEnglish) { linkedEnglish.map { it.start until it.end } }
    val underline = if (!hasEnglish) Modifier else Modifier.drawBehind {
        val l = layout ?: return@drawBehind
        if (l.layoutInput.text.length != prose.text.length) return@drawBehind
        dottedUnderlines(l, englishRanges, palette.amber, 1.5.dp.toPx(), 4.dp.toPx())
    }
    val tagStyle = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val inline = remember(prose, tagStyle, density, palette) {
        val map = HashMap<String, InlineTextContent>()
        prose.spans.forEachIndexed { index, span ->
            if (span.kind != ProseSpanKind.TAG) return@forEachIndexed
            val label = span.label.orEmpty()
            val widthPx = measurer.measure(label, tagStyle, maxLines = 1).size.width + with(density) { 12.dp.toPx() }
            val width = with(density) { widthPx.toSp() }
            map["tag-$index"] = InlineTextContent(Placeholder(width, 20.sp, PlaceholderVerticalAlign.TextCenter)) {
                Box(Modifier.fillMaxSize().border(1.dp, palette.border, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                    Text(label, style = tagStyle, color = palette.muted, maxLines = 1, softWrap = false)
                }
            }
        }
        map
    }
    val hasTags = inline.isNotEmpty()
    // Screen readers get the tag labels in place of their slots and no hidden readings (GLB-122).
    val description = remember(prose, showReadings, hasTags) {
        if (showReadings && !hasTags) null else {
            var plain = if (showReadings) prose.text else prose.textWithoutReadings()
            prose.spans.filter { it.kind == ProseSpanKind.TAG }.forEach { plain = plain.replaceFirst(TAG_PLACEHOLDER.toString(), "${it.label},") }
            plain
        }
    }
    val textModifier = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
    if (selectable) {
        SelectionContainer(modifier) {
            Text(text, textModifier.then(underline), style = style, color = color, inlineContent = inline, onTextLayout = { layout = it })
        }
    } else {
        Text(text, modifier.then(textModifier).then(underline), style = style, color = color, inlineContent = inline, onTextLayout = { layout = it })
    }
}
