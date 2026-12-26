package com.flipnative.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Authentic Nintendo DS cartridge front texture ratio (517 × 564). */
const val DS_CARTRIDGE_ASPECT_RATIO = 517f / 564f

internal const val FOOTER_FRACTION = 0.155f
internal const val FOOTER_VISIBLE_FRACTION = 0.128f

// Transparent sticker window inside cartridge_front.png (517 × 564 shell overlay): left 46 px,
// right 470 px, top 102–112 px (curved seam under the printed "NINTENDO DS" header band), bottom
// 495 px with the 45° chamfered bottom-left corner. The label rect is expanded a couple of pixels
// past the window so the sticker always tucks under the opaque shell rim (zero background slivers),
// and is expressed as fractions of the full cartridge so it stays pixel-registered at any size.
private const val LABEL_LEFT_FRACTION = 44f / 517f
private const val LABEL_TOP_FRACTION = 100f / 564f
private const val LABEL_WIDTH_FRACTION = 428f / 517f
private const val LABEL_HEIGHT_FRACTION = 397f / 564f

// GameTDB DS box scans are flat wraps: the vertical "NINTENDO DS" spine takes the left ~17 %.
private const val BOX_SPINE_FRACTION = 0.172f

// Aspect of the sticker art area (label width / label height minus the footer strip) in pixels.
private const val LABEL_ART_ASPECT = 428f / (397f - FOOTER_VISIBLE_FRACTION * 564f)

// Largest prepared sticker art kept per composition; bigger than any on-screen cart needs, small
// enough that a full library page of prepared labels stays light.
private const val LABEL_ART_MAX_WIDTH = 512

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
 * Sticker window silhouette cut into the cartridge shell: a label with the DS's signature 45°
 * chamfered bottom-left corner and softly rounded bottom-right corner. The top corners stay square
 * (the overlay's printed "NINTENDO DS" header covers them) and the radii are a touch tighter than
 * the overlay's cut-out, so the label is always a superset of the window — it tucks under the opaque
 * shell rim with zero background slivers while the overlay hides any overhang.
 */
private class DsLabelWindowShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = size.minDimension * 0.018f
        val chamfer = size.minDimension * 0.072f
        val w = size.width
        val h = size.height
        return Outline.Generic(
            Path().apply {
                moveTo(0f, 0f)
                lineTo(w, 0f)
                lineTo(w, h - r)
                quadraticTo(w, h, w - r, h)
                lineTo(chamfer, h)
                lineTo(0f, h - chamfer)
                close()
            }
        )
    }
}

/**
 * 1:1 Nintendo DS Cartridge Cover.
 *
 * Priority:
 *  1. Bundled authentic retail DS cartridge scan (`assets/carts/<CODE>.webp`)
 *  2. Automatically scraped GameTDB box art dressed as a printed DS sticker inside the real cartridge shell
 *  3. Polished generated DS label featuring the game's 32×32 ROM banner icon, title & official footer
 *
 * Every single DS / DSi game renders as an authentic physical Nintendo DS cartridge — never locked.
 *
 * Threading contract: composition only reads in-memory caches. Bundled asset decodes, disk cover
 * decodes, sticker preparation and network scrapes all run on [Dispatchers.IO] from [LaunchedEffect],
 * so scrolling the library never decodes images on the main thread.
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
    // Seeded from memory caches only — never touches disk or assets during composition.
    var bundledScan by remember(game.gameCode, game.cleanTitle) {
        mutableStateOf(peekBundledCartScan(game.gameCode, game.cleanTitle))
    }
    var scrapedArt by remember(game.gameCode, artworkRevision) {
        mutableStateOf(
            if (bundledScan == null) ArtworkManager.peekCachedBoxArt(game.gameCode) else null
        )
    }
    // Sticker-ready art derived from [scrapedArt] (spine trimmed); built on IO, never on the main thread.
    var labelArt by remember(game.gameCode, artworkRevision) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(game.gameCode, game.cleanTitle, autoScrape, artworkRevision) {
        if (bundledScan != null) return@LaunchedEffect
        val appContext = context.applicationContext

        // Stage 1 — authentic bundled retail scan (asset decode on IO). Always wins over scraped art.
        var scan = peekBundledCartScan(game.gameCode, game.cleanTitle)
        if (scan == null) {
            scan = withContext(Dispatchers.IO) {
                runCatching {
                    loadBundledCartScanShared(appContext, game.gameCode, game.cleanTitle)
                }.getOrNull()
            }
        }
        if (scan != null && !scan.isRecycled) {
            bundledScan = scan
            scrapedArt = null
            labelArt = null
            return@LaunchedEffect
        }
        if (!isActive) return@LaunchedEffect

        // Stage 2 — disk-cached scraped / user cover (decode + sticker trim on IO).
        val cached = scrapedArt?.takeIf { !it.isRecycled } ?: withContext(Dispatchers.IO) {
            runCatching { ArtworkManager.loadCachedBoxArt(appContext, game.gameCode) }.getOrNull()
        }
        if (cached != null && !cached.isRecycled) {
            val prepared = withContext(Dispatchers.IO) { prepareLabelArt(cached) }
            if (prepared != null && !prepared.isRecycled) {
                scrapedArt = cached
                labelArt = prepared
            }
            return@LaunchedEffect
        }
        if (!isActive) return@LaunchedEffect

        // Stage 3 — scrape GameTDB only when the cover is still missing and scraping is allowed.
        if (autoScrape) {
            val fetched = withContext(Dispatchers.IO) {
                runCatching {
                    ArtworkManager.fetchOrLoadBoxArt(appContext, game.gameCode, allowNetwork = true)
                }.getOrNull()
            }
            if (fetched != null && !fetched.isRecycled) {
                val prepared = withContext(Dispatchers.IO) { prepareLabelArt(fetched) }
                if (prepared != null && !prepared.isRecycled) {
                    scrapedArt = fetched
                    labelArt = prepared
                }
            }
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

        val scan = bundledScan?.takeIf { !it.isRecycled }
        val art = if (scan == null) labelArt?.takeIf { !it.isRecycled } else null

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
            if (scan != null) {
                Image(
                    bitmap = remember(scan) { scan.asImageBitmap() },
                    contentDescription = game.cleanTitle,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                DsStickerLabel(
                    game = game,
                    art = art,
                    cartWidth = w,
                    cartHeight = h,
                    k = k
                )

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

/**
 * The physical sticker seated inside the shell window: art area (scraped cover or generated label)
 * plus the printed white DS footer strip, clipped to the window silhouette and aligned to the
 * transparent cut-out of `cartridge_front.png`.
 */
@Composable
private fun DsStickerLabel(
    game: GameEntry,
    art: Bitmap?,
    cartWidth: Dp,
    cartHeight: Dp,
    k: Float
) {
    val labelShape = remember { DsLabelWindowShape() }
    val footerHeight = cartHeight * FOOTER_VISIBLE_FRACTION
    val footerInset = cartWidth * 0.033f

    Box(
        modifier = Modifier
            .offset(
                x = cartWidth * LABEL_LEFT_FRACTION,
                y = cartHeight * LABEL_TOP_FRACTION
            )
            .size(
                width = cartWidth * LABEL_WIDTH_FRACTION,
                height = cartHeight * LABEL_HEIGHT_FRACTION
            )
            .clip(labelShape)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (art != null) {
                    ScrapedBoxArtLabel(
                        art = art,
                        contentDescription = game.cleanTitle,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    GeneratedStickerLabel(game = game, k = k, modifier = Modifier.fillMaxSize())
                }
            }
            DsStickerFooter(
                game = game,
                k = k,
                footerHeight = footerHeight,
                footerInset = footerInset,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(footerHeight)
            )
        }
    }
}

/**
 * Dresses scraped GameTDB box art as a printed DS sticker rather than a raw box cover:
 *  - the flat box's vertical "NINTENDO DS" spine is trimmed off beforehand (see [prepareLabelArt]),
 *  - the cover is cropped top-aligned ([Alignment.TopCenter] + [ContentScale.Crop]) so the game's
 *    title / key art survives while the box cover's own ratings band, seal and publisher footer fall
 *    outside the window (no duplicate border, no duplicate footer),
 *  - a slight over-scale shaves residual scan edges,
 *  - subtle top/bottom scrims melt the art into the shell's header band and the white footer strip.
 */
@Composable
private fun ScrapedBoxArtLabel(
    art: Bitmap,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.background(Color(0xFF0B0D13))) {
        Image(
            bitmap = remember(art) { art.asImageBitmap() },
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            filterQuality = FilterQuality.High,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Nudge past the scan's own edge so no white box rim shows inside the shell.
                    scaleX = 1.03f
                    scaleY = 1.03f
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
        )
        // Top scrim tucks the art under the "NINTENDO DS" header; bottom scrim grounds it into the footer.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Black.copy(alpha = 0.30f),
                        0.14f to Color.Transparent,
                        0.62f to Color.Transparent,
                        0.86f to Color.Black.copy(alpha = 0.20f),
                        1.00f to Color.Black.copy(alpha = 0.42f)
                    )
                )
        )
    }
}

/**
 * Polished generated DS label shown while artwork loads and as the final fallback: an accent
 * gradient derived from the game's ROM icon (or the active theme), a framed pixel-perfect icon, a
 * confident title and the official footer. Cheap enough to render on the main thread.
 */
@Composable
private fun GeneratedStickerLabel(game: GameEntry, k: Float, modifier: Modifier = Modifier) {
    val palette = FlipColors.current
    val accent = remember(game.id, game.icon, palette.primary) {
        val ico = game.icon
        if (ico != null && !ico.isRecycled) {
            runCatching { Color(ArtworkManager.extractAccentColor(ico)) }.getOrNull() ?: palette.primary
        } else {
            palette.primary
        }
    }
    val topColor = remember(accent) { lerp(accent, Color.White, 0.24f) }
    val midColor = remember(accent) { lerp(accent, Color.Black, 0.20f) }
    val baseColor = remember(accent) { lerp(accent, Color.Black, 0.64f) }

    Box(
        modifier = modifier.drawBehind {
            drawRect(Brush.verticalGradient(listOf(topColor, midColor, baseColor)))
            // Soft studio light pooling behind the icon.
            drawRect(
                Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.24f),
                    radius = size.width * 0.85f
                )
            )
            // Faint diagonal laminate sheen.
            drawRect(
                Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.07f), Color.Transparent),
                    start = Offset.Zero,
                    end = Offset(size.width * 0.9f, size.height * 0.7f)
                )
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 5.dp * k),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp * k)
            ) {
                val tileShape = remember { RoundedCornerShape(percent = 26) }
                Box(
                    modifier = Modifier
                        .size(32.dp * k)
                        .clip(tileShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(1.dp * k, Color.White.copy(alpha = 0.26f), tileShape)
                        .padding(4.dp * k),
                    contentAlignment = Alignment.Center
                ) {
                    val ico = game.icon
                    if (ico != null && !ico.isRecycled) {
                        Image(
                            bitmap = remember(ico) { ico.asImageBitmap() },
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.VideogameAsset,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.86f),
                            modifier = Modifier.fillMaxSize(0.72f)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .width(16.dp * k)
                        .height((1.5f * k).dp.coerceAtLeast(1.dp))
                        .background(Color.White.copy(alpha = 0.42f), RoundedCornerShape(50))
                )
                Text(
                    text = game.cleanTitle,
                    color = Color(0xFFF7FAFF),
                    fontSize = (7.8f * k).coerceAtLeast(4.6f).sp,
                    lineHeight = (9.2f * k).coerceAtLeast(5.4f).sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.2.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.55f),
                            offset = Offset(0f, 1.5f),
                            blurRadius = 4f
                        )
                    )
                )
            }
        }
    }
}

/** Printed white DS footer strip: ESRB rating, Nintendo logo, Official Seal and NTR/TWL serial. */
@Composable
private fun DsStickerFooter(
    game: GameEntry,
    k: Float,
    footerHeight: Dp,
    footerInset: Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(listOf(Color(0xFFFDFEFE), Color(0xFFF3F6F7)))
        )
    ) {
        // Hairline print seam between the artwork and the footer strip.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0x14000000))
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = footerInset)
        ) {
            val rating = RATING_BY_CODE[game.gameCode.uppercase()]
            val esrbRes = rating?.let { ESRB_DRAWABLE[it] }
            if (esrbRes != null) {
                val badgeH = footerHeight * 0.78f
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
            val logoH = footerHeight * 0.30f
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
                val sealH = footerHeight * 0.64f
                Image(
                    painter = painterResource(R.drawable.nintendo_seal),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .height(sealH)
                        .width(sealH * (500f / 385f))
                )
                Spacer(Modifier.height(footerHeight * 0.015f))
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

// ---------------------------------------------------------------------------------------------
// Artwork preparation
// ---------------------------------------------------------------------------------------------

/**
 * Converts a scraped cover bitmap into sticker-ready art without ever recycling [src] (the source
 * is the shared, cache-owned bitmap from [ArtworkManager]). The result is a new bitmap owned by the
 * composition — or [src] itself when nothing needs cropping.
 *
 * GameTDB DS covers are flat box wraps: a spine strip with a dark vertical crease occupies the left
 * ~17 % of a ~1.13 aspect image. This trims the spine, then takes the top-aligned sticker window so
 * the game's title / key art is preserved while the box cover's own bottom ratings band, seal and
 * publisher footer fall away. Front-only custom covers (portrait-ish aspect) skip the spine trim.
 */
private fun prepareLabelArt(src: Bitmap): Bitmap? {
    if (src.isRecycled || src.width < 16 || src.height < 16) return null
    return runCatching { cropToStickerWindow(src) }.getOrNull() ?: src.takeIf { !it.isRecycled }
}

private fun cropToStickerWindow(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    val aspect = w.toFloat() / h.toFloat()

    // 1. Drop the flat box's "NINTENDO DS" spine (left ~17 %) when this looks like a full box wrap.
    val spineCut = if (aspect in 1.06f..1.25f) {
        (w * BOX_SPINE_FRACTION).toInt().coerceIn(0, w - 16)
    } else 0
    val frontW = w - spineCut
    if (frontW < 16) return src

    // 2. Top-aligned sticker window: crop the width to the label-art aspect, anchored to the top.
    val cropW: Int
    val cropH: Int
    if (frontW.toFloat() / h.toFloat() >= LABEL_ART_ASPECT) {
        cropH = h
        cropW = (h * LABEL_ART_ASPECT).toInt().coerceIn(1, frontW)
    } else {
        cropW = frontW
        cropH = (frontW / LABEL_ART_ASPECT).toInt().coerceIn(1, h)
    }
    val left = spineCut + (frontW - cropW) / 2
    val region = Bitmap.createBitmap(src, left, 0, cropW, cropH)
    if (region === src) return region

    // 3. Cap resolution so a screen full of prepared labels stays memory-light.
    if (region.width <= LABEL_ART_MAX_WIDTH) return region
    val dstW = LABEL_ART_MAX_WIDTH
    val dstH = (region.height.toLong() * dstW / region.width).toInt().coerceAtLeast(1)
    val scaled = runCatching { Bitmap.createScaledBitmap(region, dstW, dstH, true) }.getOrNull()
        ?: return region
    if (scaled !== region) {
        region.recycle() // derived copy we own; [src] is untouched
        return scaled
    }
    return region
}

// ---------------------------------------------------------------------------------------------
// Bundled retail scan cache
// ---------------------------------------------------------------------------------------------

private const val BUNDLED_SCAN_CACHE_ENTRIES = 32

/**
 * Decoded bundled retail cart scans (`assets/carts/<CODE>.webp`), shared by every 2D and 3D
 * cartridge composition so scrolling the library never decodes the same webp from disk twice.
 *
 * Invariant: entries are cache-owned and are NEVER recycled (LruCache eviction only drops the
 * reference) because in-flight compositions may still be drawing them.
 */
private val bundledScanCache = object : LruCache<String, Bitmap>(BUNDLED_SCAN_CACHE_ENTRIES) {
    override fun sizeOf(key: String, value: Bitmap): Int = 1
}

/** raw code + title pairs already known to have no bundled scan, so misses never re-hit disk. */
private val bundledScanMisses = ConcurrentHashMap.newKeySet<String>()
private val bundledScanLock = Any()

private fun rawCartCode(gameCode: String): String =
    gameCode.trim().uppercase().filter { it.isLetterOrDigit() }.take(4)

private fun bundledScanMissKey(gameCode: String, cleanTitle: String): String =
    rawCartCode(gameCode) + "|" + normalizeCartTitle(cleanTitle)

/** Memory-only title → code lookup; never loads `carts_titles.txt` from disk. */
private fun peekCodeFromTitle(cleanTitle: String): String? {
    val key = normalizeCartTitle(cleanTitle)
    if (key.isBlank()) return null
    return cartTitleCodeMap?.get(key)
}

private fun memoryScanKeys(gameCode: String, cleanTitle: String): List<String> = buildList {
    val raw = rawCartCode(gameCode)
    if (raw.length == 4) add(raw)
    peekCodeFromTitle(cleanTitle)?.let { if (it != raw) add(it) }
}

/**
 * Memory-only peek at a decoded bundled cart scan — never touches disk, never decodes, never recycles.
 * The returned bitmap is shared cache-owned memory: draw it, never recycle it.
 */
internal fun peekBundledCartScan(gameCode: String, cleanTitle: String): Bitmap? {
    for (key in memoryScanKeys(gameCode, cleanTitle)) {
        val bmp = bundledScanCache.get(key) ?: continue
        if (!bmp.isRecycled) return bmp
        bundledScanCache.remove(key)
    }
    return null
}

private fun loadBundledCartScanLocked(context: Context, gameCode: String, cleanTitle: String): Bitmap? {
    val raw = rawCartCode(gameCode)
    val codes = buildList {
        if (raw.length == 4) add(raw)
        resolveCodeFromTitle(context, cleanTitle)?.let { if (it != raw) add(it) }
    }
    for (code in codes) {
        val cached = bundledScanCache.get(code) ?: continue
        if (!cached.isRecycled) return cached
        bundledScanCache.remove(code)
    }
    val missKey = bundledScanMissKey(gameCode, cleanTitle)
    if (bundledScanMisses.contains(missKey)) return null
    for (code in codes) {
        val decoded = runCatching {
            context.assets.open("carts/$code.webp").use { stream -> BitmapFactory.decodeStream(stream) }
        }.getOrNull()
        if (decoded != null) {
            bundledScanCache.put(code, decoded)
            return decoded
        }
    }
    bundledScanMisses.add(missKey)
    return null
}

/**
 * Shared cache-owned bundled scan lookup used by [DsCartridgeCover]. Performs asset/disk I/O on a
 * cache miss, so call it from [Dispatchers.IO]. The returned bitmap must never be recycled.
 */
internal fun loadBundledCartScanShared(context: Context, gameCode: String, cleanTitle: String): Bitmap? {
    peekBundledCartScan(gameCode, cleanTitle)?.let { return it }
    return synchronized(bundledScanLock) { loadBundledCartScanLocked(context, gameCode, cleanTitle) }
}

/**
 * Loads a bundled retail cart scan. Served from [bundledScanCache], so repeated calls never decode
 * from disk again.
 *
 * Callers own the returned bitmap and may recycle it (Cartridge3D does), so a memory copy is handed
 * out while the shared cache entry stays alive for every other cartridge on screen.
 */
internal fun loadBundledCartScan(context: Context, gameCode: String, cleanTitle: String): Bitmap? {
    val shared = loadBundledCartScanShared(context, gameCode, cleanTitle) ?: return null
    val owned = runCatching { shared.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
    if (owned != null && !owned.isRecycled) return owned
    // Copy failed (OOM): detach the shared entry and hand ownership of it to the caller.
    for (key in memoryScanKeys(gameCode, cleanTitle)) {
        if (bundledScanCache.get(key) === shared) bundledScanCache.remove(key)
    }
    return shared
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
