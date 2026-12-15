package com.flipnative.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.model.*
import com.flipnative.app.ui.theme.*

@Composable
fun ProfileEditorScreen(
    game: GameEntry,
    shaderProfiles: List<ShaderProfile>,
    hasOverride: Boolean,
    onSave: (GameProfile) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
    var profile by remember(game.gameCode) { mutableStateOf(game.profile) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlipBg)
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = FlipText)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Per-Game Profile", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = FlipText)
                Text("${game.cleanTitle} (${game.gameCode})", fontSize = 13.sp, color = FlipPrimary)
            }
            if (hasOverride) {
                IconButton(onClick = onReset) {
                    Icon(Icons.Default.Restore, contentDescription = "Reset to Bundled", tint = FlipAmber)
                }
            }
        }

        if (profile.notes.isNotBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = FlipSurfaceVariant), shape = RoundedCornerShape(14.dp)) {
                Text(profile.notes, color = FlipTextMuted, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        }

        // Shader Profile
        ProfileSection("On-Screen Shaders (Per-Game)") {
            ToggleRow("Enable On-Screen Shaders", profile.shadersEnabled) {
                profile = profile.copy(shadersEnabled = it)
            }
            if (profile.shadersEnabled) {
                shaderProfiles.forEach { sp ->
                    val selected = profile.shaderProfile == sp.id
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { profile = profile.copy(shaderProfile = sp.id) }
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text("${sp.name} • Battery: ${sp.batteryImpact}", color = FlipText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(sp.description, color = FlipTextMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Battery & Performance Mode
        ProfileSection("Performance & Battery Mode") {
            BatteryPerfMode.entries.forEach { mode ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    RadioButton(
                        selected = profile.batteryMode == mode,
                        onClick = { profile = profile.copy(batteryMode = mode) }
                    )
                    Column(modifier = Modifier.padding(start = 6.dp)) {
                        Text(mode.label, color = FlipText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(mode.summary, color = FlipTextMuted, fontSize = 11.sp)
                    }
                }
            }
        }

        // Default Screen Layout
        ProfileSection("Default Single-Screen Layout") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(
                    ScreenLayoutMode.STACKED,
                    ScreenLayoutMode.SIDE_BY_SIDE,
                    ScreenLayoutMode.HYBRID_TOP,
                    ScreenLayoutMode.HYBRID_BOTTOM
                ).forEach { mode ->
                    FilterChip(
                        selected = profile.defaultLayout == mode,
                        onClick = { profile = profile.copy(defaultLayout = mode) },
                        label = { Text(mode.label.substringBefore(" "), fontSize = 11.sp) }
                    )
                }
            }
        }

        // Core JIT & Renderer Tuning
        ProfileSection("Native ARM64 JIT & Renderer") {
            ToggleRow("Enable ARM64 Native JIT", profile.jitEnabled) {
                profile = profile.copy(jitEnabled = it)
            }
            ToggleRow("Fast Memory Access", profile.jitFastMemory) {
                profile = profile.copy(jitFastMemory = it)
            }
            ToggleRow("Threaded 3D Rasterizer", profile.threaded3D) {
                profile = profile.copy(threaded3D = it)
            }
            if (profile.dsiEnhanced) {
                ToggleRow("Prefer DSi Mode (134 MHz + Extra RAM)", profile.preferDsiMode) {
                    profile = profile.copy(preferDsiMode = it)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("JIT Max Block Size: ${profile.jitMaxBlockSize}", color = FlipText, fontSize = 13.sp)
            Slider(
                value = profile.jitMaxBlockSize.toFloat(),
                onValueChange = { profile = profile.copy(jitMaxBlockSize = it.toInt()) },
                valueRange = 8f..32f,
                steps = 5
            )
        }

        Button(
            onClick = { onSave(profile) },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Save, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Save Per-Game Profile", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ProfileSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = FlipSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = FlipPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(Modifier.height(2.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = FlipText, fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
