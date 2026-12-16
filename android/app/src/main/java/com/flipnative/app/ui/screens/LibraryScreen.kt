package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import com.flipnative.app.data.BuildManager
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.components.DsCartridgeCover
import com.flipnative.app.ui.components.EmptyDsCartridgeGlyph
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import com.flipnative.app.ui.theme.LocalFlipReduceMotion
import kotlinx.coroutines.delay

enum class LibraryFilter(val label: String) {
    ALL("All"),
    SUPPORTED("Supported"),
    BUILT("Built"),
    DSI("DSi")
}

private fun LibraryFilter.matches(game: GameEntry): Boolean = when (this) {
    LibraryFilter.ALL -> true
    LibraryFilter.SUPPORTED -> game.isSupported
    LibraryFilter.BUILT -> game.isSupported && game.isBuilt
    LibraryFilter.DSI -> game.isSupported && game.system.contains("DSi", ignoreCase = true)
}

@Composable
fun LibraryScreen(
    games: List<GameEntry>,
    isScanning: Boolean,
    settings: AppSettings,
    buildManager: BuildManager,
    onPickRomFolder: () -> Unit,
    onRescan: () -> Unit,
    onBuildChanged: () -> Unit,
    onPlayGame: (GameEntry) -> Unit,
    onOpenProfile: (GameEntry) -> Unit,
    onReportError: (String, String) -> Unit,
    onDeleteSelected: (List<GameEntry>, Boolean, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    onDeleteSavesFor: (GameEntry) -> Unit = {},
    onDeleteNdsFor: (GameEntry) -> Unit = {},
    onUpdateGameProfile: (GameEntry, com.flipnative.app.model.GameProfile) -> Unit = { _, _ -> },
    onPopupActiveChanged: (Boolean) -> Unit = {},
    gameStorageInfo: (GameEntry) -> Pair<Long, Int> = { 0L to 0 }
) {
    val c = FlipColors.current
    var search by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var popupGame by remember { mutableStateOf<GameEntry?>(null) }
    androidx.compose.runtime.LaunchedEffect(popupGame != null) { onPopupActiveChanged(popupGame != null) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onPopupActiveChanged(false) }
    }
    var unsupportedGame by remember { mutableStateOf<GameEntry?>(null) }
    var manageMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteBuilds by remember { mutableStateOf(true) }
    var deleteNds by remember { mutableStateOf(false) }
    var deleteSaves by remember { mutableStateOf(false) }
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var restoreFocusGameId by remember { mutableStateOf<String?>(null) }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Keep the focused cartridge fully inside the viewport with a clean bottom margin,
    // so D-pad navigation never leaves the focused cartridge clipped by the screen edge.
    fun ensureCardFullyVisible(index: Int) {
        scope.launch {
            withFrameNanos { }
            val margin = with(density) { 40.dp.toPx() }
            var info = gridState.layoutInfo
            var item = info.visibleItemsInfo.firstOrNull { it.index == index }
            if (item == null) {
                gridState.scrollToItem(index.coerceAtLeast(0))
                withFrameNanos { }
                info = gridState.layoutInfo
                item = info.visibleItemsInfo.firstOrNull { it.index == index }
            }
            val current = item ?: return@launch
            val itemTop = current.offset.y.toFloat()
            val itemBottom = itemTop + current.size.height.toFloat()
            val bottomOverflow = itemBottom - (info.viewportEndOffset.toFloat() - margin)
            val topOverflow = (info.viewportStartOffset.toFloat() + margin) - itemTop
            if (bottomOverflow > 0f) {
                gridState.animateScrollBy(bottomOverflow, tween(180))
            } else if (topOverflow > 0f) {
                gridState.animateScrollBy(-topOverflow, tween(180))
            }
        }
    }

    // When the game menu closes (Back / controller B), return focus to the exact cover that opened it
    LaunchedEffect(popupGame, unsupportedGame) {
        if (popupGame == null && unsupportedGame == null && restoreFocusGameId != null) {
            val targetId = restoreFocusGameId
            delay(220)
            cardFocusRequesters[targetId]?.let { req ->
                runCatching { req.requestFocus() }
            }
            restoreFocusGameId = null
        }
    }

    // DSi chip only appears when the library actually contains DSi titles
    val dsiAvailable = remember(games) {
        games.any { it.isSupported && it.system.contains("DSi", ignoreCase = true) }
    }
    val visibleFilters = remember(dsiAvailable) {
        LibraryFilter.entries.filter { it != LibraryFilter.DSI || dsiAvailable }
    }
    LaunchedEffect(dsiAvailable) {
        if (!dsiAvailable && filter == LibraryFilter.DSI) filter = LibraryFilter.ALL
    }

    // Controller B / system back closes the search keyboard overlay (keeps the typed query)
    BackHandler(enabled = searchActive) {
        searchActive = false
    }

    val filtered = remember(games, search, filter) {
        games.filter { g ->
            val matchesQuery = search.isBlank() ||
                g.cleanTitle.contains(search, ignoreCase = true) ||
                g.genre.contains(search, ignoreCase = true) ||
                g.publisher.contains(search, ignoreCase = true) ||
                g.gameCode.contains(search, ignoreCase = true)
            filter.matches(g) && matchesQuery
        }
    }

    // Primary action: auto-direct games launch immediately; the menu only opens for games
    // without a build/direct preference, or when the user presses Y / long-presses a cover.
    fun openGame(game: GameEntry) {
        if (!game.isSupported) {
            restoreFocusGameId = game.id
            unsupportedGame = game
        } else if (game.isBuilt || settings.alwaysDirectLaunch || game.profile.directLaunchFromRom) {
            onPlayGame(game)
        } else {
            restoreFocusGameId = game.id
            popupGame = game
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp)
        ) {
            // Click / A opens the custom search keyboard overlay (D-pad focus never opens it)
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                var searchFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .flipFocusOutline(focused = searchFocused, cornerRadius = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface)
                        .onFocusChanged { searchFocused = it.isFocused }
                        .flipControllerConfirm { searchActive = true }
                        .focusable()
                        .clickable(onClickLabel = "Open search keyboard") { searchActive = true }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = "Search",
                        tint = c.textMuted,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (search.isBlank()) "Search games" else search,
                        color = if (search.isBlank()) c.textDim else c.text,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (search.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(c.surfaceElevated)
                                .clickable { search = "" },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = c.textMuted,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
                // Shuffle: launch a random game from the current filtered results
                var shuffleFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .flipFocusOutline(focused = shuffleFocused, cornerRadius = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface)
                        .onFocusChanged { shuffleFocused = it.isFocused }
                        .flipControllerConfirm { filtered.randomOrNull()?.let { openGame(it) } }
                        .focusable()
                        .clickable(onClickLabel = "Play a random game") { filtered.randomOrNull()?.let { openGame(it) } },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = "Random game", tint = c.text, modifier = Modifier.size(16.dp))
                }
            }

            // Filter row: rescan button on the far left, then filter chips, then result count
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                var refreshFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .size(31.dp)
                        .flipFocusOutline(focused = refreshFocused, cornerRadius = 10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface)
                        .onFocusChanged { refreshFocused = it.isFocused }
                        .flipControllerConfirm { onRescan() }
                        .focusable()
                        .clickable(onClickLabel = "Rescan library") { onRescan() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Rescan library",
                        tint = if (isScanning) c.textDim else c.text,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                var manageFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .size(31.dp)
                        .flipFocusOutline(focused = manageFocused, cornerRadius = 10.dp, unfocusedColor = if (manageMode) c.primary else c.border)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (manageMode) c.primary else c.surface)
                        .onFocusChanged { manageFocused = it.isFocused }
                        .flipControllerConfirm {
                            manageMode = !manageMode
                            if (!manageMode) selectedIds.clear()
                        }
                        .focusable()
                        .clickable(onClickLabel = if (manageMode) "Exit selection" else "Select games to delete") {
                            manageMode = !manageMode
                            if (!manageMode) selectedIds.clear()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (manageMode) Icons.Default.Check else Icons.Default.Delete,
                        contentDescription = if (manageMode) "Done selecting" else "Select games to delete",
                        tint = if (manageMode) c.onPrimary else c.text,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(visibleFilters) { f ->
                        val selected = filter == f
                        val count = games.count { f.matches(it) }
                        var focused by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .flipFocusOutline(
                                    focused = focused,
                                    cornerRadius = 10.dp,
                                    unfocusedColor = if (selected) c.primary else c.border
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) c.primary else c.surface)
                                .onFocusChanged { focused = it.isFocused }
                                .flipControllerConfirm { filter = f }
                                .focusable()
                                .clickable { filter = f }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = f.label,
                                color = if (selected) c.onPrimary else c.textMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = count.toString(),
                                color = if (selected) c.onPrimary.copy(alpha = 0.62f) else c.textDim,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isScanning) "SCANNING…" else "${filtered.size} TITLES",
                    color = c.textDim,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1
                )
            }

            when {
                games.isEmpty() && isScanning -> LibraryLoadingState()

                games.isEmpty() -> LibraryEmptyState(onPickRomFolder = onPickRomFolder)

                filtered.isEmpty() -> LibraryNoMatchesState(
                    onClear = {
                        search = ""
                        filter = LibraryFilter.ALL
                    }
                )

                else -> Column(modifier = Modifier.fillMaxSize()) {
                    // Jump Back In: the two most recently played games are pinned to the start of the
                    // same cartridge grid — no separate shelf, no extra vertical space, and each game
                    // appears exactly once in the list.
                    val recentEntries = if (settings.showRecentShelf && !manageMode && search.isBlank() && filter == LibraryFilter.ALL) {
                        settings.recentGames
                            .distinctBy { it.trim().uppercase() }
                            .mapNotNull { code ->
                                games.firstOrNull { it.gameCode.equals(code, ignoreCase = true) && it.isSupported }
                            }
                            .distinctBy { it.id }
                            .take(2)
                    } else emptyList()
                    val recentIds = recentEntries.map { it.id }.toSet()
                    val displayedGames = recentEntries + filtered.filterNot { it.id in recentIds }
                    val jumpBackCount = recentEntries.size
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        state = gridState,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 40.dp, bottom = if (manageMode) 150.dp else 110.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                    itemsIndexed(displayedGames, key = { _, game -> game.id }) { index, game ->
                        val requester = cardFocusRequesters.getOrPut(game.id) { FocusRequester() }
                        val isSelected = selectedIds.contains(game.id)
                        var itemActive by remember(game.id) { mutableStateOf(false) }
                        Box(modifier = Modifier.zIndex(if (itemActive) 10f else 0f)) {
                            LibraryCartridge(
                                game = game,
                                focusRequester = requester,
                                selected = manageMode && isSelected,
                                manageMode = manageMode,
                                tiltSide = if (index % 2 == 0) -1f else 1f,
                                onActiveChanged = { itemActive = it },
                                onFocused = { ensureCardFullyVisible(index) },
                                onClick = {
                                    if (manageMode) {
                                        if (selectedIds.contains(game.id)) selectedIds.remove(game.id) else selectedIds.add(game.id)
                                    } else {
                                        openGame(game)
                                    }
                                },
                                onMenu = {
                                    if (!manageMode) {
                                        restoreFocusGameId = game.id
                                        if (game.isSupported) popupGame = game else unsupportedGame = game
                                    }
                                }
                            )
                            if (!manageMode && index < jumpBackCount) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 2.dp)
                                        .zIndex(2f)
                                        .clip(RoundedCornerShape(50))
                                        .background(c.primary.copy(alpha = 0.94f))
                                        .border(1.dp, c.onPrimary.copy(alpha = 0.18f), RoundedCornerShape(50))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        "JUMP BACK IN",
                                        color = c.onPrimary,
                                        fontSize = 7.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.5.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (manageMode) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(20.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(if (isSelected) c.primary else c.surface)
                                        .border(1.dp, if (isSelected) c.primary else c.borderStrong, androidx.compose.foundation.shape.CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) Icon(Icons.Default.Check, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                    }
                }
            }
        }

        // Floating custom search keyboard: just the hovering search bar + keyboard.
        // Results appear in the library grid once the user presses DONE / closes the keyboard.
        AnimatedVisibility(
            visible = searchActive,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(130))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB0000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { searchActive = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                AnimatedVisibility(
                    visible = searchActive,
                    enter = slideInVertically(animationSpec = tween(220)) { it / 3 } + fadeIn(tween(180)),
                    exit = slideOutVertically(animationSpec = tween(150)) { it / 4 } + fadeOut(tween(120))
                ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Hovering search bar above the keyboard
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = c.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = search.ifBlank { "Search games, genre, publisher…" },
                            color = if (search.isBlank()) c.textDim else c.text,
                            fontSize = 15.sp,
                            fontWeight = if (search.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (search.isNotEmpty()) {
                            IconButton(
                                onClick = { search = "" },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Clear search",
                                    tint = c.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // Keyboard panel
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong, RoundedCornerShape(22.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(8.dp)
                    ) {
                        FlipKeyboard(
                            onKey = { search += it },
                            onBackspace = { search = search.dropLast(1) },
                            onDone = { searchActive = false },
                            doneLabel = "SEARCH"
                        )
                    }
                }
                }
            }
        }

        // Manage / batch delete bar
        if (manageMode) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 14.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.surfaceElevated)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("${selectedIds.size} selected", color = c.text, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        if (selectedIds.size == filtered.size) selectedIds.clear()
                        else { selectedIds.clear(); selectedIds.addAll(filtered.map { it.id }) }
                    },
                    shape = RoundedCornerShape(10.dp)
                ) { Text(if (selectedIds.size == filtered.size && filtered.isNotEmpty()) "Clear" else "Select All", fontSize = 10.sp) }
                OutlinedButton(onClick = { manageMode = false; selectedIds.clear() }, shape = RoundedCornerShape(10.dp)) {
                    Text("Cancel", fontSize = 10.sp)
                }
                Button(
                    onClick = {
                        deleteBuilds = selectedIds.any { id -> filtered.firstOrNull { it.id == id }?.isBuilt == true }
                        deleteNds = false
                        deleteSaves = false
                        showDeleteDialog = true
                    },
                    enabled = selectedIds.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("Delete", fontSize = 10.sp, fontWeight = FontWeight.Black) }
            }
        }

        if (showDeleteDialog) {
            val chosen = filtered.filter { selectedIds.contains(it.id) }
            val hasBuilds = chosen.any { it.isBuilt }
            val hasNds = chosen.any { !it.sourceUri.isNullOrBlank() }
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                containerColor = c.surface,
                shape = RoundedCornerShape(20.dp),
                title = { Text("Delete ${chosen.size} selected game(s)", color = c.text, fontWeight = FontWeight.Black, fontSize = 16.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Choose exactly what to remove. Nothing else is touched.", color = c.textMuted, fontSize = 11.sp)
                        if (hasBuilds) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = deleteBuilds, onCheckedChange = { deleteBuilds = it })
                                Text("Native builds for selected games", color = c.text, fontSize = 12.sp)
                            }
                        }
                        if (hasNds) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = deleteNds, onCheckedChange = { deleteNds = it })
                                Text("Original .nds files in your ROM folder", color = c.text, fontSize = 12.sp)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = deleteSaves, onCheckedChange = { deleteSaves = it })
                            Text("Battery saves & save states", color = c.text, fontSize = 12.sp)
                        }
                        if ((!hasBuilds || !deleteBuilds) && (!hasNds || !deleteNds) && !deleteSaves) {
                            Text("Select at least one option.", color = c.danger, fontSize = 10.5.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = (hasBuilds && deleteBuilds) || (hasNds && deleteNds) || deleteSaves,
                        onClick = {
                            showDeleteDialog = false
                            onDeleteSelected(chosen, deleteBuilds, deleteNds, deleteSaves)
                            manageMode = false
                            selectedIds.clear()
                        }
                    ) { Text("Delete", color = if ((hasBuilds && deleteBuilds) || (hasNds && deleteNds) || deleteSaves) c.danger else c.danger.copy(alpha = 0.35f), fontWeight = FontWeight.Black, fontSize = 12.sp) }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel", color = c.textMuted) }
                }
            )
        }

        // Centered floating game popup (no scrolling — cartridge hero, metadata, direct play / inline build)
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
                        restoreFocusGameId = null
                        popupGame = null
                        onPlayGame(game)
                    },
                    onOpenProfile = {
                        restoreFocusGameId = null
                        popupGame = null
                        onOpenProfile(game)
                    },
                    onBuildSuccess = {
                        onBuildChanged()
                    },
                    onBuildError = { err ->
                        popupGame = null
                        onReportError("Build Failed", "Could not compile ${game.cleanTitle}: $err")
                    },
                    onUpdateProfile = { updated -> onUpdateGameProfile(game, updated) },
                    onDeleteSaves = { onDeleteSavesFor(game) },
                    onDeleteNds = { onDeleteNdsFor(game) },
                    getStorageInfo = { gameStorageInfo(game) }
                )
            }
        }

        // Unsupported game explanation dialog
        unsupportedGame?.let { game ->
            AlertDialog(
                onDismissRequest = { unsupportedGame = null },
                containerColor = c.surface,
                shape = RoundedCornerShape(20.dp),
                icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = c.textMuted) },
                title = {
                    Text(
                        game.cleanTitle,
                        color = c.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center
                    )
                },
                text = {
                    Text(
                        "${game.gameCode} is not profiled yet. It will unlock for Direct Play and Native Build once a tuned profile is available.",
                        color = c.textMuted,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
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

@Composable
private fun LibraryLoadingState() {
    val c = FlipColors.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            CircularProgressIndicator(
                color = c.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
            Text(
                "LOADING LIBRARY",
                color = c.textMuted,
                fontSize = 10.sp,
                letterSpacing = 1.4.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun LibraryEmptyState(onPickRomFolder: () -> Unit) {
    val c = FlipColors.current
    var ctaFocused by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(20.dp))
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EmptyDsCartridgeGlyph(width = 64.dp)
            Text(
                "NO GAMES YET",
                color = c.text,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.2.sp,
                fontSize = 14.sp
            )
            Text(
                "Pick the folder that holds your .nds files and they'll appear here as DS cartridges.",
                color = c.textMuted,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
                lineHeight = 15.sp
            )
            Button(
                onClick = onPickRomFolder,
                shape = RoundedCornerShape(11.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(40.dp)
                    .flipFocusOutline(focused = ctaFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                    .onFocusChanged { ctaFocused = it.isFocused }
                    .flipControllerConfirm { onPickRomFolder() }
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("Select Folder", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun LibraryNoMatchesState(onClear: () -> Unit) {
    val c = FlipColors.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(24.dp)
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(28.dp))
            Text("No games match", color = c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                "Try a different search or clear the active filter.",
                color = c.textMuted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            var clearFocused by remember { mutableStateOf(false) }
            OutlinedButton(
                onClick = onClear,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .flipFocusOutline(focused = clearFocused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
                    .onFocusChanged { clearFocused = it.isFocused }
                    .flipControllerConfirm { onClear() }
            ) {
                Text("Clear Filters", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun mixShelfColors(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t
)

/**
 * Cinematic "Continue Playing" strip: taller gradient cards with a crisp cartridge cover on a
 * soft accent glow, a clean two-line title, BUILT/ROM status and a tappable CONTINUE pill.
 */
@Composable
private fun RecentShelf(entries: List<GameEntry>, onPick: (GameEntry) -> Unit) {
    val c = FlipColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Brush.verticalGradient(listOf(c.primary, c.primary.copy(alpha = 0.35f))))
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "JUMP BACK IN",
                color = c.text,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.2.sp,
                maxLines = 1
            )
            Spacer(Modifier.width(7.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(c.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "${entries.size} RECENT",
                    color = c.primary,
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp,
                    maxLines = 1
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "PICK UP WHERE YOU LEFT OFF",
                color = c.textDim,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(4.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(entries, key = { it.id }) { game ->
                RecentShelfCard(game = game, onPick = { onPick(game) })
            }
        }
    }
}

@Composable
private fun RecentShelfCard(game: GameEntry, onPick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "recentCardScale"
    )
    val glowStrength by animateFloatAsState(
        targetValue = if (focused) 1f else 0.5f,
        animationSpec = tween(180),
        label = "recentCardGlow"
    )
    val cardTop by animateColorAsState(
        targetValue = if (focused) mixShelfColors(c.surfaceElevated, c.primary, 0.12f) else c.surfaceElevated,
        animationSpec = tween(170),
        label = "recentCardTop"
    )
    val cardBottom by animateColorAsState(
        targetValue = if (focused) mixShelfColors(c.surface, c.primary, 0.2f) else c.surface,
        animationSpec = tween(170),
        label = "recentCardBottom"
    )
    val edge by animateColorAsState(
        targetValue = if (focused) c.primary.copy(alpha = 0.72f) else c.borderStrong.copy(alpha = 0.5f),
        animationSpec = tween(170),
        label = "recentCardEdge"
    )
    Box(
        modifier = Modifier
            .width(212.dp)
            .height(78.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .flipFocusOutline(focused = focused, cornerRadius = 16.dp, unfocusedColor = Color.Transparent)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(cardTop, cardBottom)))
            .border(1.dp, edge, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm { onPick() }
            .focusable()
            .clickable(onClickLabel = "Continue ${game.cleanTitle}") { onPick() }
    ) {
        // Soft accent wash sweeping in from the cover side.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            c.primary.copy(alpha = 0.18f * glowStrength),
                            c.primary.copy(alpha = 0.04f * glowStrength),
                            Color.Transparent
                        )
                    )
                )
        )
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 52.dp, height = 62.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                c.primary.copy(alpha = 0.34f * glowStrength),
                                c.primary.copy(alpha = 0.08f * glowStrength),
                                Color.Transparent
                            )
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                DsCartridgeCover(
                    game = game,
                    focused = false,
                    unsupported = false,
                    modifier = Modifier.width(45.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = game.cleanTitle,
                    color = c.text,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 13.5.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(RoundedCornerShape(2.5.dp))
                            .background(if (game.isBuilt) c.primary else c.textMuted)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (game.isBuilt) "BUILT" else "ROM",
                        color = if (game.isBuilt) c.textMuted else c.textDim,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp,
                        maxLines = 1
                    )
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.primary.copy(alpha = 0.94f))
                            .padding(start = 6.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = c.onPrimary,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = "CONTINUE",
                            color = c.onPrimary,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryCartridge(
    game: GameEntry,
    focusRequester: FocusRequester? = null,
    selected: Boolean = false,
    manageMode: Boolean = false,
    tiltSide: Float = -1f,
    onActiveChanged: (Boolean) -> Unit = {},
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val reduceMotion = LocalFlipReduceMotion.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val active = (focused || hovered) && !manageMode && !reduceMotion
    LaunchedEffect(active) { onActiveChanged(active) }
    val scale by animateFloatAsState(
        targetValue = if (active) 1.065f else 1f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
        label = "cartridgeFocusScale"
    )
    val lift by animateFloatAsState(
        targetValue = if (active) -10f else 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
        label = "cartridgeLift"
    )
    val tiltX by animateFloatAsState(
        targetValue = if (active) 11f else 0f,
        animationSpec = tween(230),
        label = "cartridgeTiltX"
    )
    val tiltY by animateFloatAsState(
        targetValue = if (active) 4f * tiltSide else 0f,
        animationSpec = tween(230),
        label = "cartridgeTiltY"
    )
    val roll by animateFloatAsState(
        targetValue = if (active) 1.2f * tiltSide else 0f,
        animationSpec = tween(230),
        label = "cartridgeRoll"
    )
    val shadow by animateFloatAsState(
        targetValue = if (active) 14f else 4f,
        animationSpec = tween(190),
        label = "cartridgeShadow"
    )
    val density = LocalDensity.current.density

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(interaction)
            .semantics(mergeDescendants = true) {
                contentDescription = game.cleanTitle
            }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown &&
                    (ev.key == Key.Y || ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_Y)
                ) {
                    onMenu()
                    true
                } else {
                    false
                }
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipControllerConfirm(onClick = onClick)
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .focusable()
            .combinedClickable(
                onClickLabel = when {
                    manageMode -> if (selected) "Deselect ${game.cleanTitle}" else "Select ${game.cleanTitle}"
                    !game.isSupported -> "View unsupported game"
                    game.isBuilt || game.profile.directLaunchFromRom -> "Launch ${game.cleanTitle}"
                    else -> "Open ${game.cleanTitle}"
                },
                onLongClickLabel = "Open game menu",
                onLongClick = if (manageMode) null else onMenu,
                onClick = onClick
            )
    ) {
        DsCartridgeCover(
            game = game,
            focused = focused || selected,
            unsupported = !game.isSupported,
            modifier = Modifier
                .graphicsLayer {
                    translationY = lift * density
                    scaleX = scale
                    scaleY = scale
                    rotationX = tiltX
                    rotationY = tiltY
                    rotationZ = roll
                    cameraDistance = 11f * density
                    shadowElevation = shadow * density
                    shape = RoundedCornerShape(7.dp)
                    clip = false
                }
                .fillMaxWidth()
        )
    }
}
