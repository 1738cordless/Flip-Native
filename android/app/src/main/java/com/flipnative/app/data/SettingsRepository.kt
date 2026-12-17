package com.flipnative.app.data

import android.content.Context
import android.view.KeyEvent
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.BatteryPerfMode
import com.flipnative.app.model.FastForwardMode

class SettingsRepository(context: Context) {
    companion object {
        const val CURRENT_SETUP_VERSION = 2
    }
    private val prefs = context.getSharedPreferences("flip_native_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        setupVersion = prefs.getInt("setup_version", 0),
        darkTheme = prefs.getBoolean("dark_theme", true),
        themePreset = prefs.getString("theme_preset", "monochrome") ?: "monochrome",
        highContrastBorders = prefs.getBoolean("high_contrast_borders", false),
        reduceMotion = prefs.getBoolean("reduce_motion", false),
        oledBlack = prefs.getBoolean("oled_black", false),
        showRecentShelf = prefs.getBoolean("show_recent_shelf", true),
        recentGames = prefs.getString("recent_games", "")?.split("|")?.filter { it.isNotBlank() } ?: emptyList(),
        alwaysDirectLaunch = prefs.getBoolean("always_direct_launch", false),
        playerName = prefs.getString("player_name", "Player") ?: "Player",
        userAvatarPath = prefs.getString("user_avatar_path", null),
        romFolderUri = prefs.getString("rom_folder_uri", null),
        romFolderDisplayName = prefs.getString("rom_folder_name", null),
        sameFolderForBuildsAndSaves = prefs.getBoolean("same_folder_builds_saves", true),
        buildsFolderUri = prefs.getString("builds_folder_uri", null),
        buildsFolderDisplayName = prefs.getString("builds_folder_name", null),
        savesFolderUri = prefs.getString("saves_folder_uri", null),
        savesFolderDisplayName = prefs.getString("saves_folder_name", null),
        showTouchControls = prefs.getBoolean("show_touch_controls", true),
        autoHideTouchOnGamepad = prefs.getBoolean("auto_hide_touch_gamepad", true),
        touchOpacity = prefs.getFloat("touch_opacity", 0.55f),
        touchControlScale = prefs.getFloat("touch_control_scale", 1.0f),
        leftHandedTouch = prefs.getBoolean("left_handed_touch", false),
        dualScreenAutoDetect = prefs.getBoolean("dual_screen_auto", true),
        showPerformanceHud = prefs.getBoolean("show_perf_hud", true),
        defaultBatteryMode = BatteryPerfMode.fromId(
            prefs.getString("default_battery_mode", BatteryPerfMode.BATTERY_SMART.id) ?: BatteryPerfMode.BATTERY_SMART.id
        ),
        fastForwardMode = FastForwardMode.fromId(
            prefs.getString("fast_forward_mode", FastForwardMode.HOLD.id) ?: FastForwardMode.HOLD.id
        ),
        useUserBiosFirmware = prefs.getBoolean("use_user_bios_firmware", false),
        dsiFolderUri = prefs.getString("dsi_folder_uri", null),
        dsiFolderDisplayName = prefs.getString("dsi_folder_name", null),
        dsiBios9Path = prefs.getString("dsi_bios9_path", null),
        dsiBios7Path = prefs.getString("dsi_bios7_path", null),
        dsiFirmwarePath = prefs.getString("dsi_firmware_path", null),
        dsiNandPath = prefs.getString("dsi_nand_path", null),
        hotkeySwapScreens = prefs.getInt("hk_swap_screens", KeyEvent.KEYCODE_BUTTON_R2),
        hotkeyCycleLayout = prefs.getInt("hk_cycle_layout", KeyEvent.KEYCODE_BUTTON_L2),
        hotkeyFastForward = prefs.getInt("hk_fast_forward", KeyEvent.KEYCODE_BUTTON_THUMBR),
        hotkeyQuickMenu = prefs.getInt("hk_quick_menu", KeyEvent.KEYCODE_BUTTON_MODE),
        hotkeyMicBlow = prefs.getInt("hk_mic_blow", KeyEvent.KEYCODE_BUTTON_THUMBL),
        staticCoreExperimental = prefs.getBoolean("static_core_experimental", false)
    )

    fun save(s: AppSettings) {
        prefs.edit()
            .putInt("setup_version", s.setupVersion)
            .putBoolean("dark_theme", s.darkTheme)
            .putString("theme_preset", s.themePreset)
            .putBoolean("high_contrast_borders", s.highContrastBorders)
            .putBoolean("reduce_motion", s.reduceMotion)
            .putBoolean("oled_black", s.oledBlack)
            .putBoolean("show_recent_shelf", s.showRecentShelf)
            .putString("recent_games", s.recentGames.joinToString("|"))
            .putBoolean("always_direct_launch", s.alwaysDirectLaunch)
            .putString("player_name", s.playerName.take(10).ifBlank { "Player" })
            .putString("user_avatar_path", s.userAvatarPath)
            .putString("rom_folder_uri", s.romFolderUri)
            .putString("rom_folder_name", s.romFolderDisplayName)
            .putBoolean("same_folder_builds_saves", s.sameFolderForBuildsAndSaves)
            .putString("builds_folder_uri", s.buildsFolderUri)
            .putString("builds_folder_name", s.buildsFolderDisplayName)
            .putString("saves_folder_uri", s.savesFolderUri)
            .putString("saves_folder_name", s.savesFolderDisplayName)
            .putBoolean("show_touch_controls", s.showTouchControls)
            .putBoolean("auto_hide_touch_gamepad", s.autoHideTouchOnGamepad)
            .putFloat("touch_opacity", s.touchOpacity)
            .putFloat("touch_control_scale", s.touchControlScale)
            .putBoolean("left_handed_touch", s.leftHandedTouch)
            .putBoolean("dual_screen_auto", s.dualScreenAutoDetect)
            .putBoolean("show_perf_hud", s.showPerformanceHud)
            .putString("default_battery_mode", s.defaultBatteryMode.id)
            .putString("fast_forward_mode", s.fastForwardMode.id)
            .putBoolean("use_user_bios_firmware", s.useUserBiosFirmware)
            .putString("dsi_folder_uri", s.dsiFolderUri)
            .putString("dsi_folder_name", s.dsiFolderDisplayName)
            .putString("dsi_bios9_path", s.dsiBios9Path)
            .putString("dsi_bios7_path", s.dsiBios7Path)
            .putString("dsi_firmware_path", s.dsiFirmwarePath)
            .putString("dsi_nand_path", s.dsiNandPath)
            .putInt("hk_swap_screens", s.hotkeySwapScreens)
            .putInt("hk_cycle_layout", s.hotkeyCycleLayout)
            .putInt("hk_fast_forward", s.hotkeyFastForward)
            .putInt("hk_quick_menu", s.hotkeyQuickMenu)
            .putInt("hk_mic_blow", s.hotkeyMicBlow)
            .putBoolean("static_core_experimental", s.staticCoreExperimental)
            .apply()
    }
}
