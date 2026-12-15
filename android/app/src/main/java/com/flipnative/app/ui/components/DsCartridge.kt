package com.flipnative.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.FlipColors

/** Exact Nintendo DS Game Card proportions: 33 mm wide × 35 mm tall. */
const val DS_CARTRIDGE_ASPECT_RATIO = 33f / 35f

/**
 * 1:1 Nintendo DS Game Card shell silhouette: rounded-square card body with the small
 * molded lock notch on the lower-left edge (matching retail DS cartridges).
 */
class DsCartridgeShape(
    private val cornerRadius: Dp = 9.5.dp,
    private val notchDepth: Dp = 2.dp,
    private val notchHeight: Dp = 4.2.dp
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        return Outline.Generic(
            buildDsCartridgePath(
                size = size,
                r = with(density) { cornerRadius.toPx() },
                notchDepth = with(density) { notchDepth.toPx() },
                notchHeight = with(density) { notchHeight.toPx() }
            )
        )
    }
}

fun buildDsCartridgePath(size: Size, r: Float, notchDepth: Float, notchHeight: Float): Path {
    val w = size.width
    val h = size.height
    val notchBottom = h - r - notchHeight * 0.75f
    val notchTop = notchBottom - notchHeight
    return Path().apply {
        moveTo(r, 0f)
        lineTo(w - r, 0f)
        quadraticTo(w, 0f, w, r)
        lineTo(w, h - r)
        quadraticTo(w, h, w - r, h)
        lineTo(r, h)
        quadraticTo(0f, h, 0f, h - r)
        // Small molded notch on the lower-left edge
        lineTo(0f, notchBottom)
        lineTo(notchDepth, notchBottom)
        lineTo(notchDepth, notchTop)
        lineTo(0f, notchTop)
        lineTo(0f, r)
        quadraticTo(0f, 0f, r, 0f)
        close()
    }
}

/**
 * Real Nintendo DS label sticker outline: rounded corners with the authentic diagonal
 * chamfer at the bottom-left corner.
 */
class DsLabelShape(
    private val cornerRadius: Dp = 5.dp,
    private val chamfer: Dp = 12.dp
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val c = with(density) { chamfer.toPx() }.coerceAtMost(minOf(w, h) * 0.45f)
        val r = with(density) { cornerRadius.toPx() }.coerceAtMost(minOf(w, h) * 0.3f)
        val path = Path().apply {
            moveTo(r, 0f)
            lineTo(w - r, 0f)
            quadraticTo(w, 0f, w, r)
            lineTo(w, h - r)
            quadraticTo(w, h, w - r, h)
            lineTo(c, h)
            lineTo(0f, h - c)
            lineTo(0f, r)
            quadraticTo(0f, 0f, r, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * 1:1 Nintendo DS cartridge cover used across the library grid, the floating game popup,
 * and the launch screen.
 *
 * Faithful to a real DS Game Card: dark molded shell with the lower-left lock notch and
 * embossed bottom triangle, a nearly full-bleed printed label sticker with the chamfered
 * bottom-left corner, the white NINTENDO DS header band, full-bleed cover art generated
 * from the ROM's own 32×32 icon and palette, and a plain printed footer strip. No extra
 * app text or badges are printed on the cartridge — only the cover and its DS branding.
 */
@Composable
fun DsCartridgeCover(
    game: GameEntry,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    unsupported: Boolean = false
) {
    val c = FlipColors.current
    val grayMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }
    val coverColors = remember(
        game.id,
        game.icon,
        c.cartridgeCoverFallbackTop,
        c.cartridgeCoverFallbackBottom
    ) {
        extractCoverColors(game.icon, c.cartridgeCoverFallbackTop, c.cartridgeCoverFallbackBottom)
    }

    BoxWithConstraints(
        modifier = modifier.aspectRatio(DS_CARTRIDGE_ASPECT_RATIO)
    ) {
        val rawScale = if (maxWidth.value.isFinite()) (maxWidth / 112.dp) else 1f
        val k = rawScale.coerceIn(0.72f, 1.32f)

        val corner = 9.5.dp * k
        val notchDepth = 2.dp * k
        val notchHeight = 4.2.dp * k
        val outerShape = remember(corner, notchDepth, notchHeight) {
            DsCartridgeShape(cornerRadius = corner, notchDepth = notchDepth, notchHeight = notchHeight)
        }
        val labelCorner = 5.dp * k
        val labelChamfer = 12.dp * k
        val labelShape = remember(labelCorner, labelChamfer) {
            DsLabelShape(cornerRadius = labelCorner, chamfer = labelChamfer)
        }

        val shellTop = if (unsupported) c.cartridgeUnsupportedShellTop else c.cartridgeShellTop
        val shellBottom = if (unsupported) c.cartridgeUnsupportedShellBottom else c.cartridgeShellBottom
        val shellBrush = Brush.verticalGradient(
            0.0f to lerp(shellTop, Color.White, 0.07f),
            0.12f to shellTop,
            0.82f to shellBottom,
            1.0f to lerp(shellBottom, Color.Black, 0.35f)
        )
        val edgeColor = if (unsupported) c.unsupportedBorder else c.cartridgeShellEdge
        val labelBg = if (unsupported) c.cartridgeUnsupportedLabel else c.cartridgeLabel
        val labelBorder = if (unsupported) c.unsupportedBorder else c.cartridgeLabelBorder
        val logoColor = if (unsupported) c.cartridgeRimText.copy(alpha = 0.55f) else c.cartridgeText
        val artTop = if (unsupported) c.cartridgeUnsupportedShellTop else coverColors.first
        val artBottom = if (unsupported) c.cartridgeUnsupportedShellBottom else coverColors.second

        Box(
            modifier = Modifier
                .fillMaxSize()
                // Outline sits outside the clip so the full edge / swirl is drawn around the
                // cartridge shell silhouette instead of being half-clipped.
                .dsCartridgeFocusOutline(
                    focused = focused,
                    cornerRadius = corner,
                    notchDepth = notchDepth,
                    notchHeight = notchHeight,
                    unfocusedColor = edgeColor
                )
                .clip(outerShape)
                .background(shellBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = 6.5.dp * k,
                        end = 6.5.dp * k,
                        top = 5.6.dp * k,
                        bottom = 12.2.dp * k
                    )
            ) {
                // Printed label sticker — white header band, full-bleed art, white footer strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(labelShape)
                        .background(labelBg)
                        .border(0.5.dp, labelBorder, labelShape)
                ) {
                    // Header band with the official NINTENDO DS wordmark
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.5.dp * k),
                        contentAlignment = Alignment.Center
                    ) {
                        NintendoDsWordmark(color = logoColor, k = k)
                    }

                    // Full-bleed cover art generated from the ROM icon + its palette
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Brush.verticalGradient(listOf(artTop, artBottom))),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconSize = (54f * k).dp
                        if (game.icon != null) {
                            if (unsupported) {
                                Image(
                                    bitmap = game.icon.asImageBitmap(),
                                    contentDescription = null,
                                    filterQuality = FilterQuality.None,
                                    colorFilter = ColorFilter.colorMatrix(grayMatrix),
                                    modifier = Modifier
                                        .size(iconSize)
                                        .alpha(0.16f)
                                )
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = c.cartridgeRimText,
                                    modifier = Modifier.size((18f * k).dp)
                                )
                            } else {
                                Image(
                                    bitmap = game.icon.asImageBitmap(),
                                    contentDescription = null,
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier.size(iconSize)
                                )
                            }
                        } else if (unsupported) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = c.cartridgeRimText,
                                modifier = Modifier.size((18f * k).dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.VideogameAsset,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size((28f * k).dp)
                            )
                        }
                    }

                    // Plain printed footer strip (no text)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp * k)
                            .background(labelBg)
                    )
                }
            }

            // Embossed downward triangle marker at the bottom center of the shell
            Canvas(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.4.dp * k)
                    .size(width = 11.dp * k, height = 5.4.dp * k)
            ) {
                val triangle = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width / 2f, size.height)
                    close()
                }
                drawPath(
                    path = triangle,
                    color = if (unsupported) c.unsupportedBorder else c.cartridgeShellEdge.copy(alpha = 0.85f)
                )
            }
        }
    }
}

/**
 * Official-style NINTENDO DS wordmark with the dual-square DS mark and TM.
 */
@Composable
private fun NintendoDsWordmark(color: Color, k: Float) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "NINTENDO",
            color = color,
            fontSize = (6.6f * k).coerceAtLeast(5.7f).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (0.15f * k).sp,
            maxLines = 1
        )
        Spacer(Modifier.width(1.5.dp * k))
        Column(
            verticalArrangement = Arrangement.spacedBy(0.6.dp * k),
            horizontalAlignment = Alignment.End
        ) {
            Box(
                modifier = Modifier
                    .size(2.5.dp * k)
                    .border(0.6.dp, color)
            )
            Box(
                modifier = Modifier
                    .size(2.5.dp * k)
                    .border(0.6.dp, color)
            )
        }
        Spacer(Modifier.width(1.3.dp * k))
        Text(
            text = "DS",
            color = color,
            fontSize = (10.6f * k).coerceAtLeast(9f).sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.sp,
            maxLines = 1
        )
        Spacer(Modifier.width(0.8.dp * k))
        Text(
            text = "TM",
            color = color.copy(alpha = 0.9f),
            fontSize = (3.1f * k).coerceAtLeast(2.7f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

/**
 * Derives a two-stop cover-art gradient from the ROM icon's dominant colors so every
 * label reads like a real printed DS cover without needing external box art.
 */
private fun extractCoverColors(
    icon: Bitmap?,
    fallbackTop: Color,
    fallbackBottom: Color
): Pair<Color, Color> {
    if (icon == null || icon.width <= 0 || icon.height <= 0) return fallbackTop to fallbackBottom
    val w = icon.width
    val h = icon.height
    val pixels = IntArray(w * h)
    icon.getPixels(pixels, 0, w, 0, 0, w, h)
    val buckets = HashMap<Int, IntArray>()
    for (p in pixels) {
        val a = (p ushr 24) and 0xFF
        if (a < 48) continue
        val r = (p ushr 16) and 0xFF
        val g = (p ushr 8) and 0xFF
        val b = p and 0xFF
        val key = ((r shr 5) shl 10) or ((g shr 5) shl 5) or (b shr 5)
        val acc = buckets[key] ?: IntArray(4)
        acc[0]++
        acc[1] += r
        acc[2] += g
        acc[3] += b
        buckets[key] = acc
    }
    if (buckets.isEmpty()) return fallbackTop to fallbackBottom
    val ranked = buckets.values.sortedByDescending { it[0] }
    fun toColor(acc: IntArray): Color = Color(
        red = (acc[1] / acc[0]) / 255f,
        green = (acc[2] / acc[0]) / 255f,
        blue = (acc[3] / acc[0]) / 255f
    )
    fun luminance(col: Color): Float = col.red * 0.3f + col.green * 0.59f + col.blue * 0.11f
    val first = toColor(ranked[0])
    val second = if (ranked.size > 1) toColor(ranked[1]) else lerp(first, Color.Black, 0.45f)
    val (bright, dark) = if (luminance(first) >= luminance(second)) first to second else second to first
    val top = lerp(bright, Color.White, 0.10f)
    val bottom = lerp(dark, Color.Black, 0.38f)
    return top to bottom
}

/**
 * Empty-state illustration: a single DS cartridge outline with an inset label plate.
 */
@Composable
fun EmptyDsCartridgeGlyph(modifier: Modifier = Modifier) {
    val c = FlipColors.current
    val outerShape = remember { DsCartridgeShape(cornerRadius = 10.dp, notchDepth = 2.dp, notchHeight = 4.dp) }
    val labelShape = remember { DsLabelShape(cornerRadius = 5.dp, chamfer = 11.dp) }
    Box(
        modifier = modifier
            .size(width = 84.dp, height = 89.dp)
            .clip(outerShape)
            .background(c.surfaceElevated)
            .border(1.dp, c.borderStrong, outerShape)
            .padding(start = 7.dp, end = 7.dp, top = 7.dp, bottom = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(labelShape)
                .background(c.surface)
                .border(0.5.dp, c.border, labelShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.VideogameAsset,
                contentDescription = null,
                tint = c.textMuted,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
