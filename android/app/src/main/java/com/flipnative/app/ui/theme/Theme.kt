package com.flipnative.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val FlipBg = Color(0xFF07090F)
val FlipSurface = Color(0xFF101521)
val FlipSurfaceElevated = Color(0xFF161D2E)
val FlipSurfaceVariant = Color(0xFF1C2538)
val FlipBorder = Color(0xFF222D44)
val FlipUnsupportedBg = Color(0xFF040508)
val FlipUnsupportedBorder = Color(0xFF151922)
val FlipPrimary = Color(0xFF38BDF8)
val FlipSecondary = Color(0xFF818CF8)
val FlipGreen = Color(0xFF34D399)
val FlipAmber = Color(0xFFFBBF24)
val FlipRed = Color(0xFFF87171)
val FlipText = Color(0xFFF8FAFC)
val FlipTextMuted = Color(0xFF8B9BB4)
val FlipTextDim = Color(0xFF475569)

private val FlipDarkColors = darkColorScheme(
    primary = FlipPrimary,
    onPrimary = Color(0xFF031522),
    secondary = FlipSecondary,
    onSecondary = Color(0xFF0E1030),
    tertiary = FlipGreen,
    background = FlipBg,
    onBackground = FlipText,
    surface = FlipSurface,
    onSurface = FlipText,
    surfaceVariant = FlipSurfaceVariant,
    onSurfaceVariant = FlipTextMuted,
    error = FlipRed
)

@Composable
fun FlipNativeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FlipDarkColors,
        content = content
    )
}
