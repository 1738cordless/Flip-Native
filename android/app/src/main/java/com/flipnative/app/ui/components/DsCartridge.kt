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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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

/** Exact Nintendo DS Game Card proportions: 33 mm wide × 35 mm tall. */
const val DS_CARTRIDGE_ASPECT_RATIO = 33f / 35f

/**
 * 1:1 Nintendo DS Game Card silhouette: rounded square card body with the signature
 * 45° chamfered bottom-right corner.
 */
class DsCartridgeShape(
    private val cornerRadius: Dp = 10.dp,
    private val notchSize: Dp = 11.dp
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        return Outline.Generic(
            buildDsCartridgePath(
                size = size,
                r = with(density) { cornerRadius.toPx() },
                notch = with(density) { notchSize.toPx() }
            )
        )
    }
}

fun buildDsCartridgePath(size: Size, r: Float, notch: Float): Path {
    val w = size.width
    val h = size.height
    return Path().apply {
        moveTo(r, 0f)
        lineTo(w - r, 0f)
        quadraticTo(w, 0f, w, r)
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
 * Genuine Nintendo DS cartridge cover used across the library grid, the floating game
 * popup, and the launch screen.
 *
 * Layout mirrors a real DS Game Card: a nearly full-bleed printed label sticker with the
 * "NINTENDO DS" wordmark at the top, the game's crisp 32×32 ROM icon as the label art, the
 * clean game title and game code printed below, and a thin black shell border with a molded
 * rim strip carrying DSi / native-build marks.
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

        val corner = 10.dp * k
        val notch = 11.dp * k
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
        val labelBorder = if (unsupported) c.cartridgeUnsupportedLabel else c.cartridgeLabelBorder
        val titleColor = if (unsupported) c.cartridgeRimText else c.cartridgeText
        val wordmarkColor = if (unsupported) c.cartridgeRimText.copy(alpha = 0.55f) else c.cartridgeText
        val codeColor = if (unsupported) c.cartridgeRimText.copy(alpha = 0.55f) else c.cartridgeTextDim
        val rimColor = if (unsupported) c.cartridgeRimText.copy(alpha = 0.45f) else c.cartridgeRimText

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
                        start = 4.5.dp * k,
                        end = 4.5.dp * k,
                        top = 5.dp * k,
                        bottom = 3.5.dp * k
                    )
            ) {
                // Printed label sticker — nearly fills the cartridge front like a real DS label
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(5.dp * k))
                        .background(labelBg)
                        .border(0.6.dp, labelBorder, RoundedCornerShape(5.dp * k))
                        .padding(horizontal = 4.dp * k, vertical = 2.5.dp * k),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Official-style wordmark row at the top of the label
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp * k)
                    ) {
                        Text(
                            text = "NINTENDO",
                            color = wordmarkColor,
                            fontSize = (5.6f * k).coerceAtLeast(4.9f).sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (0.55f * k).sp,
                            maxLines = 1
                        )
                        Text(
                            text = "DS",
                            color = wordmarkColor,
                            fontSize = (7.6f * k).coerceAtLeast(6.6f).sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (0.1f * k).sp,
                            maxLines = 1
                        )
                    }

                    // Label art: the ROM's crisp 32×32 NDS icon
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconSize = (46f * k).dp
                        if (game.icon != null) {
                            if (unsupported) {
                                Image(
                                    bitmap = game.icon.asImageBitmap(),
                                    contentDescription = null,
                                    filterQuality = FilterQuality.None,
                                    colorFilter = ColorFilter.colorMatrix(grayMatrix),
                                    modifier = Modifier
                                        .size(iconSize)
                                        .alpha(0.15f)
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
                                tint = c.cartridgeTextDim,
                                modifier = Modifier.size((26f * k).dp)
                            )
                        }
                    }

                    // Printed game title on the label
                    Text(
                        text = game.cleanTitle,
                        color = titleColor,
                        fontSize = (10f * k).sp,
                        lineHeight = (11.6f * k).sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.05.sp,
                        maxLines = 2,
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(1.dp * k))

                    // Tiny printed game code along the bottom of the label (NTR-XXXXX-USA style)
                    Text(
                        text = game.gameCode.ifBlank { "NTR" }.uppercase(),
                        color = codeColor,
                        fontSize = (5.4f * k).coerceAtLeast(4.8f).sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (0.9f * k).sp,
                        maxLines = 1
                    )
                }

                Spacer(Modifier.height(1.5.dp * k))

                // Molded shell rim strip below the label
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp * k),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isDsi) "NINTENDO DSi" else "NTR-005",
                        color = rimColor,
                        fontSize = (5.4f * k).coerceAtLeast(4.7f).sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (0.55f * k).sp,
                        maxLines = 1
                    )
                    when {
                        unsupported -> Text(
                            text = "LOCKED",
                            color = rimColor,
                            fontSize = (5.4f * k).coerceAtLeast(4.7f).sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (0.7f * k).sp,
                            maxLines = 1
                        )

                        game.isBuilt -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.5.dp * k)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(3.4.dp * k)
                                    .clip(CircleShape)
                                    .background(c.cartridgeBadge)
                            )
                            Text(
                                text = "BUILT",
                                color = c.cartridgeBadge,
                                fontSize = (5.6f * k).coerceAtLeast(4.8f).sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = (0.7f * k).sp,
                                maxLines = 1
                            )
                        }

                        isDsi -> Text(
                            text = "DSi ENHANCED",
                            color = rimColor,
                            fontSize = (5.4f * k).coerceAtLeast(4.7f).sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (0.5f * k).sp,
                            maxLines = 1
                        )

                        else -> {}
                    }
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
    val shape = remember { DsCartridgeShape(cornerRadius = 12.dp, notchSize = 14.dp) }
    Box(
        modifier = modifier
            .size(width = 86.dp, height = 91.dp)
            .clip(shape)
            .background(c.surfaceElevated)
            .border(1.dp, c.borderStrong, shape)
            .padding(start = 7.dp, end = 7.dp, top = 8.dp, bottom = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(6.dp))
                .background(c.surface)
                .border(0.5.dp, c.border, RoundedCornerShape(6.dp)),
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
