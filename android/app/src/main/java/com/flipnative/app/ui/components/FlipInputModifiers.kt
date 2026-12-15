package com.flipnative.app.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

private fun isConfirmKey(nativeKeyCode: Int): Boolean =
    nativeKeyCode == KeyEvent.KEYCODE_BUTTON_A ||
        nativeKeyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
        nativeKeyCode == KeyEvent.KEYCODE_ENTER

/**
 * Adds controller confirm handling (A / D-pad Center / Enter) to a Material button or any
 * already-focusable control whose built-in click handling may not recognize gamepad A.
 */
fun Modifier.flipControllerConfirm(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val cb by rememberUpdatedState(onClick)
    this.onPreviewKeyEvent { ev ->
        if (enabled && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0 &&
            isConfirmKey(ev.nativeKeyEvent.keyCode)
        ) {
            cb()
            true
        } else {
            false
        }
    }
}

/**
 * Focusable + clickable modifier with explicit controller A / D-pad Center / Enter support.
 * Use in place of plain `.focusable().clickable()` for custom controls in menu screens.
 */
fun Modifier.flipControllerClick(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onClick: () -> Unit
): Modifier = composed {
    val cb by rememberUpdatedState(onClick)
    this.onPreviewKeyEvent { ev ->
        if (enabled && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0 &&
            isConfirmKey(ev.nativeKeyEvent.keyCode)
        ) {
            cb()
            true
        } else {
            false
        }
    }
        .focusable(enabled)
        .clickable(enabled = enabled, onClickLabel = onClickLabel) { cb() }
}
