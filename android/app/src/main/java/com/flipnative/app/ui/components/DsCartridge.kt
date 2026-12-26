package com.flipnative.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.R
import com.flipnative.app.data.ArtworkManager
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.FlipColors

/** Authentic Nintendo DS cartridge front texture ratio (517 × 564). */
const val DS_CARTRIDGE_ASPECT_RATIO = 517f / 564f

internal const val FOOTER_FRACTION = 0.155f
internal const val FOOTER_VISIBLE_FRACTION = 0.128f

private val ESRB_DRAWABLE = mapOf(
    "E" to R.drawable.esrb_e,
    "E10" to R.drawable.esrb_e10,
    "T" to R.drawable.esrb_t,
    "M" to R.drawable.esrb_m
)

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
 * 1:1 Nintendo DS Cartridge Cover.
 *
 * Priority:
 *  1. Bundled authentic retail DS cartridge scan (`assets/carts/<CODE>.webp`)
 *  2. Automatically scraped GameTDB high-res box art framed inside the real DS cartridge shell
 *  3. Sleek generated DS cartridge label featuring the game's 32×32 ROM banner icon & title
 *
 * Every single DS / DSi game renders as an authentic physical Nintendo DS cartridge — never locked.
 */
@Composable
fun DsCartridgeCover(
    game: GameEntry,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
    autoScrape: Boolean = true,
    artworkRevision: Int = 0
) {
    val context = LocalContext.current
    val bundledScan = remember(game.id, game.gameCode, game.cleanTitle) {
        loadBundledCartScan(context, game.gameCode, game.cleanTitle)
    }
    var scrapedArt by remember(game.gameCode, artworkRevision) {
        mutableStateOf(
            if (bundledScan == null) ArtworkManager.loadCachedBoxArt(context, game.gameCode) else null
        )
    }

    LaunchedEffect(game.gameCode, autoScrape, artworkRevision) {
        if (bundledScan == null && scrapedArt == null && autoScrape) {
            scrapedArt = ArtworkManager.fetchOrLoadBoxArt(context, game.gameCode, allowNetwork = true)
        }
    }

    BoxWithConstraints(
        modifier = modifier.aspectRatio(DS_CARTRIDGE_ASPECT_RATIO)
    ) {
        val w = maxWidth
        val h = maxHeight
        val k = (w / 112.dp).coerceIn(0.56f, 1.32f)
        val corner = 5.dp * k
        val blCorner = 9.5.dp * k

        if (bundledScan != null) {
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
                    bitmap = bundledScan.asImageBitmap(),
                    contentDescription = game.cleanTitle,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF1A1D28), Color(0xFF0A0B10))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            val art = scrapedArt
                            if (art != null && !art.isRecycled) {
                                Image(
                                    bitmap = art.asImageBitmap(),
                                    contentDescription = game.cleanTitle,
                                    contentScale = ContentScale.Crop,
                                    filterQuality = FilterQuality.High,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp * k),
                                    modifier = Modifier.padding(horizontal = 4.dp * k)
                                ) {
                                    if (game.icon != null) {
                                        Image(
                                            bitmap = game.icon.asImageBitmap(),
                                            contentDescription = null,
                                            filterQuality = FilterQuality.None,
                                            modifier = Modifier.size((36f * k).dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.VideogameAsset,
                                            contentDescription = null,
                                            tint = Color(0xFFA0A5B8),
                                            modifier = Modifier.size((24f * k).dp)
                                        )
                                    }
                                    Text(
                                        text = game.cleanTitle,
                                        color = Color(0xFFE8ECF5),
                                        fontSize = (6.4f * k).coerceAtLeast(4.8f).sp,
                                        lineHeight = (7.6f * k).coerceAtLeast(5.6f).sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Printed DS cartridge footer strip
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(h * FOOTER_FRACTION)
                                .background(Color(0xFFFBFCFC))
                        ) {
                            val innerH = h * FOOTER_VISIBLE_FRACTION
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(innerH)
                                    .align(Alignment.TopCenter)
                                    .padding(horizontal = w * 0.047f)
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

                // Authentic Nintendo DS plastic cartridge shell frame
                Image(
                    painter = painterResource(R.drawable.cartridge_front),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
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

internal fun loadBundledCartScan(context: Context, gameCode: String, cleanTitle: String): Bitmap? {
    val rawCode = gameCode.trim().uppercase().filter { it.isLetterOrDigit() }.take(4)
    val codes = buildList {
        if (rawCode.length == 4) add(rawCode)
        resolveCodeFromTitle(context, cleanTitle)?.let { if (it != rawCode) add(it) }
    }
    for (code in codes) {
        runCatching {
            context.assets.open("carts/$code.webp").use { stream -> BitmapFactory.decodeStream(stream) }
        }.getOrNull()?.let { return it }
    }
    return null
}

@Composable
fun EmptyDsCartridgeGlyph(modifier: Modifier = Modifier, width: Dp = 84.dp) {
    val c = FlipColors.current
    val shape = remember { DsCartridgeShape(cornerRadius = 5.dp, bottomLeftRadius = 9.5.dp) }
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
