package com.szdict.app.feature.grammar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.szdict.app.AppSession
import com.szdict.app.DetailRoute
import com.szdict.app.SheetTerm
import com.szdict.app.feature.entry.EntryFrame
import com.szdict.app.feature.entry.EntryFrameState
import com.szdict.app.feature.entry.EntryShareButton
import com.szdict.app.feature.hsk.HskStates
import com.szdict.app.i18n.appStrings
import com.szdict.app.openTerm
import com.szdict.app.ui.kit.HskBadge
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.PlayButton
import com.szdict.app.ui.kit.SectionLabel
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.DictException
import com.szdict.core.api.DictMode
import com.szdict.core.api.GrammarBlock
import com.szdict.core.api.GrammarExample
import com.szdict.core.api.GrammarLesson
import com.szdict.core.api.GrammarPoint
import com.szdict.core.api.GrammarRun
import com.szdict.core.api.Route
import com.szdict.core.api.Routes
import com.szdict.core.api.Script
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.plainText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Patterns, and HSK points, shown before "more". */
private const val PATTERNS_SHOWN = 3
private const val POINTS_SHOWN = 2

/** What the parts of a lesson need: where words, links and points go. */
private class LessonActions(
    val session: AppSession,
    val route: DetailRoute.Lesson,
    val script: Script,
    private val scope: CoroutineScope,
    val onLink: (String) -> Unit,
    val onPoint: (GrammarPoint) -> Unit,
) {
    /** Analysed example sentences, so scrolling back does not analyse them again. */
    val passages = HashMap<String, AnalysedPassage>()

    val sheetOwner: String get() = "lesson-${route.key}"
    private var lookup: Job? = null

    /**
     * A tap on the word [index] of [words], one sentence or a single word of the text (ENT-161): its own
     * entry, found by its characters and reading, else the sheet of the words within it.
     */
    fun open(words: List<GrammarRun.Word>, index: Int) {
        lookup?.cancel()
        lookup = scope.launch {
            try {
                val entry = session.dictionary(route.mode).grammarWordId(words[index])
                if (entry != null) session.openEntry(entry, route.mode, nested = true)
                else session.openTerm(sheetOwner, route.mode, script, sheetTerms(words), index)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The lesson stays readable; another tap tries again.
            }
        }
    }

    fun sheetTerms(words: List<GrammarRun.Word>): List<SheetTerm> = words.map { SheetTerm(it.text(script), it.text(script)) }
}

/**
 * A grammar lesson (ENT-160, ENT-161): title and HSK levels, the patterns, the explanation, example sentences
 * whose words open their entries, the HSK points it teaches, related lessons and its source.
 * The sentences and their voice are Mandarin in both modes; script and word lookup are those of the route's mode.
 */
@Composable
fun LessonScreen(session: AppSession, route: DetailRoute.Lesson, twoPane: Boolean, onBack: () -> Unit, onClose: () -> Unit) {
    var showBack by remember(route.key) { mutableStateOf(session.showsBack(route, twoPane)) }
    if (session.routes.any { it.key == route.key }) showBack = session.showsBack(route, twoPane)
    val frame = EntryFrameState(twoPane, showBack, onBack, onClose)
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val script = settings.script(route.mode)
    var lesson by remember(route.key) { mutableStateOf<GrammarLesson?>(null) }
    var error by remember(route.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(route.key) {
        try {
            lesson = session.dictionary(route.mode).grammarLesson(route.lessonId)
            error = if (lesson == null) strings.text("This lesson does not exist") else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: DictException) {
            error = strings.text("Unable to load lesson") + ": " + e.error.message
        } catch (e: Exception) {
            error = strings.text("Unable to load lesson") + (e.message?.let { ": $it" } ?: "")
        }
    }
    val scope = rememberCoroutineScope()
    val actions = remember(route.key, script, twoPane) {
        LessonActions(
            session, route, script,
            scope,
            onLink = { session.env.links.open(it) },
            onPoint = { HskStates.of(session).showGrammarPoint(it.id, route.mode, keepLesson = twoPane) },
        )
    }
    val list = rememberLazyListState()
    val titlePx = with(LocalDensity.current) { 40.dp.toPx() }
    val titleVisible by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > titlePx } }
    val title = lesson?.ref?.title?.plainText(script)
    EntryFrame(
        title = title,
        frame = frame,
        titleVisible = titleVisible,
        action = lesson?.let { l -> { EntryShareButton(Routes.url(Route.Lesson(l.ref.id, l.ref.slug, route.mode)), title.orEmpty()) } },
    ) {
        val current = lesson
        when {
            current != null -> {
                val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
                var allPatterns by rememberSaveable { mutableStateOf(false) }
                var allPoints by rememberSaveable { mutableStateOf(false) }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = list,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp + bottom + LocalSheetInset.current),
                ) {
                    lessonItems(current, actions, allPatterns, { allPatterns = true }, allPoints, { allPoints = true })
                }
            }
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error.orEmpty(), style = MaterialTheme.typography.titleMedium, color = palette.muted, modifier = Modifier.padding(24.dp))
            }
            else -> Box(Modifier.fillMaxSize())
        }
    }
}

private fun LazyListScope.lessonItems(
    lesson: GrammarLesson,
    actions: LessonActions,
    allPatterns: Boolean,
    onAllPatterns: () -> Unit,
    allPoints: Boolean,
    onAllPoints: () -> Unit,
) {
    item(key = "title") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                lesson.ref.title.plainText(actions.script), fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold,
                color = LocalDictionaryPalette.current.fg, modifier = Modifier.semantics { heading() },
            )
            HskBadge(lesson.ref.levels)
        }
    }
    if (lesson.patterns.isNotEmpty()) item(key = "patterns") {
        val shown = if (allPatterns || lesson.patterns.size <= PATTERNS_SHOWN + 1) lesson.patterns else lesson.patterns.take(PATTERNS_SHOWN)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Patterns", modifier = Modifier.padding(top = 20.dp))
            shown.forEach { PatternBox(it, lesson, actions) }
            if (shown.size < lesson.patterns.size) {
                MoreRow(appStrings().text("{0} more patterns", lesson.patterns.size - shown.size), divider = false, onExpand = onAllPatterns)
            }
        }
    }
    item(key = "explanation") { SectionLabel("Explanation", modifier = Modifier.padding(top = 20.dp)) }
    itemsIndexed(lesson.blocks, key = { i, _ -> "block-$i" }, contentType = { _, b -> b::class }) { _, block -> Block(block, lesson, actions) }
    if (lesson.examples.isNotEmpty()) item(key = "examples") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Examples", lesson.examples.size, Modifier.padding(top = 24.dp))
            ExamplesCard(lesson.examples, incorrect = false, actions)
        }
    }
    if (lesson.points.isNotEmpty()) item(key = "points") {
        val shown = if (allPoints || lesson.points.size <= POINTS_SHOWN + 1) lesson.points else lesson.points.take(POINTS_SHOWN)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("HSK points this lesson teaches", lesson.points.size, Modifier.padding(top = 24.dp))
            RowsCard {
                shown.forEachIndexed { i, point -> PointRow(point, divider = i > 0, actions) }
                if (shown.size < lesson.points.size) {
                    MoreRow(appStrings().text("{0} more points", lesson.points.size - shown.size), divider = true, onExpand = onAllPoints)
                }
            }
        }
    }
    if (lesson.related.isNotEmpty()) item(key = "related") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Related lessons", lesson.related.size, Modifier.padding(top = 24.dp))
            RowsCard {
                LessonRows(lesson.related, actions.script, expanded = true, onExpand = {}, onOpen = { actions.session.openLesson(it.id, it.slug, nested = true, mode = actions.route.mode) }, showLevels = true)
            }
        }
    }
    item(key = "source") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("Source", modifier = Modifier.padding(top = 24.dp))
            Prose(lesson.source, actions, MaterialTheme.typography.bodyMedium, muted = true)
        }
    }
}

@Composable
private fun Prose(runs: List<GrammarRun>, actions: LessonActions, style: TextStyle, modifier: Modifier = Modifier, muted: Boolean = false) {
    val palette = LocalDictionaryPalette.current
    val text = remember(runs, actions, palette) { lessonText(runs, actions.script, palette, { actions.open(listOf(it), 0) }, actions.onLink) }
    SelectionContainer(modifier) { Text(text, style = style, color = if (muted) palette.muted else palette.fg) }
}

@Composable
private fun PatternBox(runs: List<GrammarRun>, lesson: GrammarLesson, actions: LessonActions, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val tint = lesson.ref.levels.firstOrNull()?.let(palette::hskTint) ?: palette.bgSoft
    Prose(
        runs, actions, MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium),
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(tint).padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

@Composable
private fun Block(block: GrammarBlock, lesson: GrammarLesson, actions: LessonActions) {
    val body = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp)
    when (block) {
        is GrammarBlock.Heading -> Prose(
            block.text, actions,
            if (block.level <= 1) body.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
            else body.copy(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            Modifier.padding(top = if (block.level <= 1) 24.dp else 18.dp).semantics { heading() },
        )
        is GrammarBlock.Paragraph -> Prose(block.text, actions, body, Modifier.padding(top = 12.dp))
        is GrammarBlock.Pattern -> PatternBox(block.text, lesson, actions, Modifier.padding(top = 12.dp))
        is GrammarBlock.Examples -> Box(Modifier.padding(top = 12.dp)) { ExamplesCard(block.items, block.incorrect, actions) }
        is GrammarBlock.Bullets -> Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            block.items.forEachIndexed { i, item ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (block.ordered) "${i + 1}." else "•", style = body, color = LocalDictionaryPalette.current.muted)
                    Prose(item, actions, body, Modifier.weight(1f))
                }
            }
        }
        is GrammarBlock.Table -> LessonTable(block, actions, Modifier.padding(top = 12.dp))
    }
}

/** Example sentences in one card; [incorrect] ones are struck through and have no play button. */
@Composable
private fun ExamplesCard(items: List<GrammarExample>, incorrect: Boolean, actions: LessonActions) {
    val palette = LocalDictionaryPalette.current
    RowsCard {
        items.forEachIndexed { i, example ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = palette.border)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    if (incorrect) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
                            Text(appStrings().text("Incorrect"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = palette.accent)
                        }
                    }
                    ExampleSentence(example, incorrect, actions)
                    SelectionContainer {
                        Column {
                            if (example.pinyin.isNotEmpty()) {
                                Text(example.pinyin, style = MaterialTheme.typography.bodyMedium, color = if (incorrect) palette.muted else palette.accent)
                            }
                            if (example.english.isNotEmpty()) Text(example.english, style = MaterialTheme.typography.bodyMedium, color = palette.muted)
                        }
                    }
                }
                if (!incorrect) {
                    val playing by actions.session.playing.collectAsState()
                    val key = "lesson-${actions.route.key}-${example.simplified}"
                    PlayButton(enabled = true, playing = playing == key, onClick = { actions.session.speak(key, example.text(actions.script), DictMode.MANDARIN) })
                }
            }
        }
    }
}

/** The Chinese of an example, each word a tap target; an incorrect one is plain text. */
@Composable
private fun ExampleSentence(example: GrammarExample, incorrect: Boolean, actions: LessonActions) {
    val palette = LocalDictionaryPalette.current
    val session = actions.session
    val text = example.text(actions.script)
    // The pinyin under the sentence is Mandarin: Cantonese tone colours would contradict it.
    val toneColors = LocalDisplayPrefs.current.toneColors && actions.route.mode == DictMode.MANDARIN
    val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 29.sp)
    if (incorrect) {
        Text(text, style = style.copy(textDecoration = TextDecoration.LineThrough), color = palette.muted)
        return
    }
    var passage by remember(text) { mutableStateOf(actions.passages[text]) }
    LaunchedEffect(text, toneColors) {
        if (passage != null || !toneColors) return@LaunchedEffect
        passage = try {
            session.dictionary(actions.route.mode).analyse(text, SegmentationMode.HANZI).also { actions.passages[text] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null   // The sentence stays readable, only without tone colours.
        }
    }
    val words = remember(example) { example.words.map(example::word) }
    val terms = remember(words, actions) { actions.sheetTerms(words) }
    val selected = session.wordSheet?.takeIf { it.owner == actions.sheetOwner }?.term?.takeIf { it.terms == terms }?.index
    val coloured = passage.takeIf { toneColors }
    val shown = remember(example, text, coloured, selected, palette, actions) {
        sentenceText(text, example.words, coloured, selected, palette) { actions.open(words, it) }
    }
    SelectionContainer { Text(shown, style = style, color = palette.fg) }
}

@Composable
private fun PointRow(point: GrammarPoint, divider: Boolean, actions: LessonActions) {
    val palette = LocalDictionaryPalette.current
    if (divider) HorizontalDivider(color = palette.border)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { actions.onPoint(point) }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HskBadge(listOf(point.level))
        Column(Modifier.weight(1f)) {
            Text(point.title(actions.script), fontSize = 17.sp, lineHeight = 24.sp, color = palette.fg)
            Text(point.gloss.text(appStrings().lang), style = MaterialTheme.typography.bodyMedium, color = palette.muted)
        }
    }
}

/** A table as wide as its columns need, scrolled sideways when that is wider than the page. */
@Composable
private fun LessonTable(table: GrammarBlock.Table, actions: LessonActions, modifier: Modifier = Modifier) {
    val palette = LocalDictionaryPalette.current
    val rows = remember(table) { listOf(table.header) + table.rows }
    val columns = rows.maxOf { it.size }
    val style = MaterialTheme.typography.bodyMedium
    RowsCard(modifier) {
        Layout(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            content = {
                rows.forEachIndexed { r, row ->
                    repeat(columns) { c ->
                        Prose(
                            row.getOrNull(c).orEmpty(), actions, if (r == 0) style.copy(fontWeight = FontWeight.SemiBold) else style,
                            Modifier.widthIn(max = 220.dp).padding(horizontal = 12.dp, vertical = 8.dp), muted = r == 0,
                        )
                    }
                }
                repeat(rows.size - 1) { HorizontalDivider(color = palette.border) }
            },
        ) { measurables, _ ->
            val cells = measurables.take(rows.size * columns).map { it.measure(Constraints()) }
            val widths = IntArray(columns) { c -> rows.indices.maxOf { r -> cells[r * columns + c].width } }
            val heights = IntArray(rows.size) { r -> (0 until columns).maxOf { c -> cells[r * columns + c].height } }
            val lines = measurables.drop(rows.size * columns).map { it.measure(Constraints.fixedWidth(widths.sum())) }
            layout(widths.sum(), heights.sum()) {
                var y = 0
                rows.indices.forEach { r ->
                    var x = 0
                    repeat(columns) { c ->
                        cells[r * columns + c].place(x, y)
                        x += widths[c]
                    }
                    if (r > 0) lines[r - 1].place(0, y)
                    y += heights[r]
                }
            }
        }
    }
}
