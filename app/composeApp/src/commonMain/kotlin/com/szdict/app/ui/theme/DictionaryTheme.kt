package com.szdict.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import com.szdict.core.api.DictMode
import com.szdict.core.api.ThemeMode
import androidx.compose.runtime.staticCompositionLocalOf

private fun schemeFrom(palette: DictionaryPalette, dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        primaryContainer = palette.accentSoft,
        onPrimaryContainer = palette.accent,
        secondary = palette.indigoGray,
        tertiary = palette.tones[2],
        background = palette.bg,
        onBackground = palette.fg,
        surface = palette.panel,
        onSurface = palette.fg,
        surfaceVariant = palette.bgSoft,
        onSurfaceVariant = palette.muted,
        outline = palette.border,
        outlineVariant = palette.border
    )
} else {
    lightColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        primaryContainer = palette.accentSoft,
        onPrimaryContainer = palette.accent,
        secondary = palette.indigoGray,
        tertiary = palette.tones[2],
        background = palette.bg,
        onBackground = palette.fg,
        surface = palette.panel,
        onSurface = palette.fg,
        surfaceVariant = palette.bgSoft,
        onSurfaceVariant = palette.muted,
        outline = palette.border,
        outlineVariant = palette.border
    )
}

private val dictionaryShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionaryTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    mode: DictMode = DictMode.MANDARIN,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val base = if (dark) DarkDictionaryPalette else LightDictionaryPalette
    val palette = if (mode == DictMode.CANTONESE) base.forCantonese(dark) else base
    val family = appFontFamily()
    val typography = remember(family) { appTypography(family) }
    PaletteTheme(palette, dark, typography, content)
}

/** [content] in the colours of [palette], in the app's shapes and type. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PaletteTheme(palette: DictionaryPalette, dark: Boolean, typography: Typography, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDictionaryPalette provides palette, LocalIsDark provides dark) {
        MaterialTheme(
            colorScheme = remember(palette, dark) { schemeFrom(palette, dark) },
            shapes = dictionaryShapes,
            typography = typography,
            content = {
                // Ripples are tinted from LocalContentColor, which is black outside a Surface: rows on the
                // page background rippled white-ish in dark. Content colour is the foreground; dark ripples are low alpha.
                CompositionLocalProvider(
                    LocalContentColor provides palette.fg,
                    // Never null: a null configuration switches ripples off altogether.
                    LocalRippleConfiguration provides if (dark) DarkRippleConfiguration else LightRippleConfiguration,
                    content = content,
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private val DarkRippleConfiguration = RippleConfiguration(
    rippleAlpha = RippleAlpha(draggedAlpha = 0.10f, focusedAlpha = 0.08f, hoveredAlpha = 0.05f, pressedAlpha = 0.08f),
)

@OptIn(ExperimentalMaterial3Api::class)
private val LightRippleConfiguration = RippleConfiguration()

val LocalIsDark = staticCompositionLocalOf { false }
