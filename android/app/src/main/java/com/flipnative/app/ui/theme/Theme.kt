package com.flipnative.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Pure Socket-inspired Monochrome Black & White OLED Palette
val FlipBg = Color(0xFF000000)
val FlipSurface = Color(0xFF0C0C0E)
val FlipSurfaceElevated = Color(0xFF16161A)
val FlipSurfaceVariant = Color(0xFF1F1F24)
val FlipBorder = Color(0xFF27272E)
val FlipBorderStrong = Color(0xFF3F3F46)
val FlipUnsupportedBg = Color(0xFF030304)
val FlipUnsupportedBorder = Color(0xFF141418)

val FlipPrimary = Color(0xFFFFFFFF)      // Pure Crisp White
val FlipSecondary = Color(0xFFD4D4D8)    // Soft Silver
val FlipGreen = Color(0xFFE4E4E7)        // High-contrast Monochrome Bright
val FlipAmber = Color(0xFFA1A1AA)        // Neutral Silver
val FlipRed = Color(0xFFEF4444)          // Subtle Destructive Accent (Exit/Delete only)

val FlipText = Color(0xFFFFFFFF)
val FlipTextMuted = Color(0xFFA1A1AA)
val FlipTextDim = Color(0xFF52525B)

private val FlipMonoColors = darkColorScheme(
    primary = FlipPrimary,
    onPrimary = Color(0xFF000000),
    secondary = FlipSecondary,
    onSecondary = Color(0xFF000000),
    tertiary = FlipGreen,
    onTertiary = Color(0xFF000000),
    background = FlipBg,
    onBackground = FlipText,
    surface = FlipSurface,
    onSurface = FlipText,
    surfaceVariant = FlipSurfaceVariant,
    onSurfaceVariant = FlipTextMuted,
    outline = FlipBorder,
    error = FlipRed
)

@Composable
fun FlipNativeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FlipMonoColors,
        content = content
    )
}
