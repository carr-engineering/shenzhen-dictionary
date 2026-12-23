package com.szdict.app.feature.grammar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.hskLevelLabel
import com.szdict.app.ui.kit.passageAnnotatedString
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.GrammarLessonRef
import com.szdict.core.api.GrammarRun
import com.szdict.core.api.GrammarWord
import com.szdict.core.api.Script
import com.szdict.core.api.plainText

/** Lessons a list shows before its "more lessons" row. */
internal const val LESSONS_SHOWN = 3

/** Lesson text: Chinese words go to [onWord], links open the browser. */
internal fun lessonText(
    runs: List<GrammarRun>,
    script: Script,
    palette: DictionaryPalette,
    onWord: (GrammarRun.Word) -> Unit,
    onLink: (url: String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    runs.forEachIndexed { i, run ->
        val start = length
        append(run.text(script))
        if (run.bold || run.italic) {
            addStyle(SpanStyle(fontWeight = if (run.bold) FontWeight.SemiBold else null, fontStyle = if (run.italic) FontStyle.Italic else null), start, length)
        }
        when (run) {
            is GrammarRun.Word -> {
                val style = SpanStyle(color = palette.accent, fontWeight = if (run.bold) FontWeight.SemiBold else FontWeight.Medium)
                addLink(LinkAnnotation.Clickable("word-$i", TextLinkStyles(style)) { onWord(run) }, start, length)
            }
            is GrammarRun.Link -> {
                val style = SpanStyle(color = palette.accent, textDecoration = TextDecoration.Underline)
                addLink(LinkAnnotation.Clickable("link-$i", TextLinkStyles(style)) { onLink(run.url) }, start, length)
            }
            is GrammarRun.Text -> Unit
        }
    }
}

/**
 * An example sentence whose [words] are one tap target each ([onWord] gets the index), never single
 * characters. Tone colours come from [passage]; the word [selected] in the open sheet is marked.
 */
internal fun sentenceText(
    text: String,
    words: List<GrammarWord>,
    passage: AnalysedPassage?,
    selected: Int?,
    palette: DictionaryPalette,
    onWord: (Int) -> Unit,
): AnnotatedString = buildAnnotatedString {
    if (passage?.text == text) append(passageAnnotatedString(passage, null, toneColors = true, palette, ruby = false)) else append(text)
    val pressed = SpanStyle(background = palette.accentSoft)
    words.forEachIndexed { i, word ->
        // A word keeps its tone colours and gets no link decoration.
        val styles = TextLinkStyles(style = if (i == selected) pressed else SpanStyle(), hoveredStyle = pressed, pressedStyle = pressed)
        addLink(LinkAnnotation.Clickable("sentence-word-$i", styles) { onWord(i) }, word.start, word.end)
    }
}

/** `HSK 3`, `HSK 3–5`, `HSK 6–9`; null for a lesson outside the syllabus. */
internal fun lessonLevelLabel(levels: List<Int>): String? = when {
    levels.isEmpty() -> null
    levels.size == 1 -> hskLevelLabel(levels.single())
    else -> "HSK ${levels.first()}–${levels.last().let { if (it == 7) 9 else it }}"
}

/** The card around a list of rows, each row led by a hairline except the first. */
@Composable
internal fun RowsCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = palette.panel, border = BorderStroke(1.dp, palette.border)) {
        Column { content() }
    }
}

/** One lesson of a list: its title, its HSK levels when [showLevels], and a chevron. */
@Composable
internal fun LessonRow(lesson: GrammarLessonRef, script: Script, divider: Boolean, showLevels: Boolean, onOpen: (GrammarLessonRef) -> Unit) {
    val palette = LocalDictionaryPalette.current
    if (divider) HorizontalDivider(color = palette.border)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(lesson) }.heightIn(min = 48.dp).padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(lesson.title.plainText(script), style = MaterialTheme.typography.bodyLarge, color = palette.fg, modifier = Modifier.weight(1f))
        if (showLevels) lessonLevelLabel(lesson.levels)?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = palette.hsk(lesson.levels.first()), maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(20.dp))
    }
}

/** The row that reveals the rest of a list (`4 more lessons`); it goes away once tapped. */
@Composable
internal fun MoreRow(label: String, divider: Boolean, onExpand: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    if (divider) HorizontalDivider(color = palette.border)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onExpand).heightIn(min = 44.dp).padding(start = 16.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = palette.accent, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
    }
}

/** The rows of [lessons], collapsed to [LESSONS_SHOWN] until [expanded]. */
@Composable
internal fun LessonRows(
    lessons: List<GrammarLessonRef>,
    script: Script,
    expanded: Boolean,
    onExpand: () -> Unit,
    onOpen: (GrammarLessonRef) -> Unit,
    leadingDivider: Boolean = false,
    showLevels: Boolean = false,
) {
    // A "1 more lesson" row would take the space of the lesson itself.
    val shown = if (expanded || lessons.size <= LESSONS_SHOWN + 1) lessons else lessons.take(LESSONS_SHOWN)
    shown.forEachIndexed { i, lesson -> LessonRow(lesson, script, divider = leadingDivider || i > 0, showLevels = showLevels, onOpen = onOpen) }
    if (shown.size < lessons.size) MoreRow(appStrings().text("{0} more lessons", lessons.size - shown.size), divider = true, onExpand = onExpand)
}
