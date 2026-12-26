package com.flipnative.app.ui.screens

import android.graphics.BitmapFactory
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.automirrored.filled.ViewQuilt
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.flipnative.app.data.LibraryRepository
import com.flipnative.app.engine.*
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.TouchControlsOverlay
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class PlayMenuPage(val title: String) {
    HOME("In-Game Menu"),
    SAVES("Save States"),
    LAYOUT("Screen Layout"),
    VIDEO("Video & Shaders"),
    CHEATS("Action Replay Cheats"),
    AUDIO("Audio & Microphone"),
    CONTROLS("Controls & Mapping"),
    GAME_SETTINGS("Per-Game Settings"),
    GLOBAL_SETTINGS("Global Settings")
}

private enum class SaveGalleryIntent { SAVE, LOAD }

private enum class ConfirmPopupAction {
    RESET,
    EXIT,
    OVERWRITE_SLOT,
    LOAD_SLOT
}

private val MENU_AUDIO_INTERP = listOf("None", "Linear", "Cosine", "Cubic", "SNES Gaussian")

@Composable
fun PlayScreen(
    game: GameEntry,
    session: FlipSessionController,
    gamepadMapper: GamepadMapper,
    gamepadConnected: Boolean,
    settings: AppSettings,
    hasCustomProfile: Boolean,
    shaderProfiles: List<ShaderProfile>,
    resolveShaderSource: (GameProfile) -> String,
    dualScreenActive: Boolean,
    screensSwapped: Boolean,
    layoutMode: ScreenLayoutMode,
    lidClosed: Boolean,
    pointerVisible: Boolean,
    pointerNormX: Float,
    pointerNormY: Float,
    pointerPressed: Boolean,
    menuOpen: Boolean,
    menuPageId: String,
    onMenuPageChange: (String) -> Unit,
    onSwapScreens: () -> Unit,
    onSelectLayout: (ScreenLayoutMode) -> Unit,
    onToggleLid: (Boolean) -> Unit,
    onUpdateGameProfile: (GameProfile) -> Unit,
    onResetGameProfile: () -> Unit,
    onUpdateGlobalSettings: (AppSettings) -> Unit,
    onShaderUpdated: (String) -> Unit,
    onFilterUpdated: (TextureFilterMode) -> Unit,
    onToggleMenu: (Boolean) -> Unit,
    onSaveState: (Int) -> Boolean,
    onLoadState: (Int) -> Boolean,
    onDeleteState: (Int) -> Boolean,
    hasSaveState: (Int) -> Boolean,
    stateThumbPath: (Int) -> String?,
    stateSavedAt: (Int) -> Long,
    onRewindStep: () -> Boolean,
    onResetGame: () -> Boolean,
    onScreenshot: () -> Boolean,
    onExportStates: () -> Unit,
    onImportStates: () -> Unit,
    onImportCheatFile: () -> Unit,
    capturingButton: DsButton?,
    onBeginButtonCapture: (DsButton) -> Unit,
    onCancelButtonCapture: () -> Unit,
    onPickRomFolder: () -> Unit,
    onPickSavesFolder: () -> Unit,
    onPickBiosFolder: () -> Unit,
    onScrapeAllArtwork: () -> Unit,
    onClearArtworkCache: () -> Unit,
    onOpenButtonMapping: () -> Unit,
    onOpenUserProfile: () -> Unit,
    onOpenSetupWizard: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onShareLogs: () -> Unit,
    onExitGame: () -> Unit
) {
    val c = FlipColors.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val isLandscape = config.screenWidthDp >= config.screenHeightDp
    val compactHeight = config.screenHeightDp < 460

    var telemetry by remember { mutableStateOf(SessionTelemetry()) }
    var sessionSeconds by remember { mutableLongStateOf(0L) }
    var currentProfile by remember(game.gameCode) { mutableStateOf(game.profile) }
    LaunchedEffect(game.profile) {
        if (game.profile != currentProfile) currentProfile = game.profile
    }

    var saveIntent by remember { mutableStateOf(SaveGalleryIntent.SAVE) }
    var selectedSlot by remember { mutableIntStateOf(1) }
    var slotRefresh by remember { mutableIntStateOf(0) }
    var toastNote by remember { mutableStateOf<String?>(null) }
    var confirmAction by remember { mutableStateOf<ConfirmPopupAction?>(null) }
    var confirmSlotTarget by remember { mutableIntStateOf(1) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { FlipNativeBridge.nativeSetLidClosed(false) }
            runCatching { FlipNativeBridge.nativeSetMicBlow(false) }
        }
    }

    fun mutateProfile(transform: GameProfile.() -> GameProfile) {
        val updated = currentProfile.transform()
        currentProfile = updated
        onUpdateGameProfile(updated)
    }

    val renderer = remember(game.id, dualScreenActive, settings.externalDisplayMode) {
        val role = when {
            dualScreenActive && settings.externalDisplayMode == ExternalDisplayMode.SECOND_SCREEN ->
                SingleDisplayRole.TOP_ONLY
            dualScreenActive && settings.externalDisplayMode == ExternalDisplayMode.TOP_ONLY ->
                SingleDisplayRole.BOTTOM_ONLY
            else -> SingleDisplayRole.DUAL_PANEL
        }
        DsScreenRenderer(session, role).apply {
            setFragmentShaderSource(resolveShaderSource(currentProfile))
            integerScaling = currentProfile.integerScaling
            keepAspectRatio = currentProfile.keepAspectRatio
            screenGapPx = with(density) { currentProfile.screenGapDp.dp.toPx() }
            hybridRatio = currentProfile.hybridRatio
            updateFilter(currentProfile.textureFilter)
        }
    }

    LaunchedEffect(screensSwapped) {
        renderer.screensSwapped = screensSwapped
        renderer.requestRedraw()
    }
    LaunchedEffect(layoutMode) {
        renderer.layoutMode = layoutMode
        renderer.requestRedraw()
    }
    LaunchedEffect(
        currentProfile.integerScaling,
        currentProfile.keepAspectRatio,
        currentProfile.screenGapDp,
        currentProfile.hybridRatio,
        currentProfile.textureFilter
    ) {
        renderer.integerScaling = currentProfile.integerScaling
        renderer.keepAspectRatio = currentProfile.keepAspectRatio
        renderer.screenGapPx = with(density) { currentProfile.screenGapDp.dp.toPx() }
        renderer.hybridRatio = currentProfile.hybridRatio
        renderer.updateFilter(currentProfile.textureFilter)
    }
    LaunchedEffect(currentProfile.shadersEnabled, currentProfile.shaderProfile) {
        val glsl = resolveShaderSource(currentProfile)
        renderer.setFragmentShaderSource(glsl)
        onShaderUpdated(glsl)
    }

    LaunchedEffect(Unit) {
        while (true) {
            telemetry = session.getTelemetry()
            sessionSeconds = session.sessionElapsedSeconds()
            delay(250)
        }
    }

    // Save slots: 0 (Quick Save), 1..8 (Manual), 9 (Auto-Save)
    val allSlots = remember { listOf(LibraryRepository.SLOT_QUICKSAVE) + (1..8).toList() + listOf(LibraryRepository.SLOT_AUTOSAVE) }
    val slotSaved = remember(slotRefresh, game.id, menuOpen) {
        allSlots.associateWith { slot -> runCatching { hasSaveState(slot) }.getOrDefault(false) }
    }
    val slotThumbs = remember(slotRefresh, game.id, menuOpen) {
        allSlots.associateWith { slot ->
            val path = runCatching { stateThumbPath(slot) }.getOrNull()
            if (slotSaved[slot] == true && !path.isNullOrBlank()) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            } else null
        }
    }
    val slotTimes = remember(slotRefresh, game.id, menuOpen) {
        allSlots.associateWith { slot -> runCatching { stateSavedAt(slot) }.getOrDefault(0L) }
    }

    val page = remember(menuPageId) {
        PlayMenuPage.entries.firstOrNull { it.name == menuPageId } ?: PlayMenuPage.HOME
    }
    val menuFirstFocus = remember { FocusRequester() }

    LaunchedEffect(menuOpen) {
        if (menuOpen) {
            slotRefresh++
            confirmAction = null
        }
    }
    val showInlineGameSettings = page == PlayMenuPage.GAME_SETTINGS
    val showInlineGlobalSettings = page == PlayMenuPage.GLOBAL_SETTINGS
    val inlineEditorOpen = showInlineGameSettings || showInlineGlobalSettings
    val bodyScroll = rememberScrollState()
    // Never attached to any node: handed to outgoing AnimatedContent pages so the real
    // first-focus requester can only ever resolve to the page that is currently on screen.
    val detachedFocus = remember { FocusRequester() }

    // Deterministic focus landing: every page change (and each menu open) resets the body
    // scroll to the top and retries until the page's first focusable control actually holds
    // focus, so D-pad / A never start on a stale or removed node.
    LaunchedEffect(menuOpen, page) {
        if (!menuOpen) return@LaunchedEffect
        runCatching { bodyScroll.scrollTo(0) }
        if (inlineEditorOpen) return@LaunchedEffect
        var landed = false
        var attempt = 0
        while (!landed && attempt < 10) {
            delay(if (attempt == 0) 140L else 60L)
            landed = runCatching { menuFirstFocus.requestFocus() }.isSuccess
            attempt++
        }
    }
    LaunchedEffect(toastNote) {
        if (toastNote != null) {
            delay(2400)
            toastNote = null
        }
    }

    fun resumeGame() {
        confirmAction = null
        onMenuPageChange(PlayMenuPage.HOME.name)
        session.setPaused(false)
        onToggleMenu(false)
    }

    fun openMenu() {
        session.setFastForward(false)
        session.setPaused(true)
        onMenuPageChange(PlayMenuPage.HOME.name)
        onToggleMenu(true)
    }

    // System back / gesture back while the popup is open: cancel capture, step back to HOME,
    // then resume. Mirrors the gamepad B handling so back can never leave the menu stuck.
    BackHandler(enabled = menuOpen) {
        when {
            capturingButton != null -> onCancelButtonCapture()
            page != PlayMenuPage.HOME -> onMenuPageChange(PlayMenuPage.HOME.name)
            else -> resumeGame()
        }
    }

    fun executeSave(slot: Int) {
        val ok = onSaveState(slot)
        slotRefresh++
        toastNote = if (ok) "Saved to ${slotDisplayName(slot)}" else "Failed saving ${slotDisplayName(slot)}"
    }

    fun executeLoad(slot: Int) {
        val ok = onLoadState(slot)
        slotRefresh++
        if (ok) {
            toastNote = "Loaded ${slotDisplayName(slot)}"
            resumeGame()
        } else {
            toastNote = "${slotDisplayName(slot)} is empty"
        }
    }

    fun requestSave(slot: Int) {
        if (settings.confirmStateOverwrite && slotSaved[slot] == true) {
            confirmSlotTarget = slot
            confirmAction = ConfirmPopupAction.OVERWRITE_SLOT
        } else {
            executeSave(slot)
        }
    }

    fun requestLoad(slot: Int) {
        if (slotSaved[slot] != true) {
            toastNote = "${slotDisplayName(slot)} is empty"
            return
        }
        if (settings.confirmStateLoad) {
            confirmSlotTarget = slot
            confirmAction = ConfirmPopupAction.LOAD_SLOT
        } else {
            executeLoad(slot)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // 1. Live OpenGL ES 3.0 Nintendo DS / DSi Viewport
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GlTextureHost(ctx, renderer).apply {
                    setOnTouchListener { _, event ->
                        // Swallow every touch while the popup is open so the emulated touch
                        // screen never receives accidental input underneath the menu.
                        if (menuOpen) return@setOnTouchListener true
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

        // 2. Virtual Right-Stick Stylus Cursor (drawn precisely over the DS touch screen rect)
        if (pointerVisible && !menuOpen && !currentProfile.hideAllUi) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rect = renderer.bottomScreenRectPx
                if (rect.width() > 4f && rect.height() > 4f) {
                    val px = if (renderer.bottomScreenRotatedBook) {
                        rect.left + (1f - pointerNormY) * rect.width()
                    } else {
                        rect.left + pointerNormX * rect.width()
                    }
                    val py = if (renderer.bottomScreenRotatedBook) {
                        rect.top + pointerNormX * rect.height()
                    } else {
                        rect.top + pointerNormY * rect.height()
                    }
                    val radius = if (pointerPressed) 11.dp.toPx() else 14.dp.toPx()
                    drawCircle(
                        color = if (pointerPressed) c.primary.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.16f),
                        radius = radius,
                        center = Offset(px, py)
                    )
                    drawCircle(
                        color = if (pointerPressed) c.primary else Color.White.copy(alpha = 0.92f),
                        radius = radius,
                        center = Offset(px, py),
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(
                        color = if (pointerPressed) Color.White else c.primary,
                        radius = 3.dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }
        }

        // 3. Performance HUD (Top-Left)
        if (!currentProfile.hideAllUi && currentProfile.showPerfHud && !menuOpen) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0xB806080E))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("%.0f FPS".format(telemetry.fps), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Text("%.1f ms".format(telemetry.frameMs), color = Color.White.copy(alpha = 0.72f), fontSize = 10.sp)
                if (dualScreenActive) {
                    Text("2-DISP", color = c.primary, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        // 4. Fast-Forward / Slow-Motion Live Badge (Top-End)
        if (!currentProfile.hideAllUi && settings.showFastForwardIndicator && !menuOpen &&
            (telemetry.fastForward || telemetry.slowMotion)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(c.primary.copy(alpha = 0.92f))
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (telemetry.fastForward) Icons.Default.FastForward else Icons.Default.SlowMotionVideo,
                    contentDescription = null,
                    tint = c.onPrimary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = if (telemetry.fastForward) {
                        if (currentProfile.fastForwardSpeedCap > 1) "${currentProfile.fastForwardSpeedCap}× FF" else "MAX FF"
                    } else "0.5× SLOW",
                    color = c.onPrimary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
            }
        }

        // 5. On-Screen Touch Controls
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
            style = settings.touchPadStyle,
            leftHanded = settings.leftHandedTouch,
            showStartSelect = settings.showStartSelect,
            showMenuButton = settings.showQuickMenuButton,
            micEnabled = currentProfile.micSource == "blow",
            onOpenMenu = { openMenu() },
            onMicBlow = { active -> FlipNativeBridge.nativeSetMicBlow(active) },
            onButtonChange = { btn, down -> gamepadMapper.setTouchButton(btn, down) }
        )

        // 6. Lid Closed Sleep Indicator
        if (lidClosed && !menuOpen) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 46.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(c.surfaceElevated.copy(alpha = 0.95f))
                    .border(1.dp, c.primary.copy(alpha = 0.6f), RoundedCornerShape(99.dp))
                    .clickable { onToggleLid(false) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Bedtime, contentDescription = null, tint = c.primary, modifier = Modifier.size(14.dp))
                Text("LID CLOSED  •  SLEEP MODE", color = c.text, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            }
        }

        // 7. Console-Style Full-Screen In-Game Popup Menu (boxed & rounded cards)
        val menuOpenNow by rememberUpdatedState(menuOpen)
        val resumeAction by rememberUpdatedState { resumeGame() }
        AnimatedVisibility(
            visible = menuOpen && !inlineEditorOpen,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(120))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (c.isDark) Color(0xDE06070B) else Color(0xD80A0C12))
                    // Raw pointer input (not clickable) so the dim scrim is never a D-pad focus target.
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { if (menuOpenNow) resumeAction() })
                    },
                contentAlignment = Alignment.Center
            ) {
                AnimatedVisibility(
                    visible = menuOpen,
                    enter = scaleIn(
                        initialScale = 0.94f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                    ) + fadeIn(tween(160)),
                    exit = scaleOut(targetScale = 0.96f, animationSpec = tween(110)) + fadeOut(tween(110))
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = if (isLandscape) 18.dp else 12.dp, vertical = if (compactHeight) 8.dp else 18.dp)
                            .fillMaxWidth()
                            .widthIn(max = if (isLandscape) 780.dp else 540.dp)
                            .fillMaxHeight(if (compactHeight) 0.96f else 0.90f)
                            .clip(RoundedCornerShape(26.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong.copy(alpha = 0.85f), RoundedCornerShape(26.dp))
                            // Consume taps on the panel itself without making it focusable, so
                            // taps inside never fall through to the scrim and D-pad focus can
                            // never stall on the panel container.
                            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                            .padding(if (compactHeight) 10.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 10.dp)
                    ) {
                        // Top Header Card
                        InGameMenuHeader(
                            game = game,
                            page = page,
                            telemetry = telemetry,
                            sessionSeconds = sessionSeconds,
                            compact = compactHeight,
                            onBack = {
                                if (capturingButton != null) onCancelButtonCapture()
                                else onMenuPageChange(PlayMenuPage.HOME.name)
                            },
                            onResume = { resumeGame() }
                        )

                        // Toast notification card inside menu
                        AnimatedVisibility(visible = toastNote != null, enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(c.primary.copy(alpha = 0.14f))
                                    .border(1.dp, c.primary.copy(alpha = 0.48f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = c.primary, modifier = Modifier.size(14.dp))
                                Text(toastNote.orEmpty(), color = c.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // Scrollable Body
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(bodyScroll),
                            verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 10.dp)
                        ) {
                            AnimatedContent(
                                targetState = page,
                                transitionSpec = {
                                    (fadeIn(tween(150)) + slideInHorizontally(tween(170)) { it / 18 }) togetherWith
                                        (fadeOut(tween(100)) + slideOutHorizontally(tween(120)) { -it / 22 })
                                },
                                label = "inGameMenuPage"
                            ) { activePage ->
                                // Only the on-screen page owns the real first-focus requester;
                                // the outgoing page during a transition gets an inert one.
                                val focusHere = if (activePage == page) menuFirstFocus else detachedFocus
                                when (activePage) {
                                    PlayMenuPage.HOME -> InGameHomeGrid(
                                        profile = currentProfile,
                                        settings = settings,
                                        shaderProfiles = shaderProfiles,
                                        hasCustomProfile = hasCustomProfile,
                                        layoutMode = layoutMode,
                                        screensSwapped = screensSwapped,
                                        lidClosed = lidClosed,
                                        telemetry = telemetry,
                                        savedCount = slotSaved.count { it.value },
                                        hasQuickSave = slotSaved[LibraryRepository.SLOT_QUICKSAVE] == true,
                                        isLandscape = isLandscape,
                                        compact = compactHeight,
                                        firstFocus = focusHere,
                                        onResume = { resumeGame() },
                                        onSelectLayout = { mode ->
                                            if (layoutMode != mode) onSelectLayout(mode)
                                            if (currentProfile.defaultLayout != mode) {
                                                mutateProfile { copy(defaultLayout = mode) }
                                            }
                                            toastNote = "Layout: ${mode.shortLabel}"
                                        },
                                        onQuickSave = { requestSave(LibraryRepository.SLOT_QUICKSAVE) },
                                        onQuickLoad = { requestLoad(LibraryRepository.SLOT_QUICKSAVE) },
                                        onRewind = {
                                            val ok = onRewindStep()
                                            toastNote = if (ok) "Rewound ~1.5s (${session.rewindAvailableSteps()} steps left)" else "No rewind history yet"
                                        },
                                        onScreenshot = {
                                            val ok = onScreenshot()
                                            toastNote = if (ok) "Screenshot saved to Pictures/Flip Native" else "Screenshot failed"
                                        },
                                        onOpenSaveGallery = { intent ->
                                            saveIntent = intent
                                            onMenuPageChange(PlayMenuPage.SAVES.name)
                                        },
                                        onOpenPage = { onMenuPageChange(it.name) },
                                        onSwapScreens = {
                                            onSwapScreens()
                                            mutateProfile { copy(screensSwapped = !screensSwapped) }
                                            toastNote = if (!screensSwapped) "Screens swapped" else "Default screen order"
                                        },
                                        onToggleFastForward = {
                                            val on = session.toggleFastForward()
                                            toastNote = if (on) "Fast forward enabled" else "Normal speed"
                                        },
                                        onToggleSlowMotion = {
                                            val on = session.toggleSlowMotion()
                                            toastNote = if (on) "Slow motion (0.5×) enabled" else "Normal speed"
                                        },
                                        onToggleLid = {
                                            val next = !lidClosed
                                            onToggleLid(next)
                                            toastNote = if (next) "DS lid closed (sleep mode)" else "DS lid opened"
                                        },
                                        onToggleTouch = {
                                            val next = !currentProfile.showTouchControls
                                            mutateProfile { copy(showTouchControls = next) }
                                            toastNote = if (next) "On-screen controls visible" else "On-screen controls hidden"
                                        },
                                        onOpenGameSettings = { onMenuPageChange(PlayMenuPage.GAME_SETTINGS.name) },
                                        onOpenGlobalSettings = { onMenuPageChange(PlayMenuPage.GLOBAL_SETTINGS.name) },
                                        onRequestReset = { confirmAction = ConfirmPopupAction.RESET },
                                        onRequestExit = { confirmAction = ConfirmPopupAction.EXIT }
                                    )

                                    PlayMenuPage.SAVES -> InGameSaveStatesPage(
                                        allSlots = allSlots,
                                        intent = saveIntent,
                                        slotSaved = slotSaved,
                                        slotThumbs = slotThumbs,
                                        slotTimes = slotTimes,
                                        selectedSlot = selectedSlot,
                                        autoSaveOnExit = currentProfile.autoSaveOnExit,
                                        firstFocus = focusHere,
                                        onChangeIntent = { saveIntent = it },
                                        onSelectSlot = { selectedSlot = it },
                                        onSaveSlot = { requestSave(it) },
                                        onLoadSlot = { requestLoad(it) },
                                        onDeleteSlot = { slot ->
                                            val ok = onDeleteState(slot)
                                            slotRefresh++
                                            toastNote = if (ok) "Deleted ${slotDisplayName(slot)}" else "Slot already empty"
                                        },
                                        onToggleAutoSave = { enabled -> mutateProfile { copy(autoSaveOnExit = enabled) } },
                                        onExportStates = onExportStates,
                                        onImportStates = onImportStates
                                    )

                                    PlayMenuPage.LAYOUT -> InGameLayoutPage(
                                        profile = currentProfile,
                                        layoutMode = layoutMode,
                                        screensSwapped = screensSwapped,
                                        dualScreenActive = dualScreenActive,
                                        externalMode = settings.externalDisplayMode,
                                        firstFocus = focusHere,
                                        onSelectLayout = { mode ->
                                            if (layoutMode != mode) onSelectLayout(mode)
                                            if (currentProfile.defaultLayout != mode) {
                                                mutateProfile { copy(defaultLayout = mode) }
                                            }
                                        },
                                        onSwapScreens = {
                                            onSwapScreens()
                                            mutateProfile { copy(screensSwapped = !screensSwapped) }
                                        },
                                        onMutate = { mutateProfile(it) }
                                    )

                                    PlayMenuPage.VIDEO -> InGameVideoPage(
                                        profile = currentProfile,
                                        shaderProfiles = shaderProfiles,
                                        firstFocus = focusHere,
                                        onMutate = { transform ->
                                            val updated = currentProfile.transform()
                                            currentProfile = updated
                                            onUpdateGameProfile(updated)
                                            val glsl = resolveShaderSource(updated)
                                            renderer.setFragmentShaderSource(glsl)
                                            onShaderUpdated(glsl)
                                            renderer.updateFilter(updated.textureFilter)
                                            onFilterUpdated(updated.textureFilter)
                                            session.setThreaded3D(updated.threaded3D)
                                            session.setFrameskip(updated.frameskipMode, updated.frameskipValue)
                                            session.setFastForwardCap(updated.fastForwardSpeedCap)
                                        }
                                    )

                                    PlayMenuPage.CHEATS -> InGameCheatsPage(
                                        profile = currentProfile,
                                        cheatsEnabledGlobally = settings.cheatsEnabledGlobally,
                                        firstFocus = focusHere,
                                        onUpdateCheats = { enabled, list ->
                                            val json = CheatEntry.serializeList(list)
                                            val compiled = CheatEntry.compileEnabledCodeText(list)
                                            mutateProfile {
                                                copy(
                                                    cheatsEnabled = enabled,
                                                    cheatsJson = json,
                                                    cheatText = compiled
                                                )
                                            }
                                            session.setCheats(compiled, enabled && settings.cheatsEnabledGlobally)
                                        },
                                        onImportCheatFile = onImportCheatFile
                                    )

                                    PlayMenuPage.AUDIO -> InGameAudioPage(
                                        profile = currentProfile,
                                        firstFocus = focusHere,
                                        onMutate = { transform ->
                                            val updated = currentProfile.transform()
                                            currentProfile = updated
                                            onUpdateGameProfile(updated)
                                            session.setSoundEnabled(updated.soundEnabled)
                                            session.setVolume(updated.volume)
                                            session.setAudioCoreSettings(updated.audioInterpolation, updated.audioBitDepth)
                                            FlipNativeBridge.nativeSetMicSource(
                                                when (updated.micSource) {
                                                    "off" -> 0
                                                    "device" -> 2
                                                    else -> 1
                                                }
                                            )
                                            FlipNativeBridge.nativeSetMicGain(updated.micGain)
                                        }
                                    )

                                    PlayMenuPage.CONTROLS -> InGameControlsPage(
                                        profile = currentProfile,
                                        settings = settings,
                                        gamepadConnected = gamepadConnected,
                                        capturingButton = capturingButton,
                                        firstFocus = focusHere,
                                        onMutate = { mutateProfile(it) },
                                        onUpdateGlobalSettings = onUpdateGlobalSettings,
                                        onBeginButtonCapture = onBeginButtonCapture,
                                        onCancelButtonCapture = onCancelButtonCapture
                                    )

                                    PlayMenuPage.GAME_SETTINGS, PlayMenuPage.GLOBAL_SETTINGS -> {}
                                }
                            }
                        }

                        // Boxed Gamepad Hints Footer + Share Logs action
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surfaceElevated)
                                .border(1.dp, c.border, RoundedCornerShape(16.dp))
                                .padding(horizontal = 10.dp, vertical = if (compactHeight) 5.dp else 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                FooterHintPill("D-PAD", "Navigate")
                                FooterHintPill("A", "Select")
                                FooterHintPill("B", if (page == PlayMenuPage.HOME) "Resume" else "Back")
                            }
                            var logFocused by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .flipFocusOutline(focused = logFocused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.surface)
                                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                    .onFocusChanged { logFocused = it.isFocused }
                                    .flipControllerClick(onClickLabel = "Share logs") { onShareLogs() }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(12.dp))
                                Text("Logs", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // 8. Inline Per-Game Settings Editor (launched right from the in-game popup!)
        if (menuOpen && showInlineGameSettings) {
            ProfileEditorScreen(
                game = game.copy(profile = currentProfile),
                shaderProfiles = shaderProfiles,
                hasOverride = hasCustomProfile,
                onSave = { updated ->
                    currentProfile = updated
                    onUpdateGameProfile(updated)
                    onMenuPageChange(PlayMenuPage.HOME.name)
                    toastNote = "Game settings updated"
                },
                onReset = {
                    onResetGameProfile()
                    onMenuPageChange(PlayMenuPage.HOME.name)
                    toastNote = "Reset to global defaults"
                },
                onBack = { onMenuPageChange(PlayMenuPage.HOME.name) }
            )
        }

        // 9. Inline Global Settings (launched right from the in-game popup!)
        if (menuOpen && showInlineGlobalSettings) {
            SettingsScreen(
                settings = settings,
                shaderProfiles = shaderProfiles,
                dualScreenDetected = dualScreenActive,
                onUpdateSettings = onUpdateGlobalSettings,
                onPickRomFolder = onPickRomFolder,
                onPickSavesFolder = onPickSavesFolder,
                onPickBiosFolder = onPickBiosFolder,
                onScrapeAllArtwork = onScrapeAllArtwork,
                onClearArtworkCache = onClearArtworkCache,
                onShareLogs = onShareLogs,
                onOpenSetupWizard = onOpenSetupWizard,
                onOpenButtonMapping = onOpenButtonMapping,
                onOpenUserProfile = onOpenUserProfile,
                onCheckForUpdates = onCheckForUpdates,
                inGameBackLabel = "Back to Game Menu",
                onCloseOverlay = { onMenuPageChange(PlayMenuPage.HOME.name) }
            )
        }

        // 10. Confirmation Dialog (Reset / Exit / Overwrite State / Load State)
        confirmAction?.let { action ->
            val (title, body, confirmLabel, isDanger) = when (action) {
                ConfirmPopupAction.RESET -> Quad(
                    "Reset ${game.cleanTitle}?",
                    "The console will reboot from the start. Unsaved in-game progress will be lost unless you saved a state.",
                    "Reset Console",
                    true
                )
                ConfirmPopupAction.EXIT -> Quad(
                    "Exit to Library?",
                    if (currentProfile.autoSaveOnExit) "Your battery save and Auto-Save state will be written automatically before returning to your library."
                    else "Your battery save will be flushed before returning to your library.",
                    "Exit Game",
                    true
                )
                ConfirmPopupAction.OVERWRITE_SLOT -> Quad(
                    "Overwrite ${slotDisplayName(confirmSlotTarget)}?",
                    "This slot already contains a saved state. Overwriting will replace it with your current gameplay moment.",
                    "Overwrite",
                    false
                )
                ConfirmPopupAction.LOAD_SLOT -> Quad(
                    "Load ${slotDisplayName(confirmSlotTarget)}?",
                    "Current gameplay progress since your last save will be replaced by the saved state.",
                    "Load State",
                    false
                )
            }
            AlertDialog(
                onDismissRequest = { confirmAction = null },
                containerColor = c.surface,
                shape = RoundedCornerShape(20.dp),
                title = { Text(title, color = c.text, fontWeight = FontWeight.Black, fontSize = 16.sp) },
                text = { Text(body, color = c.textMuted, fontSize = 12.5.sp, lineHeight = 17.sp) },
                confirmButton = {
                    Button(
                        onClick = {
                            val act = action
                            confirmAction = null
                            when (act) {
                                ConfirmPopupAction.RESET -> {
                                    if (onResetGame()) {
                                        toastNote = "Console reset"
                                        resumeGame()
                                    } else {
                                        toastNote = "Reset failed"
                                    }
                                }
                                ConfirmPopupAction.EXIT -> onExitGame()
                                ConfirmPopupAction.OVERWRITE_SLOT -> executeSave(confirmSlotTarget)
                                ConfirmPopupAction.LOAD_SLOT -> executeLoad(confirmSlotTarget)
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isDanger) c.danger else c.primary,
                            contentColor = if (isDanger) Color.White else c.onPrimary
                        )
                    ) { Text(confirmLabel, fontWeight = FontWeight.Black, fontSize = 12.sp) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmAction = null }) {
                        Text("Cancel", color = c.textMuted, fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

private fun slotDisplayName(slot: Int): String = when (slot) {
    LibraryRepository.SLOT_QUICKSAVE -> "Quick Save"
    LibraryRepository.SLOT_AUTOSAVE -> "Auto-Save"
    else -> "Slot $slot"
}

private fun formatSlotTime(epochMs: Long): String {
    if (epochMs <= 0L) return "Empty"
    return SimpleDateFormat("MMM d • HH:mm", Locale.getDefault()).format(Date(epochMs))
}

private fun formatDurationShort(totalSeconds: Long): String {
    val s = totalSeconds.coerceAtLeast(0L)
    val hrs = s / 3600
    val mins = (s % 3600) / 60
    val secs = s % 60
    return if (hrs > 0) "%d:%02d:%02d".format(hrs, mins, secs) else "%02d:%02d".format(mins, secs)
}

@Composable
private fun InGameMenuHeader(
    game: GameEntry,
    page: PlayMenuPage,
    telemetry: SessionTelemetry,
    sessionSeconds: Long,
    compact: Boolean,
    onBack: () -> Unit,
    onResume: () -> Unit
) {
    val c = FlipColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.surfaceElevated)
            .border(1.dp, c.border, RoundedCornerShape(18.dp))
            .padding(horizontal = if (compact) 9.dp else 12.dp, vertical = if (compact) 6.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (page != PlayMenuPage.HOME) {
            MenuIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                label = "Back to menu",
                size = if (compact) 34 else 38,
                onClick = onBack
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(page.title, color = c.text, fontSize = if (compact) 15.sp else 17.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${game.cleanTitle}  •  ${game.gameCode}", color = c.textMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Box(
                modifier = Modifier
                    .size(if (compact) 38.dp else 44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (game.icon != null) {
                    Image(
                        bitmap = game.icon.asImageBitmap(),
                        contentDescription = null,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.fillMaxSize().padding(5.dp)
                    )
                } else {
                    Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = c.primary, modifier = Modifier.size(22.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    game.cleanTitle,
                    color = c.text,
                    fontSize = if (compact) 15.sp else 17.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${game.gameCode}  •  ${game.system}  •  ${formatDurationShort(sessionSeconds)}",
                    color = c.textMuted,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Live FPS boxed readout
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(2.dp)).background(c.primary))
            Text("%.0f FPS".format(telemetry.fps), color = c.text, fontSize = 10.sp, fontWeight = FontWeight.Black)
        }

        MenuIconButton(
            icon = Icons.Default.Close,
            label = "Resume game",
            size = if (compact) 34 else 38,
            onClick = onResume
        )
    }
}

private data class GridTileSpec(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val badge: String? = null,
    val active: Boolean = false,
    val danger: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun InGameHomeGrid(
    profile: GameProfile,
    settings: AppSettings,
    shaderProfiles: List<ShaderProfile>,
    hasCustomProfile: Boolean,
    layoutMode: ScreenLayoutMode,
    screensSwapped: Boolean,
    lidClosed: Boolean,
    telemetry: SessionTelemetry,
    savedCount: Int,
    hasQuickSave: Boolean,
    isLandscape: Boolean,
    compact: Boolean,
    firstFocus: FocusRequester,
    onResume: () -> Unit,
    onSelectLayout: (ScreenLayoutMode) -> Unit,
    onQuickSave: () -> Unit,
    onQuickLoad: () -> Unit,
    onRewind: () -> Unit,
    onScreenshot: () -> Unit,
    onOpenSaveGallery: (SaveGalleryIntent) -> Unit,
    onOpenPage: (PlayMenuPage) -> Unit,
    onSwapScreens: () -> Unit,
    onToggleFastForward: () -> Unit,
    onToggleSlowMotion: () -> Unit,
    onToggleLid: () -> Unit,
    onToggleTouch: () -> Unit,
    onOpenGameSettings: () -> Unit,
    onOpenGlobalSettings: () -> Unit,
    onRequestReset: () -> Unit,
    onRequestExit: () -> Unit
) {
    val c = FlipColors.current
    val activeShaderName = remember(profile.shaderProfile, profile.shadersEnabled, shaderProfiles) {
        if (!profile.shadersEnabled) "Off"
        else shaderProfiles.firstOrNull { it.id == profile.shaderProfile }?.name ?: "Sharp"
    }
    val enabledCheatsCount = remember(profile.cheatsJson, profile.cheatText) {
        profile.parsedCheats().count { it.enabled }
    }
    val rewindSteps = telemetry.rewindDepth

    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp), modifier = Modifier.fillMaxWidth()) {
        // Primary Quick-Action Strip: Resume, Quick Save, Quick Load, Rewind, Screenshot
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            PrimaryStripAction(
                icon = Icons.Default.PlayArrow,
                label = "Resume",
                primary = true,
                compact = compact,
                focusRequester = firstFocus,
                modifier = Modifier.weight(1.35f),
                onClick = onResume
            )
            PrimaryStripAction(
                icon = Icons.Default.Save,
                label = "Quick Save",
                compact = compact,
                modifier = Modifier.weight(1f),
                onClick = onQuickSave
            )
            PrimaryStripAction(
                icon = Icons.Default.Restore,
                label = "Quick Load",
                enabled = hasQuickSave,
                compact = compact,
                modifier = Modifier.weight(1f),
                onClick = onQuickLoad
            )
            if (settings.rewindEnabled) {
                PrimaryStripAction(
                    icon = Icons.Default.FastRewind,
                    label = if (rewindSteps > 0) "Rewind ($rewindSteps)" else "Rewind",
                    enabled = rewindSteps > 0,
                    compact = compact,
                    modifier = Modifier.weight(1f),
                    onClick = onRewind
                )
            }
            MenuIconButton(
                icon = Icons.Default.PhotoCamera,
                label = "Take screenshot",
                size = if (compact) 38 else 44,
                highlighted = true,
                onClick = onScreenshot
            )
        }

        // Boxed SCREEN LAYOUT preset strip: all 7 presets as equal rounded cards with
        // miniature TOP / TOUCH previews. A press selects the layout instantly.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.surfaceElevated.copy(alpha = 0.55f))
                .border(1.dp, c.border, RoundedCornerShape(18.dp))
                .padding(if (compact) 8.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "SCREEN LAYOUT",
                    color = c.textDim,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                ScreenRoleLegend(swapped = screensSwapped, dense = true)
            }
            val perRow = if (isLandscape) 7 else 4
            ScreenLayoutMode.entries.chunked(perRow).forEach { rowModes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp)
                ) {
                    rowModes.forEach { mode ->
                        LayoutPresetCard(
                            mode = mode,
                            selected = layoutMode == mode,
                            swapped = screensSwapped,
                            dense = true,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectLayout(mode) }
                        )
                    }
                    repeat(perRow - rowModes.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        // Responsive 3-column (landscape) / 2-column (portrait) SeedlessDS-inspired Tile Grid
        val tiles = listOf(
            GridTileSpec(
                icon = Icons.Default.SaveAs,
                title = "Save State",
                subtitle = "$savedCount of 10 slots used",
                onClick = { onOpenSaveGallery(SaveGalleryIntent.SAVE) }
            ),
            GridTileSpec(
                icon = Icons.Default.History,
                title = "Load State",
                subtitle = if (savedCount > 0) "Pick from visual slots" else "No saved states yet",
                onClick = { onOpenSaveGallery(SaveGalleryIntent.LOAD) }
            ),
            GridTileSpec(
                icon = Icons.AutoMirrored.Filled.ViewQuilt,
                title = "Screen Layout",
                subtitle = layoutMode.shortLabel,
                onClick = { onOpenPage(PlayMenuPage.LAYOUT) }
            ),
            GridTileSpec(
                icon = Icons.Default.AutoAwesome,
                title = "Video & Shaders",
                subtitle = activeShaderName,
                onClick = { onOpenPage(PlayMenuPage.VIDEO) }
            ),
            GridTileSpec(
                icon = Icons.Default.BugReport,
                title = "Cheats",
                subtitle = if (profile.cheatsEnabled && enabledCheatsCount > 0) "$enabledCheatsCount active" else "Action Replay codes",
                badge = if (profile.cheatsEnabled && enabledCheatsCount > 0) "ON" else null,
                active = profile.cheatsEnabled && enabledCheatsCount > 0,
                onClick = { onOpenPage(PlayMenuPage.CHEATS) }
            ),
            GridTileSpec(
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                title = "Audio & Mic",
                subtitle = if (profile.soundEnabled) "${(profile.volume * 100).roundToInt()}% • Mic ${profile.micSource}" else "Muted",
                onClick = { onOpenPage(PlayMenuPage.AUDIO) }
            ),
            GridTileSpec(
                icon = Icons.Default.SwapVert,
                title = "Swap Screens",
                subtitle = if (screensSwapped) "Touch screen on top" else "Standard DS order",
                badge = if (screensSwapped) "SWAPPED" else null,
                active = screensSwapped,
                onClick = onSwapScreens
            ),
            GridTileSpec(
                icon = Icons.Default.FastForward,
                title = "Fast Forward",
                subtitle = if (profile.fastForwardSpeedCap > 1) "Speed cap ${profile.fastForwardSpeedCap}×" else "Uncapped speed",
                badge = if (telemetry.fastForward) "ON" else null,
                active = telemetry.fastForward,
                onClick = onToggleFastForward
            ),
            GridTileSpec(
                icon = Icons.Default.SlowMotionVideo,
                title = "Slow Motion",
                subtitle = "Half-speed precision",
                badge = if (telemetry.slowMotion) "0.5×" else null,
                active = telemetry.slowMotion,
                onClick = onToggleSlowMotion
            ),
            GridTileSpec(
                icon = Icons.Default.Bedtime,
                title = if (lidClosed) "Open DS Lid" else "Close DS Lid",
                subtitle = if (lidClosed) "Console in sleep mode" else "Trigger DS sleep puzzles",
                badge = if (lidClosed) "CLOSED" else null,
                active = lidClosed,
                onClick = onToggleLid
            ),
            GridTileSpec(
                icon = Icons.Default.TouchApp,
                title = "Touch Controls",
                subtitle = if (profile.showTouchControls) "Overlay visible" else "Overlay hidden",
                badge = if (profile.showTouchControls) "ON" else "OFF",
                active = profile.showTouchControls,
                onClick = onToggleTouch
            ),
            GridTileSpec(
                icon = Icons.Default.Gamepad,
                title = "Controls",
                subtitle = "Button remapping & pad",
                onClick = { onOpenPage(PlayMenuPage.CONTROLS) }
            ),
            GridTileSpec(
                icon = Icons.Default.Tune,
                title = "Game Settings",
                subtitle = "Per-game overrides",
                badge = if (hasCustomProfile) "CUSTOM" else "GLOBAL",
                active = hasCustomProfile,
                onClick = onOpenGameSettings
            ),
            GridTileSpec(
                icon = Icons.Default.Settings,
                title = "Global Settings",
                subtitle = "All emulator options",
                onClick = onOpenGlobalSettings
            ),
            GridTileSpec(
                icon = Icons.Default.RestartAlt,
                title = "Reset Game",
                subtitle = "Reboot console",
                onClick = onRequestReset
            ),
            GridTileSpec(
                icon = Icons.AutoMirrored.Filled.ExitToApp,
                title = "Exit to Library",
                subtitle = if (profile.autoSaveOnExit) "Auto-saves before exit" else "Return to cartridges",
                danger = true,
                onClick = onRequestExit
            )
        )

        val cols = if (isLandscape) 3 else 2
        val rows = tiles.chunked(cols)
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
            rows.forEach { rowTiles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
                ) {
                    rowTiles.forEach { tile ->
                        InGameGridTile(
                            spec = tile,
                            compact = compact,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(cols - rowTiles.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun InGameGridTile(
    spec: GridTileSpec,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val accent = if (spec.danger) c.danger else c.primary
    val bg by animateColorAsState(
        targetValue = when {
            focused -> accent.copy(alpha = 0.16f)
            spec.active -> accent.copy(alpha = 0.10f)
            spec.danger -> c.danger.copy(alpha = 0.06f)
            else -> c.surfaceElevated
        },
        animationSpec = tween(120),
        label = "tileBg"
    )
    val borderColor = when {
        focused -> accent
        spec.active -> accent.copy(alpha = 0.48f)
        spec.danger -> c.danger.copy(alpha = 0.35f)
        else -> c.border
    }

    Row(
        modifier = modifier
            .heightIn(min = if (compact) 54.dp else 64.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 16.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = spec.title) { spec.onClick() }
            .padding(horizontal = 11.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 30.dp else 34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused || spec.active || spec.danger) accent.copy(alpha = 0.18f) else c.surface)
                .border(1.dp, if (focused || spec.active) accent.copy(alpha = 0.4f) else c.border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = if (focused || spec.active || spec.danger) accent else c.textMuted,
                modifier = Modifier.size(if (compact) 16.dp else 18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = spec.title,
                    color = if (spec.danger) c.danger else c.text,
                    fontSize = if (compact) 11.5.sp else 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (spec.badge != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(accent.copy(alpha = 0.20f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            spec.badge,
                            color = accent,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.4.sp
                        )
                    }
                }
            }
            Text(
                text = spec.subtitle,
                color = c.textMuted,
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InGameSaveStatesPage(
    allSlots: List<Int>,
    intent: SaveGalleryIntent,
    slotSaved: Map<Int, Boolean>,
    slotThumbs: Map<Int, ImageBitmap?>,
    slotTimes: Map<Int, Long>,
    selectedSlot: Int,
    autoSaveOnExit: Boolean,
    firstFocus: FocusRequester,
    onChangeIntent: (SaveGalleryIntent) -> Unit,
    onSelectSlot: (Int) -> Unit,
    onSaveSlot: (Int) -> Unit,
    onLoadSlot: (Int) -> Unit,
    onDeleteSlot: (Int) -> Unit,
    onToggleAutoSave: (Boolean) -> Unit,
    onExportStates: () -> Unit,
    onImportStates: () -> Unit
) {
    val c = FlipColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        // Intent toggle bar (Save vs Load mode)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MenuSegmentPill(
                label = "Save to Slot",
                selected = intent == SaveGalleryIntent.SAVE,
                focusRequester = firstFocus,
                modifier = Modifier.weight(1f)
            ) { onChangeIntent(SaveGalleryIntent.SAVE) }
            MenuSegmentPill(
                label = "Load from Slot",
                selected = intent == SaveGalleryIntent.LOAD,
                modifier = Modifier.weight(1f)
            ) { onChangeIntent(SaveGalleryIntent.LOAD) }
        }

        // 2-column visual slot gallery with 4:3 thumbnails
        val rows = allSlots.chunked(2)
        rows.forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { slot ->
                    val saved = slotSaved[slot] == true
                    val thumb = slotThumbs[slot]
                    val selected = selectedSlot == slot
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .flipFocusOutline(focused = focused, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) c.primary.copy(alpha = 0.10f) else c.surfaceElevated)
                            .border(1.dp, if (selected || focused) c.primary else c.border, RoundedCornerShape(14.dp))
                            .onFocusChanged {
                                focused = it.isFocused
                                if (it.isFocused) onSelectSlot(slot)
                            }
                            .bringFocusedIntoView(focused)
                            .flipControllerClick(onClickLabel = slotDisplayName(slot)) {
                                onSelectSlot(slot)
                                if (intent == SaveGalleryIntent.SAVE) onSaveSlot(slot) else onLoadSlot(slot)
                            }
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.33f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(c.bg)
                                .border(1.dp, c.border, RoundedCornerShape(9.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(
                                        if (saved) Icons.Default.Save else Icons.Default.BookmarkBorder,
                                        contentDescription = null,
                                        tint = if (saved) c.primary else c.textDim,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        if (saved) "SAVED STATE" else "EMPTY",
                                        color = if (saved) c.textMuted else c.textDim,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.7.sp
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(5.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xCC06080E))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    slotDisplayName(slot).uppercase(),
                                    color = Color.White,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                formatSlotTime(slotTimes[slot] ?: 0L),
                                color = if (saved) c.textMuted else c.textDim,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (saved) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(c.danger.copy(alpha = 0.14f))
                                        .clickable { onDeleteSlot(slot) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete slot", tint = c.danger, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Action row for selected slot + backup
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MenuSolidAction(
                icon = Icons.Default.Save,
                label = "Save ${slotDisplayName(selectedSlot)}",
                primary = true,
                modifier = Modifier.weight(1f)
            ) { onSaveSlot(selectedSlot) }
            MenuSolidAction(
                icon = Icons.Default.Restore,
                label = "Load ${slotDisplayName(selectedSlot)}",
                enabled = slotSaved[selectedSlot] == true,
                modifier = Modifier.weight(1f)
            ) { onLoadSlot(selectedSlot) }
        }

        MenuToggleRow(
            title = "Auto-Save State on Exit",
            subtitle = "Saves to Auto-Save slot automatically when returning to Library",
            checked = autoSaveOnExit,
            onCheckedChange = onToggleAutoSave
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MenuSolidAction(Icons.Default.UploadFile, "Export States ZIP", modifier = Modifier.weight(1f)) { onExportStates() }
            MenuSolidAction(Icons.Default.Download, "Import States ZIP", modifier = Modifier.weight(1f)) { onImportStates() }
        }
    }
}

@Composable
private fun InGameLayoutPage(
    profile: GameProfile,
    layoutMode: ScreenLayoutMode,
    screensSwapped: Boolean,
    dualScreenActive: Boolean,
    externalMode: ExternalDisplayMode,
    firstFocus: FocusRequester,
    onSelectLayout: (ScreenLayoutMode) -> Unit,
    onSwapScreens: () -> Unit,
    onMutate: (GameProfile.() -> GameProfile) -> Unit
) {
    val c = FlipColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (dualScreenActive) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.primary.copy(alpha = 0.12f))
                    .border(1.dp, c.primary.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Icon(Icons.Default.ConnectedTv, contentDescription = null, tint = c.primary, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f)) {
                    Text("Dual-Display Active (${externalMode.label})", color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Configure external display behavior under Global Settings → Screens & Layout.", color = c.textMuted, fontSize = 10.sp)
                }
            }
        }

        val layouts = ScreenLayoutMode.entries

        // Current layout summary card: name, panel order and TOP / TOUCH legend (with the
        // TOUCH ON TOP badge whenever the screens are swapped).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(c.primary.copy(alpha = 0.10f))
                .border(1.dp, c.primary.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "CURRENT LAYOUT",
                    color = c.primary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                )
                ScreenRoleLegend(swapped = screensSwapped)
            }
            Text(
                layoutMode.label,
                color = c.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                layoutSummaryText(layoutMode, screensSwapped),
                color = c.textMuted,
                fontSize = 10.5.sp
            )
        }

        MenuSectionTitle("CHOOSE A LAYOUT  •  ${layouts.size} PRESETS")

        // 2-column rounded preview cards with miniature screen maps and explicit TOP / TOUCH labels.
        layouts.chunked(2).forEachIndexed { rIdx, pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEachIndexed { cIdx, mode ->
                    LayoutPresetCard(
                        mode = mode,
                        selected = layoutMode == mode,
                        swapped = screensSwapped,
                        dense = false,
                        focusRequester = if (rIdx == 0 && cIdx == 0) firstFocus else null,
                        modifier = Modifier.weight(1f)
                    ) { onSelectLayout(mode) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        MenuToggleRow(
            title = "Swap Top & Bottom Screens",
            subtitle = if (screensSwapped) "Touch screen shown in primary position" else "Standard DS screen order",
            checked = screensSwapped,
            onCheckedChange = { onSwapScreens() }
        )
        MenuToggleRow(
            title = "Keep 4:3 Aspect Ratio",
            subtitle = "Maintain original Nintendo DS screen proportions",
            checked = profile.keepAspectRatio,
            onCheckedChange = { v -> onMutate { copy(keepAspectRatio = v) } }
        )
        MenuToggleRow(
            title = "Integer Scaling",
            subtitle = "Crisp exact-multiple pixel scaling",
            checked = profile.integerScaling,
            onCheckedChange = { v -> onMutate { copy(integerScaling = v) } }
        )
        MenuSliderRow(
            title = "Screen Gap",
            valueLabel = "${profile.screenGapDp} dp",
            value = profile.screenGapDp.toFloat(),
            range = 0f..32f,
            steps = 15
        ) { v -> onMutate { copy(screenGapDp = v.roundToInt()) } }
        MenuSliderRow(
            title = "Hybrid Primary Ratio",
            valueLabel = "${(profile.hybridRatio * 100).roundToInt()}%",
            value = profile.hybridRatio,
            range = 0.55f..0.82f
        ) { v -> onMutate { copy(hybridRatio = v) } }
    }
}

@Composable
private fun InGameVideoPage(
    profile: GameProfile,
    shaderProfiles: List<ShaderProfile>,
    firstFocus: FocusRequester,
    onMutate: (GameProfile.() -> GameProfile) -> Unit
) {
    val c = FlipColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        MenuToggleRow(
            title = "Enable GLSL Shaders",
            subtitle = "Real-time GPU post-processing filters",
            checked = profile.shadersEnabled,
            focusRequester = firstFocus,
            onCheckedChange = { v -> onMutate { copy(shadersEnabled = v) } }
        )

        MenuSectionTitle("TEXTURE FILTERING")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            TextureFilterMode.entries.forEach { mode ->
                MenuSegmentPill(
                    label = mode.label,
                    selected = profile.textureFilter == mode,
                    modifier = Modifier.weight(1f)
                ) { onMutate { copy(textureFilter = mode) } }
            }
        }

        if (profile.shadersEnabled) {
            MenuSectionTitle("SHADER PRESETS (${shaderProfiles.size})")
            shaderProfiles.chunked(2).forEach { pair ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    pair.forEach { sp ->
                        val selected = profile.shaderProfile == sp.id
                        var focused by remember { mutableStateOf(false) }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) c.primary.copy(alpha = 0.14f) else c.surfaceElevated)
                                .border(1.dp, if (selected || focused) c.primary else c.border, RoundedCornerShape(12.dp))
                                .onFocusChanged { focused = it.isFocused }
                                .bringFocusedIntoView(focused)
                                .flipControllerClick(onClickLabel = sp.name) {
                                    onMutate { copy(shaderProfile = sp.id) }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(sp.name, color = if (selected) c.primary else c.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(sp.batteryImpact, color = c.textDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black)
                            }
                            Text(sp.description, color = c.textMuted, fontSize = 9.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 12.sp)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        MenuSectionTitle("PERFORMANCE & OVERLAYS")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            FrameskipMode.entries.forEach { mode ->
                MenuSegmentPill(
                    label = when (mode) {
                        FrameskipMode.OFF -> "No Skip"
                        FrameskipMode.AUTO -> "Auto Skip"
                        FrameskipMode.MANUAL -> "Manual Skip"
                    },
                    selected = profile.frameskipMode == mode,
                    modifier = Modifier.weight(1f)
                ) { onMutate { copy(frameskipMode = mode) } }
            }
        }
        if (profile.frameskipMode != FrameskipMode.OFF) {
            MenuSliderRow(
                title = "Max Skipped Frames",
                valueLabel = "${profile.frameskipValue}",
                value = profile.frameskipValue.toFloat(),
                range = 1f..6f,
                steps = 4
            ) { v -> onMutate { copy(frameskipValue = v.roundToInt()) } }
        }

        MenuSectionTitle("FAST FORWARD CAP")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(2 to "2×", 3 to "3×", 4 to "4×", 6 to "6×", 0 to "MAX").forEach { (cap, label) ->
                MenuSegmentPill(
                    label = label,
                    selected = profile.fastForwardSpeedCap == cap,
                    modifier = Modifier.weight(1f)
                ) { onMutate { copy(fastForwardSpeedCap = cap) } }
            }
        }

        MenuToggleRow("Threaded 3D Rendering", "Render 3D scenes on a dedicated CPU core", profile.threaded3D) { v ->
            onMutate { copy(threaded3D = v) }
        }
        MenuToggleRow("Performance HUD (FPS)", "Show live FPS and frame time overlay", profile.showPerfHud) { v ->
            onMutate { copy(showPerfHud = v) }
        }
        MenuToggleRow("Hide All On-Screen UI", "Pure distraction-free DS screens", profile.hideAllUi) { v ->
            onMutate { copy(hideAllUi = v) }
        }
    }
}

@Composable
private fun InGameCheatsPage(
    profile: GameProfile,
    cheatsEnabledGlobally: Boolean,
    firstFocus: FocusRequester,
    onUpdateCheats: (Boolean, List<CheatEntry>) -> Unit,
    onImportCheatFile: () -> Unit
) {
    val c = FlipColors.current
    var entries by remember(profile.cheatsJson, profile.cheatText) { mutableStateOf(profile.parsedCheats()) }
    var cheatsOn by remember(profile.cheatsEnabled) { mutableStateOf(profile.cheatsEnabled) }
    var addingCheat by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf("") }
    var draftCode by remember { mutableStateOf("") }
    var editingField by remember { mutableStateOf("name") } // "name" | "code"

    fun commit(nextOn: Boolean, nextList: List<CheatEntry>) {
        cheatsOn = nextOn
        entries = nextList
        onUpdateCheats(nextOn, nextList)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        if (!cheatsEnabledGlobally) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.danger.copy(alpha = 0.12f))
                    .border(1.dp, c.danger.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = c.danger, modifier = Modifier.size(16.dp))
                Text(
                    "Cheats are turned off globally in Settings → Emulation Core.",
                    color = c.text,
                    fontSize = 11.sp
                )
            }
        }

        MenuToggleRow(
            title = "Enable Cheats for This Game",
            subtitle = "${entries.count { it.enabled }} of ${entries.size} Action Replay code(s) active",
            checked = cheatsOn,
            focusRequester = firstFocus,
            onCheckedChange = { commit(it, entries) }
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MenuSolidAction(Icons.Default.Add, "Add Cheat Code", primary = true, modifier = Modifier.weight(1f)) {
                draftName = ""
                draftCode = ""
                editingField = "name"
                addingCheat = true
            }
            MenuSolidAction(Icons.Default.UploadFile, "Import .txt / .cht", modifier = Modifier.weight(1f)) {
                onImportCheatFile()
            }
        }

        if (addingCheat) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.surfaceElevated)
                    .border(1.dp, c.primary.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("NEW ACTION REPLAY CHEAT", color = c.primary, fontSize = 9.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.9.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                    MenuSegmentPill("Name: ${draftName.ifBlank { "Tap to type" }}", editingField == "name", Modifier.weight(1f)) {
                        editingField = "name"
                    }
                    MenuSegmentPill("Code (${draftCode.lines().count { it.isNotBlank() }} lines)", editingField == "code", Modifier.weight(1f)) {
                        editingField = "code"
                    }
                }
                if (editingField == "code") {
                    Text(
                        draftCode.ifBlank { "Enter 8-digit hex pairs (e.g. 94000130 FFFB0000)" },
                        color = if (draftCode.isBlank()) c.textDim else c.text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(9.dp))
                            .background(c.bg)
                            .border(1.dp, c.border, RoundedCornerShape(9.dp))
                            .padding(8.dp)
                    )
                }
                FlipKeyboard(
                    onKey = { ch ->
                        if (editingField == "name") {
                            if (draftName.length < 36) draftName += ch
                        } else {
                            draftCode += ch.uppercase()
                        }
                    },
                    onBackspace = {
                        if (editingField == "name") draftName = draftName.dropLast(1)
                        else draftCode = draftCode.dropLast(1)
                    },
                    onDone = {
                        if (editingField == "name") {
                            editingField = "code"
                        } else if (draftCode.isNotBlank()) {
                            val newItem = CheatEntry(
                                id = "ar_${System.currentTimeMillis()}",
                                name = draftName.ifBlank { "Custom Cheat #${entries.size + 1}" },
                                code = draftCode.trim(),
                                enabled = true
                            )
                            commit(true, entries + newItem)
                            addingCheat = false
                        }
                    },
                    doneLabel = if (editingField == "name") "NEXT" else "SAVE"
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (editingField == "code") {
                        MenuSolidAction(Icons.AutoMirrored.Filled.KeyboardReturn, "New Line", modifier = Modifier.weight(1f)) {
                            draftCode += "\n"
                        }
                    }
                    MenuSolidAction(Icons.Default.Close, "Cancel", modifier = Modifier.weight(1f)) {
                        addingCheat = false
                    }
                }
            }
        }

        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.surfaceElevated)
                    .border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No Action Replay cheats added yet. Import a .txt / .cht cheat file or add a code manually.",
                    color = c.textMuted,
                    fontSize = 11.5.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            entries.forEach { entry ->
                var focused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (entry.enabled) c.primary.copy(alpha = 0.10f) else c.surfaceElevated)
                        .border(1.dp, if (entry.enabled) c.primary.copy(alpha = 0.45f) else c.border, RoundedCornerShape(12.dp))
                        .onFocusChanged { focused = it.isFocused }
                        .bringFocusedIntoView(focused)
                        .flipControllerClick(onClickLabel = "Toggle ${entry.name}") {
                            val updated = entries.map { if (it.id == entry.id) it.copy(enabled = !it.enabled) else it }
                            commit(cheatsOn, updated)
                        }
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(entry.name, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            entry.code.lines().firstOrNull().orEmpty() +
                                if (entry.code.lines().size > 1) "  (+${entry.code.lines().size - 1} lines)" else "",
                            color = c.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (entry.enabled) c.primary else c.surface)
                            .border(1.dp, if (entry.enabled) c.primary else c.border, RoundedCornerShape(7.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            if (entry.enabled) "ON" else "OFF",
                            color = if (entry.enabled) c.onPrimary else c.textMuted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.danger.copy(alpha = 0.12f))
                            .clickable {
                                val updated = entries.filterNot { it.id == entry.id }
                                commit(cheatsOn, updated)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove cheat", tint = c.danger, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun InGameAudioPage(
    profile: GameProfile,
    firstFocus: FocusRequester,
    onMutate: (GameProfile.() -> GameProfile) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        MenuToggleRow(
            title = "Game Audio",
            subtitle = if (profile.soundEnabled) "Stereo 48 kHz audio enabled" else "Audio muted",
            checked = profile.soundEnabled,
            focusRequester = firstFocus,
            onCheckedChange = { v -> onMutate { copy(soundEnabled = v) } }
        )
        MenuSliderRow(
            title = "Volume",
            valueLabel = "${(profile.volume * 100).roundToInt()}%",
            value = profile.volume,
            range = 0f..1f
        ) { v -> onMutate { copy(volume = v) } }

        MenuSectionTitle("AUDIO INTERPOLATION")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            MENU_AUDIO_INTERP.forEachIndexed { idx, label ->
                MenuSegmentPill(
                    label = if (idx == 4) "SNES" else label,
                    selected = profile.audioInterpolation == idx,
                    modifier = Modifier.weight(1f)
                ) { onMutate { copy(audioInterpolation = idx) } }
            }
        }

        MenuSectionTitle("BIT DEPTH")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            AudioBitDepthMode.entries.forEach { mode ->
                MenuSegmentPill(
                    label = when (mode) {
                        AudioBitDepthMode.AUTO -> "Auto"
                        AudioBitDepthMode.BIT_10 -> "10-bit DS"
                        AudioBitDepthMode.BIT_16 -> "16-bit HD"
                    },
                    selected = profile.audioBitDepth == mode,
                    modifier = Modifier.weight(1f)
                ) { onMutate { copy(audioBitDepth = mode) } }
            }
        }

        MenuSectionTitle("MICROPHONE INPUT")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("blow" to "Blow Button", "device" to "Device Mic", "off" to "Off").forEach { (id, label) ->
                MenuSegmentPill(
                    label = label,
                    selected = profile.micSource == id,
                    modifier = Modifier.weight(1f)
                ) { onMutate { copy(micSource = id) } }
            }
        }
        MenuSliderRow(
            title = "Microphone Gain",
            valueLabel = "${(profile.micGain * 100).roundToInt()}%",
            value = profile.micGain,
            range = 0.25f..3.0f
        ) { v -> onMutate { copy(micGain = v) } }
    }
}

@Composable
private fun InGameControlsPage(
    profile: GameProfile,
    settings: AppSettings,
    gamepadConnected: Boolean,
    capturingButton: DsButton?,
    firstFocus: FocusRequester,
    onMutate: (GameProfile.() -> GameProfile) -> Unit,
    onUpdateGlobalSettings: (AppSettings) -> Unit,
    onBeginButtonCapture: (DsButton) -> Unit,
    onCancelButtonCapture: () -> Unit
) {
    val c = FlipColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        MenuToggleRow(
            title = "Show On-Screen Touch Pad",
            subtitle = if (gamepadConnected && settings.autoHideTouchOnGamepad) "Auto-hidden while gamepad is connected" else "Display virtual DS buttons",
            checked = profile.showTouchControls,
            focusRequester = firstFocus,
            onCheckedChange = { v -> onMutate { copy(showTouchControls = v) } }
        )
        MenuSliderRow(
            title = "Touch Controls Opacity",
            valueLabel = "${(settings.touchOpacity * 100).roundToInt()}%",
            value = settings.touchOpacity,
            range = 0.1f..1f
        ) { v -> onUpdateGlobalSettings(settings.copy(touchOpacity = v)) }
        MenuSliderRow(
            title = "Touch Controls Size",
            valueLabel = "${(settings.touchControlScale * 100).roundToInt()}%",
            value = settings.touchControlScale,
            range = 0.75f..1.4f
        ) { v -> onUpdateGlobalSettings(settings.copy(touchControlScale = v)) }
        MenuToggleRow(
            title = "Haptic Vibration & Rumble",
            subtitle = "Button haptics and Slot-2 Rumble Pak vibration",
            checked = profile.vibrationEnabled,
            onCheckedChange = { v -> onMutate { copy(vibrationEnabled = v) } }
        )

        MenuSectionTitle("RIGHT ANALOG STICK")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            RightStickMode.entries.forEach { mode ->
                MenuSegmentPill(
                    label = mode.label,
                    selected = settings.rightStickMode == mode,
                    modifier = Modifier.weight(1f)
                ) { onUpdateGlobalSettings(settings.copy(rightStickMode = mode)) }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MenuSectionTitle("PER-GAME DS BUTTON REMAPPING")
            if (profile.buttonOverrides.isNotBlank()) {
                TextButton(onClick = { onMutate { copy(buttonOverrides = "") } }) {
                    Text("Reset Buttons", color = c.primary, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (capturingButton != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.primary.copy(alpha = 0.16f))
                    .border(1.dp, c.primary, RoundedCornerShape(12.dp))
                    .padding(11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Press any controller button for DS ${capturingButton.label}…",
                    color = c.text,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onCancelButtonCapture) {
                    Text("Cancel", color = c.primary, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
            }
        }

        DsButton.entries.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                pair.forEach { btn ->
                    val keyCode = GamepadMapper.keyForButton(btn, profile.buttonOverrides, settings.globalButtonOverrides)
                    val active = capturingButton == btn
                    var focused by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (active) c.primary.copy(alpha = 0.18f) else c.surfaceElevated)
                            .border(1.dp, if (active || focused) c.primary else c.border, RoundedCornerShape(11.dp))
                            .onFocusChanged { focused = it.isFocused }
                            .bringFocusedIntoView(focused)
                            .flipControllerClick(onClickLabel = "Remap ${btn.label}") { onBeginButtonCapture(btn) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(btn.label, color = c.text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (active) "PRESS…" else keyCodeDisplayName(keyCode),
                            color = if (active) c.primary else c.textMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PrimaryStripAction(
    icon: ImageVector,
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        !enabled -> c.surfaceElevated.copy(alpha = 0.45f)
        primary -> c.primary
        focused -> c.primary.copy(alpha = 0.16f)
        else -> c.surfaceElevated
    }
    val fg = when {
        !enabled -> c.textDim
        primary -> c.onPrimary
        focused -> c.primary
        else -> c.text
    }
    Row(
        modifier = modifier
            .height(if (compact) 40.dp else 46.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 16.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, if (primary) c.primary else if (focused) c.primary else c.border, RoundedCornerShape(16.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, color = fg, fontSize = if (compact) 10.5.sp else 11.5.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MenuIconButton(
    icon: ImageVector,
    label: String,
    size: Int = 40,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(14.dp))
            .background(if (highlighted && !focused) c.surface else if (focused) c.primary.copy(alpha = 0.18f) else c.surface)
            .border(1.dp, if (focused) c.primary else c.border, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (focused || highlighted) c.primary else c.text, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun MenuSolidAction(
    icon: ImageVector,
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .height(42.dp)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(14.dp))
            .background(if (!enabled) c.surfaceElevated.copy(alpha = 0.45f) else if (primary) c.primary else c.surfaceElevated)
            .border(1.dp, if (primary && enabled) c.primary else if (focused) c.primary else c.border, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (!enabled) c.textDim else if (primary) c.onPrimary else c.text,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = if (!enabled) c.textDim else if (primary) c.onPrimary else c.text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MenuSegmentPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .heightIn(min = 38.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.primary else c.surfaceElevated)
            .border(1.dp, if (selected || focused) c.primary else c.border, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 9.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) c.onPrimary else c.text,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MenuToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    focusRequester: FocusRequester? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipFocusOutline(focused = focused, cornerRadius = 18.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(18.dp))
            .background(c.surfaceElevated)
            .border(1.dp, if (focused) c.primary else c.border, RoundedCornerShape(18.dp))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = title) { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = c.textMuted, fontSize = 10.sp, lineHeight = 13.sp)
        }
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (checked) c.primary else c.surfaceVariant)
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (checked) c.onPrimary else c.textMuted)
            )
        }
    }
}

@Composable
private fun MenuSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    val c = FlipColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.surfaceElevated)
            .border(1.dp, c.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(valueLabel, color = c.primary, fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = c.primary,
                activeTrackColor = c.primary,
                inactiveTrackColor = c.surfaceVariant
            )
        )
    }
}

@Composable
private fun MenuSectionTitle(label: String) {
    val c = FlipColors.current
    Text(
        text = label,
        color = c.textDim,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 2.dp)
    )
}

@Composable
private fun FooterHintPill(key: String, action: String) {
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
        Text(action, color = c.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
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

// ---------------------------------------------------------------------------
// Screen-layout preview system: miniature boxed screen maps that always spell out
// which panel is the DS TOP screen and which is the TOUCH screen.
// ---------------------------------------------------------------------------

private enum class PreviewRole(val label: String) { TOP("TOP"), TOUCH("TOUCH") }

private data class PreviewPanel(
    val role: PreviewRole,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float
)

/** Panel geometry mirrors DsScreenRenderer: the primary panel is the TOP screen unless swapped. */
private fun layoutPreviewPanels(mode: ScreenLayoutMode, swapped: Boolean): List<PreviewPanel> {
    val primary = if (swapped) PreviewRole.TOUCH else PreviewRole.TOP
    val secondary = if (swapped) PreviewRole.TOP else PreviewRole.TOUCH
    return when (mode) {
        ScreenLayoutMode.STACKED -> listOf(
            PreviewPanel(primary, 0.33f, 0.05f, 0.34f, 0.42f),
            PreviewPanel(secondary, 0.33f, 0.53f, 0.34f, 0.42f)
        )
        ScreenLayoutMode.SIDE_BY_SIDE -> listOf(
            PreviewPanel(primary, 0.05f, 0.24f, 0.42f, 0.52f),
            PreviewPanel(secondary, 0.53f, 0.24f, 0.42f, 0.52f)
        )
        ScreenLayoutMode.HYBRID_TOP -> listOf(
            PreviewPanel(primary, 0.05f, 0.15f, 0.56f, 0.70f),
            PreviewPanel(secondary, 0.66f, 0.31f, 0.30f, 0.37f)
        )
        ScreenLayoutMode.HYBRID_BOTTOM -> listOf(
            PreviewPanel(primary, 0.04f, 0.31f, 0.30f, 0.37f),
            PreviewPanel(secondary, 0.39f, 0.15f, 0.56f, 0.70f)
        )
        ScreenLayoutMode.SINGLE_TOP, ScreenLayoutMode.SINGLE_BOTTOM -> listOf(
            PreviewPanel(
                if (mode == ScreenLayoutMode.SINGLE_TOP) primary else secondary,
                0.21f, 0.14f, 0.58f, 0.72f
            )
        )
        ScreenLayoutMode.BOOK_VERTICAL -> listOf(
            PreviewPanel(primary, 0.17f, 0.18f, 0.28f, 0.64f),
            PreviewPanel(secondary, 0.55f, 0.18f, 0.28f, 0.64f)
        )
    }
}

private fun layoutSummaryText(mode: ScreenLayoutMode, swapped: Boolean): String = when (mode) {
    ScreenLayoutMode.STACKED -> if (swapped) "TOUCH on top, TOP below" else "TOP on top, TOUCH below"
    ScreenLayoutMode.SIDE_BY_SIDE -> if (swapped) "TOUCH left, TOP right" else "TOP left, TOUCH right"
    ScreenLayoutMode.HYBRID_TOP -> if (swapped) "Large TOUCH, small TOP" else "Large TOP, small TOUCH"
    ScreenLayoutMode.HYBRID_BOTTOM -> if (swapped) "Large TOP, small TOUCH" else "Large TOUCH, small TOP"
    ScreenLayoutMode.SINGLE_TOP -> if (swapped) "TOUCH screen only" else "TOP screen only"
    ScreenLayoutMode.SINGLE_BOTTOM -> if (swapped) "TOP screen only" else "TOUCH screen only"
    ScreenLayoutMode.BOOK_VERTICAL -> if (swapped) "Rotated book, TOUCH left" else "Rotated book, TOP left"
}

/**
 * Miniature screen map. TOP panels are solid accent boxes, TOUCH panels are outlined boxes,
 * and every panel carries an explicit TOP / TOUCH label — so the screen identity is obvious
 * in every preset, in both normal and swapped states, and in single-screen modes.
 */
@Composable
private fun ScreenMapDiagram(
    mode: ScreenLayoutMode,
    swapped: Boolean,
    dense: Boolean,
    modifier: Modifier = Modifier
) {
    val c = FlipColors.current
    val panels = remember(mode, swapped) { layoutPreviewPanels(mode, swapped) }
    BoxWithConstraints(modifier = modifier) {
        val boxW = maxWidth
        val boxH = maxHeight
        panels.forEach { panel ->
            val isTop = panel.role == PreviewRole.TOP
            val shape = RoundedCornerShape(if (dense) 4.dp else 7.dp)
            Box(
                modifier = Modifier
                    .offset(x = boxW * panel.x, y = boxH * panel.y)
                    .size(width = boxW * panel.w, height = boxH * panel.h)
                    .clip(shape)
                    .background(if (isTop) c.primary else c.surface)
                    .border(if (dense) 1.dp else 1.5.dp, if (isTop) c.primary else c.borderStrong, shape),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (dense) 0.dp else 2.dp)
                ) {
                    if (!dense) {
                        Icon(
                            imageVector = if (isTop) Icons.Default.Tv else Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = if (isTop) c.onPrimary else c.text,
                            modifier = Modifier.size(9.dp)
                        )
                    }
                    Text(
                        text = panel.role.label,
                        color = if (isTop) c.onPrimary else c.text,
                        fontSize = if (dense) 6.sp else 8.5.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = if (dense) 0.sp else 0.3.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
    }
}

/** Legend: solid swatch = TOP screen, outlined swatch = TOUCH screen, plus a TOUCH ON TOP badge. */
@Composable
private fun ScreenRoleLegend(
    swapped: Boolean,
    dense: Boolean = false
) {
    val c = FlipColors.current
    val labelSize = if (dense) 7.5.sp else 9.sp
    val swatch = if (dense) 8.dp else 10.dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (dense) 6.dp else 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.size(swatch).clip(RoundedCornerShape(2.5.dp)).background(c.primary))
            Text("TOP", color = c.textMuted, fontSize = labelSize, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(
                Modifier
                    .size(swatch)
                    .clip(RoundedCornerShape(2.5.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(2.5.dp))
            )
            Text("TOUCH", color = c.textMuted, fontSize = labelSize, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
        }
        if (swapped) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(c.primary.copy(alpha = 0.16f))
                    .border(1.dp, c.primary.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    "TOUCH ON TOP",
                    color = c.primary,
                    fontSize = if (dense) 7.sp else 8.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Boxed layout preset card. Dense variant is the compact HOME strip tile (diagram + short
 * label); the regular variant is the 2-column LAYOUT page card (diagram + title + panel-order
 * summary + ACTIVE badge). Selection is pure state: pressing A / clicking saves defaultLayout.
 */
@Composable
private fun LayoutPresetCard(
    mode: ScreenLayoutMode,
    selected: Boolean,
    swapped: Boolean,
    dense: Boolean,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shortScreen = LocalConfiguration.current.screenHeightDp < 460
    val diagramAspect = when {
        dense -> 1.62f
        shortScreen -> 2.25f
        else -> 1.85f
    }
    val radius = if (dense) 16.dp else 18.dp
    val innerShape = RoundedCornerShape(if (dense) 9.dp else 12.dp)
    val bg by animateColorAsState(
        targetValue = when {
            focused -> c.primary.copy(alpha = 0.20f)
            selected -> c.primary.copy(alpha = 0.14f)
            else -> c.surfaceElevated
        },
        animationSpec = tween(120),
        label = "layoutCardBg"
    )
    val borderColor = when {
        focused -> c.primary
        selected -> c.primary.copy(alpha = 0.85f)
        else -> c.border
    }
    Column(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .flipFocusOutline(focused = focused, cornerRadius = radius, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .border(if (selected || focused) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(radius))
            .onFocusChanged { focused = it.isFocused }
            .bringFocusedIntoView(focused)
            .flipControllerClick(onClickLabel = mode.label) { onClick() }
            .padding(if (dense) 6.dp else 9.dp),
        verticalArrangement = Arrangement.spacedBy(if (dense) 4.dp else 6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(diagramAspect)
                .clip(innerShape)
                .background(c.bg)
                .border(1.dp, if (selected) c.primary.copy(alpha = 0.35f) else c.border, innerShape)
                .padding(if (dense) 3.dp else 5.dp)
        ) {
            ScreenMapDiagram(
                mode = mode,
                swapped = swapped,
                dense = dense,
                modifier = Modifier.fillMaxSize()
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(if (dense) 1.dp else 2.dp)
                        .size(if (dense) 13.dp else 16.dp)
                        .clip(CircleShape)
                        .background(c.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = c.onPrimary,
                        modifier = Modifier.size(if (dense) 9.dp else 11.dp)
                    )
                }
            }
        }
        if (dense) {
            Text(
                text = mode.shortLabel,
                color = if (selected) c.primary else c.text,
                fontSize = 9.sp,
                fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = mode.label,
                    color = if (selected) c.primary else c.text,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(c.primary.copy(alpha = 0.20f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text("ACTIVE", color = c.primary, fontSize = 7.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp)
                    }
                }
            }
            Text(
                text = layoutSummaryText(mode, swapped),
                color = if (selected) c.text else c.textMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
