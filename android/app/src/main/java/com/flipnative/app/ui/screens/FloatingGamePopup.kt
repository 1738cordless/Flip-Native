package com.flipnative.app.ui.screens

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.ArtworkManager
import com.flipnative.app.model.GameEntry
import com.flipnative.app.model.GameProfile
import com.flipnative.app.ui.components.Cartridge3D
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import com.flipnative.app.ui.theme.LocalFlipReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PopupCategory(val title: String) {
    HOME("Game Profile"),
    CONFIG("Game Settings"),
    STORAGE("Saves & Storage"),
    CHEATS("Action Replay Cheats"),
    ARTWORK("Artwork & Info")
}

private val CardRadius = 24.dp
private val TileRadius = 16.dp
private val PanelRadius = 16.dp
private val ControlRadius = 12.dp
private val BadgeRadius = 10.dp
private val ChipRadius = 8.dp

/**
 * Per-Game Profile Popup:
 *  - Clean, bloom-free interactive 3D Nintendo DS cartridge hero (drag to inspect 360°)
 *  - Immediate Play + Continue (if a save state exists) + Favorite star toggle
 *  - 2×2 Bento grid for Game Settings, Saves & Storage, Cheats, and Artwork & Info
 *  - 100% controller-navigable (D-pad, A confirm, B back/close)
 */
@Composable
fun FloatingGamePopup(
    game: GameEntry,
    hasCustomProfile: Boolean,
    hasLatestState: Boolean,
    artworkRevision: Int,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onContinueLatest: () -> Unit,
    onOpenProfile: () -> Unit,
    onToggleFavorite: () -> Unit,
    onUpdateProfile: (GameProfile) -> Unit = {},
    onRefreshArtwork: () -> Unit = {},
    onDeleteSaves: () -> Unit = {},
    onDeleteNds: () -> Unit = {},
    getStorageInfo: () -> Pair<Long, Int> = { 0L to 0 }
) {
    val c = FlipColors.current
    val context = LocalContext.current
    val reduceMotion = LocalFlipReduceMotion.current
    val scope = rememberCoroutineScope()

    var page by remember(game.id) { mutableStateOf(PopupCategory.HOME) }
    var profile by remember(game.id) { mutableStateOf(game.profile) }
    LaunchedEffect(game.profile) {
        if (game.profile != profile) profile = game.profile
    }
    var saveInfo by remember(game.id) { mutableStateOf(getStorageInfo()) }
    var confirmKey by remember(game.id) { mutableStateOf<String?>(null) }
    var scrapingArt by remember(game.id) { mutableStateOf(false) }
    var artStatus by remember(game.id) { mutableStateOf<String?>(null) }
    var localArtRevision by remember(game.id, artworkRevision) { mutableIntStateOf(artworkRevision) }

    val homeFocus = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    val configTileFocus = remember { FocusRequester() }
    val storageTileFocus = remember { FocusRequester() }
    val cheatsTileFocus = remember { FocusRequester() }
    val artTileFocus = remember { FocusRequester() }
    var returnFocusPage by remember { mutableStateOf(PopupCategory.HOME) }

    val sizeMb = (game.sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
    val enabledCheatsCount = remember(profile.cheatsJson, profile.cheatText) {
        profile.parsedCheats().count { it.enabled }
    }

    fun openPage(target: PopupCategory) {
        if (page != target) {
            returnFocusPage = page
            page = target
        }
    }

    BackHandler {
        if (page != PopupCategory.HOME) page = PopupCategory.HOME else onDismiss()
    }

    LaunchedEffect(page) {
        confirmKey = null
        delay(60)
        val target = when (page) {
            PopupCategory.HOME -> when (returnFocusPage) {
                PopupCategory.CONFIG -> configTileFocus
                PopupCategory.STORAGE -> storageTileFocus
                PopupCategory.CHEATS -> cheatsTileFocus
                PopupCategory.ARTWORK -> artTileFocus
                else -> homeFocus
            }
            else -> pageFocus
        }
        runCatching { target.requestFocus() }
    }
    LaunchedEffect(page) {
        if (page == PopupCategory.STORAGE) {
            saveInfo = getStorageInfo()
        }
    }
    LaunchedEffect(confirmKey) {
        if (confirmKey != null) {
            delay(2800)
            if (confirmKey != null) confirmKey = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg.copy(alpha = 0.88f))
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown &&
                    (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BUTTON_L1 ||
                        ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BUTTON_R1)
                ) true else false
            }
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            },
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = true,
            enter = scaleIn(
                initialScale = 0.94f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy)
            ) + fadeIn(tween(150)),
            exit = scaleOut(targetScale = 0.95f) + fadeOut(tween(110))
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .clip(RoundedCornerShape(CardRadius))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong.copy(alpha = 0.72f), RoundedCornerShape(CardRadius))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .animateContentSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                if (page == PopupCategory.HOME) {
                    // Hero Row: Clean bloom-free interactive 3D DS cartridge + Game Info & Play actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CartridgeHero(
                            game = game,
                            reduceMotion = reduceMotion,
                            artworkRevision = localArtRevision
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = game.cleanTitle,
                                    color = c.text,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 18.sp,
                                    lineHeight = 21.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                FavoriteStarButton(
                                    isFavorite = game.isFavorite,
                                    onClick = onToggleFavorite
                                )
                            }

                            val metaLine = buildString {
                                append(game.publisher)
                                if (game.releaseYear > 0) append(" • ${game.releaseYear}")
                                append(" • ${game.gameCode}")
                            }
                            Text(
                                text = metaLine,
                                color = c.textMuted,
                                fontSize = 10.5.sp,
                                letterSpacing = 0.2.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                PopupChip(game.system.uppercase(), emphasized = game.system.contains("DSi", ignoreCase = true))
                                PopupChip("$sizeMb MB")
                                if (game.playTimeSeconds > 0L) {
                                    PopupChip(formatPlayTime(game.playTimeSeconds))
                                }
                                if (hasCustomProfile) {
                                    PopupChip("CUSTOM", emphasized = true)
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PrimaryActionPill(
                                    title = "PLAY",
                                    icon = Icons.Default.PlayArrow,
                                    focusRequester = homeFocus,
                                    onClick = onPlay
                                )
                                if (hasLatestState) {
                                    SecondaryActionPill(
                                        title = "CONTINUE",
                                        icon = Icons.Default.History,
                                        onClick = onContinueLatest
                                    )
                                }
                            }
                        }
                    }

                    // 2×2 Bento Category Grid
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        CategoryTile(
                            icon = Icons.Default.Tune,
                            title = "Game Settings",
                            subtitle = if (hasCustomProfile) "Custom overrides active" else "Using global defaults",
                            highlighted = hasCustomProfile,
                            focusRequester = configTileFocus,
                            modifier = Modifier.weight(1f)
                        ) { openPage(PopupCategory.CONFIG) }

                        CategoryTile(
                            icon = Icons.Default.Storage,
                            title = "Saves & States",
                            subtitle = "${formatSaveBytes(saveInfo.first)} • ${saveInfo.second} state(s)",
                            focusRequester = storageTileFocus,
                            modifier = Modifier.weight(1f)
                        ) { openPage(PopupCategory.STORAGE) }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        CategoryTile(
                            icon = Icons.Default.BugReport,
                            title = "Cheats",
                            subtitle = if (profile.cheatsEnabled && enabledCheatsCount > 0) "$enabledCheatsCount code(s) enabled" else "Action Replay manager",
                            highlighted = profile.cheatsEnabled && enabledCheatsCount > 0,
                            focusRequester = cheatsTileFocus,
                            modifier = Modifier.weight(1f)
                        ) { openPage(PopupCategory.CHEATS) }

                        CategoryTile(
                            icon = Icons.Default.Image,
                            title = "Artwork & Info",
                            subtitle = "Refresh box art & details",
                            focusRequester = artTileFocus,
                            modifier = Modifier.weight(1f)
                        ) { openPage(PopupCategory.ARTWORK) }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "A SELECT  •  B CLOSE  •  DRAG CARTRIDGE TO SPIN",
                            color = c.textDim,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.9.sp
                        )
                    }
                } else {
                    PopupPageHeader(
                        title = page.title,
                        gameTitle = game.cleanTitle,
                        focusRequester = pageFocus,
                        onBack = { page = PopupCategory.HOME },
                        onClose = onDismiss
                    )

                    when (page) {
                        PopupCategory.CONFIG -> {
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                PopupToggleRow(
                                    title = "Enable GLSL Shaders",
                                    subtitle = "Active preset: ${profile.shaderProfile.replace('_', ' ')}",
                                    checked = profile.shadersEnabled
                                ) { v ->
                                    profile = profile.copy(shadersEnabled = v)
                                    onUpdateProfile(profile)
                                }
                                PopupToggleRow(
                                    title = "Integer Scaling",
                                    subtitle = "Crisp exact pixel multiples",
                                    checked = profile.integerScaling
                                ) { v ->
                                    profile = profile.copy(integerScaling = v)
                                    onUpdateProfile(profile)
                                }
                                PopupToggleRow(
                                    title = "Auto-Save State on Exit",
                                    subtitle = "Save progress to Auto-Save slot when exiting",
                                    checked = profile.autoSaveOnExit
                                ) { v ->
                                    profile = profile.copy(autoSaveOnExit = v)
                                    onUpdateProfile(profile)
                                }
                                if (game.system.contains("DSi", ignoreCase = true)) {
                                    PopupToggleRow(
                                        title = "Prefer DSi Mode",
                                        subtitle = "Use enhanced DSi mode when user DSi BIOS/NAND are present",
                                        checked = profile.preferDsiMode
                                    ) { v ->
                                        profile = profile.copy(preferDsiMode = v)
                                        onUpdateProfile(profile)
                                    }
                                }
                                PopupWideButton(
                                    icon = Icons.Default.Tune,
                                    label = "Open Full Per-Game Settings",
                                    primary = true,
                                    onClick = onOpenProfile
                                )
                            }
                        }

                        PopupCategory.STORAGE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(PanelRadius))
                                        .background(c.surfaceElevated)
                                        .border(1.dp, c.border, RoundedCornerShape(PanelRadius))
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(Modifier.weight(1f)) { PopupMeta("ROM SIZE", "$sizeMb MB") }
                                    Box(Modifier.weight(1f)) { PopupMeta("SAVE FILE", formatSaveBytes(saveInfo.first)) }
                                    Box(Modifier.weight(1f)) { PopupMeta("STATES", "${saveInfo.second} / 10") }
                                }
                                PopupWideButton(
                                    icon = Icons.Default.DeleteSweep,
                                    label = if (confirmKey == "saves") "Tap Again to Confirm Clear Saves & States" else "Clear Saves & Save States",
                                    danger = true,
                                    onClick = {
                                        if (confirmKey == "saves") {
                                            onDeleteSaves()
                                            saveInfo = getStorageInfo()
                                            confirmKey = null
                                        } else {
                                            confirmKey = "saves"
                                        }
                                    }
                                )
                                if (!game.sourceUri.isNullOrBlank()) {
                                    PopupWideButton(
                                        icon = Icons.Default.DeleteForever,
                                        label = if (confirmKey == "nds") "Tap Again to Permanently Delete ROM File" else "Delete ROM File from Folder",
                                        danger = true,
                                        onClick = {
                                            if (confirmKey == "nds") {
                                                onDeleteNds()
                                                confirmKey = null
                                                onDismiss()
                                            } else {
                                                confirmKey = "nds"
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        PopupCategory.CHEATS -> {
                            val list = profile.parsedCheats()
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                PopupToggleRow(
                                    title = "Enable Cheats",
                                    subtitle = "${list.count { it.enabled }} of ${list.size} Action Replay code(s) active",
                                    checked = profile.cheatsEnabled
                                ) { v ->
                                    profile = profile.copy(cheatsEnabled = v)
                                    onUpdateProfile(profile)
                                }
                                if (list.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(PanelRadius))
                                            .background(c.surfaceElevated)
                                            .border(1.dp, c.border, RoundedCornerShape(PanelRadius))
                                            .padding(14.dp)
                                    ) {
                                        Text(
                                            "No Action Replay cheats saved for ${game.cleanTitle} yet. Add or import .txt/.cht cheats anytime from the In-Game Menu → Cheats.",
                                            color = c.textMuted,
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                } else {
                                    list.take(6).forEach { entry ->
                                        PopupToggleRow(
                                            title = entry.name,
                                            subtitle = entry.code.lines().firstOrNull().orEmpty(),
                                            checked = entry.enabled
                                        ) { checked ->
                                            val updatedList = list.map { if (it.id == entry.id) it.copy(enabled = checked) else it }
                                            val updatedProfile = profile.copy(
                                                cheatsJson = com.flipnative.app.model.CheatEntry.serializeList(updatedList),
                                                cheatText = com.flipnative.app.model.CheatEntry.compileEnabledCodeText(updatedList)
                                            )
                                            profile = updatedProfile
                                            onUpdateProfile(updatedProfile)
                                        }
                                    }
                                }
                            }
                        }

                        PopupCategory.ARTWORK -> {
                            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(PanelRadius))
                                        .background(c.surfaceElevated)
                                        .border(1.dp, c.border, RoundedCornerShape(PanelRadius))
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(Modifier.weight(1f)) { PopupMeta("GAME CODE", game.gameCode) }
                                    Box(Modifier.weight(1f)) { PopupMeta("SYSTEM", game.system) }
                                    Box(Modifier.weight(1f)) { PopupMeta("FORMAT", if (game.isZipArchive) "ZIP Archive" else "DS ROM") }
                                }
                                if (artStatus != null) {
                                    Text(artStatus.orEmpty(), color = c.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                PopupWideButton(
                                    icon = Icons.Default.Refresh,
                                    label = if (scrapingArt) "Fetching Box Art…" else "Refresh Box Art & Loading Background",
                                    primary = true,
                                    enabled = !scrapingArt,
                                    onClick = {
                                        scrapingArt = true
                                        artStatus = null
                                        scope.launch {
                                            ArtworkManager.clearCacheForGame(context, game.gameCode)
                                            val bmp = ArtworkManager.fetchOrLoadBoxArt(
                                                context,
                                                game.gameCode,
                                                allowNetwork = true,
                                                forceRefresh = true
                                            )
                                            scrapingArt = false
                                            localArtRevision++
                                            onRefreshArtwork()
                                            artStatus = if (bmp != null) "Box art & blurred background updated!" else "No remote cover found for ${game.gameCode}"
                                        }
                                    }
                                )
                                PopupWideButton(
                                    icon = Icons.Default.DeleteOutline,
                                    label = "Clear Cached Art for This Game",
                                    onClick = {
                                        ArtworkManager.clearCacheForGame(context, game.gameCode)
                                        localArtRevision++
                                        onRefreshArtwork()
                                        artStatus = "Cleared cached art for ${game.gameCode}"
                                    }
                                )
                            }
                        }

                        PopupCategory.HOME -> {}
                    }
                }
            }
        }
    }
}

/**
 * Clean, bloom-free interactive 3D Nintendo DS Cartridge display for the Per-Game Profile.
 * Uses true alpha-transparent EGL rendering with ZERO background radial bloom or glow halo.
 */
@Composable
private fun CartridgeHero(
    game: GameEntry,
    reduceMotion: Boolean,
    artworkRevision: Int
) {
    val c = FlipColors.current
    Column(
        modifier = Modifier.width(154.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Cartridge3D(
            game = game,
            backgroundColor = Color.Transparent,
            transparent = true,
            interactive = true,
            spin = !reduceMotion,
            spinPeriodMs = 14000L,
            artworkRevision = artworkRevision,
            modifier = Modifier
                .width(148.dp)
                .height(152.dp)
        )
        Text(
            text = "360° INTERACTIVE",
            color = c.textDim,
            fontSize = 7.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.1.sp
        )
    }
}

@Composable
private fun FavoriteStarButton(
    isFavorite: Boolean,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(34.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFavorite) c.primary.copy(alpha = 0.16f) else c.surfaceElevated)
            .border(1.dp, if (isFavorite || focused) c.primary else c.border, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = if (isFavorite) "Remove favorite" else "Add favorite") { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
            contentDescription = "Favorite",
            tint = if (isFavorite) c.primary else c.textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun PrimaryActionPill(
    title: String,
    icon: ImageVector,
    focusRequester: FocusRequester,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = if (enabled) c.primary else c.surfaceVariant,
        animationSpec = tween(140),
        label = "pillBg"
    )
    Box(
        modifier = Modifier
            .padding(2.dp)
            .flipFocusOutline(focused = focused, cornerRadius = ControlRadius + 2.dp, unfocusedColor = Color.Transparent)
    ) {
        Row(
            modifier = Modifier
                .focusRequester(focusRequester)
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(ControlRadius))
                .background(bg)
                .onFocusChanged { focused = it.isFocused && enabled }
                .flipControllerClick(enabled = enabled, onClickLabel = title) { onClick() }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = if (enabled) c.onPrimary else c.textMuted, modifier = Modifier.size(16.dp))
            Text(title, color = if (enabled) c.onPrimary else c.textMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1)
        }
    }
}

@Composable
private fun SecondaryActionPill(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .flipFocusOutline(focused = focused, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(ControlRadius))
            .background(c.surfaceElevated)
            .border(1.dp, if (focused) c.primary else c.borderStrong, RoundedCornerShape(ControlRadius))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(15.dp))
        Text(title, color = c.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, maxLines = 1)
    }
}

@Composable
private fun CategoryTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val active = focused || highlighted
    val shape = RoundedCornerShape(TileRadius)
    val tileBg by animateColorAsState(
        targetValue = when {
            focused -> lerp(c.surfaceElevated, c.primary, 0.12f)
            highlighted -> lerp(c.surfaceElevated, c.primary, 0.06f)
            else -> c.surfaceElevated
        },
        animationSpec = tween(140),
        label = "tileBg"
    )
    val tileEdge by animateColorAsState(
        targetValue = when {
            focused -> c.primary.copy(alpha = 0.65f)
            highlighted -> c.primary.copy(alpha = 0.35f)
            else -> c.border
        },
        animationSpec = tween(140),
        label = "tileEdge"
    )
    Row(
        modifier = modifier
            .heightIn(min = 62.dp)
            .flipFocusOutline(focused = focused, cornerRadius = TileRadius, unfocusedColor = Color.Transparent)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .background(tileBg)
            .border(1.dp, tileEdge, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(BadgeRadius))
                .background(if (active) c.primary.copy(alpha = 0.16f) else c.surface)
                .border(1.dp, if (active) c.primary.copy(alpha = 0.35f) else c.border, RoundedCornerShape(BadgeRadius)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = if (active) c.primary else c.textMuted, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = c.textMuted, fontSize = 9.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 12.sp)
        }
        if (highlighted) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(c.primary))
        }
    }
}

@Composable
private fun PopupPageHeader(
    title: String,
    gameTitle: String,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onClose: () -> Unit
) {
    val c = FlipColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        var backFocused by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .size(36.dp)
                .focusRequester(focusRequester)
                .flipFocusOutline(focused = backFocused, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
                .clip(RoundedCornerShape(ControlRadius))
                .background(c.surfaceElevated)
                .border(1.dp, c.borderStrong.copy(alpha = 0.75f), RoundedCornerShape(ControlRadius))
                .onFocusChanged { backFocused = it.isFocused }
                .flipControllerClick(onClickLabel = "Back") { onBack() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.text, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(gameTitle, color = c.textMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        var closeFocused by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .size(36.dp)
                .flipFocusOutline(focused = closeFocused, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
                .clip(RoundedCornerShape(ControlRadius))
                .background(c.surfaceElevated)
                .border(1.dp, c.border, RoundedCornerShape(ControlRadius))
                .onFocusChanged { closeFocused = it.isFocused }
                .flipControllerClick(onClickLabel = "Close") { onClose() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = c.text, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun PopupToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = PanelRadius, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(PanelRadius))
            .background(c.surfaceElevated)
            .border(1.dp, if (focused) c.primary else c.border, RoundedCornerShape(PanelRadius))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = c.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(23.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (checked) c.primary else c.surfaceVariant)
                .padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.size(19.dp).clip(CircleShape).background(if (checked) c.onPrimary else c.textMuted))
        }
    }
}

@Composable
private fun PopupWideButton(
    icon: ImageVector,
    label: String,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        !enabled -> c.surfaceElevated.copy(alpha = 0.5f)
        primary -> c.primary
        danger -> c.danger.copy(alpha = 0.14f)
        else -> c.surfaceElevated
    }
    val fg = when {
        !enabled -> c.textDim
        primary -> c.onPrimary
        danger -> c.danger
        else -> c.text
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(ControlRadius))
            .background(bg)
            .border(1.dp, if (danger) c.danger.copy(alpha = 0.45f) else if (primary) c.primary else c.border, RoundedCornerShape(ControlRadius))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (!enabled) {
            CircularProgressIndicator(color = fg, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
        } else {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(7.dp))
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PopupChip(label: String, emphasized: Boolean = false) {
    val c = FlipColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(ChipRadius))
            .background(if (emphasized) c.primary.copy(alpha = 0.15f) else c.surfaceElevated)
            .border(1.dp, if (emphasized) c.primary.copy(alpha = 0.42f) else c.border, RoundedCornerShape(ChipRadius))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            label,
            color = if (emphasized) c.primary else c.textMuted,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.4.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun PopupMeta(label: String, value: String) {
    val c = FlipColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = c.textDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
        Text(value, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatSaveBytes(bytes: Long): String = when {
    bytes <= 0L -> "No Save"
    bytes < 1024L -> "$bytes B"
    else -> "${(bytes / 1024L).coerceAtLeast(1L)} KB"
}

private fun formatPlayTime(seconds: Long): String {
    val mins = seconds / 60
    val hrs = mins / 60
    return when {
        hrs > 0 -> "${hrs}h ${mins % 60}m"
        mins > 0 -> "${mins}m"
        else -> "<1m"
    }
}
