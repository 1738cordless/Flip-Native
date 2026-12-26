package com.flipnative.app.data

import android.content.Context
import android.view.KeyEvent
import com.flipnative.app.model.*

class SettingsRepository(context: Context) {
    companion object {
        const val CURRENT_SETUP_VERSION = 3

        /** Old (pre-v2) defaults that mapped layout hotkeys onto the analog triggers. */
        private const val LEGACY_HOTKEY_SWAP_SCREENS = KeyEvent.KEYCODE_BUTTON_R2
        private const val LEGACY_HOTKEY_CYCLE_LAYOUT = KeyEvent.KEYCODE_BUTTON_L2
        private const val KEY_HOTKEY_DEFAULTS_MIGRATED = "hotkey_layout_defaults_migrated_v2"
    }
    private val prefs = context.getSharedPreferences("flip_native_settings", Context.MODE_PRIVATE)

    /**
     * One-time migration: saved bindings that still equal the old R2/L2 defaults are
     * reset to UNKNOWN so the triggers stop flipping layouts during gameplay.
     * Bindings the user customised to anything else are left untouched.
     */
    private fun migrateHotkeyLayoutDefaultsIfNeeded() {
        if (prefs.getBoolean(KEY_HOTKEY_DEFAULTS_MIGRATED, false)) return
        val editor = prefs.edit()
        if (prefs.contains("hk_swap_screens") &&
            prefs.getInt("hk_swap_screens", KeyEvent.KEYCODE_UNKNOWN) == LEGACY_HOTKEY_SWAP_SCREENS
        ) {
            editor.putInt("hk_swap_screens", KeyEvent.KEYCODE_UNKNOWN)
        }
        if (prefs.contains("hk_cycle_layout") &&
            prefs.getInt("hk_cycle_layout", KeyEvent.KEYCODE_UNKNOWN) == LEGACY_HOTKEY_CYCLE_LAYOUT
        ) {
            editor.putInt("hk_cycle_layout", KeyEvent.KEYCODE_UNKNOWN)
        }
        editor.putBoolean(KEY_HOTKEY_DEFAULTS_MIGRATED, true)
        editor.apply()
    }

    fun load(): AppSettings {
        migrateHotkeyLayoutDefaultsIfNeeded()
        return loadInternal()
    }

    private fun loadInternal(): AppSettings = AppSettings(
        setupVersion = prefs.getInt("setup_version", 0),
        darkTheme = prefs.getBoolean("dark_theme", true),
        themePreset = prefs.getString("theme_preset", "monochrome") ?: "monochrome",
        highContrastBorders = prefs.getBoolean("high_contrast_borders", false),
        reduceMotion = prefs.getBoolean("reduce_motion", false),
        oledBlack = prefs.getBoolean("oled_black", false),
        libraryColumns = prefs.getInt("library_columns", 5).coerceIn(4, 6),
        showRecentShelf = prefs.getBoolean("show_recent_shelf", true),
        showCartridgeTitles = prefs.getBoolean("show_cartridge_titles", false),
        blurredLoadingScreen = prefs.getBoolean("blurred_loading_screen", true),
        librarySort = LibrarySortMode.fromId(prefs.getString("library_sort", LibrarySortMode.TITLE_AZ.id) ?: LibrarySortMode.TITLE_AZ.id),
        romFolderUri = prefs.getString("rom_folder_uri", null),
        romFolderDisplayName = prefs.getString("rom_folder_name", null),
        scanSubfolders = prefs.getBoolean("scan_subfolders", true),
        autoScrapeArtwork = prefs.getBoolean("auto_scrape_artwork", true),
        recentGames = prefs.getString("recent_games", "")?.split("|")?.filter { it.isNotBlank() } ?: emptyList(),
        favoriteGames = prefs.getString("favorite_games", "")?.split("|")?.filter { it.isNotBlank() }?.toSet() ?: emptySet(),
        shadersEnabled = prefs.getBoolean("shaders_enabled", true),
        defaultShaderProfile = prefs.getString("default_shader_profile", "native_sharp") ?: "native_sharp",
        textureFilter = TextureFilterMode.fromId(prefs.getString("texture_filter", TextureFilterMode.SHARP.id) ?: TextureFilterMode.SHARP.id),
        integerScaling = prefs.getBoolean("integer_scaling", false),
        keepAspectRatio = prefs.getBoolean("keep_aspect_ratio", true),
        frameskipMode = FrameskipMode.fromId(prefs.getString("frameskip_mode", FrameskipMode.OFF.id) ?: FrameskipMode.OFF.id),
        frameskipValue = prefs.getInt("frameskip_value", 1).coerceIn(1, 9),
        fastForwardSpeedCap = prefs.getInt("fast_forward_speed_cap", 3),
        showPerformanceHud = prefs.getBoolean("show_perf_hud", false),
        showFastForwardIndicator = prefs.getBoolean("show_ff_indicator", true),
        threaded3D = prefs.getBoolean("threaded_3d", true),
        defaultLayout = ScreenLayoutMode.fromId(prefs.getString("default_layout", ScreenLayoutMode.STACKED.id) ?: ScreenLayoutMode.STACKED.id),
        screenGapDp = prefs.getInt("screen_gap_dp", 6).coerceIn(0, 32),
        hybridRatio = prefs.getFloat("hybrid_ratio", 0.68f).coerceIn(0.55f, 0.82f),
        screensSwapped = prefs.getBoolean("screens_swapped", false),
        screenOrientation = ScreenOrientationMode.fromId(prefs.getString("screen_orientation", ScreenOrientationMode.AUTO.id) ?: ScreenOrientationMode.AUTO.id),
        dualScreenAutoDetect = prefs.getBoolean("dual_screen_auto", true),
        externalDisplayMode = ExternalDisplayMode.fromId(prefs.getString("external_display_mode", ExternalDisplayMode.SECOND_SCREEN.id) ?: ExternalDisplayMode.SECOND_SCREEN.id),
        externalIntegerScale = prefs.getBoolean("external_integer_scale", false),
        showTouchControls = prefs.getBoolean("show_touch_controls", true),
        autoHideTouchOnGamepad = prefs.getBoolean("auto_hide_touch_gamepad", true),
        touchOpacity = prefs.getFloat("touch_opacity", 0.52f).coerceIn(0.05f, 1f),
        touchControlScale = prefs.getFloat("touch_control_scale", 1.0f).coerceIn(0.75f, 1.4f),
        touchPadStyle = TouchPadStyle.fromId(prefs.getString("touch_pad_style", TouchPadStyle.DARK.id) ?: TouchPadStyle.DARK.id),
        leftHandedTouch = prefs.getBoolean("left_handed_touch", false),
        showStartSelect = prefs.getBoolean("show_start_select", true),
        showQuickMenuButton = prefs.getBoolean("show_quick_menu_button", false),
        vibrationEnabled = prefs.getBoolean("vibration_enabled", true),
        touchNoDiagonals = prefs.getBoolean("touch_no_diagonals", false),
        fastForwardMode = FastForwardMode.fromId(prefs.getString("fast_forward_mode", FastForwardMode.TOGGLE.id) ?: FastForwardMode.TOGGLE.id),
        analogDeadzone = prefs.getFloat("analog_deadzone", 0.25f).coerceIn(0.05f, 0.60f),
        rightStickMode = RightStickMode.fromId(prefs.getString("right_stick_mode", RightStickMode.TOUCH_POINTER.id) ?: RightStickMode.TOUCH_POINTER.id),
        analogTriggersAsLR = prefs.getBoolean("analog_triggers_lr", false),
        rumbleDevice = RumbleDeviceMode.fromId(prefs.getInt("rumble_device", RumbleDeviceMode.DEVICE.id)),
        disableBackButton = prefs.getBoolean("disable_back_button", false),
        globalButtonOverrides = prefs.getString("global_button_overrides", "") ?: "",
        hotkeySwapScreens = prefs.getInt("hk_swap_screens", KeyEvent.KEYCODE_UNKNOWN),
        hotkeyCycleLayout = prefs.getInt("hk_cycle_layout", KeyEvent.KEYCODE_UNKNOWN),
        hotkeyFastForward = prefs.getInt("hk_fast_forward", KeyEvent.KEYCODE_BUTTON_THUMBR),
        hotkeyQuickMenu = prefs.getInt("hk_quick_menu", KeyEvent.KEYCODE_BUTTON_MODE),
        hotkeyMicBlow = prefs.getInt("hk_mic_blow", KeyEvent.KEYCODE_BUTTON_THUMBL),
        hotkeyQuickSave = prefs.getInt("hk_quick_save", KeyEvent.KEYCODE_UNKNOWN),
        hotkeyQuickLoad = prefs.getInt("hk_quick_load", KeyEvent.KEYCODE_UNKNOWN),
        hotkeyRewind = prefs.getInt("hk_rewind", KeyEvent.KEYCODE_UNKNOWN),
        hotkeyCloseLid = prefs.getInt("hk_close_lid", KeyEvent.KEYCODE_UNKNOWN),
        hotkeyScreenshot = prefs.getInt("hk_screenshot", KeyEvent.KEYCODE_UNKNOWN),
        hotkeyToggleTouch = prefs.getInt("hk_toggle_touch", KeyEvent.KEYCODE_UNKNOWN),
        soundEnabled = prefs.getBoolean("sound_enabled", true),
        masterVolume = prefs.getFloat("master_volume", 1.0f).coerceIn(0f, 1f),
        audioInterpolation = prefs.getInt("audio_interpolation", 2).coerceIn(0, 4),
        audioBitDepth = AudioBitDepthMode.fromId(prefs.getInt("audio_bit_depth", 0)),
        audioLatency = AudioLatencyLevel.fromId(prefs.getInt("audio_latency", 1)),
        defaultMicSource = prefs.getString("default_mic_source", "blow") ?: "blow",
        micGain = prefs.getFloat("mic_gain", 1.0f).coerceIn(0.25f, 3.0f),
        playerName = prefs.getString("player_name", "Player") ?: "Player",
        userAvatarPath = prefs.getString("user_avatar_path", null),
        firmwareLanguage = prefs.getInt("firmware_language", 1).coerceIn(0, 5),
        firmwareColor = prefs.getInt("firmware_color", 10).coerceIn(0, 15),
        birthdayMonth = prefs.getInt("birthday_month", 1).coerceIn(1, 12),
        birthdayDay = prefs.getInt("birthday_day", 1).coerceIn(1, 31),
        firmwareMessage = prefs.getString("firmware_message", "") ?: "",
        defaultSlot2Addon = Slot2AddonType.fromId(prefs.getInt("default_slot2_addon", Slot2AddonType.RUMBLE_PAK.id)),
        useSystemRtc = prefs.getBoolean("use_system_rtc", true),
        customRtcOffsetSeconds = prefs.getLong("custom_rtc_offset_sec", 0L),
        preferDsiMode = prefs.getBoolean("prefer_dsi_mode", false),
        useUserBiosFirmware = prefs.getBoolean("use_user_bios_firmware", false),
        bootViaFirmware = prefs.getBoolean("boot_via_firmware", false),
        biosFolderUri = prefs.getString("bios_folder_uri", prefs.getString("dsi_folder_uri", null)),
        biosFolderDisplayName = prefs.getString("bios_folder_name", prefs.getString("dsi_folder_name", null)),
        dsBios9Path = prefs.getString("ds_bios9_path", null),
        dsBios7Path = prefs.getString("ds_bios7_path", null),
        dsFirmwarePath = prefs.getString("ds_firmware_path", null),
        dsiBios9Path = prefs.getString("dsi_bios9_path", null),
        dsiBios7Path = prefs.getString("dsi_bios7_path", null),
        dsiFirmwarePath = prefs.getString("dsi_firmware_path", null),
        dsiNandPath = prefs.getString("dsi_nand_path", null),
        savesFolderUri = prefs.getString("saves_folder_uri", null),
        savesFolderDisplayName = prefs.getString("saves_folder_name", null),
        autosaveInterval = AutosaveInterval.fromId(prefs.getInt("autosave_interval", AutosaveInterval.ON_EXIT.id)),
        autoloadLastState = prefs.getBoolean("autoload_last_state", false),
        rewindEnabled = prefs.getBoolean("rewind_enabled", true),
        confirmStateOverwrite = prefs.getBoolean("confirm_state_overwrite", true),
        confirmStateLoad = prefs.getBoolean("confirm_state_load", false),
        jitEnabled = prefs.getBoolean("jit_enabled", true),
        jitMaxBlockSize = prefs.getInt("jit_max_block_size", 32).coerceIn(1, 32),
        jitBranchOpt = prefs.getBoolean("jit_branch_opt", true),
        jitLiteralOpt = prefs.getBoolean("jit_literal_opt", true),
        jitFastMemory = prefs.getBoolean("jit_fast_memory", true),
        defaultBatteryMode = BatteryPerfMode.fromId(prefs.getString("default_battery_mode", BatteryPerfMode.BATTERY_SMART.id) ?: BatteryPerfMode.BATTERY_SMART.id),
        cheatsEnabledGlobally = prefs.getBoolean("cheats_enabled_globally", true),
        diagnosticLogging = prefs.getBoolean("diagnostic_logging", false)
    )

    fun save(s: AppSettings) {
        prefs.edit()
            .putInt("setup_version", s.setupVersion)
            .putBoolean("dark_theme", s.darkTheme)
            .putString("theme_preset", s.themePreset)
            .putBoolean("high_contrast_borders", s.highContrastBorders)
            .putBoolean("reduce_motion", s.reduceMotion)
            .putBoolean("oled_black", s.oledBlack)
            .putInt("library_columns", s.libraryColumns)
            .putBoolean("show_recent_shelf", s.showRecentShelf)
            .putBoolean("show_cartridge_titles", s.showCartridgeTitles)
            .putBoolean("blurred_loading_screen", s.blurredLoadingScreen)
            .putString("library_sort", s.librarySort.id)
            .putString("rom_folder_uri", s.romFolderUri)
            .putString("rom_folder_name", s.romFolderDisplayName)
            .putBoolean("scan_subfolders", s.scanSubfolders)
            .putBoolean("auto_scrape_artwork", s.autoScrapeArtwork)
            .putString("recent_games", s.recentGames.joinToString("|"))
            .putString("favorite_games", s.favoriteGames.joinToString("|"))
            .putBoolean("shaders_enabled", s.shadersEnabled)
            .putString("default_shader_profile", s.defaultShaderProfile)
            .putString("texture_filter", s.textureFilter.id)
            .putBoolean("integer_scaling", s.integerScaling)
            .putBoolean("keep_aspect_ratio", s.keepAspectRatio)
            .putString("frameskip_mode", s.frameskipMode.id)
            .putInt("frameskip_value", s.frameskipValue)
            .putInt("fast_forward_speed_cap", s.fastForwardSpeedCap)
            .putBoolean("show_perf_hud", s.showPerformanceHud)
            .putBoolean("show_ff_indicator", s.showFastForwardIndicator)
            .putBoolean("threaded_3d", s.threaded3D)
            .putString("default_layout", s.defaultLayout.id)
            .putInt("screen_gap_dp", s.screenGapDp)
            .putFloat("hybrid_ratio", s.hybridRatio)
            .putBoolean("screens_swapped", s.screensSwapped)
            .putString("screen_orientation", s.screenOrientation.id)
            .putBoolean("dual_screen_auto", s.dualScreenAutoDetect)
            .putString("external_display_mode", s.externalDisplayMode.id)
            .putBoolean("external_integer_scale", s.externalIntegerScale)
            .putBoolean("show_touch_controls", s.showTouchControls)
            .putBoolean("auto_hide_touch_gamepad", s.autoHideTouchOnGamepad)
            .putFloat("touch_opacity", s.touchOpacity)
            .putFloat("touch_control_scale", s.touchControlScale)
            .putString("touch_pad_style", s.touchPadStyle.id)
            .putBoolean("left_handed_touch", s.leftHandedTouch)
            .putBoolean("show_start_select", s.showStartSelect)
            .putBoolean("show_quick_menu_button", s.showQuickMenuButton)
            .putBoolean("vibration_enabled", s.vibrationEnabled)
            .putBoolean("touch_no_diagonals", s.touchNoDiagonals)
            .putString("fast_forward_mode", s.fastForwardMode.id)
            .putFloat("analog_deadzone", s.analogDeadzone)
            .putString("right_stick_mode", s.rightStickMode.id)
            .putBoolean("analog_triggers_lr", s.analogTriggersAsLR)
            .putInt("rumble_device", s.rumbleDevice.id)
            .putBoolean("disable_back_button", s.disableBackButton)
            .putString("global_button_overrides", s.globalButtonOverrides)
            .putInt("hk_swap_screens", s.hotkeySwapScreens)
            .putInt("hk_cycle_layout", s.hotkeyCycleLayout)
            .putInt("hk_fast_forward", s.hotkeyFastForward)
            .putInt("hk_quick_menu", s.hotkeyQuickMenu)
            .putInt("hk_mic_blow", s.hotkeyMicBlow)
            .putInt("hk_quick_save", s.hotkeyQuickSave)
            .putInt("hk_quick_load", s.hotkeyQuickLoad)
            .putInt("hk_rewind", s.hotkeyRewind)
            .putInt("hk_close_lid", s.hotkeyCloseLid)
            .putInt("hk_screenshot", s.hotkeyScreenshot)
            .putInt("hk_toggle_touch", s.hotkeyToggleTouch)
            .putBoolean("sound_enabled", s.soundEnabled)
            .putFloat("master_volume", s.masterVolume)
            .putInt("audio_interpolation", s.audioInterpolation)
            .putInt("audio_bit_depth", s.audioBitDepth.id)
            .putInt("audio_latency", s.audioLatency.id)
            .putString("default_mic_source", s.defaultMicSource)
            .putFloat("mic_gain", s.micGain)
            .putString("player_name", s.playerName.take(10).ifBlank { "Player" })
            .putString("user_avatar_path", s.userAvatarPath)
            .putInt("firmware_language", s.firmwareLanguage)
            .putInt("firmware_color", s.firmwareColor)
            .putInt("birthday_month", s.birthdayMonth)
            .putInt("birthday_day", s.birthdayDay)
            .putString("firmware_message", s.firmwareMessage.take(26))
            .putInt("default_slot2_addon", s.defaultSlot2Addon.id)
            .putBoolean("use_system_rtc", s.useSystemRtc)
            .putLong("custom_rtc_offset_sec", s.customRtcOffsetSeconds)
            .putBoolean("prefer_dsi_mode", s.preferDsiMode)
            .putBoolean("use_user_bios_firmware", s.useUserBiosFirmware)
            .putBoolean("boot_via_firmware", s.bootViaFirmware)
            .putString("bios_folder_uri", s.biosFolderUri)
            .putString("bios_folder_name", s.biosFolderDisplayName)
            .putString("ds_bios9_path", s.dsBios9Path)
            .putString("ds_bios7_path", s.dsBios7Path)
            .putString("ds_firmware_path", s.dsFirmwarePath)
            .putString("dsi_bios9_path", s.dsiBios9Path)
            .putString("dsi_bios7_path", s.dsiBios7Path)
            .putString("dsi_firmware_path", s.dsiFirmwarePath)
            .putString("dsi_nand_path", s.dsiNandPath)
            .putString("saves_folder_uri", s.savesFolderUri)
            .putString("saves_folder_name", s.savesFolderDisplayName)
            .putInt("autosave_interval", s.autosaveInterval.id)
            .putBoolean("autoload_last_state", s.autoloadLastState)
            .putBoolean("rewind_enabled", s.rewindEnabled)
            .putBoolean("confirm_state_overwrite", s.confirmStateOverwrite)
            .putBoolean("confirm_state_load", s.confirmStateLoad)
            .putBoolean("jit_enabled", s.jitEnabled)
            .putInt("jit_max_block_size", s.jitMaxBlockSize)
            .putBoolean("jit_branch_opt", s.jitBranchOpt)
            .putBoolean("jit_literal_opt", s.jitLiteralOpt)
            .putBoolean("jit_fast_memory", s.jitFastMemory)
            .putString("default_battery_mode", s.defaultBatteryMode.id)
            .putBoolean("cheats_enabled_globally", s.cheatsEnabledGlobally)
            .putBoolean("diagnostic_logging", s.diagnosticLogging)
            .apply()
    }
}
