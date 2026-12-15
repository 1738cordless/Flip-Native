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
    val buildDirPath: String? = null,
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
     * Compiles a clean Flip Native build into Builds/<Clean Game Name>/
     * (never numeric IDs, never region/revision tags).
     *
     * When a Builds folder is selected in Settings, the native compiler writes the build
     * artifacts directly into that SAF folder at the same time as the app-storage build
     * (streaming game.fnrom, aot_index.bin and build_manifest.json into both destinations
     * during compilation — no post-build copying).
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

        // Prepare the selected Builds folder target so the compiler writes directly into it
        val settings = settingsProvider()
        val userTreeUri = settings.buildsFolderUri
            ?: if (settings.sameFolderForBuildsAndSaves) settings.savesFolderUri else null
        var safSink: SafBuildSink? = null
        if (!userTreeUri.isNullOrBlank()) {
            onProgress(
                BuildProgress(
                    "Preparing native build in your Builds folder",
                    0.35f,
                    "$cleanFolderName/ • streaming artifacts directly into the selected folder"
                )
            )
            safSink = openUserFolderSink(userTreeUri, cleanFolderName)
            if (safSink == null) {
                LogManager.w("BuildManager", "Could not open the selected Builds folder; compiling in app storage only.")
            }
        }

        onProgress(
            BuildProgress(
                "Scanning ARM9 & ARM7 code",
                0.45f,
                if (safSink != null) {
                    "Compiling into app storage & your selected Builds folder simultaneously"
                } else {
                    "Building AOT block index & verifying CRC32 into Builds/$cleanFolderName/"
                }
            )
        )

        val resultStr = try {
            FlipNativeBridge.nativeCompileBuild(
                romPath = sourcePath,
                buildDir = buildDir.absolutePath,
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
            runCatching { safSink?.gameDir?.delete() }
            return@withContext BuildOutcome(false, error = errMsg)
        }

        val parts = resultStr.split("|")
        val arm9Blocks = parts.getOrNull(2)?.toIntOrNull() ?: 0
        val arm7Blocks = parts.getOrNull(3)?.toIntOrNull() ?: 0
        val crc32 = parts.getOrNull(4) ?: ""

        onProgress(BuildProgress("Verifying native build package", 0.80f, "Checking payload, AOT index & manifest..."))
        val verificationError = verifyBuildArtifacts(buildDir, entry, sourceFile.length(), crc32)
        if (verificationError != null) {
            LogManager.e("BuildManager", "Verification failed for ${entry.cleanTitle}: $verificationError")
            return@withContext BuildOutcome(false, error = verificationError)
        }

        var safVerified = false
        if (safSink != null) {
            safVerified = verifySafArtifacts(safSink, sourceFile.length())
            if (!safVerified) {
                val msg = "Native build could not be verified in the selected Builds folder."
                LogManager.e("BuildManager", "$msg (${entry.cleanTitle})")
                return@withContext BuildOutcome(false, error = msg)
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

        val destinationNote = if (safVerified) {
            "Built in $cleanFolderName/ (app storage + selected Builds folder)"
        } else if (!userTreeUri.isNullOrBlank()) {
            "Built in Builds/$cleanFolderName/ (selected Builds folder unavailable)"
        } else {
            "Built in Builds/$cleanFolderName/"
        }
        onProgress(BuildProgress("Build Ready!", 1.0f, destinationNote))
        BuildOutcome(
            success = true,
            buildDirPath = buildDir.absolutePath,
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
     * Creates the SAF destination folders/files first and returns their file descriptors.
     * The native compiler then writes the actual build artifacts straight into these files.
     */
    private fun openUserFolderSink(treeUriString: String, cleanFolderName: String): SafBuildSink? {
        var gameDir: DocumentFile? = null
        val opened = mutableListOf<ParcelFileDescriptor>()
        return try {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return null
            if (!tree.exists() || !tree.canWrite()) return null
            // Build directly inside the selected folder in a subfolder named after the game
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

            // Custom MIME types without a registered extension keep the exact artifact filenames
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

    private fun verifySafArtifacts(sink: SafBuildSink, sourceLength: Long): Boolean {
        val romOk = sink.romDoc.exists() && safFileSize(sink.romDoc) == sourceLength
        val aotOk = sink.aotDoc.exists() && safFileSize(sink.aotDoc) > 20L
        val manOk = sink.manifestDoc.exists() && safFileSize(sink.manifestDoc) > 64L
        if (!romOk || !aotOk || !manOk) {
            LogManager.e(
                "BuildManager",
                "SAF build verification failed: rom=$romOk aot=$aotOk manifest=$manOk " +
                    "(sizes ${safFileSize(sink.romDoc)}, ${safFileSize(sink.aotDoc)}, ${safFileSize(sink.manifestDoc)})"
            )
            return false
        }
        return true
    }

    private fun deleteFromUserFolder(cleanFolderName: String) {
        val treeUri = settingsProvider().buildsFolderUri ?: return
        runCatching {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return
            tree.findFile(cleanFolderName)?.takeIf { it.isDirectory }?.delete()
            tree.findFile("Builds")?.findFile(cleanFolderName)?.takeIf { it.isDirectory }?.delete()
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
