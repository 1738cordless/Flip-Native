package com.flipnative.app.data

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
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
    val buildDirPath: String? = null, // Only set when the build landed in app-storage fallback
    val arm9Blocks: Int = 0,
    val arm7Blocks: Int = 0,
    val crc32Hex: String = "",
    val originalRemoved: Boolean = false,
    val exportedToUserFolder: Boolean = false,
    val userFolderUri: String? = null,
    val error: String? = null
)

private data class SafBuildSink(
    val gameDir: DocumentFile,
    val romDoc: DocumentFile,
    val aotDoc: DocumentFile,
    val manifestDoc: DocumentFile,
    val romPfd: ParcelFileDescriptor,
    val aotPfd: ParcelFileDescriptor,
    val manifestPfd: ParcelFileDescriptor
) {
    fun close() {
        runCatching { romPfd.close() }
        runCatching { aotPfd.close() }
        runCatching { manifestPfd.close() }
    }
}

class BuildManager(
    private val context: Context,
    private val libraryRepo: LibraryRepository,
    private val settingsProvider: () -> AppSettings = { AppSettings() }
) {
    /**
     * Compiles ONE clean Flip Native build into Builds/<Clean Game Name>/.
     *
     * When a Builds folder is selected in Settings, the native compiler streams game.fnrom,
     * aot_index.bin and build_manifest.json directly into that SAF folder and nowhere else.
     * App storage is only used as a fallback if the selected folder cannot be opened/written.
     * Optionally removes the original .nds file ONLY after verification succeeds.
     */
    suspend fun compileNativeBuild(
        entry: GameEntry,
        removeOriginalAfterBuild: Boolean,
        onProgress: (BuildProgress) -> Unit
    ): BuildOutcome = withContext(Dispatchers.IO) {
        val cleanFolderName = TitleCleaner.toBuildFolderName(entry.cleanTitle)

        onProgress(BuildProgress("Preparing ROM payload", 0.15f, "Reading ${entry.cleanTitle}..."))
        val sourcePath = libraryRepo.ensureDirectPlayPath(entry)
            ?: return@withContext BuildOutcome(false, error = "Could not access source .nds file.")
        val sourceFile = File(sourcePath)
        if (!sourceFile.isFile || sourceFile.length() <= 512L) {
            return@withContext BuildOutcome(false, error = "Source ROM is missing or invalid.")
        }

        // Resolve the selected Builds folder once; the build goes to exactly one destination.
        val settings = settingsProvider()
        val userTreeUri = settings.buildsFolderUri
            ?: if (settings.sameFolderForBuildsAndSaves) settings.savesFolderUri else null
        var safSink: SafBuildSink? = null
        if (!userTreeUri.isNullOrBlank()) {
            onProgress(
                BuildProgress(
                    "Preparing native build in your Builds folder",
                    0.30f,
                    "$cleanFolderName/ • creating build files in the selected folder"
                )
            )
            safSink = openUserFolderSink(userTreeUri, cleanFolderName)
            if (safSink == null) {
                LogManager.w("BuildManager", "Could not open the selected Builds folder; using app storage fallback.")
            }
        }
        val useSafOnly = safSink != null
        val buildDir = File(libraryRepo.buildsRootDir, cleanFolderName)

        if (!useSafOnly) {
            // Fallback only: no selected Builds folder was available.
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
        }

        onProgress(
            BuildProgress(
                "Scanning ARM9 & ARM7 code",
                0.45f,
                if (useSafOnly) {
                    "Compiling into your selected Builds folder • $cleanFolderName/"
                } else {
                    "Building AOT block index & verifying CRC32 into Builds/$cleanFolderName/"
                }
            )
        )

        val resultStr = try {
            FlipNativeBridge.nativeCompileBuild(
                romPath = sourcePath,
                buildDir = if (useSafOnly) "" else buildDir.absolutePath,
                cleanTitle = entry.cleanTitle,
                shaderProfile = entry.profile.shaderProfile,
                safRomFd = safSink?.romPfd?.fd ?: -1,
                safAotFd = safSink?.aotPfd?.fd ?: -1,
                safManifestFd = safSink?.manifestPfd?.fd ?: -1
            )
        } finally {
            safSink?.close()
        }

        if (!resultStr.startsWith("OK|")) {
            val errMsg = resultStr.removePrefix("ERR|")
            LogManager.e("BuildManager", "Build failed for ${entry.cleanTitle}: $errMsg")
            if (useSafOnly) {
                runCatching { safSink?.gameDir?.delete() }
            } else {
                runCatching { buildDir.deleteRecursively() }
            }
            return@withContext BuildOutcome(false, error = errMsg)
        }

        val parts = resultStr.split("|")
        val arm9Blocks = parts.getOrNull(2)?.toIntOrNull() ?: 0
        val arm7Blocks = parts.getOrNull(3)?.toIntOrNull() ?: 0
        val crc32 = parts.getOrNull(4) ?: ""

        var safVerified = false
        if (useSafOnly && safSink != null) {
            onProgress(
                BuildProgress(
                    "Verifying native build package",
                    0.80f,
                    "Checking game.fnrom, aot_index.bin & build_manifest.json in your Builds folder..."
                )
            )
            safVerified = verifySafArtifacts(safSink, sourceFile.length(), crc32, entry.gameCode)
            if (!safVerified) {
                val msg = "Native build could not be verified in the selected Builds folder."
                LogManager.e("BuildManager", "$msg (${entry.cleanTitle})")
                runCatching { safSink.gameDir.delete() }
                return@withContext BuildOutcome(false, error = msg)
            }
            // Single-build guarantee: remove any legacy app-storage copy of this same game.
            runCatching {
                val staleInternal = File(libraryRepo.buildsRootDir, cleanFolderName)
                if (staleInternal.exists()) staleInternal.deleteRecursively()
            }
        } else {
            onProgress(BuildProgress("Verifying native build package", 0.80f, "Checking payload, AOT index & manifest..."))
            val verificationError = verifyBuildArtifacts(buildDir, entry, sourceFile.length(), crc32)
            if (verificationError != null) {
                LogManager.e("BuildManager", "Verification failed for ${entry.cleanTitle}: $verificationError")
                runCatching { buildDir.deleteRecursively() }
                return@withContext BuildOutcome(false, error = verificationError)
            }
        }

        onProgress(
            BuildProgress(
                "Pre-warming shader & profile cache",
                0.92f,
                "Configured ${entry.profile.shaderProfile} shader + ${entry.profile.batteryMode.label} profile"
            )
        )

        var originalRemoved = false
        if (removeOriginalAfterBuild && !entry.sourceUri.isNullOrBlank()) {
            val payloadReady = if (useSafOnly && safSink != null) {
                safSink.romDoc.exists() && safFileSize(safSink.romDoc) > 512L
            } else {
                val payloadFile = File(buildDir, "game.fnrom")
                payloadFile.exists() && payloadFile.length() > 512L
            }
            if (payloadReady) {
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

        val destinationNote = when {
            safVerified -> "Built in $cleanFolderName/ • your selected Builds folder"
            !userTreeUri.isNullOrBlank() -> "Built in Builds/$cleanFolderName/ • selected Builds folder unavailable, used app storage"
            else -> "Built in Builds/$cleanFolderName/"
        }
        onProgress(BuildProgress("Build Ready!", 1.0f, destinationNote))
        BuildOutcome(
            success = true,
            buildDirPath = if (safVerified) null else buildDir.absolutePath,
            arm9Blocks = arm9Blocks,
            arm7Blocks = arm7Blocks,
            crc32Hex = crc32,
            originalRemoved = originalRemoved,
            exportedToUserFolder = safVerified,
            userFolderUri = if (safVerified) safSink?.gameDir?.uri?.toString() else null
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
     * Creates the SAF destination folder/files first and returns their file descriptors.
     * The native compiler streams the actual build artifacts straight into these files.
     */
    private fun openUserFolderSink(treeUriString: String, cleanFolderName: String): SafBuildSink? {
        var gameDir: DocumentFile? = null
        val opened = mutableListOf<ParcelFileDescriptor>()
        return try {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return null
            if (!tree.exists() || !tree.canWrite()) return null
            val container: DocumentFile = tree
            container.findFile(cleanFolderName)?.takeIf { it.isDirectory }?.delete()
            gameDir = container.createDirectory(cleanFolderName) ?: return null

            fun create(name: String, mime: String): Pair<DocumentFile, ParcelFileDescriptor>? {
                val doc = gameDir!!.createFile(mime, name) ?: return null
                if (doc.name != name) {
                    throw IllegalStateException("Provider renamed $name to ${doc.name}")
                }
                val pfd = context.contentResolver.openFileDescriptor(doc.uri, "w")
                    ?: context.contentResolver.openFileDescriptor(doc.uri, "rw")
                    ?: return null
                opened.add(pfd)
                return doc to pfd
            }

            val rom = create("game.fnrom", "application/x-flipnative-rom")
                ?: throw IllegalStateException("Could not create game.fnrom")
            val aot = create("aot_index.bin", "application/x-flipnative-aot")
                ?: throw IllegalStateException("Could not create aot_index.bin")
            val man = create("build_manifest.json", "application/json")
                ?: throw IllegalStateException("Could not create build_manifest.json")

            SafBuildSink(
                gameDir = gameDir!!,
                romDoc = rom.first,
                aotDoc = aot.first,
                manifestDoc = man.first,
                romPfd = rom.second,
                aotPfd = aot.second,
                manifestPfd = man.second
            )
        } catch (t: Throwable) {
            opened.forEach { runCatching { it.close() } }
            runCatching { gameDir?.delete() }
            LogManager.w("BuildManager", "Preparing selected Builds folder failed: ${t.message}")
            null
        }
    }

    private fun safFileSize(doc: DocumentFile): Long {
        return runCatching {
            context.contentResolver.openFileDescriptor(doc.uri, "r")?.use { pfd -> pfd.statSize }
        }.getOrNull()?.takeIf { it >= 0L } ?: runCatching { doc.length() }.getOrDefault(0L)
    }

    private fun verifySafArtifacts(
        sink: SafBuildSink,
        sourceLength: Long,
        crc32: String,
        gameCode: String
    ): Boolean {
        val romSize = safFileSize(sink.romDoc)
        val aotSize = safFileSize(sink.aotDoc)
        val manSize = safFileSize(sink.manifestDoc)
        val romOk = sink.romDoc.exists() && romSize == sourceLength
        val aotOk = sink.aotDoc.exists() && aotSize > 20L
        val manOk = sink.manifestDoc.exists() && manSize > 64L
        if (!romOk || !aotOk || !manOk) {
            LogManager.e(
                "BuildManager",
                "SAF build verification failed: rom=$romOk aot=$aotOk manifest=$manOk " +
                    "(sizes $romSize, $aotSize, $manSize)"
            )
            return false
        }
        val manifestText = runCatching {
            context.contentResolver.openInputStream(sink.manifestDoc.uri)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
        val manifest = manifestText?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (manifest == null) {
            LogManager.e("BuildManager", "Selected Builds folder manifest could not be read")
            return false
        }
        val manifestCode = manifest.optString("gameCode")
        if (manifestCode.isNotBlank() && !manifestCode.equals(gameCode, ignoreCase = true)) {
            LogManager.e("BuildManager", "Selected Builds folder manifest code mismatch: $manifestCode vs $gameCode")
            return false
        }
        val manifestBytes = manifest.optLong("payloadBytes", -1L)
        if (manifestBytes > 0L && manifestBytes != sourceLength) {
            LogManager.e("BuildManager", "Selected Builds folder payloadBytes mismatch: $manifestBytes vs $sourceLength")
            return false
        }
        val manifestCrc = manifest.optString("romCrc32")
        if (crc32.isNotBlank() && manifestCrc.isNotBlank() && !manifestCrc.equals(crc32, ignoreCase = true)) {
            LogManager.e("BuildManager", "Selected Builds folder manifest CRC32 mismatch")
            return false
        }
        if (!manifest.optBoolean("verified", true)) {
            LogManager.e("BuildManager", "Selected Builds folder manifest reported unverified build")
            return false
        }
        return true
    }

    private fun deleteFromUserFolder(cleanFolderName: String) {
        val settings = settingsProvider()
        val treeUri = settings.buildsFolderUri
            ?: if (settings.sameFolderForBuildsAndSaves) settings.savesFolderUri else null
            ?: return
        runCatching {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return
            tree.findFile(cleanFolderName)?.takeIf { it.isDirectory }?.delete()
            tree.findFile("Builds")?.findFile(cleanFolderName)?.takeIf { it.isDirectory }?.delete()
        }
    }

    fun deleteBuild(entry: GameEntry): Boolean {
        var deleted = false
        if (!entry.buildDirPath.isNullOrBlank()) {
            deleted = File(entry.buildDirPath!!).deleteRecursively() || deleted
        }
        if (!entry.buildDirUri.isNullOrBlank()) {
            val dirDeleted = runCatching {
                DocumentFile.fromSingleUri(context, Uri.parse(entry.buildDirUri))?.delete() == true
            }.getOrDefault(false)
            deleted = deleted || dirDeleted
        }
        // Remove any legacy copy in the selected folder as well when no explicit SAF folder was known.
        if (!deleted || entry.buildDirUri.isNullOrBlank()) {
            deleteFromUserFolder(entry.buildFolderName)
        }
        if (!entry.buildDirUri.isNullOrBlank()) {
            runCatching {
                val settings = settingsProvider()
                val treeUri = settings.buildsFolderUri
                    ?: if (settings.sameFolderForBuildsAndSaves) settings.savesFolderUri else null
                if (!treeUri.isNullOrBlank()) {
                    val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
                    tree?.findFile(entry.buildFolderName)?.takeIf { it.isDirectory }?.delete()
                }
            }
            deleted = true
        }
        LogManager.i("BuildManager", "Deleted native build '${entry.cleanTitle}': $deleted")
        return deleted
    }
}
