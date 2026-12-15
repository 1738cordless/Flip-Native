package com.flipnative.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.*

enum class LibraryFilter(val label: String) {
    ALL("All"),
    BUILT("Native Builds"),
    DIRECT("Direct Play"),
    DSI("DSi-Enhanced")
}

@Composable
fun LibraryScreen(
    games: List<GameEntry>,
    isScanning: Boolean,
    bundledProfileCount: Int,
    romFolderLabel: String?,
    dualScreenDetected: Boolean,
    onPickRomFolder: () -> Unit,
    onRefresh: () -> Unit,
    onPlayGame: (GameEntry) -> Unit,
    onOpenBuild: (GameEntry) -> Unit,
    onOpenProfile: (GameEntry) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }

    val filtered = remember(games, search, filter) {
        games.filter { g ->
            val matchesFilter = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.BUILT -> g.isBuilt
                LibraryFilter.DIRECT -> !g.isBuilt
                LibraryFilter.DSI -> g.system.contains("DSi", ignoreCase = true)
            }
            val matchesQuery = search.isBlank() ||
                g.cleanTitle.contains(search, ignoreCase = true) ||
                g.gameCode.contains(search, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlipBg)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Header Banner
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Flip Native", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = FlipText)
                    BadgePill("v${BuildConfig.VERSION_NAME}", FlipPrimary.copy(alpha = 0.2f), FlipPrimary)
                    if (dualScreenDetected) {
                        BadgePill("Dual Screen", FlipGreen.copy(alpha = 0.2f), FlipGreen)
                    }
                }
                Text(
                    "${games.size} titles • $bundledProfileCount tuned profiles • DS + DSi-Enhanced",
                    color = FlipTextMuted,
                    fontSize = 12.sp
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = onPickRomFolder) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Select ROM Folder", tint = FlipPrimary)
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Rescan", tint = FlipText)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Search bar
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search DS / DSi games...", color = FlipTextMuted) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = FlipTextMuted) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = FlipPrimary,
                unfocusedBorderColor = FlipSurfaceVariant,
                focusedContainerColor = FlipSurface,
                unfocusedContainerColor = FlipSurface,
                focusedTextColor = FlipText,
                unfocusedTextColor = FlipText
            )
        )

        Spacer(Modifier.height(8.dp))

        // Filter chips
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label, fontSize = 12.sp) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (isScanning) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = FlipPrimary)
                    Spacer(Modifier.height(10.dp))
                    Text("Scanning .nds library & native builds...", color = FlipTextMuted)
                }
            }
        } else if (games.isEmpty()) {
            // Empty / Onboarding Card
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = FlipSurface),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().padding(8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("Add Your Nintendo DS Games", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = FlipText)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Select a folder containing your .nds ROMs. Flip Native automatically strips (USA)/(Rev) clutter, applies per-game performance & shader profiles, and lets you Direct Play or Compile a Native Build.",
                            color = FlipTextMuted,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = onPickRomFolder, shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (romFolderLabel == null) "Select .nds Folder" else "Change Folder ($romFolderLabel)")
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 80.dp)
            ) {
                items(filtered, key = { it.id }) { game ->
                    GameRowCard(
                        game = game,
                        onPlay = { onPlayGame(game) },
                        onBuild = { onOpenBuild(game) },
                        onProfile = { onOpenProfile(game) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GameRowCard(
    game: GameEntry,
    onPlay: () -> Unit,
    onBuild: () -> Unit,
    onProfile: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = FlipSurface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, FlipSurfaceVariant, RoundedCornerShape(16.dp))
            .clickable { onPlay() }
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 32x32 NDS Cartridge Icon
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FlipSurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (game.icon != null) {
                    Image(
                        bitmap = game.icon.asImageBitmap(),
                        contentDescription = game.cleanTitle,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.fillMaxSize().padding(4.dp)
                    )
                } else {
                    Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(28.dp))
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    game.cleanTitle,
                    color = FlipText,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (game.isBuilt) {
                        BadgePill("Native Build", FlipGreen.copy(alpha = 0.2f), FlipGreen)
                    } else {
                        BadgePill("Direct Play", FlipPrimary.copy(alpha = 0.18f), FlipPrimary)
                    }
                    if (game.system.contains("DSi")) {
                        BadgePill("DSi-Enhanced", FlipSecondary.copy(alpha = 0.22f), FlipSecondary)
                    }
                    Text(
                        "${game.gameCode} • ${game.profile.shaderProfile}",
                        color = FlipTextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onProfile) {
                    Icon(Icons.Default.Tune, contentDescription = "Per-Game Profile", tint = FlipTextMuted)
                }
                IconButton(onClick = onBuild) {
                    Icon(
                        if (game.isBuilt) Icons.Default.CheckCircle else Icons.Default.Build,
                        contentDescription = "Native Build",
                        tint = if (game.isBuilt) FlipGreen else FlipAmber
                    )
                }
                IconButton(onClick = onPlay) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = FlipPrimary)
                }
            }
        }
    }
}

@Composable
fun BadgePill(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(text, color = fg, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}
