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
 * Razor-thin (1.5dp) calm duo-tone swirl focus outline for rounded rectangles.
 *
 * Visibility guarantee: a persistent 1dp base outline (palette.borderStrong) is always drawn
 * while focused, and the animated comet sweep glides on top with transparent gaps. Even when
 * part of the sweep crosses a same-colored background (selected pills, black/white themes),
 * the outline never vanishes. Reads the app-wide shared swirl clock from the theme root so
 * focus moves and screen navigation never reset the animation phase.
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
        val cometColors = rememberCometColors(c.isDark)
        val matrix = remember { Matrix() }

        this.drawWithContent {
            drawContent()
            val cr = cornerRadius.toPx()
            // Persistent base so the outline is always present regardless of background tone
            drawRoundRect(
                color = c.borderStrong,
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = 1.dp.toPx())
            )
            val angle = globalAngleState.value
            val sw = breathingStrokePx(strokeWidth.toPx(), angle)
            val brush = createCometBrush(angle, cometColors, matrix)
            drawRoundRect(
                brush = brush,
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = sw)
            )
        }
    }
}

/**
 * The same continuous, zero-reset swirl outline hugging the exact Nintendo DS cartridge
 * silhouette (including the signature chamfered bottom-right corner).
 */
fun Modifier.dsCartridgeFocusOutline(
    focused: Boolean,
    cornerRadius: Dp = 9.5.dp,
    notchDepth: Dp = 2.dp,
    notchHeight: Dp = 4.2.dp,
    unfocusedColor: Color? = null,
    strokeWidth: Dp = 1.5.dp
): Modifier = composed {
    val c = FlipColors.current
    val baseBorder = unfocusedColor ?: c.border
    val globalAngleState = LocalFlipSwirlAngle.current

    if (!focused) {
        this.drawWithContent {
            drawContent()
            val path = buildDsCartridgePath(size, cornerRadius.toPx(), notchDepth.toPx(), notchHeight.toPx())
            drawPath(
                path = path,
                color = baseBorder,
                style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
            )
        }
    } else {
        val cometColors = rememberCometColors(c.isDark)
        val matrix = remember { Matrix() }

        this.drawWithContent {
            drawContent()
            val path = buildDsCartridgePath(size, cornerRadius.toPx(), notchDepth.toPx(), notchHeight.toPx())
            drawPath(
                path = path,
                color = c.borderStrong,
                style = Stroke(width = 1.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)
            )
            val angle = globalAngleState.value
            val sw = breathingStrokePx(strokeWidth.toPx(), angle)
            val brush = createCometBrush(angle, cometColors, matrix)
            drawPath(
                path = path,
                brush = brush,
                style = Stroke(width = sw, join = StrokeJoin.Round, cap = StrokeCap.Round)
            )
        }
    }
}

/** Shared breathing modulation of the comet stroke width (~±8%) driven by the global clock. */
private fun breathingStrokePx(basePx: Float, angle: Float): Float {
    val breath = (sin(angle * PI / 180.0).toFloat() + 1f) * 0.5f
    return basePx * (0.92f + 0.16f * breath)
}

/**
 * Comet sweep gradient: one bright arc that fades to transparent on the opposite side,
 * so the persistent base outline shows through and the focus ring never disappears.
 */
@Composable
private fun rememberCometColors(isDark: Boolean): IntArray {
    return remember(isDark) {
        if (isDark) {
            intArrayOf(
                Color(0xFFFFFFFF).toArgb(),
                Color(0xFFFFFFFF).toArgb(),
                Color(0xBFFFFFFF).toArgb(),
                Color(0x00FFFFFF).toArgb(),
                Color(0x00FFFFFF).toArgb(),
                Color(0x00FFFFFF).toArgb(),
                Color(0xBFFFFFFF).toArgb(),
                Color(0xFFFFFFFF).toArgb()
            )
        } else {
            intArrayOf(
                Color(0xFF09090B).toArgb(),
                Color(0xFF09090B).toArgb(),
                Color(0xBF09090B).toArgb(),
                Color(0x0009090B).toArgb(),
                Color(0x0009090B).toArgb(),
                Color(0x0009090B).toArgb(),
                Color(0xBF09090B).toArgb(),
                Color(0xFF09090B).toArgb()
            )
        }
    }
}

private fun createCometBrush(angle: Float, colors: IntArray, matrix: Matrix): ShaderBrush {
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
