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
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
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
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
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
    onReportError: (String, String) -> Unit
) {
    val c = FlipColors.current
    var search by remember { mutableStateOf("") }
    var searchActive by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var popupGame by remember { mutableStateOf<GameEntry?>(null) }
    var unsupportedGame by remember { mutableStateOf<GameEntry?>(null) }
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
            val margin = with(density) { 28.dp.toPx() }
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
            Box(modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp)) {
                var searchFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .flipFocusOutline(focused = searchFocused, cornerRadius = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface)
                        .onFocusChanged { searchFocused = it.isFocused }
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
            }

            // Filter row: rescan button on the far left, then filter chips, then result count
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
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
                    text = "${filtered.size} TITLES",
                    color = c.textDim,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1
                )
            }

            when {
                isScanning -> LibraryLoadingState()

                games.isEmpty() -> LibraryEmptyState(onPickRomFolder = onPickRomFolder)

                filtered.isEmpty() -> LibraryNoMatchesState(
                    onClear = {
                        search = ""
                        filter = LibraryFilter.ALL
                    }
                )

                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    state = gridState,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(top = 14.dp, bottom = 110.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(filtered, key = { _, game -> game.id }) { index, game ->
                        val requester = cardFocusRequesters.getOrPut(game.id) { FocusRequester() }
                        LibraryCartridge(
                            game = game,
                            focusRequester = requester,
                            onFocused = { ensureCardFullyVisible(index) },
                            onClick = { openGame(game) },
                            onMenu = {
                                restoreFocusGameId = game.id
                                if (game.isSupported) {
                                    popupGame = game
                                } else {
                                    unsupportedGame = game
                                }
                            }
                        )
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
                    }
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
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                color = c.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(26.dp)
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
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(20.dp))
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EmptyDsCartridgeGlyph()
            Spacer(Modifier.height(2.dp))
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
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                lineHeight = 16.sp
            )
            Spacer(Modifier.height(2.dp))
            Button(onClick = onPickRomFolder, shape = RoundedCornerShape(11.dp)) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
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
            OutlinedButton(onClick = onClear, shape = RoundedCornerShape(10.dp)) {
                Text("Clear Filters", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * A single library cartridge. The DS cartridge silhouette IS the cover: genuine label
 * layout with the ROM icon, clean title, wordmark, and swirl outline hugging the chamfered shape.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryCartridge(
    game: GameEntry,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
    onMenu: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.045f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "cartridgeFocusScale"
    )

    DsCartridgeCover(
        game = game,
        focused = focused,
        unsupported = !game.isSupported,
        modifier = Modifier
            .scale(scale)
            .fillMaxWidth()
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
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocused()
            }
            .focusable()
            .combinedClickable(
                onClickLabel = when {
                    !game.isSupported -> "View unsupported game"
                    game.isBuilt || game.profile.directLaunchFromRom -> "Launch ${game.cleanTitle}"
                    else -> "Open ${game.cleanTitle}"
                },
                onLongClickLabel = "Open game menu",
                onLongClick = onMenu,
                onClick = onClick
            )
    )
}
