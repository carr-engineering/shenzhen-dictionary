package com.szdict.app.feature.pronunciation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import com.szdict.app.ui.theme.DictionaryPalette
import com.szdict.app.ui.theme.LocalDictionaryPalette

/** The colours of the mouth, for a light and a dark page: a cut through a head as in a biology book, without a skin colour. */
internal class MouthColors(
    line: Long, top: Long, skin: Long, throat: Long, dark: Long, vault: Long, near: Long, tooth: Long, gum: Long, tongue: Long, shine: Long, lip: Long, stream: Long, breath: Long, ground: Long,
) {
    /** Behind the head. */
    val ground = Color(ground)
    private val pale = Color(near)
    private val deep = Color(dark)
    private val inks: Map<MouthInk, Color> = mapOf(
        MouthInk.SKIN to Color(skin), MouthInk.THROAT to Color(throat), MouthInk.DARK to deep, MouthInk.LIP_FAR to lerp(Color(lip), deep, .35f), MouthInk.VAULT to Color(vault), MouthInk.VAULT_LOW to Color(vault),
        MouthInk.CHEEK to lerp(Color(vault), deep, .4f), MouthInk.GAP to lerp(Color(vault), deep, .45f), MouthInk.COLLAR to lerp(Color(vault), Color(gum), .45f), MouthInk.LIP to Color(lip), MouthInk.LINE to Color(line),
        MouthInk.TOOTH to Color(tooth), MouthInk.GUM to Color(gum), MouthInk.TONGUE to Color(tongue), MouthInk.SHINE to Color(shine), MouthInk.TOP to Color(top), MouthInk.STREAM to Color(stream), MouthInk.BREATH to Color(breath),
    )

    /** The teeth get darker towards the back of the mouth, and each has a side in the shade. */
    private val crowns = List(6) { lerp(pale, deep, .05f + it * .065f) }
    private val shades = List(6) { lerp(pale, deep, .15f + it * .07f) }

    fun of(layer: MouthLayer): Color = when (layer.ink) {
        MouthInk.CROWN -> crowns[layer.back]
        MouthInk.SHADE -> shades[layer.back]
        else -> inks.getValue(layer.ink)
    }
}

private val LightMouth = MouthColors(
    line = 0xFF8C806B, top = 0xFF8F3F33, skin = 0xFFDCD2C0, throat = 0xFF9C8175, dark = 0xFF4F322D, vault = 0xFFA06B60, near = 0xFFF8F3E9, tooth = 0xFFFFFFFF,
    gum = 0xFFCFA497, tongue = 0xFFC66F60, shine = 0xFFE0A093, lip = 0xFFB5695C, stream = 0xFFCDE9FF, breath = 0xFF2F7DC0, ground = 0xFFF6F2EA,
)
private val DarkMouth = MouthColors(
    line = 0xFFA98F7C, top = 0xFFEFA095, skin = 0xFF5E4D41, throat = 0xFF3A2422, dark = 0xFF1A0D0C, vault = 0xFF6E3D39, near = 0xFFDDD4C5, tooth = 0xFFF5EFE4,
    gum = 0xFF96625A, tongue = 0xFFC7605C, shine = 0xFFE39A92, lip = 0xFFB0605A, stream = 0xFF9CCBEE, breath = 0xFF7DB6E6, ground = 0xFF211C16,
)

internal val DictionaryPalette.isDark: Boolean get() = bg.red + bg.green + bg.blue < 1.5f
internal val DictionaryPalette.mouth: MouthColors get() = if (isDark) DarkMouth else LightMouth

/** What is in view of the drawing: from the nose to the chin and the throat, with room for the air in front of the lips. */
private const val LEFT = -66f
private const val TOP = 78f
private const val WIDE = 416f
private const val HIGH = 246f

/** The mouth from the side, all of it in view, at the right end of a wide picture. [moment] is read while drawing, so a moving mouth recomposes nothing. */
@Composable
internal fun MouthView(moment: () -> MouthMoment, modifier: Modifier = Modifier) {
    val colors = LocalDictionaryPalette.current.mouth
    Canvas(modifier.clipToBounds().background(colors.ground)) {
        val zoom = minOf(size.width / WIDE, size.height / HIGH)
        withTransform({
            translate(size.width - (LEFT + WIDE) * zoom, (size.height - HIGH * zoom) / 2 - TOP * zoom)
            scale(zoom, zoom, Offset.Zero)
        }) {
            for (layer in mouthLayers(moment())) {
                val path = layer.shape.path()
                if (layer.width == 0f) drawPath(path, colors.of(layer), layer.alpha)
                else drawPath(path, colors.of(layer), layer.alpha, Stroke(layer.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
