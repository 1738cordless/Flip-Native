package com.flipnative.app.ui.screens

import android.graphics.BitmapFactory
import android.os.Build
import android.view.MotionEvent
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.flipnative.app.BuildConfig
import com.flipnative.app.data.BenchmarkHistory
import com.flipnative.app.data.BenchmarkSnapshot
import com.flipnative.app.data.ComparisonNote
import com.flipnative.app.data.StaticCoreDiagnostics
import com.flipnative.app.data.StaticCoreStats
import com.flipnative.app.engine.DsButton
import com.flipnative.app.engine.DsScreenRenderer
import com.flipnative.app.engine.FlipNativeBridge
import com.flipnative.app.engine.FlipSessionController
import com.flipnative.app.engine.GamepadMapper
import com.flipnative.app.engine.GlTextureHost
import com.flipnative.app.engine.SingleDisplayRole
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.BatteryPerfMode
import com.flipnative.app.model.FastForwardMode
import com.flipnative.app.model.GameEntry
import com.flipnative.app.model.GameProfile
import com.flipnative.app.model.ScreenLayoutMode
import com.flipnative.app.model.ShaderProfile
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.TouchControlsOverlay
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.*
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class HomeTile(val icon: ImageVector, val title: String, val subtitle: String, val page: MenuPage)

private enum class MenuPage(val title: String) {
    HOME("In-Game Menu"),
    SAVES("Save States"),
    VIDEO("Video & Shaders"),
    LAYOUT("Screen Layout"),
    AUDIO("Audio & System"),
    CONTROLS("Controls & Buttons"),
    CHEATS("Cheats"),
    BENCH("Benchmark")
}

@Composable
fun PlayScreen(
    game: GameEntry,
    session: FlipSessionController,
    gamepadMapper: GamepadMapper,
    gamepadConnected: Boolean,
    settings: AppSettings,
    onSetStaticCoreExperimental: (Boolean) -> Unit,
    shaderProfiles: List<ShaderProfile>,
    resolveShaderSource: (GameProfile) -> String,
    dualScreenActive: Boolean,
    screensSwapped: Boolean,
    layoutMode: ScreenLayoutMode,
    menuOpen: Boolean,
    menuPageId: String,
    onMenuPageChange: (String) -> Unit,
    onSwapScreens: () -> Unit,
    onSelectLayout: (ScreenLayoutMode) -> Unit,
    onUpdateGameProfile: (GameProfile) -> Unit,
    onShaderUpdated: (String) -> Unit,
    onToggleMenu: (Boolean) -> Unit,
    onSaveState: (Int) -> Boolean,
    onLoadState: (Int) -> Boolean,
    hasSaveState: (Int) -> Boolean,
    stateThumbPath: (Int) -> String?,
    stateSavedAt: (Int) -> Long,
    onScreenshot: () -> Boolean,
    onExportStates: () -> Unit,
    onImportStates: () -> Unit,
    onImportCheatFile: () -> Unit,
    capturingButton: DsButton?,
    onBeginButtonCapture: (DsButton) -> Unit,
    onCancelButtonCapture: () -> Unit,
    onShareLogs: () -> Unit,
    onShareBenchmark: (String) -> Unit,
    onExitGame: () -> Unit
) {
    var telemetry by remember { mutableStateOf(com.flipnative.app.engine.SessionTelemetry()) }
    var lidClosed by remember { mutableStateOf(false) }
    var micActive by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { FlipNativeBridge.nativeSetLidClosed(false) }
            runCatching { FlipNativeBridge.nativeSetMicBlow(false) }
        }
    }

    var currentProfile by remember(game.gameCode) { mutableStateOf(game.profile) }
    LaunchedEffect(game.profile) {
        if (game.profile != currentProfile) currentProfile = game.profile
    }

    fun mutateProfile(transform: GameProfile.() -> GameProfile) {
        val updated = currentProfile.transform()
        currentProfile = updated
        onUpdateGameProfile(updated)
    }

    val renderer = remember(game.id, dualScreenActive) {
        val role = if (dualScreenActive) SingleDisplayRole.TOP_ONLY else SingleDisplayRole.DUAL_PANEL
        DsScreenRenderer(session, role).apply {
            setFragmentShaderSource(resolveShaderSource(currentProfile))
            integerScaling = currentProfile.integerScaling
            keepAspectRatio = currentProfile.keepAspectRatio
            outputScale = currentProfile.outputScale
        }
    }
    LaunchedEffect(screensSwapped) { renderer.screensSwapped = screensSwapped }
    LaunchedEffect(layoutMode) { renderer.layoutMode = layoutMode }
    LaunchedEffect(currentProfile.integerScaling, currentProfile.keepAspectRatio, currentProfile.outputScale) {
        renderer.integerScaling = currentProfile.integerScaling
        renderer.keepAspectRatio = currentProfile.keepAspectRatio
        renderer.outputScale = currentProfile.outputScale
    }
    LaunchedEffect(Unit) {
        while (true) {
            telemetry = session.getTelemetry()
            delay(250)
        }
    }

    val menuFirstFocus = remember { FocusRequester() }
    var saveFeedback by remember { mutableStateOf<String?>(null) }
    var actionNote by remember { mutableStateOf<String?>(null) }
    var slotRefresh by remember { mutableIntStateOf(0) }
    val slotSaved = remember(slotRefresh, game.id, menuOpen) {
        (1..8).associateWith { slot -> runCatching { hasSaveState(slot) }.getOrDefault(false) }
    }
    val slotThumbs = remember(slotRefresh, game.id, menuOpen) {
        (1..8).associateWith { slot ->
            val path = runCatching { stateThumbPath(slot) }.getOrNull()
            if (slotSaved[slot] == true && !path.isNullOrBlank()) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            } else null
        }
    }
    val slotTimes = remember(slotRefresh, game.id, menuOpen) {
        (1..8).associateWith { slot -> runCatching { stateSavedAt(slot) }.getOrDefault(0L) }
    }
    var selectedSlot by remember { mutableIntStateOf(1) }

    val page = remember(menuPageId) { MenuPage.entries.firstOrNull { it.name == menuPageId } ?: MenuPage.HOME }

    LaunchedEffect(menuOpen, page) {
        if (menuOpen) {
            delay(280)
            runCatching { menuFirstFocus.requestFocus() }
        }
    }
    LaunchedEffect(menuOpen) {
        if (menuOpen) slotRefresh++
    }
    LaunchedEffect(saveFeedback) {
        if (saveFeedback != null) {
            delay(2400)
            saveFeedback = null
        }
    }
    LaunchedEffect(actionNote) {
        if (actionNote != null) {
            delay(2600)
            actionNote = null
        }
    }

    fun resumeGame() {
        session.setPaused(false)
        onToggleMenu(false)
    }

    fun saveSlot(slot: Int) {
        val ok = onSaveState(slot)
        slotRefresh++
        saveFeedback = if (ok) "Saved to Slot $slot" else "Could not save Slot $slot"
    }

    fun loadSlot(slot: Int) {
        val ok = onLoadState(slot)
        slotRefresh++
        saveFeedback = if (ok) "Loaded Slot $slot" else "Slot $slot is empty"
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Fullscreen GLES 3.0 viewport rendered through TextureView so it is always visible
        // in-order beneath Compose overlays (no SurfaceView z-order black screen).
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GlTextureHost(ctx, renderer).apply {
                    setOnTouchListener { _, event ->
                        if (menuOpen) return@setOnTouchListener false
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                                val pt = renderer.mapTouchToDs(event.x, event.y)
                                if (pt != null) FlipNativeBridge.nativeTouchScreen(pt.first, pt.second)
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> FlipNativeBridge.nativeReleaseScreen()
                        }
                        true
                    }
                }
            },
            onRelease = { (it as? GlTextureHost)?.stopRenderThread() }
        )

        if (!currentProfile.hideAllUi && currentProfile.showPerfHud && !menuOpen) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA000000))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(8.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("%.0f FPS".format(telemetry.fps), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("%.1fms".format(telemetry.frameMs), color = FlipTextMuted, fontSize = 10.sp)
                if (telemetry.fastForward) Text("FF", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                if (dualScreenActive) Text("2-DISP", color = FlipTextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }

        TouchControlsOverlay(
            showControls = !currentProfile.hideAllUi &&
                settings.showTouchControls &&
                currentProfile.showTouchControls &&
                settings.touchOpacity > 0.01f &&
                !menuOpen &&
                !(settings.autoHideTouchOnGamepad && gamepadConnected),
            opacity = settings.touchOpacity,
            hapticsEnabled = currentProfile.vibrationEnabled && settings.vibrationEnabled,
            scale = settings.touchControlScale,
            leftHanded = settings.leftHandedTouch,
            micEnabled = currentProfile.micSource == "blow",
            onMicBlow = { active -> micActive = active; FlipNativeBridge.nativeSetMicBlow(active) },
            onButtonChange = { btn, down -> gamepadMapper.setTouchButton(btn, down) }
        )
        // Sleep-mode indicator when the DS lid is closed
        if (lidClosed && !menuOpen) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(FlipSurfaceElevated.copy(alpha = 0.94f))
                    .border(1.dp, FlipPrimary.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text("LID CLOSED  •  SLEEP MODE", color = FlipText, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            }
        }

        // Quick Menu Overlay — page based sections
        val compactMenu = LocalConfiguration.current.screenHeightDp < 480
        AnimatedVisibility(
            visible = menuOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xC8000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { resumeGame() },
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = menuOpen,
                    enter = scaleIn(
                        initialScale = 0.92f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                    ) + fadeIn(tween(180)),
                    exit = scaleOut(targetScale = 0.95f, animationSpec = tween(120)) + fadeOut(tween(120))
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = if (compactMenu) 8.dp else 24.dp)
                            .fillMaxWidth()
                            .widthIn(max = 480.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(FlipSurface)
                            .border(1.dp, FlipBorderStrong, RoundedCornerShape(24.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(if (compactMenu) 10.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compactMenu) 7.dp else 10.dp)
                    ) {
                        QuickMenuHeader(
                            game = game,
                            page = page,
                            focusRequester = menuFirstFocus,
                            onBack = {
                                if (capturingButton != null) onCancelButtonCapture()
                                else onMenuPageChange(MenuPage.HOME.name)
                            },
                            onResume = { resumeGame() },
                            onExit = onExitGame,
                            onScreenshot = { onScreenshot() }
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(if (compactMenu) 7.dp else 10.dp)
                        ) {
                            if (actionNote != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(FlipPrimary.copy(alpha = 0.14f))
                                        .border(1.dp, FlipPrimary.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(12.dp))
                                    Text(actionNote ?: "", color = FlipText, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                            AnimatedContent(
                                targetState = page,
                                transitionSpec = {
                                    (fadeIn(tween(170)) + slideInHorizontally(tween(190)) { it / 14 }) togetherWith
                                        (fadeOut(tween(110)) + slideOutHorizontally(tween(140)) { -it / 18 })
                                },
                                label = "quickMenuPage"
                            ) { activePage ->
                            when (activePage) {
                                MenuPage.HOME -> QuickMenuHome(
                                    game = game,
                                    profile = currentProfile,
                                    savedCount = slotSaved.count { it.value },
                                    staticCoreEnabled = settings.staticCoreExperimental,
                                    onDisableStaticCore = { onSetStaticCoreExperimental(false) },
                                    onOpenPage = { onMenuPageChange(it.name) },
                                    onScreenshot = {
                                        val ok = onScreenshot()
                                        actionNote = if (ok) "Screenshot saved to Pictures/Flip Native" else "Screenshot failed"
                                    },
                                    onShareLogs = onShareLogs
                                )

                                MenuPage.SAVES -> SaveStatesPage(
                                    slotSaved = slotSaved,
                                    slotThumbs = slotThumbs,
                                    slotTimes = slotTimes,
                                    selectedSlot = selectedSlot,
                                    onSelectSlot = { selectedSlot = it },
                                    saveFeedback = saveFeedback,
                                    actionNote = actionNote,
                                    autoSaveOnExit = currentProfile.autoSaveOnExit,
                                    onToggleAutoSave = { enabled -> mutateProfile { copy(autoSaveOnExit = enabled) } },
                                    onSaveSlot = { saveSlot(selectedSlot) },
                                    onLoadSlot = { loadSlot(selectedSlot) },
                                    onExportStates = onExportStates,
                                    onImportStates = onImportStates
                                )

                                MenuPage.VIDEO -> VideoPage(
                                    profile = currentProfile,
                                    shaderProfiles = shaderProfiles,
                                    onMutate = { transform ->
                                        val updated = currentProfile.transform()
                                        currentProfile = updated
                                        onUpdateGameProfile(updated)
                                        val glsl = resolveShaderSource(updated)
                                        renderer.setFragmentShaderSource(glsl)
                                        onShaderUpdated(glsl)
                                    }
                                )

                                MenuPage.LAYOUT -> LayoutPage(
                                    profile = currentProfile,
                                    layoutMode = layoutMode,
                                    dualScreenActive = dualScreenActive,
                                    onSelectLayout = { mode ->
                                        onSelectLayout(mode)
                                        mutateProfile { copy(defaultLayout = mode) }
                                    },
                                    onSwapScreens = onSwapScreens,
                                    onToggleSwapped = { swapped -> mutateProfile { copy(screensSwapped = swapped) } }
                                )

                                MenuPage.AUDIO -> AudioSystemPage(
                                    profile = currentProfile,
                                    lidClosed = lidClosed,
                                    onToggleLid = { closed ->
                                        lidClosed = closed
                                        FlipNativeBridge.nativeSetLidClosed(closed)
                                    },
                                    onMutate = { transform -> mutateProfile(transform) }
                                )

                                MenuPage.CONTROLS -> ControlsPage(
                                    profile = currentProfile,
                                    gamepadConnected = gamepadConnected,
                                    settings = settings,
                                    capturingButton = capturingButton,
                                    onMutate = { transform -> mutateProfile(transform) },
                                    onBeginButtonCapture = onBeginButtonCapture,
                                    onCancelButtonCapture = onCancelButtonCapture
                                )

                                MenuPage.CHEATS -> CheatsPage(
                                    profile = currentProfile,
                                    onMutate = { transform -> mutateProfile(transform) },
                                    onImportCheatFile = onImportCheatFile,
                                    onApplyCheats = { text, enabled -> session.setCheats(text, enabled) }
                                )

                                MenuPage.BENCH -> BenchmarkPage(
                                    game = game,
                                    profile = currentProfile,
                                    session = session,
                                    staticCoreEnabled = settings.staticCoreExperimental,
                                    onSetStaticCore = onSetStaticCoreExperimental,
                                    menuOpen = menuOpen,
                                    onShareBenchmark = onShareBenchmark
                                )
                            }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickMenuHeader(
    game: GameEntry,
    page: MenuPage,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onResume: () -> Unit,
    onExit: () -> Unit,
    onScreenshot: () -> Unit
) {
    val c = FlipColors.current
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val actionSize = if (compact) 38 else 44
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
        ) {
            if (page != MenuPage.HOME) {
                TopIconAction(icon = Icons.AutoMirrored.Filled.ArrowBack, label = "Back to menu", size = actionSize, onClick = onBack)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(page.title, color = c.text, fontWeight = FontWeight.Black, fontSize = if (compact) 15.sp else 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        game.cleanTitle + "  •  " + (if (game.isBuilt) "NATIVE BUILD" else "DIRECT ROM"),
                        color = c.textMuted,
                        fontSize = if (compact) 10.sp else 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(if (compact) 42.dp else 62.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(c.surfaceElevated)
                        .border(1.dp, c.borderStrong, RoundedCornerShape(15.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (game.icon != null) {
                        Image(
                            bitmap = game.icon.asImageBitmap(),
                            contentDescription = null,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxSize().padding(if (compact) 4.dp else 6.dp)
                        )
                    } else {
                        Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = c.primary, modifier = Modifier.size(if (compact) 20.dp else 28.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp)) {
                    Text(
                        text = game.cleanTitle,
                        color = c.text,
                        fontWeight = FontWeight.Black,
                        fontSize = if (compact) 15.sp else 18.sp,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${game.gameCode} • ${game.system} • ${if (game.isBuilt) "NATIVE BUILD" else "DIRECT ROM"}",
                        color = c.textMuted,
                        fontSize = if (compact) 10.sp else 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        // Action bar: Resume + Close side by side, then camera box (same size as X), then X
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 7.dp)
        ) {
            TopMenuAction(
                label = "Resume",
                icon = Icons.Default.PlayArrow,
                primary = true,
                height = actionSize,
                fontSize = 12f,
                focusRequester = focusRequester,
                modifier = Modifier.weight(1.25f),
                onClick = onResume
            )
            TopMenuAction(
                label = "Exit",
                icon = Icons.AutoMirrored.Filled.ExitToApp,
                danger = true,
                height = actionSize,
                fontSize = 12f,
                modifier = Modifier.weight(1f),
                onClick = onExit
            )
            TopIconAction(
                icon = Icons.Default.PhotoCamera,
                label = "Screenshot",
                size = actionSize,
                highlighted = true,
                onClick = onScreenshot
            )
            TopIconAction(icon = Icons.Default.Close, label = "Close menu", size = actionSize, onClick = onResume)
        }
    }
}

@Composable
private fun QuickMenuHome(
    game: GameEntry,
    profile: GameProfile,
    savedCount: Int,
    staticCoreEnabled: Boolean,
    onDisableStaticCore: () -> Unit,
    onOpenPage: (MenuPage) -> Unit,
    onScreenshot: () -> Unit,
    onShareLogs: () -> Unit
) {
    val tiles = listOf(
        HomeTile(Icons.Default.Save, "Save States", "${savedCount} of 8 used", MenuPage.SAVES),
        HomeTile(Icons.Default.ScreenshotMonitor, "Video & Shaders", profile.shaderProfile.replace('_', ' '), MenuPage.VIDEO),
        HomeTile(Icons.Default.GridOn, "Screen Layout", profile.defaultLayout.label, MenuPage.LAYOUT),
        HomeTile(Icons.Default.VolumeUp, "Audio & System", "Mic ${profile.micSource} • FF ${if (profile.fastForwardSpeedCap > 1) "${profile.fastForwardSpeedCap}x" else "Max"}", MenuPage.AUDIO),
        HomeTile(Icons.Default.Gamepad, "Controls & Buttons", "Mapping • Vibration ${if (profile.vibrationEnabled) "on" else "off"}", MenuPage.CONTROLS),
        HomeTile(Icons.Default.BugReport, "Cheats", if (profile.cheatsEnabled) "Enabled • ${profile.cheatText.lines().count { it.isNotBlank() }} lines" else "Action Replay codes", MenuPage.CHEATS)
    )
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val tileHeight = if (compact) 56 else 88
    val rowGap = if (compact) 6.dp else 9.dp
    Column(verticalArrangement = Arrangement.spacedBy(rowGap), modifier = Modifier.fillMaxWidth()) {
        if (staticCoreEnabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FlipRed.copy(alpha = 0.12f))
                    .border(1.dp, FlipRed.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    "STATIC CORE (EXPERIMENTAL) IS ON",
                    color = FlipRed,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
                Text(
                    "Verified ARM/Thumb blocks run as native ARM64 with automatic JIT fallback. If you see glitches, timing/audio problems or crashes, turn it off — the game goes back to the normal ARM64 JIT.",
                    color = FlipText,
                    fontSize = 8.5.sp,
                    lineHeight = 11.sp
                )
                MenuActionButton(
                    label = "TURN OFF STATIC CORE",
                    icon = Icons.Default.Close,
                    modifier = Modifier.fillMaxWidth()
                ) { onDisableStaticCore() }
            }
        }
        for (row in 0 until 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp), modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 2) {
                    val tile = tiles[row * 2 + col]
                    MenuNavTile(
                        icon = tile.icon,
                        title = tile.title,
                        subtitle = tile.subtitle,
                        height = tileHeight,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenPage(tile.page) }
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            QuickMenuFooterButton(
                icon = Icons.Default.Share,
                label = "Share Diagnostics Logs",
                compact = compact,
                modifier = Modifier.weight(1f)
            ) { onShareLogs() }
            QuickMenuFooterButton(
                icon = Icons.Default.Speed,
                label = "Benchmark",
                compact = compact,
                modifier = Modifier.weight(1f)
            ) { onOpenPage(MenuPage.BENCH) }
        }
    }
}

@Composable
private fun QuickMenuFooterButton(
    icon: ImageVector,
    label: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val c = FlipColors.current
    Row(
        modifier = modifier
            .height(if (compact) 32.dp else 38.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(if (focused) c.primary.copy(alpha = 0.08f) else c.bg)
            .border(1.dp, if (focused) c.primary.copy(alpha = 0.55f) else c.border, RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (focused) c.primary else c.textMuted,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            color = if (focused) c.text else c.textMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.bringFocusedIntoView(focused: Boolean): Modifier {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(focused) {
        if (focused) {
            runCatching { requester.bringIntoView() }
        }
    }
    return this.bringIntoViewRequester(requester)
}

/** Scrolls a newly composed block (e.g. the inline note keyboard) into view after layout. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.bringIntoViewOnCompose(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { requester.bringIntoView() }
    }
    return this.bringIntoViewRequester(requester)
}

@Composable
private fun MenuNavTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    height: Int = 88,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val base = modifier
        .height(height.dp)
        .flipFocusOutline(focused = focused, cornerRadius = 15.dp, unfocusedColor = Color.Transparent)
        .clip(RoundedCornerShape(15.dp))
        .background(if (focused) FlipPrimary.copy(alpha = 0.08f) else FlipSurfaceElevated)
        .border(1.dp, if (focused) FlipPrimary.copy(alpha = 0.55f) else FlipBorder, RoundedCornerShape(15.dp))
        .onFocusChanged { focused = it.isFocused }
        .bringFocusedIntoView(focused)
        .flipControllerClick(onClickLabel = title) { onClick() }
    if (compact) {
        Row(
            modifier = base.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(FlipBg)
                    .border(1.dp, FlipBorder, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(14.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, color = FlipText, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = FlipTextMuted, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    } else {
        Column(modifier = base.padding(11.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(FlipBg)
                    .border(1.dp, FlipBorder, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(16.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(title, color = FlipText, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = FlipTextMuted, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SaveStatesPage(
    slotSaved: Map<Int, Boolean>,
    slotThumbs: Map<Int, ImageBitmap?>,
    slotTimes: Map<Int, Long>,
    selectedSlot: Int,
    onSelectSlot: (Int) -> Unit,
    saveFeedback: String?,
    actionNote: String?,
    autoSaveOnExit: Boolean,
    onToggleAutoSave: (Boolean) -> Unit,
    onSaveSlot: () -> Unit,
    onLoadSlot: () -> Unit,
    onExportStates: () -> Unit,
    onImportStates: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("${slotSaved.count { it.value }} OF 8 SLOTS USED", color = FlipTextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1)
        if (saveFeedback != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(11.dp))
                Text(saveFeedback, color = FlipText, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }

    // 8 blocks: two clean rows of four
    val compact = LocalConfiguration.current.screenHeightDp < 480
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)) {
        for (row in 0 until 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp), modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 4) {
                    val slot = row * 4 + col + 1
                    SaveSlotBlock(
                        slot = slot,
                        saved = slotSaved[slot] == true,
                        thumbnail = slotThumbs[slot],
                        timestamp = slotTimes[slot] ?: 0L,
                        selected = selectedSlot == slot,
                        compact = compact,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectSlot(slot) }
                    )
                }
            }
        }
    }
    if (slotSaved.none { it.value }) {
        Text(
            "No save states yet — select a slot, then press Save to capture this screen.",
            color = FlipTextMuted,
            fontSize = 10.5.sp,
            lineHeight = 14.sp
        )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
        MenuActionButton(
            label = if (slotSaved[selectedSlot] == true) "OVERWRITE SLOT $selectedSlot" else "SAVE TO SLOT $selectedSlot",
            icon = Icons.Default.Save,
            primary = true,
            modifier = Modifier.weight(1f),
            onClick = onSaveSlot
        )
        MenuActionButton(
            label = "LOAD SLOT $selectedSlot",
            icon = Icons.Default.Restore,
            enabled = slotSaved[selectedSlot] == true,
            modifier = Modifier.weight(1f),
            onClick = onLoadSlot
        )
    }

    MenuSectionBox("Slot behaviour") {
        CleanToggleRow(
            title = "Auto-save on exit",
            subtitle = "Writes an instant state to Slot 8 whenever you leave the game",
            checked = autoSaveOnExit
        ) { onToggleAutoSave(it) }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
        MenuActionButton(
            label = "EXPORT STATES",
            icon = Icons.Default.UploadFile,
            modifier = Modifier.weight(1f),
            onClick = { onExportStates() }
        )
        MenuActionButton(
            label = "IMPORT STATES",
            icon = Icons.Default.Download,
            modifier = Modifier.weight(1f),
            onClick = { onImportStates() }
        )
    }
    if (actionNote != null) {
        Text(actionNote, color = FlipTextMuted, fontSize = 10.sp, maxLines = 2)
    }
}

@Composable
private fun VideoPage(
    profile: GameProfile,
    shaderProfiles: List<ShaderProfile>,
    onMutate: (GameProfile.() -> GameProfile) -> Unit
) {
    MenuSectionBox("Display Pipeline") {
        CleanToggleRow(
            title = "On-Screen Shaders",
            subtitle = "Turn off for raw native DS pixels",
            checked = profile.shadersEnabled
        ) { enabled -> onMutate { copy(shadersEnabled = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "Integer Scaling",
            subtitle = "Crisp pixel-perfect multiples on every layout",
            checked = profile.integerScaling
        ) { enabled -> onMutate { copy(integerScaling = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "Keep Aspect Ratio",
            subtitle = "Preserve the true 4:3 Nintendo DS screen shape",
            checked = profile.keepAspectRatio
        ) { enabled -> onMutate { copy(keepAspectRatio = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        Text("OUTPUT RESOLUTION", color = FlipTextDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp, modifier = Modifier.padding(top = 2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(1 to "1x Native", 2 to "2x HD", 3 to "3x Ultra").forEach { (scale, label) ->
                MenuChoiceChip(
                    label = label,
                    selected = profile.outputScale == scale,
                    modifier = Modifier.weight(1f)
                ) { onMutate { copy(outputScale = scale) } }
            }
        }
    }

    MenuSectionBox("Shader Library") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            shaderProfiles.forEach { sp ->
                MenuChoiceRow(
                    label = sp.name,
                    subtitle = sp.description,
                    selected = profile.shaderProfile == sp.id && profile.shadersEnabled
                ) {
                    onMutate { copy(shaderProfile = sp.id, shadersEnabled = true) }
                }
            }
        }
    }
}

@Composable
private fun LayoutPage(
    profile: GameProfile,
    layoutMode: ScreenLayoutMode,
    dualScreenActive: Boolean,
    onSelectLayout: (ScreenLayoutMode) -> Unit,
    onSwapScreens: () -> Unit,
    onToggleSwapped: (Boolean) -> Unit
) {
    if (dualScreenActive) {
        Text("Dual-screen handheld detected — each display shows its own screen.", color = FlipTextMuted, fontSize = 10.5.sp)
    } else {
        MenuSectionBox("Screen Layout") {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(
                    ScreenLayoutMode.STACKED to "Stacked (Top / Bottom)",
                    ScreenLayoutMode.SIDE_BY_SIDE to "Side by Side",
                    ScreenLayoutMode.HYBRID_TOP to "Hybrid (Large Top)",
                    ScreenLayoutMode.HYBRID_BOTTOM to "Hybrid (Large Touch)",
                    ScreenLayoutMode.SINGLE_FOCUS to "Single Screen Focus",
                    ScreenLayoutMode.BOOK_VERTICAL to "Book Mode"
                ).forEach { (mode, label) ->
                    MenuChoiceRow(label, selected = layoutMode == mode) {
                        onSelectLayout(mode)
                    }
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
        MenuActionButton(
            label = "SWAP SCREENS",
            icon = Icons.Default.Restore,
            modifier = Modifier.weight(1f),
            onClick = onSwapScreens
        )
    }
    MenuSectionBox("Layout behaviour") {
        CleanToggleRow(
            title = "Swap Top & Bottom",
            subtitle = "Show the bottom screen where the top normally sits",
            checked = profile.screensSwapped
        ) { swapped -> onToggleSwapped(swapped) }
    }
}

@Composable
private fun AudioSystemPage(
    profile: GameProfile,
    lidClosed: Boolean,
    onToggleLid: (Boolean) -> Unit,
    onMutate: (GameProfile.() -> GameProfile) -> Unit
) {
    MenuSectionBox("Microphone Source") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(
                "blow" to "Blow Hotkey (synthetic)",
                "device" to "Device Microphone",
                "off" to "Off / Silent"
            ).forEach { (id, label) ->
                MenuChoiceRow(label, selected = profile.micSource == id) {
                    onMutate { copy(micSource = id) }
                }
            }
        }
    }

    MenuSectionBox("Fast-Forward Speed Cap") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(0 to "Unlimited", 2 to "2x", 3 to "3x", 4 to "4x", 6 to "6x").forEach { (cap, label) ->
                MenuChoiceRow(label, selected = profile.fastForwardSpeedCap == cap) {
                    onMutate { copy(fastForwardSpeedCap = cap) }
                }
            }
        }
    }

    MenuSectionBox("System") {
        CleanToggleRow(
            title = "Close Lid (Sleep Mode)",
            subtitle = "Puts the DS to sleep until you reopen the lid",
            checked = lidClosed
        ) { closed -> onToggleLid(closed) }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "DSi Mode (per game)",
            subtitle = "134 MHz clock & extra RAM for DSi titles when firmware is configured",
            checked = profile.preferDsiMode
        ) { enabled -> onMutate { copy(preferDsiMode = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "ARM64 JIT Recompiler",
            subtitle = "Native speed for heavy games",
            checked = profile.jitEnabled
        ) { enabled -> onMutate { copy(jitEnabled = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "Threaded 3D Rasterizer",
            subtitle = "Separate 3D thread for smoother performance",
            checked = profile.threaded3D
        ) { enabled -> onMutate { copy(threaded3D = enabled) } }
    }

    MenuSectionBox("Performance Mode") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            BatteryPerfMode.entries.forEach { mode ->
                MenuChoiceRow(label = mode.label, subtitle = mode.summary, selected = profile.batteryMode == mode) {
                    onMutate { copy(batteryMode = mode) }
                }
            }
        }
    }
}

@Composable
private fun ControlsPage(
    profile: GameProfile,
    gamepadConnected: Boolean,
    settings: AppSettings,
    capturingButton: DsButton?,
    onMutate: (GameProfile.() -> GameProfile) -> Unit,
    onBeginButtonCapture: (DsButton) -> Unit,
    onCancelButtonCapture: () -> Unit
) {
    if (capturingButton != null) {
        MenuSectionBox("Listening for input") {
            Text(
                "Press a controller button or key to bind ${capturingButton.label}",
                color = FlipPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            MenuActionButton(
                label = "CANCEL CAPTURE",
                icon = Icons.Default.Close,
                onClick = onCancelButtonCapture
            )
        }
    }

    MenuSectionBox("Feedback") {
        CleanToggleRow(
            title = "Vibration / Haptics",
            subtitle = "Haptic feedback on touch buttons and actions",
            checked = profile.vibrationEnabled
        ) { enabled -> onMutate { copy(vibrationEnabled = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "On-Screen Touch Controls",
            subtitle = "Translucent D-pad, ABXY, L/R, Select and Start",
            checked = profile.showTouchControls
        ) { enabled -> onMutate { copy(showTouchControls = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "Hide All In-Game UI",
            subtitle = "Pure game canvas — nothing else on screen",
            checked = profile.hideAllUi
        ) { enabled -> onMutate { copy(hideAllUi = enabled) } }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        CleanToggleRow(
            title = "Performance Stats",
            subtitle = "Live FPS & frame-time pill",
            checked = profile.showPerfHud,
            enabled = !profile.hideAllUi
        ) { enabled -> onMutate { copy(showPerfHud = enabled) } }
    }

    MenuSectionBox("Per-Game Button Mapping${if (!gamepadConnected) " • No gamepad detected" else ""}") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            DsButton.entries.forEach { button ->
                val keyCode = GamepadMapper.keyForButton(button, profile.buttonOverrides)
                val keyName = AndroidKeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ')
                MenuChoiceRow(
                    label = button.label,
                    subtitle = keyName,
                    selected = capturingButton == button,
                    trailing = "REMAP"
                ) { if (capturingButton == null) onBeginButtonCapture(button) }
            }
        }
        MenuActionButton(
            label = "RESET PER-GAME MAPPING",
            icon = Icons.Default.Restore,
            enabled = profile.buttonOverrides.isNotBlank(),
            onClick = { onMutate { copy(buttonOverrides = "") } }
        )
    }
}

@Composable
private fun CheatsPage(
    profile: GameProfile,
    onMutate: (GameProfile.() -> GameProfile) -> Unit,
    onImportCheatFile: () -> Unit,
    onApplyCheats: (String, Boolean) -> Unit
) {
    MenuSectionBox("Action Replay Cheats") {
        CleanToggleRow(
            title = "Enable Cheats",
            subtitle = "Activates all imported Action Replay codes for this game",
            checked = profile.cheatsEnabled
        ) { enabled ->
            onMutate { copy(cheatsEnabled = enabled) }
            onApplyCheats(profile.cheatText, enabled)
        }
        HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))
        Text(
            "Supports Action Replay DS cheat text files (.txt / .mch): 8-digit code lines, blank line between cheats.",
            color = FlipTextMuted,
            fontSize = 10.sp
        )
        val lines = profile.cheatText.lines().filter { it.isNotBlank() }
        if (lines.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FlipBg)
                    .border(1.dp, FlipBorder, RoundedCornerShape(10.dp))
                    .padding(10.dp)
            ) {
                Text(
                    text = lines.take(8).joinToString("\n") + if (lines.size > 8) "\n… +${lines.size - 8} more lines" else "",
                    color = FlipTextMuted,
                    fontSize = 10.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    maxLines = 10,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Text("No cheat codes loaded for this game.", color = FlipTextDim, fontSize = 10.5.sp)
        }
        MenuActionButton(
            label = "IMPORT CHEAT FILE",
            icon = Icons.Default.FolderOpen,
            primary = true,
            onClick = onImportCheatFile
        )
        MenuActionButton(
            label = "CLEAR CHEATS",
            icon = Icons.Default.Delete,
            enabled = profile.cheatText.isNotBlank(),
            onClick = {
                onMutate { copy(cheatText = "", cheatsEnabled = false) }
                onApplyCheats("", false)
            }
        )
    }
}

@Composable
private fun SaveSlotBlock(
    slot: Int,
    saved: Boolean,
    thumbnail: ImageBitmap?,
    timestamp: Long,
    selected: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) FlipPrimary.copy(alpha = 0.14f) else FlipSurfaceElevated)
            .border(
                1.dp,
                if (selected) FlipPrimary.copy(alpha = 0.8f) else if (saved) FlipBorderStrong else FlipBorder,
                RoundedCornerShape(11.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = "Select Slot $slot") { onClick() }
            .padding(if (compact) 3.dp else 5.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (compact) Modifier.height(32.dp) else Modifier.aspectRatio(4f / 3f))
                .clip(RoundedCornerShape(7.dp))
                .background(FlipBg),
            contentAlignment = Alignment.Center
        ) {
            if (thumbnail != null) {
                Image(
                    bitmap = thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = slot.toString(),
                        color = if (saved) FlipPrimary else FlipTextMuted,
                        fontSize = if (compact) 13.sp else 18.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = if (saved) "SAVED" else "EMPTY",
                        color = if (saved) FlipTextMuted else FlipTextMuted,
                        fontSize = if (compact) 7.sp else 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.4.sp
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SLOT $slot", color = if (selected) FlipPrimary else FlipTextMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Black, maxLines = 1)
            if (saved && timestamp > 0L) {
                val fmt = remember(timestamp) {
                    java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(timestamp))
                }
                Text(fmt, color = FlipTextDim, fontSize = 8.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MenuNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(12.dp))
            .background(FlipSurfaceElevated)
            .border(1.dp, FlipBorder, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(29.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(FlipBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(15.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = FlipText, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(subtitle, color = FlipTextMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = FlipTextDim, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun MenuChoiceRow(
    label: String,
    subtitle: String? = null,
    selected: Boolean,
    trailing: String? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (subtitle != null) 44.dp else 36.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) FlipPrimary.copy(alpha = 0.14f) else FlipSurfaceElevated)
            .border(1.dp, if (selected) FlipPrimary.copy(alpha = 0.75f) else FlipBorder, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .border(1.5.dp, if (selected) FlipPrimary else FlipTextDim, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(FlipPrimary))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = if (selected) FlipText else FlipTextMuted,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(subtitle, color = FlipTextDim, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Text(trailing, color = FlipTextDim, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
        } else if (selected) {
            Text("SELECTED", color = FlipPrimary, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
        }
    }
}

@Composable
private fun MenuChoiceChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(34.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 9.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) FlipPrimary else FlipSurfaceElevated)
            .border(1.dp, if (selected) FlipPrimary else FlipBorder, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) FlipColors.current.onPrimary else FlipTextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1
        )
    }
}

@Composable
private fun TopMenuAction(
    label: String,
    icon: ImageVector,
    primary: Boolean = false,
    danger: Boolean = false,
    height: Int = 36,
    fontSize: Float = 10f,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val c = FlipColors.current
    val bgColor = when {
        primary -> c.primary
        danger -> c.danger
        else -> c.surface
    }
    val contentColor = when {
        primary -> c.onPrimary
        danger -> Color.White
        else -> c.text
    }
    Row(
        modifier = modifier
            .height(height.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, if (primary) c.primary else if (danger) c.danger else c.borderStrong, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size((fontSize + 3f).dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = contentColor, fontSize = fontSize.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp, maxLines = 1)
    }
}

@Composable
private fun TopIconAction(icon: ImageVector, label: String, size: Int = 34, highlighted: Boolean = false, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) c.surfaceElevated else c.surface)
            .border(1.dp, if (highlighted) c.primary.copy(alpha = 0.7f) else c.borderStrong, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (highlighted) c.primary else c.text, modifier = Modifier.size((size * 0.44f).dp))
    }
}

@Composable
private fun ActionTile(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .height(40.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(FlipBg)
            .border(1.dp, FlipBorder, RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(icon, contentDescription = null, tint = FlipTextMuted, modifier = Modifier.size(15.dp))
        Text(label, color = FlipTextMuted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun MenuActionButton(
    label: String,
    icon: ImageVector,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .height(38.dp)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(
                when {
                    !enabled -> FlipBg.copy(alpha = 0.5f)
                    primary -> FlipPrimary
                    else -> FlipBg
                }
            )
            .border(
                1.dp,
                when {
                    !enabled -> FlipBorder.copy(alpha = 0.5f)
                    primary -> FlipPrimary
                    else -> FlipBorderStrong
                },
                RoundedCornerShape(11.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = when {
                !enabled -> FlipTextDim.copy(alpha = 0.6f)
                primary -> FlipColors.current.onPrimary
                else -> FlipText
            },
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            color = when {
                !enabled -> FlipTextDim.copy(alpha = 0.6f)
                primary -> FlipColors.current.onPrimary
                else -> FlipText
            },
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.3.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private const val BENCH_DEFAULT_CAPACITY_MAH = 4500
private const val BENCH_BATTERY_NOMINAL_VOLTAGE = 3.8
private const val BENCH_BASE_POWER_W = 0.9
private const val BENCH_COMPUTE_MAX_W = 1.8
private const val BENCH_LOAD_FACTOR_MAX = 1.5
private const val BENCH_THREADED_3D_W = 0.15
private const val BENCH_PRESENTATION_LOW_W = 0.25
private const val BENCH_PRESENTATION_MAX_W = 0.45
private const val BENCH_AOT_PRESENTATION_BONUS_W = 0.10
private const val BENCH_POWER_SCALE_MIN_W = 1.0
private const val BENCH_POWER_SCALE_MAX_W = 4.5
private val BENCH_CAPACITY_OPTIONS_MAH = listOf(3500, 4500, 5000)

private data class BenchmarkResult(
    val durationSec: Int,
    val samples: Int,
    val avgFps: Float,
    val minFps: Float,
    val maxFps: Float,
    val avgFrameMs: Double,
    val maxFrameMs: Double,
    val aotBefore: IntArray,
    val aotAfter: IntArray,
    val staticCoreEnabled: Boolean,
    val staticStatsAvailable: Boolean,
    val staticBefore: StaticCoreStats,
    val staticAfter: StaticCoreStats
)

/** One measured phase of the Static Core A/B smoke test (or a plain benchmark). */
private data class PhaseSamples(
    val avgFps: Float,
    val minFps: Float,
    val maxFps: Float,
    val avgFrameMs: Double,
    val maxFrameMs: Double,
    val samples: Int,
    val staticBefore: StaticCoreStats,
    val staticAfter: StaticCoreStats
)

private data class StaticCoreSmokeResult(
    val off: PhaseSamples,
    val on: PhaseSamples,
    val restoredEnabled: Boolean
)

private enum class ComparisonField { REFERENCE_FPS, NOTE }

private data class BenchmarkMetrics(
    val targetFps: Int,
    val targetFrameMs: Double,
    val frameBudgetPct: Double,
    val headroomMs: Double,
    val missedFps: Double,
    val missedFramesTotal: Int,
    val capacityMah: Int,
    val batteryWh: Double,
    val computePowerW: Double,
    val presentationPowerW: Double,
    val threadedPowerW: Double,
    val estimatedPowerW: Double,
    val estimatedBatteryHours: Double,
    val smoothnessScore: Int,
    val stabilityScore: Int,
    val efficiencyScore: Int,
    val aotReadinessScore: Int,
    val overallScore: Int
)

private fun fmtDec(value: Double, decimals: Int = 1): String =
    String.format(Locale.US, "%.${decimals}f", value)

private fun fmtSigned(value: Double, decimals: Int = 2): String {
    val magnitude = if (value < 0.0) -value else value
    return (if (value < 0.0) "-" else "+") + fmtDec(magnitude, decimals)
}

private fun fmtBatteryLife(hours: Double): String {
    if (!hours.isFinite() || hours <= 0.0) return "—"
    val totalMinutes = (hours * 60.0).roundToInt()
    return "${totalMinutes / 60}h ${totalMinutes % 60}m"
}

private fun aotCoveragePercent(aot: IntArray): Double {
    val total = aot.getOrElse(1) { 0 }
    val hinted = aot.getOrElse(0) { 0 }
    return if (total > 0) hinted * 100.0 / total else 0.0
}

private fun effectiveFrameLimitFps(frameLimitFps: Int): Int =
    if (frameLimitFps <= 0) 60 else frameLimitFps.coerceIn(30, 120)

private fun targetFrameMsFor(frameLimitFps: Int): Double {
    val effective = effectiveFrameLimitFps(frameLimitFps)
    return if (effective == 60) 16.715 else 1000.0 / effective
}

private fun benchmarkGrade(score: Int): String = when {
    score >= 85 -> "EXCELLENT"
    score >= 70 -> "GOOD"
    score >= 50 -> "FAIR"
    else -> "LIMITED"
}

/**
 * Transparent, deterministic performance model for the Performance Lab.
 * Power draw is a MODEL ESTIMATE (not a hardware measurement):
 *   base 0.9 W
 * + clamp(avgFrameMs / targetFrameMs, 0, 1.5) * 1.8 W compute load
 * + presentation 0.25 W (0.45 W in MAX_PERFORMANCE), minus 0.10 W when AOT coverage > 50%
 * + 0.15 W when threaded3D is enabled
 * Estimated battery life = (capacityMah * 3.8 V / 1000) Wh / estimated power W.
 */
private fun computeBenchmarkMetrics(
    profile: GameProfile,
    durationSec: Int,
    avgFps: Float,
    minFps: Float,
    avgFrameMs: Double,
    maxFrameMs: Double,
    aotAfter: IntArray,
    capacityMah: Int
): BenchmarkMetrics {
    val targetFpsInt = effectiveFrameLimitFps(profile.frameLimitFps)
    val targetFps = targetFpsInt.toFloat()
    val targetFrameMs = targetFrameMsFor(profile.frameLimitFps)
    val utilizationRaw = if (targetFrameMs > 0.0) avgFrameMs / targetFrameMs else 0.0
    val frameBudgetPct = (utilizationRaw * 100.0).coerceIn(0.0, 200.0)
    val headroomMs = targetFrameMs - avgFrameMs
    val missedFps = if (avgFps < targetFps - 0.5f) (targetFps - avgFps).toDouble().coerceAtLeast(0.0) else 0.0
    val missedFramesTotal = (missedFps * durationSec).roundToInt()

    val coveragePct = aotCoveragePercent(aotAfter)
    val loadFactor = utilizationRaw.coerceIn(0.0, BENCH_LOAD_FACTOR_MAX)
    val computeW = loadFactor * BENCH_COMPUTE_MAX_W
    var presentationW =
        if (profile.batteryMode == BatteryPerfMode.MAX_PERFORMANCE) BENCH_PRESENTATION_MAX_W else BENCH_PRESENTATION_LOW_W
    if (coveragePct > 50.0) presentationW -= BENCH_AOT_PRESENTATION_BONUS_W
    presentationW = presentationW.coerceAtLeast(0.0)
    val threadedW = if (profile.threaded3D) BENCH_THREADED_3D_W else 0.0
    val powerW = BENCH_BASE_POWER_W + computeW + presentationW + threadedW
    val batteryWh = capacityMah * BENCH_BATTERY_NOMINAL_VOLTAGE / 1000.0
    val batteryHours = if (powerW > 0.0) batteryWh / powerW else 0.0

    // Scorecard (0-100)
    val smoothness = ((avgFps.toDouble() / targetFps).coerceIn(0.0, 1.0) * 100.0)
    val minFpsRatio = (minFps.toDouble() / targetFps).coerceIn(0.0, 1.0)
    val spikePenalty = ((maxFrameMs - targetFrameMs) / targetFrameMs).coerceIn(0.0, 1.0)
    val stability = (minFpsRatio * 70.0 + (1.0 - spikePenalty) * 30.0).coerceIn(0.0, 100.0)
    val powerSpan = BENCH_POWER_SCALE_MAX_W - BENCH_POWER_SCALE_MIN_W
    val powerScore = ((BENCH_POWER_SCALE_MAX_W - powerW) / powerSpan * 100.0).coerceIn(0.0, 100.0)
    val modeAdjust = when (profile.batteryMode) {
        BatteryPerfMode.BATTERY_SMART -> 5.0
        BatteryPerfMode.BALANCED_PERF -> 0.0
        BatteryPerfMode.MAX_PERFORMANCE -> -8.0
    }
    val efficiency = (powerScore + modeAdjust).coerceIn(0.0, 100.0)
    val validHints = aotAfter.getOrElse(2) { 0 }
    val validHintScore = if (validHints > 0) 100.0 else 0.0
    val aotReadiness = (coveragePct.coerceIn(0.0, 100.0) * 0.75 + validHintScore * 0.25).coerceIn(0.0, 100.0)
    val overall = (smoothness * 0.35 + stability * 0.25 + efficiency * 0.25 + aotReadiness * 0.15).coerceIn(0.0, 100.0)

    return BenchmarkMetrics(
        targetFps = targetFpsInt,
        targetFrameMs = targetFrameMs,
        frameBudgetPct = frameBudgetPct,
        headroomMs = headroomMs,
        missedFps = missedFps,
        missedFramesTotal = missedFramesTotal,
        capacityMah = capacityMah,
        batteryWh = batteryWh,
        computePowerW = computeW,
        presentationPowerW = presentationW,
        threadedPowerW = threadedW,
        estimatedPowerW = powerW,
        estimatedBatteryHours = batteryHours,
        smoothnessScore = smoothness.roundToInt(),
        stabilityScore = stability.roundToInt(),
        efficiencyScore = efficiency.roundToInt(),
        aotReadinessScore = aotReadiness.roundToInt(),
        overallScore = overall.roundToInt()
    )
}

private fun staticEligiblePercent(game: GameEntry): Double =
    if (game.staticTotalBlocks > 0) {
        game.staticEligibleBlocks.toDouble() * 100.0 / game.staticTotalBlocks.toDouble()
    } else 0.0

private fun staticCodegenStatText(game: GameEntry): String =
    if (game.staticTotalBlocks > 0) {
        "${game.staticEligibleBlocks}/${game.staticTotalBlocks} blocks " +
            "(${fmtDec(staticEligiblePercent(game), 1)}%) • ${fmtDec(game.staticEligibleBytes / 1024.0, 1)} KB"
    } else {
        "n/a — rebuild game"
    }

private fun buildBenchmarkReport(
    game: GameEntry,
    profile: GameProfile,
    durationSec: Int,
    samples: Int,
    avgFps: Float,
    minFps: Float,
    maxFps: Float,
    avgFrameMs: Double,
    maxFrameMs: Double,
    aotBefore: IntArray,
    aotAfter: IntArray,
    metrics: BenchmarkMetrics,
    staticCoreEnabled: Boolean,
    staticStatsAvailable: Boolean,
    staticBefore: StaticCoreStats,
    staticAfter: StaticCoreStats,
    baseline: BenchmarkSnapshot? = null,
    comparisonNote: ComparisonNote = ComparisonNote()
): String = buildString {
    val bootSource = if (game.isBuilt) "NATIVE BUILD" else "DIRECT ROM"
    val coverageBefore = aotCoveragePercent(aotBefore)
    val coverageAfter = aotCoveragePercent(aotAfter)
    val loadFactor = metrics.computePowerW / BENCH_COMPUTE_MAX_W
    appendLine("=== Flip Native Benchmark ===")
    appendLine("Flip Native version: ${BuildConfig.VERSION_NAME}")
    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
    appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
    appendLine()
    appendLine("--- Game ---")
    appendLine("Title: ${game.cleanTitle}")
    appendLine("Game code: ${game.gameCode}")
    appendLine("System: ${game.system}")
    appendLine("Boot source: $bootSource")
    appendLine("AOT hints: ARM9 ${game.arm9AotBlocks} blocks, ARM7 ${game.arm7AotBlocks} blocks")
    if (game.staticTotalBlocks > 0) {
        appendLine(
            "Static codegen (Phase 4a): ${game.staticEligibleBlocks} / ${game.staticTotalBlocks} blocks eligible " +
                "(${fmtDec(staticEligiblePercent(game), 2)}%), ${fmtDec(game.staticEligibleBytes / 1024.0, 1)} KB eligible bytes"
        )
    } else {
        appendLine("Static codegen (Phase 4a): n/a — manifest has no static eligibility data; rebuild game to measure")
    }
    appendLine(
        "Phase 4a readiness is build-time eligibility for the experimental ARMv4T/Thumb-1 static subset. " +
            "Normal execution remains ARM64 JIT; Static Core (Experimental) can run verified blocks with automatic JIT fallback."
    )
    appendLine()
    appendLine("--- Profile settings ---")
    appendLine("Shader profile: ${profile.shaderProfile}")
    appendLine("JIT enabled: ${profile.jitEnabled}")
    appendLine("JIT max block size: ${profile.jitMaxBlockSize}")
    appendLine("JIT branch opt: ${profile.jitBranchOpt}")
    appendLine("JIT literal opt: ${profile.jitLiteralOpt}")
    appendLine("JIT fast memory: ${profile.jitFastMemory}")
    appendLine("Threaded 3D: ${profile.threaded3D}")
    appendLine("Battery mode: ${profile.batteryMode.label}")
    appendLine("Frame limit: ${profile.frameLimitFps} FPS")
    appendLine("Direct launch from ROM: ${profile.directLaunchFromRom}")
    appendLine()
    appendLine("--- Benchmark (${durationSec}s) ---")
    appendLine("Duration: ${durationSec}s")
    appendLine("Samples: $samples (every 250 ms, second-0 warmup skipped)")
    appendLine("Average FPS: ${fmtDec(avgFps.toDouble(), 2)}")
    appendLine("Min FPS: ${fmtDec(minFps.toDouble(), 2)}")
    appendLine("Max FPS: ${fmtDec(maxFps.toDouble(), 2)}")
    appendLine("Average frame time: ${fmtDec(avgFrameMs, 3)} ms")
    appendLine("Max frame time: ${fmtDec(maxFrameMs, 3)} ms")
    appendLine("Target FPS: ${metrics.targetFps}")
    appendLine("Target frame time: ${fmtDec(metrics.targetFrameMs, 3)} ms")
    appendLine("Frame budget utilization: ${fmtDec(metrics.frameBudgetPct, 1)}% (avgFrameMs / targetFrameMs, clamped 0-200%)")
    appendLine("Average headroom: ${fmtSigned(metrics.headroomMs, 3)} ms (target frame time - avg frame time)")
    appendLine(
        "Missed-frame estimate: " + if (metrics.missedFps > 0.0) {
            "~${fmtDec(metrics.missedFps, 2)} frames/s below target (~${metrics.missedFramesTotal} frames over ${durationSec}s)"
        } else {
            "none (average FPS within 0.5 of target)"
        }
    )
    appendLine()
    appendLine("--- ARM64 JIT / AOT hint coverage ---")
    appendLine("Boot source: $bootSource")
    appendLine("JIT cached blocks: ${aotAfter.getOrElse(1) { 0 }} (before: ${aotBefore.getOrElse(1) { 0 }})")
    appendLine("Hinted cached blocks: ${aotAfter.getOrElse(0) { 0 }} (before: ${aotBefore.getOrElse(0) { 0 }})")
    appendLine("Hint coverage: ${fmtDec(coverageAfter, 2)}% (before: ${fmtDec(coverageBefore, 2)}%)")
    appendLine("Valid registered hints: ${aotAfter.getOrElse(2) { 0 }} (before: ${aotBefore.getOrElse(2) { 0 }})")
    appendLine()
    appendLine("--- Static core metrics (EXPERIMENTAL — not full static recompilation) ---")
    appendLine("JIT hint coverage (AOT index): ${fmtDec(coverageAfter, 2)}% (${aotAfter.getOrElse(0) { 0 }} / ${aotAfter.getOrElse(1) { 0 }} cached blocks hinted, ${aotAfter.getOrElse(2) { 0 }} valid registered hints)")
    if (game.staticTotalBlocks > 0) {
        appendLine(
            "Static codegen eligibility (build-time Phase 4a scan): ${game.staticEligibleBlocks} / ${game.staticTotalBlocks} blocks " +
                "(${fmtDec(staticEligiblePercent(game), 2)}%), ${fmtDec(game.staticEligibleBytes / 1024.0, 1)} KB"
        )
    } else {
        appendLine("Static codegen eligibility (build-time Phase 4a scan): n/a — manifest has no static eligibility data; rebuild game to measure")
    }
    if (staticStatsAvailable) {
        val staticOn = staticCoreEnabled || staticAfter.enabled
        if (staticOn) {
            val sd = StaticCoreDiagnostics.delta(staticBefore, staticAfter)
            StaticCoreDiagnostics.formatRunLines(sd).forEach { appendLine(it) }
            appendLine(
                "Static metrics summary: blocks compiled ${sd.compilations} • blocks executed ${sd.executions} " +
                    "(${StaticCoreDiagnostics.fmtPercent(sd.executionPercent)} of ${sd.attempts} dispatches) • " +
                    "fallback ratio ${StaticCoreDiagnostics.fmtPercent(sd.jitFallbackPercent)} (JIT-routed) • " +
                    "hint coverage ${fmtDec(coverageAfter, 2)}%"
            )
            appendLine(
                "Fallback ratio = dispatches routed back to the ARM64 JIT (unsupported codegen rejections + " +
                    "non-executable/error declines) over all dispatches offered to the static core. Numbers are " +
                    "per-run deltas of the native counters."
            )
        } else {
            appendLine("Toggle: OFF (default) — ARM64 JIT path only; 0 static-core dispatches were recorded during this run.")
            appendLine("Static metrics summary: blocks compiled 0 • blocks executed 0 (0.0% of 0 dispatches) • fallback ratio 0.0% (no dispatches) • hint coverage ${fmtDec(coverageAfter, 2)}%")
        }
    } else {
        appendLine("Native static-core counters unavailable in this build — compiled/executed/fallback metrics omitted.")
    }
    appendLine(
        "Note: experimental hybrid static core with automatic JIT fallback; not full static recompilation. " +
            "Host tests cover the pure codegen/cache/stats modules; on-device behavior is not verified by automated tests."
    )
    appendLine()
    appendLine("--- Flip Native Scorecard (0-100) ---")
    appendLine("Smoothness: ${metrics.smoothnessScore} (avg FPS / target FPS; weight 35%)")
    appendLine("Stability: ${metrics.stabilityScore} (70% min FPS vs target + 30% worst-frame spike vs target frame time; weight 25%)")
    appendLine("Efficiency: ${metrics.efficiencyScore} (estimated power on a 1.0-4.5 W scale, adjusted for battery mode; weight 25%)")
    appendLine("AOT Readiness: ${metrics.aotReadinessScore} (75% hint coverage + 25% valid registered hints present; weight 15%)")
    appendLine("Overall: ${metrics.overallScore} (${benchmarkGrade(metrics.overallScore)})")
    appendLine()
    appendLine("--- Battery life estimate (MODEL ESTIMATE — not a measured power draw) ---")
    appendLine("Assumed battery capacity: ${metrics.capacityMah} mAh @ ${fmtDec(BENCH_BATTERY_NOMINAL_VOLTAGE, 1)} V nominal = ${fmtDec(metrics.batteryWh, 2)} Wh")
    appendLine(
        "Power model: ${fmtDec(BENCH_BASE_POWER_W, 2)} W base + ${fmtDec(metrics.computePowerW, 3)} W compute " +
            "(load factor ${fmtDec(loadFactor, 3)} x ${fmtDec(BENCH_COMPUTE_MAX_W, 1)} W) + ${fmtDec(metrics.presentationPowerW, 2)} W presentation " +
            "(${profile.batteryMode.label}" + (if (coverageAfter > 50.0) ", -${fmtDec(BENCH_AOT_PRESENTATION_BONUS_W, 2)} W AOT >50% bonus" else "") + ") + " +
            "${fmtDec(metrics.threadedPowerW, 2)} W threaded 3D"
    )
    appendLine("Estimated power draw: ${fmtDec(metrics.estimatedPowerW, 2)} W — MODEL ESTIMATE, not a measured power draw")
    appendLine(
        "Estimated battery life: ${fmtBatteryLife(metrics.estimatedBatteryHours)} (${fmtDec(metrics.estimatedBatteryHours, 2)} h) " +
            "= ${fmtDec(metrics.batteryWh, 2)} Wh / ${fmtDec(metrics.estimatedPowerW, 2)} W — MODEL ESTIMATE"
    )
    appendLine()
    appendLine("--- Native Build vs Direct ROM ---")
    appendLine(
        "Run this same benchmark once with Direct ROM / Direct launch from ROM and once with a native build to compare on-device. " +
            "This run: boot source $bootSource, hint coverage ${fmtDec(coverageAfter, 1)}%."
    )
    appendLine()
    appendLine("--- Baseline comparison ---")
    if (baseline == null) {
        appendLine("No saved baseline for game code ${game.gameCode} at time of report generation.")
    } else {
        val stamp = runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(baseline.timestamp))
        }.getOrDefault("unknown time")
        val dAvgFps = avgFps - baseline.avgFps
        val dMinFps = minFps - baseline.minFps
        val dAvgFrameMs = avgFrameMs - baseline.avgFrameMs
        val dBatteryHours = if (baseline.estimatedBatteryHours > 0.0 && metrics.estimatedBatteryHours > 0.0) {
            metrics.estimatedBatteryHours - baseline.estimatedBatteryHours
        } else null
        val dOverall = metrics.overallScore - baseline.overallScore
        appendLine("Baseline saved: $stamp (app ${baseline.appVersion.ifBlank { "unknown" }})")
        appendLine("Baseline run: ${baseline.bootSource.ifBlank { "unknown" }} boot, capacity ${baseline.capacityMah} mAh, hint coverage ${fmtDec(baseline.hintCoveragePct, 2)}%")
        appendLine(
            "Delta average FPS: ${fmtSigned(dAvgFps.toDouble(), 2)} (baseline ${fmtDec(baseline.avgFps.toDouble(), 2)} -> now ${fmtDec(avgFps.toDouble(), 2)})"
        )
        appendLine(
            "Delta min FPS: ${fmtSigned(dMinFps.toDouble(), 2)} (baseline ${fmtDec(baseline.minFps.toDouble(), 2)} -> now ${fmtDec(minFps.toDouble(), 2)})"
        )
        appendLine(
            "Delta average frame time: ${fmtSigned(dAvgFrameMs, 3)} ms (baseline ${fmtDec(baseline.avgFrameMs, 3)} ms -> now ${fmtDec(avgFrameMs, 3)} ms)"
        )
        appendLine(
            "Delta estimated battery life: " + if (dBatteryHours != null) {
                "${fmtSigned(dBatteryHours, 2)} h (baseline ${fmtDec(baseline.estimatedBatteryHours, 2)} h -> now ${fmtDec(metrics.estimatedBatteryHours, 2)} h) — MODEL ESTIMATE"
            } else {
                "n/a (baseline or current battery estimate unavailable)"
            }
        )
        appendLine(
            "Delta overall score: ${fmtSigned(dOverall.toDouble(), 0)} (baseline ${baseline.overallScore} -> now ${metrics.overallScore})"
        )
        appendLine("Delta convention: positive = current run higher than baseline; lower frame time is better, higher FPS / battery / score is better.")
    }
    appendLine()
    appendLine("--- Comparison note (user-entered, optional) ---")
    if (comparisonNote.isEmpty) {
        appendLine("No user-entered comparison note for ${game.gameCode}. Add an optional reference FPS or note in Performance Lab — for example another emulator on the same device, or a Direct ROM run in Flip Native — to include it in this report.")
    } else {
        val refFps = comparisonNote.referenceFps
        if (refFps != null) {
            appendLine("User-entered reference FPS: ${fmtDec(refFps, 2)}")
            val dRef = avgFps.toDouble() - refFps
            appendLine(
                "Delta average FPS vs user-entered reference: ${fmtSigned(dRef, 2)} " +
                    "(reference ${fmtDec(refFps, 2)} -> this run ${fmtDec(avgFps.toDouble(), 2)}); positive = this run higher"
            )
        } else {
            appendLine("User-entered reference FPS: not set")
        }
        if (comparisonNote.note.isNotBlank()) appendLine("User note: ${comparisonNote.note}")
        if (comparisonNote.updatedAt > 0L) {
            val noteStamp = runCatching {
                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(comparisonNote.updatedAt))
            }.getOrDefault("unknown time")
            appendLine("Note last updated: $noteStamp")
        }
        appendLine("Caveat: these values were typed in by the user and are NOT measured by Flip Native. Only compare runs captured on the same device with comparable settings (resolution/scale, audio, frame limit, game scene, thermal state); other emulators may use different timing or frame pacing, so treat the delta as context, not a controlled benchmark.")
    }
    appendLine()
    appendLine("--- Methodology & caveats ---")
    appendLine("Benchmark capture: 10 s live capture of the running game with telemetry sampled every 250 ms. Samples from the first 1.5 s warm-up and paused/fast-forward/zero samples are skipped before computing average/min/max FPS and frame times. A single short capture is noisy (scene content, thermal state, background load).")
    appendLine("Scorecard (0-100): Smoothness 35% (avg FPS / target FPS) + Stability 25% (70% min FPS vs target + 30% worst-frame spike vs target frame time) + Efficiency 25% (estimated power on a 1.0-4.5 W scale, adjusted for battery mode) + AOT Readiness 15% (75% hint coverage + 25% valid registered hints). It is computed on-device from this run only.")
    appendLine("Static core metrics: native counters are per-run deltas sampled before and after the capture. The experimental core is default-off, runs a verified ARM/Thumb subset as native ARM64 blocks with automatic JIT fallback, and is not full static recompilation. Host tests cover the pure codegen/cache/stats modules; on-device behavior is not verified by automated tests.")
    appendLine("Baseline deltas: saved baselines are measured by Flip Native on this device. Compare runs with the same game, boot source, profile settings and battery capacity for a meaningful delta.")
    appendLine()
    appendLine("--- Core architecture & caveats ---")
    appendLine("Flip Native normally uses its ARM64 JIT. The default-off Static Core (Experimental) can execute a verified ARM/Thumb subset as native ARM64 blocks, including conservative memory transfers, per-instruction cycle accounting, IRQ/halt/data-abort checkpoints and a self-modifying-code-safe page-generation block cache with JIT cache invalidation, and falls back to the JIT for unsupported or non-executable code. This is not full static recompilation.")
    appendLine("Battery life and power draw figures are MODEL ESTIMATES from the transparent formula above, not hardware measurements. Real drain also depends on screen brightness, audio, wireless radios, thermals and battery age.")
}

/** Shareable report for the Static Core OFF-vs-ON smoke test. */
private fun buildStaticCoreSmokeReport(
    game: GameEntry,
    profile: GameProfile,
    result: StaticCoreSmokeResult
): String = buildString {
    val off = result.off
    val on = result.on
    val offDelta = StaticCoreDiagnostics.delta(off.staticBefore, off.staticAfter)
    val onDelta = StaticCoreDiagnostics.delta(on.staticBefore, on.staticAfter)
    appendLine("=== Flip Native Static Core A/B Smoke Test (EXPERIMENTAL) ===")
    appendLine("Flip Native version: ${BuildConfig.VERSION_NAME}")
    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
    appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
    appendLine("Game: ${game.cleanTitle} (${game.gameCode}) • ${if (game.isBuilt) "NATIVE BUILD" else "DIRECT ROM"}")
    appendLine("Profile: shader ${profile.shaderProfile}, battery ${profile.batteryMode.label}, frame limit ${profile.frameLimitFps} FPS")
    appendLine()
    appendLine("--- Method ---")
    appendLine("Two consecutive 10s live captures in the same session: phase 1 with Static Core (Experimental) OFF, phase 2 with it ON.")
    appendLine("Static-core counters are reset at the start of each phase. The original Static Core preference is restored after the test.")
    appendLine()
    appendLine("--- Results ---")
    appendLine("Static Core OFF: avg ${fmtDec(off.avgFps.toDouble(), 2)} FPS, min ${fmtDec(off.minFps.toDouble(), 2)}, max ${fmtDec(off.maxFps.toDouble(), 2)}, avg frame ${fmtDec(off.avgFrameMs, 2)} ms, max frame ${fmtDec(off.maxFrameMs, 2)} ms (${off.samples} samples)")
    appendLine("Static Core ON:  avg ${fmtDec(on.avgFps.toDouble(), 2)} FPS, min ${fmtDec(on.minFps.toDouble(), 2)}, max ${fmtDec(on.maxFps.toDouble(), 2)}, avg frame ${fmtDec(on.avgFrameMs, 2)} ms, max frame ${fmtDec(on.maxFrameMs, 2)} ms (${on.samples} samples)")
    appendLine("Delta avg FPS (ON - OFF): ${fmtSigned((on.avgFps - off.avgFps).toDouble(), 2)}")
    appendLine("Delta avg frame time (ON - OFF): ${fmtSigned(on.avgFrameMs - off.avgFrameMs, 2)} ms")
    appendLine("Delta min FPS (ON - OFF): ${fmtSigned((on.minFps - off.minFps).toDouble(), 2)}")
    appendLine()
    appendLine("--- Static core counters (EXPERIMENTAL) ---")
    appendLine("Phase OFF (toggle disabled):")
    StaticCoreDiagnostics.formatRunLines(offDelta, "  ").forEach { appendLine(it) }
    appendLine("  Dispatches recorded while off: ${offDelta.attempts} (expected 0)")
    appendLine("Phase ON (toggle enabled):")
    StaticCoreDiagnostics.formatRunLines(onDelta, "  ").forEach { appendLine(it) }
    appendLine()
    appendLine("--- Caveats ---")
    appendLine("Static Core (Experimental) runs only a verified ARM/Thumb subset as native ARM64 blocks with automatic JIT fallback; it is not full static recompilation.")
    appendLine("A single short capture is noisy (thermal state, scene content, background load). Host tests cover the pure codegen/cache/stats modules; on-device behavior is not verified by automated tests.")
    appendLine("Static Core preference after test: ${if (result.restoredEnabled) "ON" else "OFF (default)"}")
}

@Composable
private fun BenchmarkPage(
    game: GameEntry,
    profile: GameProfile,
    session: FlipSessionController,
    staticCoreEnabled: Boolean,
    onSetStaticCore: (Boolean) -> Unit,
    menuOpen: Boolean,
    onShareBenchmark: (String) -> Unit
) {
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf("Ready — the game stays paused until you run a benchmark") }
    var liveFps by remember { mutableFloatStateOf(0f) }
    var liveFrameMs by remember { mutableStateOf(0.0) }
    var result by remember { mutableStateOf<BenchmarkResult?>(null) }
    var smokeResult by remember { mutableStateOf<StaticCoreSmokeResult?>(null) }
    var capacityMah by remember { mutableIntStateOf(BENCH_DEFAULT_CAPACITY_MAH) }
    val context = LocalContext.current
    var baseline by remember(game.gameCode) {
        mutableStateOf(BenchmarkHistory.loadBaseline(context, game.gameCode))
    }
    var baselineNote by remember { mutableStateOf<String?>(null) }
    var comparisonNote by remember(game.gameCode) {
        mutableStateOf(BenchmarkHistory.loadComparisonNote(context, game.gameCode))
    }
    var editingField by remember(game.gameCode) { mutableStateOf<ComparisonField?>(null) }
    var editBuffer by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf<String?>(null) }
    var comparisonSavedNote by remember { mutableStateOf<String?>(null) }
    val comparisonEditFocus = remember { FocusRequester() }
    var restoreComparisonFocus by remember { mutableStateOf(false) }
    val menuOpenNow = rememberUpdatedState(menuOpen)

    LaunchedEffect(restoreComparisonFocus, editingField) {
        if (restoreComparisonFocus && editingField == null) {
            restoreComparisonFocus = false
            runCatching { comparisonEditFocus.requestFocus() }
        }
    }

    fun openComparisonEditor(field: ComparisonField) {
        editingField = field
        editError = null
        comparisonSavedNote = null
        editBuffer = when (field) {
            ComparisonField.REFERENCE_FPS ->
                comparisonNote.referenceFps?.let { fmtDec(it, 2).trimEnd('0').trimEnd('.') } ?: ""
            ComparisonField.NOTE -> comparisonNote.note
        }
    }

    fun commitComparisonEditor() {
        val field = editingField ?: return
        when (field) {
            ComparisonField.REFERENCE_FPS -> {
                val raw = editBuffer.trim()
                val parsed = if (raw.isEmpty()) null else raw.toDoubleOrNull()
                if (raw.isNotEmpty() && (parsed == null || !parsed.isFinite() || parsed <= 0.0 || parsed > 240.0)) {
                    editError = "Enter a number between 0 and 240 FPS, or leave blank to clear"
                    return
                }
                val updated = comparisonNote.copy(
                    referenceFps = parsed,
                    updatedAt = System.currentTimeMillis()
                )
                comparisonNote = updated
                runCatching { BenchmarkHistory.saveComparisonNote(context, game.gameCode, updated) }
                comparisonSavedNote = if (parsed == null) "Reference FPS cleared" else "Reference FPS saved"
            }
            ComparisonField.NOTE -> {
                val updated = comparisonNote.copy(
                    note = editBuffer.trim().take(BenchmarkHistory.COMPARISON_NOTE_MAX_CHARS),
                    updatedAt = System.currentTimeMillis()
                )
                comparisonNote = updated
                runCatching { BenchmarkHistory.saveComparisonNote(context, game.gameCode, updated) }
                comparisonSavedNote = if (updated.isEmpty) "Comparison note cleared" else "Comparison note saved"
            }
        }
        editingField = null
        editError = null
        restoreComparisonFocus = true
    }

    fun clearComparison() {
        comparisonNote = ComparisonNote()
        editingField = null
        editError = null
        runCatching { BenchmarkHistory.clearComparisonNote(context, game.gameCode) }
        comparisonSavedNote = "Comparison note cleared"
    }

    DisposableEffect(Unit) {
        onDispose {
            job?.cancel()
            // Navigating back to the menu pages while the menu is still open re-pauses the game.
            // If the menu is closing (Resume/Close), resumeGame() already unpaused the session.
            if (menuOpenNow.value) runCatching { session.setPaused(true) }
        }
    }

    fun startBenchmark() {
        if (running) return
        result = null
        progress = 0f
        running = true
        status = "Starting benchmark — resuming game…"
        runCatching { session.setPaused(false) }
        job = scope.launch {
            try {
                val aotBefore = runCatching { session.aotCoverage() }.getOrNull() ?: intArrayOf(0, 0, 0)
                val staticBeforeRaw = runCatching { session.staticCoreStatsOrNull() }.getOrNull()
                val staticBefore = staticBeforeRaw ?: StaticCoreStats()
                val totalMs = 10_000L
                val fpsSamples = ArrayList<Float>(40)
                val msSamples = ArrayList<Double>(40)
                val startedAt = System.nanoTime()
                while (true) {
                    delay(250)
                    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
                    if (elapsedMs >= totalMs) break
                    progress = elapsedMs.toFloat() / totalMs.toFloat()
                    val t = runCatching { session.getTelemetry() }.getOrNull() ?: continue
                    liveFps = t.fps
                    liveFrameMs = t.frameMs
                    status = if (elapsedMs < 1_000L) {
                        "Warming up — ${fmtDec(t.fps.toDouble())} FPS"
                    } else {
                        "Measuring — ${fmtDec(t.fps.toDouble())} FPS / ${fmtDec(t.frameMs, 2)} ms"
                    }
                    // Skip the warmup window and fast-forward / paused samples so the first
                    // frame after unpausing cannot poison min FPS / stability scores.
                    if (elapsedMs < 1_500L) continue
                    if (t.fastForward || t.paused) continue
                    if (t.fps <= 0f || t.frameMs <= 0.0) continue
                    fpsSamples.add(t.fps)
                    msSamples.add(t.frameMs)
                }
                progress = 1f
                runCatching { session.setPaused(true) }
                val aotAfter = runCatching { session.aotCoverage() }.getOrNull() ?: aotBefore
                val staticAfterRaw = runCatching { session.staticCoreStatsOrNull() }.getOrNull()
                val staticAfter = staticAfterRaw ?: StaticCoreStats()
                if (fpsSamples.isEmpty() || msSamples.isEmpty()) {
                    status = "No samples collected — the game must be running (not paused or fast-forwarding)"
                    return@launch
                }
                val avgFps = fpsSamples.average().toFloat()
                val minFps = fpsSamples.minOrNull() ?: 0f
                val maxFps = fpsSamples.maxOrNull() ?: 0f
                val avgFrameMs = msSamples.average()
                val maxFrameMs = msSamples.maxOrNull() ?: 0.0
                val durationSec = (totalMs / 1000L).toInt()
                result = BenchmarkResult(
                    durationSec = durationSec,
                    samples = fpsSamples.size,
                    avgFps = avgFps,
                    minFps = minFps,
                    maxFps = maxFps,
                    avgFrameMs = avgFrameMs,
                    maxFrameMs = maxFrameMs,
                    aotBefore = aotBefore,
                    aotAfter = aotAfter,
                    staticCoreEnabled = staticAfter.enabled,
                    staticStatsAvailable = staticBeforeRaw != null && staticAfterRaw != null,
                    staticBefore = staticBefore,
                    staticAfter = staticAfter
                )
                status = "Complete — ${fmtDec(avgFps.toDouble())} FPS average over ${durationSec}s (${fpsSamples.size} samples)"
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                running = false
            }
        }
    }

    suspend fun measureStaticCorePhase(
        durationMs: Long,
        phaseLabel: String,
        progressFrom: Float,
        progressTo: Float
    ): PhaseSamples? {
        val staticBefore = runCatching { session.staticCoreStats() }.getOrNull() ?: StaticCoreStats()
        val fpsSamples = ArrayList<Float>(40)
        val msSamples = ArrayList<Double>(40)
        val startedAt = System.nanoTime()
        while (true) {
            delay(250)
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            if (elapsedMs >= durationMs) break
            progress = progressFrom + (progressTo - progressFrom) * (elapsedMs.toFloat() / durationMs.toFloat())
            val t = runCatching { session.getTelemetry() }.getOrNull() ?: continue
            liveFps = t.fps
            liveFrameMs = t.frameMs
            status = if (elapsedMs < 1_000L) {
                "$phaseLabel — warming up (${fmtDec(t.fps.toDouble())} FPS)"
            } else {
                "$phaseLabel — ${fmtDec(t.fps.toDouble())} FPS / ${fmtDec(t.frameMs, 2)} ms"
            }
            if (elapsedMs < 1_500L) continue
            if (t.fastForward || t.paused) continue
            if (t.fps <= 0f || t.frameMs <= 0.0) continue
            fpsSamples.add(t.fps)
            msSamples.add(t.frameMs)
        }
        if (fpsSamples.isEmpty() || msSamples.isEmpty()) return null
        val staticAfter = runCatching { session.staticCoreStats() }.getOrNull() ?: StaticCoreStats()
        return PhaseSamples(
            avgFps = fpsSamples.average().toFloat(),
            minFps = fpsSamples.minOrNull() ?: 0f,
            maxFps = fpsSamples.maxOrNull() ?: 0f,
            avgFrameMs = msSamples.average(),
            maxFrameMs = msSamples.maxOrNull() ?: 0.0,
            samples = fpsSamples.size,
            staticBefore = staticBefore,
            staticAfter = staticAfter
        )
    }

    fun startStaticCoreSmokeTest() {
        if (running) return
        result = null
        smokeResult = null
        progress = 0f
        running = true
        val restoreEnabled = staticCoreEnabled
        status = "Static Core smoke test — starting…"
        runCatching { session.setPaused(false) }
        job = scope.launch {
            try {
                status = "1/2 — Static Core OFF (baseline capture)…"
                onSetStaticCore(false)
                delay(500)
                runCatching { session.resetStaticCoreStats() }
                val off = measureStaticCorePhase(10_000L, "1/2 Static Core OFF", 0f, 0.5f)
                if (off == null) {
                    runCatching { session.setPaused(true) }
                    status = "Smoke test stopped — no samples collected (game must be running, not paused or fast-forwarding)"
                    return@launch
                }
                status = "2/2 — Static Core ON (experimental capture)…"
                onSetStaticCore(true)
                delay(500)
                runCatching { session.resetStaticCoreStats() }
                val on = measureStaticCorePhase(10_000L, "2/2 Static Core ON", 0.5f, 1f)
                runCatching { session.setPaused(true) }
                if (on == null) {
                    status = "Smoke test stopped — no samples in the Static Core ON phase"
                    return@launch
                }
                progress = 1f
                smokeResult = StaticCoreSmokeResult(off, on, restoreEnabled)
                status = "Smoke test complete — OFF ${fmtDec(off.avgFps.toDouble(), 2)} FPS vs ON " +
                    "${fmtDec(on.avgFps.toDouble(), 2)} FPS (${fmtSigned((on.avgFps - off.avgFps).toDouble(), 2)}); " +
                    "Static Core restored to ${if (restoreEnabled) "ON" else "OFF"}"
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                status = "Smoke test failed: ${t.javaClass.simpleName}: ${t.message}"
            } finally {
                // Always restore the preference the user had before the test,
                // even on cancellation or error, and leave the game paused.
                onSetStaticCore(restoreEnabled)
                runCatching { session.setPaused(true) }
                running = false
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)
    ) {
        if (staticCoreEnabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(FlipRed.copy(alpha = 0.12f))
                    .border(1.dp, FlipRed.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    "STATIC CORE (EXPERIMENTAL) IS ON",
                    color = FlipRed,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
                Text(
                    "Benchmark results below include the experimental static core. If you see glitches, timing/audio problems or crashes, turn it off — the game goes back to the normal ARM64 JIT.",
                    color = FlipText,
                    fontSize = 8.5.sp,
                    lineHeight = 11.sp
                )
                MenuActionButton(
                    label = "TURN OFF STATIC CORE",
                    icon = Icons.Default.Close,
                    modifier = Modifier.fillMaxWidth()
                ) { onSetStaticCore(false) }
            }
        }
        MenuSectionBox("Performance Lab") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FlipBg)
                        .border(1.dp, FlipBorder, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Speed, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(14.dp))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(status, color = FlipText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "Runs the live game under this menu for 10s, sampling FPS & frame time every 250 ms, then scores the run and estimates battery life.",
                        color = FlipTextMuted,
                        fontSize = 8.5.sp,
                        lineHeight = 11.sp
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(FlipBg)
                    .border(1.dp, FlipBorder, RoundedCornerShape(3.dp))
            ) {
                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0.01f, 1f))
                            .height(6.dp)
                            .background(FlipPrimary)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (running) "LIVE ${fmtDec(liveFps.toDouble())} FPS • ${fmtDec(liveFrameMs, 2)} ms" else "10 SECOND RUN",
                    color = FlipTextMuted,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1
                )
                Text(
                    "${(progress.coerceIn(0f, 1f) * 100f).toInt()}%",
                    color = FlipPrimary,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1
                )
            }
            MenuActionButton(
                label = when {
                    running -> "BENCHMARK RUNNING…"
                    result != null -> "RUN 10s BENCHMARK AGAIN"
                    else -> "RUN 10s BENCHMARK"
                },
                icon = Icons.Default.Speed,
                primary = true,
                enabled = true,
                modifier = Modifier.fillMaxWidth()
            ) { if (!running) startBenchmark() }
            Text(
                "ASSUMED BATTERY CAPACITY — MODEL INPUT",
                color = FlipTextDim,
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.7.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                BENCH_CAPACITY_OPTIONS_MAH.forEach { mah ->
                    MenuChoiceChip(
                        label = "$mah mAh",
                        selected = capacityMah == mah,
                        modifier = Modifier.weight(1f)
                    ) { capacityMah = mah }
                }
            }
        }

        MenuSectionBox("Comparison Note (optional, user-entered)") {
            Text(
                "Optional: record a reference FPS you measured on the same device in another emulator, or with Direct ROM in Flip Native, plus notes (settings, scene, resolution). Flip Native never measures this value — it is only added to the shared report for context.",
                color = FlipTextMuted,
                fontSize = 8.5.sp,
                lineHeight = 11.sp
            )
            BenchmarkStatRow(
                "Reference FPS (user-entered)",
                comparisonNote.referenceFps?.let { "${fmtDec(it, 2)} FPS" } ?: "not set"
            )
            BenchmarkStatRow(
                "Reference note",
                if (comparisonNote.note.isBlank()) "not set"
                else "${comparisonNote.note.length} / ${BenchmarkHistory.COMPARISON_NOTE_MAX_CHARS} chars"
            )
            if (comparisonNote.note.isNotBlank()) {
                Text(
                    comparisonNote.note,
                    color = FlipText,
                    fontSize = 9.sp,
                    lineHeight = 11.5.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            result?.let { res ->
                comparisonNote.referenceFps?.let { ref ->
                    val d = res.avgFps.toDouble() - ref
                    BenchmarkStatRow(
                        "This run vs reference",
                        "${fmtSigned(d, 2)} FPS (run ${fmtDec(res.avgFps.toDouble(), 2)})"
                    )
                }
            }
            if (editingField == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MenuActionButton(
                        label = if (comparisonNote.referenceFps != null) "EDIT REF FPS" else "SET REF FPS",
                        icon = Icons.Default.Edit,
                        modifier = Modifier.weight(1f).focusRequester(comparisonEditFocus)
                    ) { openComparisonEditor(ComparisonField.REFERENCE_FPS) }
                    MenuActionButton(
                        label = if (comparisonNote.note.isBlank()) "ADD NOTE" else "EDIT NOTE",
                        icon = Icons.Default.Edit,
                        modifier = Modifier.weight(1f)
                    ) { openComparisonEditor(ComparisonField.NOTE) }
                }
                if (!comparisonNote.isEmpty) {
                    MenuActionButton(
                        label = "CLEAR COMPARISON NOTE",
                        icon = Icons.Default.Delete,
                        modifier = Modifier.fillMaxWidth()
                    ) { clearComparison() }
                }
                comparisonSavedNote?.let {
                    Text(it, color = FlipPrimary, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            } else {
                Text(
                    if (editingField == ComparisonField.REFERENCE_FPS) {
                        "Enter reference FPS (digits and decimal point; leave blank to clear):"
                    } else {
                        "Type a comparison note (max ${BenchmarkHistory.COMPARISON_NOTE_MAX_CHARS} characters):"
                    },
                    color = FlipText,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 11.sp
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FlipBg)
                        .border(1.dp, FlipPrimary.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        if (editBuffer.isEmpty()) {
                            if (editingField == ComparisonField.REFERENCE_FPS) "e.g. 58.5" else "e.g. Other emulator, default settings, 2x scale"
                        } else editBuffer,
                        color = if (editBuffer.isEmpty()) FlipTextDim else FlipText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                editError?.let {
                    Text(it, color = FlipRed, fontSize = 8.5.sp, lineHeight = 11.sp)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewOnCompose()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FlipBg)
                        .border(1.dp, FlipBorderStrong, RoundedCornerShape(12.dp))
                ) {
                    FlipKeyboard(
                        onKey = { key ->
                            when (editingField) {
                                ComparisonField.REFERENCE_FPS -> {
                                    val next = editBuffer + key
                                    if (next.length <= 6 &&
                                        next.count { it == '.' } <= 1 &&
                                        next.all { it.isDigit() || it == '.' }
                                    ) {
                                        editBuffer = next
                                        editError = null
                                    }
                                }
                                ComparisonField.NOTE -> {
                                    if (editBuffer.length < BenchmarkHistory.COMPARISON_NOTE_MAX_CHARS) {
                                        editBuffer = editBuffer + key
                                    }
                                }
                                null -> Unit
                            }
                        },
                        onBackspace = {
                            editBuffer = editBuffer.dropLast(1)
                            editError = null
                        },
                        onDone = { commitComparisonEditor() },
                        doneLabel = "SAVE",
                        startSymbols = editingField == ComparisonField.REFERENCE_FPS
                    )
                }
            }
        }

        MenuSectionBox("Static Core Diagnostic (EXPERIMENTAL)") {
            Text(
                "Runs two consecutive 10 s captures in the same session — Static Core OFF, then ON — compares FPS and frame time, and reads the native static-core counters (executions, compilations, fallback ratio, cache). Your Static Core setting is restored afterwards.",
                color = FlipTextMuted,
                fontSize = 8.5.sp,
                lineHeight = 11.sp
            )
            MenuActionButton(
                label = when {
                    running -> "DIAGNOSTIC RUNNING…"
                    smokeResult != null -> "RUN A/B SMOKE TEST AGAIN"
                    else -> "RUN STATIC CORE A/B SMOKE TEST (20s)"
                },
                icon = Icons.Default.Memory,
                enabled = !running,
                modifier = Modifier.fillMaxWidth()
            ) { if (!running) startStaticCoreSmokeTest() }
            smokeResult?.let { s ->
                val offD = StaticCoreDiagnostics.delta(s.off.staticBefore, s.off.staticAfter)
                val onD = StaticCoreDiagnostics.delta(s.on.staticBefore, s.on.staticAfter)
                BenchmarkStatRow("OFF avg FPS (baseline)", fmtDec(s.off.avgFps.toDouble(), 2))
                BenchmarkStatRow("ON avg FPS (experimental)", fmtDec(s.on.avgFps.toDouble(), 2))
                BenchmarkStatRow(
                    "Delta avg FPS (ON - OFF)",
                    fmtSigned((s.on.avgFps - s.off.avgFps).toDouble(), 2)
                )
                BenchmarkStatRow(
                    "Delta avg frame time",
                    "${fmtSigned(s.on.avgFrameMs - s.off.avgFrameMs, 2)} ms"
                )
                BenchmarkStatRow("Off-phase static dispatches", "${offD.attempts} (expected 0)")
                BenchmarkStatRow(
                    "ON static executions",
                    "${onD.executions} (${StaticCoreDiagnostics.fmtPercent(onD.executionPercent)} of attempts)"
                )
                BenchmarkStatRow("ON compilations", "${onD.compilations}")
                BenchmarkStatRow(
                    "ON fallback ratio",
                    "${StaticCoreDiagnostics.fmtPercent(onD.jitFallbackPercent)} JIT-routed (unsupported ${onD.unsupported}, ${StaticCoreDiagnostics.fmtPercent(onD.unsupportedPercent)})"
                )
                BenchmarkStatRow(
                    "ON block cache now",
                    "${onD.cacheBlocks} blocks • ${StaticCoreDiagnostics.fmtBytes(onD.cacheBytes)}"
                )
                Text(
                    "Restored setting: ${if (s.restoredEnabled) "Static Core ON" else "Static Core OFF (default)"}. A single 10 s capture is noisy — treat deltas as a smoke check, not a benchmark claim. Experimental and unverified by automated on-device tests.",
                    color = FlipTextDim,
                    fontSize = 8.sp,
                    lineHeight = 10.5.sp
                )
                MenuActionButton(
                    label = "SHARE SMOKE TEST REPORT",
                    icon = Icons.Default.Share,
                    modifier = Modifier.fillMaxWidth()
                ) { onShareBenchmark(buildStaticCoreSmokeReport(game, profile, s)) }
            }
        }

        result?.let { r ->
            val m = computeBenchmarkMetrics(
                profile = profile,
                durationSec = r.durationSec,
                avgFps = r.avgFps,
                minFps = r.minFps,
                avgFrameMs = r.avgFrameMs,
                maxFrameMs = r.maxFrameMs,
                aotAfter = r.aotAfter,
                capacityMah = capacityMah
            )
            val report = buildBenchmarkReport(
                game = game,
                profile = profile,
                durationSec = r.durationSec,
                samples = r.samples,
                avgFps = r.avgFps,
                minFps = r.minFps,
                maxFps = r.maxFps,
                avgFrameMs = r.avgFrameMs,
                maxFrameMs = r.maxFrameMs,
                aotBefore = r.aotBefore,
                aotAfter = r.aotAfter,
                metrics = m,
                staticCoreEnabled = r.staticCoreEnabled,
                staticStatsAvailable = r.staticStatsAvailable,
                staticBefore = r.staticBefore,
                staticAfter = r.staticAfter,
                baseline = baseline,
                comparisonNote = comparisonNote
            )
            val coveragePct = aotCoveragePercent(r.aotAfter)

            MenuSectionBox("Results") {
                BenchmarkStatRow("Boot source", if (game.isBuilt) "NATIVE BUILD" else "DIRECT ROM")
                BenchmarkStatRow("Average FPS", "${fmtDec(r.avgFps.toDouble(), 2)} / ${m.targetFps} target")
                BenchmarkStatRow("Min / Max FPS", "${fmtDec(r.minFps.toDouble())} / ${fmtDec(r.maxFps.toDouble())}")
                BenchmarkStatRow("Avg / Max frame time", "${fmtDec(r.avgFrameMs, 2)} / ${fmtDec(r.maxFrameMs, 2)} ms")
                BenchmarkStatRow("Target frame time", "${fmtDec(m.targetFrameMs, 3)} ms")
                BenchmarkStatRow("Frame budget used", "${fmtDec(m.frameBudgetPct, 1)}%")
                BenchmarkStatRow(
                    "Avg headroom",
                    if (m.headroomMs >= 0.0) "${fmtDec(m.headroomMs, 2)} ms" else "${fmtDec(-m.headroomMs, 2)} ms over budget"
                )
                BenchmarkStatRow(
                    "Missed frames (est.)",
                    if (m.missedFps > 0.0) "~${fmtDec(m.missedFps, 1)} fps (~${m.missedFramesTotal} in ${r.durationSec}s)" else "None — on target"
                )
                BenchmarkStatRow("Samples", "${r.samples} over ${r.durationSec}s")
                BenchmarkStatRow("AOT hints (game)", "ARM9 ${game.arm9AotBlocks} / ARM7 ${game.arm7AotBlocks}")
                BenchmarkStatRow("Static codegen", staticCodegenStatText(game))
                BenchmarkStatRow(
                    "Hint coverage (AOT index)",
                    "${fmtDec(coveragePct, 1)}% (${r.aotAfter.getOrElse(0) { 0 }} / ${r.aotAfter.getOrElse(1) { 0 }} blocks)"
                )
                BenchmarkStatRow("Valid registered hints", "${r.aotAfter.getOrElse(2) { 0 }}")
                BenchmarkStatRow(
                    "Static Core (EXPERIMENTAL)",
                    when {
                        !r.staticStatsAvailable -> "native stats unavailable"
                        r.staticCoreEnabled -> "ON — experimental"
                        else -> "OFF — default (ARM64 JIT)"
                    }
                )
                if (r.staticStatsAvailable) {
                    val sd = StaticCoreDiagnostics.delta(r.staticBefore, r.staticAfter)
                    BenchmarkStatRow("Blocks compiled (this run)", "${sd.compilations}")
                    BenchmarkStatRow(
                        "Blocks executed (this run)",
                        "${sd.executions} (${StaticCoreDiagnostics.fmtPercent(sd.executionPercent)} of attempts)"
                    )
                    BenchmarkStatRow(
                        "Fallback ratio (JIT-routed)",
                        "${StaticCoreDiagnostics.fmtPercent(sd.jitFallbackPercent)} (unsupported ${sd.unsupported})"
                    )
                    if (r.staticCoreEnabled) {
                        BenchmarkStatRow(
                            "Static block cache",
                            "${sd.cacheBlocks} blocks • ${StaticCoreDiagnostics.fmtBytes(sd.cacheBytes)}"
                        )
                    } else {
                        BenchmarkStatRow("Static dispatches this run", "0 — toggle off, ARM64 JIT only")
                    }
                } else {
                    BenchmarkStatRow("Static core metrics", "native counters unavailable in this build")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                MenuActionButton(
                    label = if (baseline != null) "UPDATE BASELINE" else "SAVE AS BASELINE",
                    icon = Icons.Default.Save,
                    primary = true,
                    modifier = Modifier.weight(1f)
                ) {
                    val snapshot = BenchmarkSnapshot(
                        timestamp = System.currentTimeMillis(),
                        appVersion = BuildConfig.VERSION_NAME,
                        gameTitle = game.cleanTitle,
                        gameCode = game.gameCode,
                        bootSource = if (game.isBuilt) "NATIVE BUILD" else "DIRECT ROM",
                        avgFps = r.avgFps,
                        minFps = r.minFps,
                        maxFps = r.maxFps,
                        avgFrameMs = r.avgFrameMs,
                        maxFrameMs = r.maxFrameMs,
                        estimatedPowerW = m.estimatedPowerW,
                        estimatedBatteryHours = m.estimatedBatteryHours,
                        capacityMah = m.capacityMah,
                        hintCoveragePct = coveragePct,
                        overallScore = m.overallScore
                    )
                    BenchmarkHistory.saveBaseline(context, snapshot)
                    baseline = snapshot
                    baselineNote = "Baseline saved for ${game.gameCode}"
                }
                if (baseline != null) {
                    MenuActionButton(
                        label = "CLEAR BASELINE",
                        icon = Icons.Default.Delete,
                        modifier = Modifier.weight(1f)
                    ) {
                        BenchmarkHistory.clearBaseline(context, game.gameCode)
                        baseline = null
                        baselineNote = "Baseline cleared for ${game.gameCode}"
                    }
                }
            }
            if (baselineNote != null) {
                Text(baselineNote ?: "", color = FlipTextMuted, fontSize = 9.sp, maxLines = 1)
            }

            baseline?.let { b ->
                val dAvgFps = (r.avgFps - b.avgFps).toDouble()
                val dMinFps = (r.minFps - b.minFps).toDouble()
                val dAvgFrameMs = r.avgFrameMs - b.avgFrameMs
                val dBatteryHours = if (b.estimatedBatteryHours > 0.0 && m.estimatedBatteryHours > 0.0) {
                    m.estimatedBatteryHours - b.estimatedBatteryHours
                } else null
                val dOverall = (m.overallScore - b.overallScore).toDouble()
                val savedStamp = remember(b.timestamp) {
                    runCatching {
                        java.text.SimpleDateFormat("MMM d, HH:mm", Locale.US).format(java.util.Date(b.timestamp))
                    }.getOrDefault("earlier")
                }
                MenuSectionBox("Comparison vs Baseline") {
                    Text(
                        "Baseline: $savedStamp • ${b.bootSource.ifBlank { "UNKNOWN" }} • v${b.appVersion.ifBlank { "?" }} • ${b.capacityMah} mAh",
                        color = FlipTextMuted,
                        fontSize = 8.5.sp,
                        lineHeight = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    BenchmarkDeltaRow(
                        label = "Avg FPS",
                        delta = dAvgFps,
                        deltaText = "${fmtSigned(dAvgFps, 2)} FPS",
                        baselineText = "${fmtDec(b.avgFps.toDouble(), 2)} FPS",
                        betterWhenHigher = true
                    )
                    BenchmarkDeltaRow(
                        label = "Min FPS",
                        delta = dMinFps,
                        deltaText = "${fmtSigned(dMinFps, 2)} FPS",
                        baselineText = "${fmtDec(b.minFps.toDouble(), 2)} FPS",
                        betterWhenHigher = true
                    )
                    BenchmarkDeltaRow(
                        label = "Avg frame time",
                        delta = dAvgFrameMs,
                        deltaText = "${fmtSigned(dAvgFrameMs, 2)} ms",
                        baselineText = "${fmtDec(b.avgFrameMs, 2)} ms",
                        betterWhenHigher = false
                    )
                    BenchmarkDeltaRow(
                        label = "Estimated battery life",
                        delta = dBatteryHours,
                        deltaText = if (dBatteryHours != null) "${fmtSigned(dBatteryHours, 2)} h" else "n/a",
                        baselineText = if (b.estimatedBatteryHours > 0.0) fmtBatteryLife(b.estimatedBatteryHours) else "—",
                        betterWhenHigher = true
                    )
                    BenchmarkDeltaRow(
                        label = "Overall score",
                        delta = dOverall,
                        deltaText = "${fmtSigned(dOverall, 0)} pts",
                        baselineText = "${b.overallScore} / 100",
                        betterWhenHigher = true
                    )
                    Text(
                        "+ means this run is higher than baseline. Lower frame time is better; higher FPS, battery life and score are better.",
                        color = FlipTextDim,
                        fontSize = 8.sp,
                        lineHeight = 10.5.sp
                    )
                }
            }

            MenuSectionBox("Flip Native Scorecard") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("OVERALL SCORE", color = FlipTextDim, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("${m.overallScore}", color = FlipPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text(
                                "/ 100",
                                color = FlipTextMuted,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                    Text(
                        benchmarkGrade(m.overallScore),
                        color = FlipPrimary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.7.sp
                    )
                }
                BenchmarkScoreRow("Smoothness", m.smoothnessScore)
                BenchmarkScoreRow("Stability", m.stabilityScore)
                BenchmarkScoreRow("Efficiency", m.efficiencyScore)
                BenchmarkScoreRow("AOT Readiness", m.aotReadinessScore)
                Text(
                    "Smoothness = avg FPS / target • Stability = min FPS vs target + worst-frame spike • Efficiency = estimated power vs battery mode • AOT = hint coverage + valid hints",
                    color = FlipTextDim,
                    fontSize = 8.sp,
                    lineHeight = 10.5.sp
                )
            }

            MenuSectionBox("Battery Life Estimate") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(FlipPrimary.copy(alpha = 0.12f))
                        .border(1.dp, FlipPrimary.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "MODEL ESTIMATE — not a measured power draw",
                        color = FlipPrimary,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1
                    )
                }
                BenchmarkStatRow("Estimated power draw", "${fmtDec(m.estimatedPowerW, 2)} W")
                BenchmarkStatRow("Assumed battery", "${m.capacityMah} mAh • ${fmtDec(m.batteryWh, 2)} Wh")
                BenchmarkStatRow("Estimated battery life", fmtBatteryLife(m.estimatedBatteryHours))
                Text(
                    "Model: ${fmtDec(BENCH_BASE_POWER_W, 2)} W base + ${fmtDec(m.computePowerW, 2)} W compute (load × ${fmtDec(BENCH_COMPUTE_MAX_W, 1)} W)" +
                        " + ${fmtDec(m.presentationPowerW, 2)} W presentation (${profile.batteryMode.label}" +
                        (if (coveragePct > 50.0) ", -0.10 W AOT >50% bonus" else "") + ")" +
                        (if (m.threadedPowerW > 0.0) " + ${fmtDec(m.threadedPowerW, 2)} W threaded 3D" else "") +
                        " • ${fmtDec(m.batteryWh, 2)} Wh / ${fmtDec(m.estimatedPowerW, 2)} W = ${fmtDec(m.estimatedBatteryHours, 1)} h",
                    color = FlipTextDim,
                    fontSize = 8.sp,
                    lineHeight = 10.5.sp
                )
            }

            MenuSectionBox("Native Build vs Direct ROM") {
                Text(
                    "Run this same 10s benchmark once with Direct ROM / Direct launch from ROM and once with a native build to compare FPS, stability and hint coverage on-device. You can record the other result in the optional Comparison Note above (Reference FPS + note) so it travels with the shared report.",
                    color = FlipText,
                    fontSize = 9.sp,
                    lineHeight = 12.sp
                )
                BenchmarkStatRow("This run's boot source", if (game.isBuilt) "NATIVE BUILD" else "DIRECT ROM")
                BenchmarkStatRow("Hint coverage", "${fmtDec(coveragePct, 1)}%")
                BenchmarkStatRow(
                    "Comparison note",
                    comparisonNote.referenceFps?.let { "ref ${fmtDec(it, 2)} FPS" } ?: if (comparisonNote.note.isBlank()) "none" else "note saved"
                )
                Text(
                    "Normal execution uses the ARM64 JIT. Static Core (Experimental) runs only its verified subset with per-instruction cycle timing, IRQ/halt/exception checkpoints, a self-modifying-code-safe page-generation cache and automatic JIT fallback; it is not full static recompilation and is unverified on-device. Battery/power numbers above are model estimates, not hardware measurements. The shared report lists the full methodology and caveats.",
                    color = FlipTextMuted,
                    fontSize = 8.5.sp,
                    lineHeight = 11.sp
                )
            }

            MenuActionButton(
                label = "SHARE STATS",
                icon = Icons.Default.Share,
                primary = true,
                modifier = Modifier.fillMaxWidth()
            ) { onShareBenchmark(report) }
        }
    }
}

@Composable
private fun BenchmarkStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = FlipTextMuted,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(value, color = FlipText, fontSize = 10.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
private fun BenchmarkDeltaRow(
    label: String,
    delta: Double?,
    deltaText: String,
    baselineText: String,
    betterWhenHigher: Boolean
) {
    val deltaColor = when {
        delta == null || kotlin.math.abs(delta) < 0.005 -> FlipTextMuted
        (delta > 0.0) == betterWhenHigher -> FlipPrimary
        else -> FlipRed
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(label, color = FlipTextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Baseline $baselineText", color = FlipTextDim, fontSize = 8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(deltaText, color = deltaColor, fontSize = 10.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
private fun BenchmarkScoreRow(label: String, score: Int) {
    val clamped = score.coerceIn(0, 100)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            label,
            color = FlipTextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.width(76.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(FlipBg)
                .border(1.dp, FlipBorder, RoundedCornerShape(3.dp))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((clamped / 100f).coerceIn(0.02f, 1f))
                    .height(6.dp)
                    .background(
                        when {
                            clamped >= 75 -> FlipPrimary
                            clamped >= 50 -> FlipSecondary
                            else -> FlipRed
                        }
                    )
            )
        }
        Text(
            "$clamped",
            color = FlipText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            modifier = Modifier.width(24.dp)
        )
    }
}

@Composable
private fun MenuSectionBox(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FlipSurfaceElevated)
            .border(1.dp, FlipBorder, RoundedCornerShape(14.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title.uppercase(), color = FlipTextDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        content()
    }
}

@Composable
private fun CleanToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(enabled = enabled, onClickLabel = title) { onChange(!checked) }
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = if (enabled) FlipText else FlipTextDim, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = FlipTextMuted, fontSize = 9.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 22.dp)
                .clip(CircleShape)
                .background(if (checked) FlipPrimary else FlipBg)
                .border(1.dp, if (checked) FlipPrimary else FlipBorderStrong, CircleShape)
                .padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(if (checked) FlipColors.current.onPrimary else FlipTextDim)
            )
        }
    }
}
