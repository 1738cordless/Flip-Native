package com.flipnative.app.ui.screens

import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.flipnative.app.engine.*
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.TouchControlsOverlay
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PlayScreen(
    game: GameEntry,
    session: FlipSessionController,
    gamepadMapper: GamepadMapper,
    gamepadConnected: Boolean,
    settings: AppSettings,
    shaderProfiles: List<ShaderProfile>,
    resolveShaderSource: (GameProfile) -> String,
    dualScreenActive: Boolean,
    screensSwapped: Boolean,
    layoutMode: ScreenLayoutMode,
    menuOpen: Boolean,
    onSwapScreens: () -> Unit,
    onSelectLayout: (ScreenLayoutMode) -> Unit,
    onUpdateGameProfile: (GameProfile) -> Unit,
    onShaderUpdated: (String) -> Unit,
    onToggleMenu: (Boolean) -> Unit,
    onSaveState: (Int) -> Boolean,
    onLoadState: (Int) -> Boolean,
    hasSaveState: (Int) -> Boolean,
    onShareLogs: () -> Unit,
    onExitGame: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var telemetry by remember { mutableStateOf(SessionTelemetry()) }
    var lidClosed by remember { mutableStateOf(false) }
    var micActive by remember { mutableStateOf(false) }

    // All in-game menu preferences are strictly PER-GAME and saved immediately to this game's profile!
    var currentProfile by remember(game.gameCode) { mutableStateOf(game.profile) }

    fun mutateProfile(transform: (GameProfile) -> GameProfile) {
        val updated = transform(currentProfile)
        currentProfile = updated
        onUpdateGameProfile(updated)
    }

    val renderer = remember(game.id, dualScreenActive) {
        val role = if (dualScreenActive) SingleDisplayRole.TOP_ONLY else SingleDisplayRole.DUAL_PANEL
        DsScreenRenderer(session, role).apply {
            setFragmentShaderSource(resolveShaderSource(currentProfile))
        }
    }
    var glViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }

    DisposableEffect(session, glViewRef) {
        val view = glViewRef
        val listener: () -> Unit = { view?.requestRender() }
        if (view != null) session.addFrameListener(listener)
        onDispose { session.removeFrameListener(listener) }
    }

    LaunchedEffect(screensSwapped) {
        renderer.screensSwapped = screensSwapped
        glViewRef?.requestRender()
    }
    LaunchedEffect(layoutMode) {
        renderer.layoutMode = layoutMode
        glViewRef?.requestRender()
    }

    LaunchedEffect(Unit) {
        while (true) {
            telemetry = session.getTelemetry()
            delay(250)
        }
    }

    // In-game menu focus + save slot state
    val menuFirstFocus = remember { FocusRequester() }
    var saveFeedback by remember { mutableStateOf<String?>(null) }
    var slotRefresh by remember { mutableIntStateOf(0) }
    val slotSaved = remember(slotRefresh, game.id) {
        (1..4).associateWith { slot -> runCatching { hasSaveState(slot) }.getOrDefault(false) }
    }

    LaunchedEffect(menuOpen) {
        if (menuOpen) {
            delay(140)
            runCatching { menuFirstFocus.requestFocus() }
        }
    }
    LaunchedEffect(saveFeedback) {
        if (saveFeedback != null) {
            delay(2400)
            saveFeedback = null
        }
    }

    fun resumeGame() {
        session.setPaused(false)
        onToggleMenu(false)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Pure Fullscreen OpenGL ES 3.0 Game Viewport (RENDERMODE_WHEN_DIRTY)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setRenderer(renderer)
                    setBackgroundColor(android.graphics.Color.BLACK)
                    renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    glViewRef = this
                    setOnTouchListener { _, event ->
                        if (menuOpen) return@setOnTouchListener false
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                                val pt = renderer.mapTouchToDs(event.x, event.y)
                                if (pt != null) {
                                    FlipNativeBridge.nativeTouchScreen(pt.first, pt.second)
                                }
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                FlipNativeBridge.nativeReleaseScreen()
                            }
                        }
                        true
                    }
                }
            }
        )

        // Minimal Monochrome Performance Stats Pill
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

        // Minimal Touch Controls — hidden completely whenever a controller/handheld is recognized
        // and "Auto-Hide Touch on Gamepad Detection" is enabled.
        TouchControlsOverlay(
            showControls = !currentProfile.hideAllUi &&
                settings.showTouchControls &&
                currentProfile.showTouchControls &&
                settings.touchOpacity > 0.01f &&
                !menuOpen &&
                !(settings.autoHideTouchOnGamepad && gamepadConnected),
            opacity = settings.touchOpacity,
            onButtonChange = { btn, down -> gamepadMapper.setTouchButton(btn, down) }
        )

        // Smoothly Animated Monochrome Floating Quick Menu (Back button / Mode hotkey, controller navigable)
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
                        initialScale = 0.91f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                    ) + fadeIn(tween(180)),
                    exit = scaleOut(targetScale = 0.94f, animationSpec = tween(120)) + fadeOut(tween(120))
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 24.dp)
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(FlipSurface)
                            .border(1.dp, FlipBorderStrong, RoundedCornerShape(22.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(18.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Header: Icon + Title + Per-Game Badge + Share Logs
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(FlipBg)
                                    .border(1.dp, FlipBorder, RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (game.icon != null) {
                                    Image(
                                        bitmap = game.icon.asImageBitmap(),
                                        contentDescription = null,
                                        filterQuality = FilterQuality.None,
                                        modifier = Modifier.fillMaxSize().padding(6.dp)
                                    )
                                } else {
                                    Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(22.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(game.cleanTitle, color = FlipText, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Per-Game Config • ${game.gameCode}", color = FlipTextMuted, fontSize = 11.sp)
                            }
                            ShareLogsButton(onClick = onShareLogs)
                        }

                        // SAVE STATES — first option in the quick menu, 4 clean slots with live status
                        MenuSectionBox("Save States") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (saveFeedback != null) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = FlipPrimary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        saveFeedback ?: "",
                                        color = FlipText,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                } else {
                                    Text(
                                        "4 instant slots • save or restore anytime",
                                        color = FlipTextDim,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MenuSlotCard(
                                    slot = 1,
                                    saved = slotSaved[1] == true,
                                    modifier = Modifier.weight(1f),
                                    saveFocusRequester = menuFirstFocus,
                                    onSave = {
                                        val ok = onSaveState(1)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Saved to Slot 1" else "Could not save Slot 1"
                                    },
                                    onLoad = {
                                        val ok = onLoadState(1)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Loaded Slot 1" else "Slot 1 is empty"
                                    }
                                )
                                MenuSlotCard(
                                    slot = 2,
                                    saved = slotSaved[2] == true,
                                    modifier = Modifier.weight(1f),
                                    onSave = {
                                        val ok = onSaveState(2)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Saved to Slot 2" else "Could not save Slot 2"
                                    },
                                    onLoad = {
                                        val ok = onLoadState(2)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Loaded Slot 2" else "Slot 2 is empty"
                                    }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MenuSlotCard(
                                    slot = 3,
                                    saved = slotSaved[3] == true,
                                    modifier = Modifier.weight(1f),
                                    onSave = {
                                        val ok = onSaveState(3)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Saved to Slot 3" else "Could not save Slot 3"
                                    },
                                    onLoad = {
                                        val ok = onLoadState(3)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Loaded Slot 3" else "Slot 3 is empty"
                                    }
                                )
                                MenuSlotCard(
                                    slot = 4,
                                    saved = slotSaved[4] == true,
                                    modifier = Modifier.weight(1f),
                                    onSave = {
                                        val ok = onSaveState(4)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Saved to Slot 4" else "Could not save Slot 4"
                                    },
                                    onLoad = {
                                        val ok = onLoadState(4)
                                        slotRefresh++
                                        saveFeedback = if (ok) "Loaded Slot 4" else "Slot 4 is empty"
                                    }
                                )
                            }
                        }

                        // Quick Action Tiles
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            MonoActionTile(
                                icon = Icons.Default.SwapVert,
                                label = "Swap",
                                active = screensSwapped,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onSwapScreens()
                                    mutateProfile { it.copy(screensSwapped = !screensSwapped) }
                                }
                            )
                            MonoActionTile(
                                icon = Icons.Default.FastForward,
                                label = "Speed",
                                active = telemetry.fastForward,
                                modifier = Modifier.weight(1f),
                                onClick = { session.toggleFastForward() }
                            )
                            MonoActionTile(
                                icon = Icons.Default.Mic,
                                label = if (micActive) "Blowing" else "Mic Blow",
                                active = micActive,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        micActive = true
                                        FlipNativeBridge.nativeSetMicBlow(true)
                                        delay(1400)
                                        FlipNativeBridge.nativeSetMicBlow(false)
                                        micActive = false
                                    }
                                }
                            )
                            MonoActionTile(
                                icon = if (lidClosed) Icons.Default.Lock else Icons.Default.LockOpen,
                                label = if (lidClosed) "Open Lid" else "Close Lid",
                                active = lidClosed,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    lidClosed = !lidClosed
                                    FlipNativeBridge.nativeSetLidClosed(lidClosed)
                                }
                            )
                        }
                        Text(
                            "Mic Blow blows into the DS microphone • Close Lid puts the game to sleep like closing the clamshell",
                            color = FlipTextDim,
                            fontSize = 9.5.sp,
                            lineHeight = 13.sp
                        )

                        // Section: Per-Game Shaders (ON/OFF + Preset Picker)
                        MenuSectionBox("On-Screen Shaders (This Game)") {
                            CleanToggleRow(
                                title = "Enable Shaders",
                                subtitle = "Turn off for raw native DS pixels",
                                checked = currentProfile.shadersEnabled
                            ) { enabled ->
                                mutateProfile { it.copy(shadersEnabled = enabled) }
                                val glsl = resolveShaderSource(currentProfile)
                                renderer.setFragmentShaderSource(glsl)
                                onShaderUpdated(glsl)
                                glViewRef?.requestRender()
                            }

                            if (currentProfile.shadersEnabled) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(shaderProfiles) { sp ->
                                        MenuPillChip(
                                            label = sp.name,
                                            selected = currentProfile.shaderProfile == sp.id
                                        ) {
                                            mutateProfile { it.copy(shaderProfile = sp.id, shadersEnabled = true) }
                                            val glsl = resolveShaderSource(currentProfile)
                                            renderer.setFragmentShaderSource(glsl)
                                            onShaderUpdated(glsl)
                                            glViewRef?.requestRender()
                                        }
                                    }
                                }
                            }
                        }

                        // Section: Per-Game Display & Visibility
                        MenuSectionBox("Display & Overlay (This Game)") {
                            CleanToggleRow(
                                title = "Hide All In-Game UI",
                                subtitle = "Nothing shows on screen except the game",
                                checked = currentProfile.hideAllUi
                            ) { hide -> mutateProfile { it.copy(hideAllUi = hide) } }

                            HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))

                            CleanToggleRow(
                                title = "Performance Stats",
                                subtitle = "Live FPS & frame-time pill",
                                checked = currentProfile.showPerfHud,
                                enabled = !currentProfile.hideAllUi
                            ) { show -> mutateProfile { it.copy(showPerfHud = show) } }

                            if (!currentProfile.hideAllUi) {
                                HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))

                                CleanToggleRow(
                                    title = "Touch Controls",
                                    subtitle = "Minimal translucent on-screen buttons",
                                    checked = currentProfile.showTouchControls
                                ) { show -> mutateProfile { it.copy(showTouchControls = show) } }
                            }
                        }

                        // Section: Per-Game Screen Layout
                        if (!dualScreenActive) {
                            MenuSectionBox("Screen Layout (This Game)") {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(
                                        listOf(
                                            ScreenLayoutMode.STACKED to "Stacked",
                                            ScreenLayoutMode.SIDE_BY_SIDE to "Side by Side",
                                            ScreenLayoutMode.HYBRID_TOP to "Hybrid Top",
                                            ScreenLayoutMode.HYBRID_BOTTOM to "Hybrid Touch",
                                            ScreenLayoutMode.SINGLE_FOCUS to "Single"
                                        )
                                    ) { (mode, label) ->
                                        MenuPillChip(label, layoutMode == mode) {
                                            onSelectLayout(mode)
                                            mutateProfile { it.copy(defaultLayout = mode) }
                                        }
                                    }
                                }
                            }
                        }

                        // Footer Actions: Resume on the left, equal-size Exit Game right beside it
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            var resumeFocused by remember { mutableStateOf(false) }
                            var exitFocused by remember { mutableStateOf(false) }
                            Button(
                                onClick = { resumeGame() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .flipFocusOutline(focused = resumeFocused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                                    .onFocusChanged { resumeFocused = it.isFocused }
                                    .flipControllerConfirm { resumeGame() },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("RESUME", fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 0.7.sp)
                            }
                            Button(
                                onClick = onExitGame,
                                colors = ButtonDefaults.buttonColors(containerColor = FlipRed, contentColor = Color.White),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .flipFocusOutline(focused = exitFocused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                                    .onFocusChanged { exitFocused = it.isFocused }
                                    .flipControllerConfirm { onExitGame() },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("EXIT GAME", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.7.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareLogsButton(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(36.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(10.dp))
            .background(FlipBg)
            .border(1.dp, FlipBorder, RoundedCornerShape(10.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = "Share Logs") { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.Share, contentDescription = "Share Logs", tint = FlipTextMuted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun MenuSlotCard(
    slot: Int,
    saved: Boolean,
    modifier: Modifier = Modifier,
    saveFocusRequester: FocusRequester? = null,
    onSave: () -> Unit,
    onLoad: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(FlipBg)
            .border(1.dp, FlipBorder, RoundedCornerShape(12.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SLOT $slot", color = FlipTextDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (saved) FlipPrimary else FlipBorderStrong)
                )
                Text(
                    text = if (saved) "SAVED" else "EMPTY",
                    color = if (saved) FlipText else FlipTextDim,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.5.sp
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            MenuSlotButton(
                label = "SAVE",
                enabled = true,
                modifier = if (saveFocusRequester != null) Modifier.weight(1f).focusRequester(saveFocusRequester) else Modifier.weight(1f),
                onClick = onSave
            )
            MenuSlotButton(
                label = "LOAD",
                enabled = saved,
                modifier = Modifier.weight(1f),
                onClick = onLoad
            )
        }
    }
}

@Composable
private fun MenuSlotButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(32.dp)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 8.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(8.dp))
            .background(if (enabled) FlipSurfaceElevated else FlipBg)
            .border(1.dp, if (enabled) FlipBorderStrong else FlipBorder, RoundedCornerShape(8.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (enabled) FlipText else FlipTextDim,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.7.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun MonoActionTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 12.dp,
                unfocusedColor = if (active) FlipPrimary else FlipBorder
            )
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) FlipPrimary else FlipBg)
            .border(1.dp, if (active) FlipPrimary else FlipBorder, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = if (active) Color.Black else FlipText, modifier = Modifier.size(19.dp))
        Text(
            label,
            color = if (active) Color.Black else FlipTextMuted,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MenuSectionBox(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(FlipBg)
            .border(1.dp, FlipBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title.uppercase(), color = FlipTextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        content()
    }
}

@Composable
private fun CleanToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(
                focused = focused && enabled,
                cornerRadius = 11.dp,
                unfocusedColor = Color.Transparent
            )
            .clip(RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = title) { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = if (enabled) FlipText else FlipTextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = FlipTextDim, fontSize = 11.sp)
        }
        MenuSwitch(checked = checked, enabled = enabled)
    }
}

@Composable
private fun MenuSwitch(checked: Boolean, enabled: Boolean) {
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 19.dp else 2.dp,
        label = "menuSwitchThumb"
    )
    Box(
        modifier = Modifier
            .width(42.dp)
            .height(23.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked && enabled) FlipPrimary else FlipSurfaceElevated)
            .border(1.dp, if (checked && enabled) FlipPrimary else FlipBorder, RoundedCornerShape(12.dp))
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(start = thumbOffset)
                .size(17.dp)
                .clip(CircleShape)
                .background(if (checked && enabled) Color.Black else FlipTextDim)
        )
    }
}

@Composable
private fun MenuPillChip(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 9.dp,
                unfocusedColor = if (selected) FlipPrimary else FlipBorder
            )
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) FlipPrimary else FlipSurfaceElevated)
            .border(1.dp, if (selected) FlipPrimary else FlipBorder, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            color = if (selected) Color.Black else FlipText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
