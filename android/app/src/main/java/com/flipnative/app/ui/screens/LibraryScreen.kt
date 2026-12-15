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
import com.flipnative.app.data.ReleaseInfo
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.*

enum class LibraryFilter(val label: String) {
    ALL("All"),
    SUPPORTED("Supported"),
    BUILT("Built"),
    DSI("DSi")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    games: List<GameEntry>,
    isScanning: Boolean,
    bundledProfileCount: Int,
    romFolderLabel: String?,
    dualScreenDetected: Boolean,
    availableUpdate: ReleaseInfo?,
    onOpenUpdater: () -> Unit,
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
                LibraryFilter.ALL -> true
                LibraryFilter.SUPPORTED -> g.isSupported
                LibraryFilter.BUILT -> g.isSupported && g.isBuilt
                LibraryFilter.DSI -> g.isSupported && g.system.contains("DSi", ignoreCase = true)
            }
            val matchesQuery = search.isBlank() ||
                g.cleanTitle.contains(search, ignoreCase = true) ||
                g.genre.contains(search, ignoreCase = true) ||
                g.publisher.contains(search, ignoreCase = true) ||
                g.gameCode.contains(search, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlipBg)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        // Socket-Style Crisp Monochrome Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "FLIP NATIVE",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.6.sp,
                        color = FlipText
                    )
                    BadgePill("v${BuildConfig.VERSION_NAME}", FlipSurfaceElevated, FlipTextMuted)
                    if (dualScreenDetected) {
                        BadgePill("2-SCREEN", FlipPrimary, Color.Black)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "$supportedCount ready • $bundledProfileCount profiles",
                    color = FlipTextDim,
                    fontSize = 11.sp,
                    letterSpacing = 0.3.sp
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (availableUpdate?.isNewer == true) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(FlipPrimary)
                            .clickable { onOpenUpdater() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text("UPDATE", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                    }
                }
                MonoIconButton(Icons.Default.CreateNewFolder, "Select ROM Folder", onPickRomFolder)
                MonoIconButton(Icons.Default.Refresh, "Rescan", onRefresh)
            }
        }

        Spacer(Modifier.height(14.dp))

        // Minimal Monochrome Search Input
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search title, genre, publisher...", color = FlipTextDim, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = FlipTextMuted, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (search.isNotEmpty()) {
                    IconButton(onClick = { search = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = FlipTextMuted, modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(50.dp),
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

        // Crisp Monochrome Segmented Pills
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LibraryFilter.entries) { f ->
                val selected = filter == f
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) FlipPrimary else FlipSurface)
                        .border(1.dp, if (selected) FlipPrimary else FlipBorder, RoundedCornerShape(10.dp))
                        .clickable { filter = f }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        f.label.uppercase(),
                        color = if (selected) Color.Black else FlipTextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Responsive Monochrome Grid
        if (isScanning) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = FlipPrimary, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                    Text("INDEXING LIBRARY", color = FlipTextMuted, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else if (games.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(FlipSurface)
                        .border(1.dp, FlipBorder, RoundedCornerShape(20.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(FlipSurfaceElevated)
                            .border(1.dp, FlipBorderStrong, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("NO GAMES LOADED", fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, color = FlipText)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Choose your .nds folder to load your library with clean titles, metadata, and per-game profiles.",
                        color = FlipTextMuted,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onPickRomFolder,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(46.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (romFolderLabel == null) "SELECT .NDS FOLDER" else "CHANGE FOLDER ($romFolderLabel)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 84.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { game ->
                    if (game.isSupported) {
                        SupportedMonoTile(game = game, onClick = { selectedSupportedGame = game })
                    } else {
                        UnsupportedMonoTile(game = game, onClick = { selectedUnsupportedGame = game })
                    }
                }
            }
        }
    }

    // Socket-Style Monochrome Game Metadata & Launch Sheet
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
                    .padding(bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header with Icon + Title + Publisher/Year
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(FlipBg)
                            .border(1.dp, FlipBorderStrong, RoundedCornerShape(16.dp)),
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
                            Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(30.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(game.cleanTitle, color = FlipText, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "${game.publisher} • ${game.genre} • ${game.releaseYear}",
                            color = FlipTextMuted,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BadgePill(
                                if (game.isBuilt) "NATIVE BUILD" else "DIRECT PLAY",
                                if (game.isBuilt) FlipPrimary else FlipSurfaceElevated,
                                if (game.isBuilt) Color.Black else FlipText
                            )
                            if (game.system.contains("DSi")) {
                                BadgePill("DSi-ENHANCED", FlipSurfaceVariant, FlipText)
                            }
                            BadgePill(game.gameCode, FlipBg, FlipTextMuted)
                        }
                    }
                }

                // Clean Metadata Grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(FlipBg)
                        .border(1.dp, FlipBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    MetaCol("SIZE", "${(game.sizeBytes / (1024 * 1024)).coerceAtLeast(1)} MB")
                    MetaCol("SHADER", if (game.profile.shadersEnabled) game.profile.shaderProfile.replace('_', ' ') else "OFF")
                    MetaCol("BATTERY", game.profile.batteryMode.label)
                    MetaCol("LAYOUT", game.profile.defaultLayout.label.substringBefore(" "))
                }

                // Primary Pure-White Play Action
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
                    Text(
                        if (game.isBuilt) "PLAY NATIVE BUILD" else "LAUNCH GAME",
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.0.sp,
                        fontSize = 14.sp
                    )
                }

                // Secondary Actions
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            selectedSupportedGame = null
                            onOpenBuild(game)
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(if (game.isBuilt) Icons.Default.Inventory2 else Icons.Default.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (game.isBuilt) "Manage Build" else "Make Build", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                        Text("Game Config", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
            title = { Text("NOT SUPPORTED YET", color = FlipText, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp, fontSize = 16.sp) },
            text = {
                Text(
                    "${game.cleanTitle} (${game.gameCode}) does not have a verified Flip Native profile yet. Share your logs to request support.",
                    color = FlipTextMuted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedUnsupportedGame = null
                    onShareLogs()
                }) { Text("Share Info", color = FlipPrimary, fontWeight = FontWeight.Bold) }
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
private fun MonoIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(FlipSurface)
            .border(1.dp, FlipBorder, RoundedCornerShape(11.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = desc, tint = FlipText, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun MetaCol(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, color = FlipTextDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        Spacer(Modifier.height(2.dp))
        Text(value, color = FlipText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SupportedMonoTile(
    game: GameEntry,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(FlipSurface)
            .border(1.dp, FlipBorder, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BadgePill(
                if (game.system.contains("DSi")) "DSi" else "DS",
                FlipBg,
                FlipTextMuted
            )
            BadgePill(
                if (game.isBuilt) "BUILT" else "DIRECT",
                if (game.isBuilt) FlipPrimary else FlipSurfaceElevated,
                if (game.isBuilt) Color.Black else FlipTextMuted
            )
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(FlipBg)
                .border(1.dp, FlipBorderStrong, RoundedCornerShape(16.dp)),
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
                Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(32.dp))
            }
        }

        Spacer(Modifier.height(12.dp))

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

        Spacer(Modifier.height(4.dp))

        Text(
            text = "${game.genre} • ${game.releaseYear}",
            color = FlipTextDim,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun UnsupportedMonoTile(
    game: GameEntry,
    onClick: () -> Unit
) {
    val grayMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(FlipUnsupportedBg)
            .border(1.dp, FlipUnsupportedBorder, RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = FlipTextDim, modifier = Modifier.size(13.dp))
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
                .border(1.dp, FlipUnsupportedBorder, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (game.icon != null) {
                Image(
                    bitmap = game.icon.asImageBitmap(),
                    contentDescription = null,
                    filterQuality = FilterQuality.None,
                    colorFilter = ColorFilter.colorMatrix(grayMatrix),
                    modifier = Modifier.fillMaxSize().padding(10.dp).alpha(0.14f)
                )
            }
            Icon(Icons.Default.Block, contentDescription = null, tint = Color(0xFF27272A), modifier = Modifier.size(26.dp))
        }

        Spacer(Modifier.height(12.dp))

        Text(
            text = game.cleanTitle,
            color = FlipTextDim,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF0E0E11))
                .border(1.dp, Color(0xFF1F1F24), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                "NOT SUPPORTED YET",
                color = FlipTextDim,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
        }
    }
}

@Composable
fun BadgePill(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(text, color = fg, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}
