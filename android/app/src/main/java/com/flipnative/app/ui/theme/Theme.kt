package com.flipnative.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val FlipBg = Color(0xFF0B0E14)
val FlipSurface = Color(0xFF131926)
val FlipSurfaceVariant = Color(0xFF1C2538)
val FlipPrimary = Color(0xFF38BDF8)
val FlipSecondary = Color(0xFF818CF8)
val FlipGreen = Color(0xFF34D399)
val FlipAmber = Color(0xFFFBBF24)
val FlipRed = Color(0xFFF87171)
val FlipText = Color(0xFFF1F5F9)
val FlipTextMuted = Color(0xFF94A3B8)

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
