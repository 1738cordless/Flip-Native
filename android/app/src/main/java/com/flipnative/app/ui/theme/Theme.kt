package com.flipnative.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class FlipPalette(
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceVariant: Color,
    val border: Color,
    val borderStrong: Color,
    val unsupportedBg: Color,
    val unsupportedBorder: Color,
    val primary: Color,
    val onPrimary: Color,
    val text: Color,
    val textMuted: Color,
    val textDim: Color,
    val danger: Color,
    val isDark: Boolean
)

val DarkFlipPalette = FlipPalette(
    bg = Color(0xFF000000),
    surface = Color(0xFF0D0D10),
    surfaceElevated = Color(0xFF17171C),
    surfaceVariant = Color(0xFF222229),
    border = Color(0xFF27272E),
    borderStrong = Color(0xFF44444F),
    unsupportedBg = Color(0xFF040406),
    unsupportedBorder = Color(0xFF141418),
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF000000),
    text = Color(0xFFFFFFFF),
    textMuted = Color(0xFFA1A1AA),
    textDim = Color(0xFF52525B),
    danger = Color(0xFFEF4444),
    isDark = true
)

val LightFlipPalette = FlipPalette(
    bg = Color(0xFFF6F6F7),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEEEEF1),
    surfaceVariant = Color(0xFFE4E4E8),
    border = Color(0xFFDCDCE2),
    borderStrong = Color(0xFFA1A1AA),
    unsupportedBg = Color(0xFF121215),
    unsupportedBorder = Color(0xFF242429),
    primary = Color(0xFF09090B),
    onPrimary = Color(0xFFFFFFFF),
    text = Color(0xFF09090B),
    textMuted = Color(0xFF52525B),
    textDim = Color(0xFF8E8E98),
    danger = Color(0xFFDC2626),
    isDark = false
)

val LocalFlipPalette = staticCompositionLocalOf { DarkFlipPalette }

object FlipColors {
    val current: FlipPalette
        @Composable get() = LocalFlipPalette.current
}

// Convenience top-level aliases kept for in-game dark overlay compatibility
val FlipBg = DarkFlipPalette.bg
val FlipSurface = DarkFlipPalette.surface
val FlipSurfaceElevated = DarkFlipPalette.surfaceElevated
val FlipSurfaceVariant = DarkFlipPalette.surfaceVariant
val FlipBorder = DarkFlipPalette.border
val FlipBorderStrong = DarkFlipPalette.borderStrong
val FlipPrimary = DarkFlipPalette.primary
val FlipSecondary = Color(0xFFD4D4D8)
val FlipRed = DarkFlipPalette.danger
val FlipText = DarkFlipPalette.text
val FlipTextMuted = DarkFlipPalette.textMuted
val FlipTextDim = DarkFlipPalette.textDim

@Composable
fun FlipNativeTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkFlipPalette else LightFlipPalette
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.textMuted,
            onSecondary = palette.onPrimary,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textMuted,
            outline = palette.border,
            error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.textMuted,
            onSecondary = palette.onPrimary,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textMuted,
            outline = palette.border,
            error = palette.danger
        )
    }

    CompositionLocalProvider(LocalFlipPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
