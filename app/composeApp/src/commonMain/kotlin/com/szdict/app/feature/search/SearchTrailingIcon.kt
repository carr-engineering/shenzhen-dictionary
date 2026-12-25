package com.szdict.app.feature.search

import com.szdict.app.ui.kit.moveTo
import com.szdict.app.ui.kit.LocalReduceMotion
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.szdict.app.ui.kit.IconMotionEase
import com.szdict.app.ui.theme.LocalDictionaryPalette

private const val QuarterTurnMillis = 280
private val PasteExitEase = CubicBezierEasing(.42f, 0f, 1f, 1f)

/** Advances to the next shape clockwise. Edits during a turn are reflected when it settles. */
@Composable
internal fun SearchTrailingIcon(clear: Boolean, label: String) {
    val palette = LocalDictionaryPalette.current
    val shown = if (clear) 1f else 0f
    val turn = remember { Animatable(shown) }
    val reduceMotion by rememberUpdatedState(LocalReduceMotion.current)
    val latest by rememberUpdatedState(shown)
    LaunchedEffect(turn) {
        snapshotFlow { latest }.collect { target ->
            if (turn.value != target) {
                turn.moveTo(turn.value + 1f, reduceMotion, tween(QuarterTurnMillis, easing = LinearEasing))
                turn.snapTo(target)
            }
        }
    }
    Box(Modifier.size(22.dp).semantics { contentDescription = label }) {
        Icon(
            Icons.Rounded.ContentPaste, null,
            Modifier.matchParentSize().graphicsLayer { clockwise(turn.value, isClearGlyph = false) },
            tint = palette.accent,
        )
        Icon(
            Icons.Rounded.Close, null,
            Modifier.matchParentSize().graphicsLayer { clockwise(turn.value, isClearGlyph = true) },
            tint = palette.muted,
        )
    }
}

private fun GraphicsLayerScope.clockwise(turn: Float, isClearGlyph: Boolean) {
    val stop = turn.toInt()
    val elapsed = (turn - stop) * QuarterTurnMillis
    val entering = (stop % 2 == 1) != isClearGlyph
    if (entering) {
        val progress = IconMotionEase.transform(((elapsed - 90f) / 190f).coerceIn(0f, 1f))
        rotationZ = lerp(-45f, 0f, progress)
        alpha = progress
        scaleX = lerp(.64f, 1f, progress)
    } else {
        val progress = PasteExitEase.transform((elapsed / 160f).coerceIn(0f, 1f))
        rotationZ = 45f * progress
        alpha = 1f - progress
        scaleX = lerp(1f, .64f, progress)
    }
    scaleY = scaleX
}
