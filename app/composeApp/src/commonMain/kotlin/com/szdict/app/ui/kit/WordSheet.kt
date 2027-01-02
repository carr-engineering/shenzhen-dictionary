package com.szdict.app.ui.kit

import com.szdict.app.feature.pronunciation.PracticeBarHeight
import com.szdict.app.feature.pronunciation.SheetHandle
import com.szdict.app.feature.pronunciation.PracticeSheet
import com.szdict.app.feature.pronunciation.PracticeSheetBar
import com.szdict.app.benchmark.ProbeReady
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.WordSheetRequest
import com.szdict.app.SheetTerm
import com.szdict.app.TermSheet
import com.szdict.app.lookupTerm
import com.szdict.core.api.SpanKind
import com.szdict.core.api.TermLookup
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.szdict.app.wordSheetPeekHeight
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.SpanCandidates
import kotlinx.coroutines.delay
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch

/**
 * Non-modal word choices (TXT-040…TXT-047, GLB-057). Compact windows use a draggable sheet,
 * and expanded windows use a floating dialog. Previous rows stay dimmed while a lookup runs.
 *
 * [onVisibleHeight] reports the currently visible height so the screen behind pads by exactly it (TXT-044).
 */
@Composable
fun WordSheet(
    session: AppSession,
    request: WordSheetRequest,
    maxHeight: Dp,
    onVisibleHeight: (Dp) -> Unit,
    modifier: Modifier = Modifier,
    floatingTitle: Modifier? = null,
    initialChoices: SpanCandidates? = null,
) {
    val asDialog = floatingTitle != null
    val palette = LocalDictionaryPalette.current
    val strings = appStrings()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val maxPx = with(density) { maxHeight.toPx() }.coerceAtLeast(0f)
    // A practised sentence opens high enough for its result to show.
    val peekPx = with(density) { wordSheetPeekHeight(maxHeight).toPx() }.let { if (request.practice != null) maxOf(it, minOf(maxPx, with(density) { 742.dp.toPx() })) else it }
    val height = remember { Animatable(0f) }
    val reduceMotion = LocalReduceMotion.current
    val lowWindow = maxHeight < 480.dp
    if (!asDialog) {
        // The available height changes on every frame of the bottom bar's exit. Clamp to it
        // without restarting the sheet's opening animation when the peek height is unchanged.
        SideEffect { height.updateBounds(lowerBound = 0f, upperBound = maxPx) }
        LaunchedEffect(peekPx) { if (height.value < peekPx) height.moveTo(peekPx, reduceMotion) }
        LaunchedEffect(height.value) { onVisibleHeight(with(density) { height.value.toDp() }) }
    }

    var shown by remember { mutableStateOf(initialChoices) }
    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var showBar by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val script = session.settings.value.script(request.mode)
    // A new passage whose text around the selected character is unchanged (a Voice transcript
    // growing elsewhere) needs no new lookup: the choices stay exactly as they are (VOICE-041).
    val lookup = remember(request.passage, request.offset, request.mode, script) {
        WordLookupKey.of(request.passage, request.offset, request.mode, script)
    }
    var resolvedLookup by remember { mutableStateOf(lookup.takeIf { initialChoices != null }) }
    ProbeReady("wordsheet", shown != null && resolvedLookup == lookup)
    // ENT-155: the term sheet runs the ordinary Chinese lookup on the term's text.
    val sheetTerm = request.term?.term
    var termShown by remember(request.mode, script) { mutableStateOf<Pair<SheetTerm, TermLookup>?>(null) }
    LaunchedEffect(sheetTerm, request.mode, script) {
        if (sheetTerm == null) return@LaunchedEffect
        if (termShown?.first == sheetTerm) return@LaunchedEffect
        loading = true
        error = null
        try {
            termShown = sheetTerm to session.dictionary(request.mode).lookupTerm(sheetTerm, script)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = strings.text("Unable to load word choices") + (e.message?.let { ": $it" } ?: "")
        } finally {
            loading = false
        }
    }
    LaunchedEffect(lookup, request.fixedCards, sheetTerm) {
        if (request.fixedCards != null || sheetTerm != null) {
            loading = false
            refreshing = false
            showBar = false
            error = null
            return@LaunchedEffect
        }
        if (resolvedLookup == lookup) return@LaunchedEffect
        // The same character with new text near it: refresh in place, without dimming the list.
        val inPlace = shown != null && error == null && resolvedLookup?.sameCharacterAs(lookup) == true
        loading = !inPlace
        refreshing = inPlace
        error = null
        val barJob = if (inPlace) null else launch { delay(150); showBar = true }  // GLB-033
        try {
            val result = session.dictionary(request.mode).spansAt(request.passage, request.offset, script)
            shown = result
            resolvedLookup = lookup
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = strings.text("Unable to load word choices") + (e.message?.let { ": $it" } ?: "")
        } finally {
            barJob?.cancel()
            loading = false
            refreshing = false
            if (showBar) { delay(300); showBar = false }
        }
    }

    fun dragBy(delta: Float) {
        scope.launch { height.snapTo((height.value - delta).coerceIn(0f, maxPx)) }
    }
    fun settle(velocity: Float) {
        val v = height.value
        val target = when {
            velocity > 900f -> if (v > peekPx * 1.2f) peekPx else 0f
            velocity < -900f -> maxPx
            v < peekPx * 0.55f -> 0f
            v < (peekPx + maxPx) / 2f -> peekPx
            else -> maxPx
        }
        scope.launch {
            height.moveTo(target, reduceMotion)
            if (target == 0f && session.wordSheet?.owner == request.owner) session.closeWordSheet()
        }
    }
    val dragState = rememberDraggableState { delta -> dragBy(delta) }
    // The row list drags the sheet too: scrolling up grows it to full height before the rows move,
    // and a pull down that starts with the rows at their top shrinks it (TXT-040, TXT-045).
    val listConnection = remember(maxPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || height.value >= maxPx) return Offset.Zero
                val used = available.y.coerceAtLeast(height.value - maxPx)
                dragBy(used)
                return Offset(0f, used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                dragBy(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (height.value >= maxPx || height.value == peekPx) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }
    val heightModifier = if (asDialog) Modifier.heightIn(max = maxHeight)
    else Modifier.height(with(density) { height.value.toDp() })
    val dragModifier = if (asDialog) Modifier else Modifier.draggable(
        state = dragState,
        orientation = Orientation.Vertical,
        onDragStopped = { velocity -> settle(velocity) },
    )
    val wordChoices = strings.text("Word choices")
    // VOICE-121: the picture of a practised text reaches the upper edge, and the handle lies on it.
    val edge = request.practice != null && !asDialog
    Surface(
        modifier = modifier.widthIn(max = 720.dp).fillMaxWidth().then(heightModifier)
            .semantics { paneTitle = wordChoices },
        color = palette.panel,
        shape = if (asDialog) RoundedCornerShape(16.dp) else RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        border = BorderStroke(1.dp, palette.border),
        shadowElevation = 6.dp,
    ) {
        UnderTranslucentHeader(dragModifier, fill = !asDialog) { headerHeight ->
            if (edge) Box(Modifier.fillMaxWidth()) {
                SheetHandle(strings.text("Close")) { session.closeWordSheet() }
                request.previous?.let { below ->
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 4.dp)) {
                        WithTooltip(strings.text("Back")) { IconButton(onClick = { session.openWordSheet(below) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, strings.text("Back")) } }
                    }
                }
            } else Column(
                // The rows beneath show through but are not touched through it.
                Modifier.fillMaxWidth().background(palette.panel.copy(alpha = CHIP_BAR_ALPHA)).pointerInput(Unit) {},
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!asDialog) {
                    Box(Modifier.padding(top = 8.dp).size(32.dp, 4.dp).background(palette.border, RoundedCornerShape(2.dp)))
                }
                val term = request.term
                val title = when {
                    request.practice != null -> strings.text(if (request.practice.pinyin.isEmpty()) "Say this sentence" else "Say this word")
                    term != null -> strings.text("Words at 「{0}」", term.term?.text.orEmpty())
                    else -> request.fixedTitle ?: shown?.let { wordChoicesTitle(strings, it) }.orEmpty()
                }
                // A leading back button brings its own 12 dp inset: the arrow then lines up with the close button.
                val startPad = if (request.previous != null && !asDialog) 4.dp else 16.dp
                Row(Modifier.fillMaxWidth().padding(start = startPad, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).then(floatingTitle ?: Modifier),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (asDialog) Icon(Icons.Rounded.DragIndicator, contentDescription = null, tint = palette.muted, modifier = Modifier.size(18.dp))
                        request.previous?.let { below ->
                            WithTooltip(strings.text("Back")) {
                                IconButton(onClick = { session.openWordSheet(below) }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, strings.text("Back"))
                                }
                            }
                        }
                        Text(title, style = MaterialTheme.typography.titleMedium, color = palette.fg)
                    }
                    if (term != null) {
                        // ENT-155: the arrows step through the Chinese terms of the English headword or the definition.
                        val count = term.terms.size
                        val prevLabel = strings.text("Previous term")
                        val nextLabel = strings.text("Next term")
                        WithTooltip(prevLabel) {
                            IconButton(onClick = { session.openWordSheet(request.copy(term = term.copy(index = term.index - 1))) }, enabled = term.index > 0) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, prevLabel)
                            }
                        }
                        WithTooltip(nextLabel) {
                            IconButton(onClick = { session.openWordSheet(request.copy(term = term.copy(index = term.index + 1))) }, enabled = term.index < count - 1) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, nextLabel)
                            }
                        }
                    } else if (request.fixedCards == null && request.practice == null) {
                        // From the current passage, so stepping reaches text added after the lookup.
                        val prev = request.passage.previousCovered(request.offset)
                        val next = request.passage.nextCovered(request.offset)
                        WithTooltip(strings.text("Previous character")) {
                            IconButton(onClick = { prev?.let(session::moveWordSheet) }, enabled = prev != null) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, strings.text("Previous character"))
                            }
                        }
                        WithTooltip(strings.text("Next character")) {
                            IconButton(onClick = { next?.let(session::moveWordSheet) }, enabled = next != null) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, strings.text("Next character"))
                            }
                        }
                    }
                    WithTooltip(strings.text("Close word options")) {
                        IconButton(onClick = { session.closeWordSheet() }) { Icon(Icons.Filled.Close, strings.text("Close word options")) }
                    }
                }
                if (showBar) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.border)
                else Spacer(Modifier.height(4.dp))
                request.headerExtra?.invoke()
            }
            val termLookup = termShown?.takeIf { it.first == sheetTerm }?.second
            val englishCards = if (request.term == null && request.fixedCards == null) shown?.english.orEmpty() else emptyList()
            val cards = when {
                request.term != null -> termLookup?.exact
                else -> request.fixedCards ?: shown?.candidates?.map { it.card }?.takeIf { shown?.kind != SpanKind.ENGLISH }
            }
            val playing by session.playing.collectAsStateCompat()
            val englishActions = EnglishCardActions(
                onOpen = { session.openWordSheetEnglish(request, it.headword) },
                onTerm = { card, part ->
                    session.openWordSheet(
                        WordSheetRequest(
                            owner = request.owner, passage = request.passage, offset = request.offset, mode = request.mode,
                            nested = request.nested, term = TermSheet(card, part.index), previous = request, restoreOnBack = true,
                        ),
                    )
                },
                onWord = { session.openWordSheetEnglish(request, it) },
                audio = { card -> englishAudio(session, card.headword, playing) },
                readings = TermReadings(session, request.mode),
            )
            val sentence = remember(request.passage, request.offset, request.sentence) { request.sentence?.invoke(request.offset) }
            val scrollModifier = if (asDialog) Modifier else Modifier.nestedScroll(listConnection).scrollsApartFromSheet()
            Box(if (asDialog) Modifier else Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxWidth().then(if (asDialog) Modifier else Modifier.fillMaxHeight()).then(scrollModifier).alpha(if (loading && request.fixedCards == null) 0.55f else 1f),
                contentPadding = if (edge) PaddingValues(0.dp) else if (request.practice != null) PaddingValues(top = headerHeight.calculateTopPadding()) else headerHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                request.practice?.let { practice -> item(key = "practice") { 
                    val room = if (edge) minOf(maxHeight, 742.dp) - WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() - PracticeBarHeight else Dp.Infinity
                    PracticeSheet(session, practice, low = lowWindow, top = if (edge) 22.dp else 12.dp, room = room)
                } }
                error?.let { message -> item { Text(message, color = palette.muted, modifier = Modifier.padding(12.dp)) } }
                if (request.term != null) {
                    if (termLookup != null && termLookup.exact.isEmpty() && termLookup.groups.all { it.cards.isEmpty() } && error == null) {
                        item { Text(strings.text("No entry for 「{0}」", termLookup.term), color = palette.muted, modifier = Modifier.padding(12.dp)) }
                    }
                } else if (request.practice == null && englishCards.isEmpty() && cards != null && cards.isEmpty() && !loading && error == null) {
                    item { Text(strings.text("No dictionary entry"), color = palette.muted, modifier = Modifier.padding(12.dp)) }
                }
                items(englishCards, key = { "en:" + it.id }) { card ->
                    EnglishCardView(card, englishActions, compact = true)
                }
                items(cards.orEmpty()) { card ->
                    EntryCardView(
                        card = card,
                        onClick = {
                            // Only rows of what the sheet shows now, never of the lookup being replaced.
                            val current = when {
                                request.fixedCards != null -> true
                                sheetTerm != null -> !loading && termShown?.first == sheetTerm
                                else -> !loading && (refreshing || resolvedLookup == lookup)
                            }
                            if (current) session.openWordSheetEntry(request, card.id)
                        },
                        compact = true,
                        maxDefinitionLines = Int.MAX_VALUE,
                        audio = CardAudio(playing == card.id) { session.play(card.id, card.audio, request.mode) },
                    )
                }
                termLookup?.groups?.forEach { group ->
                    item(key = "tg:" + group.character) {
                        Text(
                            strings.text("Words at 「{0}」", group.character),
                            style = MaterialTheme.typography.labelLarge, color = palette.muted,
                            modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
                        )
                    }
                    items(group.cards, key = { "tg:" + group.character + ":" + it.id }) { card ->
                        EntryCardView(
                            card = card,
                            onClick = { session.openWordSheetEntry(request, card.id) },
                            compact = true,
                            maxDefinitionLines = 3,
                            audio = CardAudio(playing == card.id) { session.play(card.id, card.audio, request.mode) },
                        )
                    }
                }
                // TXT-136: after the last card, and not before the cards are there.
                if (sentence != null && (cards != null || englishCards.isNotEmpty() || error != null)) {
                    item(key = "sentence") { SentenceRow(session, sentence, request.mode) }
                }
                // TXT-046: the bottom safe inset is a trailing item, not sheet padding.
                item {
                    val bottomInset = if (asDialog) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    Spacer(Modifier.height(bottomInset + if (request.practice != null) PracticeBarHeight else 12.dp))
                }
            }
            // In reach while the sentence above it scrolls.
            request.practice?.let { practice ->
                val bottomInset = if (asDialog) 0.dp else WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                PracticeSheetBar(
                    session, practice,
                    Modifier.align(Alignment.BottomCenter).background(palette.panel.copy(alpha = CHIP_BAR_ALPHA)).pointerInput(Unit) {}
                        .padding(bottom = bottomInset),
                )
            }
            }
        }
    }
}

/**
 * A header over a list that scrolls beneath it (GLB-074): [content] holds the two, in this order, and the list takes the
 * padding it is given, whose top is the header's height. The header is measured first, so the list is right from its
 * first frame. With [fill] the list has all the height there is, else both are as high as the list needs.
 */
@Composable
private fun UnderTranslucentHeader(modifier: Modifier, fill: Boolean, content: @Composable (PaddingValues) -> Unit) {
    val height = remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val padding = remember(density) {
        object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 12.dp
            override fun calculateRightPadding(layoutDirection: LayoutDirection) = 12.dp
            override fun calculateTopPadding() = with(density) { height.intValue.toDp() }
            override fun calculateBottomPadding() = 0.dp
        }
    }
    Layout({ content(padding) }, modifier.clipToBounds()) { measurables, constraints ->
        val header = measurables[0].measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        height.intValue = header.height
        val list = measurables[1].measure(if (fill) constraints.copy(minHeight = constraints.maxHeight) else constraints.copy(minHeight = 0))
        layout(constraints.constrainWidth(maxOf(header.width, list.width)), constraints.constrainHeight(maxOf(header.height, list.height))) {
            list.place(0, 0)
            header.place(0, 0, zIndex = 1f)
        }
    }
}
