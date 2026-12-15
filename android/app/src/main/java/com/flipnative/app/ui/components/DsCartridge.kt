package com.flipnative.app.ui.components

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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.FlipColors

/** Physical proportions of a Nintendo DS Game Card front label (33mm × 35mm). */
const val DS_CARTRIDGE_ASPECT_RATIO = 0.93f

/**
 * Iconic Nintendo DS Game Card silhouette: rounded rectangle with the signature
 * 45-degree chamfered bottom-right corner.
 */
class DsCartridgeShape(
    private val cornerRadius: Dp = 10.dp,
    private val notchSize: Dp = 11.5.dp
) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        return Outline.Generic(
            buildDsCartridgePath(
                size = size,
                r = with(density) { cornerRadius.toPx() },
                notch = with(density) { notchSize.toPx() }
            )
        )
    }
}

fun buildDsCartridgePath(size: androidx.compose.ui.geometry.Size, r: Float, notch: Float): Path {
    val w = size.width
    val h = size.height
    return Path().apply {
        moveTo(r, 0f)
        lineTo(w - r, 0f)
        quadraticTo(w, 0f, w, r)
        // Right edge down to the iconic DS cartridge diagonal chamfer
        lineTo(w, h - notch)
        lineTo(w - notch, h)
        lineTo(r, h)
        quadraticTo(0f, h, 0f, h - r)
        lineTo(0f, r)
        quadraticTo(0f, 0f, r, 0f)
        close()
    }
}

/**
 * Clean monochrome Nintendo DS cartridge cover used across the library grid, the
 * floating game popup, and the launch screen.
 *
 * The cover adapts its proportions to whatever width it is given (grid cell or hero size),
 * renders the ROM's 32×32 NDS icon crisply on an inset label sticker, keeps the clean title
 * on the label, and marks native builds and DSi titles on the cartridge rim.
 */
@Composable
fun DsCartridgeCover(
    game: GameEntry,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    unsupported: Boolean = false
) {
    val c = FlipColors.current
    val isDsi = game.system.contains("DSi", ignoreCase = true)
    val grayMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }

    BoxWithConstraints(
        modifier = modifier.aspectRatio(DS_CARTRIDGE_ASPECT_RATIO)
    ) {
        val rawScale = if (maxWidth.value.isFinite()) (maxWidth / 112.dp) else 1f
        val k = rawScale.coerceIn(0.72f, 1.32f)

        val corner = 9.dp * k
        val notch = 11.5.dp * k
        val shape = remember(corner, notch) { DsCartridgeShape(cornerRadius = corner, notchSize = notch) }
        val shellBrush = Brush.verticalGradient(
            colors = if (unsupported) {
                listOf(c.cartridgeUnsupportedShellTop, c.cartridgeUnsupportedShellBottom)
            } else {
                listOf(c.cartridgeShellTop, c.cartridgeShellBottom)
            }
        )
        val edgeColor = if (unsupported) c.unsupportedBorder else c.cartridgeShellEdge
        val labelBg = if (unsupported) c.cartridgeUnsupportedLabel else c.cartridgeLabel
        val labelBorder = if (unsupported) c.unsupportedBorder else c.cartridgeLabelBorder
        val titleColor = if (unsupported) Color(0xFF71717A) else c.cartridgeText
        val rimColor = if (unsupported) Color(0xFF52525B) else c.cartridgeTextDim

        Box(
            modifier = Modifier
                .fillMaxSize()
                // Outline sits outside the clip so the full 1dp edge / 1.5dp swirl is drawn
                // around the chamfered silhouette instead of being half-clipped by the shape.
                .dsCartridgeFocusOutline(
                    focused = focused,
                    cornerRadius = corner,
                    notchSize = notch,
                    unfocusedColor = edgeColor
                )
                .clip(shape)
                .background(shellBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = 6.dp * k,
                        end = 7.dp * k,
                        top = 4.5.dp * k,
                        bottom = 8.5.dp * k
                    )
            ) {
                // Cartridge rim: brand mark on the left, native-build / DSi mark on the right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(11.dp * k),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isDsi) "NINTENDO DSi" else "NINTENDO DS",
                        color = rimColor,
                        fontSize = (6.4f * k).coerceAtLeast(5.6f).sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (0.65f * k).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                    when {
                        game.isBuilt && !unsupported -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.5.dp * k)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(3.5.dp * k)
                                        .clip(CircleShape)
                                        .background(c.cartridgeBadge)
                                )
                                Text(
                                    text = "BUILT",
                                    color = c.cartridgeBadge,
                                    fontSize = (6.2f * k).coerceAtLeast(5.4f).sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = (0.7f * k).sp,
                                    maxLines = 1
                                )
                            }
                        }
                        unsupported -> {
                            Text(
                                text = "LOCKED",
                                color = rimColor,
                                fontSize = (6.2f * k).coerceAtLeast(5.4f).sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (0.7f * k).sp,
                                maxLines = 1
                            )
                        }
                        isDsi -> {
                            Text(
                                text = "DSi",
                                color = rimColor,
                                fontSize = (6.4f * k).coerceAtLeast(5.6f).sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (0.4f * k).sp,
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp * k))

                // Printed label sticker: crisp NDS icon above the clean game title
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(4.dp * k))
                        .background(labelBg)
                        .border(0.5.dp, labelBorder, RoundedCornerShape(4.dp * k))
                        .padding(horizontal = 4.dp * k, vertical = 3.5.dp * k),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconSize = (50f * k).dp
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
                                    tint = Color(0xFF71717A),
                                    modifier = Modifier.size((20f * k).dp)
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
                                tint = Color(0xFF71717A),
                                modifier = Modifier.size((20f * k).dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.VideogameAsset,
                                contentDescription = null,
                                tint = c.cartridgeTextDim,
                                modifier = Modifier.size((28f * k).dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp * k))

                    Text(
                        text = game.cleanTitle,
                        color = titleColor,
                        fontSize = (10.4f * k).sp,
                        lineHeight = (12.2f * k).sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.1.sp,
                        maxLines = 2,
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * Empty-state illustration: a single DS cartridge outline with an inset label plate.
 */
@Composable
fun EmptyDsCartridgeGlyph(modifier: Modifier = Modifier) {
    val c = FlipColors.current
    val shape = remember { DsCartridgeShape(cornerRadius = 12.dp, notchSize = 15.dp) }
    Box(
        modifier = modifier
            .size(width = 86.dp, height = 92.dp)
            .clip(shape)
            .background(c.surfaceElevated)
            .border(1.dp, c.borderStrong, shape)
            .padding(start = 10.dp, end = 11.dp, top = 9.dp, bottom = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(5.dp))
                .background(c.surface)
                .border(0.5.dp, c.border, RoundedCornerShape(5.dp)),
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
