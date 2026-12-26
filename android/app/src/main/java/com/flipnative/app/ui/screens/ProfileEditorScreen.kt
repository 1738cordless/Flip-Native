package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import kotlin.math.roundToInt

private val PER_GAME_INTERP = listOf("None", "Linear", "Cosine", "Cubic", "SNES Gaussian")

/**
 * Per-Game Settings Override Editor (accessible from both the Per-Game Profile and In-Game Popup).
 */
@Composable
fun ProfileEditorScreen(
    game: GameEntry,
    shaderProfiles: List<ShaderProfile>,
    hasOverride: Boolean,
    onSave: (GameProfile) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
    val c = FlipColors.current
    var profile by remember(game.gameCode) { mutableStateOf(game.profile) }
    val backFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(80)
        runCatching { backFocus.requestFocus() }
    }
    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            var backFocused by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .focusRequester(backFocus)
                    .flipFocusOutline(focused = backFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(11.dp))
                    .onFocusChanged { backFocused = it.isFocused }
                    .flipControllerClick(onClickLabel = "Back") { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.text, modifier = Modifier.size(18.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Per-Game Settings", fontSize = 18.sp, fontWeight = FontWeight.Black, color = c.text)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (hasOverride) c.primary.copy(alpha = 0.16f) else c.surfaceElevated)
                            .border(1.dp, if (hasOverride) c.primary.copy(alpha = 0.6f) else c.border, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (hasOverride) "CUSTOM" else "GLOBAL",
                            color = if (hasOverride) c.primary else c.textMuted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
                Text(
                    "${game.cleanTitle}  •  ${game.gameCode}  •  ${game.system}",
                    fontSize = 11.sp,
                    color = c.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (hasOverride) {
                var resetFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .flipFocusOutline(focused = resetFocused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(10.dp))
                        .onFocusChanged { resetFocused = it.isFocused }
                        .flipControllerClick(onClickLabel = "Reset to global") { onReset() }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(14.dp))
                    Text("RESET TO GLOBAL", color = c.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                }
            }

            var saveFocused by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .flipFocusOutline(focused = saveFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.primary)
                    .onFocusChanged { saveFocused = it.isFocused }
                    .flipControllerClick(onClickLabel = "Save game settings") { onSave(profile) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Save, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(15.dp))
                Text("SAVE", color = c.onPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SettingsGroup("Video & Shaders") {
                SettingsToggleRow("Enable Shaders", "Turn off for raw native DS pixels", profile.shadersEnabled) {
                    profile = profile.copy(shadersEnabled = it)
                }
                if (profile.shadersEnabled) {
                    HorizontalDivider(color = c.border)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        shaderProfiles.forEach { sp ->
                            SettingsSelectRow(sp.name, sp.description, profile.shaderProfile == sp.id) {
                                profile = profile.copy(shaderProfile = sp.id)
                            }
                        }
                    }
                }
                HorizontalDivider(color = c.border)
                SettingsChipSelector(
                    title = "Texture Filter",
                    subtitle = "",
                    options = TextureFilterMode.entries.map { it to it.label.uppercase() },
                    selected = profile.textureFilter
                ) { profile = profile.copy(textureFilter = it) }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("Integer Scaling", "Crisp whole-pixel scaling", profile.integerScaling) {
                    profile = profile.copy(integerScaling = it)
                }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("Keep 4:3 Aspect Ratio", "Preserve authentic Nintendo DS screen geometry", profile.keepAspectRatio) {
                    profile = profile.copy(keepAspectRatio = it)
                }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("Show Performance HUD", "Live FPS & frame time pill", profile.showPerfHud) {
                    profile = profile.copy(showPerfHud = it)
                }
            }

            SettingsGroup("Screen Layout & Orientation") {
                SettingsChipSelector(
                    title = "Default Layout",
                    subtitle = "Applied automatically whenever you launch this game",
                    options = ScreenLayoutMode.entries.map { it to it.shortLabel.uppercase() },
                    selected = profile.defaultLayout
                ) { profile = profile.copy(defaultLayout = it) }
                HorizontalDivider(color = c.border)
                SettingsSliderRow("Screen Gap", "${profile.screenGapDp} dp", profile.screenGapDp.toFloat(), 0f..32f) {
                    profile = profile.copy(screenGapDp = it.roundToInt())
                }
                HorizontalDivider(color = c.border)
                SettingsSliderRow("Hybrid Primary Ratio", "${(profile.hybridRatio * 100).roundToInt()}%", profile.hybridRatio, 0.55f..0.82f) {
                    profile = profile.copy(hybridRatio = it)
                }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("Swap Screens", "Swap top & bottom screens for this title", profile.screensSwapped) {
                    profile = profile.copy(screensSwapped = it)
                }
                HorizontalDivider(color = c.border)
                SettingsChipSelector(
                    title = "Screen Orientation",
                    subtitle = "",
                    options = ScreenOrientationMode.entries.map { it to it.label.uppercase() },
                    selected = profile.screenOrientation
                ) { profile = profile.copy(screenOrientation = it) }
            }

            SettingsGroup("Performance, Core & Hardware") {
                SettingsChipSelector(
                    title = "Frameskip",
                    subtitle = "",
                    options = FrameskipMode.entries.map { it to it.label.uppercase() },
                    selected = profile.frameskipMode
                ) { profile = profile.copy(frameskipMode = it) }
                if (profile.frameskipMode == FrameskipMode.MANUAL) {
                    SettingsStepperRow("Frameskip Count", "Frames skipped per rendered frame", profile.frameskipValue, 1, 9, " frames") {
                        profile = profile.copy(frameskipValue = it)
                    }
                }
                HorizontalDivider(color = c.border)
                SettingsChipSelector(
                    title = "Fast-Forward Cap",
                    subtitle = "",
                    options = listOf(2 to "2×", 3 to "3×", 4 to "4×", 6 to "6×", 8 to "8×", 0 to "MAX"),
                    selected = profile.fastForwardSpeedCap
                ) { profile = profile.copy(fastForwardSpeedCap = it) }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("ARM64 Native JIT", "Maximum CPU speed", profile.jitEnabled) {
                    profile = profile.copy(jitEnabled = it)
                }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("Threaded 3D Rasterizer", "Dedicated thread for DS 3D rendering", profile.threaded3D) {
                    profile = profile.copy(threaded3D = it)
                }
                HorizontalDivider(color = c.border)
                SettingsChipSelector(
                    title = "Slot-2 Accessory",
                    subtitle = "Per-game GBA slot peripheral",
                    options = Slot2AddonType.entries.map { it to it.label },
                    selected = profile.slot2Addon
                ) { profile = profile.copy(slot2Addon = it) }
                if (profile.dsiEnhanced) {
                    HorizontalDivider(color = c.border)
                    SettingsToggleRow("Prefer DSi Mode", "134 MHz clock & extra RAM (requires DSi BIOS/NAND)", profile.preferDsiMode) {
                        profile = profile.copy(preferDsiMode = it)
                    }
                }
            }

            SettingsGroup("Audio, Mic & Controls") {
                SettingsToggleRow("Enable Audio", "Sound output for this game", profile.soundEnabled) {
                    profile = profile.copy(soundEnabled = it)
                }
                HorizontalDivider(color = c.border)
                SettingsSliderRow("Game Volume", "${(profile.volume * 100).roundToInt()}%", profile.volume, 0f..1f) {
                    profile = profile.copy(volume = it)
                }
                HorizontalDivider(color = c.border)
                SettingsChipSelector(
                    title = "Audio Interpolation",
                    subtitle = "",
                    options = PER_GAME_INTERP.mapIndexed { idx, l -> idx to l.uppercase() },
                    selected = profile.audioInterpolation
                ) { profile = profile.copy(audioInterpolation = it) }
                HorizontalDivider(color = c.border)
                SettingsChipSelector(
                    title = "Microphone Source",
                    subtitle = "",
                    options = listOf("blow" to "BLOW HOTKEY", "device" to "DEVICE MIC", "off" to "OFF"),
                    selected = profile.micSource
                ) { profile = profile.copy(micSource = it) }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("On-Screen Touch Controls", "Show virtual pad when playing this title", profile.showTouchControls) {
                    profile = profile.copy(showTouchControls = it)
                }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("Vibration / Haptics", "Enable rumble and haptic feedback", profile.vibrationEnabled) {
                    profile = profile.copy(vibrationEnabled = it)
                }
                HorizontalDivider(color = c.border)
                SettingsToggleRow("Auto-Save State on Exit", "Write an instant state when leaving this game", profile.autoSaveOnExit) {
                    profile = profile.copy(autoSaveOnExit = it)
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
