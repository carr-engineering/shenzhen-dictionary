package com.szdict.app.feature.ocr

import com.szdict.app.ui.kit.union
import com.szdict.app.ui.kit.WordHoverHit
import com.szdict.app.ui.kit.moveToItem
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.kit.orFade
import com.szdict.app.ui.kit.BarShadow
import com.szdict.app.ui.kit.WithTooltip
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import com.szdict.app.AppSession
import com.szdict.app.ImagePaneMaxWidth
import com.szdict.app.feature.conversion.ScriptConversionButton
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.kit.LocalSheetInset
import com.szdict.app.ui.kit.PassageText
import com.szdict.app.ui.kit.passageTextStyle
import com.szdict.app.ui.kit.wordHover
import com.szdict.app.ui.kit.PronunciationToggle
import com.szdict.app.ui.kit.SegmentedPillRow
import com.szdict.app.ui.kit.SentenceActionButtons
import com.szdict.app.feature.books.format.looksChinese
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.recognition.Quad

/** Review of a capture (CAM-060…CAM-070): header and the Image / Text views. */
@Composable
internal fun ReviewPhase(
    session: AppSession,
    holder: OcrStateHolder,
    pickImage: () -> Unit,
    imageSheetInset: Dp,
    detailBesideImage: Boolean,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val capture = holder.capture ?: return
    val density = LocalDensity.current
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerHeight = with(density) { headerHeightPx.toDp() }
    val listState = holder.listState
    val shadowAlpha by animateFloatAsState(
        targetValue = if (holder.viewMode == OcrViewMode.TEXT && listState.canScrollBackward) 1f else 0f,
        animationSpec = tween(180),
        label = "ocr-header-shadow",
    )
    val hasAllTextCard = holder.lines.any { it.text.isNotBlank() }

    // Stepping from the sheet scrolls the text list to the owning line, below the header (CAM-070).
    val focus = holder.focusRequest
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(focus, holder.viewMode) {
        if (focus != null && holder.viewMode == OcrViewMode.TEXT && holder.takeFocus(focus)) {
            listState.moveToItem(focus.line + if (hasAllTextCard) 1 else 0, reduceMotion)
        }
    }

    // On a wide window the review keeps a comfortable width, centred (GLB-067).
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = ImagePaneMaxWidth).fillMaxSize()) {
            when (holder.viewMode) {
                OcrViewMode.IMAGE -> Box(
                    Modifier.fillMaxSize()
                        .padding(start = 16.dp, top = headerHeight + 8.dp, end = 16.dp, bottom = 12.dp + imageSheetInset)
                        .clip(MaterialTheme.shapes.large),
                ) {
                    OcrImageViewer(
                        holder = holder,
                        capture = capture,
                        wheelEnabled = detailBesideImage || session.routes.isEmpty(),
                        showOverlapControl = !detailBesideImage,
                        modifier = Modifier.fillMaxSize(),
                    )
                    RecognitionProgress(
                        holder,
                        trackColor = Color.Black.copy(alpha = 0.35f),
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
                OcrViewMode.TEXT -> Box(Modifier.fillMaxSize().padding(bottom = LocalSheetInset.current)) {
                    OcrTextList(session, holder, topPadding = headerHeight + 8.dp, bottomPadding = if (holder.canRead) 88.dp else 24.dp)
                    RecognitionProgress(
                        holder,
                        trackColor = palette.border,
                        modifier = Modifier.align(Alignment.TopCenter)
                            .padding(start = 16.dp, end = 16.dp, top = headerHeight + 8.dp)
                            .clip(MaterialTheme.shapes.large),
                    )
                }
            }

            var settings by remember { mutableStateOf(false) }
            if (holder.canRead) ReadAloudPill(
                session, holder, onSettings = { settings = true },
                Modifier.align(Alignment.BottomEnd).padding(
                    end = 28.dp,
                    bottom = 24.dp + if (holder.viewMode == OcrViewMode.IMAGE) imageSheetInset else LocalSheetInset.current,
                ),
            )
            if (settings) ReadAloudSheet(session, holder.player, holder.spoken?.text?.let(::looksChinese) != false) { settings = false }

            // The sheet of a tapped word was closed: the voice goes on. Nothing is read once the photo is out of sight.
            val sheetOpen = session.wordSheet?.owner === holder
            var sheetWasOpen by remember { mutableStateOf(false) }
            LaunchedEffect(sheetOpen, session.routes.isEmpty()) {
                val covered = session.routes.isNotEmpty() && !detailBesideImage
                if (sheetWasOpen && !sheetOpen && !covered) holder.player.sheetClosed()
                if (sheetOpen) sheetWasOpen = true else if (!covered) sheetWasOpen = false
            }
            DisposableEffect(holder) { onDispose { holder.player.pause() } }
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) { holder.player.pause() }

            val error = holder.recognitionError
            val message = when {
                error != null -> strings.text(error.first) + (error.second?.let { ": $it" } ?: "")
                holder.reportsNoChinese -> strings.text("No Chinese text found. Retake to try again.")
                holder.incomplete -> strings.text("Stopped at the time limit. Small text may be missing.")
                else -> null
            }
            if (message != null) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = if (holder.canRead) 92.dp else 24.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = palette.panel,
                    border = BorderStroke(1.dp, palette.border),
                ) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.fg,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }

            Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
                ReviewHeader(holder, pickImage, onHeight = { headerHeightPx = it })
                // CAM-061: the gradient shadow fades in only when the text list can scroll up.
                BarShadow(shadowAlpha)
            }
        }
    }
}

@Composable
private fun ReviewHeader(holder: OcrStateHolder, pickImage: () -> Unit, onHeight: (Int) -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val camera = holder.capture?.source == CaptureSource.CAMERA
    var wide by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    Surface(
        Modifier.fillMaxWidth().onSizeChanged {
            onHeight(it.height)
            wide = with(density) { it.width.toDp() } >= 440.dp
        },
        color = palette.bg.copy(alpha = 0.88f),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, top = statusBarTop + 8.dp, end = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The primary action keeps its label where there is room; on a narrow phone the gallery
            // variant, which shares the row with two more actions, is its icon alone.
            val labelled = camera || wide
            val label = strings.text(if (camera) "Retake" else "Pick new image")
            val icon = if (camera) Icons.Rounded.Refresh else Icons.Rounded.PhotoLibrary
            val onClick: () -> Unit = if (camera) ({ holder.backToInput() }) else pickImage
            if (labelled) {
                TextButton(onClick = onClick) {
                    Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = palette.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                WithTooltip(label, Modifier.padding(start = 4.dp)) {
                    IconButton(onClick = onClick) {
                        Icon(icon, contentDescription = label, tint = palette.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
            if (!camera) {
                WithTooltip(strings.text("Camera")) {
                    IconButton(onClick = { holder.backToInput() }) {
                        Icon(Icons.Rounded.PhotoCamera, contentDescription = strings.text("Camera"), tint = palette.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
            SaveButton(holder)
            Spacer(Modifier.weight(1f))
            SegmentedPillRow(
                options = listOf(strings.text("Image"), strings.text("Text")),
                selectedIndex = if (holder.viewMode == OcrViewMode.IMAGE) 0 else 1,
                onSelect = { holder.changeViewMode(if (it == 0) OcrViewMode.IMAGE else OcrViewMode.TEXT) },
            )
        }
    }
}

/** CAM-134: `Downloading text recognition… 45%` with the size, or the failure with `Retry`. */
@Composable
private fun RecognitionProgress(holder: OcrStateHolder, trackColor: Color, modifier: Modifier = Modifier) {
    if (!holder.recognising) return
    val palette = LocalDictionaryPalette.current
    val download = holder.modelDownload
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        if (download is ModelDownload.Failed || (download is ModelDownload.InProgress && download.fraction != null)) {
            ModelDownloadPanel(download, holder::retryModelDownload)
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = palette.accent, trackColor = trackColor)
        }
    }
}

@Composable
private fun ModelDownloadPanel(download: ModelDownload, onRetry: () -> Unit) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    Surface(
        modifier = Modifier.padding(24.dp).widthIn(max = 360.dp),
        shape = MaterialTheme.shapes.medium,
        color = palette.panel,
        border = BorderStroke(1.dp, palette.border),
        shadowElevation = 3.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (download) {
                is ModelDownload.InProgress -> {
                    val fraction = (download.fraction ?: 0f).coerceIn(0f, 1f)
                    Text(
                        strings.text("Downloading text recognition… {0}%", (fraction * 100).toInt()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.fg,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.border)
                    Spacer(Modifier.height(8.dp))
                    Text(megabytes(download.totalBytes), style = MaterialTheme.typography.bodySmall, color = palette.muted)
                }
                is ModelDownload.Failed -> {
                    val size = download.totalBytes
                    Text(
                        if (size != null) strings.text("Text recognition needs a one-time download of {0}. Check your connection and try again.", megabytes(size))
                        else strings.text("Text recognition needs a one-time download. Check your connection and try again."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.fg,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onRetry) { Text(strings.text("Retry"), color = palette.accent) }
                }
            }
        }
    }
}

private fun megabytes(bytes: Long): String {
    val tenths = (bytes * 10 + 524_288) / 1_048_576
    return "${tenths / 10}.${tenths % 10} MB"
}

/** CAM-072: enabled for camera captures only; progress while writing; a saved state afterwards. */
@Composable
private fun SaveButton(holder: OcrStateHolder) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val state = holder.saveState
    val save = rememberSaveAction(holder::savePhoto)
    WithTooltip(strings.text(if (state == SaveState.SAVED) "Photo saved" else "Save photo")) {
        IconButton(
            onClick = save,
            enabled = holder.canSave && state != SaveState.SAVING && state != SaveState.SAVED,
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = palette.accent,
                disabledContentColor = if (state == SaveState.SAVED) palette.accent else palette.muted.copy(alpha = 0.45f),
            ),
        ) {
            when (state) {
                SaveState.SAVING -> CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                SaveState.SAVED -> Icon(Icons.Rounded.Check, contentDescription = strings.text("Photo saved"), modifier = Modifier.size(22.dp))
                else -> Icon(Icons.Rounded.SaveAlt, contentDescription = strings.text("Save photo"), modifier = Modifier.size(22.dp))
            }
        }
    }
}

private val TapSlop = 24.dp
private val RepeatTapRadius = 8.dp

/**
 * The capture, fit-centre on black, with the recognition overlay in the same transform (CAM-062),
 * pinch zoom 1x–8x with pan (CAM-063), double-tap zoom (CAM-064) and glyph hit-testing (CAM-065).
 * The overlay lives inside the zoomed layer, so it only deals with the fit transform.
 */
@Composable
private fun OcrImageViewer(
    holder: OcrStateHolder,
    capture: OcrCapture,
    wheelEnabled: Boolean,
    showOverlapControl: Boolean,
    modifier: Modifier = Modifier,
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val density = LocalDensity.current
    val image = capture.image
    var container by remember { mutableStateOf(IntSize.Zero) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val viewport = remember(image, container) { ImageViewport(image.width, image.height, container.width.toFloat(), container.height.toFloat()) }
    val lines = holder.lines
    val ocrLines = remember(lines) { lines.map { it.original } }
    val selected = holder.selected
    val cycle = remember(capture, ocrLines) { OcrTapCycle() }
    var hovered by remember(capture, ocrLines) { mutableStateOf<CharRef?>(null) }
    val idleOutlinePaint = remember { Paint().apply { alpha = 0.5f } }
    DisposableEffect(cycle) { onDispose { cycle.reset() } }

    val overlapControl: (@Composable () -> Unit)? = if (showOverlapControl) {
        {
            if (cycle.isActive(holder.selected)) {
                TextButton(onClick = {
                    cycle.advance(holder.selected)?.let(holder::selectOverlapChar)
                }) { Text(appStrings().text("Next overlapping match")) }
            }
        }
    } else null

    // Stepping pans so the newly selected glyph is centred, 220 ms (CAM-067).
    val reduceMotion = LocalReduceMotion.current
    val focus = holder.focusRequest
    LaunchedEffect(focus, viewport) {
        val ref = focus?.ref ?: return@LaunchedEffect
        if (!viewport.valid) return@LaunchedEffect
        // The middle of the whole word, so stepping through its letters leaves the picture still.
        val quads = holder.markedAround(ref).mapNotNull { ocrLines.getOrNull(it.line)?.chars?.getOrNull(it.char)?.box?.takeIf(Quad::hasArea) }
        if (quads.isEmpty()) return@LaunchedEffect
        if (!holder.takeFocus(focus)) return@LaunchedEffect
        cycle.reset()
        hovered = null
        val centre = Offset((quads.first().center.x + quads.last().center.x) / 2, (quads.first().center.y + quads.last().center.y) / 2)
        if (focus.zoomIn) {
            holder.zoom = maxOf(holder.zoom, 2f)
            holder.translation = viewport.centreOn(centre, holder.zoom)
        } else {
            val start = holder.translation
            val target = viewport.centreOn(centre, holder.zoom)
            if (reduceMotion) holder.translation = target
            else animate(0f, 1f, animationSpec = tween(220)) { progress, _ -> holder.translation = start + (target - start) * progress }
        }
    }

    Box(
        modifier
            .background(Color.Black)
            .clipToBounds()
            .onGloballyPositioned { coordinates = it }
            .onSizeChanged { nextSize ->
                if (nextSize != container) {
                    val next = ImageViewport(image.width, image.height, nextSize.width.toFloat(), nextSize.height.toFloat())
                    val glyph = selected?.let { ocrLines.getOrNull(it.line)?.chars?.getOrNull(it.char)?.box?.center }
                    holder.translation = next.translationAfterResize(viewport, holder.zoom, holder.translation, glyph?.let { Offset(it.x, it.y) })
                    container = nextSize
                }
            }
            // Trackpad pinch and Ctrl/Cmd + wheel zoom about the pointer; two-finger scroll pans (CAM-063).
            .wheelGestures(
                enabled = wheelEnabled && viewport.valid,
                onZoom = { position, factor ->
                    cycle.reset()
                    val (zoom, translation) = viewport.transform(holder.zoom, holder.translation, position, Offset.Zero, factor)
                    holder.zoom = zoom
                    holder.translation = translation
                },
                onPan = { pan ->
                    cycle.reset()
                    holder.translation = viewport.clamp(holder.translation + pan, holder.zoom)
                },
            )
            .pointerInput(viewport, cycle) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    if (!viewport.valid) return@detectTransformGestures
                    cycle.reset()
                    hovered = null
                    val (zoom, translation) = viewport.transform(holder.zoom, holder.translation, centroid, pan, gestureZoom)
                    holder.zoom = zoom
                    holder.translation = translation
                }
            }
            .wordHover(capture, onHoverEnd = { hovered = null }) { position ->
                val ref = if (viewport.valid && wheelEnabled) {
                    val point = viewport.toImage(position, holder.zoom, holder.translation)
                    val current = holder.selected
                    val box = current?.let { ocrLines.getOrNull(it.line)?.chars?.getOrNull(it.char)?.box }
                    if (box != null && box.hasArea() && box.contains(point.x, point.y)) current
                    else hitTestChar(ocrLines, point.x, point.y, 0f)
                } else null
                hovered = ref
                ref?.let { r ->
                    val lookup = holder.hoverChar(r) ?: return@let null
                    fun bounds(at: CharRef): Rect? = ocrLines.getOrNull(at.line)?.chars?.getOrNull(at.char)?.box?.let { quad ->
                        val points = quad.points.map { viewport.toView(Offset(it.x, it.y), holder.zoom, holder.translation) }
                        Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
                    }
                    val cell = bounds(r) ?: return@let null
                    WordHoverHit(lookup, cell, holder.wordAround(r).mapNotNull(::bounds).fold(cell) { a, b -> a.union(b) })
                }
            }
            .pointerInput(viewport, cycle, overlapControl != null) {
                if (!viewport.valid) return@pointerInput
                val tapSlop = with(density) { TapSlop.toPx() }
                val repeatRadius = with(density) { RepeatTapRadius.toPx() }

                fun handleOverlap(tap: Offset, point: Offset, candidates: List<CharRef>): Boolean {
                    val tapInRoot = coordinates?.takeIf { it.isAttached }?.localToRoot(tap) ?: tap
                    val current = holder.selected
                    if (cycle.repeats(current, tap, tapInRoot, candidates, viewport, holder.zoom, holder.translation, repeatRadius)) {
                        cycle.advance(current)?.let(holder::selectOverlapChar)
                        return true
                    }
                    cycle.reset()
                    if (candidates.size < 2) return false
                    cycle.start(tapInRoot, point, viewport, candidates)?.let { ref ->
                        holder.tapChar(ref, keepOpen = true, overlapExtra = overlapControl)
                    }
                    return true
                }

                awaitEachGesture {
                    awaitFirstDown().consume()
                    val first = waitForUpOrCancellation() ?: return@awaitEachGesture
                    first.consume()
                    val firstPoint = viewport.toImage(first.position, holder.zoom, holder.translation)
                    val firstHits = tapCandidates(ocrLines, firstPoint, viewport.slop(tapSlop, holder.zoom))
                    // Overlaps handle each completed tap independently, including rapid repeat taps.
                    if (handleOverlap(first.position, firstPoint, firstHits)) return@awaitEachGesture

                    val secondDown = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                        var down = awaitFirstDown()
                        while (down.uptimeMillis - first.uptimeMillis < viewConfiguration.doubleTapMinTimeMillis) {
                            down = awaitFirstDown()
                        }
                        down
                    }
                    val second = if (secondDown != null) {
                        secondDown.consume()
                        waitForUpOrCancellation()?.also { it.consume() }
                    } else null
                    if (second == null) {
                        firstHits.firstOrNull()?.let { holder.tapChar(it) }
                    } else {
                        val secondPoint = viewport.toImage(second.position, holder.zoom, holder.translation)
                        val secondHits = tapCandidates(ocrLines, secondPoint, viewport.slop(tapSlop, holder.zoom))
                        if (!handleOverlap(second.position, secondPoint, secondHits)) {
                            val (zoom, translation) = viewport.doubleTap(holder.zoom, second.position)
                            holder.zoom = zoom
                            holder.translation = translation
                        }
                    }
                }
            },
    ) {
        val zoom = holder.zoom
        val translation = holder.translation
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = translation.x
                translationY = translation.y
                transformOrigin = TransformOrigin(0f, 0f)
            },
        ) {
            image.bitmap?.let { bitmap ->
                Image(bitmap, contentDescription = strings.text("Captured photo"), contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            Canvas(Modifier.fillMaxSize()) {
                val fit = ImageViewport(image.width, image.height, size.width, size.height)
                if (!fit.valid) return@Canvas
                val s0 = fit.fitScale
                val b = fit.letterbox
                fun map(x: Float, y: Float) = Offset(b.x + x * s0, b.y + y * s0)
                // Keep stroke weights constant on screen and leave the photographed ink unfilled.
                val hairline = 1.5.dp.toPx() / zoom
                val outlineUnit = 1.dp.toPx() / zoom
                val dots = PathEffect.dashPathEffect(floatArrayOf(hairline * 0.1f, hairline * 3.2f))
                val marked = holder.marked
                // Slimmer around a word: its neighbours are only a space away.
                val word = marked.size > 1
                val glyphOutline = markedOutline(
                    marked.mapNotNull { lines.getOrNull(it.line)?.original?.chars?.getOrNull(it.char)?.box }
                        .map { quad -> quad.points.map { map(it.x, it.y) } },
                    minGap = (if (word) 1.5f else 5f) * outlineUnit,
                )
                fun drawLineOutline(lineIndex: Int, active: Boolean) {
                    val line = lines[lineIndex].original
                    val points = line.outline.ifEmpty { line.box.points }.map { map(it.x, it.y) }
                    val outline = when {
                        lineIndex != selected?.line || glyphOutline == null -> points
                        line.outline.isEmpty() -> paddedLineOutline(points, glyphOutline, 5 * outlineUnit)
                        else -> paddedCurveOutline(points, 5 * outlineUnit + 5.dp.toPx() / zoom)
                    }
                    val path = Path().apply {
                        moveTo(outline[0].x, outline[0].y)
                        for (i in 1 until outline.size) lineTo(outline[i].x, outline[i].y)
                        close()
                    }
                    drawPath(path, Color.Black, style = Stroke((if (active) 4f else 3f) * outlineUnit))
                    drawPath(path, Color.White, style = Stroke((if (active) 2f else 1.25f) * outlineUnit))
                }
                holder.shownSentence?.let { drawSentence(holder, it, palette.amber, ::map) }
                if (lines.indices.any { it != selected?.line && it != hovered?.line }) {
                    // Fade the finished boundaries together so overlapping strokes stay at 50% opacity.
                    drawContext.canvas.withSaveLayer(Rect(Offset.Zero, size), idleOutlinePaint) {
                        for (lineIndex in lines.indices) {
                            if (lineIndex != selected?.line && lineIndex != hovered?.line) drawLineOutline(lineIndex, false)
                        }
                    }
                }
                hovered?.line?.takeIf { it in lines.indices && it != selected?.line }?.let { drawLineOutline(it, true) }
                selected?.line?.takeIf { it in lines.indices }?.let { drawLineOutline(it, true) }
                lines.forEachIndexed { lineIndex, line ->
                    line.original.chars.forEachIndexed glyph@{ charIndex, char ->
                        if (lineIndex == selected?.line && marked.any { it.char == charIndex }) return@glyph
                        val corrected = line.isCorrected(charIndex)
                        if (!corrected && !char.isUncertain()) return@glyph
                        // Marker just under the glyph: dotted where the recogniser was unsure, solid once corrected.
                        val q = char.box
                        val lift = 0.06f
                        val from = map(q.bottomLeft.x + (q.topLeft.x - q.bottomLeft.x) * lift, q.bottomLeft.y + (q.topLeft.y - q.bottomLeft.y) * lift)
                        val to = map(q.bottomRight.x + (q.topRight.x - q.bottomRight.x) * lift, q.bottomRight.y + (q.topRight.y - q.bottomRight.y) * lift)
                        val inset = (to - from) * 0.14f
                        drawLine(
                            color = if (corrected) palette.accent else palette.onAccent,
                            start = from + inset,
                            end = to - inset,
                            strokeWidth = hairline * 1.5f,
                            cap = StrokeCap.Round,
                            pathEffect = if (corrected) null else dots,
                        )
                    }
                }
                glyphOutline?.let { outline ->
                    val path = roundedOutline(outline, 4 * outlineUnit)
                    drawPath(path, Color.Black, style = Stroke((if (word) 3f else 5f) * outlineUnit))
                    drawPath(path, Color.White, style = Stroke((if (word) 1.5f else 2.5f) * outlineUnit))
                }
            }
        }
    }
}

/** CAM-069: the `All text` card, then one card per line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OcrTextList(session: AppSession, holder: OcrStateHolder, topPadding: Dp, bottomPadding: Dp) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val playing by session.playing.collectAsState()
    val review = holder.textReview
    val lines = holder.lines
    val hasText = lines.any { it.text.isNotBlank() }
    LazyColumn(
        state = holder.listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topPadding, bottom = bottomPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (hasText) {
            item(key = "all-text") {
                Card {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(strings.text("All text"), style = MaterialTheme.typography.labelMedium, color = palette.muted)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            holder.displayedText(null),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.fg,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            SentenceActions(holder, line = null, playing = playing != null && playing == holder.playbackKey(null))
                            // The readings above the lines below: this view only.
                            PronunciationToggle(session)
                            // CAM-135: the split button applies to the whole capture.
                            ScriptConversionButton(
                                selection = holder.conversion,
                                enabled = holder.conversionEnabled,
                                onMainAction = holder::toggleConversion,
                                onConvert = holder::convert,
                            )
                        }
                        holder.conversionNotice?.let { notice ->
                            Text(strings.text(notice.label), style = MaterialTheme.typography.bodySmall, color = palette.muted, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                    if (holder.busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = Color.Transparent)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
            val text = review?.texts?.getOrNull(index) ?: line.text
            val passage = review?.linePassages?.getOrNull(index)?.takeIf { it.text == text }
            Card {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    if (passage != null) {
                        PassageText(
                            passage = passage,
                            selectedOffset = holder.selectedOffsetIn(index),
                            onTap = { holder.tapText(index, it) },
                            style = passageTextStyle(),
                            modifier = Modifier.fillMaxWidth(),
                            book = sentenceLook(holder, index, text.length),
                        )
                    } else {
                        // CAM-055: a line that could not be analysed is plain muted text.
                        Text(text, style = passageTextStyle(), color = palette.muted, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(8.dp))
                    SentenceActions(holder, line = index, playing = playing != null && playing == holder.playbackKey(index))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    val palette = LocalDictionaryPalette.current
    Surface(
        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.panel,
        border = BorderStroke(1.dp, palette.border),
    ) { Box { content() } }
}

/** Play/stop, translate, copy on the displayed text (MED-020). */
@Composable
private fun SentenceActions(holder: OcrStateHolder, line: Int?, playing: Boolean) {
    SentenceActionButtons(
        enabled = holder.displayedText(line).isNotBlank(),
        playing = playing,
        onPlay = { holder.togglePlayback(line) },
        onTranslate = { holder.translate(line) },
        onCopy = { holder.copy(line) },
    )
}

/**
 * The recognised character followed by ranked alternatives, in the word sheet's header slot.
 * The current reading is filled. Picking another replaces the character in its line and refreshes
 * the sheet at the same position. Picking the recognised reading, marked with a dot, undoes the
 * correction. The row is hidden when there is nothing to choose from or the Text view shows
 * converted text.
 */
@Composable
internal fun AlternativesRow(holder: OcrStateHolder) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    // Corrections address the original lines; while the Text view shows converted text there is nothing to pick.
    val ref = holder.selected?.takeIf { !(holder.viewMode == OcrViewMode.TEXT && holder.showingConverted) }
    LaunchedEffect(ref) { ref?.let(holder::loadAlternatives) }
    val choices = ref?.let(holder::alternatives).orEmpty()
    var shown by remember { mutableStateOf(choices) }
    var shownRef by remember { mutableStateOf(ref) }
    if (choices.isNotEmpty()) {
        shown = choices
        shownRef = ref
    }
    val rowState = rememberLazyListState()
    LaunchedEffect(shownRef) { rowState.scrollToItem(0) }
    AnimatedVisibility(
        visible = choices.isNotEmpty(),
        enter = (fadeIn(tween(140)) + expandVertically(tween(160))).orFade(),
        exit = (fadeOut(tween(100)) + shrinkVertically(tween(140))).orFade(),
    ) {
        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, bottom = 8.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The label scrolls away with the chips.
            item(key = "label") {
                Text(
                    strings.text("Could also be"),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            itemsIndexed(shown, key = { _, choice -> choice.text }) { index, choice ->
                    val label = strings.text("Alternative {0}, {1} of {2}", choice.text, index + 1, shown.size) +
                        if (choice.recognised) ", " + strings.text("recognized") else ""
                    Surface(
                        onClick = { shownRef?.let { holder.pickAlternative(it, choice.text) } },
                        shape = RoundedCornerShape(10.dp),
                        color = if (choice.current) palette.accent else palette.bgSoft,
                        contentColor = if (choice.current) palette.onAccent else palette.fg,
                        border = if (choice.current) null else BorderStroke(1.dp, palette.border),
                        modifier = Modifier.size(40.dp).semantics {
                            contentDescription = label
                            selected = choice.current
                            role = Role.RadioButton
                        },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(choice.text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, maxLines = 1)
                            if (choice.recognised) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(5.dp)
                                        .background(if (choice.current) palette.onAccent else palette.accent, CircleShape),
                                )
                            }
                        }
                    }
                }
        }
    }
}
