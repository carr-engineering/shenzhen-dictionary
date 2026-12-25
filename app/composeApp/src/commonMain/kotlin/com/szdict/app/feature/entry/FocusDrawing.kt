package com.szdict.app.feature.entry

import com.szdict.app.ui.kit.moveTo
import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathHitTester
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.szdict.app.ui.theme.LocalDictionaryPalette
import engineering.carr.strokes.core.OutlineCommand
import engineering.carr.strokes.core.StrokeOrder
import engineering.carr.strokes.core.StrokeOutline

private fun StrokeOutline.path() = Path().apply {
    var at = 0
    fun next() = coordinateAt(at++)
    repeat(commandCount) { i ->
        when (commandAt(i)) {
            OutlineCommand.MOVE -> moveTo(next(), next())
            OutlineCommand.LINE -> lineTo(next(), next())
            OutlineCommand.QUAD -> quadraticTo(next(), next(), next(), next())
            OutlineCommand.CUBIC -> cubicTo(next(), next(), next(), next(), next(), next())
            OutlineCommand.CLOSE -> close()
        }
    }
}

private data class Frame(val scale: Float, val shift: Offset, val colors: List<Color>) {
    fun toward(end: Frame, t: Float) = Frame(
        scale + (end.scale - scale) * t,
        shift + (end.shift - shift) * t,
        colors.mapIndexed { i, c ->
            val next = end.colors[i]
            when {
                next.alpha == 0f -> c.copy(alpha = c.alpha * (1 - t))
                c.alpha == 0f -> next.copy(alpha = next.alpha * t)
                else -> lerp(c, next, t)
            }
        },
    )
}

private fun target(paths: List<Path>, part: FocusPart, kids: List<FocusPart>, inks: List<Color>): Frame {
    val bounds = part.ids.map { paths[it].getBounds() }
    val l = bounds.minOf { it.left }
    val r = bounds.maxOf { it.right }
    val t = bounds.minOf { it.top }
    val b = bounds.maxOf { it.bottom }
    val scale = .9f / maxOf(r - l, b - t, 150f)
    val shift = Offset((l + r) / 2, (t + b) / 2) * -scale
    return Frame(scale, shift, paths.indices.map { i ->
        if (i !in part.ids) Color.Transparent
        else inks[(kids.find { i in it.ids }?.slot ?: part.slot) % inks.size]
    })
}

/** The original paths stay mounted through drill-down, reversal and interrupted gestures. */
@Composable
internal fun FocusDrawing(
    root: StrokeOrder, part: FocusPart, kids: List<FocusPart>, inks: List<Color>,
    hovered: FocusPart?, onHover: (FocusPart?) -> Unit,
    modifier: Modifier, select: (FocusPart) -> Unit,
) {
    val palette = LocalDictionaryPalette.current
    val paths = remember(root) { root.strokes.map { it.outline.path() } }
    val testers = remember(paths) { paths.map { PathHitTester(it) } }
    val end = remember(paths, part, kids, inks) { target(paths, part, kids, inks) }
    val progress = remember(root) { Animatable(1f) }
    var start by remember(root) { mutableStateOf(end) }
    var goal by remember(root) { mutableStateOf(end) }
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(end) {
        if (goal != end) {
            start = start.toward(goal, progress.value)
            goal = end
            progress.snapTo(0f)
            progress.moveTo(1f, reduceMotion, tween(540, easing = FastOutSlowInEasing))
        }
    }
    val onSelect by rememberUpdatedState(select)
    val hover by rememberUpdatedState(onHover)
    fun hitPart(tap: Offset, size: IntSize, padding: Float): FocusPart? {
        val frame = start.toward(goal, progress.value)
        val unit = minOf(size.width, size.height).toFloat()
        val point = ((tap - Offset(size.width / 2f, size.height / 2f)) / unit - frame.shift) / frame.scale
        var hit = part.ids.lastOrNull { point in testers[it] }
        if (hit == null) {
            var best = 40f + padding / (unit * frame.scale)
            for (id in part.ids) {
                val line = root.strokes[id].median
                for (j in 1 until line.size) {
                    val a = Offset(line[j - 1].x, line[j - 1].y)
                    val delta = Offset(line[j].x, line[j].y) - a
                    val u = (((point.x - a.x) * delta.x + (point.y - a.y) * delta.y) / delta.getDistanceSquared().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val distance = (point - a - delta * u).getDistance()
                    if (distance < best) { best = distance; hit = id }
                }
            }
        }
        return kids.firstOrNull { hit in it.ids }
    }
    val taps = if (kids.isEmpty()) Modifier else Modifier.pointerInput(kids, end) {
        detectTapGestures { tap -> hitPart(tap, size, 10.dp.toPx())?.let(onSelect) }
    }.pointerInput(kids, end) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                when (event.type) {
                    PointerEventType.Exit -> hover(null)
                    PointerEventType.Enter, PointerEventType.Move ->
                        if (progress.value == 1f) hover(hitPart(mouse.position, size, 0f))
                }
            }
        }
    }
    val opacity = kids.map { child ->
        animateFloatAsState(if (hovered == null || hovered == child) 1f else .32f, tween(145), label = "Component focus")
    }
    Canvas(modifier.clipToBounds().then(taps)) {
        val unit = size.minDimension
        val half = unit * .48f
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
        fun guide(d: Offset) = drawLine(palette.border.copy(alpha = .65f), center - d, center + d, .7.dp.toPx(), pathEffect = dash)
        guide(Offset(half, 0f))
        guide(Offset(0f, half))
        guide(Offset(half, half))
        guide(Offset(half, -half))
        val frame = if (progress.value == 1f) goal else start.toward(goal, progress.value)
        withTransform({
            translate(center.x + frame.shift.x * unit, center.y + frame.shift.y * unit)
            scale(frame.scale * unit, frame.scale * unit, Offset.Zero)
        }) {
            paths.forEachIndexed { i, path ->
                val ink = frame.colors[i]
                if (ink.alpha > 0f) {
                    var alpha = 0f
                    for (j in kids.indices) if (i in kids[j].ids) alpha = maxOf(alpha, opacity[j].value)
                    drawPath(path, ink, alpha = if (alpha > 0f) alpha else 1f)
                }
            }
        }
        if (part.ids.size != paths.size) {
            val s = minOf(40.dp.toPx(), (size.width - unit) / 2) / StrokeOrder.GLYPH_SIZE
            withTransform({ scale(s, s, Offset.Zero) }) {
                paths.forEachIndexed { i, path -> drawPath(path, if (i in part.ids) palette.fg else palette.border) }
            }
        }
    }
}

/** Inline IDS groups and private component codes have ink, even when they lack a single glyph. */
@Composable
internal fun PartThumbnail(root: StrokeOrder, part: FocusPart, ink: Color, modifier: Modifier) {
    val paths = remember(root, part.ids) { part.ids.map { root.strokes[it].outline.path() } }
    val frame = remember(paths, ink) {
        target(paths, FocusPart(part.glyph, paths.indices.toList()), emptyList(), listOf(ink))
    }
    Canvas(modifier) {
        val unit = size.minDimension
        withTransform({
            translate(center.x + frame.shift.x * unit, center.y + frame.shift.y * unit)
            scale(frame.scale * unit, frame.scale * unit, Offset.Zero)
        }) { paths.forEach { drawPath(it, ink) } }
    }
}
