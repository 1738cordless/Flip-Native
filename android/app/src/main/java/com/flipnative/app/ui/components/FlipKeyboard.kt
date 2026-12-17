package com.flipnative.app.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.ui.theme.FlipColors
import kotlin.math.roundToInt

private val LETTER_ROWS = listOf(
    listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
    listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
    listOf("z", "x", "c", "v", "b", "n", "m")
)

private val SYMBOL_ROWS = listOf(
    listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
    listOf("-", "/", "'", ";", "(", ")", "$", "&", "@", "\""),
    listOf("#", "%", "+", "=", "_", "*", "?", "!")
)

private data class FlipKey(
    val id: String,
    val label: String? = null,
    val icon: ImageVector? = null,
    val weight: Float = 1f,
    val accent: Boolean = false,
    val small: Boolean = false,
    val onPress: () -> Unit = {}
)

/**
 * Flip Native's clean, self-contained on-screen keyboard. Rendered in Compose so it never
 * depends on the system IME, works in immersive fullscreen, keeps the app's focus/swirl
 * language, and is fully navigable with a controller: D-pad moves the highlighted key,
 * A / D-pad Center / Enter types it, X deletes, Y confirms (Search / Save), and Back closes.
 */
@Composable
fun FlipKeyboard(
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    doneLabel: String = "DONE",
    startSymbols: Boolean = false
) {
    val c = FlipColors.current
    var symbols by remember(startSymbols) { mutableStateOf(startSymbols) }
    var shift by remember { mutableStateOf(false) }
    var selRow by remember { mutableIntStateOf(0) }
    var selIndex by remember { mutableIntStateOf(0) }
    val rootFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { rootFocus.requestFocus() }
    }

    fun letterKey(ch: String): FlipKey {
        val out = if (shift) ch.uppercase() else ch
        return FlipKey(id = ch, label = out) {
            onKey(out)
            if (shift) shift = false
        }
    }

    val rows: List<List<FlipKey>> = if (!symbols) {
        listOf(
            LETTER_ROWS[0].map { letterKey(it) },
            LETTER_ROWS[1].map { letterKey(it) },
            buildList {
                add(
                    FlipKey(id = "shift", label = "⇧", weight = 1.45f, accent = shift) {
                        shift = !shift
                    }
                )
                LETTER_ROWS[2].forEach { add(letterKey(it)) }
                add(
                    FlipKey(
                        id = "backspace",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        weight = 1.45f,
                        onPress = onBackspace
                    )
                )
            },
            listOf(
                FlipKey(id = "symbols", label = "?123", weight = 1.35f, small = true) {
                    symbols = true
                    shift = false
                },
                FlipKey(id = "comma", label = ",") { onKey(",") },
                FlipKey(id = "space", label = "space", weight = 4.2f, small = true) { onKey(" ") },
                FlipKey(id = "period", label = ".") { onKey(".") },
                FlipKey(id = "done", label = doneLabel, weight = 1.6f, accent = true, small = true, onPress = onDone)
            )
        )
    } else {
        listOf(
            SYMBOL_ROWS[0].map { ch -> FlipKey(id = ch, label = ch) { onKey(ch) } },
            SYMBOL_ROWS[1].map { ch -> FlipKey(id = ch, label = ch) { onKey(ch) } },
            buildList {
                add(
                    FlipKey(id = "letters", label = "ABC", weight = 1.45f, small = true) {
                        symbols = false
                        shift = false
                    }
                )
                SYMBOL_ROWS[2].forEach { ch -> add(FlipKey(id = ch, label = ch) { onKey(ch) }) }
                add(
                    FlipKey(
                        id = "backspace",
                        icon = Icons.AutoMirrored.Filled.Backspace,
                        weight = 1.45f,
                        onPress = onBackspace
                    )
                )
            },
            listOf(
                FlipKey(id = "abc", label = "ABC", weight = 1.35f, small = true) {
                    symbols = false
                    shift = false
                },
                FlipKey(id = "comma", label = ",") { onKey(",") },
                FlipKey(id = "space", label = "space", weight = 4.2f, small = true) { onKey(" ") },
                FlipKey(id = "period", label = ".") { onKey(".") },
                FlipKey(id = "done", label = doneLabel, weight = 1.6f, accent = true, small = true, onPress = onDone)
            )
        )
    }

    val safeRow = selRow.coerceIn(0, rows.lastIndex)
    val safeRowKeys = rows[safeRow]
    val safeIndex = selIndex.coerceIn(0, safeRowKeys.lastIndex)

    fun moveVertical(delta: Int) {
        val nextRow = (safeRow + delta).coerceIn(0, rows.lastIndex)
        if (nextRow == safeRow) return
        val newLen = rows[nextRow].size
        // Keep the same visual column (clamped) so movement is predictable, never jumpy
        selRow = nextRow
        selIndex = safeIndex.coerceIn(0, newLen - 1)
    }

    fun moveHorizontal(delta: Int) {
        selIndex = (safeIndex + delta + safeRowKeys.size) % safeRowKeys.size
    }

    fun activateCurrent() {
        safeRowKeys.getOrNull(safeIndex)?.onPress?.invoke()
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { ev ->
                val nativeCode = ev.nativeKeyEvent.keyCode
                if (ev.type == KeyEventType.KeyDown) {
                    when {
                        ev.key == Key.DirectionLeft || nativeCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                            moveHorizontal(-1); true
                        }
                        ev.key == Key.DirectionRight || nativeCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            moveHorizontal(1); true
                        }
                        ev.key == Key.DirectionUp || nativeCode == KeyEvent.KEYCODE_DPAD_UP -> {
                            moveVertical(-1); true
                        }
                        ev.key == Key.DirectionDown || nativeCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                            moveVertical(1); true
                        }
                        ev.nativeKeyEvent.repeatCount == 0 && (
                            ev.key == Key.Enter ||
                                ev.key == Key.NumPadEnter ||
                                ev.key == Key.DirectionCenter ||
                                nativeCode == KeyEvent.KEYCODE_BUTTON_A ||
                                nativeCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                                nativeCode == KeyEvent.KEYCODE_ENTER
                            ) -> {
                            activateCurrent(); true
                        }
                        ev.nativeKeyEvent.repeatCount == 0 && (
                            nativeCode == KeyEvent.KEYCODE_BUTTON_X
                            ) -> {
                            onBackspace(); true
                        }
                        ev.nativeKeyEvent.repeatCount == 0 && (
                            nativeCode == KeyEvent.KEYCODE_BUTTON_Y
                            ) -> {
                            onDone(); true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .focusable()
            .padding(horizontal = 6.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        rows.forEachIndexed { rowIdx, rowKeys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // Letter row 2 is slightly indented like a real keyboard
                if (!symbols && rowIdx == 1) Spacer(Modifier.weight(0.4f))
                rowKeys.forEachIndexed { keyIdx, key ->
                    val selected = rowIdx == safeRow && keyIdx == safeIndex
                    KeyboardKeyBox(
                        key = key,
                        selected = selected,
                        height = 43.dp,
                        modifier = Modifier.weight(key.weight)
                    ) {
                        selRow = rowIdx
                        selIndex = keyIdx
                        key.onPress()
                    }
                }
                if (!symbols && rowIdx == 1) Spacer(Modifier.weight(0.4f))
            }
        }
    }
}

@Composable
private fun KeyboardKeyBox(
    key: FlipKey,
    selected: Boolean,
    height: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    val shape = RoundedCornerShape(9.dp)
    val bg = when {
        selected -> c.primary
        key.accent -> c.primary.copy(alpha = 0.72f)
        else -> c.surfaceElevated
    }
    val fg = when {
        selected || key.accent -> c.onPrimary
        else -> c.text
    }
    Box(
        modifier = modifier
            .height(height)
            .flipFocusOutline(
                focused = selected,
                cornerRadius = 9.dp,
                unfocusedColor = if (key.accent) c.primary else c.border
            )
            .clip(shape)
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) c.onPrimary.copy(alpha = 0.9f) else if (key.accent) c.primary.copy(alpha = 0.6f) else c.border.copy(alpha = 0.6f), shape)
            .pointerInput(key.id, key.label) {
                detectTapGestures(onTap = { onClick() })
            },
        contentAlignment = Alignment.Center
    ) {
        if (key.icon != null) {
            Icon(key.icon, contentDescription = "Backspace", tint = fg, modifier = Modifier.size(18.dp))
        } else {
            Text(
                text = key.label ?: "",
                color = fg,
                fontSize = if (key.small) 11.5.sp else 14.sp,
                fontWeight = if (key.accent) FontWeight.Black else FontWeight.SemiBold,
                maxLines = 1,
                letterSpacing = if (key.accent) 0.5.sp else 0.sp
            )
        }
    }
}
