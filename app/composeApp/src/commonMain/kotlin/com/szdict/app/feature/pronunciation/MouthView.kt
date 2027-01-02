package com.szdict.app.feature.pronunciation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.szdict.app.ui.kit.LocalReduceMotion
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay

/** The colours of the mouth, for a light and a dark page: a cut through a head as in a biology book, without a skin colour. */
internal class MouthColors(
    val body: Color, val line: Color, val inside: Color, val nose: Color, val gum: Color, val velum: Color, val tooth: Color,
    val rim: Color, val floor: Color, val tongue: Color, val tongueTop: Color, val lip: Color, val air: Color, val back: Color,
)

private val LightMouth = MouthColors(
    Color(0xFFDDD5C5), Color(0xFF8F8470), Color(0xFFFFFDF8), Color(0xFFEFE9DD), Color(0xFFC9BDA6), Color(0xFFBE8E80), Color(0xFFFFFFFF),
    Color(0xFFB8AC96), Color(0xFFEBD3C9), Color(0xFFCB7666), Color(0xFF8F3B2E), Color(0xFFB98274), Color(0xFF2F7DC0), Color(0xFFF2EEE5),
)
private val DarkMouth = MouthColors(
    Color(0xFF4A4338), Color(0xFF9A8E7B), Color(0xFF1A1712), Color(0xFF39332A), Color(0xFF6E6352), Color(0xFFA5756A), Color(0xFFF1EBDF),
    Color(0xFF8C8170), Color(0xFF573A32), Color(0xFFC96F5F), Color(0xFFF0A596), Color(0xFFA06C60), Color(0xFF7DB6E6), Color(0xFF242019),
)
private val InnerLips = Color(0xFF4A201C)

internal val DictionaryPalette.isDark: Boolean get() = bg.red + bg.green + bg.blue < 1.5f
internal val DictionaryPalette.mouth: MouthColors get() = if (isDark) DarkMouth else LightMouth

/** Parts of the drawing's 400 × 380 box that a view shows. */
internal object MouthBox {
    /** Everything that moves, with room for the air in front of the lips. */
    val Whole = Rect(-74f, 86f, 336f, 324f)
    val Upright = Rect(-40f, 102f, 168f, 318f)
    val Sideways = Rect(-74f, 92f, 316f, 318f)
}

/**
 * The mouth from the side. [moment] is read while drawing, so a moving mouth recomposes nothing. [heard]: the tongue of the
 * sound that was heard, as a dotted line. [back]: the ground behind the head. Where the view has another shape than [box], the air in front of the lips is cut first.
 */
@Composable
internal fun MouthView(moment: () -> MouthMoment, box: Rect, modifier: Modifier = Modifier, heard: Pose? = null, back: Color? = null) {
    val palette = LocalDictionaryPalette.current
    val colors = palette.mouth
    val dots = remember(heard) { heard?.let { MouthOutlines(it).tongueTop } }
    Canvas(modifier.clipToBounds().background(back ?: colors.back)) {
        // In a wide, low view the head stands at its right end, instead of growing until only the teeth are left.
        val zoom = max(size.width / box.width, size.height / box.height).coerceAtMost(1.75f * size.height / box.height)
        withTransform({
            translate(size.width - box.right * zoom, (size.height - box.height * zoom) / 2 - box.top * zoom)
            scale(zoom, zoom, Offset.Zero)
        }) {
            val now = moment()
            val outlines = MouthOutlines(now.pose)
            drawMouth(outlines, colors)
            for (line in airLines(now, outlines.mouth)) drawPath(line.path, colors.air, line.alpha, stroke(line.width))
            if (dots != null) drawPath(dots, palette.fg, style = Stroke(3.5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 8f))))
        }
    }
}

/** Two tongues closer than this are drawn as one: there is nothing to move. */
internal const val SAME_TONGUE = 9f

private fun stroke(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.drawMouth(o: MouthOutlines, c: MouthColors) {
    drawPath(o.body, c.body)
    drawPath(o.inside, c.inside)
    drawPath(o.nose, c.nose)
    drawPath(o.upperTooth, c.tooth)
    drawPath(o.upperTooth, c.rim, style = stroke(1.2f))
    drawPath(o.gum, c.gum)
    drawPath(o.jaw, c.body)
    drawPath(o.lowerTooth, c.tooth)
    drawPath(o.lowerTooth, c.rim, style = stroke(1.2f))
    drawPath(o.lowerGum, c.gum)
    drawPath(o.floor, c.floor)
    drawPath(o.tongue, c.tongue)
    drawPath(o.tongueTop, c.tongueTop, style = stroke(2.5f))
    drawPath(o.velum, c.velum)
    drawPath(o.upperLip, c.lip, style = stroke(7f))
    drawPath(o.lowerLip, c.lip, style = stroke(7.5f))
    drawPath(o.profile, c.line, style = stroke(2f))
}

/** The lips from the front. */
@Composable
internal fun LipsView(moment: () -> MouthMoment, modifier: Modifier = Modifier) {
    val colors = LocalDictionaryPalette.current.mouth
    Canvas(modifier) {
        val zoom = minOf(size.width / 104f, size.height / 72f)
        withTransform({
            translate((size.width - 104 * zoom) / 2 - 8 * zoom, (size.height - 72 * zoom) / 2 - 4 * zoom)
            scale(zoom, zoom, Offset.Zero)
        }) {
            val o = LipOutlines(moment().pose)
            drawPath(o.lips, colors.lip)
            drawPath(o.opening, InnerLips)
        }
    }
}

/** A mouth that follows what is played for it, and stands still at [rest] in between. */
internal class MouthClock(private val rest: MouthMoment) {
    private var plan: MouthPlan? by mutableStateOf(null)
    var ms: Float by mutableFloatStateOf(rest.ms)
        private set
    val moment: () -> MouthMoment = { plan?.at(ms) ?: rest }

    /** What moves it: a movement ends when another begins. */
    private var mover: Any? = null

    /** Holds the mouth at [ms] of [plan]. */
    fun hold(plan: MouthPlan, ms: Float) { mover = null; this.plan = plan; this.ms = ms }

    fun rest() { mover = null; plan = null; ms = rest.ms }

    /** Moves through [plan] from its start to its end, held to where the sound really is; without a [position] by itself. */
    suspend fun run(plan: MouthPlan, speed: Float = 1f, position: (() -> Float?)? = null) {
        var now = if (position == null) plan.from else minOf(plan.from, 0f)
        var last = 0L
        var waited = 0f
        hold(plan, now)
        val me = Any()
        mover = me
        try {
            while (now < plan.till && mover === me) withFrameNanos { frame ->
                val step = if (last == 0L) 0f else ((frame - last) / 1e6f).coerceAtMost(100f)
                last = frame
                val heard = position?.invoke()
                now = when {
                    // Players report where they are in steps, so the clock is nudged towards it, not set to it.
                    heard != null && now >= 0f && abs(heard - now) > 250f -> heard
                    heard != null && now >= 0f -> now + step * speed * (if (heard - now > 40f) 1.5f else if (now - heard > 40f) .5f else 1f)
                    position == null || now > 0f -> now + step * speed
                    now < 0f -> minOf(now + step * speed, 0f)
                    // The sound has not begun yet; after a while the mouth moves without it.
                    waited < 1500f -> { waited += step; now }
                    else -> now + step * speed
                }
                if (mover === me) ms = now
            }
        } finally {
            if (mover === me) rest()
        }
    }
}

/**
 * The clock of the mouth called [name], which moves when [PracticeHolder] plays something for it. [plan] knows how the mouth moves
 * in a recording; [rest] is what it shows in between.
 */
@Composable
internal fun rememberMouthClock(holder: PracticeHolder, name: Any, rest: MouthMoment, plan: (String) -> MouthPlan?): MouthClock {
    val clock = remember(rest) { MouthClock(rest) }
    val still = LocalReduceMotion.current
    val clip = holder.clip
    LaunchedEffect(clip, clock) {
        if (clip == null || clip.mouth != name) return@LaunchedEffect
        val moves = plan(clip.recording)
        if (moves != null) {
            if (still) try {
                // Two pictures instead of a movement.
                clock.hold(moves, moves.still)
                delay((1000 / clip.speed).toLong())
                clock.hold(moves, (moves.open + moves.till) / 2)
                delay((1200 / clip.speed).toLong())
            } finally {
                clock.rest()
            } else clock.run(moves, clip.speed, holder::position)
        }
        holder.clipShown(clip)
    }
    return clock
}
