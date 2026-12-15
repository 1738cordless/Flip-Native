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

enum class BatteryPerfMode(val id: String, val label: String, val summary: String) {
    BATTERY_SMART("battery_smart", "Battery Smart", "Adaptive frame pacing & idle sleep for maximum battery life"),
    BALANCED_PERF("balanced_perf", "Balanced", "High performance with smooth thermal & battery balance"),
    MAX_PERFORMANCE("max_performance", "Max Performance", "Uncapped JIT block aggressiveness & threaded 3D for heavy titles");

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

data class GameProfile(
    val gameCode: String,
    val cleanTitle: String,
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
    val audioInterpolation: Int = 2, // 0=None, 1=Linear, 2=Cosine, 3=Cubic
    val dsiEnhanced: Boolean = false,
    val preferDsiMode: Boolean = false,
    val notes: String = ""
)

data class GameEntry(
    val id: String,
    val cleanTitle: String,
    val buildFolderName: String,
    val gameCode: String,
    val system: String, // NDS, DSi-Enhanced, DSi-Exclusive
    val sizeBytes: Long,
    val romPath: String?,       // Local readable path for Direct Play
    val sourceUri: String?,     // SAF Uri if imported from external folder
    val buildDirPath: String?,  // Non-null when a Native Build exists in FlipNative/Builds/<Clean Name>/
    val arm9AotBlocks: Int = 0,
    val arm7AotBlocks: Int = 0,
    val isBuilt: Boolean = false,
    val isSupported: Boolean = true,
    val icon: Bitmap? = null,
    val profile: GameProfile
)

data class AppSettings(
    val playerName: String = "Player",
    val romFolderUri: String? = null,
    val romFolderDisplayName: String? = null,
    val showTouchControls: Boolean = true,
    val autoHideTouchOnGamepad: Boolean = true,
    val touchOpacity: Float = 0.55f,
    val dualScreenAutoDetect: Boolean = true,
    val showPerformanceHud: Boolean = true,
    val defaultBatteryMode: BatteryPerfMode = BatteryPerfMode.BATTERY_SMART,
    val dsiBios9Path: String? = null,
    val dsiBios7Path: String? = null,
    val dsiFirmwarePath: String? = null,
    val dsiNandPath: String? = null,
    // Hotkey Android KeyEvent keycodes (melonDS / handheld friendly defaults)
    val hotkeySwapScreens: Int = android.view.KeyEvent.KEYCODE_BUTTON_R2,
    val hotkeyCycleLayout: Int = android.view.KeyEvent.KEYCODE_BUTTON_L2,
    val hotkeyFastForward: Int = android.view.KeyEvent.KEYCODE_BUTTON_THUMBR,
    val hotkeyQuickMenu: Int = android.view.KeyEvent.KEYCODE_BUTTON_MODE,
    val hotkeyMicBlow: Int = android.view.KeyEvent.KEYCODE_BUTTON_THUMBL
)
