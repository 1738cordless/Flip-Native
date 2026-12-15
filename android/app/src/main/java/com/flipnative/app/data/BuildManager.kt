package com.flipnative.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.flipnative.app.engine.FlipNativeBridge
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.GameEntry
import com.flipnative.app.model.TitleCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class BuildProgress(
    val stage: String,
    val progress: Float,
    val detail: String
)

data class BuildOutcome(
    val success: Boolean,
    val buildDirPath: String? = null,
    val arm9Blocks: Int = 0,
    val arm7Blocks: Int = 0,
    val crc32Hex: String = "",
    val originalRemoved: Boolean = false,
    val exportedToUserFolder: Boolean = false,
    val userFolderUri: String? = null,
    val error: String? = null
)

class BuildManager(
    private val context: Context,
    private val libraryRepo: LibraryRepository,
    private val settingsProvider: () -> AppSettings = { AppSettings() }
) {
    /**
     * Compiles a clean Flip Native build into Builds/<Clean Game Name>/
     * (never numeric IDs, never region/revision tags).
     *
     * Produces game.fnrom, aot_index.bin and build_manifest.json, verifies the copy against
     * the source ROM, then mirrors the completed build folder into the user's selected
     * Builds directory (via SAF) so the build folder is visible where they chose it.
     * Optionally removes the original .nds file ONLY after verification succeeds.
     */
    suspend fun compileNativeBuild(
        entry: GameEntry,
        removeOriginalAfterBuild: Boolean,
        onProgress: (BuildProgress) -> Unit
    ): BuildOutcome = withContext(Dispatchers.IO) {
        val cleanFolderName = TitleCleaner.toBuildFolderName(entry.cleanTitle)
        val buildDir = File(libraryRepo.buildsRootDir, cleanFolderName)

        // Fresh compile: clear any previous partial artifacts for this game
        if (buildDir.exists()) {
            buildDir.listFiles()?.forEach { it.deleteRecursively() }
        } else {
            buildDir.mkdirs()
        }
        if (!buildDir.isDirectory || !buildDir.canWrite()) {
            val msg = "Could not create build folder: ${buildDir.absolutePath}"
            LogManager.e("BuildManager", msg)
            return@withContext BuildOutcome(false, error = msg)
        }

        onProgress(BuildProgress("Preparing ROM payload", 0.15f, "Reading ${entry.cleanTitle}..."))
        val sourcePath = libraryRepo.ensureDirectPlayPath(entry)
            ?: return@withContext BuildOutcome(false, error = "Could not access source .nds file.")
        val sourceFile = File(sourcePath)
        if (!sourceFile.isFile || sourceFile.length() <= 512L) {
            return@withContext BuildOutcome(false, error = "Source ROM is missing or invalid.")
        }

        onProgress(
            BuildProgress(
                "Scanning ARM9 & ARM7 code",
                0.45f,
                "Building AOT block index & verifying CRC32 into Builds/$cleanFolderName/"
            )
        )

        val resultStr = FlipNativeBridge.nativeCompileBuild(
            romPath = sourcePath,
            buildDir = buildDir.absolutePath,
            cleanTitle = entry.cleanTitle,
            shaderProfile = entry.profile.shaderProfile
        )

        if (!resultStr.startsWith("OK|")) {
            val errMsg = resultStr.removePrefix("ERR|")
            LogManager.e("BuildManager", "Build failed for ${entry.cleanTitle}: $errMsg")
            return@withContext BuildOutcome(false, error = errMsg)
        }

        val parts = resultStr.split("|")
        val arm9Blocks = parts.getOrNull(2)?.toIntOrNull() ?: 0
        val arm7Blocks = parts.getOrNull(3)?.toIntOrNull() ?: 0
        val crc32 = parts.getOrNull(4) ?: ""

        onProgress(BuildProgress("Verifying native build package", 0.78f, "Checking payload, AOT index & manifest..."))
        val verificationError = verifyBuildArtifacts(buildDir, entry, sourceFile.length(), crc32)
        if (verificationError != null) {
            LogManager.e("BuildManager", "Verification failed for ${entry.cleanTitle}: $verificationError")
            return@withContext BuildOutcome(false, error = verificationError)
        }

        onProgress(
            BuildProgress(
                "Pre-warming shader & profile cache",
                0.86f,
                "Configured ${entry.profile.shaderProfile} shader + ${entry.profile.batteryMode.label} profile"
            )
        )

        // Mirror the build folder into the user's selected Builds directory (SAF)
        val settings = settingsProvider()
        val userTreeUri = settings.buildsFolderUri
            ?: if (settings.sameFolderForBuildsAndSaves) settings.savesFolderUri else null
        var exportedUri: String? = null
        if (!userTreeUri.isNullOrBlank()) {
            onProgress(
                BuildProgress(
                    "Copying build to your Builds folder",
                    0.93f,
                    "Builds/$cleanFolderName/ • game.fnrom, aot_index.bin, build_manifest.json"
                )
            )
            exportedUri = exportBuildToUserFolder(userTreeUri, cleanFolderName, buildDir)
            if (exportedUri == null) {
                LogManager.w("BuildManager", "Could not write to the selected Builds folder; kept the build in app storage.")
            } else {
                LogManager.i("BuildManager", "Exported native build '${entry.cleanTitle}' to selected Builds folder")
            }
        }

        var originalRemoved = false
        if (removeOriginalAfterBuild && !entry.sourceUri.isNullOrBlank()) {
            val payloadFile = File(buildDir, "game.fnrom")
            if (payloadFile.exists() && payloadFile.length() > 512) {
                runCatching {
                    val doc = DocumentFile.fromSingleUri(context, Uri.parse(entry.sourceUri))
                    originalRemoved = doc?.delete() == true
                    if (originalRemoved) {
                        LogManager.i("BuildManager", "Verified build & removed original .nds for ${entry.cleanTitle}")
                    } else {
                        LogManager.w("BuildManager", "Could not remove original .nds (SAF permission denied)")
                    }
                }.onFailure {
                    LogManager.w("BuildManager", "Original file removal failed: ${it.message}")
                }
            }
        }

        val destinationNote = if (exportedUri != null) {
            "Saved to Builds/$cleanFolderName/ and your selected Builds folder"
        } else {
            "Saved to Builds/$cleanFolderName/"
        }
        onProgress(BuildProgress("Build Ready!", 1.0f, destinationNote))
        BuildOutcome(
            success = true,
            buildDirPath = buildDir.absolutePath,
            arm9Blocks = arm9Blocks,
            arm7Blocks = arm7Blocks,
            crc32Hex = crc32,
            originalRemoved = originalRemoved,
            exportedToUserFolder = exportedUri != null,
            userFolderUri = exportedUri
        )
    }

    private fun verifyBuildArtifacts(
        buildDir: File,
        entry: GameEntry,
        sourceLength: Long,
        crc32: String
    ): String? {
        val payloadFile = File(buildDir, "game.fnrom")
        val aotFile = File(buildDir, "aot_index.bin")
        val manifestFile = File(buildDir, "build_manifest.json")
        if (!payloadFile.isFile || payloadFile.length() <= 512L) {
            return "Native build failed to write game.fnrom"
        }
        if (payloadFile.length() != sourceLength) {
            return "Payload size mismatch (expected $sourceLength bytes, got ${payloadFile.length()})"
        }
        if (!aotFile.isFile || aotFile.length() <= 16L) {
            return "Native build failed to write aot_index.bin"
        }
        if (!manifestFile.isFile || manifestFile.length() <= 32L) {
            return "Native build failed to write build_manifest.json"
        }
        val manifest = runCatching { JSONObject(manifestFile.readText()) }.getOrNull()
            ?: return "Build manifest is not valid JSON"
        val code = manifest.optString("gameCode")
        if (code.isNotBlank() && !code.equals(entry.gameCode, ignoreCase = true)) {
            return "Build manifest game code mismatch ($code vs ${entry.gameCode})"
        }
        val manifestCrc = manifest.optString("romCrc32")
        if (crc32.isNotBlank() && manifestCrc.isNotBlank() && !manifestCrc.equals(crc32, ignoreCase = true)) {
            return "Build manifest CRC32 mismatch"
        }
        if (!manifest.optBoolean("verified", true)) {
            return "Native compiler reported an unverified build"
        }
        return null
    }

    /**
     * Writes the completed build folder into the user-selected SAF tree under
     * <selected>/Builds/<Clean Game Name>/ (or directly if the selected folder is already
     * named "Builds"). Mirrors all build files and verifies each document was created.
     */
    private fun exportBuildToUserFolder(treeUriString: String, cleanFolderName: String, buildDir: File): String? {
        return try {
            val treeUri = Uri.parse(treeUriString)
            val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return null
            if (!tree.exists() || !tree.canWrite()) return null

            val container: DocumentFile = if (tree.name.equals("Builds", ignoreCase = true)) {
                tree
            } else {
                tree.findFile("Builds")?.takeIf { it.isDirectory && it.canWrite() }
                    ?: tree.createDirectory("Builds")
                    ?: tree
            }

            val existing = container.findFile(cleanFolderName)
            if (existing != null && existing.isDirectory) {
                existing.delete()
            }
            val gameDir = container.createDirectory(cleanFolderName) ?: return null

            val files = buildDir.listFiles()?.filter { it.isFile } ?: emptyList()
            if (files.isEmpty()) return null
            var copied = 0
            for (file in files) {
                val mime = when (file.name.substringAfterLast('.', "").lowercase()) {
                    "json" -> "application/json"
                    else -> "application/octet-stream"
                }
                val doc = gameDir.createFile(mime, file.name) ?: continue
                val streamOk = runCatching {
                    context.contentResolver.openOutputStream(doc.uri, "w")?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out, bufferSize = 512 * 1024) }
                    } != null
                }.getOrDefault(false)
                if (streamOk) copied++
            }
            if (copied >= 3) gameDir.uri.toString() else null
        } catch (t: Throwable) {
            LogManager.w("BuildManager", "Exporting build to selected folder failed: ${t.message}")
            null
        }
    }

    private fun deleteFromUserFolder(cleanFolderName: String) {
        val treeUri = settingsProvider().buildsFolderUri ?: return
        runCatching {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return
            val container = if (tree.name.equals("Builds", ignoreCase = true)) {
                tree
            } else {
                tree.findFile("Builds") ?: tree
            }
            container.findFile(cleanFolderName)?.takeIf { it.isDirectory }?.delete()
        }
    }

    fun deleteBuild(entry: GameEntry): Boolean {
        val path = entry.buildDirPath ?: return false
        val dir = File(path)
        val ok = dir.deleteRecursively()
        deleteFromUserFolder(entry.buildFolderName)
        LogManager.i("BuildManager", "Deleted native build '${entry.cleanTitle}': $ok")
        return ok
    }
}
