package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.engine.HotkeyAction
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.HOTKEY_DESCRIPTORS
import com.flipnative.app.model.hotkeyFor
import com.flipnative.app.model.keyCodeDisplayName
import com.flipnative.app.model.withDefaultHotkeys
import com.flipnative.app.ui.components.FlipBackButton
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors

/**
 * Dedicated controller button mapping page: shows live controller recognition and lets the
 * user remap every in-game hotkey by pressing a button. Duplicate bindings are swapped.
 */
@Composable
fun ControllerMappingScreen(
    settings: AppSettings,
    captureAction: HotkeyAction?,
    gamepadConnected: Boolean,
    onUpdateSettings: (AppSettings) -> Unit,
    onBeginCapture: (HotkeyAction) -> Unit,
    onCancelCapture: () -> Unit,
    onBack: () -> Unit
) {
    val c = FlipColors.current
    val firstRowFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(80)
        runCatching { firstRowFocus.requestFocus() }
    }

    BackHandler {
        if (captureAction == null) onBack()
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp)
                .padding(top = 10.dp, bottom = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            ) {
                FlipBackButton(enabled = captureAction == null, onClick = onBack)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Button Mapping", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Remap controller hotkeys used during gameplay", color = c.textMuted, fontSize = 11.sp)
                }
                ResetControlsButton(enabled = captureAction == null) {
                    onUpdateSettings(settings.withDefaultHotkeys())
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                item(key = "status") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.surface)
                            .border(1.dp, c.border, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (gamepadConnected) c.primary else c.textDim)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (gamepadConnected) "Controller recognized" else "No controller detected",
                                color = c.text,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (gamepadConnected) "Auto-hide touch controls can hide the on-screen pad automatically."
                                else "Connect a controller or handheld, then select an action to remap.",
                                color = c.textMuted,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }

                item(key = "label") {
                    Text(
                        "HOTKEY ACTIONS",
                        color = c.textDim,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp,
                        modifier = Modifier.padding(start = 2.dp, top = 4.dp)
                    )
                }

                items(HOTKEY_DESCRIPTORS, key = { it.action.name }) { desc ->
                    HotkeyRow(
                        title = desc.title,
                        description = desc.description,
                        keyLabel = keyCodeDisplayName(settings.hotkeyFor(desc.action)),
                        focusRequester = if (desc == HOTKEY_DESCRIPTORS.first()) firstRowFocus else null,
                        onClick = { onBeginCapture(desc.action) }
                    )
                }

                item(key = "fixed") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.surface)
                            .border(1.dp, c.border, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.VideogameAsset,
                                contentDescription = null,
                                tint = c.textMuted,
                                modifier = Modifier.size(15.dp)
                            )
                            Text("Nintendo DS Controls", color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "A, B, X, Y, D-Pad, L, R, Start, and Select follow the standard handheld layout automatically and stay fixed.",
                            color = c.textMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

            }
        }

        // Capture overlay — MainActivity captures the next controller key press
        if (captureAction != null) {
            val desc = HOTKEY_DESCRIPTORS.firstOrNull { it.action == captureAction }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD0000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 22.dp)
                        .fillMaxWidth()
                        .widthIn(max = 340.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(c.surface)
                        .border(1.dp, c.borderStrong, RoundedCornerShape(22.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        color = c.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        "PRESS A CONTROLLER BUTTON",
                        color = c.textDim,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.9.sp
                    )
                    Text(
                        desc?.title ?: captureAction.name,
                        color = c.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Waiting for input… Back cancels. If the button is already used by another action, the two bindings swap.",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    var cancelFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = onCancelCapture,
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .flipFocusOutline(
                                focused = cancelFocused,
                                cornerRadius = 11.dp,
                                unfocusedColor = Color.Transparent
                            )
                            .onFocusChanged { cancelFocused = it.isFocused }
                    ) {
                        Text("Cancel", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun HotkeyRow(
    title: String,
    description: String,
    keyLabel: String,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 14.dp,
                unfocusedColor = c.border
            )
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(onClick = onClick)
            .focusable()
            .clickable(onClickLabel = "Remap $title") { onClick() }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(1.dp))
            Text(description, color = c.textMuted, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.surfaceElevated)
                    .border(0.5.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(
                    text = keyLabel,
                    color = c.text,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(3.dp))
            Text("PRESS TO CHANGE", color = c.textDim, fontSize = 7.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        }
    }
}

@Composable
private fun ResetControlsButton(enabled: Boolean, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .height(36.dp)
            .flipFocusOutline(
                focused = focused && enabled,
                cornerRadius = 11.dp,
                unfocusedColor = Color.Transparent
            )
            .clip(RoundedCornerShape(11.dp))
            .background(c.surface)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(enabled = enabled, onClick = onClick)
            .focusable(enabled)
            .clickable(enabled = enabled, onClickLabel = "Reset controls to defaults") { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            Icons.Default.Restore,
            contentDescription = null,
            tint = if (enabled) c.text else c.textDim,
            modifier = Modifier.size(14.dp)
        )
        Text(
            "RESET CONTROLS",
            color = if (enabled) c.text else c.textDim,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.5.sp,
            maxLines = 1
        )
    }
}
