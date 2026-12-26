package com.flipnative.app.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.engine.DsButton
import com.flipnative.app.engine.GamepadMapper
import com.flipnative.app.engine.HotkeyAction
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.FlipBackButton
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors

/**
 * Full Controller & Hotkey Mapping Screen:
 *  - Tab 1: Emulator Hotkeys (all 11 shortcuts, with Clear/Unbind & Swap on conflict)
 *  - Tab 2: Nintendo DS Controls (remap global A/B/X/Y/L/R/Start/Select/D-Pad)
 */
@Composable
fun ControllerMappingScreen(
    settings: AppSettings,
    captureAction: HotkeyAction?,
    captureGlobalButton: DsButton?,
    gamepadConnected: Boolean,
    onUpdateSettings: (AppSettings) -> Unit,
    onBeginCaptureHotkey: (HotkeyAction) -> Unit,
    onBeginCaptureGlobalButton: (DsButton) -> Unit,
    onCancelCapture: () -> Unit,
    onBack: () -> Unit
) {
    val c = FlipColors.current
    val firstRowFocus = remember { FocusRequester() }
    var tab by remember { mutableIntStateOf(0) } // 0 = Hotkeys, 1 = DS Controls
    val capturing = captureAction != null || captureGlobalButton != null

    LaunchedEffect(tab) {
        kotlinx.coroutines.delay(80)
        runCatching { firstRowFocus.requestFocus() }
    }

    BackHandler {
        if (capturing) onCancelCapture() else onBack()
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            ) {
                FlipBackButton(enabled = !capturing, onClick = onBack)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Button & Hotkey Mapping", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Text(
                        if (gamepadConnected) "Controller recognized • select any binding to remap"
                        else "No controller detected • connect a gamepad to remap",
                        color = c.textMuted,
                        fontSize = 11.sp
                    )
                }
                ResetControlsButton(enabled = !capturing) {
                    onUpdateSettings(settings.withDefaultHotkeys().copy(globalButtonOverrides = ""))
                }
            }

            // Tab pills
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                MappingTabPill("Emulator Hotkeys (${HOTKEY_DESCRIPTORS.size})", selected = tab == 0, Modifier.weight(1f)) { tab = 0 }
                MappingTabPill("Nintendo DS Buttons (${DsButton.entries.size})", selected = tab == 1, Modifier.weight(1f)) { tab = 1 }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                if (tab == 0) {
                    items(HOTKEY_DESCRIPTORS, key = { it.action.name }) { desc ->
                        val boundCode = settings.hotkeyFor(desc.action)
                        HotkeyRow(
                            title = desc.title,
                            description = desc.description,
                            keyLabel = keyCodeDisplayName(boundCode),
                            canClear = boundCode != KeyEvent.KEYCODE_UNKNOWN && desc.action != HotkeyAction.QUICK_MENU,
                            focusRequester = if (desc == HOTKEY_DESCRIPTORS.first()) firstRowFocus else null,
                            onClear = { onUpdateSettings(settings.withHotkey(desc.action, KeyEvent.KEYCODE_UNKNOWN)) },
                            onClick = { onBeginCaptureHotkey(desc.action) }
                        )
                    }
                } else {
                    items(DsButton.entries, key = { it.name }) { btn ->
                        val boundCode = GamepadMapper.keyForButton(btn, settings.globalButtonOverrides)
                        HotkeyRow(
                            title = "DS ${btn.label}",
                            description = "Global controller mapping for Nintendo DS ${btn.label}",
                            keyLabel = keyCodeDisplayName(boundCode),
                            canClear = false,
                            focusRequester = if (btn == DsButton.entries.first()) firstRowFocus else null,
                            onClear = {},
                            onClick = { onBeginCaptureGlobalButton(btn) }
                        )
                    }
                }
            }
        }

        // Capture overlay
        if (capturing) {
            val targetTitle = captureAction?.let { a -> HOTKEY_DESCRIPTORS.firstOrNull { it.action == a }?.title ?: a.name }
                ?: captureGlobalButton?.let { "DS ${it.label}" }
                ?: ""
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xD4000000))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 22.dp)
                        .fillMaxWidth()
                        .widthIn(max = 350.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(c.surface)
                        .border(1.dp, c.borderStrong, RoundedCornerShape(22.dp))
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    Text("PRESS A CONTROLLER BUTTON", color = c.textDim, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.9.sp)
                    Text(targetTitle, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Text(
                        "Press any gamepad button to bind. Press Back to cancel. Duplicate bindings swap automatically.",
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
                            .flipFocusOutline(focused = cancelFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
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
private fun MappingTabPill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(38.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = if (selected) c.primary else c.border)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary else c.surface)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected) c.onPrimary else c.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HotkeyRow(
    title: String,
    description: String,
    keyLabel: String,
    canClear: Boolean,
    focusRequester: FocusRequester? = null,
    onClear: () -> Unit,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipFocusOutline(focused = focused, cornerRadius = 14.dp, unfocusedColor = c.border)
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(onClick = onClick)
            .focusable()
            .clickable(onClickLabel = "Remap $title") { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(description, color = c.textMuted, fontSize = 10.5.sp, lineHeight = 14.sp)
        }
        if (canClear) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(c.bg)
                    .border(1.dp, c.border, CircleShape)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Clear, contentDescription = "Unbind", tint = c.textMuted, modifier = Modifier.size(13.dp))
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (keyLabel == "UNBOUND") c.bg else c.surfaceElevated)
                    .border(0.5.dp, if (keyLabel == "UNBOUND") c.border else c.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Text(
                    text = keyLabel,
                    color = if (keyLabel == "UNBOUND") c.textDim else c.primary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
            }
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
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(c.surface)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(enabled = enabled, onClick = onClick)
            .focusable(enabled)
            .clickable(enabled = enabled, onClickLabel = "Reset controls") { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(Icons.Default.Restore, contentDescription = null, tint = if (enabled) c.text else c.textDim, modifier = Modifier.size(14.dp))
        Text("RESET ALL", color = if (enabled) c.text else c.textDim, fontSize = 9.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
    }
}
