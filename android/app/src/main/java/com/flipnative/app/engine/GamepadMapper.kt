package com.flipnative.app.engine

import android.view.KeyEvent
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.RightStickMode

enum class DsButton(val bit: Int, val label: String) {
    A(0, "A"),
    B(1, "B"),
    SELECT(2, "SELECT"),
    START(3, "START"),
    RIGHT(4, "D-Pad Right"),
    LEFT(5, "D-Pad Left"),
    UP(6, "D-Pad Up"),
    DOWN(7, "D-Pad Down"),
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
    MIC_BLOW,
    QUICK_SAVE,
    QUICK_LOAD,
    REWIND,
    CLOSE_LID,
    SCREENSHOT,
    TOGGLE_TOUCH
}

class GamepadMapper {
    private var touchPressedBits = 0
    private var gamepadPressedBits = 0
    private var analogPressedBits = 0
    private var globalOverrides: Map<Int, DsButton> = emptyMap()
    private var profileOverrides: Map<Int, DsButton> = emptyMap()

    fun setGlobalOverrides(json: String) {
        globalOverrides = parseOverrideMap(json)
    }

    fun setProfileOverrides(json: String) {
        profileOverrides = parseOverrideMap(json)
    }

    private fun parseOverrideMap(json: String): Map<Int, DsButton> {
        if (json.isBlank()) return emptyMap()
        return runCatching {
            val obj = org.json.JSONObject(json)
            val map = mutableMapOf<Int, DsButton>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val buttonName = keys.next()
                val dsButton = runCatching { DsButton.valueOf(buttonName) }.getOrNull() ?: continue
                val code = obj.optInt(buttonName, -1)
                if (code > 0) map[code] = dsButton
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

        fun keyForButton(button: DsButton, overridesJson: String, globalJson: String = ""): Int {
            if (overridesJson.isNotBlank()) {
                runCatching {
                    val obj = org.json.JSONObject(overridesJson)
                    if (obj.has(button.name)) return obj.optInt(button.name)
                }
            }
            if (globalJson.isNotBlank()) {
                runCatching {
                    val obj = org.json.JSONObject(globalJson)
                    if (obj.has(button.name)) return obj.optInt(button.name)
                }
            }
            return defaultKeyForButton(button)
        }

        fun withOverride(overridesJson: String, button: DsButton, keyCode: Int): String {
            val obj = runCatching { org.json.JSONObject(overridesJson.ifBlank { "{}" }) }.getOrElse { org.json.JSONObject() }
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

    fun setGamepadAxisDpad(x: Float, y: Float, deadzone: Float = 0.35f) {
        val threshold = deadzone.coerceIn(0.10f, 0.70f)
        setGamepadBit(DsButton.LEFT, x < -threshold)
        setGamepadBit(DsButton.RIGHT, x > threshold)
        setGamepadBit(DsButton.UP, y < -threshold)
        setGamepadBit(DsButton.DOWN, y > threshold)
        pushMask()
    }

    fun setAnalogTriggers(lTrigger: Float, rTrigger: Float, enabled: Boolean) {
        // Analog trigger state lives in its own bit layer so it can never clobber
        // digital L/R presses, and disabling the option releases any held L/R bits.
        var bits = 0
        if (enabled) {
            if (lTrigger > 0.45f) bits = bits or (1 shl DsButton.L.bit)
            if (rTrigger > 0.45f) bits = bits or (1 shl DsButton.R.bit)
        }
        if (bits != analogPressedBits) {
            analogPressedBits = bits
            pushMask()
        }
    }

    fun handleKeyEvent(
        keyCode: Int,
        isDown: Boolean,
        settings: AppSettings,
        onHotkey: (HotkeyAction, Boolean) -> Unit
    ): Boolean {
        // KEYCODE_UNKNOWN (0) is the "unbound" sentinel: it must never match a hotkey
        // or a DS button mapping.
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN || keyCode < 0) return false

        // Hotkeys: only bound actions participate. Unbound (KEYCODE_UNKNOWN) entries
        // can never equal a real key code, so R2/L2 fall through untouched.
        val hotkey = when {
            keyCode == settings.hotkeySwapScreens -> HotkeyAction.SWAP_SCREENS
            keyCode == settings.hotkeyCycleLayout -> HotkeyAction.CYCLE_LAYOUT
            keyCode == settings.hotkeyFastForward -> HotkeyAction.FAST_FORWARD
            keyCode == settings.hotkeyQuickMenu -> HotkeyAction.QUICK_MENU
            keyCode == settings.hotkeyMicBlow -> HotkeyAction.MIC_BLOW
            keyCode == settings.hotkeyQuickSave -> HotkeyAction.QUICK_SAVE
            keyCode == settings.hotkeyQuickLoad -> HotkeyAction.QUICK_LOAD
            keyCode == settings.hotkeyRewind -> HotkeyAction.REWIND
            keyCode == settings.hotkeyCloseLid -> HotkeyAction.CLOSE_LID
            keyCode == settings.hotkeyScreenshot -> HotkeyAction.SCREENSHOT
            keyCode == settings.hotkeyToggleTouch -> HotkeyAction.TOGGLE_TOUCH
            else -> null
        }
        if (hotkey != null) {
            onHotkey(hotkey, isDown)
            return true
        }

        // Per-game override -> Global override -> Standard handheld layout
        (profileOverrides[keyCode] ?: globalOverrides[keyCode])?.let { mapped ->
            setGamepadBit(mapped, isDown)
            pushMask()
            return true
        }

        if (settings.analogTriggersAsLR) {
            if (keyCode == KeyEvent.KEYCODE_BUTTON_L2) { setGamepadBit(DsButton.L, isDown); pushMask(); return true }
            if (keyCode == KeyEvent.KEYCODE_BUTTON_R2) { setGamepadBit(DsButton.R, isDown); pushMask(); return true }
        }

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
        analogPressedBits = 0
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
        val combinedPressed = touchPressedBits or gamepadPressedBits or analogPressedBits
        val activeLowMask = (0xFFF xor (combinedPressed and 0xFFF))
        FlipNativeBridge.nativeSetKeyMask(activeLowMask)
    }
}
