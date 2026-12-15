package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.engine.DsButton
import com.flipnative.app.ui.theme.FlipPrimary
import com.flipnative.app.ui.theme.FlipSecondary

/**
 * melonDS / DraStic-inspired on-screen touch controller overlay + instant QoL action bar
 * (Swap Screens, Cycle Layout, Fast Forward, Mic Blow, Pause Menu).
 */
@Composable
fun TouchControlsOverlay(
    showControls: Boolean,
    opacity: Float,
    fastForwardActive: Boolean,
    onButtonChange: (DsButton, Boolean) -> Unit,
    onSwapScreens: () -> Unit,
    onCycleLayout: () -> Unit,
    onToggleFastForward: () -> Unit,
    onMicBlowChange: (Boolean) -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        // Top QoL pill bar (always accessible via touch or hotkey)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xAA0B0E14))
                .border(1.dp, Color(0x4438BDF8), RoundedCornerShape(24.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QolIconPill(Icons.Default.SwapVert, "Swap", false, onSwapScreens)
            QolIconPill(Icons.Default.ViewAgenda, "Layout", false, onCycleLayout)
            QolIconPill(Icons.Default.FastForward, "FF", fastForwardActive, onToggleFastForward)
            // Hold-to-blow Mic pill
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x33FFFFFF))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                onMicBlowChange(true)
                                tryAwaitRelease()
                                onMicBlowChange(false)
                            }
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Mic, contentDescription = "Mic Blow", tint = Color.White, modifier = Modifier.size(16.dp))
            }
            QolIconPill(Icons.Default.Menu, "Menu", false, onOpenMenu)
        }

        if (!showControls) return

        // L & R Shoulder Buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 48.dp)
                .alpha(opacity),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            ShoulderButton("L", DsButton.L, onButtonChange)
            ShoulderButton("R", DsButton.R, onButtonChange)
        }

        // Bottom Left D-Pad
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = 36.dp)
                .size(144.dp)
                .alpha(opacity)
        ) {
            TouchKey("▲", DsButton.UP, onButtonChange, 46.dp, Modifier.align(Alignment.TopCenter))
            TouchKey("▼", DsButton.DOWN, onButtonChange, 46.dp, Modifier.align(Alignment.BottomCenter))
            TouchKey("◀", DsButton.LEFT, onButtonChange, 46.dp, Modifier.align(Alignment.CenterStart))
            TouchKey("▶", DsButton.RIGHT, onButtonChange, 46.dp, Modifier.align(Alignment.CenterEnd))
        }

        // Bottom Right ABXY Diamond
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 36.dp)
                .size(144.dp)
                .alpha(opacity)
        ) {
            TouchKey("X", DsButton.X, onButtonChange, 48.dp, Modifier.align(Alignment.TopCenter), FlipPrimary)
            TouchKey("B", DsButton.B, onButtonChange, 48.dp, Modifier.align(Alignment.BottomCenter), FlipSecondary)
            TouchKey("Y", DsButton.Y, onButtonChange, 48.dp, Modifier.align(Alignment.CenterStart), FlipSecondary)
            TouchKey("A", DsButton.A, onButtonChange, 48.dp, Modifier.align(Alignment.CenterEnd), FlipPrimary)
        }

        // Bottom Center SELECT & START
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .alpha(opacity),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            SmallPillButton("SELECT", DsButton.SELECT, onButtonChange)
            SmallPillButton("START", DsButton.START, onButtonChange)
        }
    }
}

@Composable
private fun QolIconPill(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) FlipPrimary else Color(0x33FFFFFF))
            .pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (active) Color(0xFF031522) else Color.White,
            modifier = Modifier.size(16.dp)
        )
        Text(
            label,
            color = if (active) Color(0xFF031522) else Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TouchKey(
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
            .background(Color(0x99131926))
            .border(1.5.dp, accent.copy(alpha = 0.7f), CircleShape)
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
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun ShoulderButton(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .width(72.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x99131926))
            .border(1.5.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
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
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun SmallPillButton(
    label: String,
    button: DsButton,
    onButtonChange: (DsButton, Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x99131926))
            .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .pointerInput(button) {
                detectTapGestures(
                    onPress = {
                        onButtonChange(button, true)
                        tryAwaitRelease()
                        onButtonChange(button, false)
                    }
                )
            }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
