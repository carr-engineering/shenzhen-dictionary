package com.szdict.app.ui.kit

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.szdict.app.i18n.appStrings
import com.szdict.app.ui.theme.LocalDictionaryPalette

/** Circular pronunciation button with waves that travel outward for the active playback. */
@Composable
fun PlayButton(
    enabled: Boolean,
    playing: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = appStrings()
    val palette = LocalDictionaryPalette.current
    val label = strings.text(if (!enabled) "Not available" else if (playing) "Pronunciation playing" else "Play pronunciation")
    WithTooltip(label, modifier) {
        OutlinedIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(40.dp).semantics { contentDescription = label },
            colors = IconButtonDefaults.outlinedIconButtonColors(
                containerColor = if (playing) palette.accentSoft else Color.Transparent,
                contentColor = palette.accent,
                disabledContentColor = palette.muted.copy(alpha = 0.45f)
            ),
            border = BorderStroke(1.dp, palette.border)
        ) {
            SpeakerIcon(playing)
        }
    }
}

@Composable
private fun SpeakerIcon(playing: Boolean) {
    val tint = LocalContentColor.current
    val body = remember {
        val speaker = (Icons.AutoMirrored.Rounded.VolumeUp.root[0] as VectorPath).pathData
        val end = speaker.drop(1).indexOfFirst { it is PathNode.MoveTo } + 1
        PathParser().addPathNodes(speaker.subList(0, end)).toPath()
    }
    val phase = if (playing && !LocalReduceMotion.current) {
        rememberInfiniteTransition(label = "pronunciation-playing").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(480, easing = LinearEasing)),
            label = "emitted-waves",
        )
    } else null
    val waveStroke = remember { Stroke(1.9f, cap = StrokeCap.Round) }

    Canvas(Modifier.size(21.dp)) {
        val side = size.width / 24f
        val rtl = layoutDirection == LayoutDirection.Rtl
        withTransform({
            if (rtl) translate(left = size.width)
            scale(if (rtl) -side else side, side, pivot = Offset.Zero)
        }) {
            drawPath(body, tint)
            fun wave(radius: Float, alpha: Float) {
                if (alpha <= 0f) return
                drawArc(
                    color = tint,
                    startAngle = -54f,
                    sweepAngle = 108f,
                    useCenter = false,
                    topLeft = Offset(12f - radius, 12f - radius),
                    size = Size(radius * 2f, radius * 2f),
                    alpha = alpha,
                    style = waveStroke,
                )
            }

            val time = phase?.value ?: 0f
            val emerging = ((time - .45f) / .55f).coerceIn(0f, 1f)
            // The whole new arc fades in while its radius grows continuously into the inner slot.
            wave(8f * lerp(.39f, .55f, emerging), ((time - .45f) / .24f).coerceIn(0f, 1f))
            wave(8f * lerp(.55f, 1f, time), 1f)
            val release = ((time - .19f) / .26f).coerceIn(0f, 1f)
            val outer = if (time < .19f) lerp(1f, 1.16f, time / .19f) else lerp(1.16f, 1.35f, release)
            wave(8f * outer, 1f - release)
        }
    }
}
