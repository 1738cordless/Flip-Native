package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.GameEntry
import com.flipnative.app.model.GameProfile
import com.flipnative.app.model.LibrarySortMode
import com.flipnative.app.ui.components.DsCartridgeCover
import com.flipnative.app.ui.components.EmptyDsCartridgeGlyph
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import com.flipnative.app.ui.theme.LocalFlipReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String) {
    ALL("All"),
    FAVORITES("Favorites"),
    RECENT("Recent"),
    DS("DS"),
    DSI("DSi")
}

private fun LibraryFilter.matches(game: GameEntry, recentCodes: Set<String>): Boolean = when (this) {
    LibraryFilter.ALL -> true
    LibraryFilter.FAVORITES -> game.isFavorite
    LibraryFilter.RECENT -> game.lastPlayedMs > 0L || game.gameCode.uppercase() in recentCodes
    LibraryFilter.DS -> !game.system.contains("DSi", ignoreCase = true)
    LibraryFilter.DSI -> game.system.contains("DSi", ignoreCase = true)
}

@Composable
fun LibraryScreen(
    games: List<GameEntry>,
    isScanning: Boolean,
    settings: AppSettings,
    artworkRevision: Int,
    hasCustomProfile: (GameEntry) -> Boolean,
    hasLatestState: (GameEntry) -> Boolean,
    onPickRomFolder: () -> Unit,
    onRescan: () -> Unit,
    onCycleSort: () -> Unit,
    onPlayGame: (GameEntry, Boolean) -> Unit,
    onOpenProfile: (GameEntry) -> Unit,
    onToggleFavorite: (GameEntry) -> Unit,
    onRefreshArtwork: () -> Unit,
    onDeleteSelected: (List<GameEntry>, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onDeleteSavesFor: (GameEntry) -> Unit = {},
    onDeleteNdsFor: (GameEntry) -> Unit = {},
    onUpdateGameProfile: (GameEntry, GameProfile) -> Unit = { _, _ -> },
    onPopupActiveChanged: (Boolean) -> Unit = {},
    gameStorageInfo: (GameEntry) -> Pair<Long, Int> = { 0L to 0 }
) {
    val c = FlipColors.current
    var search by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var popupGameId by remember { mutableStateOf<String?>(null) }
    var focusedGame by remember { mutableStateOf<GameEntry?>(null) }
    val popupGame = remember(popupGameId, games) {
        popupGameId?.let { id -> games.firstOrNull { it.id == id } }
    }

    LaunchedEffect(popupGame != null) { onPopupActiveChanged(popupGame != null) }
    DisposableEffect(Unit) { onDispose { onPopupActiveChanged(false) } }

    var manageMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteNds by remember { mutableStateOf(false) }
    var deleteSaves by remember { mutableStateOf(true) }

    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var restoreFocusGameId by remember { mutableStateOf<String?>(null) }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    fun ensureCardFullyVisible(index: Int) {
        scope.launch {
            withFrameNanos { }
            val margin = with(density) { 48.dp.toPx() }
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
                gridState.animateScrollBy(bottomOverflow, tween(170))
            } else if (topOverflow > 0f) {
                gridState.animateScrollBy(-topOverflow, tween(170))
            }
        }
    }

    LaunchedEffect(popupGame) {
        if (popupGame == null && restoreFocusGameId != null) {
            val targetId = restoreFocusGameId
            delay(200)
            cardFocusRequesters[targetId]?.let { req -> runCatching { req.requestFocus() } }
            restoreFocusGameId = null
        }
    }

    val recentCodes = remember(settings.recentGames) {
        settings.recentGames.map { it.trim().uppercase() }.toSet()
    }
    val dsiAvailable = remember(games) {
        games.any { it.system.contains("DSi", ignoreCase = true) }
    }
    val favsAvailable = remember(games) { games.any { it.isFavorite } }
    val visibleFilters = remember(dsiAvailable, favsAvailable) {
        LibraryFilter.entries.filter {
            (it != LibraryFilter.DSI || dsiAvailable) &&
                (it != LibraryFilter.FAVORITES || favsAvailable || filter == LibraryFilter.FAVORITES)
        }
    }
    LaunchedEffect(dsiAvailable) {
        if (!dsiAvailable && filter == LibraryFilter.DSI) filter = LibraryFilter.ALL
    }

    BackHandler(enabled = searchActive) { searchActive = false }

    val filtered = remember(games, search, filter, settings.librarySort, recentCodes) {
        val base = games.filter { g ->
            val matchesQuery = search.isBlank() ||
                g.cleanTitle.contains(search, ignoreCase = true) ||
                g.genre.contains(search, ignoreCase = true) ||
                g.publisher.contains(search, ignoreCase = true) ||
                g.gameCode.contains(search, ignoreCase = true)
            filter.matches(g, recentCodes) && matchesQuery
        }
        when (settings.librarySort) {
            LibrarySortMode.TITLE_AZ -> base.sortedBy { it.cleanTitle.lowercase() }
            LibrarySortMode.RECENT -> base.sortedWith(
                compareByDescending<GameEntry> { it.lastPlayedMs }
                    .thenBy { settings.recentGames.indexOfFirst { code -> code.equals(it.gameCode, true) }.let { idx -> if (idx < 0) 999 else idx } }
                    .thenBy { it.cleanTitle.lowercase() }
            )
            LibrarySortMode.MOST_PLAYED -> base.sortedWith(
                compareByDescending<GameEntry> { it.playTimeSeconds }.thenBy { it.cleanTitle.lowercase() }
            )
            LibrarySortMode.SIZE -> base.sortedWith(
                compareByDescending<GameEntry> { it.sizeBytes }.thenBy { it.cleanTitle.lowercase() }
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp)
        ) {
            // Calm, single-row library toolbar: search + filter cycle + quiet icon actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                var searchFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .flipFocusOutline(focused = searchFocused, cornerRadius = 14.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.surface.copy(alpha = 0.72f))
                        .border(1.dp, c.border.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .onFocusChanged { searchFocused = it.isFocused }
                        .flipControllerConfirm { searchActive = true }
                        .focusable()
                        .clickable(onClickLabel = "Open search keyboard") { searchActive = true }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = "Search", tint = c.textMuted, modifier = Modifier.size(16.dp))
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
                            Icon(Icons.Default.Close, contentDescription = "Clear search", tint = c.textMuted, modifier = Modifier.size(12.dp))
                        }
                    }
                }

                var filterFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .height(42.dp)
                        .flipFocusOutline(focused = filterFocused, cornerRadius = 14.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.surface.copy(alpha = 0.72f))
                        .border(1.dp, if (filter != LibraryFilter.ALL) c.primary.copy(alpha = 0.55f) else c.border.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .onFocusChanged { filterFocused = it.isFocused }
                        .flipControllerConfirm {
                            if (visibleFilters.isNotEmpty()) {
                                val idx = visibleFilters.indexOf(filter).coerceAtLeast(0)
                                filter = visibleFilters[(idx + 1) % visibleFilters.size]
                            }
                        }
                        .focusable()
                        .clickable(onClickLabel = "Change filter") {
                            if (visibleFilters.isNotEmpty()) {
                                val idx = visibleFilters.indexOf(filter).coerceAtLeast(0)
                                filter = visibleFilters[(idx + 1) % visibleFilters.size]
                            }
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.FilterList, contentDescription = null, tint = if (filter != LibraryFilter.ALL) c.primary else c.textMuted, modifier = Modifier.size(15.dp))
                    Text(
                        text = if (filter == LibraryFilter.ALL) "${filtered.size}" else "${filter.label} ${filtered.size}",
                        color = c.text,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                LibraryGhostButton(
                    icon = Icons.AutoMirrored.Filled.Sort,
                    description = "Sort: ${settings.librarySort.label}",
                    onClick = onCycleSort
                )
                LibraryGhostButton(
                    icon = Icons.Default.Shuffle,
                    description = "Play a random game",
                    onClick = { filtered.randomOrNull()?.let { onPlayGame(it, false) } }
                )
                LibraryGhostButton(
                    icon = Icons.Default.Refresh,
                    description = "Rescan library",
                    active = isScanning,
                    onClick = onRescan
                )
                LibraryGhostButton(
                    icon = if (manageMode) Icons.Default.Check else Icons.Default.MoreVert,
                    description = if (manageMode) "Done selecting" else "Select games",
                    active = manageMode,
                    onClick = {
                        manageMode = !manageMode
                        if (!manageMode) selectedIds.clear()
                    }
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
                    // Jump Back In: pin top 2 recently played games at the start of the cartridge grid
                    val recentEntries = if (settings.showRecentShelf && !manageMode && search.isBlank() && filter == LibraryFilter.ALL && settings.librarySort == LibrarySortMode.TITLE_AZ) {
                        settings.recentGames
                            .distinctBy { it.trim().uppercase() }
                            .mapNotNull { code -> games.firstOrNull { it.gameCode.equals(code, ignoreCase = true) } }
                            .distinctBy { it.id }
                            .take(2)
                    } else emptyList()
                    val recentIds = recentEntries.map { it.id }.toSet()
                    val displayedGames = recentEntries + filtered.filterNot { it.id in recentIds }
                    val jumpBackCount = recentEntries.size
                    val cols = settings.libraryColumns.coerceIn(4, 5)

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        state = gridState,
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = if (manageMode) 132.dp else 30.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) {
                        itemsIndexed(displayedGames, key = { _, game -> game.id }) { index, game ->
                            val requester = cardFocusRequesters.getOrPut(game.id) { FocusRequester() }
                            val isSelected = selectedIds.contains(game.id)
                            var itemActive by remember(game.id) { mutableStateOf(false) }

                            Box(modifier = Modifier.zIndex(if (itemActive) 10f else 0f)) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box {
                                        LibraryCartridge(
                                            game = game,
                                            focusRequester = requester,
                                            selected = manageMode && isSelected,
                                            manageMode = manageMode,
                                            autoScrape = settings.autoScrapeArtwork,
                                            artworkRevision = artworkRevision,
                                            tiltSide = if (index % 2 == 0) -1f else 1f,
                                            onActiveChanged = { itemActive = it },
                                            onFocused = {
                                                focusedGame = game
                                                ensureCardFullyVisible(index)
                                            },
                                            onClick = {
                                                if (manageMode) {
                                                    if (selectedIds.contains(game.id)) selectedIds.remove(game.id)
                                                    else selectedIds.add(game.id)
                                                } else {
                                                    onPlayGame(game, false)
                                                }
                                            },
                                            onMenu = {
                                                if (!manageMode) {
                                                    restoreFocusGameId = game.id
                                                    popupGameId = game.id
                                                }
                                            },
                                            onToggleFavorite = {
                                                if (!manageMode) onToggleFavorite(game)
                                            }
                                        )

                                        // Favorite star badge (top-start)
                                        if (!manageMode && game.isFavorite) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(top = 3.dp, start = 3.dp)
                                                    .zIndex(2f)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xD80A0C12))
                                                    .border(1.dp, c.primary.copy(alpha = 0.8f), CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Default.Star, contentDescription = "Favorite", tint = c.primary, modifier = Modifier.size(12.dp))
                                            }
                                        }

                                        // Manage selection check
                                        if (manageMode) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isSelected) c.primary else c.surface)
                                                    .border(1.dp, if (isSelected) c.primary else c.borderStrong, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isSelected) {
                                                    Icon(Icons.Default.Check, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(12.dp))
                                                }
                                            }
                                        }
                                    }

                                    if (settings.showCartridgeTitles) {
                                        Text(
                                            text = game.cleanTitle,
                                            color = if (itemActive) c.text else c.textMuted,
                                            fontSize = 10.sp,
                                            fontWeight = if (itemActive) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            lineHeight = 12.5.sp,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating custom search keyboard overlay
        AnimatedVisibility(
            visible = searchActive,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(130))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB0000000))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { searchActive = false },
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surface)
                                .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(18.dp))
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
                                IconButton(onClick = { search = "" }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search", tint = c.textMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(c.surface)
                                .border(1.dp, c.borderStrong, RoundedCornerShape(22.dp))
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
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
                        deleteNds = false
                        deleteSaves = true
                        showDeleteDialog = true
                    },
                    enabled = selectedIds.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("Delete", fontSize = 10.sp, fontWeight = FontWeight.Black) }
            }
        }

        if (showDeleteDialog) {
            val chosen = filtered.filter { selectedIds.contains(it.id) }
            val hasNds = chosen.any { !it.sourceUri.isNullOrBlank() }
            AlertDialog(
                onDismissRequest = { showDeleteDialog = false },
                containerColor = c.surface,
                shape = RoundedCornerShape(20.dp),
                title = { Text("Delete ${chosen.size} selected game(s)", color = c.text, fontWeight = FontWeight.Black, fontSize = 16.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Choose exactly what to remove.", color = c.textMuted, fontSize = 11.5.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = deleteSaves, onCheckedChange = { deleteSaves = it })
                            Text("Battery saves & save states", color = c.text, fontSize = 12.sp)
                        }
                        if (hasNds) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = deleteNds, onCheckedChange = { deleteNds = it })
                                Text("Original ROM files in your folder", color = c.text, fontSize = 12.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = (hasNds && deleteNds) || deleteSaves,
                        onClick = {
                            showDeleteDialog = false
                            onDeleteSelected(chosen, deleteNds, deleteSaves)
                            manageMode = false
                            selectedIds.clear()
                        }
                    ) {
                        Text(
                            "Delete",
                            color = if ((hasNds && deleteNds) || deleteSaves) c.danger else c.danger.copy(alpha = 0.35f),
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel", color = c.textMuted) }
                }
            )
        }

        // Centered Per-Game Profile Popup (bloom-free interactive 3D cartridge!)
        AnimatedVisibility(
            visible = popupGame != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120))
        ) {
            popupGame?.let { game ->
                FloatingGamePopup(
                    game = game,
                    hasCustomProfile = hasCustomProfile(game),
                    hasLatestState = hasLatestState(game),
                    artworkRevision = artworkRevision,
                    onDismiss = { popupGameId = null },
                    onPlay = {
                        restoreFocusGameId = null
                        popupGameId = null
                        onPlayGame(game, false)
                    },
                    onContinueLatest = {
                        restoreFocusGameId = null
                        popupGameId = null
                        onPlayGame(game, true)
                    },
                    onOpenProfile = {
                        restoreFocusGameId = null
                        popupGameId = null
                        onOpenProfile(game)
                    },
                    onToggleFavorite = { onToggleFavorite(game) },
                    onUpdateProfile = { updated -> onUpdateGameProfile(game, updated) },
                    onRefreshArtwork = onRefreshArtwork,
                    onDeleteSaves = { onDeleteSavesFor(game) },
                    onDeleteNds = { onDeleteNdsFor(game) },
                    getStorageInfo = { gameStorageInfo(game) }
                )
            }
        }
    }
}

@Composable
private fun LibraryGhostButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(38.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) c.primary.copy(alpha = 0.16f) else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(onClick = onClick)
            .focusable()
            .clickable(onClickLabel = description) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (active) c.primary else c.textMuted,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun ConsolePromptPill(key: String, label: String) {
    val c = FlipColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(c.surfaceElevated)
                .border(1.dp, c.borderStrong, RoundedCornerShape(5.dp))
                .padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            Text(key, color = c.text, fontSize = 8.5.sp, fontWeight = FontWeight.Black)
        }
        Text(label, color = c.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun formatConsoleTime(seconds: Long): String {
    val mins = seconds / 60
    val hrs = mins / 60
    return if (hrs > 0) "${hrs}h ${mins % 60}m played" else "${mins.coerceAtLeast(1)}m played"
}

@Composable
private fun LibraryLoadingState() {
    val c = FlipColors.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            CircularProgressIndicator(color = c.primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Text("SCANNING LIBRARY", color = c.textMuted, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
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
                .widthIn(max = 350.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(20.dp))
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            EmptyDsCartridgeGlyph(width = 64.dp)
            Text("NO GAMES YET", color = c.text, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, fontSize = 14.sp)
            Text(
                "Pick the folder that holds your .nds, .dsi, or .zip games and every cartridge will appear here ready to play.",
                color = c.textMuted,
                fontSize = 11.5.sp,
                textAlign = TextAlign.Center,
                lineHeight = 16.sp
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
                Text("Select Games Folder", fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
            Text("Try a different search or clear the active filter.", color = c.textMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryCartridge(
    game: GameEntry,
    focusRequester: FocusRequester? = null,
    selected: Boolean = false,
    manageMode: Boolean = false,
    autoScrape: Boolean = true,
    artworkRevision: Int = 0,
    tiltSide: Float = -1f,
    onActiveChanged: (Boolean) -> Unit = {},
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
    onMenu: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val reduceMotion = LocalFlipReduceMotion.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val active = (focused || hovered) && !manageMode && !reduceMotion
    LaunchedEffect(active) { onActiveChanged(active) }

    val scale by animateFloatAsState(
        targetValue = if (active) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
        label = "cartridgeFocusScale"
    )
    val lift by animateFloatAsState(
        targetValue = if (active) -6f else 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
        label = "cartridgeLift"
    )
    val tiltX by animateFloatAsState(if (active) 6f else 0f, tween(220), label = "cartridgeTiltX")
    val tiltY by animateFloatAsState(if (active) 2.5f * tiltSide else 0f, tween(220), label = "cartridgeTiltY")
    val roll by animateFloatAsState(if (active) 0.6f * tiltSide else 0f, tween(220), label = "cartridgeRoll")
    val shadow by animateFloatAsState(if (active) 14f else 4f, tween(180), label = "cartridgeShadow")
    val density = LocalDensity.current.density

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(interaction)
            .semantics(mergeDescendants = true) { contentDescription = game.cleanTitle }
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                    when {
                        ev.key == Key.Y || ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_Y -> {
                            onMenu()
                            true
                        }
                        ev.key == Key.X || ev.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BUTTON_X -> {
                            onToggleFavorite()
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipControllerConfirm(onClick = onClick)
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .focusable()
            .combinedClickable(
                onClickLabel = if (manageMode) {
                    if (selected) "Deselect ${game.cleanTitle}" else "Select ${game.cleanTitle}"
                } else "Play ${game.cleanTitle}",
                onLongClickLabel = "Open game profile",
                onLongClick = if (manageMode) null else onMenu,
                onClick = onClick
            )
    ) {
        DsCartridgeCover(
            game = game,
            focused = focused || selected,
            autoScrape = autoScrape,
            artworkRevision = artworkRevision,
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
