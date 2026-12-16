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
    AURORA("aurora", "Aurora", "Polar teal with a warm emerald spark"),
    EMBER("ember", "Ember", "Warm charcoal with glowing amber light"),
    ORCHID("orchid", "Orchid", "Deep plum with luminous orchid highlights");

    companion object {
        fun fromId(id: String?): ThemePreset = entries.firstOrNull { it.id == id } ?: MONOCHROME
    }
}

private val MonoDark = FlipPalette(
    bg = Color(0xFF050506), surface = Color(0xFF0E0E11), surfaceElevated = Color(0xFF17171C),
    surfaceVariant = Color(0xFF212128), border = Color(0xFF26262E), borderStrong = Color(0xFF4A4A57),
    unsupportedBg = Color(0xFF040406), unsupportedBorder = Color(0xFF141418),
    primary = Color(0xFFF7F7FA), onPrimary = Color(0xFF09090B), text = Color(0xFFFAFAFC),
    textMuted = Color(0xFFA6A6B2), textDim = Color(0xFF7B7B8B), danger = Color(0xFFF05A67), isDark = true,
    cartridgeShellTop = Color(0xFF3B3C46), cartridgeShellBottom = Color(0xFF16171C), cartridgeShellEdge = Color(0xFF4C4E5B),
    cartridgeLabel = Color(0xFFF5F5F7), cartridgeLabelBorder = Color(0xFFD2D2DA), cartridgeText = Color(0xFF141418),
    cartridgeTextDim = Color(0xFF6C6C77), cartridgeRimText = Color(0xFF9C9DA8), cartridgeBadge = Color(0xFFFFFFFF),
    cartridgeUnsupportedShellTop = Color(0xFF1B1C21), cartridgeUnsupportedShellBottom = Color(0xFF0B0B0E),
    cartridgeUnsupportedLabel = Color(0xFF24252D), cartridgeCoverFallbackTop = Color(0xFF3C4058),
    cartridgeCoverFallbackBottom = Color(0xFF1B1E2C)
)

private val MonoLight = FlipPalette(
    bg = Color(0xFFF5F5F7), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFECECF0),
    surfaceVariant = Color(0xFFE1E1E7), border = Color(0xFFD7D7DF), borderStrong = Color(0xFF9E9EAC),
    unsupportedBg = Color(0xFF121215), unsupportedBorder = Color(0xFF242429),
    primary = Color(0xFF101014), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF0B0B0F),
    textMuted = Color(0xFF555564), textDim = Color(0xFF6F6F7D), danger = Color(0xFFD3384A), isDark = false,
    cartridgeShellTop = Color(0xFF3B3C46), cartridgeShellBottom = Color(0xFF16171C), cartridgeShellEdge = Color(0xFF4C4E5B),
    cartridgeLabel = Color(0xFFF5F5F7), cartridgeLabelBorder = Color(0xFFD2D2DA), cartridgeText = Color(0xFF141418),
    cartridgeTextDim = Color(0xFF6C6C77), cartridgeRimText = Color(0xFF9C9DA8), cartridgeBadge = Color(0xFFFFFFFF),
    cartridgeUnsupportedShellTop = Color(0xFF1B1C21), cartridgeUnsupportedShellBottom = Color(0xFF0B0B0E),
    cartridgeUnsupportedLabel = Color(0xFF24252D), cartridgeCoverFallbackTop = Color(0xFF3C4058),
    cartridgeCoverFallbackBottom = Color(0xFF1B1E2C)
)

// Ice Blue: frosted glacier palette — deep blue-slate, pale ice accent, quiet steel borders
private val IceDark = FlipPalette(
    bg = Color(0xFF050A11), surface = Color(0xFF0A121D), surfaceElevated = Color(0xFF101C2B),
    surfaceVariant = Color(0xFF17293D), border = Color(0xFF1F354B), borderStrong = Color(0xFF456A88),
    unsupportedBg = Color(0xFF03070C), unsupportedBorder = Color(0xFF0B1522),
    primary = Color(0xFFB9E0F5), onPrimary = Color(0xFF06141F), text = Color(0xFFEEF6FC),
    textMuted = Color(0xFF9FB8CC), textDim = Color(0xFF648199), danger = Color(0xFFE56B7A), isDark = true,
    cartridgeShellTop = Color(0xFF273F55), cartridgeShellBottom = Color(0xFF0B1723), cartridgeShellEdge = Color(0xFF4B7594),
    cartridgeLabel = Color(0xFFEAF4FB), cartridgeLabelBorder = Color(0xFFBED9EC), cartridgeText = Color(0xFF081722),
    cartridgeTextDim = Color(0xFF53758D), cartridgeRimText = Color(0xFF9EBFD6), cartridgeBadge = Color(0xFFB9E0F5),
    cartridgeUnsupportedShellTop = Color(0xFF102030), cartridgeUnsupportedShellBottom = Color(0xFF07111B),
    cartridgeUnsupportedLabel = Color(0xFF1A3044), cartridgeCoverFallbackTop = Color(0xFF235A7C),
    cartridgeCoverFallbackBottom = Color(0xFF0A2438)
)

private val IceLight = FlipPalette(
    bg = Color(0xFFEEF5FA), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFE3EEF7),
    surfaceVariant = Color(0xFFD5E5F2), border = Color(0xFFC2D7E7), borderStrong = Color(0xFF7FA3BF),
    unsupportedBg = Color(0xFF0C1A25), unsupportedBorder = Color(0xFF1B3245),
    primary = Color(0xFF1F6C9E), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF0C2133),
    textMuted = Color(0xFF44657D), textDim = Color(0xFF567287), danger = Color(0xFFC93A52), isDark = false,
    cartridgeShellTop = Color(0xFF273F55), cartridgeShellBottom = Color(0xFF0B1723), cartridgeShellEdge = Color(0xFF4B7594),
    cartridgeLabel = Color(0xFFEAF4FB), cartridgeLabelBorder = Color(0xFFBED9EC), cartridgeText = Color(0xFF081722),
    cartridgeTextDim = Color(0xFF53758D), cartridgeRimText = Color(0xFF9EBFD6), cartridgeBadge = Color(0xFF1F6C9E),
    cartridgeUnsupportedShellTop = Color(0xFF102030), cartridgeUnsupportedShellBottom = Color(0xFF07111B),
    cartridgeUnsupportedLabel = Color(0xFF1A3044), cartridgeCoverFallbackTop = Color(0xFF235A7C),
    cartridgeCoverFallbackBottom = Color(0xFF0A2438)
)

// Midnight: ink-blue night with a soft periwinkle accent
private val MidnightDark = FlipPalette(
    bg = Color(0xFF06070D), surface = Color(0xFF0C0F1A), surfaceElevated = Color(0xFF141A2B),
    surfaceVariant = Color(0xFF1C253C), border = Color(0xFF26314C), borderStrong = Color(0xFF556A9E),
    unsupportedBg = Color(0xFF04050A), unsupportedBorder = Color(0xFF101525),
    primary = Color(0xFFB4C2FF), onPrimary = Color(0xFF0C1230), text = Color(0xFFF0F2FF),
    textMuted = Color(0xFF9DA7C8), textDim = Color(0xFF707C9E), danger = Color(0xFFE86A82), isDark = true,
    cartridgeShellTop = Color(0xFF2E3654), cartridgeShellBottom = Color(0xFF12172A), cartridgeShellEdge = Color(0xFF5469A3),
    cartridgeLabel = Color(0xFFEEF0FF), cartridgeLabelBorder = Color(0xFFC8CEFA), cartridgeText = Color(0xFF0F142C),
    cartridgeTextDim = Color(0xFF586288), cartridgeRimText = Color(0xFFA6B1E3), cartridgeBadge = Color(0xFFB4C2FF),
    cartridgeUnsupportedShellTop = Color(0xFF171C30), cartridgeUnsupportedShellBottom = Color(0xFF090C17),
    cartridgeUnsupportedLabel = Color(0xFF212A47), cartridgeCoverFallbackTop = Color(0xFF3F4B94),
    cartridgeCoverFallbackBottom = Color(0xFF171C3B)
)

private val MidnightLight = FlipPalette(
    bg = Color(0xFFF1F3FB), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFE6EAF7),
    surfaceVariant = Color(0xFFD9DFF1), border = Color(0xFFC8D0E7), borderStrong = Color(0xFF7D8DC2),
    unsupportedBg = Color(0xFF12152A), unsupportedBorder = Color(0xFF272C4A),
    primary = Color(0xFF3D55B8), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF10152B),
    textMuted = Color(0xFF4B577C), textDim = Color(0xFF606E93), danger = Color(0xFFC93355), isDark = false,
    cartridgeShellTop = Color(0xFF2E3654), cartridgeShellBottom = Color(0xFF12172A), cartridgeShellEdge = Color(0xFF5469A3),
    cartridgeLabel = Color(0xFFEEF0FF), cartridgeLabelBorder = Color(0xFFC8CEFA), cartridgeText = Color(0xFF0F142C),
    cartridgeTextDim = Color(0xFF586288), cartridgeRimText = Color(0xFFA6B1E3), cartridgeBadge = Color(0xFF3D55B8),
    cartridgeUnsupportedShellTop = Color(0xFF171C30), cartridgeUnsupportedShellBottom = Color(0xFF090C17),
    cartridgeUnsupportedLabel = Color(0xFF212A47), cartridgeCoverFallbackTop = Color(0xFF3F4B94),
    cartridgeCoverFallbackBottom = Color(0xFF171C3B)
)

// Aurora: quiet polar teal with a refined mint accent
private val AuroraDark = FlipPalette(
    bg = Color(0xFF050C0D), surface = Color(0xFF0A1618), surfaceElevated = Color(0xFF102224),
    surfaceVariant = Color(0xFF173033), border = Color(0xFF1F3D40), borderStrong = Color(0xFF3F7C78),
    unsupportedBg = Color(0xFF030A0A), unsupportedBorder = Color(0xFF0A1A1B),
    primary = Color(0xFF93E6CF), onPrimary = Color(0xFF041B18), text = Color(0xFFECF9F6),
    textMuted = Color(0xFF98C3BC), textDim = Color(0xFF5D8781), danger = Color(0xFFE76C74), isDark = true,
    cartridgeShellTop = Color(0xFF294144), cartridgeShellBottom = Color(0xFF0B1A1C), cartridgeShellEdge = Color(0xFF4B8681),
    cartridgeLabel = Color(0xFFEBF8F5), cartridgeLabelBorder = Color(0xFFBFE6DE), cartridgeText = Color(0xFF071B19),
    cartridgeTextDim = Color(0xFF527B75), cartridgeRimText = Color(0xFF9BCFC6), cartridgeBadge = Color(0xFF93E6CF),
    cartridgeUnsupportedShellTop = Color(0xFF102324), cartridgeUnsupportedShellBottom = Color(0xFF071313),
    cartridgeUnsupportedLabel = Color(0xFF1A3738), cartridgeCoverFallbackTop = Color(0xFF1F6B66),
    cartridgeCoverFallbackBottom = Color(0xFF0A2A2A)
)

private val AuroraLight = FlipPalette(
    bg = Color(0xFFF0F8F6), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFE3F1EE),
    surfaceVariant = Color(0xFFD5E9E5), border = Color(0xFFC2DDD8), borderStrong = Color(0xFF77ABA4),
    unsupportedBg = Color(0xFF0D1E1F), unsupportedBorder = Color(0xFF1E3A3B),
    primary = Color(0xFF167A6E), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF0B211F),
    textMuted = Color(0xFF456E69), textDim = Color(0xFF567772), danger = Color(0xFFC73A4D), isDark = false,
    cartridgeShellTop = Color(0xFF294144), cartridgeShellBottom = Color(0xFF0B1A1C), cartridgeShellEdge = Color(0xFF4B8681),
    cartridgeLabel = Color(0xFFEBF8F5), cartridgeLabelBorder = Color(0xFFBFE6DE), cartridgeText = Color(0xFF071B19),
    cartridgeTextDim = Color(0xFF527B75), cartridgeRimText = Color(0xFF9BCFC6), cartridgeBadge = Color(0xFF167A6E),
    cartridgeUnsupportedShellTop = Color(0xFF102324), cartridgeUnsupportedShellBottom = Color(0xFF071313),
    cartridgeUnsupportedLabel = Color(0xFF1A3738), cartridgeCoverFallbackTop = Color(0xFF1F6B66),
    cartridgeCoverFallbackBottom = Color(0xFF0A2A2A)
)

// Ember: warm charcoal and glowing amber accents
private val EmberDark = FlipPalette(
    bg = Color(0xFF0E0907), surface = Color(0xFF17100C), surfaceElevated = Color(0xFF221712),
    surfaceVariant = Color(0xFF2E1F18), border = Color(0xFF3A261C), borderStrong = Color(0xFF8A5A3C),
    unsupportedBg = Color(0xFF090605), unsupportedBorder = Color(0xFF1D130E),
    primary = Color(0xFFFFB070), onPrimary = Color(0xFF2A1404), text = Color(0xFFFFF5ED),
    textMuted = Color(0xFFD2B5A3), textDim = Color(0xFF9E7E6A), danger = Color(0xFFFF6B6B), isDark = true,
    cartridgeShellTop = Color(0xFF4A3930), cartridgeShellBottom = Color(0xFF1C120D), cartridgeShellEdge = Color(0xFF7C5A45),
    cartridgeLabel = Color(0xFFFFF3E8), cartridgeLabelBorder = Color(0xFFF2D4BB), cartridgeText = Color(0xFF2A1404),
    cartridgeTextDim = Color(0xFF8A6A55), cartridgeRimText = Color(0xFFD7B29A), cartridgeBadge = Color(0xFFFFB070),
    cartridgeUnsupportedShellTop = Color(0xFF2A1E17), cartridgeUnsupportedShellBottom = Color(0xFF120B08),
    cartridgeUnsupportedLabel = Color(0xFF33241B), cartridgeCoverFallbackTop = Color(0xFF8A4E2B),
    cartridgeCoverFallbackBottom = Color(0xFF3A1F10)
)

private val EmberLight = FlipPalette(
    bg = Color(0xFFFFF7F1), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFFBECE0),
    surfaceVariant = Color(0xFFF4DDCC), border = Color(0xFFEBCDB8), borderStrong = Color(0xFFC8875C),
    unsupportedBg = Color(0xFF1C120D), unsupportedBorder = Color(0xFF3A281E),
    primary = Color(0xFFC05A1E), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF2A160B),
    textMuted = Color(0xFF75513D), textDim = Color(0xFF8B6752), danger = Color(0xFFC63A3A), isDark = false,
    cartridgeShellTop = Color(0xFF4A3930), cartridgeShellBottom = Color(0xFF1C120D), cartridgeShellEdge = Color(0xFF7C5A45),
    cartridgeLabel = Color(0xFFFFF3E8), cartridgeLabelBorder = Color(0xFFF2D4BB), cartridgeText = Color(0xFF2A1404),
    cartridgeTextDim = Color(0xFF8A6A55), cartridgeRimText = Color(0xFFD7B29A), cartridgeBadge = Color(0xFFC05A1E),
    cartridgeUnsupportedShellTop = Color(0xFF2A1E17), cartridgeUnsupportedShellBottom = Color(0xFF120B08),
    cartridgeUnsupportedLabel = Color(0xFF33241B), cartridgeCoverFallbackTop = Color(0xFF8A4E2B),
    cartridgeCoverFallbackBottom = Color(0xFF3A1F10)
)

// Orchid: deep plum with luminous orchid accents
private val OrchidDark = FlipPalette(
    bg = Color(0xFF0B0711), surface = Color(0xFF130D1D), surfaceElevated = Color(0xFF1D142B),
    surfaceVariant = Color(0xFF291C3C), border = Color(0xFF35264E), borderStrong = Color(0xFF8163B8),
    unsupportedBg = Color(0xFF07040B), unsupportedBorder = Color(0xFF1A1029),
    primary = Color(0xFFD9B8FF), onPrimary = Color(0xFF22103A), text = Color(0xFFF8F1FF),
    textMuted = Color(0xFFC3AEDC), textDim = Color(0xFF8E78AA), danger = Color(0xFFFF6B8B), isDark = true,
    cartridgeShellTop = Color(0xFF40355A), cartridgeShellBottom = Color(0xFF181026), cartridgeShellEdge = Color(0xFF7A63A8),
    cartridgeLabel = Color(0xFFF7F0FF), cartridgeLabelBorder = Color(0xFFDCC8F4), cartridgeText = Color(0xFF22103A),
    cartridgeTextDim = Color(0xFF7A6398), cartridgeRimText = Color(0xFFC6AEE8), cartridgeBadge = Color(0xFFD9B8FF),
    cartridgeUnsupportedShellTop = Color(0xFF241934), cartridgeUnsupportedShellBottom = Color(0xFF100A19),
    cartridgeUnsupportedLabel = Color(0xFF2D2042), cartridgeCoverFallbackTop = Color(0xFF63489A),
    cartridgeCoverFallbackBottom = Color(0xFF2A1B45)
)

private val OrchidLight = FlipPalette(
    bg = Color(0xFFF8F3FF), surface = Color(0xFFFFFFFF), surfaceElevated = Color(0xFFEFE5FB),
    surfaceVariant = Color(0xFFE6D8F7), border = Color(0xFFD9C8EF), borderStrong = Color(0xFFA585D4),
    unsupportedBg = Color(0xFF181026), unsupportedBorder = Color(0xFF352451),
    primary = Color(0xFF6D3FB0), onPrimary = Color(0xFFFFFFFF), text = Color(0xFF1A1028),
    textMuted = Color(0xFF5C4A78), textDim = Color(0xFF7A678F), danger = Color(0xFFC9345A), isDark = false,
    cartridgeShellTop = Color(0xFF40355A), cartridgeShellBottom = Color(0xFF181026), cartridgeShellEdge = Color(0xFF7A63A8),
    cartridgeLabel = Color(0xFFF7F0FF), cartridgeLabelBorder = Color(0xFFDCC8F4), cartridgeText = Color(0xFF22103A),
    cartridgeTextDim = Color(0xFF7A6398), cartridgeRimText = Color(0xFFC6AEE8), cartridgeBadge = Color(0xFF6D3FB0),
    cartridgeUnsupportedShellTop = Color(0xFF241934), cartridgeUnsupportedShellBottom = Color(0xFF100A19),
    cartridgeUnsupportedLabel = Color(0xFF2D2042), cartridgeCoverFallbackTop = Color(0xFF63489A),
    cartridgeCoverFallbackBottom = Color(0xFF2A1B45)
)

val DarkFlipPalette = MonoDark
val LightFlipPalette = MonoLight

fun paletteFor(preset: ThemePreset, dark: Boolean, highContrast: Boolean = false, oledBlack: Boolean = false): FlipPalette {
    val raw = when (preset) {
        ThemePreset.MONOCHROME -> if (dark) MonoDark else MonoLight
        ThemePreset.ICE_BLUE -> if (dark) IceDark else IceLight
        ThemePreset.MIDNIGHT -> if (dark) MidnightDark else MidnightLight
        ThemePreset.AURORA -> if (dark) AuroraDark else AuroraLight
        ThemePreset.EMBER -> if (dark) EmberDark else EmberLight
        ThemePreset.ORCHID -> if (dark) OrchidDark else OrchidLight
    }
    val base = if (dark && oledBlack) raw.copy(
        bg = Color(0xFF000000), surface = Color(0xFF070708), surfaceElevated = Color(0xFF101013),
        unsupportedBg = Color(0xFF000000)
    ) else raw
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
            repeatMode = if (reduceMotion) RepeatMode.Reverse else RepeatMode.Restart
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

// Dynamic theme aliases — every screen and in-game overlay follows the active palette
val FlipBg: Color
    @Composable get() = FlipColors.current.bg
val FlipSurface: Color
    @Composable get() = FlipColors.current.surface
val FlipSurfaceElevated: Color
    @Composable get() = FlipColors.current.surfaceElevated
val FlipSurfaceVariant: Color
    @Composable get() = FlipColors.current.surfaceVariant
val FlipBorder: Color
    @Composable get() = FlipColors.current.border
val FlipBorderStrong: Color
    @Composable get() = FlipColors.current.borderStrong
val FlipPrimary: Color
    @Composable get() = FlipColors.current.primary
val FlipSecondary: Color
    @Composable get() = FlipColors.current.textMuted
val FlipRed: Color
    @Composable get() = FlipColors.current.danger
val FlipText: Color
    @Composable get() = FlipColors.current.text
val FlipTextMuted: Color
    @Composable get() = FlipColors.current.textMuted
val FlipTextDim: Color
    @Composable get() = FlipColors.current.textDim

@Composable
fun FlipNativeTheme(
    darkTheme: Boolean = true,
    themePreset: ThemePreset = ThemePreset.MONOCHROME,
    highContrastBorders: Boolean = false,
    reduceMotion: Boolean = false,
    oledBlack: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = paletteFor(themePreset, darkTheme, highContrastBorders, oledBlack)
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
