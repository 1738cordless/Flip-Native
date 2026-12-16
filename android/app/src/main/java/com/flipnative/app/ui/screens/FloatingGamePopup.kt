package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.SwapVert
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.flipnative.app.ui.components.DsCartridgeCover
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
    var directLaunch by remember(game.id) { mutableStateOf(alwaysDirectLaunch || game.profile.directLaunchFromRom) }
    var shadersOn by remember(game.id) { mutableStateOf(game.profile.shadersEnabled) }
    var integerScaling by remember(game.id) { mutableStateOf(game.profile.integerScaling) }
    var saveInfo by remember(game.id) { mutableStateOf(getStorageInfo()) }
    var confirmKey by remember(game.id) { mutableStateOf<String?>(null) }

    val homeFocus = remember { FocusRequester() }
    val pageFocus = remember { FocusRequester() }
    val isDsi = game.system.contains("DSi", ignoreCase = true)
    val sizeMb = (game.sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
    val aotBlocks = game.arm9AotBlocks + game.arm7AotBlocks

    BackHandler {
        if (!building) {
            if (page != PopupCategory.HOME) page = PopupCategory.HOME else onDismiss()
        }
    }

    LaunchedEffect(page, building) {
        if (!building) {
            delay(70)
            runCatching { if (page == PopupCategory.HOME) homeFocus.requestFocus() else pageFocus.requestFocus() }
        }
    }
    LaunchedEffect(page, justBuilt) {
        if (page == PopupCategory.STORAGE) saveInfo = getStorageInfo()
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

    // Slow 3D cartridge turn
    val transition = rememberInfiniteTransition(label = "popupCartridgeSpin")
    val spinAngle by transition.animateFloat(
        initialValue = -18f,
        targetValue = 378f,
        animationSpec = infiniteRepeatable(tween(12000, easing = LinearEasing), RepeatMode.Restart),
        label = "popupCartridgeSpinAngle"
    )
    val density = LocalDensity.current.density

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD6000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { if (!building) onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = true,
            enter = scaleIn(initialScale = 0.94f, animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy)) + fadeIn(tween(150)),
            exit = scaleOut(targetScale = 0.95f) + fadeOut(tween(110))
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(24.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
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
                        Box(
                            modifier = Modifier
                                 .width(140.dp)
                                .graphicsLayer {
                                    val angle = if (reduceMotion) 0f else spinAngle
                                    rotationY = angle
                                    cameraDistance = 12f * density
                                    shadowElevation = 16f * density
                                    shape = RoundedCornerShape(12.dp)
                                    clip = false
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            DsCartridgeCover(
                                game = game,
                                focused = false,
                                unsupported = !game.isSupported,
                                modifier = Modifier.width(140.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text(
                                game.cleanTitle,
                                color = c.text,
                                fontWeight = FontWeight.Black,
                                fontSize = 19.sp,
                                lineHeight = 22.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${game.publisher} • ${game.releaseYear} • ${game.gameCode}",
                                color = c.textMuted,
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                PopupChip(if (isDsi) "NINTENDO DSi" else "NINTENDO DS")
                                PopupChip(if (justBuilt) "NATIVE BUILD" else if (directLaunch) "DIRECT ROM" else "ROM", emphasized = justBuilt)
                            }
                            Spacer(Modifier.height(2.dp))
                            PrimaryCategoryTile(
                                title = when {
                                    directLaunch && !justBuilt -> "PLAY FROM ROM"
                                    justBuilt -> "PLAY GAME"
                                    else -> "BUILD & PLAY"
                                },
                                subtitle = when {
                                    directLaunch && !justBuilt -> "Launch straight from your .nds file"
                                    justBuilt -> "Start the compiled native build"
                                    else -> "Compile this game, then keep it ready"
                                },
                                icon = if (justBuilt || directLaunch) Icons.Default.PlayArrow else Icons.Default.Build,
                                focusRequester = homeFocus
                            ) {
                                when {
                                    directLaunch && !justBuilt -> onPlay()
                                    justBuilt -> onPlay()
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
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CategoryTile(
                            icon = Icons.Default.Build,
                            title = "Native Build",
                            subtitle = when {
                                building -> "Compiling…"
                                justBuilt -> "Built • $aotBlocks AOT blocks"
                                else -> "Compile & manage build"
                            },
                            modifier = Modifier.weight(1f)
                        ) { page = PopupCategory.BUILD }
                        CategoryTile(
                            icon = Icons.Default.Storage,
                            title = "Storage & Saves",
                            subtitle = "$sizeMb MB • ${saveInfo.second} states • ${saveInfo.first / 1024} KB save",
                            modifier = Modifier.weight(1f)
                        ) { page = PopupCategory.STORAGE }
                    }
                    // Two under those
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CategoryTile(
                            icon = Icons.Default.Tune,
                            title = "Game Config",
                            subtitle = "Shaders, display, input & launch",
                            modifier = Modifier.weight(1f)
                        ) { page = PopupCategory.CONFIG }
                        CategoryTile(
                            icon = Icons.Default.SwapVert,
                            title = "Launch Options",
                            subtitle = if (directLaunch) "Direct ROM enabled" else "Native build first",
                            highlighted = directLaunch,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (!alwaysDirectLaunch) {
                                directLaunch = !directLaunch
                                onUpdateProfile(game.profile.copy(directLaunchFromRom = directLaunch))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "A SELECT  •  Y OPEN MENU  •  B CLOSE",
                            color = c.textDim,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                    }
                } else {
                    PopupPageHeader(
                        title = page.title,
                        gameTitle = game.cleanTitle,
                        focusRequester = pageFocus,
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
                                    onUpdateProfile(game.profile.copy(directLaunchFromRom = enabled))
                                },
                                onToggleShaders = { enabled ->
                                    shadersOn = enabled
                                    onUpdateProfile(game.profile.copy(shadersEnabled = enabled))
                                },
                                onToggleInteger = { enabled ->
                                    integerScaling = enabled
                                    onUpdateProfile(game.profile.copy(integerScaling = enabled))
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
private fun PrimaryCategoryTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp)
            .focusRequester(focusRequester)
            .flipFocusOutline(focused = focused, cornerRadius = 16.dp, unfocusedColor = c.primary.copy(alpha = 0.55f))
            .clip(RoundedCornerShape(16.dp))
            .background(c.primary)
            .border(1.dp, c.primary, RoundedCornerShape(16.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(c.onPrimary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(21.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1)
            Text(subtitle, color = c.onPrimary.copy(alpha = 0.75f), fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .height(68.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 15.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(15.dp))
            .background(if (highlighted) c.primary.copy(alpha = 0.10f) else c.surfaceElevated)
            .border(1.dp, if (focused) c.primary.copy(alpha = 0.6f) else if (highlighted) c.primary.copy(alpha = 0.45f) else c.border, RoundedCornerShape(15.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = if (highlighted) c.primary else c.text, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = c.textMuted, fontSize = 9.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 11.sp)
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
                .size(40.dp)
                .focusRequester(focusRequester)
                .flipFocusOutline(focused = backFocused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceElevated)
                .border(1.dp, c.borderStrong, RoundedCornerShape(12.dp))
                .onFocusChanged { backFocused = it.isFocused }
                .flipControllerClick(onClickLabel = "Back to game menu") { onBack() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.text, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Black)
            Text(gameTitle, color = c.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        var closeFocused by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .size(40.dp)
                .flipFocusOutline(focused = closeFocused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceElevated)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .onFocusChanged { closeFocused = it.isFocused }
                .flipControllerClick(onClickLabel = "Close menu") { onClose() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = c.text, modifier = Modifier.size(18.dp))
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
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceElevated)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PopupMeta("STATUS", if (justBuilt) "BUILT" else "NOT BUILT")
            PopupMeta("FORMAT", "AOT v2")
            PopupMeta("BLOCKS", aotBlocks.toString())
            PopupMeta("CODE", game.gameCode)
        }
        if (!justBuilt && !game.sourceUri.isNullOrBlank()) {
            var checkFocused by remember { mutableStateOf(false) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .flipFocusOutline(focused = checkFocused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
                    .clip(RoundedCornerShape(10.dp))
                    .onFocusChanged { checkFocused = it.isFocused }
                    .flipControllerClick(onClickLabel = "Remove original nds after build") { onToggleRemoveOriginal(!removeOriginal) }
            ) {
                Checkbox(checked = removeOriginal, onCheckedChange = null)
                Text("Remove original .nds after verified build", color = c.textMuted, fontSize = 11.sp)
            }
        }
    }

    Button(
        onClick = when {
            justBuilt -> onPlay
            directLaunch -> onPlay
            else -> onBuild
        },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(13.dp)
    ) {
        Icon(if (justBuilt || directLaunch) Icons.Default.PlayArrow else Icons.Default.Build, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            when {
                justBuilt -> "PLAY NATIVE BUILD"
                directLaunch -> "PLAY FROM ROM"
                else -> "MAKE NATIVE BUILD"
            },
            fontWeight = FontWeight.Black, letterSpacing = 0.7.sp, fontSize = 13.sp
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
            label = "GAME CONFIG",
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
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceElevated)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("STORAGE", color = c.textDim, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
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
        Text(label, color = c.textMuted, fontSize = 11.sp)
        Text(value, color = c.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceElevated)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Text("GAME CONFIG", color = c.textDim, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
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
        label = "OPEN FULL GAME CONFIG",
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = title) { onChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = if (enabled) c.text else c.textDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = c.textMuted, fontSize = 9.5.sp)
        }
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 23.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (checked) c.primary else c.surface)
                .border(1.dp, if (checked) c.primary else c.border, RoundedCornerShape(12.dp))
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
    Row(
        modifier = modifier
            .height(42.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(12.dp))
            .background(c.surfaceElevated)
            .border(1.dp, if (destructive) c.danger.copy(alpha = 0.65f) else c.borderStrong, RoundedCornerShape(12.dp))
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
            fontSize = 9.5.sp,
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
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (emphasized) c.primary else c.surfaceElevated)
            .border(1.dp, if (emphasized) c.primary else c.border, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Text(text, color = if (emphasized) c.onPrimary else c.textMuted, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp, maxLines = 1)
    }
}

@Composable
private fun PopupMeta(label: String, value: String) {
    val c = FlipColors.current
    Column {
        Text(label, color = c.textDim, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
        Text(value, color = c.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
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
