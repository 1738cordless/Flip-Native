package com.flipnative.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.theme.FlipColors

@Composable
fun ProfileEditorScreen(
    game: GameEntry,
    shaderProfiles: List<ShaderProfile>,
    hasOverride: Boolean,
    onSave: (GameProfile) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
    val c = FlipColors.current
    var profile by remember(game.gameCode) { mutableStateOf(game.profile) }
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(80)
        runCatching { backFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack, modifier = Modifier.focusRequester(backFocus).flipControllerConfirm(onClick = onBack)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.text)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Game Config", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text)
                Text("${game.cleanTitle} • ${game.gameCode}", fontSize = 12.sp, color = c.textMuted)
            }
            if (hasOverride) {
                IconButton(onClick = onReset) {
                    Icon(Icons.Default.Restore, contentDescription = "Reset", tint = c.textMuted)
                }
            }
        }

        // Direct Launch Option (Per-Game)
        ConfigSection("Launch Mode") {
            ConfigToggleRow(
                title = "Launch straight from ROM (skip build)",
                subtitle = "Always play this game directly from its .nds file",
                checked = profile.directLaunchFromRom
            ) { profile = profile.copy(directLaunchFromRom = it) }
        }

        // Shaders (Per-Game)
        ConfigSection("On-Screen Shaders") {
            ConfigToggleRow(
                title = "Enable Shaders",
                subtitle = "Turn off for raw native DS pixels",
                checked = profile.shadersEnabled
            ) { profile = profile.copy(shadersEnabled = it) }

            if (profile.shadersEnabled) {
                shaderProfiles.forEach { sp ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).flipControllerClick(onClickLabel = "Select ${sp.name}") { profile = profile.copy(shaderProfile = sp.id) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = profile.shaderProfile == sp.id,
                            onClick = { profile = profile.copy(shaderProfile = sp.id) }
                        )
                        Column(modifier = Modifier.padding(start = 4.dp)) {
                            Text(sp.name, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(sp.description, color = c.textMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Performance & Battery
        ConfigSection("Performance & Battery") {
            BatteryPerfMode.entries.forEach { mode ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().flipControllerClick(onClickLabel = "Select ${mode.label}") { profile = profile.copy(batteryMode = mode) }) {
                    RadioButton(
                        selected = profile.batteryMode == mode,
                        onClick = { profile = profile.copy(batteryMode = mode) }
                    )
                    Column(modifier = Modifier.padding(start = 4.dp)) {
                        Text(mode.label, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(mode.summary, color = c.textMuted, fontSize = 11.sp)
                    }
                }
            }
            HorizontalDivider(color = c.border)
            ConfigToggleRow("ARM64 Native JIT", "Maximum CPU execution speed", profile.jitEnabled) {
                profile = profile.copy(jitEnabled = it)
            }
            ConfigToggleRow("Threaded 3D Rasterizer", "Offloads 3D rendering to a dedicated thread", profile.threaded3D) {
                profile = profile.copy(threaded3D = it)
            }
            if (profile.dsiEnhanced) {
                ConfigToggleRow("Prefer DSi Mode", "134 MHz clock & extra RAM (requires DSi BIOS/NAND)", profile.preferDsiMode) {
                    profile = profile.copy(preferDsiMode = it)
                }
            }
        }

        Button(
            onClick = { onSave(profile) },
            modifier = Modifier.fillMaxWidth().height(48.dp).flipControllerConfirm { onSave(profile) },
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("SAVE GAME CONFIG", fontWeight = FontWeight.Black, letterSpacing = 0.8.sp, fontSize = 13.sp)
        }
    }
}

@Composable
private fun ConfigSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = FlipColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title.uppercase(), color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        content()
    }
}

@Composable
private fun ConfigToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = FlipColors.current
    Row(
        modifier = Modifier.fillMaxWidth().flipControllerClick(onClickLabel = title) { onChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
