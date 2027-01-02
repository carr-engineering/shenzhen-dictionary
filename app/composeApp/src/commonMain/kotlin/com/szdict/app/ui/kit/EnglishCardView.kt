package com.szdict.app.ui.kit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.feature.conversion.inUserScript
import com.szdict.app.i18n.AppStrings
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictMode
import com.szdict.core.api.EnglishCard
import com.szdict.core.api.EnglishForm
import com.szdict.core.api.EnglishLine
import com.szdict.core.api.EnglishPart
import com.szdict.core.api.EnglishRedirect

/** Size of the Chinese terms of an English card (ENT-151): larger than body text, each its own tap target. */
val EnglishTermSize: TextUnit = 21.sp

/** On the English page. */
val EnglishTermSizeLarge: TextUnit = 23.sp

/** Size of the readings above the Chinese terms: a cell of a term at [EnglishTermSize] holds most syllables. */
private const val TERM_RUBY_SP = 10f

/** The readings of Chinese terms, from the same analysis as every passage (TXT-010), in [mode]. */
data class TermReadings(val session: AppSession, val mode: DictMode) {
    suspend fun of(text: String): AnalysedPassage? = try {
        session.dictionary(mode).analyse(text)
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}

/** What an English card can do: open its page, open a term's sheet, play the headword, open a redirect word. */
class EnglishCardActions(
    val readings: TermReadings,
    val onOpen: (EnglishCard) -> Unit,
    val onTerm: (EnglishCard, EnglishPart.Term) -> Unit,
    val onWord: (String) -> Unit,
    val audio: ((EnglishCard) -> CardAudio?)? = null,
    /** The term index of [EnglishCard.id] whose sheet is open (highlighted), or null. */
    val highlighted: (EnglishCard) -> Int? = { null },
    /** Words within a phrase (`+ N more words within`): the cards of those words, loaded on first expansion. */
    val within: (suspend (String) -> EnglishCard?)? = null,
)

/** `/ˈæpl/`: the IPA in slashes, several pronunciations joined. */
fun ipaText(ipa: String?): String = ipa?.takeIf { it.isNotBlank() }?.let { "/$it/" }.orEmpty()

/** Frequency badge text (ENT-153): band 1/2/3 → Top 1k/5k/20k. */
fun bandLabel(band: Int): String? = when (band) {
    1 -> "Top 1k"
    2 -> "Top 5k"
    3 -> "Top 20k"
    else -> null
}

/** The redirect line's leading text (`Its past tense and past participle:`). */
fun redirectLead(strings: AppStrings, redirect: EnglishRedirect): String {
    val forms = formsText(strings, redirect.forms)
    return if (forms.isEmpty()) strings.text("Its form:") else strings.text("Its {0}:", forms)
}

private fun formsText(strings: AppStrings, forms: List<EnglishForm>): String {
    val names = forms.map { strings.text(it.label) }
    return when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + strings.text(" and ") + names.last()
    }
}

/**
 * The English card (ENT-150, SRCH-094 layout): headword, IPA where the reading goes, play button,
 * redirect line, numbered definitions with outlined markers and Chinese terms as tap targets, and
 * `+ N more words within` for a phrase, whose rows are the same full cards. The header, edge to edge from the card's top to the end of
 * the IPA, opens the English page; each term opens its sheet. The card as a whole is not one button.
 * The frequency badge is on the page only (ENT-153).
 */
@Composable
fun EnglishCardView(
    card: EnglishCard,
    actions: EnglishCardActions,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    selected: Boolean = false,
) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    CardContainer(palette.panel) { color ->
        Surface(
            modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
            shape = MaterialTheme.shapes.medium,
            color = color,
            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
        ) {
            Column {
                EnglishCardContent(card, actions, compact)
                val within = actions.within
                if (card.wordsWithin.isNotEmpty() && within != null) {
                    var expanded by remember(card.id) { mutableStateOf(false) }
                    ExpandableFooter(
                        label = strings.text("+ {0} more words within", card.wordsWithin.size),
                        spoken = strings.text("{0} more words within {1}", card.wordsWithin.size, card.headword),
                        expanded = expanded,
                        onToggle = { expanded = !expanded },
                    ) {
                        var rows by remember(card.id) { mutableStateOf<List<EnglishCard>?>(null) }
                        LaunchedEffect(card.id) { rows = card.wordsWithin.mapNotNull { runCatching { within(it) }.getOrNull() } }
                        rows.orEmpty().forEach { row ->
                            HorizontalDivider(color = palette.border)
                            EnglishCardContent(row, actions, compact)
                        }
                    }
                }
            }
        }
    }
}

/** Everything of a card but its frame and footer; also a row of `+ N more words within`. */
@Composable
private fun EnglishCardContent(source: EnglishCard, actions: EnglishCardActions, compact: Boolean) {
    val card = inUserScript(source, actions.readings.mode)
    val side = if (compact) 12.dp else 16.dp
    val edge = if (compact) 8.dp else 12.dp
    Column {
        EnglishHeader(card, compact, actions, Modifier.padding(start = side, end = side, top = edge))
        Column(Modifier.padding(start = side, end = side, bottom = edge)) {
            card.redirect?.let { r ->
                Spacer(Modifier.height(4.dp))
                RedirectLine(r, actions.onWord)
            }
            Spacer(Modifier.height(4.dp))
            EnglishDefinitions(card, EnglishTermSize, actions.highlighted(card), { actions.onTerm(card, it) }, stacked = false, readings = actions.readings)
        }
    }
}

@Composable
private fun EnglishHeader(card: EnglishCard, compact: Boolean, actions: EnglishCardActions, contentPadding: Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val openLabel = strings.text("Open {0}", card.headword)
    val ipa = ipaText(card.ipa)
    val interactions = remember { MutableInteractionSource() }
    // Clickable outside the padding: the card's own clip rounds the top corners of the ripple.
    Box {
        Row(
            Modifier.fillMaxWidth()
                .clickable(interactions, indication = null) { actions.onOpen(card) }
                .semantics { contentDescription = openLabel }
                .then(contentPadding),
            // Without an IPA line the headword is centred on the play button.
            verticalAlignment = if (ipa.isEmpty()) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    card.headword,
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.fg,
                )
                if (ipa.isNotEmpty()) Text(ipa, style = MaterialTheme.typography.bodyMedium, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions.audio?.invoke(card)?.let { PlayButton(enabled = true, playing = it.playing, onClick = it.onPlay) }
        }
        HeaderRipple(interactions, palette.fg)
    }
}

/**
 * The header's ripple (ENT-151): the ordinary ripple of [interactions], spreading from the finger, whose
 * visibility falls with the distance from the card's top. It reaches past the header, behind the first
 * definition line, and is gone there, so it has no edge under the play button. Lay it over the header: it
 * takes no space and no input.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.HeaderRipple(interactions: InteractionSource, color: Color) {
    // Stronger than the default 10 %, which the mask would leave too faint.
    val config = remember(color) { RippleConfiguration(color, RippleAlpha(pressedAlpha = 0.18f, focusedAlpha = 0.14f, draggedAlpha = 0.18f, hoveredAlpha = 0.1f)) }
    CompositionLocalProvider(LocalRippleConfiguration provides config) {
        Box(
            Modifier.matchParentSize()
                .layout { measurable, constraints ->
                    val height = constraints.maxHeight + 30.dp.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, height))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
                }
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0f to Color.Black, 0.35f to Color.Black.copy(alpha = 0.8f), 0.7f to Color.Black.copy(alpha = 0.35f), 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                }
                .indication(interactions, ripple()),
        )
    }
}

/** `Plural of apple` with the word as a link (ENT-152). */
@Composable
fun RedirectLine(redirect: EnglishRedirect, onWord: (String) -> Unit, style: TextStyle = MaterialTheme.typography.bodyMedium) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val lead = redirectLead(strings, redirect)
    val current by rememberUpdatedState(onWord)
    val text = remember(lead, redirect.word, palette) {
        buildAnnotatedString {
            append(lead)
            append(' ')
            val start = length
            append(redirect.word)
            addLink(
                LinkAnnotation.Clickable(
                    "redirect",
                    TextLinkStyles(SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline)),
                ) { current(redirect.word) },
                start, length,
            )
        }
    }
    LinkedText(text, style, palette.muted)
}

@Composable
fun BandPill(text: String) {
    val color = LocalDictionaryPalette.current.tone(4)
    Text(
        text,
        modifier = Modifier.border(1.5.dp, color, CircleShape).padding(horizontal = 8.dp),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = color,
        maxLines = 1,
    )
}

/**
 * The numbered lines of an English card (ENT-151): each line's marker as the small outlined label
 * the entry page uses for sense tags, then the Chinese terms as tap targets with a dotted underline,
 * `、` between terms and `；` between groups. The terms look like any passage (GLB-066, GLB-120): tone
 * colours, and the reading above each character while pronunciation is shown. [stacked] puts each line on its own row (the page);
 * otherwise the lines run on as one paragraph (cards).
 */
@Composable
fun EnglishDefinitions(
    card: EnglishCard,
    termSize: TextUnit,
    highlighted: Int?,
    onTerm: (EnglishPart.Term) -> Unit,
    stacked: Boolean,
    readings: TermReadings,
    modifier: Modifier = Modifier,
) {
    if (card.lines.isEmpty()) return
    if (stacked) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            card.lines.forEachIndexed { i, line -> DefinitionText(listOf(i to line), termSize, highlighted, onTerm, readings) }
        }
    } else {
        DefinitionText(card.lines.mapIndexed { i, l -> i to l }, termSize, highlighted, onTerm, readings, modifier)
    }
}

@Composable
private fun DefinitionText(
    lines: List<Pair<Int, EnglishLine>>,
    termSize: TextUnit,
    highlighted: Int?,
    onTerm: (EnglishPart.Term) -> Unit,
    readings: TermReadings,
    modifier: Modifier = Modifier,
) {
    val palette = LocalDictionaryPalette.current
    val prefs = LocalDisplayPrefs.current
    val strings = appStrings()
    val current by rememberUpdatedState(onTerm)
    val tagStyle = MaterialTheme.typography.labelSmall
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val built = remember(lines, termSize, palette, strings) {
        buildDefinitions(lines, termSize, palette, strings) { current(it) }
    }
    // The terms alone, at their offsets: markers, numbers and notes carry no reading.
    val termsOnly = remember(built) {
        val chars = CharArray(built.text.length) { ' ' }
        built.termRanges.forEach { r -> r.forEach { chars[it] = built.text.text[it] } }
        chars.concatToString()
    }
    val passage by produceState<AnalysedPassage?>(null, termsOnly, readings) { value = readings.of(termsOnly) }
    val analysed = passage?.takeIf { it.text == termsOnly }
    val text = remember(built, analysed, prefs.toneColors, palette) {
        if (analysed == null || !prefs.toneColors) built.text else buildAnnotatedString {
            append(built.text)
            toneStyles(analysed, palette).forEach { addStyle(it.item, it.start, it.end) }
        }
    }
    val showRuby = prefs.showPronunciation
    val lineHeight = termSize.value * PLAIN_LINE_HEIGHT_EM + if (showRuby) TERM_RUBY_SP * RUBY_BAND_EM else 0f
    val style = MaterialTheme.typography.bodyMedium.copy(
        lineHeight = lineHeight.sp,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None),
    )
    val rubyStyle = remember(style.fontFamily) { TextStyle(fontSize = TERM_RUBY_SP.sp, fontWeight = FontWeight.Medium, fontFamily = style.fontFamily) }
    val inline = remember(built.markers, tagStyle, density, palette) {
        built.markers.mapValues { (_, label) ->
            val widthPx = measurer.measure(label, tagStyle, maxLines = 1).size.width + with(density) { 12.dp.toPx() }
            InlineTextContent(Placeholder(with(density) { widthPx.toSp() }, 20.sp, PlaceholderVerticalAlign.TextCenter)) {
                Box(Modifier.fillMaxSize().border(1.dp, palette.border, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                    Text(label, style = tagStyle, color = palette.muted, maxLines = 1, softWrap = false)
                }
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val description = remember(built) {
        built.markers.values.fold(built.text.text) { t, label -> t.replaceFirst(MARKER_SLOT, "$label,") }
    }
    val dotColor = palette.muted
    val trailing = if (letterSpacingTrails) with(density) { (termSize.value * PASSAGE_LETTER_SPACING_EM).sp.toPx() } else 0f
    val ruby = remember(analysed, layout, rubyStyle, showRuby, density) {
        val l = layout
        if (!showRuby || analysed == null || l == null || l.layoutInput.text.length != termsOnly.length) null
        else rubyPlan(analysed, termsOnly, l, measurer, rubyStyle, with(density) { 2.dp.toPx() }, trailing)
    }
    val readingOf = analysed?.takeIf { showRuby }
    LinkedText(
        text,
        style = style,
        color = palette.muted,
        inlineContent = inline,
        onTextLayout = { layout = it },
        modifier = modifier,
        description = description,
        label = { start, end ->
            val reading = readingOf?.segments?.filter { it.matched && it.start >= start && it.end <= end }?.joinToString(" ") { it.reading.display }?.trim()
            built.text.text.substring(start, end) + if (reading.isNullOrEmpty()) "" else ", $reading"
        },
        textModifier = Modifier.drawBehind {
            val l = layout ?: return@drawBehind
            if (l.layoutInput.text.length != built.text.length) return@drawBehind
            // Under the reading: the background of a span would be painted with the letters, over it.
            built.termRanges.getOrNull(built.termIndexes.indexOf(highlighted))?.let { highlightRange(l, it, palette.hlBg, trailing) }
            dottedUnderlines(l, built.termRanges, dotColor, 1.5.dp.toPx(), 4.dp.toPx(), trailing)
            ruby?.let { drawRuby(it, prefs.toneColors, palette) }
        },
    )
}

/** Stands for a marker in the text; screen readers get its label instead. */
private const val MARKER_SLOT = "\uFFFC"

private class BuiltDefinitions(val text: AnnotatedString, val markers: Map<String, String>, val termRanges: List<IntRange>, val termIndexes: List<Int>)

private fun buildDefinitions(
    lines: List<Pair<Int, EnglishLine>>,
    termSize: TextUnit,
    palette: DictionaryPalette,
    strings: AppStrings,
    onTerm: (EnglishPart.Term) -> Unit,
): BuiltDefinitions {
    val markers = LinkedHashMap<String, String>()
    val ranges = ArrayList<IntRange>()
    val indexes = ArrayList<Int>()
    val text = buildAnnotatedString {
        lines.forEachIndexed { n, (index, line) ->
            if (n > 0) append("   ")
            withStyle(SpanStyle(color = palette.fg, fontWeight = FontWeight.Bold)) { append("${index + 1}. ") }
            for (part in line.parts) {
                when (part) {
                    is EnglishPart.Marker -> {
                        val id = "m${markers.size}"
                        markers[id] = strings.text(part.key)
                        // One character: the web text engine counts a placeholder as one, whatever its text.
                        appendInlineContent(id, MARKER_SLOT)
                        append(' ')
                    }
                    is EnglishPart.Term -> {
                        val start = length
                        val style = SpanStyle(
                            color = palette.fg, fontSize = termSize,
                            // As in passages: constant, so showing the readings reflows nothing (GLB-120).
                            letterSpacing = PASSAGE_LETTER_SPACING_EM.em,
                        )
                        withStyle(style) { append(part.text) }
                        addLink(// An explicit empty style keeps the tone colours.
                        LinkAnnotation.Clickable("term-${part.index}", TextLinkStyles(SpanStyle())) { onTerm(part) }, start, length)
                        ranges.add(start until length)
                        indexes.add(part.index)
                    }
                    is EnglishPart.Separator -> withStyle(SpanStyle(color = palette.fg, fontSize = termSize)) { append(part.text) }
                    is EnglishPart.Plain -> append(part.text)
                }
            }
        }
    }
    return BuiltDefinitions(text, markers, ranges, indexes)
}

/** The tone colour of each character of [passage]'s tone-colourable words. */
private fun toneStyles(passage: AnalysedPassage, palette: DictionaryPalette): List<AnnotatedString.Range<SpanStyle>> {
    val out = ArrayList<AnnotatedString.Range<SpanStyle>>()
    for (segment in passage.segments) {
        if (!segment.matched || !segment.toneColourable) continue
        var i = segment.start
        var n = 0
        while (i < segment.end) {
            val len = codePointLength(passage.text, i)
            val tone = segment.reading.tones.getOrElse(n++) { 0 }
            if (tone > 0) out += AnnotatedString.Range(SpanStyle(color = palette.tone(tone)), i, i + len)
            i += len
        }
    }
    return out
}

/** Dotted underlines under [ranges] of [layout], one stroke per line of each range, [trailing] px of letter spacing left out. */
internal fun DrawScope.dottedUnderlines(
    layout: TextLayoutResult,
    ranges: List<IntRange>,
    color: Color,
    stroke: Float,
    gap: Float,
    trailing: Float = 0f,
) {
    val effect = PathEffect.dashPathEffect(floatArrayOf(stroke, gap * 0.5f), 0f)
    for (range in ranges) linesOf(layout, range, trailing) { box ->
        val y = box.bottom - stroke
        drawLine(color, Offset(box.left + 1f, y), Offset(box.right - 1f, y), strokeWidth = stroke, cap = StrokeCap.Round, pathEffect = effect)
    }
}

/** Fills the room of [range], its reading included, on each of its lines. */
private fun DrawScope.highlightRange(layout: TextLayoutResult, range: IntRange, color: Color, trailing: Float) {
    linesOf(layout, range, trailing) { box -> drawRoundRect(color, box.topLeft, box.size, CornerRadius(4.dp.toPx())) }
}

/** The box of [range] on each line it is on. */
private inline fun linesOf(layout: TextLayoutResult, range: IntRange, trailing: Float, line: (Rect) -> Unit) {
    val textLength = layout.layoutInput.text.length
    if (range.first >= textLength) return
    var i = range.first
    while (i <= range.last && i < textLength) {
        val n = layout.getLineForOffset(i)
        if (n >= layout.lineCount || layout.isLineEllipsized(n) && i >= layout.getLineEnd(n, visibleEnd = true)) return
        var box = layout.getBoundingBox(i++)
        while (i <= range.last && i < textLength && layout.getLineForOffset(i) == n) {
            val next = layout.getBoundingBox(i++)
            box = Rect(minOf(box.left, next.left), minOf(box.top, next.top), maxOf(box.right, next.right), maxOf(box.bottom, next.bottom))
        }
        if (box.right - trailing > box.left) line(box.copy(right = box.right - trailing))
    }
}

/** The play button of an English headword (MED-090): the generated clip or the platform's English voice. */
fun englishAudio(session: com.szdict.app.AppSession, word: String, playing: Any?): CardAudio? =
    if (session.env.appPlatform != com.szdict.app.AppPlatform.WEB && !session.env.speaker.hasVoice("en-US")) null
    else CardAudio(playing == com.szdict.app.EnglishAudioKey(word)) { session.playEnglish(word) }
