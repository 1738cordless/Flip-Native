package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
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
import com.flipnative.app.data.BuildManager
import com.flipnative.app.data.BuildProgress
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String) {
    ALL("All"),
    SUPPORTED("Supported"),
    BUILT("Built"),
    DSI("DSi")
}

@Composable
fun LibraryScreen(
    games: List<GameEntry>,
    isScanning: Boolean,
    settings: AppSettings,
    buildManager: BuildManager,
    onPickRomFolder: () -> Unit,
    onBuildChanged: () -> Unit,
    onPlayGame: (GameEntry) -> Unit,
    onOpenProfile: (GameEntry) -> Unit,
    onReportError: (String, String) -> Unit
) {
    val c = FlipColors.current
    var search by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var popupGame by remember { mutableStateOf<GameEntry?>(null) }
    var unsupportedGame by remember { mutableStateOf<GameEntry?>(null) }

    LaunchedEffect(searchActive) {
        if (searchActive) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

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

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp)
        ) {
            // Compact Filter + Click-to-Search Row (pressing Down NEVER opens keyboard unless Search is clicked!)
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (searchActive) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Type to search...", color = c.textDim, fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(16.dp)) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    search = ""
                                    searchActive = false
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close Search", tint = c.textMuted, modifier = Modifier.size(14.dp))
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .focusRequester(searchFocusRequester),
                        textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.primary,
                            unfocusedBorderColor = c.border,
                            focusedContainerColor = c.surface,
                            unfocusedContainerColor = c.surface,
                            focusedTextColor = c.text,
                            unfocusedTextColor = c.text
                        )
                    )
                } else {
                    var searchFocused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface)
                            .flipFocusOutline(focused = searchFocused, cornerRadius = 10.dp)
                            .onFocusChanged { searchFocused = it.isFocused }
                            .focusable()
                            .clickable { searchActive = true }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Search", tint = c.textMuted, modifier = Modifier.size(15.dp))
                        Text(
                            text = if (search.isBlank()) "Search" else search,
                            color = if (search.isBlank()) c.textDim else c.text,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(LibraryFilter.entries) { f ->
                        val selected = filter == f
                        var focused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) c.primary else c.surface)
                                .flipFocusOutline(focused = focused, cornerRadius = 9.dp, unfocusedColor = if (selected) c.primary else c.border)
                                .onFocusChanged { focused = it.isFocused }
                                .focusable()
                                .clickable { filter = f }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                f.label,
                                color = if (selected) c.onPrimary else c.textMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Main Compact Game Case Grid (sees WAY more games on screen!)
            if (isScanning) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                        Text("LOADING LIBRARY", color = c.textMuted, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (games.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 380.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(c.surface)
                            .border(1.dp, c.border, RoundedCornerShape(18.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = c.primary, modifier = Modifier.size(32.dp))
                        Text("NO GAMES YET", color = c.text, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, fontSize = 14.sp)
                        Text("Pick your .nds folder to load your games.", color = c.textMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
                        Button(onClick = onPickRomFolder, shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Select Folder", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 108.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { game ->
                        if (game.isSupported) {
                            CompactGameCase(
                                game = game,
                                onClick = {
                                    // If app-wide OR per-game direct launch is active AND already ready, open quick popup or launch
                                    popupGame = game
                                }
                            )
                        } else {
                            UnsupportedGameCase(
                                game = game,
                                onClick = { unsupportedGame = game }
                            )
                        }
                    }
                }
            }
        }

        // Centered Floating Game Popup (Zero Scrolling — Clean Metadata + Direct Play / Inline Build!)
        AnimatedVisibility(
            visible = popupGame != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120))
        ) {
            popupGame?.let { game ->
                FloatingGamePopup(
                    game = game,
                    alwaysDirectLaunch = settings.alwaysDirectLaunch,
                    buildManager = buildManager,
                    onDismiss = { popupGame = null },
                    onPlay = {
                        popupGame = null
                        onPlayGame(game)
                    },
                    onOpenProfile = {
                        popupGame = null
                        onOpenProfile(game)
                    },
                    onBuildSuccess = {
                        onBuildChanged()
                    },
                    onBuildError = { err ->
                        popupGame = null
                        onReportError("Build Failed", "Could not compile ${game.cleanTitle}: $err")
                    }
                )
            }
        }

        // Unsupported Game Compact Dialog
        unsupportedGame?.let { game ->
            AlertDialog(
                onDismissRequest = { unsupportedGame = null },
                containerColor = c.surface,
                shape = RoundedCornerShape(18.dp),
                icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = c.textMuted) },
                title = { Text("Not Supported Yet", color = c.text, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = {
                    Text(
                        "${game.cleanTitle} (${game.gameCode}) is not profiled yet.",
                        color = c.textMuted,
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { unsupportedGame = null }) {
                        Text("Close", color = c.primary, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    }
}

/**
 * Clean minimal DS Game Case:
 * Pure icon centered inside a sleek monochrome case with the clean title sitting right on the bottom lip.
 */
@Composable
private fun CompactGameCase(
    game: GameEntry,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "caseFocusScale"
    )

    Column(
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
            .aspectRatio(0.84f)
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .flipFocusOutline(focused = focused, cornerRadius = 14.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        // Upper Artwork Well (Pure Icon — zero clutter!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(if (c.isDark) Color(0xFF070709) else Color(0xFFF1F1F4)),
            contentAlignment = Alignment.Center
        ) {
            if (game.icon != null) {
                Image(
                    bitmap = game.icon.asImageBitmap(),
                    contentDescription = game.cleanTitle,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.size(56.dp)
                )
            } else {
                Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(30.dp))
            }
        }

        // Bottom Lip Title Plate
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surface)
                .border(0.5.dp, c.border.copy(alpha = 0.6f))
                .padding(horizontal = 7.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = game.cleanTitle,
                color = c.text,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                lineHeight = 13.sp
            )
        }
    }
}

@Composable
private fun UnsupportedGameCase(
    game: GameEntry,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    val grayMatrix = remember { ColorMatrix().apply { setToSaturation(0f) } }
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.84f)
            .clip(RoundedCornerShape(14.dp))
            .background(c.unsupportedBg)
            .flipFocusOutline(focused = focused, cornerRadius = 14.dp, unfocusedColor = c.unsupportedBorder)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (game.icon != null) {
                Image(
                    bitmap = game.icon.asImageBitmap(),
                    contentDescription = null,
                    filterQuality = FilterQuality.None,
                    colorFilter = ColorFilter.colorMatrix(grayMatrix),
                    modifier = Modifier.size(50.dp).alpha(0.14f)
                )
            }
            Icon(Icons.Default.Lock, contentDescription = null, tint = Color(0xFF3F3F46), modifier = Modifier.size(20.dp))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0A0A0D))
                .padding(horizontal = 6.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Not Supported Yet",
                color = Color(0xFF71717A),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun FloatingGamePopup(
    game: GameEntry,
    alwaysDirectLaunch: Boolean,
    buildManager: BuildManager,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onOpenProfile: () -> Unit,
    onBuildSuccess: () -> Unit,
    onBuildError: (String) -> Unit
) {
    val c = FlipColors.current
    val scope = rememberCoroutineScope()
    var removeOriginal by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(false) }
    var buildProgress by remember { mutableStateOf<BuildProgress?>(null) }
    var justBuilt by remember { mutableStateOf(game.isBuilt) }

    val primaryFocusRequester = remember { FocusRequester() }
    val directPreferred = alwaysDirectLaunch || game.profile.directLaunchFromRom

    // Controller B / Back closes the popup cleanly instead of exiting the app
    BackHandler(enabled = !building) {
        onDismiss()
    }

    // Automatically move controller focus straight onto the primary popup button on open
    LaunchedEffect(game.id) {
        runCatching { primaryFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { if (!building) onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = true,
            enter = scaleIn(initialScale = 0.92f, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy)) + fadeIn(tween(150)),
            exit = scaleOut(targetScale = 0.94f) + fadeOut(tween(110))
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(22.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header: Icon + Clean Title + Metadata
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.bg)
                            .border(1.dp, c.border, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (game.icon != null) {
                            Image(
                                bitmap = game.icon.asImageBitmap(),
                                contentDescription = null,
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.size(44.dp)
                            )
                        } else {
                            Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = c.primary, modifier = Modifier.size(26.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(game.cleanTitle, color = c.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${game.publisher} • ${game.genre} • ${game.releaseYear}",
                            color = c.textMuted,
                            fontSize = 11.sp
                        )
                    }
                }

                // Compact Metadata Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg)
                        .border(1.dp, c.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PopupMeta("SYSTEM", if (game.system.contains("DSi")) "DSi" else "DS")
                    PopupMeta("SIZE", "${(game.sizeBytes / (1024 * 1024)).coerceAtLeast(1)} MB")
                    PopupMeta("CODE", game.gameCode)
                    PopupMeta("STATUS", if (justBuilt) "BUILT" else "ROM")
                }

                // Inline Build Progress (no screen navigation or scrolling!)
                if (building && buildProgress != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { buildProgress!!.progress },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = c.primary,
                            trackColor = c.surfaceVariant
                        )
                        Text(buildProgress!!.stage, color = c.textMuted, fontSize = 11.sp)
                    }
                } else {
                    // If game isn't built yet and user wants to build, show clean optional remove-source toggle (controller focusable!)
                    if (!justBuilt && !game.sourceUri.isNullOrBlank()) {
                        var checkFocused by remember { mutableStateOf(false) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .flipFocusOutline(focused = checkFocused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
                                .onFocusChanged { checkFocused = it.isFocused }
                                .focusable()
                                .clickable { removeOriginal = !removeOriginal }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Checkbox(checked = removeOriginal, onCheckedChange = { removeOriginal = it })
                            Text("Remove original .nds after verified build", color = c.textMuted, fontSize = 11.sp)
                        }
                    }

                    // Primary & Secondary Action Buttons (full D-pad/controller focus + swirl outline!)
                    var primaryFocused by remember { mutableStateOf(false) }
                    if (justBuilt || directPreferred) {
                        Button(
                            onClick = onPlay,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .focusRequester(primaryFocusRequester)
                                .flipFocusOutline(focused = primaryFocused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                                .onFocusChanged { primaryFocused = it.isFocused },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (justBuilt) "PLAY BUILD" else "LAUNCH FROM ROM", fontWeight = FontWeight.Black, letterSpacing = 0.8.sp, fontSize = 13.sp)
                        }
                    } else {
                        Button(
                            onClick = {
                                building = true
                                scope.launch {
                                    val res = buildManager.compileNativeBuild(game, removeOriginal) { p ->
                                        buildProgress = p
                                    }
                                    building = false
                                    if (res.success) {
                                        justBuilt = true
                                        onBuildSuccess()
                                    } else {
                                        onBuildError(res.error ?: "Unknown error")
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .focusRequester(primaryFocusRequester)
                                .flipFocusOutline(focused = primaryFocused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                                .onFocusChanged { primaryFocused = it.isFocused },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("MAKE NATIVE BUILD", fontWeight = FontWeight.Black, letterSpacing = 0.8.sp, fontSize = 13.sp)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        var leftBtnFocused by remember { mutableStateOf(false) }
                        var rightBtnFocused by remember { mutableStateOf(false) }

                        if (!justBuilt && !directPreferred) {
                            OutlinedButton(
                                onClick = onPlay,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .flipFocusOutline(focused = leftBtnFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                                    .onFocusChanged { leftBtnFocused = it.isFocused },
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text("Direct Play", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else if (!justBuilt) {
                            OutlinedButton(
                                onClick = {
                                    building = true
                                    scope.launch {
                                        val res = buildManager.compileNativeBuild(game, removeOriginal) { p -> buildProgress = p }
                                        building = false
                                        if (res.success) {
                                            justBuilt = true
                                            onBuildSuccess()
                                        } else {
                                            onBuildError(res.error ?: "Unknown error")
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .flipFocusOutline(focused = leftBtnFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                                    .onFocusChanged { leftBtnFocused = it.isFocused },
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text("Make Build", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    if (buildManager.deleteBuild(game)) {
                                        justBuilt = false
                                        onBuildSuccess()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp)
                                    .flipFocusOutline(focused = leftBtnFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                                    .onFocusChanged { leftBtnFocused = it.isFocused },
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text("Delete Build", fontSize = 12.sp, color = c.danger)
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenProfile,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .flipFocusOutline(focused = rightBtnFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                                .onFocusChanged { rightBtnFocused = it.isFocused },
                            shape = RoundedCornerShape(11.dp)
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Config", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PopupMeta(label: String, value: String) {
    val c = FlipColors.current
    Column {
        Text(label, color = c.textDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
        Text(value, color = c.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}
