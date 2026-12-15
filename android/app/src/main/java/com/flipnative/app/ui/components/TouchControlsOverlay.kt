package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.engine.DsButton
import com.flipnative.app.ui.theme.FlipPrimary
import com.flipnative.app.ui.theme.FlipSecondary

/**
 * Minimal, clean translucent touch controls (no top bar clutter — the Floating Quick Menu
 * opens cleanly when pressing the Back button or Mode hotkey).
 */
@Composable
fun TouchControlsOverlay(
    showControls: Boolean,
    opacity: Float,
    hapticsEnabled: Boolean = true,
    onButtonChange: (DsButton, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!showControls) return
    val haptic = LocalHapticFeedback.current
    val wrappedChange: (DsButton, Boolean) -> Unit = { btn, down ->
        if (down && hapticsEnabled) {
            runCatching { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        }
        onButtonChange(btn, down)
    }

    Box(modifier = modifier.fillMaxSize().alpha(opacity)) {
        // L & R Minimal Shoulder Triggers
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MinimalShoulder("L", DsButton.L, wrappedChange)
            MinimalShoulder("R", DsButton.R, wrappedChange)
        }

        // Bottom Left Minimal D-Pad
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 22.dp, bottom = 34.dp)
                .size(138.dp)
        ) {
            MinimalKey("▲", DsButton.UP, wrappedChange, 44.dp, Modifier.align(Alignment.TopCenter))
            MinimalKey("▼", DsButton.DOWN, wrappedChange, 44.dp, Modifier.align(Alignment.BottomCenter))
            MinimalKey("◀", DsButton.LEFT, wrappedChange, 44.dp, Modifier.align(Alignment.CenterStart))
            MinimalKey("▶", DsButton.RIGHT, wrappedChange, 44.dp, Modifier.align(Alignment.CenterEnd))
        }

        // Bottom Right Minimal ABXY Diamond
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 22.dp, bottom = 34.dp)
                .size(138.dp)
        ) {
            MinimalKey("X", DsButton.X, wrappedChange, 46.dp, Modifier.align(Alignment.TopCenter), FlipPrimary)
            MinimalKey("B", DsButton.B, wrappedChange, 46.dp, Modifier.align(Alignment.BottomCenter), FlipSecondary)
            MinimalKey("Y", DsButton.Y, wrappedChange, 46.dp, Modifier.align(Alignment.CenterStart), FlipSecondary)
            MinimalKey("A", DsButton.A, wrappedChange, 46.dp, Modifier.align(Alignment.CenterEnd), FlipPrimary)
        }

        // Bottom Center Minimal SELECT & START
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            MinimalPill("SELECT", DsButton.SELECT, wrappedChange)
            MinimalPill("START", DsButton.START, wrappedChange)
        }
    }
}

@Composable
private fun MinimalKey(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit,
    size: Dp,
    modifier: Modifier = Modifier,
    accent: Color = Color.White
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0x550A0E17))
            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
            .pointerInput(button) {
                detectTapGestures(
                    onPress = {
                        onButtonChange(button, true)
                        tryAwaitRelease()
                        onButtonChange(button, false)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White.copy(alpha = 0.9f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun MinimalShoulder(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .width(66.dp)
            .height(30.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x550A0E17))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .pointerInput(button) {
                detectTapGestures(
                    onPress = {
                        onButtonChange(button, true)
                        tryAwaitRelease()
                        onButtonChange(button, false)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White.copy(alpha = 0.9f), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun MinimalPill(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x550A0E17))
            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
            .pointerInput(button) {
                detectTapGestures(
                    onPress = {
                        onButtonChange(button, true)
                        tryAwaitRelease()
                        onButtonChange(button, false)
                    }
                )
            }
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}
