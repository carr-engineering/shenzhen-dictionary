package com.szdict.app.feature.pronunciation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.ui.kit.LocalSession
import com.szdict.app.i18n.AppStrings
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.recognition.pronunciation.PitchPoint
import com.szdict.recognition.pronunciation.SoundPart
import com.szdict.recognition.pronunciation.SoundState

// Green, brown and red of the tones and of the HSK cards, so that they fit every page colour. Never without a mark or words.
internal fun DictionaryPalette.ink(state: SoundState): Color = when (state) {
    SoundState.RIGHT -> tones[2]
    SoundState.BETTER -> tones[1]
    SoundState.WRONG -> tones[0]
    SoundState.MISSING -> muted
}

internal fun DictionaryPalette.wash(state: SoundState): Color = when (state) {
    SoundState.RIGHT -> hskTints[0]
    SoundState.BETTER -> hskTints[6]
    SoundState.WRONG -> hskTints[5]
    SoundState.MISSING -> Color.Transparent
}

/** The three things a syllable is judged on. */
internal fun partName(part: SoundPart): String = when (part) {
    SoundPart.TONE -> "Tone"
    SoundPart.INITIAL -> "Consonant"
    SoundPart.FINAL -> "Vowel"
}

/** How a part or a syllable went. */
internal fun stateName(state: SoundState): String = when (state) {
    SoundState.RIGHT -> "Good"
    SoundState.BETTER -> "Could be better"
    SoundState.WRONG -> "Work on it"
    SoundState.MISSING -> "Not said"
}

/** `3rd tone`. */
internal fun AppStrings.toneName(tone: Int): String = text(
    when (tone) {
        1 -> "1st tone"
        2 -> "2nd tone"
        3 -> "3rd tone"
        4 -> "4th tone"
        else -> "neutral tone"
    },
)

/** The colour of a tone, unless the reader wants none (SET-041). */
@Composable
internal fun toneInk(tone: Int): Color {
    val palette = LocalDictionaryPalette.current
    val settings by LocalSession.current.settings.collectAsState()
    return if (settings.toneColors) palette.tone(tone) else palette.fg
}

/** A check, a wave or a cross: the state without its colour. */
@Composable
internal fun StateMark(state: SoundState, size: Dp = 16.dp, color: Color = LocalDictionaryPalette.current.ink(state)) {
    if (state == SoundState.MISSING) return
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 16f
        val stroke = Stroke(2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path()
        when (state) {
            SoundState.RIGHT -> { path.moveTo(3 * u, 8.5f * u); path.lineTo(6.5f * u, 12 * u); path.lineTo(13 * u, 4.5f * u) }
            SoundState.BETTER -> { path.moveTo(2.5f * u, 9.5f * u); path.cubicTo(5.5f * u, 3.5f * u, 10.5f * u, 12.5f * u, 13.5f * u, 6.5f * u) }
            else -> { path.moveTo(4 * u, 4 * u); path.lineTo(12 * u, 12 * u); path.moveTo(12 * u, 4 * u); path.lineTo(4 * u, 12 * u) }
        }
        drawPath(path, color, style = stroke)
    }
}

// ---------------------------------------------------------------------- pitch (VOICE-107)

/** Where a level is drawn in a field [height] high: 5 near its top, 1 near its bottom. */
internal fun toneY(level: Float, height: Float) = height * (.5f + (3 - level.coerceIn(.4f, 5.6f)) * .175f)

private fun DrawScope.levels(points: List<PitchPoint>) = Path().apply {
    val edge = minOf(7.dp.toPx(), size.width * .07f)
    points.forEachIndexed { i, p ->
        val x = edge + p.x.coerceIn(0f, 1f) * (size.width - 2 * edge)
        val y = toneY(p.level, size.height)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
}

private fun points(line: FloatArray) = line.mapIndexed { i, level -> PitchPoint(i / (line.size - 1f), level) }

internal fun DrawScope.toneLine(line: FloatArray, color: Color, stroke: Dp) = voiceLine(points(line), color, stroke)

internal fun DrawScope.voiceLine(line: List<PitchPoint>, color: Color, stroke: Dp) {
    if (line.isNotEmpty()) drawPath(levels(line), color, style = Stroke(stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Around a [line]: as far as native speakers [stray] from it. */
internal fun DrawScope.toneBand(line: FloatArray, stray: FloatArray, color: Color) {
    val high = FloatArray(line.size) { (line[it] + stray[it]).coerceAtMost(5.4f) }
    val low = FloatArray(line.size) { (line[it] - stray[it]).coerceAtLeast(.6f) }
    drawPath(levels(points(high) + points(low).reversed()).apply { close() }, color)
}

/** The shape of a tone as a small line. */
@Composable
internal fun ToneCurve(line: FloatArray, color: Color, modifier: Modifier = Modifier, stroke: Dp = 3.dp) {
    Canvas(modifier) { toneLine(line, color, stroke) }
}

// ---------------------------------------------------------------------- text

/** `*ch*eap` with the letters between the stars underlined. */
internal fun starred(text: String) = buildAnnotatedString {
    text.split('*').forEachIndexed { i, piece ->
        if (i % 2 == 0) append(piece) else withStyle(SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)) { append(piece) }
    }
}

/** A few characters with their pinyin above them, in tone colours; a screen reader hears the text once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RubyText(text: PracticeText, size: Int, modifier: Modifier = Modifier) {
    // A punctuation mark stays on the line of the character before it.
    val groups = remember(text) {
        buildList<MutableList<SpokenPiece>> {
            for (piece in text.pieces) if (isNotEmpty() && piece.text.none { it.isLetterOrDigit() }) last() += piece else add(mutableListOf(piece))
        }
    }
    FlowRow(modifier.semantics(mergeDescendants = true) { contentDescription = text.text }, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (group in groups) Row(Modifier.clearAndSetSemantics { }) {
            for (piece in group) {
                val syllable = piece.readings.firstOrNull()
                val ink = if (syllable == null) LocalDictionaryPalette.current.fg else toneInk(syllable.toneNumber)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(syllable?.let(::marked).orEmpty(), color = ink, fontSize = (size * .56f).sp, lineHeight = (size * .74f).sp, maxLines = 1)
                    Text(piece.text, color = ink, fontSize = size.sp, lineHeight = (size * 1.3f).sp, maxLines = 1)
                }
            }
        }
    }
}
