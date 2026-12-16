package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    scale: Float = 1f,
    leftHanded: Boolean = false,
    micEnabled: Boolean = false,
    onMicBlow: (Boolean) -> Unit = {},
    onButtonChange: (DsButton, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!showControls) return
    val k = scale.coerceIn(0.8f, 1.4f)
    val cluster = 152.dp * k
    val keySize = 48.dp * k
    val abxySize = 48.dp * k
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
            MinimalShoulder("L", DsButton.L, wrappedChange, k)
            MinimalShoulder("R", DsButton.R, wrappedChange, k)
        }

        // D-Pad cluster (bottom-left, or bottom-right when left-handed)
        Box(
            modifier = Modifier
                .align(if (leftHanded) Alignment.BottomEnd else Alignment.BottomStart)
                .padding(
                    start = if (leftHanded) 0.dp else 22.dp * k,
                    end = if (leftHanded) 22.dp * k else 0.dp,
                    bottom = 34.dp * k
                )
                .size(cluster)
        ) {
            MinimalKey("▲", DsButton.UP, wrappedChange, keySize, Modifier.align(Alignment.TopCenter), fontSize = (14f * k).sp)
            MinimalKey("▼", DsButton.DOWN, wrappedChange, keySize, Modifier.align(Alignment.BottomCenter), fontSize = (14f * k).sp)
            MinimalKey("◀", DsButton.LEFT, wrappedChange, keySize, Modifier.align(Alignment.CenterStart), fontSize = (14f * k).sp)
            MinimalKey("▶", DsButton.RIGHT, wrappedChange, keySize, Modifier.align(Alignment.CenterEnd), fontSize = (14f * k).sp)
        }

        // ABXY cluster (bottom-right, or bottom-left when left-handed)
        Box(
            modifier = Modifier
                .align(if (leftHanded) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(
                    start = if (leftHanded) 22.dp * k else 0.dp,
                    end = if (leftHanded) 0.dp else 22.dp * k,
                    bottom = 34.dp * k
                )
                .size(cluster)
        ) {
            MinimalKey("X", DsButton.X, wrappedChange, abxySize, Modifier.align(Alignment.TopCenter), FlipPrimary, fontSize = (14f * k).sp)
            MinimalKey("B", DsButton.B, wrappedChange, abxySize, Modifier.align(Alignment.BottomCenter), FlipSecondary, fontSize = (14f * k).sp)
            MinimalKey("Y", DsButton.Y, wrappedChange, abxySize, Modifier.align(Alignment.CenterStart), FlipSecondary, fontSize = (14f * k).sp)
            MinimalKey("A", DsButton.A, wrappedChange, abxySize, Modifier.align(Alignment.CenterEnd), FlipPrimary, fontSize = (14f * k).sp)
        }

        // Optional hold-to-blow microphone pill for touch-only players
        if (micEnabled) {
            var micPressed by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 54.dp * k)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (micPressed) FlipPrimary.copy(alpha = 0.85f) else Color(0x770A0E17))
                    .border(1.dp, FlipPrimary.copy(alpha = if (micPressed) 1f else 0.55f), RoundedCornerShape(12.dp))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                micPressed = true
                                onMicBlow(true)
                                tryAwaitRelease()
                                micPressed = false
                                onMicBlow(false)
                            }
                        )
                    }
                    .padding(horizontal = 13.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "MIC • HOLD TO BLOW",
                    color = if (micPressed) Color(0xFF07131F) else Color.White.copy(alpha = 0.92f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
            }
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
    accent: Color = Color.White,
    fontSize: androidx.compose.ui.unit.TextUnit = 14.sp
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (pressed) accent.copy(alpha = 0.30f) else Color(0x550A0E17))
            .border(1.dp, accent.copy(alpha = if (pressed) 1f else 0.45f), CircleShape)
            .pointerInput(button) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onButtonChange(button, true)
                        try { tryAwaitRelease() } finally {
                            pressed = false
                            onButtonChange(button, false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (pressed) Color.White else Color.White.copy(alpha = 0.9f), fontWeight = FontWeight.SemiBold, fontSize = fontSize)
    }
}

@Composable
private fun MinimalShoulder(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit,
    k: Float = 1f
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(66.dp * k)
            .height(30.dp * k)
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) Color(0xFF1B2233) else Color(0x550A0E17))
            .border(1.dp, Color.White.copy(alpha = if (pressed) 0.85f else 0.35f), RoundedCornerShape(12.dp))
            .pointerInput(button) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onButtonChange(button, true)
                        try { tryAwaitRelease() } finally {
                            pressed = false
                            onButtonChange(button, false)
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White.copy(alpha = if (pressed) 1f else 0.9f), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun MinimalPill(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) Color(0xFF1B2233) else Color(0x550A0E17))
            .border(1.dp, Color.White.copy(alpha = if (pressed) 0.8f else 0.3f), RoundedCornerShape(10.dp))
            .pointerInput(button) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onButtonChange(button, true)
                        try { tryAwaitRelease() } finally {
                            pressed = false
                            onButtonChange(button, false)
                        }
                    }
                )
            }
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White.copy(alpha = if (pressed) 1f else 0.85f), fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}
