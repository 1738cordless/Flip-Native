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
import androidx.compose.foundation.layout.Spacer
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

/** Footer strip proportions measured against the authentic 517×564 cartridge shell. */
internal const val FOOTER_FRACTION = 0.155f
internal const val FOOTER_VISIBLE_FRACTION = 0.128f

private val ESRB_DRAWABLE = mapOf(
    "E" to R.drawable.esrb_e,
    "E10" to R.drawable.esrb_e10,
    "T" to R.drawable.esrb_t,
    "M" to R.drawable.esrb_m
)

/** ESRB ratings for every profiled game (read from the retail front art / ESRB listings). */
private val RATING_BY_CODE = mapOf(
    "A2DE" to "E", "A6FE" to "E10", "A8TE" to "E", "AB3E" to "E",
    "ADAE" to "E", "ADME" to "E", "AFFE" to "E10", "AMCE" to "E",
    "AMHE" to "T", "AMQE" to "E", "ANUE" to "E", "AOSE" to "E10",
    "APAE" to "E", "APDE" to "E", "APHE" to "E", "APTE" to "E",
    "ARGE" to "E", "ARME" to "E", "AWLE" to "T", "AWRE" to "E",
    "B3RE" to "E", "B6ZE" to "E", "BMUE" to "E10", "BSKE" to "M",
    "BWBE" to "E10", "C2SE" to "E", "CLJE" to "E", "COLE" to "E",
    "CPUE" to "E", "IPGE" to "E", "IPKE" to "E", "IRAO" to "E",
    "IRDO" to "E", "IREO" to "E", "TATE" to "E10", "V2GE" to "E",
    "VPYT" to "E", "YAYE" to "E", "YF4E" to "E10", "YFTE" to "E",
    "YFYE" to "E", "YM7E" to "T", "YNGE" to "T", "YP2E" to "E",
    "YQUE" to "E10", "YW2E" to "E10"
)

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
 * Profiled games use bundled authentic DS cartridge front scans (full plastic shell + printed
 * label with header, game art, ESRB/PEGI badge, Nintendo logo, Official Seal and NTR/TWL code)
 * at exact 517×564 card proportions. Unknown/unprofiled games fall back to the DS shell texture
 * with a clean missing-cover label. The placeholder image from the 3D model is never bundled.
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
    val cartScan = remember(game.id, game.gameCode, game.cleanTitle) {
        loadCartScan(context, game.gameCode, game.cleanTitle)
    }

    BoxWithConstraints(
        modifier = modifier.aspectRatio(DS_CARTRIDGE_ASPECT_RATIO)
    ) {
        val w = maxWidth
        val h = maxHeight
        val k = (w / 112.dp).coerceIn(0.56f, 1.32f)
        val corner = 5.dp * k
        val blCorner = 9.5.dp * k
        if (cartScan != null) {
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
                Image(
                    bitmap = cartScan.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    colorFilter = if (unsupported) ColorFilter.colorMatrix(grayMatrix) else null,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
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
                        run {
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
                    // Printed footer strip: ESRB rating badge, red Nintendo logo,
                    // gold Official Nintendo Seal, and NTR/TWL region code.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(h * FOOTER_FRACTION)
                            .background(if (unsupported) Color(0xFF74757E) else Color(0xFFFBFCFC))
                    ) {
                        val innerH = h * FOOTER_VISIBLE_FRACTION
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(innerH)
                                .align(Alignment.TopCenter)
                                .padding(horizontal = w * 0.047f)
                                .alpha(if (unsupported) 0.45f else 1f)
                        ) {
                            val rating = RATING_BY_CODE[game.gameCode.uppercase()]
                            val esrbRes = rating?.let { ESRB_DRAWABLE[it] }
                            if (esrbRes != null) {
                                val badgeH = innerH * 0.78f
                                Image(
                                    painter = painterResource(esrbRes),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .height(badgeH)
                                        .width(badgeH * (330f / 461f))
                                )
                            }
                            val logoH = innerH * 0.30f
                            Image(
                                painter = painterResource(R.drawable.nintendo_logo),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .height(logoH)
                                    .width(logoH * (500f / 124f))
                            )
                            val codePrefix = if (game.system.contains("DSi", ignoreCase = true)) "TWL" else "NTR"
                            val labelCode = "$codePrefix-${game.gameCode.uppercase()}-USA"
                            Column(
                                modifier = Modifier.align(Alignment.CenterEnd),
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.Center
                            ) {
                                val sealH = innerH * 0.64f
                                Image(
                                    painter = painterResource(R.drawable.nintendo_seal),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .height(sealH)
                                        .width(sealH * (500f / 385f))
                                )
                                Spacer(Modifier.height(innerH * 0.015f))
                                Text(
                                    text = labelCode,
                                    color = Color(0xFF26262A),
                                    fontSize = (4.0f * k).coerceAtLeast(3.1f).sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.1.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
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
}

@Volatile
private var cartTitleCodeMap: Map<String, String>? = null

private fun normalizeCartTitle(value: String): String {
    return value.lowercase()
        .replace("&", "and")
        .replace("é", "e")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
}

private fun resolveCodeFromTitle(context: Context, cleanTitle: String): String? {
    val key = normalizeCartTitle(cleanTitle)
    if (key.isBlank()) return null
    val map = cartTitleCodeMap ?: runCatching {
        context.assets.open("carts_titles.txt").bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val parts = line.split('|', limit = 2)
                if (parts.size == 2) normalizeCartTitle(parts[1]) to parts[0].trim().uppercase() else null
            }.toMap()
        }
    }.getOrNull() ?: emptyMap()
    cartTitleCodeMap = map
    return map[key]
}

internal fun loadCartScan(context: Context, gameCode: String, cleanTitle: String): Bitmap? {
    val rawCode = gameCode.trim().uppercase().filter { it.isLetterOrDigit() }.take(4)
    val codes = buildList {
        if (rawCode.length == 4) add(rawCode)
        resolveCodeFromTitle(context, cleanTitle)?.let { if (it != rawCode) add(it) }
    }
    // 1) Bundled authentic Nintendo DS cartridge front scan (full shell + label)
    for (code in codes) {
        runCatching {
            context.assets.open("carts/$code.webp").use { stream -> BitmapFactory.decodeStream(stream) }
        }.getOrNull()?.let { return it }
    }
    // 2) Optional user-provided override in app storage
    val dir = File(context.filesDir, "covers")
    for (code in codes) {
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
    }
    return null
}

/**
 * Empty-state illustration using the same authentic DS shell texture with a neutral label.
 */
@Composable
fun EmptyDsCartridgeGlyph(modifier: Modifier = Modifier, width: Dp = 84.dp) {
    val c = FlipColors.current
    val corner = 5.dp
    val blCorner = 9.5.dp
    val shape = remember { DsCartridgeShape(cornerRadius = corner, bottomLeftRadius = blCorner) }
    BoxWithConstraints(
        modifier = modifier
            .width(width)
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
                    .height(h * FOOTER_FRACTION)
                    .align(Alignment.BottomCenter)
                    .background(c.surface)
            )
            Icon(
                imageVector = Icons.Default.VideogameAsset,
                contentDescription = null,
                tint = c.textMuted,
                modifier = Modifier.align(Alignment.Center).size((width.value * 0.333f).dp)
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
