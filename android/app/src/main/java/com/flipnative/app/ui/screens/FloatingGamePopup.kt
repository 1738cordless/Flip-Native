package com.flipnative.app.ui.screens

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.BuildManager
import com.flipnative.app.data.BuildProgress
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
    HOME("Game Menu"),
    BUILD("Native Build"),
    STORAGE("Storage & Saves"),
    CONFIG("Game Config")
}

// One radius scale for the whole popup so card, tiles, panels and controls feel like a set.
private val CardRadius = 24.dp
private val TileRadius = 16.dp
private val PanelRadius = 16.dp
private val ControlRadius = 12.dp
private val BadgeRadius = 10.dp
private val ChipRadius = 8.dp

/**
 * Per-game menu built as a bento of categories:
 * top row = slowly spinning 3D cartridge + primary Play/Build category,
 * then two category tiles under it, then two more under those.
 * Everything is controller navigable with A confirm and B back/close.
 */
@Composable
fun FloatingGamePopup(
    game: GameEntry,
    alwaysDirectLaunch: Boolean,
    buildManager: BuildManager,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onOpenProfile: () -> Unit,
    onBuildSuccess: () -> Unit,
    onBuildError: (String) -> Unit,
    onUpdateProfile: (GameProfile) -> Unit = {},
    onDeleteSaves: () -> Unit = {},
    onDeleteNds: () -> Unit = {},
    getStorageInfo: () -> Pair<Long, Int> = { 0L to 0 }
) {
    val c = FlipColors.current
    val reduceMotion = LocalFlipReduceMotion.current
    val scope = rememberCoroutineScope()
    var page by remember(game.id) { mutableStateOf(PopupCategory.HOME) }
    var removeOriginal by remember(game.id) { mutableStateOf(false) }
    var building by remember(game.id) { mutableStateOf(false) }
    var buildProgress by remember(game.id) { mutableStateOf<BuildProgress?>(null) }
    var justBuilt by remember(game.id) { mutableStateOf(game.isBuilt) }
    var profile by remember(game.id) { mutableStateOf(game.profile) }
    var directLaunch by remember(game.id) { mutableStateOf(alwaysDirectLaunch || game.profile.directLaunchFromRom) }
    var shadersOn by remember(game.id) { mutableStateOf(game.profile.shadersEnabled) }
    var integerScaling by remember(game.id) { mutableStateOf(game.profile.integerScaling) }
    var saveInfo by remember(game.id) { mutableStateOf(getStorageInfo()) }
    var confirmKey by remember(game.id) { mutableStateOf<String?>(null) }

    val homeFocus = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    val buildPrimaryFocus = remember { FocusRequester() }
    val buildTileFocus = remember { FocusRequester() }
    val storageTileFocus = remember { FocusRequester() }
    val configTileFocus = remember { FocusRequester() }
    // Which subpage was last open, so going back to HOME lands on the tile that opened it
    var returnFocusPage by remember { mutableStateOf(PopupCategory.HOME) }
    val isDsi = game.system.contains("DSi", ignoreCase = true)
    val sizeMb = (game.sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
    val aotBlocks = game.arm9AotBlocks + game.arm7AotBlocks

    fun openPage(target: PopupCategory) {
        if (page != target) {
            returnFocusPage = page
            page = target
        }
    }

    BackHandler {
        if (!building) {
            if (page != PopupCategory.HOME) page = PopupCategory.HOME else onDismiss()
        }
    }

    // Single source of truth for controller focus: picks a valid, currently-composed target for
    // the page we are on (and for the build state) so focus is never dropped or left outside the card.
    LaunchedEffect(page, building) {
        confirmKey = null
        delay(60)
        val target = when {
            building && page == PopupCategory.HOME -> buildTileFocus
            building -> pageFocus
            page == PopupCategory.HOME -> when (returnFocusPage) {
                PopupCategory.BUILD -> buildTileFocus
                PopupCategory.STORAGE -> storageTileFocus
                PopupCategory.CONFIG -> configTileFocus
                else -> homeFocus
            }
            page == PopupCategory.BUILD -> buildPrimaryFocus
            else -> pageFocus
        }
        runCatching { target.requestFocus() }
    }
    LaunchedEffect(page, justBuilt) {
        if (page == PopupCategory.STORAGE) {
            saveInfo = getStorageInfo()
            // A delete can remove the button that had focus; fall back to the header back button.
            delay(60)
            runCatching { pageFocus.requestFocus() }
        }
    }
    LaunchedEffect(confirmKey) {
        if (confirmKey != null) {
            delay(2600)
            if (confirmKey != null) confirmKey = null
        }
    }

    fun startBuild() {
        if (building) return
        building = true
        buildProgress = null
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
    }

    fun deleteBuildAndRefresh() {
        if (buildManager.deleteBuild(game)) {
            justBuilt = false
            buildProgress = null
            onBuildSuccess()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg.copy(alpha = 0.88f))
            // L1/R1 belong to the app-wide tab switcher; while the popup owns the screen they
            // must never leak into focus traversal or page changes from inside the card.
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown &&
                    (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BUTTON_L1 ||
                        ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BUTTON_R1)
                ) {
                    true
                } else {
                    false
                }
            }
            .pointerInput(building) {
                detectTapGestures { if (!building) onDismiss() }
            },
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = true,
            enter = scaleIn(initialScale = 0.94f, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy)) + fadeIn(tween(150)),
            exit = scaleOut(targetScale = 0.95f) + fadeOut(tween(110))
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .clip(RoundedCornerShape(CardRadius))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong.copy(alpha = 0.7f), RoundedCornerShape(CardRadius))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .animateContentSize()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                if (page == PopupCategory.HOME) {
                    // Top row: spinning cartridge on the left, primary Play/Build category on the right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Real 3D cartridge model over a soft accent glow + contact shadow
                        CartridgeHero(
                            game = game,
                            reduceMotion = reduceMotion,
                            surface = c.surface
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                game.cleanTitle,
                                color = c.text,
                                fontWeight = FontWeight.Black,
                                fontSize = 18.sp,
                                lineHeight = 20.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${game.publisher} • ${game.releaseYear} • ${game.gameCode}",
                                color = c.textMuted,
                                fontSize = 10.sp,
                                letterSpacing = 0.2.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                PopupChip(if (directLaunch) "DIRECT ROM" else if (justBuilt || game.isBuilt) "NATIVE BUILD" else "ROM", emphasized = justBuilt || game.isBuilt)
                                PopupChip("$sizeMb MB")
                            }
                            PrimaryActionPill(
                                title = when {
                                    building -> "BUILDING…"
                                    directLaunch -> "PLAY FROM ROM"
                                    justBuilt || game.isBuilt -> "PLAY"
                                    else -> "BUILD & PLAY"
                                },
                                icon = if (justBuilt || directLaunch || game.isBuilt) Icons.Default.PlayArrow else Icons.Default.Build,
                                enabled = !building,
                                focusRequester = homeFocus
                            ) {
                                when {
                                    building -> {}
                                    directLaunch || justBuilt || game.isBuilt -> onPlay()
                                    else -> startBuild()
                                }
                            }
                        }
                    }

                    if (building) {
                        BuildProgressPanel(buildProgress)
                    }

                    // Two under the top row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CategoryTile(
                            icon = Icons.Default.Build,
                            title = "Native Build",
                            subtitle = when {
                                building -> "Building…"
                                justBuilt || game.isBuilt -> "Built • ready to play"
                                else -> "Not built yet"
                            },
                            focusRequester = buildTileFocus,
                            modifier = Modifier.weight(1f)
                        ) { openPage(PopupCategory.BUILD) }
                        CategoryTile(
                            icon = Icons.Default.Storage,
                            title = "Storage",
                            subtitle = "$sizeMb MB • ${saveInfo.second} states",
                            focusRequester = storageTileFocus,
                            modifier = Modifier.weight(1f)
                        ) { openPage(PopupCategory.STORAGE) }
                    }
                    // Two under those
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CategoryTile(
                            icon = Icons.Default.Tune,
                            title = "Game Config",
                            subtitle = "Shaders, display & input",
                            focusRequester = configTileFocus,
                            modifier = Modifier.weight(1f)
                        ) { openPage(PopupCategory.CONFIG) }
                        CategoryTile(
                            icon = Icons.Default.FlashOn,
                            title = "Direct ROM",
                            subtitle = when {
                                alwaysDirectLaunch -> "Locked on in Settings"
                                directLaunch -> "On — boots original .nds"
                                game.isBuilt -> "Off — boots native build"
                                else -> "Off — builds natively first"
                            },
                            highlighted = directLaunch,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (!alwaysDirectLaunch) {
                                directLaunch = !directLaunch
                                profile = profile.copy(directLaunchFromRom = directLaunch); onUpdateProfile(profile)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "A SELECT  •  B CLOSE",
                            color = c.textDim,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                    }
                } else {
                    PopupPageHeader(
                        title = page.title,
                        gameTitle = game.cleanTitle,
                        focusRequester = pageFocus,
                        closeEnabled = !building,
                        onBack = { page = PopupCategory.HOME },
                        onClose = { if (!building) onDismiss() }
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        when (page) {
                            PopupCategory.BUILD -> BuildPageContent(
                                game = game,
                                justBuilt = justBuilt,
                                building = building,
                                buildProgress = buildProgress,
                                removeOriginal = removeOriginal,
                                directLaunch = directLaunch,
                                aotBlocks = aotBlocks,
                                buildPrimaryFocus = buildPrimaryFocus,
                                onToggleRemoveOriginal = { removeOriginal = it },
                                onPlay = onPlay,
                                onBuild = { startBuild() },
                                onDeleteBuild = { deleteBuildAndRefresh() },
                                onOpenConfig = onOpenProfile
                            )

                            PopupCategory.STORAGE -> StoragePageContent(
                                game = game,
                                justBuilt = justBuilt,
                                saveInfo = saveInfo,
                                confirmKey = confirmKey,
                                sizeMb = sizeMb,
                                onDeleteSaves = {
                                    if (confirmKey == "saves") {
                                        onDeleteSaves()
                                        saveInfo = getStorageInfo()
                                        confirmKey = null
                                    } else confirmKey = "saves"
                                },
                                onDeleteBuild = {
                                    if (confirmKey == "build") {
                                        deleteBuildAndRefresh()
                                        saveInfo = getStorageInfo()
                                        confirmKey = null
                                    } else confirmKey = "build"
                                },
                                onDeleteNds = {
                                    if (confirmKey == "nds") {
                                        onDeleteNds()
                                        confirmKey = null
                                    } else confirmKey = "nds"
                                }
                            )

                            PopupCategory.CONFIG -> ConfigPageContent(
                                game = game,
                                directLaunch = directLaunch,
                                shadersOn = shadersOn,
                                integerScaling = integerScaling,
                                alwaysDirectLaunch = alwaysDirectLaunch,
                                onToggleDirect = { enabled ->
                                    directLaunch = enabled
                                    profile = profile.copy(directLaunchFromRom = enabled)
                                    onUpdateProfile(profile)
                                },
                                onToggleShaders = { enabled ->
                                    shadersOn = enabled
                                    profile = profile.copy(shadersEnabled = enabled)
                                    onUpdateProfile(profile)
                                },
                                onToggleInteger = { enabled ->
                                    integerScaling = enabled
                                    profile = profile.copy(integerScaling = enabled)
                                    onUpdateProfile(profile)
                                },
                                onOpenFullConfig = onOpenProfile
                            )

                            PopupCategory.HOME -> {}
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CartridgeHero(
    game: GameEntry,
    reduceMotion: Boolean,
    surface: Color
) {
    val c = FlipColors.current
    Box(
        modifier = Modifier
            .size(width = 164.dp, height = 156.dp)
            // Two cheap gradient fills behind the TextureView: an accent wash that bleeds around the
            // opaque cartridge view, plus a soft dark pool that grounds it. The view itself stays
            // flat-filled with the card surface, so there is no visible rectangle seam.
            .drawBehind {
                val glowAlpha = if (c.isDark) 0.34f else 0.16f
                drawRoundRect(
                    brush = Brush.radialGradient(
                        0f to c.primary.copy(alpha = glowAlpha),
                        0.55f to c.primary.copy(alpha = glowAlpha * 0.70f),
                        0.85f to c.primary.copy(alpha = glowAlpha * 0.30f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.5f, size.height * 0.44f),
                        radius = size.minDimension * 0.55f
                    ),
                    size = size,
                    cornerRadius = CornerRadius(30.dp.toPx(), 30.dp.toPx())
                )
                // Grounding pool: circle centered so it reaches zero exactly at the bottom edge,
                // which keeps the falloff soft on every side (no hard cut at the box boundary).
                val groundRadius = size.width * 0.27f
                drawRect(
                    brush = Brush.radialGradient(
                        0f to Color.Black.copy(alpha = if (c.isDark) 0.50f else 0.20f),
                        0.55f to Color.Black.copy(alpha = if (c.isDark) 0.28f else 0.11f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.5f, size.height - groundRadius),
                        radius = groundRadius
                    ),
                    size = size
                )
            },
        contentAlignment = Alignment.TopCenter
    ) {
        Cartridge3D(
            game = game,
            backgroundColor = surface,
            spin = !reduceMotion,
            spinPeriodMs = 16000L,
            modifier = Modifier
                .padding(top = 2.dp)
                .width(138.dp)
                .height(142.dp)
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
    // Focus ring sits 3dp outside the filled pill so it stays clearly visible on every palette
    Box(
        modifier = Modifier
            .padding(3.dp)
            .flipFocusOutline(focused = focused, cornerRadius = ControlRadius + 3.dp, unfocusedColor = Color.Transparent)
    ) {
        Row(
            modifier = Modifier
                .focusRequester(focusRequester)
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(ControlRadius))
                .background(bg)
                .onFocusChanged { focused = it.isFocused && enabled }
                .flipControllerClick(enabled = enabled, onClickLabel = title) { onClick() }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = if (enabled) c.onPrimary else c.textMuted, modifier = Modifier.size(15.dp))
            Text(title, color = if (enabled) c.onPrimary else c.textMuted, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, maxLines = 1)
        }
    }
}

@Composable
private fun BuildPrimaryAction(
    title: String,
    icon: ImageVector,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .padding(3.dp)
            .flipFocusOutline(focused = focused, cornerRadius = ControlRadius + 3.dp, unfocusedColor = Color.Transparent)
    ) {
        Row(
            modifier = Modifier
                .focusRequester(focusRequester)
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(ControlRadius))
                .background(c.primary)
                .onFocusChanged { focused = it.isFocused }
                .flipControllerClick(onClickLabel = title) { onClick() }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(15.dp))
            Text(title, color = c.onPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, maxLines = 1)
        }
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
            focused -> lerp(c.surfaceElevated, c.primary, 0.10f)
            highlighted -> lerp(c.surfaceElevated, c.primary, 0.07f)
            else -> c.surfaceElevated
        },
        animationSpec = tween(140),
        label = "tileBg"
    )
    val tileEdge by animateColorAsState(
        targetValue = when {
            focused -> c.primary.copy(alpha = 0.55f)
            highlighted -> c.primary.copy(alpha = 0.34f)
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
            // Soft accent wash sweeping in from the badge side when selected or focused
            .then(
                if (active) {
                    Modifier.background(
                        Brush.horizontalGradient(
                            listOf(
                                c.primary.copy(alpha = if (focused) 0.14f else 0.09f),
                                Color.Transparent
                            )
                        )
                    )
                } else {
                    Modifier
                }
            )
            .border(1.dp, tileEdge, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(BadgeRadius))
                .background(if (active) c.primary.copy(alpha = 0.16f) else c.surface)
                .border(
                    1.dp,
                    if (active) c.primary.copy(alpha = 0.30f) else c.border.copy(alpha = 0.8f),
                    RoundedCornerShape(BadgeRadius)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = if (active) c.primary else c.textMuted, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = c.textMuted, fontSize = 9.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 12.sp)
        }
        if (highlighted) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(c.primary)
            )
        }
    }
}

@Composable
private fun PopupPageHeader(
    title: String,
    gameTitle: String,
    focusRequester: FocusRequester,
    closeEnabled: Boolean = true,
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
                .flipControllerClick(onClickLabel = "Back to game menu") { onBack() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.text, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 0.1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(gameTitle, color = c.textMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        var closeFocused by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .size(36.dp)
                .flipFocusOutline(focused = closeFocused && closeEnabled, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
                .clip(RoundedCornerShape(ControlRadius))
                .background(c.surfaceElevated)
                .border(1.dp, c.border, RoundedCornerShape(ControlRadius))
                .onFocusChanged { closeFocused = it.isFocused }
                .flipControllerClick(enabled = closeEnabled, onClickLabel = "Close menu") { onClose() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = if (closeEnabled) c.text else c.textDim, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun BuildPageContent(
    game: GameEntry,
    justBuilt: Boolean,
    building: Boolean,
    buildProgress: BuildProgress?,
    removeOriginal: Boolean,
    directLaunch: Boolean,
    aotBlocks: Int,
    buildPrimaryFocus: FocusRequester,
    onToggleRemoveOriginal: (Boolean) -> Unit,
    onPlay: () -> Unit,
    onBuild: () -> Unit,
    onDeleteBuild: () -> Unit,
    onOpenConfig: () -> Unit
) {
    val c = FlipColors.current
    if (building) {
        BuildProgressPanel(buildProgress)
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PanelRadius))
            .background(c.surfaceElevated)
            .border(1.dp, c.border, RoundedCornerShape(PanelRadius))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { PopupMeta("STATUS", if (justBuilt) "BUILT" else "NOT BUILT") }
            Box(Modifier.weight(1f)) { PopupMeta("FORMAT", "AOT v2") }
            Box(Modifier.weight(1f)) { PopupMeta("BLOCKS", aotBlocks.toString()) }
            Box(Modifier.weight(1f)) { PopupMeta("CODE", game.gameCode) }
        }
        if (game.staticTotalBlocks > 0) {
            val staticPctTenths = game.staticEligibleBlocks.toLong() * 1000L / game.staticTotalBlocks.toLong()
            Text(
                "Static codegen (Phase 4a): ${game.staticEligibleBlocks}/${game.staticTotalBlocks} blocks " +
                    "(${staticPctTenths / 10}.${staticPctTenths % 10}%) • planned ARMv4T/Thumb-1 subset, still ARM64 JIT",
                color = c.textMuted,
                fontSize = 8.5.sp,
                lineHeight = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!justBuilt && !game.sourceUri.isNullOrBlank()) {
            var checkFocused by remember { mutableStateOf(false) }
            val checkShape = RoundedCornerShape(ControlRadius)
            val checkBg by animateColorAsState(
                targetValue = if (checkFocused) lerp(c.surfaceElevated, c.primary, 0.09f) else Color.Transparent,
                animationSpec = tween(140),
                label = "checkBg"
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .flipFocusOutline(focused = checkFocused, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
                    .clip(checkShape)
                    .background(checkBg)
                    .onFocusChanged { checkFocused = it.isFocused }
                    .flipControllerClick(onClickLabel = "Remove original nds after build") { onToggleRemoveOriginal(!removeOriginal) }
            ) {
                Checkbox(checked = removeOriginal, onCheckedChange = null)
                Text("Remove original .nds after verified build", color = c.textMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        BuildPrimaryAction(
            title = when {
                justBuilt -> "PLAY"
                directLaunch -> "PLAY FROM ROM"
                else -> "BUILD & PLAY"
            },
            icon = if (justBuilt || directLaunch) Icons.Default.PlayArrow else Icons.Default.Build,
            focusRequester = buildPrimaryFocus,
            onClick = when {
                justBuilt -> onPlay
                directLaunch -> onPlay
                else -> onBuild
            }
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        if (justBuilt) {
            SmallActionButton(
                icon = Icons.Default.Delete,
                label = "DELETE BUILD",
                destructive = true,
                modifier = Modifier.weight(1f),
                onClick = onDeleteBuild
            )
        } else if (directLaunch) {
            SmallActionButton(
                icon = Icons.Default.Build,
                label = "BUILD NATIVE",
                modifier = Modifier.weight(1f),
                onClick = onBuild
            )
        }
        SmallActionButton(
            icon = Icons.Default.Tune,
            label = "FULL CONFIG",
            modifier = Modifier.weight(1f),
            onClick = onOpenConfig
        )
    }

    Text(
        "Builds compile into your selected Builds folder under ${game.buildFolderName}/ and launch directly from there.",
        color = c.textDim,
        fontSize = 10.sp,
        lineHeight = 14.sp
    )
}

@Composable
private fun StoragePageContent(
    game: GameEntry,
    justBuilt: Boolean,
    saveInfo: Pair<Long, Int>,
    confirmKey: String?,
    sizeMb: Long,
    onDeleteSaves: () -> Unit,
    onDeleteBuild: () -> Unit,
    onDeleteNds: () -> Unit
) {
    val c = FlipColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PanelRadius))
            .background(c.surfaceElevated)
            .border(1.dp, c.border, RoundedCornerShape(PanelRadius))
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StorageRow("Cartridge payload", "$sizeMb MB")
        StorageRow("Native build", if (justBuilt) "Ready in ${game.buildFolderName}/" else "Not built")
        StorageRow("Battery save", "${saveInfo.first / 1024} KB")
        StorageRow("Save states", "${saveInfo.second} saved")
        StorageRow("Original .nds", if (!game.sourceUri.isNullOrBlank()) "Available in ROM folder" else "Removed or not linked")
    }
    SmallActionButton(
        icon = Icons.Default.Delete,
        label = if (confirmKey == "saves") "CONFIRM: DELETE SAVES & STATES" else "DELETE SAVES & STATES",
        destructive = true,
        modifier = Modifier.fillMaxWidth(),
        onClick = onDeleteSaves
    )
    if (justBuilt) {
        SmallActionButton(
            icon = Icons.Default.Delete,
            label = if (confirmKey == "build") "CONFIRM: DELETE NATIVE BUILD" else "DELETE NATIVE BUILD",
            destructive = true,
            modifier = Modifier.fillMaxWidth(),
            onClick = onDeleteBuild
        )
    }
    if (!game.sourceUri.isNullOrBlank()) {
        SmallActionButton(
            icon = Icons.Default.Delete,
            label = if (confirmKey == "nds") "CONFIRM: DELETE ORIGINAL .NDS" else "DELETE ORIGINAL .NDS",
            destructive = true,
            modifier = Modifier.fillMaxWidth(),
            onClick = onDeleteNds
        )
    }
    Text(
        "Deletions are confirmed with a second press and never touch anything you did not pick.",
        color = c.textDim,
        fontSize = 10.sp
    )
}

@Composable
private fun StorageRow(label: String, value: String) {
    val c = FlipColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = c.textMuted, fontSize = 10.5.sp, modifier = Modifier.weight(1f))
        Text(value, color = c.text, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.35f), textAlign = TextAlign.End)
    }
}

@Composable
private fun ConfigPageContent(
    game: GameEntry,
    directLaunch: Boolean,
    shadersOn: Boolean,
    integerScaling: Boolean,
    alwaysDirectLaunch: Boolean,
    onToggleDirect: (Boolean) -> Unit,
    onToggleShaders: (Boolean) -> Unit,
    onToggleInteger: (Boolean) -> Unit,
    onOpenFullConfig: () -> Unit
) {
    val c = FlipColors.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PopupToggleRow(
            title = "Launch straight from ROM",
            subtitle = if (alwaysDirectLaunch) "Always Direct is enabled in Settings" else "Skip the build for this game",
            checked = directLaunch,
            enabled = !alwaysDirectLaunch
        ) { onToggleDirect(it) }
        PopupToggleRow(
            title = "On-Screen Shaders",
            subtitle = "Per-game filter pipeline",
            checked = shadersOn
        ) { onToggleShaders(it) }
        PopupToggleRow(
            title = "Integer Scaling",
            subtitle = "Crisp pixel-perfect multiples",
            checked = integerScaling
        ) { onToggleInteger(it) }
    }
    SmallActionButton(
        icon = Icons.Default.Tune,
        label = "OPEN FULL CONFIG",
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpenFullConfig
    )
    Text(
        "Full config includes shaders, display, audio, controls, button mapping, cheats, save behaviour and performance. Changes save instantly.",
        color = c.textDim,
        fontSize = 10.sp,
        lineHeight = 14.sp
    )
}

@Composable
private fun PopupToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ControlRadius)
    val active = focused && enabled
    val rowBg by animateColorAsState(
        targetValue = if (active) lerp(c.surfaceElevated, c.primary, 0.09f) else c.surfaceElevated,
        animationSpec = tween(140),
        label = "toggleRowBg"
    )
    val rowEdge by animateColorAsState(
        targetValue = if (active) c.primary.copy(alpha = 0.5f) else c.border,
        animationSpec = tween(140),
        label = "toggleRowEdge"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = active, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
            .clip(shape)
            .background(rowBg)
            .border(1.dp, rowEdge, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = title) { onChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = if (enabled) c.text else c.textDim, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = if (enabled) c.textMuted else c.textDim, fontSize = 9.5.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 23.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (checked) (if (enabled) c.primary else c.textDim) else c.surface)
                .border(1.dp, if (checked) (if (enabled) c.primary else c.textDim) else c.border, RoundedCornerShape(12.dp))
                .padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .size(17.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (checked) c.onPrimary else c.textDim)
            )
        }
    }
}

@Composable
private fun SmallActionButton(
    icon: ImageVector,
    label: String,
    destructive: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ControlRadius)
    val accent = if (destructive) c.danger else c.primary
    val btnBg by animateColorAsState(
        targetValue = when {
            focused && destructive -> lerp(c.surfaceElevated, c.danger, 0.12f)
            focused -> lerp(c.surfaceElevated, c.primary, 0.10f)
            else -> c.surfaceElevated
        },
        animationSpec = tween(140),
        label = "btnBg"
    )
    val btnEdge by animateColorAsState(
        targetValue = when {
            focused -> accent.copy(alpha = if (destructive) 0.85f else 0.55f)
            destructive -> c.danger.copy(alpha = 0.55f)
            else -> c.borderStrong.copy(alpha = 0.75f)
        },
        animationSpec = tween(140),
        label = "btnEdge"
    )
    Row(
        modifier = modifier
            .heightIn(min = 38.dp)
            .flipFocusOutline(focused = focused, cornerRadius = ControlRadius, unfocusedColor = Color.Transparent)
            .clip(shape)
            .background(btnBg)
            .border(1.dp, btnEdge, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (destructive) c.danger else c.text, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = if (destructive) c.danger else c.text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.3.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PopupChip(text: String, emphasized: Boolean = false) {
    val c = FlipColors.current
    val shape = RoundedCornerShape(ChipRadius)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (emphasized) c.primary.copy(alpha = 0.14f) else c.surfaceElevated)
            .border(1.dp, if (emphasized) c.primary.copy(alpha = 0.45f) else c.border, shape)
            .padding(horizontal = 8.dp, vertical = 3.5.dp)
    ) {
        Text(text, color = if (emphasized) c.primary else c.textMuted, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1)
    }
}

@Composable
private fun PopupMeta(label: String, value: String) {
    val c = FlipColors.current
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, color = c.textDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.7.sp, maxLines = 1)
        Text(value, color = c.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BuildProgressPanel(progress: BuildProgress?) {
    val c = FlipColors.current
    val fraction = (progress?.progress ?: 0f).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = progress?.stage ?: "Preparing native build",
                color = c.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text("${(fraction * 100).toInt()}%", color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
            color = c.primary,
            trackColor = c.surfaceVariant
        )
        Text(
            text = progress?.detail ?: "Indexing ARM9 & ARM7 code blocks…",
            color = c.textDim,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
