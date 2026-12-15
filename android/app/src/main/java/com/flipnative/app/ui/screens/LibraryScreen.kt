package com.flipnative.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.*

enum class LibraryFilter(val label: String) {
    SUPPORTED("Supported"),
    ALL("All Games"),
    BUILT("Native Builds"),
    DSI("DSi-Enhanced")
}

@OptIn(ExperimentalMaterial3Api::class)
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
    onOpenProfile: (GameEntry) -> Unit,
    onShareLogs: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var selectedSupportedGame by remember { mutableStateOf<GameEntry?>(null) }
    var selectedUnsupportedGame by remember { mutableStateOf<GameEntry?>(null) }

    val supportedCount = remember(games) { games.count { it.isSupported } }
    val filtered = remember(games, search, filter) {
        games.filter { g ->
            val matchesFilter = when (filter) {
                LibraryFilter.SUPPORTED -> g.isSupported
                LibraryFilter.ALL -> true
                LibraryFilter.BUILT -> g.isSupported && g.isBuilt
                LibraryFilter.DSI -> g.isSupported && g.system.contains("DSi", ignoreCase = true)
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
        // Sleek Minimal Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Mini Clamshell Logo Emblem
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(listOf(FlipPrimary.copy(alpha = 0.25f), FlipSecondary.copy(alpha = 0.25f)))
                        )
                        .border(1.dp, FlipPrimary.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ViewAgenda, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(20.dp))
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Flip Native", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = FlipText)
                        BadgePill("v${BuildConfig.VERSION_NAME}", FlipPrimary.copy(alpha = 0.16f), FlipPrimary)
                        if (dualScreenDetected) {
                            BadgePill("Dual Screen", FlipGreen.copy(alpha = 0.18f), FlipGreen)
                        }
                    }
                    Text(
                        "$supportedCount supported • $bundledProfileCount catalog profiles",
                        color = FlipTextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalIconButton(
                    onClick = onPickRomFolder,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = FlipSurfaceElevated)
                ) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "Select ROM Folder", tint = FlipPrimary, modifier = Modifier.size(20.dp))
                }
                FilledTonalIconButton(
                    onClick = onRefresh,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = FlipSurfaceElevated)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Rescan", tint = FlipText, modifier = Modifier.size(20.dp))
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Clean Pill Search Bar
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search games...", color = FlipTextMuted, fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = FlipTextMuted, modifier = Modifier.size(20.dp)) },
            trailingIcon = {
                if (search.isNotEmpty()) {
                    IconButton(onClick = { search = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = FlipTextMuted, modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = FlipPrimary,
                unfocusedBorderColor = FlipBorder,
                focusedContainerColor = FlipSurface,
                unfocusedContainerColor = FlipSurface,
                focusedTextColor = FlipText,
                unfocusedTextColor = FlipText
            )
        )

        Spacer(Modifier.height(10.dp))

        // Horizontal Pill Filter Bar
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LibraryFilter.entries) { f ->
                val selected = filter == f
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) FlipPrimary else FlipSurface)
                        .border(1.dp, if (selected) FlipPrimary else FlipBorder, RoundedCornerShape(12.dp))
                        .clickable { filter = f }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        f.label,
                        color = if (selected) Color(0xFF031522) else FlipTextMuted,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Main Content: Clean Responsive Grid
        if (isScanning) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = FlipPrimary, strokeWidth = 3.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("Scanning library & decoding icons...", color = FlipTextMuted, fontSize = 13.sp)
                }
            }
        } else if (games.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(FlipSurface)
                        .border(1.dp, FlipBorder, RoundedCornerShape(24.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(FlipPrimary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(34.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("No DS Games Found", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = FlipText)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Pick your .nds folder to populate your Flip Native grid. Supported titles load with tuned profiles & shaders automatically.",
                        color = FlipTextMuted,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onPickRomFolder,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (romFolderLabel == null) "Select .nds Folder" else "Change Folder ($romFolderLabel)",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 152.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 84.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { game ->
                    if (game.isSupported) {
                        SupportedGameGridTile(
                            game = game,
                            onClick = { selectedSupportedGame = game }
                        )
                    } else {
                        UnsupportedGameGridTile(
                            game = game,
                            onClick = { selectedUnsupportedGame = game }
                        )
                    }
                }
            }
        }
    }

    // Supported Game Action Sheet (keeps the grid ultra-clean!)
    selectedSupportedGame?.let { game ->
        ModalBottomSheet(
            onDismissRequest = { selectedSupportedGame = null },
            containerColor = FlipSurface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(FlipSurfaceElevated)
                            .border(1.dp, FlipBorder, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (game.icon != null) {
                            Image(
                                bitmap = game.icon.asImageBitmap(),
                                contentDescription = game.cleanTitle,
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.fillMaxSize().padding(8.dp)
                            )
                        } else {
                            Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(32.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(game.cleanTitle, color = FlipText, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BadgePill(
                                if (game.isBuilt) "Native Build" else "Direct Play",
                                if (game.isBuilt) FlipGreen.copy(alpha = 0.18f) else FlipPrimary.copy(alpha = 0.18f),
                                if (game.isBuilt) FlipGreen else FlipPrimary
                            )
                            if (game.system.contains("DSi")) {
                                BadgePill("DSi-Enhanced", FlipSecondary.copy(alpha = 0.2f), FlipSecondary)
                            }
                            BadgePill(game.gameCode, FlipSurfaceElevated, FlipTextMuted)
                        }
                    }
                }

                // Profile Summary Pill Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(FlipBg)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Shader", color = FlipTextDim, fontSize = 10.sp)
                        Text(game.profile.shaderProfile, color = FlipText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Column {
                        Text("Battery Mode", color = FlipTextDim, fontSize = 10.sp)
                        Text(game.profile.batteryMode.label, color = FlipText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Column {
                        Text("Layout", color = FlipTextDim, fontSize = 10.sp)
                        Text(game.profile.defaultLayout.label.substringBefore(" "), color = FlipText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Primary Play Button
                Button(
                    onClick = {
                        selectedSupportedGame = null
                        onPlayGame(game)
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (game.isBuilt) "Play Native Build" else "Direct Play", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }

                // Secondary Actions Row
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = {
                            selectedSupportedGame = null
                            onOpenBuild(game)
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(if (game.isBuilt) Icons.Default.Inventory2 else Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (game.isBuilt) "Manage Build" else "Make Build", fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            selectedSupportedGame = null
                            onOpenProfile(game)
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Game Profile", fontSize = 13.sp)
                    }
                }
            }
        }
    }

    // Unsupported Game Dialog
    selectedUnsupportedGame?.let { game ->
        AlertDialog(
            onDismissRequest = { selectedUnsupportedGame = null },
            containerColor = FlipSurface,
            icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = FlipTextMuted) },
            title = { Text("Not Supported Yet", color = FlipText, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "${game.cleanTitle} (${game.gameCode}) does not have a verified Flip Native profile yet. Share your logs to request support in an upcoming update!",
                    color = FlipTextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedUnsupportedGame = null
                    onShareLogs()
                }) {
                    Text("Share Game Info", color = FlipPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedUnsupportedGame = null }) {
                    Text("Close", color = FlipTextMuted)
                }
            }
        )
    }
}

@Composable
private fun SupportedGameGridTile(
    game: GameEntry,
    onClick: () -> Unit
) {
    val accentColor = if (game.system.contains("DSi")) FlipSecondary else FlipPrimary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.verticalGradient(
                    listOf(accentColor.copy(alpha = 0.14f), FlipSurface, FlipSurface)
                )
            )
            .border(1.dp, FlipBorder, RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Status Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (game.system.contains("DSi")) {
                BadgePill("DSi", FlipSecondary.copy(alpha = 0.22f), FlipSecondary)
            } else {
                BadgePill("DS", FlipSurfaceElevated, FlipTextMuted)
            }
            BadgePill(
                if (game.isBuilt) "Built" else "Direct",
                if (game.isBuilt) FlipGreen.copy(alpha = 0.18f) else FlipPrimary.copy(alpha = 0.16f),
                if (game.isBuilt) FlipGreen else FlipPrimary
            )
        }

        Spacer(Modifier.height(12.dp))

        // Crisp NDS Cartridge Icon Frame
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(FlipBg.copy(alpha = 0.85f))
                .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (game.icon != null) {
                Image(
                    bitmap = game.icon.asImageBitmap(),
                    contentDescription = game.cleanTitle,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize().padding(10.dp)
                )
            } else {
                Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = accentColor, modifier = Modifier.size(34.dp))
            }
        }

        Spacer(Modifier.height(12.dp))

        // Clean Title (2-line fixed height for uniform grid alignment)
        Text(
            text = game.cleanTitle,
            color = FlipText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = 16.sp
        )

        Spacer(Modifier.height(6.dp))

        Text(
            text = game.profile.shaderProfile.replace('_', ' '),
            color = FlipTextDim,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UnsupportedGameGridTile(
    game: GameEntry,
    onClick: () -> Unit
) {
    val grayMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(FlipUnsupportedBg)
            .border(1.dp, FlipUnsupportedBorder, RoundedCornerShape(20.dp))
            .clickable { onClick() }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Icon(Icons.Default.Lock, contentDescription = "Not Supported Yet", tint = FlipTextDim, modifier = Modifier.size(14.dp))
        }

        Spacer(Modifier.height(8.dp))

        // Blacked-out Icon Frame
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF020305))
                .border(1.dp, FlipUnsupportedBorder, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (game.icon != null) {
                Image(
                    bitmap = game.icon.asImageBitmap(),
                    contentDescription = null,
                    filterQuality = FilterQuality.None,
                    colorFilter = ColorFilter.colorMatrix(grayMatrix),
                    modifier = Modifier.fillMaxSize().padding(10.dp).alpha(0.18f)
                )
            }
            Icon(Icons.Default.Block, contentDescription = null, tint = Color(0xFF2D3648), modifier = Modifier.size(28.dp))
        }

        Spacer(Modifier.height(12.dp))

        Text(
            text = game.cleanTitle,
            color = Color(0xFF475569),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF11141C))
                .border(1.dp, Color(0xFF1F2430), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                "Not Supported Yet",
                color = Color(0xFF64748B),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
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
