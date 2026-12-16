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

enum class ThemePreset(val id: String, val label: String, val blurb: String) {
    MONOCHROME("monochrome", "Monochrome", "Pure black & white studio contrast"),
    ICE_BLUE("ice_blue", "Ice Blue", "Frozen glacier blues with crisp frost accents"),
    MIDNIGHT("midnight", "Midnight", "Deep indigo night sky with soft violet light"),
    AURORA("aurora", "Aurora", "Polar teal with a warm emerald spark");

    companion object {
        fun fromId(id: String?): ThemePreset = entries.firstOrNull { it.id == id } ?: MONOCHROME
    }
}

private val MonoDark = FlipPalette(
    bg = Color(0xFF000000), surface = Color(0xFF0D0D10), surfaceElevated = Color(0xFF17171C),
    surfaceVariant = Color(0xFF222229), border = Color(0xFF27272E), borderStrong = Color(0xFF44444F),
    unsupportedBg = Color(0xFF040406), unsupportedBorder = Color(0xFF141418),
    primary = Color(0xFFFFFFFF), onPrimary = Color(0xFF000000), text = Color(0xFFFFFFFF),
    textMuted = Color(0xFFA1A1AA), textDim = Color(0xFF52525B), danger = Color(0xFFEF4444), isDark = true,
    cartridgeShellTop = Color(0xFF3B3C46), cartridgeShellBottom = Color(0xFF16171C), cartridgeShellEdge = Color(0xFF4C4E5B),
    cartridgeLabel = Color(0xFFF5F5F7), cartridgeLabelBorder = Color(0xFFD2D2DA), cartridgeText = Color(0xFF141418),
    cartridgeTextDim = Color(0xFF6C6C77), cartridgeRimText = Color(0xFF9C9DA8), cartridgeBadge = Color(0xFFFFFFFF),
    cartridgeUnsupportedShellTop = Color(0xFF1B1C21), cartridgeUnsupportedShellBottom = Color(0xFF0B0B0E),
    cartridgeUnsupportedLabel = Color(0xFF24252D), cartridgeCoverFallbackTop = Color(0xFF3C4058),
    cartridgeCoverFallbackBottom = Color(0xFF1B1E2C)
)

private val MonoLight = FlipPalette(
    bg = Color(0xFFF6F6F7), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFEEEEF1),
    surfaceVariant = Color(0xFFE4E4E8), border = Color(0xFFDCDCE2), borderStrong = Color(0xFFA1A1AA),
    unsupportedBg = Color(0xFF121215), unsupportedBorder = Color(0xFF242429),
    primary = Color(0xFF09090B), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF09090B),
    textMuted = Color(0xFF52525B), textDim = Color(0xFF7A7A86), danger = Color(0xFFDC2626), isDark = false,
    cartridgeShellTop = Color(0xFF3B3C46), cartridgeShellBottom = Color(0xFF16171C), cartridgeShellEdge = Color(0xFF4C4E5B),
    cartridgeLabel = Color(0xFFF5F5F7), cartridgeLabelBorder = Color(0xFFD2D2DA), cartridgeText = Color(0xFF141418),
    cartridgeTextDim = Color(0xFF6C6C77), cartridgeRimText = Color(0xFF9C9DA8), cartridgeBadge = Color(0xFFFFFFFF),
    cartridgeUnsupportedShellTop = Color(0xFF1B1C21), cartridgeUnsupportedShellBottom = Color(0xFF0B0B0E),
    cartridgeUnsupportedLabel = Color(0xFF24252D), cartridgeCoverFallbackTop = Color(0xFF3C4058),
    cartridgeCoverFallbackBottom = Color(0xFF1B1E2C)
)

private val IceDark = FlipPalette(
    bg = Color(0xFF040A12), surface = Color(0xFF0A1522), surfaceElevated = Color(0xFF102234),
    surfaceVariant = Color(0xFF17304A), border = Color(0xFF1C3A57), borderStrong = Color(0xFF3D76A3),
    unsupportedBg = Color(0xFF03070D), unsupportedBorder = Color(0xFF0C1826),
    primary = Color(0xFF8FDAFF), onPrimary = Color(0xFF021420), text = Color(0xFFECF8FF),
    textMuted = Color(0xFF9DC6E0), textDim = Color(0xFF4E7794), danger = Color(0xFFFF6684), isDark = true,
    cartridgeShellTop = Color(0xFF2C4660), cartridgeShellBottom = Color(0xFF0D1C2C), cartridgeShellEdge = Color(0xFF4B86B4),
    cartridgeLabel = Color(0xFFEAF7FF), cartridgeLabelBorder = Color(0xFFBFE4FA), cartridgeText = Color(0xFF07151F),
    cartridgeTextDim = Color(0xFF4E7994), cartridgeRimText = Color(0xFF9CCCE8), cartridgeBadge = Color(0xFF8FDAFF),
    cartridgeUnsupportedShellTop = Color(0xFF122332), cartridgeUnsupportedShellBottom = Color(0xFF08121D),
    cartridgeUnsupportedLabel = Color(0xFF1B344B), cartridgeCoverFallbackTop = Color(0xFF1E6A96),
    cartridgeCoverFallbackBottom = Color(0xFF0B2B45)
)

private val IceLight = FlipPalette(
    bg = Color(0xFFEDF7FE), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFE2F1FC),
    surfaceVariant = Color(0xFFD4E9F9), border = Color(0xFFC2DDF1), borderStrong = Color(0xFF6DADD8),
    unsupportedBg = Color(0xFF0C1A25), unsupportedBorder = Color(0xFF1B3245),
    primary = Color(0xFF0C7BB8), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF082033),
    textMuted = Color(0xFF3E6B88), textDim = Color(0xFF6B93AD), danger = Color(0xFFD92D58), isDark = false,
    cartridgeShellTop = Color(0xFF2C4660), cartridgeShellBottom = Color(0xFF0D1C2C), cartridgeShellEdge = Color(0xFF4B86B4),
    cartridgeLabel = Color(0xFFEAF7FF), cartridgeLabelBorder = Color(0xFFBFE4FA), cartridgeText = Color(0xFF07151F),
    cartridgeTextDim = Color(0xFF4E7994), cartridgeRimText = Color(0xFF9CCCE8), cartridgeBadge = Color(0xFF0C7BB8),
    cartridgeUnsupportedShellTop = Color(0xFF122332), cartridgeUnsupportedShellBottom = Color(0xFF08121D),
    cartridgeUnsupportedLabel = Color(0xFF1B344B), cartridgeCoverFallbackTop = Color(0xFF1E6A96),
    cartridgeCoverFallbackBottom = Color(0xFF0B2B45)
)

private val MidnightDark = FlipPalette(
    bg = Color(0xFF07060F), surface = Color(0xFF100E1D), surfaceElevated = Color(0xFF19152E),
    surfaceVariant = Color(0xFF241E42), border = Color(0xFF2C2550), borderStrong = Color(0xFF6052B0),
    unsupportedBg = Color(0xFF05040B), unsupportedBorder = Color(0xFF141024),
    primary = Color(0xFFB5A8FF), onPrimary = Color(0xFF120A2E), text = Color(0xFFF2EEFF),
    textMuted = Color(0xFFA79FCB), textDim = Color(0xFF625B84), danger = Color(0xFFF45C7C), isDark = true,
    cartridgeShellTop = Color(0xFF34314F), cartridgeShellBottom = Color(0xFF151226), cartridgeShellEdge = Color(0xFF5A4FA0),
    cartridgeLabel = Color(0xFFF3EFFF), cartridgeLabelBorder = Color(0xFFD3C9FF), cartridgeText = Color(0xFF140F2B),
    cartridgeTextDim = Color(0xFF625B84), cartridgeRimText = Color(0xFFB2A7E8), cartridgeBadge = Color(0xFFB5A8FF),
    cartridgeUnsupportedShellTop = Color(0xFF19152C), cartridgeUnsupportedShellBottom = Color(0xFF0B0917),
    cartridgeUnsupportedLabel = Color(0xFF241E42), cartridgeCoverFallbackTop = Color(0xFF4C3E9C),
    cartridgeCoverFallbackBottom = Color(0xFF1B1638)
)

private val MidnightLight = FlipPalette(
    bg = Color(0xFFF3F0FC), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFE9E4FA),
    surfaceVariant = Color(0xFFDCD4F6), border = Color(0xFFCFC5EF), borderStrong = Color(0xFF8373D2),
    unsupportedBg = Color(0xFF151228), unsupportedBorder = Color(0xFF2A2348),
    primary = Color(0xFF5442B8), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF171224),
    textMuted = Color(0xFF5A5180), textDim = Color(0xFF857DA6), danger = Color(0xFFD83258), isDark = false,
    cartridgeShellTop = Color(0xFF34314F), cartridgeShellBottom = Color(0xFF151226), cartridgeShellEdge = Color(0xFF5A4FA0),
    cartridgeLabel = Color(0xFFF3EFFF), cartridgeLabelBorder = Color(0xFFD3C9FF), cartridgeText = Color(0xFF140F2B),
    cartridgeTextDim = Color(0xFF625B84), cartridgeRimText = Color(0xFFB2A7E8), cartridgeBadge = Color(0xFF5442B8),
    cartridgeUnsupportedShellTop = Color(0xFF19152C), cartridgeUnsupportedShellBottom = Color(0xFF0B0917),
    cartridgeUnsupportedLabel = Color(0xFF241E42), cartridgeCoverFallbackTop = Color(0xFF4C3E9C),
    cartridgeCoverFallbackBottom = Color(0xFF1B1638)
)

private val AuroraDark = FlipPalette(
    bg = Color(0xFF030D0E), surface = Color(0xFF091A1B), surfaceElevated = Color(0xFF102A2B),
    surfaceVariant = Color(0xFF17393A), border = Color(0xFF1D4647), borderStrong = Color(0xFF3C8A87),
    unsupportedBg = Color(0xFF020909), unsupportedBorder = Color(0xFF0A1B1B),
    primary = Color(0xFF6FF2D6), onPrimary = Color(0xFF02201C), text = Color(0xFFE7FFFB),
    textMuted = Color(0xFF97CCC5), textDim = Color(0xFF4D7D78), danger = Color(0xFFFF6B78), isDark = true,
    cartridgeShellTop = Color(0xFF2B4446), cartridgeShellBottom = Color(0xFF0C1D1F), cartridgeShellEdge = Color(0xFF4C9795),
    cartridgeLabel = Color(0xFFEAFFFC), cartridgeLabelBorder = Color(0xFFBBF4EA), cartridgeText = Color(0xFF061C1B),
    cartridgeTextDim = Color(0xFF4D7D78), cartridgeRimText = Color(0xFF95DAD0), cartridgeBadge = Color(0xFF6FF2D6),
    cartridgeUnsupportedShellTop = Color(0xFF102626), cartridgeUnsupportedShellBottom = Color(0xFF071414),
    cartridgeUnsupportedLabel = Color(0xFF1A3B3B), cartridgeCoverFallbackTop = Color(0xFF1F7C78),
    cartridgeCoverFallbackBottom = Color(0xFF0A2F30)
)

private val AuroraLight = FlipPalette(
    bg = Color(0xFFECF9F7), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFDFF4F1),
    surfaceVariant = Color(0xFFCDEBE7), border = Color(0xFFBCE1DC), borderStrong = Color(0xFF5DB5AE),
    unsupportedBg = Color(0xFF0D1E1F), unsupportedBorder = Color(0xFF1E3A3B),
    primary = Color(0xFF0C8F82), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF06201F),
    textMuted = Color(0xFF3E6F6B), textDim = Color(0xFF6C9B97), danger = Color(0xFFD6334C), isDark = false,
    cartridgeShellTop = Color(0xFF2B4446), cartridgeShellBottom = Color(0xFF0C1D1F), cartridgeShellEdge = Color(0xFF4C9795),
    cartridgeLabel = Color(0xFFEAFFFC), cartridgeLabelBorder = Color(0xFFBBF4EA), cartridgeText = Color(0xFF061C1B),
    cartridgeTextDim = Color(0xFF4D7D78), cartridgeRimText = Color(0xFF95DAD0), cartridgeBadge = Color(0xFF0C8F82),
    cartridgeUnsupportedShellTop = Color(0xFF102626), cartridgeUnsupportedShellBottom = Color(0xFF071414),
    cartridgeUnsupportedLabel = Color(0xFF1A3B3B), cartridgeCoverFallbackTop = Color(0xFF1F7C78),
    cartridgeCoverFallbackBottom = Color(0xFF0A2F30)
)

val DarkFlipPalette = MonoDark
val LightFlipPalette = MonoLight

fun paletteFor(preset: ThemePreset, dark: Boolean, highContrast: Boolean = false): FlipPalette {
    val base = when (preset) {
        ThemePreset.MONOCHROME -> if (dark) MonoDark else MonoLight
        ThemePreset.ICE_BLUE -> if (dark) IceDark else IceLight
        ThemePreset.MIDNIGHT -> if (dark) MidnightDark else MidnightLight
        ThemePreset.AURORA -> if (dark) AuroraDark else AuroraLight
    }
    return if (!highContrast) base else base.copy(
        border = base.borderStrong.copy(alpha = 0.75f),
        borderStrong = base.primary.copy(alpha = 0.85f),
        textDim = base.textMuted.copy(alpha = 0.9f)
    )
}

val LocalFlipPalette = staticCompositionLocalOf { DarkFlipPalette }
val LocalFlipReduceMotion = staticCompositionLocalOf { false }

val LocalFlipSwirlAngle = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

@Composable
fun ProvideFlipSwirlClock(content: @Composable () -> Unit) {
    val reduceMotion = LocalFlipReduceMotion.current
    val transition = rememberInfiniteTransition(label = "globalFlipSwirlClock")
    val angleState = transition.animateFloat(
        initialValue = 0f,
        targetValue = if (reduceMotion) 90f else 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (reduceMotion) 60000 else 5200, easing = LinearEasing),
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

// In-game dark overlay aliases remain monochrome so gameplay chrome stays neutral
val FlipBg = MonoDark.bg
val FlipSurface = MonoDark.surface
val FlipSurfaceElevated = MonoDark.surfaceElevated
val FlipSurfaceVariant = MonoDark.surfaceVariant
val FlipBorder = MonoDark.border
val FlipBorderStrong = MonoDark.borderStrong
val FlipPrimary = MonoDark.primary
val FlipSecondary = Color(0xFFD4D4D8)
val FlipRed = MonoDark.danger
val FlipText = MonoDark.text
val FlipTextMuted = MonoDark.textMuted
val FlipTextDim = MonoDark.textDim

@Composable
fun FlipNativeTheme(
    darkTheme: Boolean = true,
    themePreset: ThemePreset = ThemePreset.MONOCHROME,
    highContrastBorders: Boolean = false,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = paletteFor(themePreset, darkTheme, highContrastBorders)
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.primary, onPrimary = palette.onPrimary, secondary = palette.textMuted,
            onSecondary = palette.onPrimary, background = palette.bg, onBackground = palette.text,
            surface = palette.surface, onSurface = palette.text, surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textMuted, outline = palette.border, error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.primary, onPrimary = palette.onPrimary, secondary = palette.textMuted,
            onSecondary = palette.onPrimary, background = palette.bg, onBackground = palette.text,
            surface = palette.surface, onSurface = palette.text, surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textMuted, outline = palette.border, error = palette.danger
        )
    }
    CompositionLocalProvider(
        LocalFlipPalette provides palette,
        LocalFlipReduceMotion provides reduceMotion
    ) {
        ProvideFlipSwirlClock {
            MaterialTheme(colorScheme = colorScheme, content = content)
        }
    }
}
