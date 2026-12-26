package com.flipnative.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Automatic Nintendo DS / DSi Artwork & Background Scraper + Cache.
 *
 * Uses GameTDB's direct 4-character DS Game Code CDN (coverHQ -> coverM -> cover -> coverS)
 * so EVERY retail Nintendo DS and DSi game across US/EU/JP/KR regions gets high-resolution
 * box art for both:
 *  1. Authentic 2D/3D DS cartridge cover composition (when no bundled cart scan exists), and
 *  2. Full-bleed blurred game backgrounds on the launch/loading screen!
 */
object ArtworkManager {
    private val downloadSemaphore = Semaphore(4)
    private val failedCodes = ConcurrentHashMap.newKeySet<String>()

    // All cover bitmaps held here are cache-owned: LruCache eviction only drops the reference and
    // never recycles, so bitmaps handed to callers stay valid for as long as a composition draws them.
    private val coverMemCache = object : LruCache<String, Bitmap>(40) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }
    private val bgMemCache = object : LruCache<String, Bitmap>(12) {}
    private val blurredBgMemCache = object : LruCache<String, Bitmap>(12) {}

    fun coverCacheDir(context: Context): File = File(context.filesDir, "art_cache/covers").apply { mkdirs() }
    fun customBgDir(context: Context): File = File(context.filesDir, "backgrounds").apply { mkdirs() }
    fun customCoverDir(context: Context): File = File(context.filesDir, "covers").apply { mkdirs() }

    private fun cleanCode(code: String): String =
        code.trim().uppercase().filter { it.isLetterOrDigit() }.take(4)

    fun regionCandidatesForCode(code: String): List<String> {
        val c = cleanCode(code)
        val primary = when (c.getOrNull(3)) {
            'E' -> "US"
            'J' -> "JA"
            'K' -> "KO"
            'F' -> "FR"
            'D' -> "DE"
            'S' -> "ES"
            'I' -> "IT"
            'P', 'O', 'X', 'Y', 'Z', 'U', 'H', 'V' -> "EN"
            else -> "US"
        }
        return listOf(primary, "US", "EN", "JA").distinct()
    }

    /**
     * Fast memory-only cover lookup for scraped or user-provided artwork: never touches disk or
     * network, never decodes. Returns the cache-owned bitmap (never recycled here, so callers can
     * draw it safely; callers must not recycle it either).
     */
    fun peekCachedBoxArt(gameCode: String): Bitmap? {
        val code = cleanCode(gameCode)
        if (code.length != 4) return null
        val bmp = coverMemCache.get(code) ?: return null
        if (bmp.isRecycled) {
            coverMemCache.remove(code)
            return null
        }
        return bmp
    }

    /** Stores a cache-owned cover bitmap in memory. Cached bitmaps are never recycled. */
    private fun putCoverInMemory(code: String, bitmap: Bitmap) {
        if (code.length != 4 || bitmap.isRecycled) return
        coverMemCache.put(code, bitmap)
    }

    /**
     * Synchronous disk/memory lookup for a scraped or user-provided cover bitmap.
     * Serves memory hits via [peekCachedBoxArt]; a miss decodes from disk, so call it off the main
     * thread. Returns the cache-owned bitmap: never recycled while returned.
     */
    fun loadCachedBoxArt(context: Context, gameCode: String): Bitmap? {
        val code = cleanCode(gameCode)
        if (code.length != 4) return null
        peekCachedBoxArt(code)?.let { return it }

        val custom = listOf("png", "jpg", "jpeg", "webp")
            .map { File(customCoverDir(context), "$code.$it") }
            .firstOrNull { it.isFile && it.length() > 100L }
        val cached = listOf("jpg", "png", "webp")
            .map { File(coverCacheDir(context), "$code.$it") }
            .firstOrNull { it.isFile && it.length() > 100L }
        val file = custom ?: cached ?: return null

        val bmp = runCatching { decodeSampledBitmap(file, 720, 720) }.getOrNull() ?: return null
        if (bmp.isRecycled) return null
        putCoverInMemory(code, bmp)
        return bmp
    }

    /** Scrapes high-res DS box art from GameTDB by 4-char ROM game code if not yet cached. */
    suspend fun fetchOrLoadBoxArt(
        context: Context,
        gameCode: String,
        allowNetwork: Boolean = true,
        forceRefresh: Boolean = false
    ): Bitmap? {
        val code = cleanCode(gameCode)
        if (code.length != 4 || code == "XXXX") return null
        if (!forceRefresh) {
            loadCachedBoxArt(context, code)?.let { return it }
            if (!allowNetwork || failedCodes.contains(code)) return null
        } else {
            failedCodes.remove(code)
            coverMemCache.remove(code)
            bgMemCache.remove(code)
            blurredBgMemCache.remove(code)
        }

        return withContext(Dispatchers.IO) {
            downloadSemaphore.withPermit {
                if (!forceRefresh) {
                    loadCachedBoxArt(context, code)?.let { return@withPermit it }
                }
                val regions = regionCandidatesForCode(code)
                val urls = buildList {
                    for (r in regions) add("https://art.gametdb.com/ds/coverHQ/$r/$code.jpg")
                    for (r in regions) add("https://art.gametdb.com/ds/coverM/$r/$code.jpg")
                    for (r in regions) add("https://art.gametdb.com/ds/cover/$r/$code.jpg")
                    for (r in regions) add("https://art.gametdb.com/ds/coverS/$r/$code.png")
                }
                for (urlStr in urls) {
                    val bytes = downloadImageBytes(urlStr)
                    if (bytes != null && bytes.size > 1500) {
                        val ext = if (urlStr.endsWith(".png")) "png" else "jpg"
                        val outFile = File(coverCacheDir(context), "$code.$ext")
                        runCatching { outFile.writeBytes(bytes) }
                        val bmp = runCatching { decodeSampledBytes(bytes, 720, 720) }.getOrNull()
                        if (bmp != null && !bmp.isRecycled) {
                            putCoverInMemory(code, bmp)
                            LogManager.i("Artwork", "Scraped DS artwork for $code from $urlStr (${bytes.size / 1024} KB)")
                            return@withPermit bmp
                        }
                    }
                }
                failedCodes.add(code)
                null
            }
        }
    }

    /**
     * Loads the best full-bleed artwork bitmap for the game's loading screen background:
     * 1. User custom backdrop in files/backgrounds/<CODE>.*
     * 2. Scraped high-res GameTDB cover art
     * 3. Bundled cartridge scan cropped cleanly to its artwork window (no plastic border)
     */
    suspend fun loadGameBackground(
        context: Context,
        gameCode: String,
        cleanTitle: String,
        allowNetwork: Boolean = true
    ): Bitmap? {
        val code = cleanCode(gameCode)
        bgMemCache.get(code)?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(Dispatchers.IO) {
            // 1. Custom user background
            val customBg = listOf("png", "jpg", "jpeg", "webp")
                .map { File(customBgDir(context), "$code.$it") }
                .firstOrNull { it.isFile && it.length() > 100L }
            if (customBg != null) {
                runCatching { decodeSampledBitmap(customBg, 960, 960) }.getOrNull()?.let { bmp ->
                    bgMemCache.put(code, bmp)
                    return@withContext bmp
                }
            }

            // 2. Pick the highest-quality source available for this game:
            //    prefer a high-resolution scraped GameTDB cover (768x680 coverHQ) when it is genuinely
            //    hi-res; otherwise use the bundled authentic cartridge scan crop. Low-res scrape
            //    thumbnails (coverS) are skipped in favour of the bundled scan, and bundled scans are
            //    used as fallback if offline scraping fails.
            val scraped = runCatching {
                fetchOrLoadBoxArt(context, code, allowNetwork = allowNetwork)
            }.getOrNull()?.takeIf { !it.isRecycled }
            val bundled = runCatching {
                context.assets.open("carts/$code.webp").use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.takeIf { !it.isRecycled }
            val scrapedIsHiRes = scraped != null && scraped.width >= 480
            if (scraped != null && (scrapedIsHiRes || bundled == null)) {
                bgMemCache.put(code, scraped)
                return@withContext scraped
            }
            if (bundled != null) {
                val x = (bundled.width * 0.10f).toInt().coerceAtLeast(0)
                val y = (bundled.height * 0.19f).toInt().coerceAtLeast(0)
                val w = (bundled.width * 0.80f).toInt().coerceIn(1, bundled.width - x)
                val h = (bundled.height * 0.54f).toInt().coerceIn(1, bundled.height - y)
                val cropped = runCatching { Bitmap.createBitmap(bundled, x, y, w, h) }.getOrDefault(bundled)
                if (cropped !== bundled) bundled.recycle()
                bgMemCache.put(code, cropped)
                return@withContext cropped
            }
            scraped?.let { bgMemCache.put(code, it) }
            scraped
        }
    }

    /**
     * Produces a lush, buttery-smooth pre-blurred background bitmap that works identically across
     * Android 8.0–15+ (no RenderEffect API 31 limitation) using a fast downscaled multi-pass blur.
     */
    suspend fun loadBlurredBackground(
        context: Context,
        gameCode: String,
        cleanTitle: String,
        allowNetwork: Boolean = true
    ): Bitmap? {
        val code = cleanCode(gameCode)
        blurredBgMemCache.get(code)?.takeIf { !it.isRecycled }?.let { return it }
        val raw = loadGameBackground(context, code, cleanTitle, allowNetwork) ?: return null
        return withContext(Dispatchers.Default) {
            val blurred = createFastGaussianBlur(raw, targetWidth = 300, radius = 18)
            blurredBgMemCache.put(code, blurred)
            blurred
        }
    }

    /** Extracts a rich, harmonious ambient accent color from a game's artwork or icon. */
    fun extractAccentColor(bitmap: Bitmap?): Int {
        if (bitmap == null || bitmap.isRecycled) return Color.rgb(110, 155, 220)
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return Color.rgb(110, 155, 220)
        var bestScore = -1f
        var bestColor = Color.rgb(110, 155, 220)
        val hsv = FloatArray(3)
        val stepX = (w / 14).coerceAtLeast(1)
        val stepY = (h / 14).coerceAtLeast(1)
        for (y in (h / 6) until (h * 5 / 6) step stepY) {
            for (x in (w / 6) until (w * 5 / 6) step stepX) {
                val px = bitmap.getPixel(x, y)
                if (Color.alpha(px) < 200) continue
                Color.colorToHSV(px, hsv)
                val sat = hsv[1]
                val v = hsv[2]
                // Prefer vibrant mid-bright hues (avoid mud and pure white)
                val score = sat * 1.4f + (1f - kotlin.math.abs(v - 0.65f))
                if (sat > 0.22f && v in 0.25f..0.95f && score > bestScore) {
                    bestScore = score
                    bestColor = Color.HSVToColor(floatArrayOf(hsv[0], sat.coerceIn(0.45f, 0.85f), v.coerceIn(0.55f, 0.90f)))
                }
            }
        }
        return bestColor
    }

    fun cacheSizeBytes(context: Context): Long {
        val dir = coverCacheDir(context)
        return dir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }

    fun clearCache(context: Context) {
        coverCacheDir(context).listFiles()?.forEach { it.delete() }
        coverMemCache.evictAll()
        bgMemCache.evictAll()
        blurredBgMemCache.evictAll()
        failedCodes.clear()
        LogManager.i("Artwork", "Cleared scraped artwork cache")
    }

    fun clearCacheForGame(context: Context, gameCode: String) {
        val code = cleanCode(gameCode)
        if (code.length != 4) return
        listOf("jpg", "png", "webp").forEach { ext ->
            File(coverCacheDir(context), "$code.$ext").takeIf { it.isFile }?.delete()
        }
        coverMemCache.remove(code)
        bgMemCache.remove(code)
        blurredBgMemCache.remove(code)
        failedCodes.remove(code)
    }

    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "Empty"
        bytes < 1024L * 1024L -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }

    private fun downloadImageBytes(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "FlipNative/1.0")
            }
            if (conn.responseCode == 200) {
                conn.inputStream.use { it.readBytes() }
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeSampledBitmap(file: File, maxW: Int, maxH: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, maxW, maxH)
        opts.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxW: Int, maxH: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        opts.inSampleSize = computeSampleSize(opts.outWidth, opts.outHeight, maxW, maxH)
        opts.inJustDecodeBounds = false
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun computeSampleSize(w: Int, h: Int, reqW: Int, reqH: Int): Int {
        var s = 1
        while (w / s > reqW * 2 || h / s > reqH * 2) s *= 2
        return s
    }

    /** Fast two-pass separable box blur iterated 3 times (Gaussian approximation) on a small bitmap. */
    fun createFastGaussianBlur(src: Bitmap, targetWidth: Int = 180, radius: Int = 12): Bitmap {
        val aspect = src.height.toFloat() / src.width.coerceAtLeast(1).toFloat()
        val w = targetWidth.coerceIn(48, 280)
        val h = (w * aspect).toInt().coerceIn(48, 280)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        val working = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(working).drawBitmap(scaled, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        if (scaled !== src) scaled.recycle()

        val pix = IntArray(w * h)
        val tmp = IntArray(w * h)
        working.getPixels(pix, 0, w, 0, 0, w, h)
        val r = radius.coerceIn(2, 24)

        repeat(3) {
            // Horizontal pass
            for (y in 0 until h) {
                val rowOff = y * w
                var sr = 0; var sg = 0; var sb = 0
                val span = r * 2 + 1
                for (kx in -r..r) {
                    val px = pix[rowOff + kx.coerceIn(0, w - 1)]
                    sr += (px ushr 16) and 0xFF
                    sg += (px ushr 8) and 0xFF
                    sb += px and 0xFF
                }
                for (x in 0 until w) {
                    tmp[rowOff + x] = (0xFF shl 24) or ((sr / span) shl 16) or ((sg / span) shl 8) or (sb / span)
                    val outPx = pix[rowOff + (x - r).coerceIn(0, w - 1)]
                    val inPx = pix[rowOff + (x + r + 1).coerceIn(0, w - 1)]
                    sr += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                    sg += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                    sb += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0
                val span = r * 2 + 1
                for (ky in -r..r) {
                    val px = tmp[ky.coerceIn(0, h - 1) * w + x]
                    sr += (px ushr 16) and 0xFF
                    sg += (px ushr 8) and 0xFF
                    sb += px and 0xFF
                }
                for (y in 0 until h) {
                    pix[y * w + x] = (0xFF shl 24) or ((sr / span) shl 16) or ((sg / span) shl 8) or (sb / span)
                    val outPx = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                    val inPx = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    sr += ((inPx ushr 16) and 0xFF) - ((outPx ushr 16) and 0xFF)
                    sg += ((inPx ushr 8) and 0xFF) - ((outPx ushr 8) and 0xFF)
                    sb += (inPx and 0xFF) - (outPx and 0xFF)
                }
            }
        }
        working.setPixels(pix, 0, w, 0, 0, w, h)
        return working
    }
}
