package com.flipnative.app.model

import android.view.KeyEvent
import com.flipnative.app.engine.HotkeyAction

/** Read the current controller key code bound to a hotkey action. */
fun AppSettings.hotkeyFor(action: HotkeyAction): Int = when (action) {
    HotkeyAction.SWAP_SCREENS -> hotkeySwapScreens
    HotkeyAction.CYCLE_LAYOUT -> hotkeyCycleLayout
    HotkeyAction.FAST_FORWARD -> hotkeyFastForward
    HotkeyAction.QUICK_MENU -> hotkeyQuickMenu
    HotkeyAction.MIC_BLOW -> hotkeyMicBlow
}

/** Return a copy of settings with a single hotkey action rebound. */
fun AppSettings.withHotkey(action: HotkeyAction, keyCode: Int): AppSettings = when (action) {
    HotkeyAction.SWAP_SCREENS -> copy(hotkeySwapScreens = keyCode)
    HotkeyAction.CYCLE_LAYOUT -> copy(hotkeyCycleLayout = keyCode)
    HotkeyAction.FAST_FORWARD -> copy(hotkeyFastForward = keyCode)
    HotkeyAction.QUICK_MENU -> copy(hotkeyQuickMenu = keyCode)
    HotkeyAction.MIC_BLOW -> copy(hotkeyMicBlow = keyCode)
}

/** Restore the stock Flip Native hotkey bindings (R2, L2, R3, HOME/MODE, L3). */
fun AppSettings.withDefaultHotkeys(): AppSettings {
    val defaults = AppSettings()
    return copy(
        hotkeySwapScreens = defaults.hotkeySwapScreens,
        hotkeyCycleLayout = defaults.hotkeyCycleLayout,
        hotkeyFastForward = defaults.hotkeyFastForward,
        hotkeyQuickMenu = defaults.hotkeyQuickMenu,
        hotkeyMicBlow = defaults.hotkeyMicBlow
    )
}

/** Human-friendly controller button name for a key code. */
fun keyCodeDisplayName(keyCode: Int): String = when (keyCode) {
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

/** Action metadata shown by the mapping UI. */
data class HotkeyDescriptor(
    val action: HotkeyAction,
    val title: String,
    val description: String
)

val HOTKEY_DESCRIPTORS = listOf(
    HotkeyDescriptor(HotkeyAction.SWAP_SCREENS, "Swap Screens", "Flip the top and bottom screens instantly"),
    HotkeyDescriptor(HotkeyAction.CYCLE_LAYOUT, "Cycle Screen Layout", "Step through single-screen layouts"),
    HotkeyDescriptor(HotkeyAction.FAST_FORWARD, "Fast Forward", "Toggle 3× fast forward while held or pressed"),
    HotkeyDescriptor(HotkeyAction.MIC_BLOW, "Blow Microphone", "Hold to blow into the DS microphone"),
    HotkeyDescriptor(HotkeyAction.QUICK_MENU, "Quick Menu", "Open the in-game quick menu (also Back)")
)
