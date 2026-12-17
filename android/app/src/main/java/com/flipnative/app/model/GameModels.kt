package com.flipnative.app.model

import android.graphics.Bitmap

enum class ScreenLayoutMode(val id: String, val label: String) {
    STACKED("stacked", "Top / Bottom Stacked"),
    SIDE_BY_SIDE("side_by_side", "Side-by-Side"),
    HYBRID_TOP("hybrid_top", "Hybrid (Large Top)"),
    HYBRID_BOTTOM("hybrid_bottom", "Hybrid (Large Touch)"),
    SINGLE_FOCUS("single_focus", "Single Screen Focus"),
    BOOK_VERTICAL("book_vertical", "Book Mode (Vertical)");

    companion object {
        fun fromId(id: String): ScreenLayoutMode = entries.firstOrNull { it.id == id } ?: STACKED
    }
}

enum class FastForwardMode(val id: String, val label: String, val summary: String) {
    HOLD("hold", "Hold", "Fast forward only while the hotkey is held down"),
    TOGGLE("toggle", "Toggle", "Press once to start fast forward, press again to stop");

    companion object {
        fun fromId(id: String): FastForwardMode = entries.firstOrNull { it.id == id } ?: HOLD
    }
}

enum class BatteryPerfMode(val id: String, val label: String, val summary: String) {
    BATTERY_SMART("battery_smart", "Battery Smart", "Adaptive frame pacing & idle sleep for maximum battery life"),
    BALANCED_PERF("balanced_perf", "Balanced", "High performance with smooth thermal & battery balance"),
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
    val genre: String = "Action",
    val releaseYear: Int = 2008
)

data class GameProfile(
    val gameCode: String,
    val cleanTitle: String,
    val shadersEnabled: Boolean = true,
    val shaderProfile: String = "native_sharp",
    val resolutionScale: Int = 1,
    val jitEnabled: Boolean = true,
    val jitMaxBlockSize: Int = 32,
    val jitBranchOpt: Boolean = true,
    val jitLiteralOpt: Boolean = true,
    val jitFastMemory: Boolean = true,
    val threaded3D: Boolean = true,
    val frameLimitFps: Int = 60,
    val batteryMode: BatteryPerfMode = BatteryPerfMode.BATTERY_SMART,
    val defaultLayout: ScreenLayoutMode = ScreenLayoutMode.STACKED,
    val screensSwapped: Boolean = false,
    val hideAllUi: Boolean = false,
    val showPerfHud: Boolean = false,
    val showTouchControls: Boolean = true,
    val directLaunchFromRom: Boolean = false,
    val audioInterpolation: Int = 1, // 0=None, 1=Linear (cleanest/fastest), 2=Cosine, 3=Cubic
    val dsiEnhanced: Boolean = false,
    val preferDsiMode: Boolean = false,
    val notes: String = "",
    // Display pipeline
    val outputScale: Int = 1,             // 1x Native, 2x HD, 3x Ultra presentation quality
    val integerScaling: Boolean = false,  // Crisp integer pixel multiples
    val keepAspectRatio: Boolean = true,  // Preserve 4:3 DS aspect
    // Audio & system
    val micSource: String = "blow",       // "blow" | "device" | "off"
    val fastForwardSpeedCap: Int = 0,     // 0 = unlimited, otherwise 2x/3x/4x/6x
    val vibrationEnabled: Boolean = true,
    val autoSaveOnExit: Boolean = false,
    // Cheats
    val cheatsEnabled: Boolean = false,
    val cheatText: String = "",
    // Per-game controller remaps: JSON {"BUTTON_A":20,...}
    val buttonOverrides: String = ""
)

data class GameEntry(
    val id: String,
    val cleanTitle: String,
    val buildFolderName: String,
    val gameCode: String,
    val system: String, // NDS, DSi-Enhanced, DSi-Exclusive
    val publisher: String = "Nintendo DS",
    val genre: String = "Action",
    val releaseYear: Int = 2008,
    val sizeBytes: Long,
    val romPath: String?,       // Local readable path for Direct Play
    val sourceUri: String?,     // SAF Uri if imported from external folder
    val buildDirPath: String? = null, // Non-null only for legacy app-storage builds in FlipNative/Builds/<Clean Name>/
    val buildDirUri: String? = null,  // SAF folder Uri when the build lives in the user's chosen Builds folder
    val buildPayloadUri: String? = null, // SAF Uri of game.fnrom in the user's chosen Builds folder
    val arm9AotBlocks: Int = 0,
    val arm7AotBlocks: Int = 0,
    val staticEligibleBlocks: Int = 0,
    val staticTotalBlocks: Int = 0,
    val staticEligibleBytes: Int = 0,
    val isBuilt: Boolean = false,
    val isSupported: Boolean = true,
    val icon: Bitmap? = null,
    val profile: GameProfile
)

data class AppSettings(
    val setupVersion: Int = 0,
    val darkTheme: Boolean = true,
    val themePreset: String = "monochrome",
    val highContrastBorders: Boolean = false,
    val reduceMotion: Boolean = false,
    val oledBlack: Boolean = false,
    val showRecentShelf: Boolean = true,
    val recentGames: List<String> = emptyList(),
    val alwaysDirectLaunch: Boolean = false,
    val playerName: String = "Player",
    val userAvatarPath: String? = null,
    val romFolderUri: String? = null,
    val romFolderDisplayName: String? = null,
    val sameFolderForBuildsAndSaves: Boolean = true,
    val buildsFolderUri: String? = null,
    val buildsFolderDisplayName: String? = null,
    val savesFolderUri: String? = null,
    val savesFolderDisplayName: String? = null,
    val showTouchControls: Boolean = true,
    val autoHideTouchOnGamepad: Boolean = true,
    val touchOpacity: Float = 0.50f,
    val touchControlScale: Float = 1.0f,
    val leftHandedTouch: Boolean = false,
    val dualScreenAutoDetect: Boolean = true,
    val showPerformanceHud: Boolean = false,
    val defaultBatteryMode: BatteryPerfMode = BatteryPerfMode.BATTERY_SMART,
    val fastForwardMode: FastForwardMode = FastForwardMode.HOLD,
    val vibrationEnabled: Boolean = true,
    val useUserBiosFirmware: Boolean = false,
    val dsiFolderUri: String? = null,
    val dsiFolderDisplayName: String? = null,
    val dsiBios9Path: String? = null,
    val dsiBios7Path: String? = null,
    val dsiFirmwarePath: String? = null,
    val dsiNandPath: String? = null,
    val hotkeySwapScreens: Int = android.view.KeyEvent.KEYCODE_BUTTON_R2,
    val hotkeyCycleLayout: Int = android.view.KeyEvent.KEYCODE_BUTTON_L2,
    val hotkeyFastForward: Int = android.view.KeyEvent.KEYCODE_BUTTON_THUMBR,
    val hotkeyQuickMenu: Int = android.view.KeyEvent.KEYCODE_BUTTON_MODE,
    val hotkeyMicBlow: Int = android.view.KeyEvent.KEYCODE_BUTTON_THUMBL,
    // Experimental static ARM64 AOT core for supported ARM/Thumb basic blocks (falls back to JIT)
    val staticCoreExperimental: Boolean = false
)
