package com.flipnative.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.R
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.FlipColors
import java.io.File

/** Proportions of the authentic Nintendo DS cartridge front texture (517 × 564). */
const val DS_CARTRIDGE_ASPECT_RATIO = 517f / 564f

/**
 * Nintendo DS Game Card shell outline matching the authentic cartridge shell silhouette
 * (small rounded corners with the larger rounded bottom-left corner).
 */
class DsCartridgeShape(
    private val cornerRadius: Dp = 5.dp,
    private val bottomLeftRadius: Dp = 9.5.dp
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        return Outline.Generic(
            buildDsCartridgePath(
                size = size,
                r = with(density) { cornerRadius.toPx() },
                rBottomLeft = with(density) { bottomLeftRadius.toPx() }
            )
        )
    }
}

fun buildDsCartridgePath(size: Size, r: Float, rBottomLeft: Float): Path {
    val w = size.width
    val h = size.height
    return Path().apply {
        moveTo(r, 0f)
        lineTo(w - r, 0f)
        quadraticTo(w, 0f, w, r)
        lineTo(w, h - r)
        quadraticTo(w, h, w - r, h)
        lineTo(rBottomLeft, h)
        quadraticTo(0f, h, 0f, h - rBottomLeft)
        lineTo(0f, r)
        quadraticTo(0f, 0f, r, 0f)
        close()
    }
}

/**
 * 1:1 Nintendo DS cartridge cover used across the library grid, the floating game popup,
 * and the launch screen.
 *
 * The shell, bevels, notches and printed NINTENDO DS header band come from the authentic
 * DS cartridge front texture, with crisp supplied DS logo artwork. The label's transparent
 * art window is backed by a separate layer: the game's cover art is shown when present,
 * otherwise a plain black label with the crisp ROM icon and a "COVER ART MISSING" note.
 * The placeholder image from the 3D model is never bundled or shown.
 */
@Composable
fun DsCartridgeCover(
    game: GameEntry,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    unsupported: Boolean = false
) {
    val context = LocalContext.current
    val grayMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }
    val coverArt = remember(game.id, game.gameCode) {
        loadOptionalCover(context, game.gameCode)
    }

    BoxWithConstraints(
        modifier = modifier.aspectRatio(DS_CARTRIDGE_ASPECT_RATIO)
    ) {
        val w = maxWidth
        val h = maxHeight
        val k = (w / 112.dp).coerceIn(0.56f, 1.32f)
        val corner = 5.dp * k
        val blCorner = 9.5.dp * k
        val shape = remember(corner, blCorner) {
            DsCartridgeShape(cornerRadius = corner, bottomLeftRadius = blCorner)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .dsCartridgeFocusOutline(
                    focused = focused,
                    cornerRadius = corner,
                    bottomLeftRadius = blCorner,
                    unfocusedColor = Color.Transparent
                )
        ) {
            // Label backing layer sits behind the shell texture and is masked by the
            // transparent label window cut out of the authentic shell art.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = w * 0.0735f,
                        end = w * 0.0774f,
                        top = h * 0.1702f,
                        bottom = h * 0.0957f
                    )
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Cover art window (missing cover = clean OLED black + crisp ROM icon)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .background(Color(0xFF050506)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (coverArt != null && !unsupported) {
                            Image(
                                bitmap = coverArt.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.High,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp * k)
                            ) {
                                if (unsupported) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = Color(0xFF9A9AA6),
                                        modifier = Modifier.size((22f * k).dp)
                                    )
                                } else if (game.icon != null) {
                                    Image(
                                        bitmap = game.icon.asImageBitmap(),
                                        contentDescription = null,
                                        filterQuality = FilterQuality.None,
                                        modifier = Modifier.size((38f * k).dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.VideogameAsset,
                                        contentDescription = null,
                                        tint = Color(0xFF9A9AA6),
                                        modifier = Modifier.size((26f * k).dp)
                                    )
                                }
                                val compact = w < 78.dp
                                Text(
                                    text = when {
                                        unsupported -> if (compact) "NO PROFILE" else "NOT PROFILED"
                                        compact -> "NO COVER"
                                        else -> "COVER ART MISSING"
                                    },
                                    color = Color(0xFF9A9AA6),
                                    fontSize = (if (compact) 4.6f else 6.2f * k).coerceAtLeast(4.4f).sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (if (compact) 0.3f else 0.75f * k).sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    // Plain printed footer strip at the bottom of the label
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(h * 0.085f)
                            .background(if (unsupported) Color(0xFF74757E) else Color(0xFFFBFCFC))
                    )
                }
            }

            // Authentic DS cartridge shell + printed NINTENDO DS header (masks the label layer)
            Image(
                painter = painterResource(R.drawable.cartridge_front),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = if (unsupported) ColorFilter.colorMatrix(grayMatrix) else null,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun loadOptionalCover(context: Context, gameCode: String): Bitmap? {
    val code = gameCode.trim().uppercase()
    if (code.isBlank()) return null
    // 1) User-provided cover override in app storage
    val dir = File(context.filesDir, "covers")
    val candidates = listOf(
        File(dir, "$code.png"),
        File(dir, "$code.jpg"),
        File(dir, "$code.jpeg"),
        File(dir, "$code.webp")
    )
    val file = candidates.firstOrNull { it.isFile }
    if (file != null) {
        runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()?.let { return it }
    }
    // 2) Bundled cartridge-label cover art (cropped under the printed DS header, no duplicate banner)
    return runCatching {
        context.assets.open("covers/$code.jpg").use { stream ->
            BitmapFactory.decodeStream(stream)
        }
    }.getOrNull()
}

/**
 * Empty-state illustration using the same authentic DS shell texture with a neutral label.
 */
@Composable
fun EmptyDsCartridgeGlyph(modifier: Modifier = Modifier) {
    val c = FlipColors.current
    val corner = 5.dp
    val blCorner = 9.5.dp
    val shape = remember { DsCartridgeShape(cornerRadius = corner, bottomLeftRadius = blCorner) }
    BoxWithConstraints(
        modifier = modifier
            .width(84.dp)
            .aspectRatio(DS_CARTRIDGE_ASPECT_RATIO)
            .clip(shape)
            .alpha(0.9f)
    ) {
        val w = maxWidth
        val h = maxHeight
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = w * 0.0735f,
                    end = w * 0.0774f,
                    top = h * 0.1702f,
                    bottom = h * 0.0957f
                )
                .background(c.surface)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(h * 0.085f)
                    .align(Alignment.BottomCenter)
                    .background(c.surface)
            )
            Icon(
                imageVector = Icons.Default.VideogameAsset,
                contentDescription = null,
                tint = c.textMuted,
                modifier = Modifier.align(Alignment.Center).size(28.dp)
            )
        }
        Image(
            painter = painterResource(R.drawable.cartridge_front),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}
