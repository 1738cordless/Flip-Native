package com.flipnative.app.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.data.ReleaseInfo
import com.flipnative.app.model.AppSettings
import com.flipnative.app.ui.theme.*

@Composable
fun SettingsScreen(
    settings: AppSettings,
    dualScreenDetected: Boolean,
    availableUpdate: ReleaseInfo?,
    onOpenUpdater: () -> Unit,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickRomFolder: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlipBg)
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("SETTINGS", fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp, color = FlipText)

        // Seamless In-App Updater Card
        SettingsCard("Software Update") {
            Text(
                if (availableUpdate?.isNewer == true)
                    "Update available: v${availableUpdate.versionName} (installed: v${BuildConfig.VERSION_NAME})"
                else
                    "Installed version: v${BuildConfig.VERSION_NAME} (in-app updates signed & conflict-free)",
                color = FlipText,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = onOpenUpdater, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (availableUpdate?.isNewer == true) "Download v${availableUpdate.versionName}" else "Check for Updates",
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Player Identity (replaces default DS firmware nickname)
        SettingsCard("Player Profile") {
            Text(
                "Used as your Nintendo DS system nickname inside games (max 10 characters).",
                color = FlipTextMuted,
                fontSize = 12.sp
            )
            OutlinedTextField(
                value = settings.playerName,
                onValueChange = { input ->
                    val clean = input.filter { it.code in 32..126 }.take(10)
                    onUpdateSettings(settings.copy(playerName = clean))
                },
                label = { Text("Player Name") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Library Storage
        SettingsCard("Game Library") {
            Text(
                "ROM Folder: ${settings.romFolderDisplayName ?: "Not selected"}",
                color = FlipText,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = onPickRomFolder, shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Choose .nds ROM Folder")
            }
        }

        // Dual-Screen & Display
        SettingsCard("Dual-Screen & Display") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-Detect Dual-Screen Handhelds", color = FlipText, fontSize = 14.sp)
                    Text(
                        if (dualScreenDetected) "Secondary display detected! Bottom screen renders on Display 1."
                        else "Single-screen mode active (use Swap Screens & Layouts).",
                        color = FlipTextMuted,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = settings.dualScreenAutoDetect,
                    onCheckedChange = { onUpdateSettings(settings.copy(dualScreenAutoDetect = it)) }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Show Performance & FPS HUD", color = FlipText, fontSize = 14.sp)
                Switch(
                    checked = settings.showPerformanceHud,
                    onCheckedChange = { onUpdateSettings(settings.copy(showPerformanceHud = it)) }
                )
            }
        }

        // Controls & Hotkeys (melonDS / Handheld style)
        SettingsCard("Controls & Hotkeys") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Show On-Screen Touch Controls", color = FlipText, fontSize = 14.sp)
                Switch(
                    checked = settings.showTouchControls,
                    onCheckedChange = { onUpdateSettings(settings.copy(showTouchControls = it)) }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Auto-Hide Touch on Gamepad Input", color = FlipText, fontSize = 14.sp)
                Switch(
                    checked = settings.autoHideTouchOnGamepad,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoHideTouchOnGamepad = it)) }
                )
            }
            Text("Touch Controls Opacity: ${(settings.touchOpacity * 100).toInt()}%", color = FlipTextMuted, fontSize = 12.sp)
            Slider(
                value = settings.touchOpacity,
                onValueChange = { onUpdateSettings(settings.copy(touchOpacity = it)) },
                valueRange = 0.2f..0.95f
            )
            HorizontalDivider(color = FlipSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
            Text("Handheld Hotkeys", color = FlipPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            HotkeyRow("Swap Screens", KeyEvent.keyCodeToString(settings.hotkeySwapScreens))
            HotkeyRow("Cycle Screen Layout", KeyEvent.keyCodeToString(settings.hotkeyCycleLayout))
            HotkeyRow("Fast Forward", KeyEvent.keyCodeToString(settings.hotkeyFastForward))
            HotkeyRow("Mic Blow", KeyEvent.keyCodeToString(settings.hotkeyMicBlow))
            HotkeyRow("In-Game Quick Menu", KeyEvent.keyCodeToString(settings.hotkeyQuickMenu))
        }

        // DSi Support & 3DS Roadmap
        SettingsCard("DSi Support & Roadmap") {
            Text(
                "Nintendo DS & DSi-Enhanced games boot out of the box using built-in FreeBIOS (no BIOS files needed). Full DSi mode (134 MHz + DSiWare) is supported by adding your dumped DSi BIOS/Firmware/NAND files.",
                color = FlipTextMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(6.dp))
            HotkeyRow("Current Version", "v${BuildConfig.VERSION_NAME} (Alpha)")
            HotkeyRow("v0.50 Target", "Beta — Vulkan + Expanded DSi & Profiles")
            HotkeyRow("v0.99 - 1.00 Target", "Official Release + 3DS Core Module")
        }

        Spacer(Modifier.height(72.dp))
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = FlipSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = FlipPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            content()
        }
    }
}

@Composable
private fun HotkeyRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = FlipText, fontSize = 12.sp)
        Text(value.removePrefix("KEYCODE_"), color = FlipTextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
