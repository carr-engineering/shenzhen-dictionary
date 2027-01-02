package com.szdict.app.feature.books

import com.szdict.app.benchmark.ProbeScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.szdict.app.ui.kit.LocalWordHover
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.feature.books.format.Block
import com.szdict.app.feature.books.format.Sections
import com.szdict.app.feature.books.format.texts
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.LocalDisplayPrefs
import com.szdict.app.ui.kit.LocalPageLayers
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.WithTooltip
import com.szdict.app.ui.kit.focusReturnsHere
import com.szdict.app.ui.theme.BlendingTheme
import com.szdict.app.ui.theme.BookPageTheme
import com.szdict.app.ui.theme.LocalAppearanceFade
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.user.ReadingDesk
import com.szdict.core.api.BOOK_TEXT_SIZES
import com.szdict.core.api.BookLook
import com.szdict.core.api.BookPage
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** An open book (TXT-130): the text and nothing under it; the controls float at the top and leave while the reader reads on. */
@Composable
fun ReaderScreen(session: AppSession, file: String, onBack: () -> Unit) {
    val settings by session.settings.collectAsState()
    BookPageTheme(session.bookLook(settings)) {
        CompositionLocalProvider(LocalDisplayPrefs provides LocalDisplayPrefs.current.with(settings.bookPassages)) { OpenBook(session, file, onBack) }
    }
}

@Composable
private fun OpenBook(session: AppSession, file: String, onBack: () -> Unit) {
    val library = remember(session) { BookLibrary.of(session) }
    LaunchedEffect(library) { library.load() }
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    if (!library.loaded) { Box(Modifier.fillMaxSize().background(palette.bg)); return }
    val reader = remember(file) { BookReader.of(session, file) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(reader, lifecycle) { lifecycle.currentStateFlow.collect { reader.onScreen = it.isAtLeast(Lifecycle.State.STARTED) } }
    val settings by session.settings.collectAsState()
    LaunchedEffect(settings.dictionaryMode, settings.script) { reader.settingsChanged() }
    val generation = session.dataGeneration
    val firstGeneration = remember { generation }
    LaunchedEffect(generation) { if (generation != firstGeneration) reader.dictionaryChanged() }
    LaunchedEffect(reader) { session.companionArrivals.drop(1).collect { reader.modelArrived() } }
    // The sheet of a tapped word was closed: the voice goes on (MED-101).
    val sheetOpen = session.wordSheet?.owner === reader
    var sheetWasOpen by remember { mutableStateOf(false) }
    val covered = session.routes.lastOrNull().let { it !is com.szdict.app.DetailRoute.Book }
    LaunchedEffect(sheetOpen, covered) {
        if (sheetWasOpen && !sheetOpen && !covered) reader.player.sheetClosed()
        if (sheetOpen) sheetWasOpen = true else if (!covered) sheetWasOpen = false
    }

    var bar by remember(file) { mutableStateOf(true) }
    var menu by remember { mutableStateOf<ReaderSheet?>(null) }
    // The page wears the colour that is being chosen (SET-045), and the old one again when the sheet closes without it.
    val fade = LocalAppearanceFade.current
    fun tryLook(look: BookLook?) {
        val now = session.settings.value
        val set = { session.triedLook = look }
        if (fade == null || session.bookLook(now) == (look ?: now.bookLook)) set() else fade.change(set)
    }
    LaunchedEffect(menu) { if (menu != ReaderSheet.PAGE_COLOR && session.triedLook != null) tryLook(null) }
    DisposableEffect(Unit) { onDispose { session.triedLook = null } }
    val player = reader.player

    BoxWithConstraints(Modifier.fillMaxSize().background(palette.bg)) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val barHeight = 72.dp
        val wide = maxWidth >= 600.dp
        val column = if (maxWidth >= 1000.dp) 680.dp else 600.dp
        val side = maxOf(20.dp, (maxWidth - column) / 2)
        val chapter = reader.shown
        when {
            reader.failed -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings.text("The file of this book is gone or can't be read any more."), color = palette.muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
            }
            chapter == null -> {
                var late by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { delay(300); late = true }
                if (late) CircularProgressIndicator(Modifier.align(Alignment.Center), color = palette.accent)
            }
            else -> key(chapter) {
                ChapterPage(
                    session, reader, chapter, contentTop = top + barHeight + 8.dp, visibleTop = top + 4.dp, side = side,
                    bottom = bottom + 40.dp + LocalSheetInset.current, size = BOOK_TEXT_SIZES[settings.bookTextSize.coerceIn(BOOK_TEXT_SIZES.indices)].toFloat(),
                    barShown = { bar }, onBar = { bar = it },
                )
            }
        }

        // ---- the fades: the text stays visible almost to the top edge; under the controls it fades from lower down ----
        val reduceMotion = LocalReduceMotion.current
        val shown by animateFloatAsState(if (bar) 1f else 0f, if (reduceMotion) snap() else tween(200))
        Box(Modifier.fillMaxWidth().height(top + 14.dp).background(remember(palette.bg) { softFade(palette.bg, 2f) }))
        Box(
            Modifier.fillMaxWidth().height(top + barHeight + 48.dp).graphicsLayer { alpha = shown }
                .background(remember(palette.bg) { softFade(palette.bg, 3.4f) }),
        )

        // ---- the controls ----
        val scope = rememberCoroutineScope()
        val toggle: () -> Unit = {
            if (player.playing) player.pause()
            else session.voiceOffers.readAloud(reader.chinese) { scope.launch { player.askForControls(); reader.startReading() } }
        }
        var lingers by remember { mutableStateOf(false) }
        LaunchedEffect(player.playing) {
            if (player.playing) lingers = true else if (lingers) { delay(3_000); lingers = false }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = top + 8.dp, start = 12.dp, end = 12.dp)
                .onFocusChanged { if (it.hasFocus) bar = true }
                .graphicsLayer { alpha = shown; translationY = -(1f - shown) * 90.dp.toPx() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FloatingSurface(CircleShape) { BarButton(Icons.AutoMirrored.Rounded.ArrowBack, strings.text("Back"), onClick = onBack) }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Text(reader.displayTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (reader.displayAuthor.isNotBlank()) Text(reader.displayAuthor, style = MaterialTheme.typography.bodySmall, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (chapter != null) FloatingSurface(CircleShape) {
                Row {
                    if (player.available) Box(contentAlignment = Alignment.Center) {
                        BarButton(if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, strings.text(if (player.playing) "Pause reading aloud" else "Read aloud"), onClick = toggle)
                        PauseRing(player.waiting, palette.accent, Modifier.size(38.dp))
                    }
                    if (reader.contents.entries.size > 1) BarButton(Icons.AutoMirrored.Rounded.FormatListBulleted, strings.text("Contents"), Modifier.focusReturnsHere(menu == ReaderSheet.CONTENTS)) { menu = ReaderSheet.CONTENTS }
                    BarButton(Icons.Rounded.MoreVert, strings.text("Reading options"), Modifier.focusReturnsHere(menu == ReaderSheet.OPTIONS)) { menu = ReaderSheet.OPTIONS }
                }
            }
        }
        // Without the bar, the voice can still be stopped with one tap.
        AnimatedVisibility(
            !bar && (player.playing || lingers), Modifier.align(Alignment.TopEnd).padding(top = top + 8.dp, end = 12.dp),
            enter = if (reduceMotion) fadeIn() else fadeIn() + scaleIn(initialScale = 0.7f), exit = if (reduceMotion) fadeOut() else fadeOut() + scaleOut(targetScale = 0.7f),
        ) {
            val label = strings.text(if (player.playing) "Pause reading aloud" else "Read aloud")
            WithTooltip(label) {
                Surface(onClick = { if (player.playing) player.pause() else player.start(null) }, shape = CircleShape, color = palette.accent, contentColor = palette.onAccent, shadowElevation = 4.dp, modifier = Modifier.size(52.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, label)
                        PauseRing(player.waiting, palette.onAccent, Modifier.fillMaxSize().padding(4.dp))
                    }
                }
            }
        }

        reader.note?.let { NoteSheet(session, reader, it, bottom, Modifier.align(Alignment.BottomCenter)) }
        when (menu) {
            ReaderSheet.CONTENTS -> ContentsSheet(library, reader, wide) { menu = null }
            ReaderSheet.OPTIONS -> BlendingTheme(inPage = LocalPageLayers.current != null, still = reduceMotion) {
                ReaderMenu(session, library, reader, wide, onVoices = { menu = ReaderSheet.VOICES }, onPageColor = { menu = ReaderSheet.PAGE_COLOR; tryLook(settings.bookLook.copy(page = BookPage.CUSTOM)) }) { menu = null }
            }
            ReaderSheet.PAGE_COLOR -> PageColorSheet(session, wide) { menu = null }
            ReaderSheet.VOICES -> VoiceSheet(session, player, reader.chinese, wide) { menu = null }
            null -> Unit
        }
    }
}

/** From nearly solid at the top edge to nothing, without a visible end; a higher [curve] stays solid for longer. */
private fun softFade(color: Color, curve: Float): Brush = Brush.verticalGradient(
    *Array(13) { i -> val x = i / 12f; val left = 1f - x.pow(curve); x to color.copy(alpha = 0.96f * left * left) },
)

internal enum class ReaderSheet { CONTENTS, OPTIONS, VOICES, PAGE_COLOR }

/** Pressing play (MED-101): from the paused place or the tapped word if it can still be seen, else from the first line on screen. */
private fun BookReader.startReading() {
    val at = player.current
    val seen = view?.isVisible(at?.key, player.position.toInt()) == true
    if (player.hasPlace && seen) { player.start(null); return }
    val first = view?.firstVisible()
    val (sentence, offset) = first?.let { firstSentenceFrom(it.first, it.second) } ?: sentences().firstOrNull()?.let { it to it.start } ?: return
    player.start(sentence, offset)
}

/** What the reader can ask of the page on screen. */
internal class PageView(private val placed: Map<TextKey, PlacedText>, private val list: LazyListState) {
    var root: LayoutCoordinates? = null
    /** The first pixel, from the top of the page, that is not under the controls or the clock. */
    var top = 0f

    private fun yOf(p: PlacedText): Float? {
        val c = p.coordinates?.takeIf { it.isAttached } ?: return null
        val r = root?.takeIf { it.isAttached } ?: return null
        return c.positionInRoot().y - r.positionInRoot().y
    }

    val height: Float get() = root?.takeIf { it.isAttached }?.size?.height?.toFloat() ?: 0f

    /** The first text with a line whose top can be seen, and the character that line starts with. */
    fun firstVisible(from: Float = top): Pair<TextKey, Int>? {
        var best: Triple<TextKey, Int, Unit>? = null
        for ((key, p) in placed) {
            val y = yOf(p) ?: continue
            val layout = p.layout ?: continue
            if (y + layout.size.height <= from || y >= height) continue
            if (best != null && (key.block > best.first.block || (key.block == best.first.block && key.text > best.first.text))) continue
            // Half a line of tolerance: a line cut by a hair still counts.
            val line = (0 until layout.lineCount).firstOrNull { y + layout.getLineTop(it) >= from - (layout.getLineBottom(it) - layout.getLineTop(it)) * 0.4f } ?: continue
            best = Triple(key, layout.getLineStart(line), Unit)
        }
        return best?.let { it.first to it.second }
    }

    /** Top and bottom of the line of character [offset], from the top of the page; null when that text is not composed. */
    fun line(key: TextKey?, offset: Int): ClosedFloatingPointRange<Float>? {
        val p = placed[key ?: return null] ?: return null
        val y = yOf(p) ?: return null
        val layout = p.layout ?: return null
        val line = layout.getLineForOffset(offset.coerceIn(0, layout.layoutInput.text.length))
        return (y + layout.getLineTop(line))..(y + layout.getLineBottom(line))
    }

    fun isVisible(key: TextKey?, offset: Int): Boolean = line(key, offset)?.let { it.endInclusive > top && it.start < height } == true
}

@Composable
private fun ChapterPage(
    session: AppSession, reader: BookReader, chapter: ShownChapter,
    contentTop: androidx.compose.ui.unit.Dp, visibleTop: androidx.compose.ui.unit.Dp, side: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp,
    size: Float, barShown: () -> Boolean, onBar: (Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val list = remember { LazyListState(chapter.start.block) }
    val placed = remember { HashMap<TextKey, PlacedText>() }
    val view = remember { PageView(placed, list) }
    val reduceMotion = LocalReduceMotion.current
    val contentTopPx = with(density) { contentTop.toPx() }
    val barTop = barShown()
    view.top = if (barTop) contentTopPx else with(density) { visibleTop.toPx() }
    DisposableEffect(view) {
        reader.view = view
        onDispose { if (reader.view === view) reader.view = null }
    }
    val look = remember(size) { BlockLook(session, reader, size, placed) }
    var settled by remember { mutableStateOf(false) }

    /** Brings the line of [offset] to [target] pixels from the top; true when it is there. */
    suspend fun bring(key: TextKey, offset: Int, target: Float, animate: Boolean): Boolean {
        if (view.line(key, offset) == null) {
            list.scrollToItem(key.block)
            for (i in 0 until 10) { if (view.line(key, offset) != null) break; withFrameNanos { } }
        }
        val line = view.line(key, offset) ?: return false
        val by = line.start - target
        if (kotlin.math.abs(by) < 1f) return true
        if (animate && !reduceMotion) list.animateScrollBy(by) else list.scrollBy(by)
        return true
    }

    // Back to the character the book was left at, also when the letters change their size.
    LaunchedEffect(size) {
        val place = reader.place.takeIf { it.chapter == chapter.index } ?: chapter.start
        settled = false
        if (place.block > 0 || place.offset > 0) {
            withFrameNanos { }
            withFrameNanos { }
            if (!bring(TextKey(place.block, 0), place.offset, contentTopPx, animate = false)) list.scrollToItem(place.block)
        }
        settled = true
    }
    // The place is the line at the top of the text, whether the controls are over it or not.
    LaunchedEffect(settled, list) {
        if (!settled) return@LaunchedEffect
        snapshotFlow { Triple(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset, list.canScrollForward) }.distinctUntilChanged().collectLatest {
            delay(250)
            if (!reader.onScreen) return@collectLatest
            val first = view.firstVisible(contentTopPx) ?: return@collectLatest
            val offset = if (first.first.text == 0) first.second else 0
            reader.savePlace(BookPlace(chapter.index, first.first.block, offset), atEnd = !list.canScrollForward)
        }
    }

    // ---- the page follows the voice until the reader scrolls away from it ----
    val player = reader.player
    var following by remember { mutableStateOf(true) }
    LaunchedEffect(player.playing) { if (player.playing) following = true }
    LaunchedEffect(player.playing, following, settled) {
        if (!player.playing || !following || !settled) return@LaunchedEffect
        snapshotFlow { player.current?.key to player.position.toInt() }.distinctUntilChanged().collect { (key, at) ->
            if (key == null) return@collect
            val line = view.line(key, at)
            val height = view.height
            try {
                if (line == null || line.start < view.top || line.endInclusive > height * 0.78f) bring(key, at, maxOf(view.top, height * 0.24f), animate = true)
            } catch (e: CancellationException) {
                // A finger stopped the movement: the page still follows the next word.
                currentCoroutineContext().ensureActive()
            }
        }
    }
    // The voice moves the page: the card of a hovered word goes with the word, and the next one waits for the mouse (TXT-137).
    val hover = LocalWordHover.current
    DisposableEffect(hover, player.playing) {
        hover?.pageMoves = player.playing
        onDispose { hover?.pageMoves = false }
    }
    LaunchedEffect(hover, player.playing) {
        if (hover == null || !player.playing) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.drop(1).collect { hover.clear() }
    }
    // Back from the background, the page goes to where the voice is or stopped.
    LaunchedEffect(settled) {
        if (!settled) return@LaunchedEffect
        snapshotFlow { reader.onScreen }.collect { on ->
            if (!on || !reader.heardAway) return@collect
            reader.heardAway = false
            val key = player.current?.key ?: return@collect
            if (player.playing) following = true
            else bring(key, player.position.toInt(), maxOf(view.top, view.height * 0.24f), animate = false)
        }
    }

    val connection = remember {
        object : NestedScrollConnection {
            private var run = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = consumed.y
                if (source == NestedScrollSource.UserInput) {
                    if (dy != 0f) {
                        val current = player.current
                        following = player.playing && current != null && view.isVisible(current.key, player.position.toInt())
                    }
                } else if (dy == 0f) return Offset.Zero
                run = if (dy * run < 0f) dy else run + dy
                val step = with(density) { 24.dp.toPx() }
                if (run < -step) onBar(false) else if (run > step) onBar(true)
                if (!list.canScrollBackward) onBar(true)
                return Offset.Zero
            }
        }
    }
    val next = reader.titles.getOrNull(chapter.index + 1)
    ProbeScroll("book", list)
    LazyColumn(
        Modifier.fillMaxSize().onPlaced { view.root = it }.nestedScroll(connection), state = list,
        contentPadding = PaddingValues(start = side, end = side, top = contentTop, bottom = bottom),
    ) {
        itemsIndexed(chapter.blocks, key = { i, _ -> i }) { i, block ->
            BookBlock(look, i, block)
        }
        item("next") {
            Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val section = Sections.numberOf(chapter.title) != null
                // KNOW-010: the end of a chapter counts its words. Turning the page without it counts nothing.
                if (session.desk.keepsLearning && reader.chinese) FinishButton(session, reader, chapter, section)
                if (next != null) Button(
                    onClick = { player.pause(); reader.open(BookPlace(chapter.index + 1)); onBar(true) }, Modifier.widthIn(max = 420.dp).heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accentSoft, contentColor = palette.accent),
                ) {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(strings.text(if (section) "Next section" else "Next chapter"), style = MaterialTheme.typography.labelMedium)
                        if (next.isNotBlank()) Text(chapterName(strings, next, chapter.index + 1), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(start = 12.dp))
                } else Text(strings.text("The end"), color = palette.muted, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    ScrollMark(chapter, list, size, contentTop, bottom, quiet = { player.playing && following })
}

@Composable
private fun FinishButton(session: AppSession, reader: BookReader, chapter: ShownChapter, section: Boolean) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val read = session.desk.reading.readOf(reader, chapter.index)
    val done = strings.text(if (section) "Section completed" else "Chapter completed")
    // Read on another day: that it is done, and the way to count it once more.
    if (read == ReadingDesk.Read.BEFORE) Row(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Icon(Icons.Rounded.Check, null, tint = palette.accent)
        Text(done, style = MaterialTheme.typography.titleMedium, color = palette.fg)
    }
    // Done today it is a state and no longer a call to act; a tap shows the words again.
    val quiet = read == ReadingDesk.Read.TODAY
    Button(
        onClick = { reader.player.pause(); session.desk.reading.finish(reader, chapter.index) }, Modifier.padding(bottom = 16.dp).widthIn(max = 420.dp).heightIn(min = 56.dp),
        enabled = !session.desk.reading.busy,
        colors = ButtonDefaults.buttonColors(containerColor = if (quiet) Color.Transparent else palette.accent, contentColor = if (quiet) palette.accent else palette.onAccent),
        border = if (quiet) BorderStroke(1.dp, palette.accent) else null,
    ) {
        Icon(if (read == ReadingDesk.Read.BEFORE) Icons.Rounded.Replay else Icons.Rounded.Check, null, Modifier.padding(end = 10.dp))
        Text(if (quiet) done else strings.text(if (read == ReadingDesk.Read.BEFORE) "Mark as reread" else if (section) "Mark section as complete" else "Mark chapter as complete"), style = MaterialTheme.typography.titleMedium)
    }
}

/** Fills while the voice waits between two sentences, so that a long pause does not look like the end (MED-109). */
@Composable
internal fun PauseRing(waiting: Waiting?, color: Color, modifier: Modifier) {
    if (waiting == null || waiting.ms < 1_000) return
    key(waiting) {
        val part = remember { Animatable(0f) }
        LaunchedEffect(Unit) { part.animateTo(1f, tween(waiting.ms, easing = LinearEasing)) }
        Canvas(modifier.clearAndSetSemantics { }) {
            val stroke = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(color.copy(alpha = 0.25f), style = stroke)
            drawArc(color, -90f, 360f * part.value, useCenter = false, style = stroke)
        }
    }
}

@Composable
internal fun FloatingSurface(shape: androidx.compose.ui.graphics.Shape, content: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(shape = shape, color = palette.panel, contentColor = palette.fg, border = BorderStroke(1.dp, palette.border), shadowElevation = 3.dp, content = content)
}

@Composable
private fun BarButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    WithTooltip(label) { IconButton(onClick, modifier.size(50.dp)) { Icon(icon, label) } }
}

/** A note of the book over the page; its words can be tapped like those of the page (TXT-133). */
@Composable
private fun NoteSheet(session: AppSession, reader: BookReader, blocks: List<Block>, bottom: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    Surface(
        modifier.widthIn(max = 640.dp).fillMaxWidth(), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), palette.panel, palette.fg,
        border = BorderStroke(1.dp, palette.border), shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(top = 8.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(strings.text("Note"), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                WithTooltip(strings.text("Close")) { IconButton(onClick = { session.closeWordSheetOf(reader); reader.note = null }) { Icon(Icons.Rounded.Close, strings.text("Close")) } }
            }
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp + bottom), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (block in blocks) for (text in block.texts) if (!text.isBlank) NoteText(session, reader, text)
            }
        }
    }
}
