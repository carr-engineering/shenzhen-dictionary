package com.szdict.app.feature.voice

import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.szdict.app.ui.kit.AlternativeChips
import com.szdict.app.ui.kit.orFade
import com.szdict.app.ui.kit.WithTooltip
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.Destination
import com.szdict.app.feature.conversion.ScriptConversionButton
import com.szdict.app.i18n.appStrings
import com.szdict.app.integration.IncomingIntents
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.PassageText
import com.szdict.app.ui.kit.ChipBarVerticalPadding
import com.szdict.app.ui.kit.PronunciationToggle
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.TranslucentChipBar
import com.szdict.app.ui.kit.CopyActionButton
import com.szdict.app.ui.kit.OutlinedActionButton
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.core.api.AnalysedPassage
import com.szdict.core.api.Route
import com.szdict.core.api.SegmentationMode
import com.szdict.core.api.VoiceLanguage
import kotlinx.coroutines.launch

/** The Subtitles destination (VOICE-001, VOICE-002). The signature is the contract with the app shell. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VoiceScreen(session: AppSession, modifier: Modifier = Modifier, active: Boolean = true) {
    val holder = remember(session) { VoiceStateHolder.of(session) }
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()

    // The destination can remain composed during its exit animation or be recreated on a mode change.
    LaunchedEffect(holder, active, session.settingsLoaded) {
        if (active && session.settingsLoaded) holder.enter()
        else if (!active && session.destination != Destination.VOICE) holder.leave()
    }
    DisposableEffect(holder) {
        onDispose { if (session.destination != Destination.VOICE) holder.leave() }
    }
    // The launcher shortcut and the /voice link only select the destination (SET-050, GLB-110).
    val pendingRoute by IncomingIntents.pendingRoute.collectAsState()
    LaunchedEffect(pendingRoute) { IncomingIntents.consumeRouteIf { it == Route.Voice } }

    TranscriptPane(session, holder, modifier)
}

/** The transcript with its controls. */
@Composable
private fun TranscriptPane(session: AppSession, holder: VoiceStateHolder, modifier: Modifier) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val settings by session.settings.collectAsState()
    val listState = rememberLazyListState()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    // Pad the transcript around the toolbar, language selector and floating status.
    var barHeightPx by remember { mutableIntStateOf(0) }
    var bottomStackPx by remember { mutableIntStateOf(0) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // Below 600 dp the app's bottom bar sits under this screen and owns the navigation inset.
        val bottomInset = if (LocalWindowInfo.current.containerDpSize.width < 600.dp) 0.dp else navInset
        // The controls stay reachable above the word sheet at its peek height (TXT-044).
        val sheetInset = LocalSheetInset.current.coerceAtMost(maxHeight * 0.5f)
        val barHeight = with(density) { barHeightPx.toDp() }.coerceAtLeast(topInset)
        val topPad = barHeight + 8.dp
        val bottomPad = maxOf(with(density) { bottomStackPx.toDp() }, maxOf(bottomInset, sheetInset) + 12.dp)
        Box(Modifier.widthIn(max = 900.dp).fillMaxSize().align(Alignment.TopCenter)) {
            val pack = holder.packState
            val permission = holder.permissionStatus
            val panelPad = Modifier.padding(top = barHeight, bottom = bottomPad)
            when {
                !holder.available -> Box(panelPad) { CenteredPanel { PanelText(strings.text(VoiceError.MODEL_UNAVAILABLE.label)) } }
                holder.isEmpty && pack != VoicePackState.Present && pack != VoicePackState.Checking -> Box(panelPad) { ModelDownloadPanel(pack, onRequest = holder::requestModel) }
                permission == MicPermissionStatus.DENIED || permission == MicPermissionStatus.DENIED_PERMANENTLY ->
                    Box(panelPad) {
                        PermissionPanel(
                            permanent = permission == MicPermissionStatus.DENIED_PERMANENTLY,
                            onTryAgain = holder::startListening,
                            onOpenSettings = holder::openPermissionSettings,
                        )
                    }
                else -> {
                    Transcript(holder, session, listState, topPad, bottomPad)
                    AnimatedVisibility(holder.isEmpty && holder.activity == null, panelPad, enter = fadeIn(tween(250, delayMillis = 200)), exit = fadeOut(tween(120))) {
                        CenteredPanel {
                            PanelText(strings.text(if (holder.hasLanguageSelector) "Tap the microphone to start transcribing." else "Tap the microphone and speak Mandarin or English."))
                        }
                    }
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { bottomStackPx = it.height }
                    .padding(bottom = maxOf(bottomInset, sheetInset) + 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val status = holder.status
                if (status != null) {
                    Text(
                        text = strings.text(status),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (!holder.isEmpty && pack != VoicePackState.Present && pack != VoicePackState.Checking) {
                    ModelDownloadPanel(pack, onRequest = holder::requestModel, inline = true)
                }
            }
        }
        // The translucent control bar spans the pane; the transcript scrolls beneath it.
        TranslucentChipBar(
            scrolledUnder = listState.canScrollBackward,
            modifier = Modifier.align(Alignment.TopCenter),
            onBarHeight = { barHeightPx = it },
            color = palette.bg,
        ) {
            Column(
                Modifier.widthIn(max = 900.dp).fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = topInset + ChipBarVerticalPadding, bottom = ChipBarVerticalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    VoiceRecordButton(holder)
                    VoiceControls(session, holder, Modifier.weight(1f).padding(top = 4.dp))
                }
                if (holder.hasLanguageSelector) {
                    val languages = VoiceLanguage.entries
                    val selectorLabel = strings.text("Spoken language")
                    SegmentedPillRow(
                        options = languages.map { strings.text(it.label) },
                        selectedIndex = settings.voiceLanguage.ordinal,
                        onSelect = { holder.selectLanguage(languages[it]) },
                        equalWidth = true,
                        minHeight = 44.dp,
                        modifier = Modifier.widthIn(max = 344.dp).fillMaxWidth().semantics {
                            contentDescription = selectorLabel
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceControls(session: AppSession, holder: VoiceStateHolder, modifier: Modifier = Modifier) {
    val strings = appStrings()
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        PronunciationToggle(session)
        CopyActionButton(strings.text("Copy"), enabled = !holder.isEmpty, onCopy = holder::copy)
        OutlinedActionButton(strings.text("Clear"), enabled = !holder.isEmpty, onClick = holder::clear) {
            Icon(Icons.Rounded.Clear, contentDescription = null, modifier = Modifier.size(21.dp))
        }
        ScriptConversionButton(
            selection = holder.selection,
            enabled = !holder.isEmpty,
            onMainAction = holder::toggleConversion,
            onConvert = holder::convert,
            compact = true,
        )
    }
}

/** The transcript (VOICE-030, VOICE-040): one line per utterance, virtualised, the live one last. */
@Composable
private fun Transcript(holder: VoiceStateHolder, session: AppSession, listState: LazyListState, topPad: Dp, bottomPad: Dp) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val scope = rememberCoroutineScope()
    val live = holder.live
    val lines = if (live == null) holder.utterances else holder.utterances + live
    val sheetOpen = session.wordSheet != null

    // VOICE-043: follow the live line. Only the user's own scrolling (never ours) changes this: a
    // scroll toward the start stops following; a scroll toward the end, or one that comes to rest,
    // within FollowSlop of the end resumes it. Opening the word sheet pauses following until the
    // user scrolls back to the end, taps `Jump to latest` or starts listening again.
    var follow by remember { mutableStateOf(true) }
    var sheetPaused by remember { mutableStateOf(false) }
    var userScrolled by remember { mutableStateOf(false) }
    val slopPx = with(LocalDensity.current) { FollowSlop.toPx() }
    fun nearEnd(): Boolean {
        if (!listState.canScrollForward) return true
        val info = listState.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return false
        if (last.index < info.totalItemsCount - 1) return false
        return last.offset + last.size - (info.viewportEndOffset - info.afterContentPadding) <= slopPx
    }
    fun resume() {
        follow = true
        sheetPaused = false
    }
    val userScroll = remember(listState, slopPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                userScrolled = true
                if (consumed.y > 0f) follow = false
                else if ((consumed.y < 0f || available.y < 0f) && nearEnd()) resume()
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) return@collect
            // Live text keeps arriving during a drag, so the end may have moved just past the finger.
            if (userScrolled && nearEnd()) resume()
            userScrolled = false
        }
    }
    LaunchedEffect(sheetOpen) { sheetPaused = sheetOpen }
    suspend fun scrollToEnd() {
        val last = listState.layoutInfo.totalItemsCount - 1
        if (last >= 0) listState.scrollToItem(last, Int.MAX_VALUE / 4)
    }
    // Starting to listen always brings the end back into view.
    val active = holder.activity != null
    LaunchedEffect(active) {
        if (active) {
            resume()
            scrollToEnd()
        }
    }
    // The bottom clearance changes as the start button hides and returns and as the word sheet
    // opens: keep the end in view.
    LaunchedEffect(bottomPad) { if (follow) scrollToEnd() }
    val following = follow && !sheetPaused
    // Nothing moves under a finger: the word it is on is the word it opens (VOICE-036).
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(lines.size, live?.display, active, following, touched) {
        if (active && follow && !sheetPaused && !touched) scrollToEnd()
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(userScroll).pointerInput(Unit) {
                awaitPointerEventScope { while (true) touched = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed } }
            },
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topPad, bottom = bottomPad),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(lines, key = { it.id }) { utterance ->
                // Before its first analysis a line is shown as plain, unmatched text (GLB-030).
                val passage = utterance.passage
                    ?: remember(utterance.display) { AnalysedPassage.empty(utterance.display, session.mode, SegmentationMode.HANZI, -1) }
                PassageText(
                    passage = passage,
                    selectedOffset = holder.selectedOffset(utterance),
                    onTap = { offset -> holder.onTap(utterance.id, offset) },
                    modifier = Modifier.fillMaxWidth(),
                    doubtful = holder.doubtful(utterance),
                )
            }
            // VOICE-043: under what was said last, from the tap on the microphone until it is off.
            item("activity") { ActivityLine(holder.activity) }
        }
        AnimatedVisibility(
            visible = listState.canScrollForward && holder.listening && !following,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomPad),
        ) {
            Button(
                onClick = {
                    resume()
                    scope.launch { scrollToEnd() }
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.panel, contentColor = palette.accent),
                border = BorderStroke(1.dp, palette.border),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(strings.text("Jump to latest"))
            }
        }
    }
}

/** A beating dot and what the microphone is doing. Only the words change; when it is off, the line fades away where it stands. */
@Composable
private fun ActivityLine(activity: String?) {
    val palette = LocalDictionaryPalette.current
    var label by remember { mutableStateOf(activity.orEmpty()) }
    if (activity != null) label = activity
    AnimatedVisibility(
        activity != null,
        enter = fadeIn(tween(200)),
        exit = (fadeOut(tween(350)) + shrinkVertically(tween(250, delayMillis = 350))).orFade(),
    ) {
        val beat = if (LocalReduceMotion.current) null else rememberInfiniteTransition().animateFloat(1f, .25f, infiniteRepeatable(tween(700), RepeatMode.Reverse))
        Row(Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).graphicsLayer { alpha = beat?.value ?: 1f }.background(palette.accent, CircleShape))
            Crossfade(label, animationSpec = tween(180)) { Text(appStrings().text(it), style = MaterialTheme.typography.bodyMedium, color = palette.muted) }
        }
    }
}

/** "Could also be" for the selected word of the transcript, as in the camera's text (VOICE-044). */
@Composable
internal fun VoiceAlternatives(holder: VoiceStateHolder) {
    val spot = holder.spot
    LaunchedEffect(spot) { spot?.let { holder.loadAlternatives(it) } }
    AlternativeChips(spot, spot?.let(holder::alternatives).orEmpty(), holder::pickAlternative)
}

/** How close to the end a user's scroll must come for the transcript to follow the live line again (VOICE-043). */
private val FollowSlop = 48.dp

/** One stationary target. Only the visual circle and glyph animate, so nearby controls never move. */
@Composable
private fun VoiceRecordButton(holder: VoiceStateHolder) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val stop = holder.showStop
    val enabled = if (stop) holder.canStop else holder.canStart
    val label = strings.text(if (stop) "Stop listening" else "Start listening")
    WithTooltip(label) {
        Surface(
            onClick = holder::toggleListening,
            enabled = enabled,
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier.size(48.dp).semantics {
                contentDescription = label
                role = Role.Button
            },
        ) {
            val enter = (fadeIn(tween(150, delayMillis = 35)) + scaleIn(tween(180, delayMillis = 35), initialScale = 0.12f)).orFade()
            val exit = (fadeOut(tween(110)) + scaleOut(tween(150), targetScale = 0.12f)).orFade()
            AnimatedContent(
                targetState = stop,
                contentAlignment = Alignment.Center,
                transitionSpec = { enter togetherWith exit },
                label = "voice-record-button",
            ) { active ->
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = CircleShape,
                    color = if (active) palette.accent else palette.accentSoft,
                    contentColor = if (active) palette.onAccent else palette.accent.copy(alpha = if (enabled) 1f else 0.5f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (active) Icons.Rounded.Stop else Icons.Rounded.Mic, null, Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

/** Microphone rationale after a denial (VOICE-011). */
@Composable
private fun PermissionPanel(permanent: Boolean, onTryAgain: () -> Unit, onOpenSettings: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    CenteredPanel {
        Icon(Icons.Rounded.Mic, contentDescription = null, tint = palette.muted, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(16.dp))
        PanelText(strings.text("Microphone access is needed to transcribe speech. Audio never leaves your device."))
        Spacer(Modifier.height(16.dp))
        PanelButton(
            text = strings.text(if (permanent) "Open app settings" else "Try again"),
            onClick = if (permanent) onOpenSettings else onTryAgain,
        )
    }
}

/** The voice model download state (VOICE-095). Never shown by the direct APK, where the model is bundled. */
@Composable
private fun ModelDownloadPanel(state: VoicePackState, onRequest: () -> Unit, inline: Boolean = false) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val content: @Composable () -> Unit = {
        when (state) {
            VoicePackState.Present -> Unit
            VoicePackState.Checking -> PanelText(strings.text("Preparing…"))
            is VoicePackState.Missing -> {
                val size = state.sizeBytes?.takeIf { it > 0 }
                PanelText(
                    if (size != null) strings.text("Voice transcription needs a one-time download of {0}.", formatSize(size))
                    else strings.text("Voice transcription needs a one-time download."),
                )
                Spacer(Modifier.height(16.dp))
                PanelButton(strings.text("Download model"), onRequest)
            }
            is VoicePackState.Downloading -> {
                val progress = state.progress?.coerceIn(0f, 1f)
                if (state.waitingForWifi) {
                    PanelText(strings.text("Waiting for Wi-Fi"))
                    Spacer(Modifier.height(16.dp))
                    PanelButton(strings.text("Download now"), onRequest)
                } else {
                    PanelText(
                        if (progress != null) strings.text("Downloading voice model… {0}%", (progress * 100).toInt())
                        else strings.text("Downloading voice model…"),
                    )
                    Spacer(Modifier.height(16.dp))
                    val modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth()
                    if (progress == null) {
                        LinearProgressIndicator(modifier = modifier, color = palette.accent, trackColor = palette.border)
                    } else {
                        LinearProgressIndicator(progress = { progress }, modifier = modifier, color = palette.accent, trackColor = palette.border)
                    }
                }
            }
            is VoicePackState.Failed -> {
                if (state.retryable) {
                    PanelText(strings.text("Could not download the voice model."))
                    Spacer(Modifier.height(16.dp))
                    PanelButton(strings.text("Retry"), onRequest)
                } else {
                    PanelText(strings.text(VoiceError.MODEL_UNAVAILABLE.label))
                }
            }
        }
    }
    if (inline) {
        Surface(color = palette.panel, shape = MaterialTheme.shapes.large, modifier = Modifier.padding(8.dp)) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
    } else {
        CenteredPanel(content)
    }

}

@Composable
private fun CenteredPanel(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun PanelText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = LocalDictionaryPalette.current.muted,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 420.dp),
    )
}

@Composable
private fun PanelButton(text: String, onClick: () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
    ) { Text(text) }
}

/** `238 MB`, `1.2 GB` — decimal units, as stores report download sizes. */
internal fun formatSize(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    if (mb < 1000) return "${mb.toLong().coerceAtLeast(1)} MB"
    val tenths = (mb / 100).toLong()
    return "${tenths / 10}.${tenths % 10} GB"
}
