package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.engine.DsButton
import com.flipnative.app.model.TouchPadStyle
import com.flipnative.app.ui.theme.FlipPrimary
import com.flipnative.app.ui.theme.FlipSecondary

/**
 * Refined translucent on-screen Nintendo DS touch controls supporting Dark Glass,
 * Frosted Light, and Minimal Outline styles, scaling, left-handed mirror, optional
 * Start/Select, Mic Blow pill, and optional quick-menu button.
 */
@Composable
fun TouchControlsOverlay(
    showControls: Boolean,
    opacity: Float,
    hapticsEnabled: Boolean = true,
    scale: Float = 1f,
    style: TouchPadStyle = TouchPadStyle.DARK,
    leftHanded: Boolean = false,
    showStartSelect: Boolean = true,
    showMenuButton: Boolean = false,
    micEnabled: Boolean = false,
    onOpenMenu: () -> Unit = {},
    onMicBlow: (Boolean) -> Unit = {},
    onButtonChange: (DsButton, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!showControls) return
    val k = scale.coerceIn(0.75f, 1.4f)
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

    val idleBg = when (style) {
        TouchPadStyle.DARK -> Color(0x660A0E17)
        TouchPadStyle.LIGHT -> Color(0x55F2F5FA)
        TouchPadStyle.OUTLINE -> Color(0x14000000)
    }
    val textColor = when (style) {
        TouchPadStyle.LIGHT -> Color(0xFF0E121A)
        else -> Color.White.copy(alpha = 0.92f)
    }
    val borderColor = when (style) {
        TouchPadStyle.LIGHT -> Color.White.copy(alpha = 0.72f)
        TouchPadStyle.OUTLINE -> Color.White.copy(alpha = 0.65f)
        TouchPadStyle.DARK -> Color.White.copy(alpha = 0.36f)
    }

    Box(modifier = modifier.fillMaxSize().alpha(opacity)) {
        // L & R Shoulder Triggers (+ optional top-center Quick Menu pill)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MinimalShoulder("L", DsButton.L, wrappedChange, k, idleBg, borderColor, textColor)
            if (showMenuButton) {
                Box(
                    modifier = Modifier
                        .size(34.dp * k)
                        .clip(RoundedCornerShape(10.dp))
                        .background(idleBg)
                        .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { onOpenMenu() })
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Menu, contentDescription = "Menu", tint = textColor, modifier = Modifier.size(16.dp * k))
                }
            }
            MinimalShoulder("R", DsButton.R, wrappedChange, k, idleBg, borderColor, textColor)
        }

        // D-Pad cluster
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
            MinimalKey("▲", DsButton.UP, wrappedChange, keySize, Modifier.align(Alignment.TopCenter), borderColor, idleBg, textColor, fontSize = (14f * k).sp)
            MinimalKey("▼", DsButton.DOWN, wrappedChange, keySize, Modifier.align(Alignment.BottomCenter), borderColor, idleBg, textColor, fontSize = (14f * k).sp)
            MinimalKey("◀", DsButton.LEFT, wrappedChange, keySize, Modifier.align(Alignment.CenterStart), borderColor, idleBg, textColor, fontSize = (14f * k).sp)
            MinimalKey("▶", DsButton.RIGHT, wrappedChange, keySize, Modifier.align(Alignment.CenterEnd), borderColor, idleBg, textColor, fontSize = (14f * k).sp)
        }

        // ABXY cluster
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
            MinimalKey("X", DsButton.X, wrappedChange, abxySize, Modifier.align(Alignment.TopCenter), FlipPrimary, idleBg, textColor, fontSize = (14f * k).sp)
            MinimalKey("B", DsButton.B, wrappedChange, abxySize, Modifier.align(Alignment.BottomCenter), FlipSecondary, idleBg, textColor, fontSize = (14f * k).sp)
            MinimalKey("Y", DsButton.Y, wrappedChange, abxySize, Modifier.align(Alignment.CenterStart), FlipSecondary, idleBg, textColor, fontSize = (14f * k).sp)
            MinimalKey("A", DsButton.A, wrappedChange, abxySize, Modifier.align(Alignment.CenterEnd), FlipPrimary, idleBg, textColor, fontSize = (14f * k).sp)
        }

        if (micEnabled) {
            var micPressed by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 54.dp * k)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (micPressed) FlipPrimary.copy(alpha = 0.85f) else idleBg)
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
                    color = if (micPressed) Color(0xFF07131F) else textColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
            }
        }

        if (showStartSelect) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                MinimalPill("SELECT", DsButton.SELECT, wrappedChange, idleBg, borderColor, textColor)
                MinimalPill("START", DsButton.START, wrappedChange, idleBg, borderColor, textColor)
            }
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
    accent: Color,
    idleBg: Color,
    textColor: Color,
    fontSize: TextUnit = 14.sp
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (pressed) accent.copy(alpha = 0.38f) else idleBg)
            .border(1.dp, accent.copy(alpha = if (pressed) 1f else 0.52f), CircleShape)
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
        Text(label, color = if (pressed) Color.White else textColor, fontWeight = FontWeight.SemiBold, fontSize = fontSize)
    }
}

@Composable
private fun MinimalShoulder(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit,
    k: Float,
    idleBg: Color,
    borderColor: Color,
    textColor: Color
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(66.dp * k)
            .height(30.dp * k)
            .clip(RoundedCornerShape(12.dp))
            .background(if (pressed) FlipPrimary.copy(alpha = 0.40f) else idleBg)
            .border(1.dp, if (pressed) FlipPrimary else borderColor, RoundedCornerShape(12.dp))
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
        Text(label, color = if (pressed) Color.White else textColor, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
private fun MinimalPill(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit,
    idleBg: Color,
    borderColor: Color,
    textColor: Color
) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) FlipPrimary.copy(alpha = 0.40f) else idleBg)
            .border(1.dp, if (pressed) FlipPrimary else borderColor, RoundedCornerShape(10.dp))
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
        Text(label, color = if (pressed) Color.White else textColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}
