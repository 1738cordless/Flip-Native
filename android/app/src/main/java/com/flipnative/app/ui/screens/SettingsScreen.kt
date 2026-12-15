package com.flipnative.app.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.data.ReleaseInfo
import com.flipnative.app.model.AppSettings
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    dualScreenDetected: Boolean,
    availableUpdate: ReleaseInfo?,
    onOpenUpdater: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickRomFolder: () -> Unit,
    onPickBuildsFolder: () -> Unit,
    onPickSavesFolder: () -> Unit,
    onPickUnifiedFolder: () -> Unit,
    onOpenSetupWizard: () -> Unit
) {
    val c = FlipColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Appearance (Live Light / Dark Switcher)
        SettingsGroup("Appearance") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ThemeTogglePill("Dark", Icons.Default.DarkMode, settings.darkTheme, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(darkTheme = true))
                }
                ThemeTogglePill("Light", Icons.Default.LightMode, !settings.darkTheme, Modifier.weight(1f)) {
                    onUpdateSettings(settings.copy(darkTheme = false))
                }
            }
        }

        // App-Wide Launch Behavior & Folders
        SettingsGroup("Storage & Launching") {
            SettingsToggle(
                title = "Always Launch Directly from ROM",
                subtitle = "Play every supported game straight from .nds without requiring a build",
                checked = settings.alwaysDirectLaunch
            ) { onUpdateSettings(settings.copy(alwaysDirectLaunch = it)) }

            HorizontalDivider(color = c.border)

            SettingsFolderRow("ROM Folder", settings.romFolderDisplayName ?: "Not selected", onPickRomFolder)

            HorizontalDivider(color = c.border)

            SettingsToggle(
                title = "Use Same Folder for Builds & Saves",
                subtitle = if (settings.sameFolderForBuildsAndSaves) "Builds & saves stored together" else "Separate folders for Builds and Saves",
                checked = settings.sameFolderForBuildsAndSaves
            ) { same ->
                val updated = if (same && settings.buildsFolderUri != null) {
                    settings.copy(
                        sameFolderForBuildsAndSaves = true,
                        savesFolderUri = settings.buildsFolderUri,
                        savesFolderDisplayName = settings.buildsFolderDisplayName
                    )
                } else {
                    settings.copy(sameFolderForBuildsAndSaves = same)
                }
                onUpdateSettings(updated)
            }

            if (settings.sameFolderForBuildsAndSaves) {
                SettingsFolderRow(
                    "Builds & Saves Folder",
                    settings.buildsFolderDisplayName ?: "Default (App Storage)",
                    onPickUnifiedFolder
                )
            } else {
                SettingsFolderRow(
                    "Builds Folder",
                    settings.buildsFolderDisplayName ?: "Default (App Storage)",
                    onPickBuildsFolder
                )
                SettingsFolderRow(
                    "Saves Folder",
                    settings.savesFolderDisplayName ?: "Default (App Storage)",
                    onPickSavesFolder
                )
            }

            HorizontalDivider(color = c.border)

            OutlinedButton(
                onClick = onOpenSetupWizard,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Run Setup Page Again", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // In-App Software Update
        SettingsGroup("Software Update") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        if (availableUpdate?.isNewer == true) "Update Available: v${availableUpdate.versionName}"
                        else "Flip Native v${BuildConfig.VERSION_NAME}",
                        color = c.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("Signed in-app updates via GitHub Releases", color = c.textMuted, fontSize = 11.sp)
                }
                Button(onClick = onOpenUpdater, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (availableUpdate?.isNewer == true) "Update" else "Check", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Player Profile (Click / Press A to edit — never auto-opens keyboard on D-pad scroll!)
        var editingName by remember { mutableStateOf(false) }
        var nameRowFocused by remember { mutableStateOf(false) }
        SettingsGroup("Player Profile") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.bg)
                    .flipFocusOutline(focused = nameRowFocused, cornerRadius = 12.dp)
                    .onFocusChanged { nameRowFocused = it.isFocused }
                    .focusable()
                    .clickable { editingName = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("DS System Name", color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        settings.playerName.ifBlank { "Player" },
                        color = c.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Icon(Icons.Default.Edit, contentDescription = "Edit Name", tint = c.textMuted, modifier = Modifier.size(16.dp))
            }
        }

        if (editingName) {
            var draftName by remember { mutableStateOf(settings.playerName) }
            val inputFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                runCatching { inputFocus.requestFocus() }
            }
            AlertDialog(
                onDismissRequest = { editingName = false },
                containerColor = c.surface,
                shape = RoundedCornerShape(18.dp),
                title = { Text("Edit DS System Name", color = c.text, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = {
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { input ->
                            draftName = input.filter { it.code in 32..126 }.take(10)
                        },
                        label = { Text("Max 10 characters") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().focusRequester(inputFocus)
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onUpdateSettings(settings.copy(playerName = draftName.ifBlank { "Player" }))
                            editingName = false
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("Save", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { editingName = false }) {
                        Text("Cancel", color = c.textMuted)
                    }
                }
            )
        }

        // Display & Controls
        SettingsGroup("Display & Controller") {
            SettingsToggle(
                title = "Auto-Detect Dual-Screen Handhelds",
                subtitle = if (dualScreenDetected) "Secondary display connected" else "Single-screen mode active",
                checked = settings.dualScreenAutoDetect
            ) { onUpdateSettings(settings.copy(dualScreenAutoDetect = it)) }

            HorizontalDivider(color = c.border)

            SettingsToggle(
                title = "Hide All Touch Controls",
                subtitle = "Disable on-screen buttons across all games (ideal for handhelds)",
                checked = !settings.showTouchControls
            ) { hide -> onUpdateSettings(settings.copy(showTouchControls = !hide)) }

            HorizontalDivider(color = c.border)

            SettingsToggle(
                title = "Auto-Hide Touch on Gamepad Input",
                subtitle = "Hide touch overlay when using physical controls",
                checked = settings.autoHideTouchOnGamepad
            ) { onUpdateSettings(settings.copy(autoHideTouchOnGamepad = it)) }

            Text("Touch Opacity: ${(settings.touchOpacity * 100).toInt()}%", color = c.textMuted, fontSize = 11.sp)
            Slider(
                value = settings.touchOpacity,
                onValueChange = { onUpdateSettings(settings.copy(touchOpacity = it)) },
                valueRange = 0f..1f
            )

            HorizontalDivider(color = c.border)
            HotkeyItem("Swap Screens", KeyEvent.keyCodeToString(settings.hotkeySwapScreens))
            HotkeyItem("Cycle Layout", KeyEvent.keyCodeToString(settings.hotkeyCycleLayout))
            HotkeyItem("Fast Forward", KeyEvent.keyCodeToString(settings.hotkeyFastForward))
            HotkeyItem("Mic Blow", KeyEvent.keyCodeToString(settings.hotkeyMicBlow))
            HotkeyItem("Quick Menu", "BACK / ${KeyEvent.keyCodeToString(settings.hotkeyQuickMenu).removePrefix("KEYCODE_")}")
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = FlipColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title.uppercase(), color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        content()
    }
}

@Composable
private fun SettingsToggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = FlipColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ThemeTogglePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary else c.bg)
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 11.dp,
                unfocusedColor = if (selected) c.primary else c.border
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) c.onPrimary else c.text, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (selected) c.onPrimary else c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SettingsFolderRow(title: String, value: String, onPick: () -> Unit) {
    val c = FlipColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(value, color = c.textMuted, fontSize = 11.sp)
        }
        OutlinedButton(onClick = onPick, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text("Change", fontSize = 12.sp)
        }
    }
}

@Composable
private fun HotkeyItem(label: String, key: String) {
    val c = FlipColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = c.text, fontSize = 12.sp)
        Text(key.removePrefix("KEYCODE_"), color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
