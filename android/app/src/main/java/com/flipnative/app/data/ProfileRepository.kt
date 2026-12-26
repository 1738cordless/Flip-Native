package com.flipnative.app.data

import android.content.Context
import com.flipnative.app.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ProfileRepository(private val context: Context) {
    private val bundledDefaults = LinkedHashMap<String, GameProfile>()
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

    fun getMetadataForGame(gameCode: String): GameMetadata =
        bundledMetadata[gameCode.uppercase()] ?: GameMetadata()

    fun hasUserOverride(gameCode: String): Boolean = userOverrides.containsKey(gameCode.uppercase())

    fun buildDefaultProfile(
        gameCode: String,
        cleanTitle: String,
        isDsiEnhanced: Boolean,
        global: AppSettings
    ): GameProfile {
        val bundled = bundledDefaults[gameCode.uppercase()]
        return GameProfile(
            gameCode = gameCode.uppercase(),
            cleanTitle = cleanTitle,
            shadersEnabled = global.shadersEnabled,
            shaderProfile = global.defaultShaderProfile.ifBlank { bundled?.shaderProfile ?: "native_sharp" },
            textureFilter = global.textureFilter,
            integerScaling = global.integerScaling,
            keepAspectRatio = global.keepAspectRatio,
            screenGapDp = global.screenGapDp,
            hybridRatio = global.hybridRatio,
            defaultLayout = bundled?.defaultLayout ?: global.defaultLayout,
            screensSwapped = global.screensSwapped,
            screenOrientation = global.screenOrientation,
            hideAllUi = false,
            showPerfHud = global.showPerformanceHud,
            showTouchControls = global.showTouchControls,
            frameskipMode = global.frameskipMode,
            frameskipValue = global.frameskipValue,
            fastForwardSpeedCap = global.fastForwardSpeedCap,
            jitEnabled = global.jitEnabled,
            jitMaxBlockSize = global.jitMaxBlockSize,
            jitBranchOpt = global.jitBranchOpt,
            jitLiteralOpt = global.jitLiteralOpt,
            jitFastMemory = global.jitFastMemory,
            threaded3D = global.threaded3D,
            frameLimitFps = 60,
            batteryMode = global.defaultBatteryMode,
            soundEnabled = global.soundEnabled,
            volume = global.masterVolume,
            audioInterpolation = global.audioInterpolation,
            audioBitDepth = global.audioBitDepth,
            micSource = global.defaultMicSource,
            micGain = global.micGain,
            dsiEnhanced = isDsiEnhanced,
            preferDsiMode = global.preferDsiMode && isDsiEnhanced,
            slot2Addon = global.defaultSlot2Addon,
            vibrationEnabled = global.vibrationEnabled,
            autoSaveOnExit = global.autosaveInterval != AutosaveInterval.OFF,
            notes = bundled?.notes ?: "",
            cheatsEnabled = false,
            cheatText = "",
            cheatsJson = "",
            buttonOverrides = ""
        )
    }

    fun getProfileForGame(
        gameCode: String,
        cleanTitle: String,
        isDsiEnhanced: Boolean,
        global: AppSettings = AppSettings()
    ): GameProfile {
        val code = gameCode.uppercase()
        userOverrides[code]?.let { return it }
        return buildDefaultProfile(code, cleanTitle, isDsiEnhanced, global)
    }

    fun saveUserOverride(profile: GameProfile) {
        val code = profile.gameCode.uppercase()
        userOverrides[code] = profile.copy(gameCode = code)
        persistOverrides()
        LogManager.i("Profiles", "Saved per-game config for ${profile.cleanTitle} ($code)")
    }

    fun resetUserOverride(gameCode: String) {
        userOverrides.remove(gameCode.uppercase())
        persistOverrides()
        LogManager.i("Profiles", "Reset per-game config for $gameCode to global defaults")
    }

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
                val code = g.getString("gameCode").uppercase()
                val cleanTitle = g.getString("cleanTitle")
                val p = g.getJSONObject("profile")
                bundledMetadata[code] = GameMetadata(
                    publisher = g.optString("publisher", "Nintendo DS"),
                    genre = g.optString("genre", "Nintendo DS"),
                    releaseYear = g.optInt("releaseYear", 0)
                )
                bundledDefaults[code] = GameProfile(
                    gameCode = code,
                    cleanTitle = cleanTitle,
                    shaderProfile = p.optString("shaderProfile", "native_sharp"),
                    defaultLayout = ScreenLayoutMode.fromId(p.optString("defaultLayout", "stacked")),
                    dsiEnhanced = p.optBoolean("dsiEnhanced", false),
                    notes = p.optString("notes", "")
                )
            }
            LogManager.i("Profiles", "Loaded ${bundledDefaults.size} optional game metadata hints")
        }.onFailure {
            LogManager.w("Profiles", "Optional games.json unavailable: ${it.message}")
        }
    }

    private fun parseProfileJson(o: JSONObject): GameProfile {
        val code = o.getString("gameCode").uppercase()
        return GameProfile(
            gameCode = code,
            cleanTitle = o.optString("cleanTitle", code),
            shadersEnabled = o.optBoolean("shadersEnabled", true),
            shaderProfile = o.optString("shaderProfile", "native_sharp"),
            textureFilter = TextureFilterMode.fromId(o.optString("textureFilter", TextureFilterMode.SHARP.id)),
            integerScaling = o.optBoolean("integerScaling", false),
            keepAspectRatio = o.optBoolean("keepAspectRatio", true),
            screenGapDp = o.optInt("screenGapDp", 6).coerceIn(0, 32),
            hybridRatio = o.optDouble("hybridRatio", 0.68).toFloat().coerceIn(0.55f, 0.82f),
            defaultLayout = ScreenLayoutMode.fromId(o.optString("defaultLayout", "stacked")),
            screensSwapped = o.optBoolean("screensSwapped", false),
            screenOrientation = ScreenOrientationMode.fromId(o.optString("screenOrientation", "auto")),
            hideAllUi = o.optBoolean("hideAllUi", false),
            showPerfHud = o.optBoolean("showPerfHud", false),
            showTouchControls = o.optBoolean("showTouchControls", true),
            frameskipMode = FrameskipMode.fromId(o.optString("frameskipMode", "off")),
            frameskipValue = o.optInt("frameskipValue", 1).coerceIn(1, 9),
            fastForwardSpeedCap = o.optInt("fastForwardSpeedCap", 3),
            jitEnabled = o.optBoolean("jitEnabled", true),
            jitMaxBlockSize = o.optInt("jitMaxBlockSize", 32).coerceIn(1, 32),
            jitBranchOpt = o.optBoolean("jitBranchOpt", true),
            jitLiteralOpt = o.optBoolean("jitLiteralOpt", true),
            jitFastMemory = o.optBoolean("jitFastMemory", true),
            threaded3D = o.optBoolean("threaded3D", true),
            frameLimitFps = o.optInt("frameLimitFps", 60),
            batteryMode = BatteryPerfMode.fromId(o.optString("batteryMode", "battery_smart")),
            soundEnabled = o.optBoolean("soundEnabled", true),
            volume = o.optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f),
            audioInterpolation = o.optInt("audioInterpolation", 2).coerceIn(0, 4),
            audioBitDepth = AudioBitDepthMode.fromId(o.optInt("audioBitDepth", 0)),
            micSource = o.optString("micSource", "blow"),
            micGain = o.optDouble("micGain", 1.0).toFloat().coerceIn(0.25f, 3.0f),
            dsiEnhanced = o.optBoolean("dsiEnhanced", false),
            preferDsiMode = o.optBoolean("preferDsiMode", false),
            slot2Addon = Slot2AddonType.fromId(o.optInt("slot2Addon", 0)),
            vibrationEnabled = o.optBoolean("vibrationEnabled", true),
            autoSaveOnExit = o.optBoolean("autoSaveOnExit", true),
            notes = o.optString("notes", ""),
            cheatsEnabled = o.optBoolean("cheatsEnabled", false),
            cheatText = o.optString("cheatText", ""),
            cheatsJson = o.optString("cheatsJson", ""),
            buttonOverrides = o.optString("buttonOverrides", "")
        )
    }

    private fun serializeProfile(p: GameProfile): JSONObject = JSONObject().apply {
        put("gameCode", p.gameCode)
        put("cleanTitle", p.cleanTitle)
        put("shadersEnabled", p.shadersEnabled)
        put("shaderProfile", p.shaderProfile)
        put("textureFilter", p.textureFilter.id)
        put("integerScaling", p.integerScaling)
        put("keepAspectRatio", p.keepAspectRatio)
        put("screenGapDp", p.screenGapDp)
        put("hybridRatio", p.hybridRatio.toDouble())
        put("defaultLayout", p.defaultLayout.id)
        put("screensSwapped", p.screensSwapped)
        put("screenOrientation", p.screenOrientation.id)
        put("hideAllUi", p.hideAllUi)
        put("showPerfHud", p.showPerfHud)
        put("showTouchControls", p.showTouchControls)
        put("frameskipMode", p.frameskipMode.id)
        put("frameskipValue", p.frameskipValue)
        put("fastForwardSpeedCap", p.fastForwardSpeedCap)
        put("jitEnabled", p.jitEnabled)
        put("jitMaxBlockSize", p.jitMaxBlockSize)
        put("jitBranchOpt", p.jitBranchOpt)
        put("jitLiteralOpt", p.jitLiteralOpt)
        put("jitFastMemory", p.jitFastMemory)
        put("threaded3D", p.threaded3D)
        put("frameLimitFps", p.frameLimitFps)
        put("batteryMode", p.batteryMode.id)
        put("soundEnabled", p.soundEnabled)
        put("volume", p.volume.toDouble())
        put("audioInterpolation", p.audioInterpolation)
        put("audioBitDepth", p.audioBitDepth.id)
        put("micSource", p.micSource)
        put("micGain", p.micGain.toDouble())
        put("dsiEnhanced", p.dsiEnhanced)
        put("preferDsiMode", p.preferDsiMode)
        put("slot2Addon", p.slot2Addon.id)
        put("vibrationEnabled", p.vibrationEnabled)
        put("autoSaveOnExit", p.autoSaveOnExit)
        put("notes", p.notes)
        put("cheatsEnabled", p.cheatsEnabled)
        put("cheatText", p.cheatText)
        put("cheatsJson", p.cheatsJson)
        put("buttonOverrides", p.buttonOverrides)
    }

    private fun loadUserOverrides() {
        if (!overridesFile.exists()) return
        runCatching {
            val arr = JSONArray(overridesFile.readText())
            for (i in 0 until arr.length()) {
                val prof = parseProfileJson(arr.getJSONObject(i))
                userOverrides[prof.gameCode] = prof
            }
        }.onFailure {
            LogManager.e("Profiles", "Failed reading user overrides", it)
        }
    }

    fun exportOverridesJson(): String = JSONArray().also { arr ->
        userOverrides.values.forEach { arr.put(serializeProfile(it)) }
    }.toString(2)

    fun importOverridesJson(json: String) {
        runCatching {
            val arr = JSONArray(json)
            for (i in 0 until arr.length()) {
                val prof = parseProfileJson(arr.getJSONObject(i))
                userOverrides[prof.gameCode] = prof
            }
            persistOverrides()
        }.onFailure { LogManager.e("Profiles", "Failed importing profiles", it) }
    }

    private fun persistOverrides() {
        runCatching {
            overridesFile.writeText(exportOverridesJson())
        }.onFailure {
            LogManager.e("Profiles", "Failed writing user overrides", it)
        }
    }
}
