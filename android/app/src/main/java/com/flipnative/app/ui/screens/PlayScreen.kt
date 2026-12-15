package com.flipnative.app.ui.screens

import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.flipnative.app.engine.*
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.TouchControlsOverlay
import com.flipnative.app.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun PlayScreen(
    game: GameEntry,
    session: FlipSessionController,
    gamepadMapper: GamepadMapper,
    settings: AppSettings,
    shaderProfiles: List<ShaderProfile>,
    initialShaderSource: String,
    dualScreenActive: Boolean,
    screensSwapped: Boolean,
    layoutMode: ScreenLayoutMode,
    menuOpen: Boolean,
    onSwapScreens: () -> Unit,
    onSelectLayout: (ScreenLayoutMode) -> Unit,
    onCycleLayout: () -> Unit,
    onSelectShader: (String) -> String,
    onToggleMenu: (Boolean) -> Unit,
    onSaveState: (Int) -> Unit,
    onLoadState: (Int) -> Unit,
    onShareLogs: () -> Unit,
    onExitGame: () -> Unit
) {
    var telemetry by remember { mutableStateOf(SessionTelemetry()) }
    var lidClosed by remember { mutableStateOf(false) }
    var showTouch by remember { mutableStateOf(settings.showTouchControls) }
    var activeShaderId by remember { mutableStateOf(game.profile.shaderProfile) }

    val renderer = remember(game.id, dualScreenActive) {
        val role = if (dualScreenActive) SingleDisplayRole.TOP_ONLY else SingleDisplayRole.DUAL_PANEL
        DsScreenRenderer(session, role).apply {
            setFragmentShaderSource(initialShaderSource)
        }
    }

    LaunchedEffect(screensSwapped) { renderer.screensSwapped = screensSwapped }
    LaunchedEffect(layoutMode) { renderer.layoutMode = layoutMode }

    LaunchedEffect(Unit) {
        while (true) {
            telemetry = session.getTelemetry()
            delay(250)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // OpenGL ES 3.0 Dual-Screen / Single-Screen Viewport
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    setOnTouchListener { _, event ->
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

        // Performance & Battery HUD
        if (settings.showPerformanceHud) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0x990B0E14))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "%.1f FPS".format(telemetry.fps),
                    color = if (telemetry.fps >= 55f) FlipGreen else FlipAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text("%.1fms".format(telemetry.frameMs), color = FlipTextMuted, fontSize = 11.sp)
                if (dualScreenActive) {
                    Text("2-DISP", color = FlipPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (screensSwapped) {
                    Text("SWAPPED", color = FlipSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // melonDS-style Touch Controls + QoL Bar
        TouchControlsOverlay(
            showControls = showTouch && !menuOpen,
            opacity = settings.touchOpacity,
            fastForwardActive = telemetry.fastForward,
            onButtonChange = { btn, down -> gamepadMapper.setTouchButton(btn, down) },
            onSwapScreens = onSwapScreens,
            onCycleLayout = onCycleLayout,
            onToggleFastForward = { session.toggleFastForward() },
            onMicBlowChange = { active -> FlipNativeBridge.nativeSetMicBlow(active) },
            onOpenMenu = {
                session.setPaused(true)
                onToggleMenu(true)
            }
        )

        // In-Game Quick Menu Overlay
        if (menuOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC070A10))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = FlipSurface),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .padding(20.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(game.cleanTitle, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = FlipText)
                        Text(
                            "${if (game.isBuilt) "Native Build" else "Direct Play"} • ${game.gameCode} • ${game.profile.batteryMode.label}",
                            color = FlipTextMuted,
                            fontSize = 12.sp
                        )

                        Button(
                            onClick = {
                                session.setPaused(false)
                                onToggleMenu(false)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Resume Game")
                        }

                        // Quick Actions Row
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            FilledTonalButton(onClick = onSwapScreens, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Swap Screens", fontSize = 12.sp)
                            }
                            FilledTonalButton(
                                onClick = { showTouch = !showTouch },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (showTouch) "Hide Touch" else "Show Touch", fontSize = 12.sp)
                            }
                        }

                        // Layout Selector (for single-screen handhelds)
                        if (!dualScreenActive) {
                            Text("Screen Layout", color = FlipTextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf(
                                    ScreenLayoutMode.STACKED,
                                    ScreenLayoutMode.SIDE_BY_SIDE,
                                    ScreenLayoutMode.HYBRID_TOP,
                                    ScreenLayoutMode.HYBRID_BOTTOM,
                                    ScreenLayoutMode.SINGLE_FOCUS
                                ).forEach { mode ->
                                    FilterChip(
                                        selected = layoutMode == mode,
                                        onClick = { onSelectLayout(mode) },
                                        label = { Text(mode.label.substringBefore(" "), fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        // Live Shader Switcher
                        Text("Shader Profile", color = FlipTextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            shaderProfiles.forEach { sp ->
                                FilterChip(
                                    selected = activeShaderId == sp.id,
                                    onClick = {
                                        activeShaderId = sp.id
                                        val glsl = onSelectShader(sp.id)
                                        renderer.setFragmentShaderSource(glsl)
                                    },
                                    label = { Text(sp.name.substringBefore(" ("), fontSize = 11.sp) }
                                )
                            }
                        }

                        // Save / Load States
                        Text("Quick Save / Load", color = FlipTextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { onSaveState(1) }, modifier = Modifier.weight(1f)) {
                                Text("Save Slot 1", fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = { onLoadState(1) }, modifier = Modifier.weight(1f)) {
                                Text("Load Slot 1", fontSize = 12.sp)
                            }
                        }

                        // Hardware QoL: Lid Close/Open + Share Logs
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    lidClosed = !lidClosed
                                    FlipNativeBridge.nativeSetLidClosed(lidClosed)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (lidClosed) "Open DS Lid" else "Close DS Lid", fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = onShareLogs, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share Logs", fontSize = 12.sp)
                            }
                        }

                        Button(
                            onClick = onExitGame,
                            colors = ButtonDefaults.buttonColors(containerColor = FlipRed, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Exit to Library")
                        }
                    }
                }
            }
        }
    }
}
