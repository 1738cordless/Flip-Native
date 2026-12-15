package com.flipnative.app.data

import android.content.Context
import com.flipnative.app.model.AppSettings
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Portable user backup:
 *  - user profile name + avatar
 *  - every battery save in Saves/
 *  - every save state + thumbnail in States/
 *  - all per-game profile overrides (settings, shaders, controls, cheats, etc.)
 */
object BackupManager {
    const val AVATAR_FILE = "profile_avatar.png"

    data class ImportResult(
        val playerName: String?,
        val hasAvatar: Boolean,
        val savesRestored: Int,
        val statesRestored: Int,
        val profilesRestored: Int
    )

    fun exportUser(
        context: Context,
        settings: AppSettings,
        profileRepo: ProfileRepository,
        libraryRepo: LibraryRepository,
        output: OutputStream
    ) {
        ZipOutputStream(output.buffered()).use { zip ->
            val user = JSONObject().apply {
                put("playerName", settings.playerName)
                put("darkTheme", settings.darkTheme)
                put("fastForwardMode", settings.fastForwardMode.id)
                put("version", 1)
            }
            zip.putNextEntry(ZipEntry("user.json"))
            zip.write(user.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            val avatar = settings.userAvatarPath?.let { File(it) }
            if (avatar != null && avatar.isFile) {
                zip.putNextEntry(ZipEntry("avatar.png"))
                avatar.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }

            zip.putNextEntry(ZipEntry("profiles.json"))
            zip.write(profileRepo.exportOverridesJson().toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            libraryRepo.savesRootDir.listFiles()?.filter { it.isFile && it.name.endsWith(".sav") }?.forEach { file ->
                zip.putNextEntry(ZipEntry("saves/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            libraryRepo.statesRootDir.listFiles()?.filter { it.isFile }?.forEach { file ->
                zip.putNextEntry(ZipEntry("states/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun importUser(
        context: Context,
        input: InputStream,
        profileRepo: ProfileRepository,
        libraryRepo: LibraryRepository
    ): ImportResult {
        var playerName: String? = null
        var hasAvatar = false
        var saves = 0
        var states = 0
        var profiles = 0
        val avatarFile = File(context.filesDir, AVATAR_FILE)
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory) {
                    when {
                        name == "user.json" -> {
                            val obj = runCatching { JSONObject(zip.readBytes().toString(Charsets.UTF_8)) }.getOrNull()
                            playerName = obj?.optString("playerName")?.takeIf { it.isNotBlank() }
                        }
                        name == "avatar.png" -> {
                            avatarFile.outputStream().use { out -> zip.copyTo(out) }
                            hasAvatar = true
                        }
                        name == "profiles.json" -> {
                            val text = zip.readBytes().toString(Charsets.UTF_8)
                            profileRepo.importOverridesJson(text)
                            val n = runCatching { org.json.JSONArray(text).length() }.getOrDefault(0)
                            profiles += n
                        }
                        name.startsWith("saves/") -> {
                            val fileName = File(name).name
                            if (fileName.endsWith(".sav")) {
                                libraryRepo.savesRootDir.mkdirs()
                                File(libraryRepo.savesRootDir, fileName).outputStream().use { out -> zip.copyTo(out) }
                                saves++
                            }
                        }
                        name.startsWith("states/") -> {
                            val fileName = File(name).name
                            if (fileName.isNotBlank()) {
                                libraryRepo.statesRootDir.mkdirs()
                                File(libraryRepo.statesRootDir, fileName).outputStream().use { out -> zip.copyTo(out) }
                                states++
                            }
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return ImportResult(
            playerName = playerName,
            hasAvatar = hasAvatar,
            savesRestored = saves,
            statesRestored = states,
            profilesRestored = profiles
        )
    }

    fun exportGameStates(
        libraryRepo: LibraryRepository,
        buildFolderName: String,
        output: OutputStream
    ): Int {
        var count = 0
        ZipOutputStream(output.buffered()).use { zip ->
            val prefix = "${buildFolderName}_"
            libraryRepo.statesRootDir.listFiles()?.filter {
                it.isFile && it.name.startsWith(prefix) && (it.name.endsWith(".fnstate") || it.name.endsWith(".png"))
            }?.forEach { file ->
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                count++
            }
        }
        return count
    }

    fun importGameStates(
        libraryRepo: LibraryRepository,
        buildFolderName: String,
        input: InputStream
    ): Int {
        var count = 0
        val prefix = "${buildFolderName}_"
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val fileName = File(entry.name).name
                if (!entry.isDirectory && fileName.startsWith(prefix) &&
                    (fileName.endsWith(".fnstate") || fileName.endsWith(".png"))) {
                    libraryRepo.statesRootDir.mkdirs()
                    File(libraryRepo.statesRootDir, fileName).outputStream().use { out -> zip.copyTo(out) }
                    count++
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return count
    }
}
