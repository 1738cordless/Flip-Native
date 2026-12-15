package com.flipnative.app.ui.components

import android.graphics.Matrix
import android.graphics.SweepGradient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.flipnative.app.ui.theme.FlipColors
import com.flipnative.app.ui.theme.LocalFlipSwirlAngle
import kotlin.math.PI
import kotlin.math.sin

/**
 * Razor-thin (1.5dp), zero-bloom, calm fluid duo-tone monochrome swirl focus outline
 * for rounded rectangles. Reads the app-wide shared swirl clock from the theme root so the
 * highlight and breathing stroke NEVER reset or jump when focus moves between elements.
 */
fun Modifier.flipFocusOutline(
    focused: Boolean,
    cornerRadius: Dp = 14.dp,
    unfocusedColor: Color? = null,
    strokeWidth: Dp = 1.5.dp
): Modifier = composed {
    val c = FlipColors.current
    val baseBorder = unfocusedColor ?: c.border
    val globalAngleState = LocalFlipSwirlAngle.current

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
        val argbColors = rememberDuoToneSwirlColors(c.isDark)
        val matrix = remember { Matrix() }

        this.drawWithContent {
            drawContent()
            val cr = cornerRadius.toPx()
            val angle = globalAngleState.value
            val sw = breathingStrokePx(strokeWidth.toPx(), angle)
            val brush = createDuoToneSweepBrush(angle, argbColors, matrix)
            drawRoundRect(
                brush = brush,
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = sw)
            )
        }
    }
}

/**
 * The same continuous, zero-reset duo-tone swirl outline, tailored to hug the exact
 * Nintendo DS cartridge silhouette (including the signature chamfered bottom-right corner).
 */
fun Modifier.dsCartridgeFocusOutline(
    focused: Boolean,
    cornerRadius: Dp = 10.dp,
    notchSize: Dp = 11.5.dp,
    unfocusedColor: Color? = null,
    strokeWidth: Dp = 1.5.dp
): Modifier = composed {
    val c = FlipColors.current
    val baseBorder = unfocusedColor ?: c.border
    val globalAngleState = LocalFlipSwirlAngle.current

    if (!focused) {
        this.drawWithContent {
            drawContent()
            val path = buildDsCartridgePath(size, cornerRadius.toPx(), notchSize.toPx())
            drawPath(
                path = path,
                color = baseBorder,
                style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
            )
        }
    } else {
        val argbColors = rememberDuoToneSwirlColors(c.isDark)
        val matrix = remember { Matrix() }

        this.drawWithContent {
            drawContent()
            val path = buildDsCartridgePath(size, cornerRadius.toPx(), notchSize.toPx())
            val angle = globalAngleState.value
            val sw = breathingStrokePx(strokeWidth.toPx(), angle)
            val brush = createDuoToneSweepBrush(angle, argbColors, matrix)
            drawPath(
                path = path,
                brush = brush,
                style = Stroke(width = sw, join = StrokeJoin.Round, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Shared breathing modulation of the stroke width (roughly ±8%) driven by the same global
 * angle, so the pulse stays in phase across every focused element on screen.
 */
private fun breathingStrokePx(basePx: Float, angle: Float): Float {
    val breath = (sin(angle * PI / 180.0).toFloat() + 1f) * 0.5f
    return basePx * (0.92f + 0.16f * breath)
}

@Composable
private fun rememberDuoToneSwirlColors(isDark: Boolean): IntArray {
    return remember(isDark) {
        if (isDark) {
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
}

private fun createDuoToneSweepBrush(angle: Float, colors: IntArray, matrix: Matrix): ShaderBrush {
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val shader = SweepGradient(cx, cy, colors, null)
            matrix.reset()
            matrix.setRotate(angle, cx, cy)
            shader.setLocalMatrix(matrix)
            return shader
        }
    }
}
