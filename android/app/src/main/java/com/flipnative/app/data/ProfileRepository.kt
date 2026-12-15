package com.flipnative.app.data

import android.content.Context
import com.flipnative.app.model.BatteryPerfMode
import com.flipnative.app.model.GameMetadata
import com.flipnative.app.model.GameProfile
import com.flipnative.app.model.ScreenLayoutMode
import com.flipnative.app.model.ShaderProfile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ProfileRepository(private val context: Context) {
    private val bundledProfiles = LinkedHashMap<String, GameProfile>()
    private val bundledMetadata = LinkedHashMap<String, GameMetadata>()
    private val shaderProfiles = mutableListOf<ShaderProfile>()
    private val overridesFile: File = File(context.filesDir, "user_profile_overrides.json")
    private val userOverrides = LinkedHashMap<String, GameProfile>()

    init {
        loadBundledShaders()
        loadBundledGames()
        loadUserOverrides()
    }

    fun getShaderProfiles(): List<ShaderProfile> = shaderProfiles.toList()

    fun getBundledProfileCount(): Int = bundledProfiles.size

    fun isSupported(gameCode: String): Boolean = bundledProfiles.containsKey(gameCode)

    fun getMetadataForGame(gameCode: String): GameMetadata =
        bundledMetadata[gameCode] ?: GameMetadata()

    fun getProfileForGame(gameCode: String, cleanTitle: String, isDsiEnhanced: Boolean): GameProfile {
        userOverrides[gameCode]?.let { return it }
        bundledProfiles[gameCode]?.let { return it }
        return GameProfile(
            gameCode = gameCode,
            cleanTitle = cleanTitle,
            shadersEnabled = true,
            shaderProfile = "native_sharp",
            resolutionScale = 1,
            dsiEnhanced = isDsiEnhanced,
            notes = "Default Flip Native profile."
        )
    }

    fun saveUserOverride(profile: GameProfile) {
        userOverrides[profile.gameCode] = profile
        persistOverrides()
        LogManager.i("Profiles", "Saved per-game config for ${profile.cleanTitle} (${profile.gameCode}): shaders=${profile.shadersEnabled}/${profile.shaderProfile}, layout=${profile.defaultLayout.id}")
    }

    fun resetUserOverride(gameCode: String) {
        userOverrides.remove(gameCode)
        persistOverrides()
        LogManager.i("Profiles", "Reset per-game config for $gameCode")
    }

    fun hasUserOverride(gameCode: String): Boolean = userOverrides.containsKey(gameCode)

    /**
     * Loads the exact GLSL ES 3.00 fragment shader for a game profile.
     * When shadersEnabled is false, returns the raw zero-processing passthrough shader.
     */
    fun loadActiveShaderSource(profile: GameProfile): String {
        if (!profile.shadersEnabled) {
            return loadShaderAsset("passthrough.frag")
        }
        return loadShaderSource(profile.shaderProfile)
    }

    fun loadShaderSource(shaderProfileId: String): String {
        val shader = shaderProfiles.firstOrNull { it.id == shaderProfileId } ?: shaderProfiles.firstOrNull()
        val fileName = shader?.fragmentShaderFile ?: "native_sharp.frag"
        return loadShaderAsset(fileName)
    }

    private fun loadShaderAsset(fileName: String): String {
        return runCatching {
            context.assets.open("profiles/shaders/$fileName").bufferedReader().use { it.readText() }
        }.getOrElse {
            """
            #version 300 es
            precision mediump float;
            in vec2 vTexCoord;
            out vec4 fragColor;
            uniform sampler2D uTexture;
            void main() { fragColor = vec4(texture(uTexture, vTexCoord).bgr, 1.0); }
            """.trimIndent()
        }
    }

    private fun loadBundledShaders() {
        runCatching {
            val raw = context.assets.open("profiles/shaders/shader_profiles.json").bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            val arr = root.getJSONArray("profiles")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                shaderProfiles.add(
                    ShaderProfile(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        description = o.getString("description"),
                        fragmentShaderFile = o.getString("fragmentShader"),
                        batteryImpact = o.getString("batteryImpact"),
                        recommendedFor = o.getString("recommendedFor")
                    )
                )
            }
            LogManager.i("Profiles", "Loaded ${shaderProfiles.size} shader profiles")
        }.onFailure {
            LogManager.e("Profiles", "Failed loading shader_profiles.json", it)
        }
    }

    private fun loadBundledGames() {
        runCatching {
            val raw = context.assets.open("profiles/games.json").bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            val arr = root.getJSONArray("games")
            for (i in 0 until arr.length()) {
                val g = arr.getJSONObject(i)
                val code = g.getString("gameCode")
                val cleanTitle = g.getString("cleanTitle")
                val p = g.getJSONObject("profile")
                val audioInt = when (p.optString("audioInterp", "linear")) {
                    "none" -> 0
                    "cosine" -> 2
                    "cubic" -> 3
                    else -> 1
                }
                bundledMetadata[code] = GameMetadata(
                    publisher = g.optString("publisher", "Nintendo DS"),
                    genre = g.optString("genre", "Action"),
                    releaseYear = g.optInt("releaseYear", 2008)
                )
                bundledProfiles[code] = GameProfile(
                    gameCode = code,
                    cleanTitle = cleanTitle,
                    shadersEnabled = p.optBoolean("shadersEnabled", true),
                    shaderProfile = p.optString("shaderProfile", "native_sharp"),
                    resolutionScale = p.optInt("resolutionScale", 1),
                    jitEnabled = p.optBoolean("jitEnabled", true),
                    jitMaxBlockSize = p.optInt("jitMaxBlockSize", 32),
                    jitBranchOpt = p.optBoolean("jitBranchOpt", true),
                    jitLiteralOpt = p.optBoolean("jitLiteralOpt", true),
                    jitFastMemory = p.optBoolean("jitFastMemory", true),
                    threaded3D = p.optBoolean("threaded3D", true),
                    frameLimitFps = p.optInt("frameLimitFps", 60),
                    batteryMode = BatteryPerfMode.fromId(p.optString("batteryMode", "battery_smart")),
                    defaultLayout = ScreenLayoutMode.fromId(p.optString("defaultLayout", "stacked")),
                    audioInterpolation = audioInt,
                    dsiEnhanced = p.optBoolean("dsiEnhanced", false),
                    preferDsiMode = false,
                    notes = p.optString("notes", ""),
                    outputScale = 1,
                    integerScaling = false,
                    keepAspectRatio = true,
                    micSource = "blow",
                    fastForwardSpeedCap = 0,
                    vibrationEnabled = true,
                    autoSaveOnExit = false,
                    cheatsEnabled = false,
                    cheatText = "",
                    buttonOverrides = ""
                )
            }
            LogManager.i("Profiles", "Loaded ${bundledProfiles.size} bundled game profiles & metadata")
        }.onFailure {
            LogManager.e("Profiles", "Failed loading bundled games.json", it)
        }
    }

    private fun loadUserOverrides() {
        if (!overridesFile.exists()) return
        runCatching {
            val arr = JSONArray(overridesFile.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val code = o.getString("gameCode")
                userOverrides[code] = GameProfile(
                    gameCode = code,
                    cleanTitle = o.optString("cleanTitle", code),
                    shadersEnabled = o.optBoolean("shadersEnabled", true),
                    shaderProfile = o.optString("shaderProfile", "native_sharp"),
                    resolutionScale = o.optInt("resolutionScale", 1),
                    jitEnabled = o.optBoolean("jitEnabled", true),
                    jitMaxBlockSize = o.optInt("jitMaxBlockSize", 32),
                    jitBranchOpt = o.optBoolean("jitBranchOpt", true),
                    jitLiteralOpt = o.optBoolean("jitLiteralOpt", true),
                    jitFastMemory = o.optBoolean("jitFastMemory", true),
                    threaded3D = o.optBoolean("threaded3D", true),
                    frameLimitFps = o.optInt("frameLimitFps", 60),
                    batteryMode = BatteryPerfMode.fromId(o.optString("batteryMode", "battery_smart")),
                    defaultLayout = ScreenLayoutMode.fromId(o.optString("defaultLayout", "stacked")),
                    screensSwapped = o.optBoolean("screensSwapped", false),
                    hideAllUi = o.optBoolean("hideAllUi", false),
                    showPerfHud = o.optBoolean("showPerfHud", false),
                    showTouchControls = o.optBoolean("showTouchControls", true),
                    directLaunchFromRom = o.optBoolean("directLaunchFromRom", false),
                    audioInterpolation = o.optInt("audioInterpolation", 1),
                    dsiEnhanced = o.optBoolean("dsiEnhanced", false),
                    preferDsiMode = o.optBoolean("preferDsiMode", false),
                    notes = o.optString("notes", ""),
                    outputScale = o.optInt("outputScale", 1),
                    integerScaling = o.optBoolean("integerScaling", false),
                    keepAspectRatio = o.optBoolean("keepAspectRatio", true),
                    micSource = o.optString("micSource", "blow"),
                    fastForwardSpeedCap = o.optInt("fastForwardSpeedCap", 0),
                    vibrationEnabled = o.optBoolean("vibrationEnabled", true),
                    autoSaveOnExit = o.optBoolean("autoSaveOnExit", false),
                    cheatsEnabled = o.optBoolean("cheatsEnabled", false),
                    cheatText = o.optString("cheatText", ""),
                    buttonOverrides = o.optString("buttonOverrides", "")
                )
            }
        }.onFailure {
            LogManager.e("Profiles", "Failed reading user overrides", it)
        }
    }

    fun exportOverridesJson(): String = JSONArray().also { arr ->
        userOverrides.values.forEach { p ->
            arr.put(JSONObject().apply {
                put("gameCode", p.gameCode)
                put("cleanTitle", p.cleanTitle)
                put("shadersEnabled", p.shadersEnabled)
                put("shaderProfile", p.shaderProfile)
                put("resolutionScale", p.resolutionScale)
                put("jitEnabled", p.jitEnabled)
                put("jitMaxBlockSize", p.jitMaxBlockSize)
                put("jitBranchOpt", p.jitBranchOpt)
                put("jitLiteralOpt", p.jitLiteralOpt)
                put("jitFastMemory", p.jitFastMemory)
                put("threaded3D", p.threaded3D)
                put("frameLimitFps", p.frameLimitFps)
                put("batteryMode", p.batteryMode.id)
                put("defaultLayout", p.defaultLayout.id)
                put("screensSwapped", p.screensSwapped)
                put("hideAllUi", p.hideAllUi)
                put("showPerfHud", p.showPerfHud)
                put("showTouchControls", p.showTouchControls)
                put("directLaunchFromRom", p.directLaunchFromRom)
                put("audioInterpolation", p.audioInterpolation)
                put("dsiEnhanced", p.dsiEnhanced)
                put("preferDsiMode", p.preferDsiMode)
                put("notes", p.notes)
                put("outputScale", p.outputScale)
                put("integerScaling", p.integerScaling)
                put("keepAspectRatio", p.keepAspectRatio)
                put("micSource", p.micSource)
                put("fastForwardSpeedCap", p.fastForwardSpeedCap)
                put("vibrationEnabled", p.vibrationEnabled)
                put("autoSaveOnExit", p.autoSaveOnExit)
                put("cheatsEnabled", p.cheatsEnabled)
                put("cheatText", p.cheatText)
                put("buttonOverrides", p.buttonOverrides)
            })
        }
    }.toString(2)

    fun importOverridesJson(json: String) {
        runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val code = o.getString("gameCode")
                userOverrides[code] = GameProfile(
                    gameCode = code,
                    cleanTitle = o.optString("cleanTitle", code),
                    shadersEnabled = o.optBoolean("shadersEnabled", true),
                    shaderProfile = o.optString("shaderProfile", "native_sharp"),
                    resolutionScale = o.optInt("resolutionScale", 1),
                    jitEnabled = o.optBoolean("jitEnabled", true),
                    jitMaxBlockSize = o.optInt("jitMaxBlockSize", 32),
                    jitBranchOpt = o.optBoolean("jitBranchOpt", true),
                    jitLiteralOpt = o.optBoolean("jitLiteralOpt", true),
                    jitFastMemory = o.optBoolean("jitFastMemory", true),
                    threaded3D = o.optBoolean("threaded3D", true),
                    frameLimitFps = o.optInt("frameLimitFps", 60),
                    batteryMode = BatteryPerfMode.fromId(o.optString("batteryMode", "battery_smart")),
                    defaultLayout = ScreenLayoutMode.fromId(o.optString("defaultLayout", "stacked")),
                    screensSwapped = o.optBoolean("screensSwapped", false),
                    hideAllUi = o.optBoolean("hideAllUi", false),
                    showPerfHud = o.optBoolean("showPerfHud", false),
                    showTouchControls = o.optBoolean("showTouchControls", true),
                    directLaunchFromRom = o.optBoolean("directLaunchFromRom", false),
                    audioInterpolation = o.optInt("audioInterpolation", 1),
                    dsiEnhanced = o.optBoolean("dsiEnhanced", false),
                    preferDsiMode = o.optBoolean("preferDsiMode", false),
                    notes = o.optString("notes", ""),
                    outputScale = o.optInt("outputScale", 1),
                    integerScaling = o.optBoolean("integerScaling", false),
                    keepAspectRatio = o.optBoolean("keepAspectRatio", true),
                    micSource = o.optString("micSource", "blow"),
                    fastForwardSpeedCap = o.optInt("fastForwardSpeedCap", 0),
                    vibrationEnabled = o.optBoolean("vibrationEnabled", true),
                    autoSaveOnExit = o.optBoolean("autoSaveOnExit", false),
                    cheatsEnabled = o.optBoolean("cheatsEnabled", false),
                    cheatText = o.optString("cheatText", ""),
                    buttonOverrides = o.optString("buttonOverrides", "")
                )
            }
            persistOverrides()
        }.onFailure { LogManager.e("Profiles", "Failed importing profiles", it) }
    }

    private fun persistOverrides() {
        runCatching {
            val arr = JSONArray()
            userOverrides.values.forEach { p ->
                arr.put(JSONObject().apply {
                    put("gameCode", p.gameCode)
                    put("cleanTitle", p.cleanTitle)
                    put("shadersEnabled", p.shadersEnabled)
                    put("shaderProfile", p.shaderProfile)
                    put("resolutionScale", p.resolutionScale)
                    put("jitEnabled", p.jitEnabled)
                    put("jitMaxBlockSize", p.jitMaxBlockSize)
                    put("jitBranchOpt", p.jitBranchOpt)
                    put("jitLiteralOpt", p.jitLiteralOpt)
                    put("jitFastMemory", p.jitFastMemory)
                    put("threaded3D", p.threaded3D)
                    put("frameLimitFps", p.frameLimitFps)
                    put("batteryMode", p.batteryMode.id)
                    put("defaultLayout", p.defaultLayout.id)
                    put("screensSwapped", p.screensSwapped)
                    put("hideAllUi", p.hideAllUi)
                    put("showPerfHud", p.showPerfHud)
                    put("showTouchControls", p.showTouchControls)
                    put("directLaunchFromRom", p.directLaunchFromRom)
                    put("audioInterpolation", p.audioInterpolation)
                    put("dsiEnhanced", p.dsiEnhanced)
                    put("preferDsiMode", p.preferDsiMode)
                    put("notes", p.notes)
                    put("outputScale", p.outputScale)
                    put("integerScaling", p.integerScaling)
                    put("keepAspectRatio", p.keepAspectRatio)
                    put("micSource", p.micSource)
                    put("fastForwardSpeedCap", p.fastForwardSpeedCap)
                    put("vibrationEnabled", p.vibrationEnabled)
                    put("autoSaveOnExit", p.autoSaveOnExit)
                    put("cheatsEnabled", p.cheatsEnabled)
                    put("cheatText", p.cheatText)
                    put("buttonOverrides", p.buttonOverrides)
                })
            }
            overridesFile.writeText(arr.toString(2))
        }.onFailure {
            LogManager.e("Profiles", "Failed writing user overrides", it)
        }
    }
}
