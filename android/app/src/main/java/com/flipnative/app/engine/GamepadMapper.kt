package com.flipnative.app.engine

import android.view.KeyEvent
import com.flipnative.app.model.AppSettings

/**
 * Nintendo DS hardware keypad bit positions (active-low in melonDS: 0 = pressed, 1 = released).
 * Bit 0=A, 1=B, 2=Select, 3=Start, 4=Right, 5=Left, 6=Up, 7=Down, 8=R, 9=L, 10=X, 11=Y
 */
enum class DsButton(val bit: Int, val label: String) {
    A(0, "A"),
    B(1, "B"),
    SELECT(2, "SEL"),
    START(3, "START"),
    RIGHT(4, "→"),
    LEFT(5, "←"),
    UP(6, "↑"),
    DOWN(7, "↓"),
    R(8, "R"),
    L(9, "L"),
    X(10, "X"),
    Y(11, "Y")
}

enum class HotkeyAction {
    SWAP_SCREENS,
    CYCLE_LAYOUT,
    FAST_FORWARD,
    QUICK_MENU,
    MIC_BLOW
}

class GamepadMapper {
    // Active-high pressed bitset internally; converted to active-low 12-bit mask for melonDS
    private var touchPressedBits = 0
    private var gamepadPressedBits = 0
    private var profileOverrides: Map<Int, DsButton> = emptyMap()

    /** Per-game controller remap loaded from GameProfile.buttonOverrides JSON. */
    fun setProfileOverrides(json: String) {
        if (json.isBlank()) { profileOverrides = emptyMap(); return }
        profileOverrides = runCatching {
            val obj = org.json.JSONObject(json)
            val map = mutableMapOf<Int, DsButton>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val buttonName = keys.next()
                val dsButton = runCatching { DsButton.valueOf(buttonName) }.getOrNull() ?: continue
                map[obj.optInt(buttonName, -1)] = dsButton
            }
            map
        }.getOrDefault(emptyMap())
    }

    companion object {
        fun defaultKeyForButton(button: DsButton): Int = when (button) {
            DsButton.A -> KeyEvent.KEYCODE_BUTTON_B
            DsButton.B -> KeyEvent.KEYCODE_BUTTON_A
            DsButton.X -> KeyEvent.KEYCODE_BUTTON_Y
            DsButton.Y -> KeyEvent.KEYCODE_BUTTON_X
            DsButton.L -> KeyEvent.KEYCODE_BUTTON_L1
            DsButton.R -> KeyEvent.KEYCODE_BUTTON_R1
            DsButton.START -> KeyEvent.KEYCODE_BUTTON_START
            DsButton.SELECT -> KeyEvent.KEYCODE_BUTTON_SELECT
            DsButton.UP -> KeyEvent.KEYCODE_DPAD_UP
            DsButton.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            DsButton.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            DsButton.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        }

        fun keyForButton(button: DsButton, overridesJson: String): Int {
            if (overridesJson.isNotBlank()) {
                runCatching {
                    val obj = org.json.JSONObject(overridesJson)
                    if (obj.has(button.name)) return obj.optInt(button.name)
                }
            }
            return defaultKeyForButton(button)
        }

        fun buttonForOverrideKey(keyCode: Int, overridesJson: String): DsButton? {
            if (overridesJson.isBlank()) return null
            return runCatching {
                val obj = org.json.JSONObject(overridesJson)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val name = keys.next()
                    if (obj.optInt(name, -1) == keyCode) return DsButton.valueOf(name)
                }
                null
            }.getOrNull()
        }

        fun withOverride(overridesJson: String, button: DsButton, keyCode: Int): String {
            val obj = runCatching { org.json.JSONObject(overridesJson.ifBlank { "{}" }) }.getOrElse { org.json.JSONObject() }
            // Remove any previous button bound to this key
            val keys = obj.keys().asSequence().toList()
            for (name in keys) if (obj.optInt(name, -1) == keyCode) obj.remove(name)
            obj.put(button.name, keyCode)
            return obj.toString()
        }
    }

    fun setTouchButton(button: DsButton, pressed: Boolean) {
        touchPressedBits = if (pressed) {
            touchPressedBits or (1 shl button.bit)
        } else {
            touchPressedBits and (1 shl button.bit).inv()
        }
        pushMask()
    }

    fun setGamepadAxisDpad(x: Float, y: Float) {
        val threshold = 0.45f
        setGamepadBit(DsButton.LEFT, x < -threshold)
        setGamepadBit(DsButton.RIGHT, x > threshold)
        setGamepadBit(DsButton.UP, y < -threshold)
        setGamepadBit(DsButton.DOWN, y > threshold)
        pushMask()
    }

    fun handleKeyEvent(
        keyCode: Int,
        isDown: Boolean,
        settings: AppSettings,
        onHotkey: (HotkeyAction, Boolean) -> Unit
    ): Boolean {
        // Check hotkeys first
        when (keyCode) {
            settings.hotkeySwapScreens -> {
                onHotkey(HotkeyAction.SWAP_SCREENS, isDown)
                return true
            }
            settings.hotkeyCycleLayout -> {
                onHotkey(HotkeyAction.CYCLE_LAYOUT, isDown)
                return true
            }
            settings.hotkeyFastForward -> {
                onHotkey(HotkeyAction.FAST_FORWARD, isDown)
                return true
            }
            settings.hotkeyQuickMenu -> {
                onHotkey(HotkeyAction.QUICK_MENU, isDown)
                return true
            }
            settings.hotkeyMicBlow -> {
                onHotkey(HotkeyAction.MIC_BLOW, isDown)
                return true
            }
        }

        // Per-game overrides take priority over the default mapping
        profileOverrides[keyCode]?.let { mapped ->
            setGamepadBit(mapped, isDown)
            pushMask()
            return true
        }

        // Standard Nintendo/Android handheld button mapping (melonDS style)
        val mapped = when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_Z -> DsButton.B
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_X -> DsButton.A
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_A -> DsButton.Y
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_S -> DsButton.X
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_Q -> DsButton.L
            KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_W -> DsButton.R
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_ENTER -> DsButton.START
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_SPACE -> DsButton.SELECT
            KeyEvent.KEYCODE_DPAD_UP -> DsButton.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> DsButton.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> DsButton.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> DsButton.RIGHT
            else -> null
        } ?: return false

        setGamepadBit(mapped, isDown)
        pushMask()
        return true
    }

    fun clearAll() {
        touchPressedBits = 0
        gamepadPressedBits = 0
        pushMask()
    }

    private fun setGamepadBit(button: DsButton, pressed: Boolean) {
        gamepadPressedBits = if (pressed) {
            gamepadPressedBits or (1 shl button.bit)
        } else {
            gamepadPressedBits and (1 shl button.bit).inv()
        }
    }

    private fun pushMask() {
        val combinedPressed = touchPressedBits or gamepadPressedBits
        // melonDS SetKeyMask expects active-low bits (0 = pressed, 1 = not pressed)
        val activeLowMask = (0xFFF xor (combinedPressed and 0xFFF))
        FlipNativeBridge.nativeSetKeyMask(activeLowMask)
    }
}
