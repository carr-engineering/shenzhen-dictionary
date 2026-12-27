package com.szdict.app.feature.books

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.BookText
import com.szdict.app.feature.books.format.StyleSpan
import com.szdict.app.feature.books.format.TextStyleKind
import com.szdict.app.feature.books.format.looksChinese
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.BookTextLook
import com.szdict.app.ui.kit.PassageText
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.SegmentationMode
import kotlin.math.exp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where a text of the chapter lies on screen, for the place in the book and the voice. */
internal class PlacedText { var coordinates: LayoutCoordinates? = null; var layout: TextLayoutResult? = null }

/** Shows the blocks of a chapter; [size] is the letter size in sp. */
internal class BlockLook(val session: AppSession, val reader: BookReader, val size: Float, val placed: MutableMap<TextKey, PlacedText>)

@Composable
internal fun BookBlock(look: BlockLook, index: Int, block: Block, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val size = look.size
    Box(modifier.fillMaxWidth()) {
        when (block) {
            is Block.Heading -> BlockText(
                look, TextKey(index, 0), block.text,
                size * when (block.level) { 1 -> 1.3f; 2 -> 1.16f; else -> 1.05f },
                Modifier.fillMaxWidth().padding(top = if (index == 0) 4.dp else 20.dp, bottom = 14.dp).semantics { heading() },
                align = if (block.level <= 2) TextAlign.Center else TextAlign.Start, weight = FontWeight.SemiBold,
            )
            is Block.Paragraph -> {
                val quoted = if (block.quote == 0) Modifier else Modifier.padding(start = 4.dp).drawBehind {
                    for (i in 0 until block.quote) drawLine(palette.accent.copy(alpha = 0.5f), Offset(i * 14.dp.toPx() + 1.5.dp.toPx(), 0f), Offset(i * 14.dp.toPx() + 1.5.dp.toPx(), this.size.height), 3.dp.toPx())
                }.padding(start = (14 * block.quote).dp)
                BlockText(
                    look, TextKey(index, 0), block.text, size, Modifier.fillMaxWidth().padding(bottom = 14.dp).then(quoted),
                    align = if (block.centered) TextAlign.Center else TextAlign.Start, italic = block.verse && !looksChinese(block.text.text),
                )
            }
            is Block.ListItem -> Row(Modifier.fillMaxWidth().padding(start = (block.depth * 20).dp, bottom = 8.dp)) {
                Text(
                    block.marker, Modifier.widthIn(min = (size * 1.3f).dp).padding(end = 8.dp).alignByBaseline(), color = palette.muted,
                    fontSize = (size * 0.86f).sp,
                )
                BlockText(look, TextKey(index, 0), block.text, size, Modifier.weight(1f).alignByBaseline())
            }
            is Block.Image -> BookImage(look, index, block)
            is Block.Table -> BookTable(look, index, block)
            is Block.Formula -> Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp)) {
                val math = block.math
                if (math != null) MathView(math, block.source, (size * 1.05f).sp, palette.fg) else CodeText(block.source, size, palette)
            }
            is Block.Code -> Box(Modifier.fillMaxWidth().padding(bottom = 16.dp)) { CodeText(block.text, size, palette) }
            Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(96.dp).height(1.dp).background(palette.border))
            }
        }
    }
}

@Composable
private fun CodeText(text: String, size: Float, palette: DictionaryPalette) {
    Text(
        text, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.bgSoft).horizontalScroll(rememberScrollState()).padding(14.dp),
        fontFamily = FontFamily.Monospace, fontSize = (size * 0.66f).sp, lineHeight = (size * 0.98f).sp, color = palette.fg, softWrap = false,
    )
}

/** A text of the chapter: readings above the hard words, every word a tap away, the voice's sentence marked. */
@Composable
internal fun BlockText(
    look: BlockLook, key: TextKey, text: BookText, size: Float, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start, weight: FontWeight? = null, italic: Boolean = false,
) {
    if (text.isBlank) return
    val reader = look.reader
    val palette = LocalDictionaryPalette.current
    val chinese = remember(text) { looksChinese(text.text) }
    LaunchedEffect(reader, key, text) { reader.request(key) }
    val passage = reader.passage(key)?.takeIf { it.text == text.text } ?: remember(text) { AnalysedPassage.empty(text.text, look.session.mode, SegmentationMode.HANZI, -1) }
    val placed = remember(key, text) { PlacedText() }
    DisposableEffect(key, text) {
        look.placed[key] = placed
        onDispose { if (look.placed[key] === placed) look.placed.remove(key) }
    }
    val player = reader.player
    // The sentence that is read; else, without the light of the voice, the one of the word that is looked up.
    val spoken = player.current?.takeIf { it.key == key && (player.playing || player.marked) }
    val sentence = spoken ?: if (player.playing) null else reader.lookedUp(key)
    val shownSentence by rememberUpdatedState(sentence)
    val styles = remember(text, palette) { spanStyles(text.spans, palette) }
    val bookLook = remember(text, styles, palette, sentence != null) {
        BookTextLook(
            styles = styles,
            behind = if (sentence == null && text.spans.none { it.kind == TextStyleKind.DOTS }) null else { layout ->
                shownSentence?.let { drawSentence(layout, it, player.position, palette, glows = player.playing && player.waiting == null || player.marked && look.session.wordSheet == null) }
                for (s in text.spans) if (s.kind == TextStyleKind.DOTS) drawDots(layout, s, palette.fg)
            },
            modifier = Modifier.onPlaced { placed.coordinates = it },
            onLayout = { placed.layout = it },
        )
    }
    val base = MaterialTheme.typography.bodyLarge
    val style = remember(size, align, weight, italic, base, chinese) {
        base.merge(TextStyle(
            fontSize = size.sp, textAlign = align, fontWeight = weight, fontStyle = if (italic) FontStyle.Italic else null,
            lineHeight = if (chinese) (size * 1.45f).sp else (size * 1.5f).sp, letterSpacing = 0.sp,
        ))
    }
    PassageText(
        passage = passage, selectedOffset = look.session.selectionFor(reader, reader.passage(key)), onTap = { reader.tap(key, it) },
        modifier = modifier, style = style, ruby = chinese, book = bookLook,
    )
}

private fun spanStyles(spans: List<StyleSpan>, palette: DictionaryPalette): (androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit)? {
    if (spans.isEmpty()) return null
    return {
        for (s in spans) {
            val style = when (s.kind) {
                TextStyleKind.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                TextStyleKind.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                TextStyleKind.UNDERLINE -> SpanStyle(textDecoration = TextDecoration.Underline)
                TextStyleKind.STRIKE -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                TextStyleKind.SUPER -> SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.66.em)
                TextStyleKind.SUB -> SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.66.em)
                TextStyleKind.CODE -> SpanStyle(fontFamily = FontFamily.Monospace, background = palette.bgSoft, fontSize = 0.88.em)
                TextStyleKind.NOTE -> SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.66.em, color = palette.accent, fontWeight = FontWeight.SemiBold)
                TextStyleKind.MATH -> SpanStyle(fontFamily = FontFamily.Serif)
                TextStyleKind.DOTS -> null
            }
            if (style != null && s.end <= length) addStyle(style, s.start, s.end)
        }
    }
}

/** The dots under stressed characters, as printed Chinese has them in place of italics. */
private fun DrawScope.drawDots(layout: TextLayoutResult, span: StyleSpan, color: Color) {
    val r = 1.6.dp.toPx()
    for (i in span.start until span.end) {
        if (layout.layoutInput.text[i].isWhitespace()) continue
        val box = layout.getBoundingBox(i)
        drawCircle(color, r, Offset(box.center.x, box.bottom - r * 0.4f))
    }
}

/** A bell curve (normal distribution) from one end of the voice's line to the other, three deviations each side, 0 at the ends. */
private val VoiceBell: List<Pair<Float, Float>> = List(25) { i ->
    val at = i / 24f
    val z = (at - 0.5f) * 6f
    val foot = exp(-4.5f)
    at to ((exp(-z * z / 2f) - foot) / (1f - foot)).coerceIn(0f, 1f)
}

/**
 * The sentence that is heard, tinted, and under it a line that is strongest at the place of the voice and fades to
 * both sides like a bell curve (MED-102): the edge of the tint is exact, the line has no ends, because the voice only
 * knows about where it is.
 */
internal fun DrawScope.drawSentence(layout: TextLayoutResult, sentence: SentenceRef, position: Float, palette: DictionaryPalette, glows: Boolean) {
    val end = minOf(sentence.end, layout.layoutInput.text.length)
    if (sentence.start >= end) return
    val tint = palette.amber.copy(alpha = 0.13f)
    // Between two sentences nothing is said.
    val bell = if (glows) VoiceBell.map { (at, height) -> at to palette.amber.copy(alpha = 0.95f * height) }.toTypedArray() else null
    val chinese = looksChinese(layout.layoutInput.text.text)
    val radius = CornerRadius(5.dp.toPx())
    val centre = position.toInt().coerceIn(sentence.start, end - 1)
    val centreLine = layout.getLineForOffset(centre)
    val centreBox = layout.getBoundingBox(centre)
    val x = centreBox.left + centreBox.width * (position - centre).coerceIn(0f, 1f)
    val reach = centreBox.height * if (chinese) 2.4f else 2.8f
    val stroke = 3.dp.toPx()
    for (line in layout.getLineForOffset(sentence.start)..layout.getLineForOffset(end - 1)) {
        val from = maxOf(sentence.start, layout.getLineStart(line))
        val to = minOf(end, layout.getLineEnd(line, visibleEnd = true))
        if (from >= to) continue
        val left = layout.getBoundingBox(from).left - 3.dp.toPx()
        val right = layout.getBoundingBox(to - 1).right + 1.dp.toPx()
        val top = layout.getLineTop(line) + 1.dp.toPx()
        val size = Size(right - left, layout.getLineBottom(line) - layout.getLineTop(line) - 2.dp.toPx())
        drawRoundRect(tint, Offset(left, top), size, radius)
        if (bell == null) continue
        // At the end of a line the voice's line runs on at the start of the next one.
        val here = when (line) {
            centreLine -> x
            centreLine + 1 -> left - (layout.getLineRight(centreLine) - x)
            centreLine - 1 -> right + (x - layout.getLineLeft(centreLine))
            else -> null
        } ?: continue
        if (here + reach < left || here - reach > right) continue
        drawRoundRect(
            Brush.horizontalGradient(*bell, startX = here - reach, endX = here + reach),
            Offset(left, top + size.height - stroke), Size(size.width, stroke), CornerRadius(stroke / 2f),
        )
    }
}

@Composable
private fun BookImage(look: BlockLook, index: Int, block: Block.Image) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val path = block.path
    val content = look.reader.content
    var missing by remember(path) { mutableStateOf(path == null) }
    val picture by produceState<ImageBitmap?>(null, path, content) {
        value = path?.let { withContext(Dispatchers.Default) { content?.image?.invoke(it)?.let { bytes -> decodePicture(bytes, 1600) } } }
        if (value == null) missing = true
    }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val shown = picture
        val label = block.caption.text.ifBlank { strings.text("Picture") }
        when {
            shown != null -> Image(
                shown, contentDescription = label, contentScale = ContentScale.Fit,
                // Small pictures keep their size; none is taller than a page.
                modifier = Modifier.widthIn(max = maxOf(shown.width / 1.5f, 48f).dp).fillMaxWidth()
                    .then(if (shown.height > shown.width * 1.4f) Modifier.widthIn(max = (520f * shown.width / shown.height).dp) else Modifier)
                    .aspectRatio(shown.width.toFloat() / shown.height).clip(RoundedCornerShape(8.dp)),
            )
            missing && block.caption.isBlank -> Unit
            missing -> Unit
            // Keeps the lines below from jumping by much when the picture is there.
            else -> Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)).background(palette.bgSoft))
        }
        if (!block.caption.isBlank) BlockText(look, TextKey(index, 0), block.caption, look.size * 0.8f, Modifier.fillMaxWidth(), align = TextAlign.Center)
    }
}

/** A table as wide as it needs to be. Wide columns wrap to fit the page; only a table with too many of them scrolls sideways. */
@Composable
private fun BookTable(look: BlockLook, index: Int, block: Block.Table) {
    val palette = LocalDictionaryPalette.current
    val columns = block.rows.maxOfOrNull { it.size } ?: return
    val size = look.size * 0.82f
    val cellLimit: Dp = (look.size * 11).dp
    val cellLeast: Dp = (look.size * 5).dp
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp)) {
        val room = constraints.maxWidth
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            var n = 0
            Layout(
                modifier = Modifier.border(1.dp, palette.border, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)),
                content = {
                    block.rows.forEachIndexed { r, row ->
                        for (c in 0 until columns) {
                            val cell = row.getOrNull(c)
                            val key = if (cell != null) TextKey(index, n++) else null
                            Box(
                                Modifier.background(if (r == 0 && block.header) palette.bgSoft else Color.Transparent)
                                    .drawBehind {
                                        if (r > 0) drawLine(palette.border, Offset.Zero, Offset(this.size.width, 0f), 1.dp.toPx())
                                        if (c > 0) drawLine(palette.border, Offset.Zero, Offset(0f, this.size.height), 1.dp.toPx())
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) { if (cell != null && key != null) BlockText(look, key, cell, size, weight = if (r == 0 && block.header) FontWeight.SemiBold else null) }
                        }
                    }
                },
            ) { measurables, _ ->
                val natural = IntArray(columns) { c -> block.rows.indices.maxOf { r -> measurables[r * columns + c].maxIntrinsicWidth(Constraints.Infinity) }.coerceAtLeast(40.dp.roundToPx()) }
                val limit = columnLimit(natural, room).let { if (it >= cellLeast.roundToPx()) it else cellLimit.roundToPx() }
                val widths = IntArray(columns) { minOf(natural[it], limit) }
                val heights = IntArray(block.rows.size) { r -> (0 until columns).maxOf { c -> measurables[r * columns + c].minIntrinsicHeight(widths[c]) } }
                val placeables = measurables.mapIndexed { i, m -> m.measure(Constraints.fixed(widths[i % columns], heights[i / columns])) }
                layout(widths.sum(), heights.sum()) {
                    var y = 0
                    for (r in heights.indices) {
                        var x = 0
                        for (c in 0 until columns) { placeables[r * columns + c].place(x, y); x += widths[c] }
                        y += heights[r]
                    }
                }
            }
        }
    }
}

/** The widest a column may be for columns of [natural] widths to fit [room] together; narrow ones keep their width. */
internal fun columnLimit(natural: IntArray, room: Int): Int {
    var left = room
    natural.sorted().forEachIndexed { i, width ->
        val share = left / (natural.size - i)
        if (width > share) return share
        left -= width
    }
    return Int.MAX_VALUE
}
