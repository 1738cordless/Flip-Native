package com.flipnative.app.ui.screens

import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    onSaveState: (Int) -> Unit,
    onLoadState: (Int) -> Unit,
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

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Pure Fullscreen OpenGL ES 3.0 Game Viewport (RENDERMODE_WHEN_DIRTY)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setRenderer(renderer)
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

        // Smoothly Animated Monochrome Floating Quick Menu (ONLY opens on Back button / Mode hotkey)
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
                    ) {
                        session.setPaused(false)
                        onToggleMenu(false)
                    },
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
                        // Header: Icon + Title + Per-Game Badge + Resume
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
                            Button(
                                onClick = {
                                    session.setPaused(false)
                                    onToggleMenu(false)
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("RESUME", fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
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
                                label = "Mic",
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
                                label = if (lidClosed) "Open" else "Lid",
                                active = lidClosed,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    lidClosed = !lidClosed
                                    FlipNativeBridge.nativeSetLidClosed(lidClosed)
                                }
                            )
                        }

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

                            HorizontalDivider(color = FlipBorder.copy(alpha = 0.6f))

                            CleanToggleRow(
                                title = "Touch Controls",
                                subtitle = "Minimal translucent on-screen buttons",
                                checked = currentProfile.showTouchControls,
                                enabled = !currentProfile.hideAllUi
                            ) { show -> mutateProfile { it.copy(showTouchControls = show) } }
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

                        // Section: Quick Save States
                        MenuSectionBox("Save States") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(onClick = { onSaveState(1) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) { Text("Save 1", fontSize = 11.sp) }
                                OutlinedButton(onClick = { onLoadState(1) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) { Text("Load 1", fontSize = 11.sp) }
                                OutlinedButton(onClick = { onSaveState(2) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) { Text("Save 2", fontSize = 11.sp) }
                                OutlinedButton(onClick = { onLoadState(2) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) { Text("Load 2", fontSize = 11.sp) }
                            }
                        }

                        // Footer Actions
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = onShareLogs,
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share Logs", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = onExitGame,
                                colors = ButtonDefaults.buttonColors(containerColor = FlipRed, contentColor = Color.White),
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Exit Game", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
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
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) FlipPrimary else FlipBg)
            .border(1.dp, if (active) FlipPrimary else FlipBorder, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, tint = if (active) Color.Black else FlipText, modifier = Modifier.size(19.dp))
        Text(label, color = if (active) Color.Black else FlipTextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun MenuSectionBox(title: String, content: @Composable ColumnScope.() -> Unit) {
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = if (enabled) FlipText else FlipTextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = FlipTextDim, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun MenuPillChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) FlipPrimary else FlipSurfaceElevated)
            .border(1.dp, if (selected) FlipPrimary else FlipBorder, RoundedCornerShape(9.dp))
            .clickable { onClick() }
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
