package com.szdict.app.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.szdict.core.api.BookLook
import com.szdict.core.api.BookPage
import com.szdict.core.api.PageColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin

private class PageColors(val bg: Long, val soft: Long, val panel: Long, val fg: Long, val muted: Long, val border: Long, val accent: Long)

/** Light and dark; paper is the app's own palette, and the custom page is made in [customColors]. */
private val Pages: Map<BookPage, Pair<PageColors, PageColors>> = mapOf(
    BookPage.WHITE to (
        PageColors(0xFFFFFFFF, 0xFFF3F3F3, 0xFFFFFFFF, 0xFF1B1B1B, 0xFF666666, 0xFFDCDCDC, accent = 0xFF1F5FA8) to
            PageColors(0xFF000000, 0xFF1A1A1A, 0xFF121212, 0xFFD9D7D3, 0xFF9A9893, 0xFF333333, accent = 0xFF7FB0E8)
        ),
    BookPage.SEPIA to (
        PageColors(0xFFF3E6CB, 0xFFE9D9B8, 0xFFF9EFDB, 0xFF3A2C1B, 0xFF6F5B40, 0xFFD6C39C, accent = 0xFF8A4B1F) to
            PageColors(0xFF2A2016, 0xFF382B1E, 0xFF32271B, 0xFFE0CDAB, 0xFFB09B78, 0xFF4E3E2B, accent = 0xFFD9A066)
        ),
    BookPage.GREEN to (
        PageColors(0xFFDDE9D3, 0xFFCEDDC3, 0xFFE8F1E0, 0xFF1F2C1D, 0xFF52634C, 0xFFB9CCAC, accent = 0xFF2E6B3A) to
            PageColors(0xFF151E15, 0xFF212D20, 0xFF1B261B, 0xFFCBDAC5, 0xFF93A68D, 0xFF35452F, accent = 0xFF8CC598)
        ),
)

/**
 * The app's palette on the page colour [look] (SET-040): its own surfaces and accent, and the tone and HSK colours darkened or
 * lightened as far as they need to be read on them (GLB-086).
 */
internal fun DictionaryPalette.onPage(look: BookLook, dark: Boolean): DictionaryPalette {
    val p = if (look.page == BookPage.CUSTOM) customColors(look.custom, dark) else Pages[look.page]?.let { if (dark) it.second else it.first } ?: return this
    val bg = Color(p.bg)
    val soft = Color(p.soft)
    val panel = Color(p.panel)
    val accentSoft = lerp(panel, Color(p.accent), if (dark) 0.16f else 0.12f)
    val highlight = lerp(bg, Color(0xFFE0A020), if (dark) 0.15f else 0.22f)
    val surfaces = listOf(bg, soft, panel, accentSoft, highlight)
    val end = if (dark) Color.White else Color.Black
    fun readable(color: Color): Color = (0..50).firstNotNullOfOrNull { step -> lerp(color, end, step / 50f).takeIf { c -> surfaces.all { contrast(c, it) >= 4.55f } } } ?: end
    return copy(
        bg = bg, bgSoft = soft, panel = panel, fg = Color(p.fg), muted = readable(Color(p.muted)), border = Color(p.border),
        accent = readable(Color(p.accent)), accentSoft = accentSoft, hlBg = highlight, indigoGray = readable(indigoGray),
        onAccent = if (dark) Color(0xFF14110D) else Color.White,
        tones = tones.map(::readable), hskColors = hskColors.map(::readable), hskTints = hskColors.map { lerp(panel, it, 0.1f) },
    )
}

/**
 * SET-045: a light or a dark page from the user's one choice. Built in OKLCH, where the same lightness looks equally light in
 * every hue, on the lightness and colourfulness of the pages above.
 */
private fun customColors(color: PageColor, dark: Boolean): PageColors {
    val much = color.strength / 100f
    val far = color.contrast / 100f
    fun tone(lightness: Float, chroma: Float) = oklch(lightness, chroma, color.hue.toFloat())
    return if (dark) {
        val page = 0.32f - 0.24f * far
        val c = 0.05f * much
        PageColors(tone(page, c), tone(page + 0.05f, c * 1.1f), tone(page + 0.03f, c * 1.05f), tone(0.87f, 0.04f * much), tone(0.7f, 0.04f * much), tone(page + 0.12f, c * 1.2f), accent = tone(0.76f, 0.04f + 0.08f * much))
    } else {
        val page = 0.86f + 0.13f * far
        val c = 0.075f * much
        PageColors(tone(page, c), tone(page - 0.035f, c * 1.15f), tone(page + (1f - page) * 0.4f, c * 0.7f), tone(0.27f, 0.035f * much), tone(0.48f, 0.04f * much), tone(page - 0.1f, c * 1.2f), accent = tone(0.46f, 0.04f + 0.09f * much))
    }
}

/** sRGB (0xAARRGGBB) of an OKLCH colour; one that no screen shows loses colour, never its lightness or hue. */
internal fun oklch(lightness: Float, chroma: Float, hue: Float): Long {
    val angle = hue * PI.toFloat() / 180f
    fun rgb(c: Float): FloatArray {
        val a = c * cos(angle)
        val b = c * sin(angle)
        fun cube(x: Float) = x * x * x
        val l = cube(lightness + 0.3963377774f * a + 0.2158037573f * b)
        val m = cube(lightness - 0.1055613458f * a - 0.0638541728f * b)
        val s = cube(lightness - 0.0894841775f * a - 1.2914855480f * b)
        return floatArrayOf(
            4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s,
            -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s,
            -0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s,
        )
    }
    var least = 0f
    var most = chroma
    if (rgb(chroma).any { it !in -0.0005f..1.0005f }) repeat(12) { ((least + most) / 2).let { c -> if (rgb(c).all { it in -0.0005f..1.0005f }) least = c else most = c } } else least = chroma
    return rgb(least).fold(0xFFL) { out, x ->
        val v = x.coerceIn(0f, 1f)
        (out shl 8) or ((if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f) * 255f).roundToLong()
    }
}

private fun contrast(a: Color, b: Color): Float {
    val (x, y) = a.luminance() to b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** Draws [content] in the colours of the page colour [look]; null keeps the app's. */
@Composable
internal fun BookPageTheme(look: BookLook?, content: @Composable () -> Unit) {
    val app = LocalDictionaryPalette.current
    val dark = LocalIsDark.current
    PaletteTheme(remember(app, look, dark) { if (look == null) app else app.onPage(look, dark) }, dark, MaterialTheme.typography, content)
}

/** This palette, and on its way there from the one before: every colour blends. At once with reduced motion. */
@Composable
internal fun DictionaryPalette.blended(still: Boolean): DictionaryPalette {
    val target = this
    if (still) return target
    val progress = remember { Animatable(1f) }
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        // A choice during a running blend goes on from the colours on screen.
        from = from.towards(to, progress.value)
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, BlendSpec)
    }
    return if (progress.value >= 1f) to else from.towards(to, progress.value)
}

/** As long as the fade of the page behind it (GLB-069), and as gentle at both ends. */
internal val BlendSpec: TweenSpec<Float> = tween(400, easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f))

internal fun DictionaryPalette.towards(other: DictionaryPalette, part: Float): DictionaryPalette {
    if (part <= 0f) return this
    if (part >= 1f) return other
    fun mix(a: Color, b: Color) = lerp(a, b, part)
    // Mandarin and Cantonese have different numbers of tones.
    fun mix(a: List<Color>, b: List<Color>) = if (a.size == b.size) a.zip(b) { x, y -> mix(x, y) } else b
    return DictionaryPalette(
        bg = mix(bg, other.bg), bgSoft = mix(bgSoft, other.bgSoft), panel = mix(panel, other.panel), fg = mix(fg, other.fg),
        muted = mix(muted, other.muted), border = mix(border, other.border), accent = mix(accent, other.accent),
        accentSoft = mix(accentSoft, other.accentSoft), hlBg = mix(hlBg, other.hlBg), indigoGray = mix(indigoGray, other.indigoGray),
        onAccent = mix(onAccent, other.onAccent), tones = mix(tones, other.tones), hskColors = mix(hskColors, other.hskColors),
        hskTints = mix(hskTints, other.hskTints), segA = mix(segA, other.segA), segB = mix(segB, other.segB),
    )
}

/**
 * Lets a sheet blend into new colours. A sheet has a window of its own, which the picture of [AppearanceFade] does not cover;
 * where it is part of the page ([inPage]) the picture does it all.
 */
@Composable
internal fun BlendingTheme(inPage: Boolean, still: Boolean, content: @Composable () -> Unit) =
    PaletteTheme(LocalDictionaryPalette.current.blended(still || inPage), LocalIsDark.current, MaterialTheme.typography, content)
