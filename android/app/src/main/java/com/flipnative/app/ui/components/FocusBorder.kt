package com.flipnative.app.ui.components

import android.graphics.Matrix
import android.graphics.SweepGradient
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flipnative.app.ui.theme.FlipColors

/**
 * Razor-thin (1.5dp), zero-bloom, calm fluid duo-tone monochrome swirl focus outline.
 * Re-binds the rotated SweepGradient shader per animation frame so the liquid black & white
 * highlight glides smoothly and calmly around the stationary rounded border.
 */
fun Modifier.flipFocusOutline(
    focused: Boolean,
    cornerRadius: Dp = 14.dp,
    unfocusedColor: Color? = null,
    strokeWidth: Dp = 1.5.dp
): Modifier = composed {
    val c = FlipColors.current
    val baseBorder = unfocusedColor ?: c.border

    if (!focused) {
        this.drawWithContent {
            drawContent()
            val cr = cornerRadius.toPx()
            drawRoundRect(
                color = baseBorder,
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = 1.dp.toPx())
            )
        }
    } else {
        val transition = rememberInfiniteTransition(label = "flipFocusSwirl")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "swirlAngle"
        )

        // Smooth, calm symmetrical duo-tone stops (no harsh jumps, zero bloom)
        val argbColors = remember(c.isDark) {
            if (c.isDark) {
                intArrayOf(
                    Color(0xFFFFFFFF).toArgb(),
                    Color(0xFFB4B4BC).toArgb(),
                    Color(0xFF4A4A54).toArgb(),
                    Color(0xFF18181D).toArgb(),
                    Color(0xFF4A4A54).toArgb(),
                    Color(0xFFB4B4BC).toArgb(),
                    Color(0xFFFFFFFF).toArgb()
                )
            } else {
                intArrayOf(
                    Color(0xFF09090B).toArgb(),
                    Color(0xFF52525B).toArgb(),
                    Color(0xFFA1A1AA).toArgb(),
                    Color(0xFFEAEAEF).toArgb(),
                    Color(0xFFA1A1AA).toArgb(),
                    Color(0xFF52525B).toArgb(),
                    Color(0xFF09090B).toArgb()
                )
            }
        }

        val matrix = remember { Matrix() }

        this.drawWithContent {
            drawContent()
            val cr = cornerRadius.toPx()
            val sw = strokeWidth.toPx()
            val currentAngle = angle
            // Constructing ShaderBrush inside drawWithContent ensures the rotated shader updates every frame
            val animatedBrush = object : ShaderBrush() {
                override fun createShader(size: Size): Shader {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val shader = SweepGradient(cx, cy, argbColors, null)
                    matrix.reset()
                    matrix.setRotate(currentAngle, cx, cy)
                    shader.setLocalMatrix(matrix)
                    return shader
                }
            }
            drawRoundRect(
                brush = animatedBrush,
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = sw)
            )
        }
    }
}
