package com.flipnative.app.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.flipnative.app.engine.FlipNativeBridge
import com.flipnative.app.model.GameEntry
import com.flipnative.app.model.TitleCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class LibraryRepository(
    private val context: Context,
    private val profileRepo: ProfileRepository
) {
    val buildsRootDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "Builds").apply { mkdirs() }

    val directCacheDir: File
        get() = File(context.cacheDir, "direct_play").apply { mkdirs() }

    val savesRootDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "Saves").apply { mkdirs() }

    val statesRootDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "States").apply { mkdirs() }

    /**
     * Returns a .nds-named path to the compiled game.fnrom payload. Uses a zero-cost hard link (or
     * symlink) when the filesystem allows it, so the core boots a regular .nds file name even for
     * native builds; falls back to the original payload path.
     */
    fun ndsBootPathForBuild(buildDir: File): String? {
        val payload = File(buildDir, "game.fnrom")
        if (!payload.isFile) return null
        val alias = File(buildDir, "game.nds")
        if (!alias.isFile || alias.length() != payload.length()) {
            runCatching { alias.delete() }
            runCatching { java.nio.file.Files.createLink(alias.toPath(), payload.toPath()) }
                .onFailure { runCatching { java.nio.file.Files.createSymbolicLink(alias.toPath(), payload.toPath()) } }
        }
        return if (alias.isFile) alias.absolutePath else payload.absolutePath
    }

    /**
     * Finds an existing native build folder for a game (by clean folder name, or manifest game code).
     * Used so launching a game after building always boots the native build payload.
     */
    fun findExistingBuild(gameCode: String, cleanTitle: String): File? {
        fun isValidBuild(dir: File): Boolean =
            File(dir, "game.fnrom").isFile && File(dir, "build_manifest.json").isFile
        val direct = File(buildsRootDir, TitleCleaner.toBuildFolderName(cleanTitle))
        if (direct.isDirectory && isValidBuild(direct)) return direct
        val code = gameCode.trim().uppercase()
        buildsRootDir.listFiles()?.forEach { dir ->
            if (dir.isDirectory && isValidBuild(dir)) {
                val m = runCatching { JSONObject(File(dir, "build_manifest.json").readText()) }.getOrNull()
                val manifestCode = m?.optString("gameCode", "")?.trim()?.uppercase() ?: ""
                if (manifestCode == code && code.isNotBlank()) return dir
            }
        }
        return null
    }

    suspend fun scanLibrary(romFolderUriString: String?): List<GameEntry> = withContext(Dispatchers.IO) {
        val entriesByKey = LinkedHashMap<String, GameEntry>()

        // 1. Scan existing Native Builds in FlipNative/Builds/<Clean Game Name>/
        buildsRootDir.listFiles()?.filter { it.isDirectory }?.forEach { buildDir ->
            val manifestFile = File(buildDir, "build_manifest.json")
            val payloadFile = File(buildDir, "game.fnrom")
            if (manifestFile.exists() && payloadFile.exists()) {
                runCatching {
                    val m = JSONObject(manifestFile.readText())
                    val cleanTitle = TitleCleaner.cleanDisplayTitle(m.optString("cleanTitle", buildDir.name))
                    val rawCode = m.optString("gameCode", "XXXX")
                    val manifestCode = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }.take(4).ifBlank { "XXXX" }
                    // Trust the compiled payload's own header for code/system so a built game
                    // always resolves the exact same profile and artwork as a direct ROM.
                    val payloadMeta = readLocalNdsMeta(payloadFile)
                    val gameCode = payloadMeta?.first ?: manifestCode
                    val system = payloadMeta?.second ?: m.optString("system", "NDS")
                    val icon = decodeIcon(payloadFile.absolutePath)
                    val profile = profileRepo.getProfileForGame(gameCode, cleanTitle, system.contains("DSi"))
                    val meta = profileRepo.getMetadataForGame(gameCode)
                    val supported = profileRepo.isSupported(gameCode)
                    entriesByKey[gameCode] = GameEntry(
                        id = "build:$gameCode",
                        cleanTitle = cleanTitle,
                        buildFolderName = buildDir.name,
                        gameCode = gameCode,
                        system = system,
                        publisher = meta.publisher,
                        genre = meta.genre,
                        releaseYear = meta.releaseYear,
                        sizeBytes = payloadFile.length(),
                        romPath = payloadFile.absolutePath,
                        sourceUri = null,
                        buildDirPath = buildDir.absolutePath,
                        arm9AotBlocks = m.optInt("arm9AotBlocks", 0),
                        arm7AotBlocks = m.optInt("arm7AotBlocks", 0),
                        isBuilt = true,
                        isSupported = supported,
                        icon = icon,
                        profile = profile
                    )
                }.onFailure {
                    LogManager.w("Library", "Skipping corrupt build in ${buildDir.name}: ${it.message}")
                }
            }
        }

        // 2. Scan user-selected ROM folder (SAF) for Direct Play .nds files
        if (!romFolderUriString.isNullOrBlank()) {
            runCatching {
                val treeUri = Uri.parse(romFolderUriString)
                val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
                rootDoc?.listFiles()?.forEach { doc ->
                    val name = doc.name ?: return@forEach
                    if (!doc.isFile || !name.endsWith(".nds", ignoreCase = true)) return@forEach

                    val header = readNdsHeaderFromUri(doc.uri) ?: return@forEach
                    val cleanTitle = TitleCleaner.cleanDisplayTitle(name)
                    val folderName = TitleCleaner.toBuildFolderName(cleanTitle)
                    val existing = entriesByKey[header.gameCode]

                    if (existing != null) {
                        // Already built — attach sourceUri so user knows original .nds also exists
                        entriesByKey[header.gameCode] = existing.copy(sourceUri = doc.uri.toString())
                    } else {
                        val profile = profileRepo.getProfileForGame(
                            header.gameCode, cleanTitle, header.system.contains("DSi")
                        )
                        val meta = profileRepo.getMetadataForGame(header.gameCode)
                        val supported = profileRepo.isSupported(header.gameCode)
                        entriesByKey[header.gameCode] = GameEntry(
                            id = "direct:${header.gameCode}:${doc.uri}",
                            cleanTitle = cleanTitle,
                            buildFolderName = folderName,
                            gameCode = header.gameCode,
                            system = header.system,
                            publisher = meta.publisher,
                            genre = meta.genre,
                            releaseYear = meta.releaseYear,
                            sizeBytes = doc.length(),
                            romPath = null,
                            sourceUri = doc.uri.toString(),
                            buildDirPath = null,
                            isBuilt = false,
                            isSupported = supported,
                            icon = header.icon,
                            profile = profile
                        )
                    }
                }
            }.onFailure {
                LogManager.e("Library", "Failed scanning SAF ROM folder", it)
            }
        }

        val sorted = entriesByKey.values.sortedWith(
            compareByDescending<GameEntry> { it.isSupported }.thenBy { it.cleanTitle.lowercase() }
        )
        LogManager.i("Library", "Scan complete: ${sorted.size} games (${sorted.count { it.isSupported }} supported, ${sorted.count { it.isBuilt }} native builds)")
        sorted
    }

    private fun readLocalNdsMeta(file: File): Pair<String, String>? {
        return runCatching {
            file.inputStream().use { input ->
                val hdr = ByteArray(0x160)
                var read = 0
                while (read < hdr.size) {
                    val n = input.read(hdr, read, hdr.size - read)
                    if (n <= 0) break
                    read += n
                }
                if (read < 0x160) return@use null
                val code = String(hdr, 0x0C, 4, Charsets.US_ASCII)
                    .trim('\u0000')
                    .uppercase()
                    .filter { it.isLetterOrDigit() }
                    .take(4)
                    .ifBlank { "XXXX" }
                val unitCode = hdr[0x12].toInt() and 0xFF
                val sys = when (unitCode) {
                    2 -> "DSi-Enhanced"
                    3 -> "DSi-Exclusive"
                    else -> "NDS"
                }
                code to sys
            }
        }.getOrNull()
    }

    /**
     * Stages a SAF .nds URI into a fast local cache file for Direct Play without creating a permanent build.
     */
    suspend fun ensureDirectPlayPath(entry: GameEntry): String? = withContext(Dispatchers.IO) {
        if (!entry.romPath.isNullOrBlank() && File(entry.romPath).exists()) {
            return@withContext entry.romPath
        }
        val uriStr = entry.sourceUri ?: return@withContext null
        val target = File(directCacheDir, "${entry.gameCode}_direct.nds")
        if (target.exists() && target.length() == entry.sizeBytes && entry.sizeBytes > 0) {
            return@withContext target.absolutePath
        }
        runCatching {
            context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { input ->
                target.outputStream().use { output -> input.copyTo(output, bufferSize = 256 * 1024) }
            }
            LogManager.i("Library", "Staged Direct Play ROM: ${entry.cleanTitle} (${target.length()} bytes)")
            target.absolutePath
        }.onFailure {
            LogManager.e("Library", "Failed staging Direct Play ROM for ${entry.cleanTitle}", it)
        }.getOrNull()
    }

    fun getSavePathForGame(entry: GameEntry): String {
        savesRootDir.mkdirs()
        val target = File(savesRootDir, "${entry.buildFolderName}.sav")
        // Migrate any legacy save stored inside an older build folder so Direct Play auto-builds
        // and native builds always share the same battery save file.
        if (!target.exists() && entry.isBuilt && !entry.buildDirPath.isNullOrBlank()) {
            val legacy = File(entry.buildDirPath, "${entry.buildFolderName}.sav")
            if (legacy.isFile && legacy.length() > 0) {
                runCatching { legacy.copyTo(target, overwrite = true) }
            }
        }
        return target.absolutePath
    }

    fun getStatePathForGame(entry: GameEntry, slot: Int): String {
        statesRootDir.mkdirs()
        return File(statesRootDir, "${entry.buildFolderName}_slot$slot.fnstate").absolutePath
    }

    fun hasStateForGame(entry: GameEntry, slot: Int): Boolean {
        val file = File(statesRootDir, "${entry.buildFolderName}_slot$slot.fnstate")
        return file.isFile && file.length() > 0L
    }

    private fun decodeIcon(romPath: String): Bitmap? {
        val pixels = runCatching { FlipNativeBridge.nativeExtractIcon(romPath) }.getOrNull() ?: return null
        if (pixels.size != 32 * 32) return null
        return Bitmap.createBitmap(pixels, 32, 32, Bitmap.Config.ARGB_8888)
    }

    private data class QuickNdsHeader(
        val gameCode: String,
        val system: String,
        val icon: Bitmap?
    )

    private fun readNdsHeaderFromUri(uri: Uri): QuickNdsHeader? {
        return runCatching {
            val hdr = ByteArray(512)
            var iconBitmap: Bitmap? = null
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                java.io.FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val hdrBuf = java.nio.ByteBuffer.wrap(hdr)
                    var read = 0
                    while (read < 512) {
                        val n = ch.read(hdrBuf)
                        if (n <= 0) break
                        read += n
                    }
                    if (read < 0x160) return null

                    val bannerOff = (hdr[0x68].toInt() and 0xFF) or
                        ((hdr[0x69].toInt() and 0xFF) shl 8) or
                        ((hdr[0x6A].toInt() and 0xFF) shl 16) or
                        ((hdr[0x6B].toInt() and 0xFF) shl 24)

                    if (bannerOff > 0 && bannerOff.toLong() + 0x240L <= ch.size()) {
                        val iconData = ByteArray(512 + 32)
                        ch.position(bannerOff.toLong() + 0x20L)
                        val iconBuf = java.nio.ByteBuffer.wrap(iconData)
                        var iconRead = 0
                        while (iconRead < iconData.size) {
                            val n = ch.read(iconBuf)
                            if (n <= 0) break
                            iconRead += n
                        }
                        if (iconRead == iconData.size) {
                            iconBitmap = decodeNdsIconBytes(iconData)
                        }
                    }
                }
            } ?: return null

            val gameCode = String(hdr, 0x0C, 4, Charsets.US_ASCII).trim('\u0000')
            val unitCode = hdr[0x12].toInt() and 0xFF
            val sys = when (unitCode) {
                2 -> "DSi-Enhanced"
                3 -> "DSi-Exclusive"
                else -> "NDS"
            }
            QuickNdsHeader(gameCode = gameCode.ifBlank { "XXXX" }, system = sys, icon = iconBitmap)
        }.getOrNull()
    }

    private fun decodeNdsIconBytes(data: ByteArray): Bitmap {
        val palette = IntArray(16)
        palette[0] = 0x00000000
        for (i in 1 until 16) {
            val lo = data[512 + i * 2].toInt() and 0xFF
            val hi = data[512 + i * 2 + 1].toInt() and 0xFF
            val c = lo or (hi shl 8)
            val r = ((c and 0x1F) * 255) / 31
            val g = (((c shr 5) and 0x1F) * 255) / 31
            val b = (((c shr 10) and 0x1F) * 255) / 31
            palette[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val pixels = IntArray(32 * 32)
        for (ty in 0 until 4) {
            for (tx in 0 until 4) {
                val tileBase = (ty * 4 + tx) * 32
                for (py in 0 until 8) {
                    for (px in 0 until 8 step 2) {
                        val b = data[tileBase + py * 4 + (px / 2)].toInt() and 0xFF
                        val gx = tx * 8 + px
                        val gy = ty * 8 + py
                        pixels[gy * 32 + gx] = palette[b and 0x0F]
                        pixels[gy * 32 + gx + 1] = palette[(b shr 4) and 0x0F]
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, 32, 32, Bitmap.Config.ARGB_8888)
    }
}
