package com.flipnative.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.BuildManager
import com.flipnative.app.data.BuildOutcome
import com.flipnative.app.data.BuildProgress
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun BuildScreen(
    game: GameEntry,
    buildManager: BuildManager,
    onBack: () -> Unit,
    onBuildChanged: () -> Unit,
    onPlayGame: (GameEntry) -> Unit
) {
    val scope = rememberCoroutineScope()
    var removeOriginal by remember { mutableStateOf(false) }
    var isBuilding by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<BuildProgress?>(null) }
    var outcome by remember { mutableStateOf<BuildOutcome?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlipBg)
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = FlipText)
            }
            Column {
                Text("Native Build Compiler", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = FlipText)
                Text(game.cleanTitle, fontSize = 13.sp, color = FlipPrimary)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = FlipSurface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Build Package Details", fontWeight = FontWeight.Bold, color = FlipText, fontSize = 15.sp)
                DetailRow("Output Folder", "Builds/${game.buildFolderName}/")
                DetailRow("Game Code", game.gameCode)
                DetailRow("System", game.system)
                DetailRow("Shader Profile", game.profile.shaderProfile)
                DetailRow("Battery Profile", game.profile.batteryMode.label)
                if (game.isBuilt) {
                    DetailRow("AOT Blocks Indexed", "ARM9: ${game.arm9AotBlocks} • ARM7: ${game.arm7AotBlocks}")
                }
            }
        }

        if (!game.sourceUri.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = FlipSurface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = removeOriginal,
                        onCheckedChange = { removeOriginal = it },
                        enabled = !isBuilding
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Remove original .nds file after build", color = FlipText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "Saves storage space. Original file is only deleted after the native build CRC32 is verified.",
                            color = FlipTextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        progress?.let { p ->
            Card(
                colors = CardDefaults.cardColors(containerColor = FlipSurfaceVariant),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.stage, color = FlipPrimary, fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(
                        progress = { p.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = FlipPrimary
                    )
                    Text(p.detail, color = FlipTextMuted, fontSize = 12.sp)
                }
            }
        }

        outcome?.let { out ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (out.success) FlipGreen.copy(alpha = 0.14f) else FlipRed.copy(alpha = 0.14f)
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (out.success) "Native Build Ready!" else "Build Failed",
                        color = if (out.success) FlipGreen else FlipRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    if (out.success) {
                        Text("ARM9 AOT blocks: ${out.arm9Blocks} • ARM7 AOT blocks: ${out.arm7Blocks}", color = FlipText, fontSize = 13.sp)
                        Text("Verified CRC32: ${out.crc32Hex}", color = FlipTextMuted, fontSize = 12.sp)
                        if (out.originalRemoved) {
                            Text("Original .nds file safely removed.", color = FlipGreen, fontSize = 12.sp)
                        }
                    } else {
                        Text(out.error ?: "Unknown error", color = FlipText, fontSize = 13.sp)
                    }
                }
            }
        }

        Button(
            onClick = {
                isBuilding = true
                outcome = null
                scope.launch {
                    val res = buildManager.compileNativeBuild(game, removeOriginal) { p ->
                        progress = p
                    }
                    outcome = res
                    isBuilding = false
                    if (res.success) onBuildChanged()
                }
            },
            enabled = !isBuilding,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Default.Build, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (game.isBuilt) "Rebuild Native Package" else "Compile Native Build", fontWeight = FontWeight.Bold)
        }

        if (game.isBuilt || outcome?.success == true) {
            FilledTonalButton(
                onClick = { onPlayGame(game) },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Play Now")
            }
        }

        if (game.isBuilt) {
            OutlinedButton(
                onClick = {
                    if (buildManager.deleteBuild(game)) {
                        onBuildChanged()
                        onBack()
                    }
                },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = FlipRed),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Delete, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Delete Native Build")
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = FlipTextMuted, fontSize = 13.sp)
        Text(value, color = FlipText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}
