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
                    val gameCode = m.optString("gameCode", "XXXX")
                    val system = m.optString("system", "NDS")
                    val icon = decodeIcon(payloadFile.absolutePath)
                    val profile = profileRepo.getProfileForGame(gameCode, cleanTitle, system.contains("DSi"))
                    entriesByKey[gameCode] = GameEntry(
                        id = "build:$gameCode",
                        cleanTitle = cleanTitle,
                        buildFolderName = buildDir.name,
                        gameCode = gameCode,
                        system = system,
                        sizeBytes = payloadFile.length(),
                        romPath = payloadFile.absolutePath,
                        sourceUri = null,
                        buildDirPath = buildDir.absolutePath,
                        arm9AotBlocks = m.optInt("arm9AotBlocks", 0),
                        arm7AotBlocks = m.optInt("arm7AotBlocks", 0),
                        isBuilt = true,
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
                        entriesByKey[header.gameCode] = GameEntry(
                            id = "direct:${header.gameCode}:${doc.uri}",
                            cleanTitle = cleanTitle,
                            buildFolderName = folderName,
                            gameCode = header.gameCode,
                            system = header.system,
                            sizeBytes = doc.length(),
                            romPath = null,
                            sourceUri = doc.uri.toString(),
                            buildDirPath = null,
                            isBuilt = false,
                            icon = header.icon,
                            profile = profile
                        )
                    }
                }
            }.onFailure {
                LogManager.e("Library", "Failed scanning SAF ROM folder", it)
            }
        }

        val sorted = entriesByKey.values.sortedBy { it.cleanTitle.lowercase() }
        LogManager.i("Library", "Scan complete: ${sorted.size} games (${sorted.count { it.isBuilt }} native builds)")
        sorted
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
        val dir = if (entry.isBuilt && !entry.buildDirPath.isNullOrBlank()) {
            File(entry.buildDirPath)
        } else {
            savesRootDir
        }
        dir.mkdirs()
        return File(dir, "${entry.buildFolderName}.sav").absolutePath
    }

    fun getStatePathForGame(entry: GameEntry, slot: Int): String {
        statesRootDir.mkdirs()
        return File(statesRootDir, "${entry.buildFolderName}_slot$slot.fnstate").absolutePath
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
            context.contentResolver.openInputStream(uri)?.use { stream ->
                var read = 0
                while (read < 512) {
                    val n = stream.read(hdr, read, 512 - read)
                    if (n <= 0) break
                    read += n
                }
                if (read < 0x160) return null
            } ?: return null

            val gameCode = String(hdr, 0x0C, 4, Charsets.US_ASCII).trim('\u0000')
            val unitCode = hdr[0x12].toInt() and 0xFF
            val sys = when (unitCode) {
                2 -> "DSi-Enhanced"
                3 -> "DSi-Exclusive"
                else -> "NDS"
            }
            QuickNdsHeader(gameCode = gameCode.ifBlank { "XXXX" }, system = sys, icon = null)
        }.getOrNull()
    }
}
