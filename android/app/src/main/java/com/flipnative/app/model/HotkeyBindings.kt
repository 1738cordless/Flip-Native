package com.flipnative.app.model

import android.view.KeyEvent
import com.flipnative.app.engine.HotkeyAction

fun AppSettings.hotkeyFor(action: HotkeyAction): Int = when (action) {
    HotkeyAction.SWAP_SCREENS -> hotkeySwapScreens
    HotkeyAction.CYCLE_LAYOUT -> hotkeyCycleLayout
    HotkeyAction.FAST_FORWARD -> hotkeyFastForward
    HotkeyAction.QUICK_MENU -> hotkeyQuickMenu
    HotkeyAction.MIC_BLOW -> hotkeyMicBlow
    HotkeyAction.QUICK_SAVE -> hotkeyQuickSave
    HotkeyAction.QUICK_LOAD -> hotkeyQuickLoad
    HotkeyAction.REWIND -> hotkeyRewind
    HotkeyAction.CLOSE_LID -> hotkeyCloseLid
    HotkeyAction.SCREENSHOT -> hotkeyScreenshot
    HotkeyAction.TOGGLE_TOUCH -> hotkeyToggleTouch
}

fun AppSettings.withHotkey(action: HotkeyAction, keyCode: Int): AppSettings = when (action) {
    HotkeyAction.SWAP_SCREENS -> copy(hotkeySwapScreens = keyCode)
    HotkeyAction.CYCLE_LAYOUT -> copy(hotkeyCycleLayout = keyCode)
    HotkeyAction.FAST_FORWARD -> copy(hotkeyFastForward = keyCode)
    HotkeyAction.QUICK_MENU -> copy(hotkeyQuickMenu = keyCode)
    HotkeyAction.MIC_BLOW -> copy(hotkeyMicBlow = keyCode)
    HotkeyAction.QUICK_SAVE -> copy(hotkeyQuickSave = keyCode)
    HotkeyAction.QUICK_LOAD -> copy(hotkeyQuickLoad = keyCode)
    HotkeyAction.REWIND -> copy(hotkeyRewind = keyCode)
    HotkeyAction.CLOSE_LID -> copy(hotkeyCloseLid = keyCode)
    HotkeyAction.SCREENSHOT -> copy(hotkeyScreenshot = keyCode)
    HotkeyAction.TOGGLE_TOUCH -> copy(hotkeyToggleTouch = keyCode)
}

fun AppSettings.withDefaultHotkeys(): AppSettings {
    val defaults = AppSettings()
    return copy(
        hotkeySwapScreens = defaults.hotkeySwapScreens,
        hotkeyCycleLayout = defaults.hotkeyCycleLayout,
        hotkeyFastForward = defaults.hotkeyFastForward,
        hotkeyQuickMenu = defaults.hotkeyQuickMenu,
        hotkeyMicBlow = defaults.hotkeyMicBlow,
        hotkeyQuickSave = defaults.hotkeyQuickSave,
        hotkeyQuickLoad = defaults.hotkeyQuickLoad,
        hotkeyRewind = defaults.hotkeyRewind,
        hotkeyCloseLid = defaults.hotkeyCloseLid,
        hotkeyScreenshot = defaults.hotkeyScreenshot,
        hotkeyToggleTouch = defaults.hotkeyToggleTouch
    )
}

fun keyCodeDisplayName(keyCode: Int): String = when (keyCode) {
    KeyEvent.KEYCODE_UNKNOWN, 0 -> "UNBOUND"
    KeyEvent.KEYCODE_BUTTON_A -> "A"
    KeyEvent.KEYCODE_BUTTON_B -> "B"
    KeyEvent.KEYCODE_BUTTON_X -> "X"
    KeyEvent.KEYCODE_BUTTON_Y -> "Y"
    KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
    KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
    KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
    KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
    KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
    KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
    KeyEvent.KEYCODE_BUTTON_START -> "START"
    KeyEvent.KEYCODE_BUTTON_SELECT -> "SELECT"
    KeyEvent.KEYCODE_BUTTON_MODE -> "HOME / MODE"
    KeyEvent.KEYCODE_BUTTON_C -> "C"
    KeyEvent.KEYCODE_BUTTON_Z -> "Z"
    KeyEvent.KEYCODE_BUTTON_1 -> "BUTTON 1"
    KeyEvent.KEYCODE_BUTTON_2 -> "BUTTON 2"
    KeyEvent.KEYCODE_BUTTON_3 -> "BUTTON 3"
    KeyEvent.KEYCODE_BUTTON_4 -> "BUTTON 4"
    KeyEvent.KEYCODE_DPAD_UP -> "D-PAD UP"
    KeyEvent.KEYCODE_DPAD_DOWN -> "D-PAD DOWN"
    KeyEvent.KEYCODE_DPAD_LEFT -> "D-PAD LEFT"
    KeyEvent.KEYCODE_DPAD_RIGHT -> "D-PAD RIGHT"
    KeyEvent.KEYCODE_BACK -> "BACK"
    else -> KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ')
}

data class HotkeyDescriptor(
    val action: HotkeyAction,
    val title: String,
    val description: String
)

val HOTKEY_DESCRIPTORS = listOf(
    HotkeyDescriptor(HotkeyAction.QUICK_MENU, "In-Game Menu", "Open or close the in-game pause popup (also Back)"),
    HotkeyDescriptor(HotkeyAction.SWAP_SCREENS, "Swap Screens", "Flip the top and bottom screens instantly"),
    HotkeyDescriptor(HotkeyAction.CYCLE_LAYOUT, "Cycle Screen Layout", "Step through single-screen layout presets"),
    HotkeyDescriptor(HotkeyAction.FAST_FORWARD, "Fast Forward", "Speed up gameplay while held or toggled"),
    HotkeyDescriptor(HotkeyAction.MIC_BLOW, "Blow Microphone", "Hold to blow into the DS microphone"),
    HotkeyDescriptor(HotkeyAction.QUICK_SAVE, "Quick Save State", "Save immediately to the Quick Save slot"),
    HotkeyDescriptor(HotkeyAction.QUICK_LOAD, "Quick Load State", "Restore immediately from the Quick Save slot"),
    HotkeyDescriptor(HotkeyAction.REWIND, "Rewind Gameplay", "Step back ~1.5 seconds using the rewind buffer"),
    HotkeyDescriptor(HotkeyAction.CLOSE_LID, "Close / Open Lid", "Toggle DS clamshell sleep mode"),
    HotkeyDescriptor(HotkeyAction.SCREENSHOT, "Take Screenshot", "Capture both DS screens to Pictures/Flip Native"),
    HotkeyDescriptor(HotkeyAction.TOGGLE_TOUCH, "Toggle Touch Controls", "Show or hide on-screen buttons on the fly")
)
