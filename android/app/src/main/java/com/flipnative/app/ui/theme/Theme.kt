package com.flipnative.app.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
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
    val isDark: Boolean,
    // Nintendo DS cartridge physical-object tokens (shared across grid, hero, and launch screens)
    val cartridgeShellTop: Color,
    val cartridgeShellBottom: Color,
    val cartridgeShellEdge: Color,
    val cartridgeLabel: Color,
    val cartridgeLabelBorder: Color,
    val cartridgeText: Color,
    val cartridgeTextDim: Color,
    val cartridgeRimText: Color,
    val cartridgeBadge: Color,
    val cartridgeUnsupportedShellTop: Color,
    val cartridgeUnsupportedShellBottom: Color,
    val cartridgeUnsupportedLabel: Color,
    val cartridgeCoverFallbackTop: Color,
    val cartridgeCoverFallbackBottom: Color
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
    isDark = true,
    cartridgeShellTop = Color(0xFF3B3C46),
    cartridgeShellBottom = Color(0xFF16171C),
    cartridgeShellEdge = Color(0xFF4C4E5B),
    cartridgeLabel = Color(0xFFF5F5F7),
    cartridgeLabelBorder = Color(0xFFD2D2DA),
    cartridgeText = Color(0xFF141418),
    cartridgeTextDim = Color(0xFF6C6C77),
    cartridgeRimText = Color(0xFF9C9DA8),
    cartridgeBadge = Color(0xFFFFFFFF),
    cartridgeUnsupportedShellTop = Color(0xFF1B1C21),
    cartridgeUnsupportedShellBottom = Color(0xFF0B0B0E),
    cartridgeUnsupportedLabel = Color(0xFF24252D),
    cartridgeCoverFallbackTop = Color(0xFF3C4058),
    cartridgeCoverFallbackBottom = Color(0xFF1B1E2C)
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
    isDark = false,
    cartridgeShellTop = Color(0xFF3B3C46),
    cartridgeShellBottom = Color(0xFF16171C),
    cartridgeShellEdge = Color(0xFF4C4E5B),
    cartridgeLabel = Color(0xFFF5F5F7),
    cartridgeLabelBorder = Color(0xFFD2D2DA),
    cartridgeText = Color(0xFF141418),
    cartridgeTextDim = Color(0xFF6C6C77),
    cartridgeRimText = Color(0xFF9C9DA8),
    cartridgeBadge = Color(0xFFFFFFFF),
    cartridgeUnsupportedShellTop = Color(0xFF1B1C21),
    cartridgeUnsupportedShellBottom = Color(0xFF0B0B0E),
    cartridgeUnsupportedLabel = Color(0xFF24252D),
    cartridgeCoverFallbackTop = Color(0xFF3C4058),
    cartridgeCoverFallbackBottom = Color(0xFF1B1E2C)
)

val LocalFlipPalette = staticCompositionLocalOf { DarkFlipPalette }

/**
 * Shared app-wide continuous swirl angle (0..360 deg) driven by one infinite transition
 * mounted at the theme root. Every focused element reads this single continuous phase, so
 * moving focus between cartridges, buttons, or screens never resets or jumps the
 * swirl/breathing animation.
 */
val LocalFlipSwirlAngle = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

@Composable
fun ProvideFlipSwirlClock(content: @Composable () -> Unit) {
    val transition = rememberInfiniteTransition(label = "globalFlipSwirlClock")
    val angleState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "globalSwirlAngle"
    )
    CompositionLocalProvider(LocalFlipSwirlAngle provides angleState) {
        content()
    }
}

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
        ProvideFlipSwirlClock {
            MaterialTheme(
                colorScheme = colorScheme,
                content = content
            )
        }
    }
}
