package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.ui.theme.FlipColors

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

/**
 * Flip Native's clean, self-contained on-screen keyboard. Rendered in Compose so it never
 * depends on the system IME, works in immersive fullscreen, and keeps the app's focus/swirl
 * language. Callers supply the surrounding panel (search box, results preview, input field).
 */
@Composable
fun FlipKeyboard(
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    doneLabel: String = "DONE"
) {
    var symbols by remember { mutableStateOf(false) }
    var shift by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val rows = if (symbols) SYMBOL_ROWS else LETTER_ROWS
        val keyHeight = 40.dp

        // Row 1
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            rows[0].forEach { ch ->
                val label = if (!symbols && shift) ch.uppercase() else ch
                KeyboardKey(
                    label = label,
                    height = keyHeight,
                    modifier = Modifier.weight(1f)
                ) {
                    onKey(label)
                    if (!symbols && shift) shift = false
                }
            }
        }

        // Row 2
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (!symbols) Spacer(Modifier.weight(0.5f))
            rows[1].forEach { ch ->
                val label = if (!symbols && shift) ch.uppercase() else ch
                KeyboardKey(
                    label = label,
                    height = keyHeight,
                    modifier = Modifier.weight(1f)
                ) {
                    onKey(label)
                    if (!symbols && shift) shift = false
                }
            }
            if (!symbols) Spacer(Modifier.weight(0.5f))
        }

        // Row 3: shift / letters / backspace — or ABC / symbols / backspace
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (!symbols) {
                KeyboardKey(
                    label = "⇧",
                    height = keyHeight,
                    accent = shift,
                    modifier = Modifier.weight(1.45f)
                ) { shift = !shift }
            } else {
                KeyboardKey(
                    label = "ABC",
                    height = keyHeight,
                    fontSize = 11.5f,
                    modifier = Modifier.weight(1.45f)
                ) {
                    symbols = false
                    shift = false
                }
            }
            rows[2].forEach { ch ->
                val label = if (!symbols && shift) ch.uppercase() else ch
                KeyboardKey(
                    label = label,
                    height = keyHeight,
                    modifier = Modifier.weight(1f)
                ) {
                    onKey(label)
                    if (!symbols && shift) shift = false
                }
            }
            KeyboardKey(
                icon = Icons.AutoMirrored.Filled.Backspace,
                height = keyHeight,
                modifier = Modifier.weight(1.45f),
                onClick = onBackspace
            )
        }

        // Row 4: symbols toggle, comma, space, period, done
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            KeyboardKey(
                label = if (symbols) "ABC" else "?123",
                height = keyHeight,
                fontSize = 11.5f,
                modifier = Modifier.weight(1.35f)
            ) {
                symbols = !symbols
                shift = false
            }
            KeyboardKey(
                label = ",",
                height = keyHeight,
                modifier = Modifier.weight(0.85f)
            ) { onKey(",") }
            KeyboardKey(
                label = "space",
                height = keyHeight,
                fontSize = 11.5f,
                modifier = Modifier.weight(4.2f)
            ) { onKey(" ") }
            KeyboardKey(
                label = ".",
                height = keyHeight,
                modifier = Modifier.weight(0.85f)
            ) { onKey(".") }
            KeyboardKey(
                label = doneLabel,
                height = keyHeight,
                fontSize = 11.5f,
                accent = true,
                modifier = Modifier.weight(1.6f),
                onClick = onDone
            )
        }
    }
}

@Composable
private fun KeyboardKey(
    height: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ImageVector? = null,
    fontSize: Float = 14f,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val bg = if (accent) c.primary else c.surfaceElevated
    val fg = if (accent) c.onPrimary else c.text
    val content: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, contentDescription = "Backspace", tint = fg, modifier = Modifier.size(18.dp))
        } else {
            Text(
                text = label ?: "",
                color = fg,
                fontSize = fontSize.sp,
                fontWeight = if (accent) FontWeight.Black else FontWeight.SemiBold,
                maxLines = 1,
                letterSpacing = if (accent && label != null) 0.5.sp else 0.sp
            )
        }
    }
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(bg)
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 8.dp,
                unfocusedColor = if (accent) c.primary else c.border
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClickLabel = "Type ${label ?: ""}") { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
