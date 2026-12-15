package com.flipnative.app.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.flipnative.app.engine.FlipNativeBridge
import com.flipnative.app.model.GameEntry
import com.flipnative.app.model.TitleCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val error: String? = null
)

class BuildManager(
    private val context: Context,
    private val libraryRepo: LibraryRepository
) {
    /**
     * Compiles a clean Flip Native build into Builds/<Clean Game Name>/
     * (never numeric IDs, never region/revision tags).
     * Optionally removes the original .nds file ONLY after verifying the build succeeded.
     */
    suspend fun compileNativeBuild(
        entry: GameEntry,
        removeOriginalAfterBuild: Boolean,
        onProgress: (BuildProgress) -> Unit
    ): BuildOutcome = withContext(Dispatchers.IO) {
        val cleanFolderName = TitleCleaner.toBuildFolderName(entry.cleanTitle)
        val buildDir = File(libraryRepo.buildsRootDir, cleanFolderName).apply { mkdirs() }

        onProgress(BuildProgress("Preparing ROM payload", 0.15f, "Reading ${entry.cleanTitle}..."))
        val sourcePath = libraryRepo.ensureDirectPlayPath(entry)
            ?: return@withContext BuildOutcome(false, error = "Could not access source .nds file.")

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

        onProgress(
            BuildProgress(
                "Pre-warming shader & profile cache",
                0.85f,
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

        onProgress(BuildProgress("Build Ready!", 1.0f, "Saved to Builds/$cleanFolderName/"))
        BuildOutcome(
            success = true,
            buildDirPath = buildDir.absolutePath,
            arm9Blocks = arm9Blocks,
            arm7Blocks = arm7Blocks,
            crc32Hex = crc32,
            originalRemoved = originalRemoved
        )
    }

    fun deleteBuild(entry: GameEntry): Boolean {
        val path = entry.buildDirPath ?: return false
        val dir = File(path)
        val ok = dir.deleteRecursively()
        LogManager.i("BuildManager", "Deleted native build '${entry.cleanTitle}': $ok")
        return ok
    }
}
