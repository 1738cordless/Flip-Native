package com.flipnative.app.model

import android.graphics.Bitmap
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject

enum class ScreenLayoutMode(val id: String, val label: String, val shortLabel: String) {
    STACKED("stacked", "Top / Bottom Stacked", "Stacked"),
    SIDE_BY_SIDE("side_by_side", "Side-by-Side", "Side by Side"),
    HYBRID_TOP("hybrid_top", "Hybrid (Large Top)", "Hybrid Top"),
    HYBRID_BOTTOM("hybrid_bottom", "Hybrid (Large Touch)", "Hybrid Touch"),
    SINGLE_TOP("single_top", "Top Screen Only", "Top Only"),
    SINGLE_BOTTOM("single_bottom", "Bottom Screen Only", "Touch Only"),
    BOOK_VERTICAL("book_vertical", "Book Mode (Vertical)", "Book Mode");

    companion object {
        fun fromId(id: String): ScreenLayoutMode = when (id) {
            "single_focus" -> SINGLE_TOP
            else -> entries.firstOrNull { it.id == id } ?: STACKED
        }
    }
}

enum class ScreenOrientationMode(val id: String, val label: String) {
    AUTO("auto", "Automatic"),
    LANDSCAPE("landscape", "Landscape"),
    LANDSCAPE_FLIPPED("landscape_flipped", "Landscape (Flipped)"),
    PORTRAIT("portrait", "Portrait"),
    PORTRAIT_FLIPPED("portrait_flipped", "Portrait (Flipped)");

    companion object {
        fun fromId(id: String): ScreenOrientationMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class ExternalDisplayMode(val id: String, val label: String, val summary: String) {
    SECOND_SCREEN("second_screen", "Dual-Screen DS", "Top screen on primary display, touch screen on secondary display"),
    CLONE("clone", "Mirror / Clone", "Duplicate the primary display onto the external screen"),
    TOP_ONLY("top_only", "Top Screen Only", "Show only the DS top screen on the external display"),
    BOTTOM_ONLY("bottom_only", "Bottom Screen Only", "Show only the DS touch screen on the external display"),
    OFF("off", "Disabled", "Keep both DS screens on the main display");

    companion object {
        fun fromId(id: String): ExternalDisplayMode = entries.firstOrNull { it.id == id } ?: SECOND_SCREEN
    }
}

enum class TouchPadStyle(val id: String, val label: String) {
    DARK("dark", "Dark Glass"),
    LIGHT("light", "Frosted Light"),
    OUTLINE("outline", "Minimal Outline");

    companion object {
        fun fromId(id: String): TouchPadStyle = entries.firstOrNull { it.id == id } ?: DARK
    }
}

enum class RightStickMode(val id: String, val label: String, val summary: String) {
    OFF("off", "Off", "Right analog stick unused during gameplay"),
    TOUCH_POINTER("pointer", "Stylus Pointer", "Move a virtual stylus cursor across the touch screen; R3 taps"),
    DPAD_MIRROR("dpad", "D-Pad Mirror", "Mirrors DS D-Pad directions for comfortable twin-stick play");

    companion object {
        fun fromId(id: String): RightStickMode = entries.firstOrNull { it.id == id } ?: OFF
    }
}

enum class FrameskipMode(val id: String, val label: String) {
    OFF("off", "Off (Full 60 FPS)"),
    AUTO("auto", "Automatic"),
    MANUAL("manual", "Manual");

    companion object {
        fun fromId(id: String): FrameskipMode = entries.firstOrNull { it.id == id } ?: OFF
    }
}

enum class TextureFilterMode(val id: String, val label: String) {
    SHARP("sharp", "Sharp Bilinear"),
    LINEAR("linear", "Smooth Linear"),
    NEAREST("nearest", "Nearest Pixel");

    companion object {
        fun fromId(id: String): TextureFilterMode = entries.firstOrNull { it.id == id } ?: SHARP
    }
}

enum class AudioLatencyLevel(val id: Int, val label: String, val bufferMultiplier: Int) {
    LOW(0, "Low (~45 ms)", 2),
    MEDIUM(1, "Medium (~70 ms)", 3),
    HIGH(2, "High (~110 ms)", 4),
    VERY_HIGH(3, "Very High (~160 ms)", 6);

    companion object {
        fun fromId(id: Int): AudioLatencyLevel = entries.firstOrNull { it.id == id } ?: MEDIUM
    }
}

enum class AudioBitDepthMode(val id: Int, val label: String) {
    AUTO(0, "Auto (DS 10-bit / DSi 16-bit)"),
    BIT_10(1, "10-bit (Authentic DS)"),
    BIT_16(2, "16-bit (Crisp HD)");

    companion object {
        fun fromId(id: Int): AudioBitDepthMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class Slot2AddonType(val id: Int, val label: String, val summary: String) {
    NONE(0, "None", "Slot-2 empty"),
    RAM_EXPANSION(1, "RAM Expansion Pak", "Adds 8 MB Slot-2 RAM (DS Browser & homebrew)"),
    RUMBLE_PAK(2, "Rumble Pak", "Enables DS rumble vibration for supported titles"),
    SOLAR_SENSOR(3, "Solar Sensor", "Virtual Boktai solar sensor for Lunar Knights"),
    MOTION_PAK(4, "Motion Pak", "Nintendo DS Motion Pak support");

    companion object {
        fun fromId(id: Int): Slot2AddonType = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class AutosaveInterval(val id: Int, val label: String, val periodMs: Long) {
    OFF(0, "Off", 0L),
    ON_EXIT(1, "On Exit / Suspend", 0L),
    EVERY_5_MIN(2, "Every 5 Minutes", 5 * 60_000L),
    EVERY_15_MIN(3, "Every 15 Minutes", 15 * 60_000L),
    EVERY_30_MIN(4, "Every 30 Minutes", 30 * 60_000L);

    companion object {
        fun fromId(id: Int): AutosaveInterval = entries.firstOrNull { it.id == id } ?: ON_EXIT
    }
}

enum class RumbleDeviceMode(val id: Int, val label: String) {
    OFF(0, "Off"),
    DEVICE(1, "Handheld / Device"),
    CONTROLLER(2, "External Controller"),
    BOTH(3, "Both");

    companion object {
        fun fromId(id: Int): RumbleDeviceMode = entries.firstOrNull { it.id == id } ?: DEVICE
    }
}

enum class LibrarySortMode(val id: String, val label: String) {
    TITLE_AZ("title_az", "Title A–Z"),
    RECENT("recent", "Recently Played"),
    MOST_PLAYED("most_played", "Most Played"),
    SIZE("size", "File Size");

    companion object {
        fun fromId(id: String): LibrarySortMode = entries.firstOrNull { it.id == id } ?: TITLE_AZ
    }
}

enum class FastForwardMode(val id: String, val label: String, val summary: String) {
    HOLD("hold", "Hold", "Fast forward only while the hotkey is held down"),
    TOGGLE("toggle", "Toggle", "Press once to start fast forward, press again to stop");

    companion object {
        fun fromId(id: String): FastForwardMode = entries.firstOrNull { it.id == id } ?: TOGGLE
    }
}

enum class BatteryPerfMode(val id: String, val label: String, val summary: String) {
    BATTERY_SMART("battery_smart", "Battery Smart", "Adaptive frame pacing & idle sleep for maximum battery life"),
    BALANCED_PERF("balanced_perf", "Balanced", "Smooth thermal & battery balance at locked 60 FPS"),
    MAX_PERFORMANCE("max_performance", "Max Performance", "Full ARM64 JIT throughput & threaded 3D for heavy titles");

    companion object {
        fun fromId(id: String): BatteryPerfMode = entries.firstOrNull { it.id == id } ?: BATTERY_SMART
    }
}

data class ShaderProfile(
    val id: String,
    val name: String,
    val description: String,
    val fragmentShaderFile: String,
    val batteryImpact: String,
    val recommendedFor: String
)

data class GameMetadata(
    val publisher: String = "Nintendo DS",
    val genre: String = "Nintendo DS",
    val releaseYear: Int = 0
)

data class CheatEntry(
    val id: String,
    val name: String,
    val code: String,
    val enabled: Boolean = true,
    val note: String = ""
) {
    companion object {
        fun parseList(json: String, legacyText: String = ""): List<CheatEntry> {
            val out = mutableListOf<CheatEntry>()
            if (json.isNotBlank()) {
                runCatching {
                    val arr = JSONArray(json)
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        out.add(
                            CheatEntry(
                                id = o.optString("id", "cheat_$i"),
                                name = o.optString("name", "Cheat ${i + 1}"),
                                code = o.optString("code", ""),
                                enabled = o.optBoolean("enabled", false),
                                note = o.optString("note", "")
                            )
                        )
                    }
                }
            }
            if (out.isEmpty() && legacyText.isNotBlank()) {
                out.addAll(importPlainText(legacyText))
            }
            return out
        }

        fun serializeList(list: List<CheatEntry>): String {
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("code", c.code)
                    put("enabled", c.enabled)
                    put("note", c.note)
                })
            }
            return arr.toString()
        }

        /**
         * Parses Action Replay .txt / .cht files supporting named blocks:
         *   [Cheat Name] or # Cheat Name or plain title line before hex lines
         *   XXXXXXXX YYYYYYYY
         */
        fun importPlainText(raw: String): List<CheatEntry> {
            val entries = mutableListOf<CheatEntry>()
            var currentName: String? = null
            val currentLines = mutableListOf<String>()
            val hexLineRegex = Regex("^(?:0[xX])?[0-9A-Fa-f]{8}(?:[\\s\\-]+[0-9A-Fa-f]{8})?$")

            fun flush() {
                if (currentLines.isNotEmpty()) {
                    val idx = entries.size + 1
                    entries.add(
                        CheatEntry(
                            id = "c_${System.nanoTime()}_$idx",
                            name = currentName?.takeIf { it.isNotBlank() } ?: "Action Replay Code #$idx",
                            code = currentLines.joinToString("\n"),
                            enabled = true
                        )
                    )
                    currentLines.clear()
                    currentName = null
                }
            }

            raw.lines().forEach { line ->
                val t = line.trim()
                when {
                    t.isEmpty() -> flush()
                    hexLineRegex.matches(t) -> currentLines.add(t.uppercase())
                    t.startsWith("[") && t.endsWith("]") -> {
                        flush()
                        currentName = t.removePrefix("[").removeSuffix("]").trim()
                    }
                    t.startsWith("#") || t.startsWith(";") || t.startsWith("//") -> {
                        if (currentLines.isNotEmpty()) flush()
                        currentName = t.trimStart('#', ';', '/', ' ')
                    }
                    else -> {
                        if (currentLines.isNotEmpty()) flush()
                        currentName = t
                    }
                }
            }
            flush()
            return entries
        }

        fun compileEnabledCodeText(entries: List<CheatEntry>): String =
            entries.filter { it.enabled && it.code.isNotBlank() }
                .joinToString("\n\n") { it.code.trim() }
    }
}

/** 16 authentic Nintendo DS Firmware favorite colors. */
val DS_FIRMWARE_COLORS: List<Pair<String, Long>> = listOf(
    "Gray" to 0xFF6B7280,
    "Brown" to 0xFF8B5A2B,
    "Red" to 0xFFDC2626,
    "Light Pink" to 0xFFF472B6,
    "Orange" to 0xFFF97316,
    "Yellow" to 0xFFEAB308,
    "Lime Green" to 0xFF84CC16,
    "Green" to 0xFF22C55E,
    "Dark Green" to 0xFF15803D,
    "Turquoise" to 0xFF14B8A6,
    "Light Blue" to 0xFF38BDF8,
    "Blue" to 0xFF2563EB,
    "Dark Blue" to 0xFF1D4ED8,
    "Dark Purple" to 0xFF7C3AED,
    "Purple" to 0xFFA855F7,
    "Magenta" to 0xFFEC4899
)

val DS_FIRMWARE_LANGUAGES: List<String> = listOf(
    "Japanese", "English", "French", "German", "Italian", "Spanish"
)

data class GameProfile(
    val gameCode: String,
    val cleanTitle: String,
    val shadersEnabled: Boolean = true,
    val shaderProfile: String = "native_sharp",
    val textureFilter: TextureFilterMode = TextureFilterMode.SHARP,
    val integerScaling: Boolean = false,
    val keepAspectRatio: Boolean = true,
    val screenGapDp: Int = 6,
    val hybridRatio: Float = 0.68f,
    val defaultLayout: ScreenLayoutMode = ScreenLayoutMode.STACKED,
    val screensSwapped: Boolean = false,
    val screenOrientation: ScreenOrientationMode = ScreenOrientationMode.AUTO,
    val hideAllUi: Boolean = false,
    val showPerfHud: Boolean = false,
    val showTouchControls: Boolean = true,
    // Performance & core
    val frameskipMode: FrameskipMode = FrameskipMode.OFF,
    val frameskipValue: Int = 1,
    val fastForwardSpeedCap: Int = 3, // 0 = unlimited, otherwise 2/3/4/6/8
    val jitEnabled: Boolean = true,
    val jitMaxBlockSize: Int = 32,
    val jitBranchOpt: Boolean = true,
    val jitLiteralOpt: Boolean = true,
    val jitFastMemory: Boolean = true,
    val threaded3D: Boolean = true,
    val frameLimitFps: Int = 60,
    val batteryMode: BatteryPerfMode = BatteryPerfMode.BATTERY_SMART,
    // Audio & system
    val soundEnabled: Boolean = true,
    val volume: Float = 1.0f,
    val audioInterpolation: Int = 2, // 0=None, 1=Linear, 2=Cosine, 3=Cubic, 4=SNESGaussian
    val audioBitDepth: AudioBitDepthMode = AudioBitDepthMode.AUTO,
    val micSource: String = "blow",  // "blow" | "device" | "off"
    val micGain: Float = 1.0f,
    val dsiEnhanced: Boolean = false,
    val preferDsiMode: Boolean = false,
    val slot2Addon: Slot2AddonType = Slot2AddonType.NONE,
    val vibrationEnabled: Boolean = true,
    val autoSaveOnExit: Boolean = true,
    val notes: String = "",
    // Cheats
    val cheatsEnabled: Boolean = false,
    val cheatText: String = "",
    val cheatsJson: String = "",
    // Per-game controller remaps: JSON {"A":97,...}
    val buttonOverrides: String = ""
) {
    fun parsedCheats(): List<CheatEntry> = CheatEntry.parseList(cheatsJson, cheatText)
    fun activeCheatText(): String {
        val parsed = parsedCheats()
        return if (parsed.isNotEmpty()) CheatEntry.compileEnabledCodeText(parsed) else cheatText
    }
}

data class GameEntry(
    val id: String,
    val cleanTitle: String,
    val fileKey: String,        // Clean filesystem key used for saves & states
    val gameCode: String,
    val system: String,         // NDS, DSi-Enhanced, DSi-Exclusive
    val publisher: String = "Nintendo DS",
    val genre: String = "Nintendo DS",
    val releaseYear: Int = 0,
    val sizeBytes: Long,
    val romPath: String?,       // Local readable path if cached/extracted
    val sourceUri: String?,     // SAF Uri in user's ROM folder
    val isZipArchive: Boolean = false,
    val icon: Bitmap? = null,
    val isFavorite: Boolean = false,
    val playTimeSeconds: Long = 0L,
    val lastPlayedMs: Long = 0L,
    val profile: GameProfile
)

data class AppSettings(
    val setupVersion: Int = 0,
    // Appearance
    val darkTheme: Boolean = true,
    val themePreset: String = "monochrome",
    val highContrastBorders: Boolean = false,
    val reduceMotion: Boolean = false,
    val oledBlack: Boolean = false,
    val libraryColumns: Int = 5,
    val showRecentShelf: Boolean = true,
    val showCartridgeTitles: Boolean = false,
    val blurredLoadingScreen: Boolean = true,
    val librarySort: LibrarySortMode = LibrarySortMode.TITLE_AZ,
    // Library & Artwork
    val romFolderUri: String? = null,
    val romFolderDisplayName: String? = null,
    val scanSubfolders: Boolean = true,
    val autoScrapeArtwork: Boolean = true,
    val recentGames: List<String> = emptyList(),
    val favoriteGames: Set<String> = emptySet(),
    // Video & Shaders defaults
    val shadersEnabled: Boolean = true,
    val defaultShaderProfile: String = "native_sharp",
    val textureFilter: TextureFilterMode = TextureFilterMode.SHARP,
    val integerScaling: Boolean = false,
    val keepAspectRatio: Boolean = true,
    val frameskipMode: FrameskipMode = FrameskipMode.OFF,
    val frameskipValue: Int = 1,
    val fastForwardSpeedCap: Int = 3,
    val showPerformanceHud: Boolean = false,
    val showFastForwardIndicator: Boolean = true,
    val threaded3D: Boolean = true,
    // Screens & Layouts
    val defaultLayout: ScreenLayoutMode = ScreenLayoutMode.STACKED,
    val screenGapDp: Int = 6,
    val hybridRatio: Float = 0.68f,
    val screensSwapped: Boolean = false,
    val screenOrientation: ScreenOrientationMode = ScreenOrientationMode.AUTO,
    val dualScreenAutoDetect: Boolean = true,
    val externalDisplayMode: ExternalDisplayMode = ExternalDisplayMode.SECOND_SCREEN,
    val externalIntegerScale: Boolean = false,
    // On-Screen Controls
    val showTouchControls: Boolean = true,
    val autoHideTouchOnGamepad: Boolean = true,
    val touchOpacity: Float = 0.50f,
    val touchControlScale: Float = 1.0f,
    val touchPadStyle: TouchPadStyle = TouchPadStyle.DARK,
    val leftHandedTouch: Boolean = false,
    val showStartSelect: Boolean = true,
    val showQuickMenuButton: Boolean = false,
    val vibrationEnabled: Boolean = true,
    val touchNoDiagonals: Boolean = false,
    // Controller & Hotkeys
    val fastForwardMode: FastForwardMode = FastForwardMode.TOGGLE,
    val analogDeadzone: Float = 0.25f,
    val rightStickMode: RightStickMode = RightStickMode.TOUCH_POINTER,
    val analogTriggersAsLR: Boolean = false,
    val rumbleDevice: RumbleDeviceMode = RumbleDeviceMode.DEVICE,
    val disableBackButton: Boolean = false,
    val globalButtonOverrides: String = "",
    // Layout-changing hotkeys are unbound by default so R2/L2 cannot flip layouts
    // accidentally during gameplay; layouts are chosen from the in-game menu instead.
    val hotkeySwapScreens: Int = KeyEvent.KEYCODE_UNKNOWN,
    val hotkeyCycleLayout: Int = KeyEvent.KEYCODE_UNKNOWN,
    val hotkeyFastForward: Int = KeyEvent.KEYCODE_BUTTON_THUMBR,
    val hotkeyQuickMenu: Int = KeyEvent.KEYCODE_BUTTON_MODE,
    val hotkeyMicBlow: Int = KeyEvent.KEYCODE_BUTTON_THUMBL,
    val hotkeyQuickSave: Int = KeyEvent.KEYCODE_UNKNOWN,
    val hotkeyQuickLoad: Int = KeyEvent.KEYCODE_UNKNOWN,
    val hotkeyRewind: Int = KeyEvent.KEYCODE_UNKNOWN,
    val hotkeyCloseLid: Int = KeyEvent.KEYCODE_UNKNOWN,
    val hotkeyScreenshot: Int = KeyEvent.KEYCODE_UNKNOWN,
    val hotkeyToggleTouch: Int = KeyEvent.KEYCODE_UNKNOWN,
    // Audio & Microphone
    val soundEnabled: Boolean = true,
    val masterVolume: Float = 1.0f,
    val audioInterpolation: Int = 2,
    val audioBitDepth: AudioBitDepthMode = AudioBitDepthMode.AUTO,
    val audioLatency: AudioLatencyLevel = AudioLatencyLevel.MEDIUM,
    val defaultMicSource: String = "blow",
    val micGain: Float = 1.0f,
    // DS / DSi System & Firmware
    val playerName: String = "Player",
    val userAvatarPath: String? = null,
    val firmwareLanguage: Int = 1,
    val firmwareColor: Int = 10, // Light Blue
    val birthdayMonth: Int = 1,
    val birthdayDay: Int = 1,
    val firmwareMessage: String = "",
    val defaultSlot2Addon: Slot2AddonType = Slot2AddonType.RUMBLE_PAK,
    val useSystemRtc: Boolean = true,
    val customRtcOffsetSeconds: Long = 0L,
    val preferDsiMode: Boolean = false,
    val useUserBiosFirmware: Boolean = false,
    val bootViaFirmware: Boolean = false,
    val biosFolderUri: String? = null,
    val biosFolderDisplayName: String? = null,
    val dsBios9Path: String? = null,
    val dsBios7Path: String? = null,
    val dsFirmwarePath: String? = null,
    val dsiBios9Path: String? = null,
    val dsiBios7Path: String? = null,
    val dsiFirmwarePath: String? = null,
    val dsiNandPath: String? = null,
    // Saves & States
    val savesFolderUri: String? = null,
    val savesFolderDisplayName: String? = null,
    val autosaveInterval: AutosaveInterval = AutosaveInterval.ON_EXIT,
    val autoloadLastState: Boolean = false,
    val rewindEnabled: Boolean = true,
    val confirmStateOverwrite: Boolean = true,
    val confirmStateLoad: Boolean = false,
    // Core & Advanced
    val jitEnabled: Boolean = true,
    val jitMaxBlockSize: Int = 32,
    val jitBranchOpt: Boolean = true,
    val jitLiteralOpt: Boolean = true,
    val jitFastMemory: Boolean = true,
    val defaultBatteryMode: BatteryPerfMode = BatteryPerfMode.BATTERY_SMART,
    val cheatsEnabledGlobally: Boolean = true,
    val diagnosticLogging: Boolean = false
)
