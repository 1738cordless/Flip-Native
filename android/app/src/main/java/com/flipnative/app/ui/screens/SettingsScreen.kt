package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.data.ArtworkManager
import com.flipnative.app.model.*
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import com.flipnative.app.ui.theme.ThemePreset
import com.flipnative.app.ui.theme.paletteFor
import kotlin.math.roundToInt

private enum class SettingsHubSection(val title: String, val subtitle: String, val icon: ImageVector) {
    APPEARANCE("Appearance", "Themes, presets, grid density & motion", Icons.Default.Palette),
    VIDEO("Video & Shaders", "Shaders, scaling, frameskip & fast forward", Icons.Default.AutoAwesome),
    SCREENS("Screens & Layout", "Layouts, screen gap, rotation & dual display", Icons.AutoMirrored.Filled.ViewQuilt),
    TOUCH("Touch Controls", "Virtual pad opacity, size, style & layout", Icons.Default.TouchApp),
    CONTROLS("Controller", "Hotkeys, button mapping, sticks & rumble", Icons.Default.Gamepad),
    AUDIO("Audio & Mic", "Volume, interpolation, latency & microphone", Icons.AutoMirrored.Filled.VolumeUp),
    SYSTEM("DS System", "Firmware identity, Slot-2, RTC & BIOS/DSi", Icons.Default.Memory),
    SAVES("Saves & States", "Saves folder, autosave, rewind & confirms", Icons.Default.Save),
    LIBRARY("Library & Art", "ROM folder, subfolders & box art scraping", Icons.Default.Collections),
    CORE("Emulation Core", "ARM64 JIT tuning, cheats & diagnostics", Icons.Default.DeveloperBoard),
    ABOUT("Profile & About", "User profile, backups, updates & info", Icons.Default.Info)
}

private data class SettingsSearchHit(val section: SettingsHubSection, val title: String, val subtitle: String)

private val MONTH_NAMES = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val INTERP_LABELS = listOf("None", "Linear", "Cosine", "Cubic", "SNES Gaussian")

@Composable
fun SettingsScreen(
    settings: AppSettings,
    shaderProfiles: List<ShaderProfile>,
    dualScreenDetected: Boolean,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickRomFolder: () -> Unit,
    onPickSavesFolder: () -> Unit,
    onPickBiosFolder: () -> Unit,
    onScrapeAllArtwork: () -> Unit,
    onClearArtworkCache: () -> Unit,
    onShareLogs: () -> Unit,
    onOpenSetupWizard: () -> Unit,
    onOpenButtonMapping: () -> Unit,
    onOpenUserProfile: () -> Unit,
    onCheckForUpdates: () -> Unit = {},
    inGameBackLabel: String? = null,
    onCloseOverlay: (() -> Unit)? = null
) {
    val c = FlipColors.current
    val context = LocalContext.current
    var section by remember { mutableStateOf(SettingsHubSection.APPEARANCE) }
    var search by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var editingTextField by remember { mutableStateOf<String?>(null) } // "nickname" | "message"
    var searchFocused by remember { mutableStateOf(false) }
    var hasOpenedSearch by remember { mutableStateOf(false) }
    var artCacheSize by remember { mutableStateOf(ArtworkManager.formatBytes(ArtworkManager.cacheSizeBytes(context))) }
    val railRequesters = remember { SettingsHubSection.entries.map { FocusRequester() } }
    val searchFocus = remember { FocusRequester() }

    fun focusRail(target: SettingsHubSection) {
        val idx = SettingsHubSection.entries.indexOf(target).coerceAtLeast(0)
        runCatching { railRequesters[idx].requestFocus() }
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(90)
        focusRail(section)
    }
    LaunchedEffect(section) {
        if (section == SettingsHubSection.LIBRARY) {
            artCacheSize = ArtworkManager.formatBytes(ArtworkManager.cacheSizeBytes(context))
        }
    }
    LaunchedEffect(searchOpen) {
        if (searchOpen) hasOpenedSearch = true
        else if (hasOpenedSearch) {
            kotlinx.coroutines.delay(80)
            runCatching { if (search.isNotBlank()) searchFocus.requestFocus() else focusRail(section) }
        }
    }

    BackHandler(enabled = editingTextField != null) { editingTextField = null }
    BackHandler(enabled = editingTextField == null && searchOpen) { searchOpen = false }
    BackHandler(enabled = editingTextField == null && !searchOpen && search.isNotBlank()) { search = "" }

    val searchHits = remember(search) {
        if (search.isBlank()) emptyList()
        else {
            val entries = listOf(
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "Dark / Light Theme", "Switch appearance mode"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "Colour Presets", "Monochrome, Ice Blue, Midnight, Aurora, Ember, Orchid"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "OLED Pure Black", "True black backgrounds for OLED screens"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "Library Grid Columns", "4, 5, or 6 cartridges per row"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "Blurred Loading Screen", "Blurred scraped game background with spinning 3D cart"),
                SettingsSearchHit(SettingsHubSection.VIDEO, "Shader Library", "13 GLSL shaders including DS Color, OLED Crisp, LCD & CRT"),
                SettingsSearchHit(SettingsHubSection.VIDEO, "Integer Scaling & Aspect Ratio", "Crisp pixel multiples and 4:3 preservation"),
                SettingsSearchHit(SettingsHubSection.VIDEO, "Frameskip", "Off, Automatic, or Manual frameskip"),
                SettingsSearchHit(SettingsHubSection.VIDEO, "Fast-Forward Max Speed", "2x, 3x, 4x, 6x, 8x, or Unlimited"),
                SettingsSearchHit(SettingsHubSection.VIDEO, "Threaded 3D Rasterizer", "Dedicated thread for DS 3D graphics"),
                SettingsSearchHit(SettingsHubSection.VIDEO, "Performance HUD", "On-screen FPS & frame-time display"),
                SettingsSearchHit(SettingsHubSection.SCREENS, "Screen Layout Presets", "Stacked, Side-by-Side, Hybrid, Single, Book Mode"),
                SettingsSearchHit(SettingsHubSection.SCREENS, "Screen Gap & Hybrid Ratio", "Customize spacing and primary screen scale"),
                SettingsSearchHit(SettingsHubSection.SCREENS, "Screen Orientation", "Auto, Landscape, Portrait, Flipped"),
                SettingsSearchHit(SettingsHubSection.SCREENS, "Dual-Screen Handheld Mode", "External display mode & auto-detection"),
                SettingsSearchHit(SettingsHubSection.TOUCH, "Touch Opacity, Size & Style", "Dark Glass, Frosted Light, Minimal Outline"),
                SettingsSearchHit(SettingsHubSection.TOUCH, "Auto-Hide Touch on Gamepad", "Automatically hide pad when controller connects"),
                SettingsSearchHit(SettingsHubSection.TOUCH, "Left-Handed Touch Controls", "Swap D-Pad and ABXY clusters"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Button & Hotkey Mapping", "Remap DS controls and emulator shortcuts"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Fast-Forward Mode", "Hold or Toggle hotkey behavior"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Right Stick Mode", "Stylus pointer or D-Pad mirror"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Rumble & Deadzone", "Controller/device haptics and stick threshold"),
                SettingsSearchHit(SettingsHubSection.AUDIO, "Volume & Audio Latency", "Master volume, mute and buffer latency"),
                SettingsSearchHit(SettingsHubSection.AUDIO, "Audio Interpolation & Bit Depth", "Cosine, Cubic, SNES Gaussian, 10-bit/16-bit"),
                SettingsSearchHit(SettingsHubSection.AUDIO, "Microphone Source & Gain", "Blow hotkey, real device mic or off"),
                SettingsSearchHit(SettingsHubSection.SYSTEM, "DS Firmware Identity", "Nickname, language, favorite color & birthday"),
                SettingsSearchHit(SettingsHubSection.SYSTEM, "Slot-2 GBA Accessory", "Rumble Pak, RAM Expansion, Solar Sensor"),
                SettingsSearchHit(SettingsHubSection.SYSTEM, "BIOS, Firmware & DSi NAND", "User-provided DS/DSi system files"),
                SettingsSearchHit(SettingsHubSection.SYSTEM, "System Clock / RTC", "Real-time clock or custom offset"),
                SettingsSearchHit(SettingsHubSection.SAVES, "Saves Folder & Autosave", "Auto-save interval, auto-load & confirmations"),
                SettingsSearchHit(SettingsHubSection.SAVES, "Rewind Buffer", "Rolling in-memory rewind snapshots"),
                SettingsSearchHit(SettingsHubSection.LIBRARY, "ROMs Folder & Artwork Scraper", "Scan subfolders and scrape DS box art"),
                SettingsSearchHit(SettingsHubSection.CORE, "ARM64 JIT Recompiler", "Block size, branch/literal/fastmem opts & diagnostics"),
                SettingsSearchHit(SettingsHubSection.ABOUT, "User Profile & Backups", "Avatar, portable save/state backup & updates")
            )
            entries.filter { it.title.contains(search, ignoreCase = true) || it.subtitle.contains(search, ignoreCase = true) }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Left navigation rail
            Column(
                modifier = Modifier
                    .width(210.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(20.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onCloseOverlay != null) {
                        var backFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .flipFocusOutline(focused = backFocused, cornerRadius = 8.dp, unfocusedColor = Color.Transparent)
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.surfaceElevated)
                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                .onFocusChanged { backFocused = it.isFocused }
                                .flipControllerClick(onClickLabel = inGameBackLabel ?: "Back") { onCloseOverlay() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.text, modifier = Modifier.size(14.dp))
                        }
                    } else {
                        Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(c.primary), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(13.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SETTINGS", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                        Text("Flip Native v${BuildConfig.VERSION_NAME}", color = c.textDim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Search bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .focusRequester(searchFocus)
                        .flipFocusOutline(focused = searchFocused, cornerRadius = 11.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(c.bg)
                        .border(1.dp, c.border, RoundedCornerShape(11.dp))
                        .onFocusChanged { searchFocused = it.isFocused }
                        .flipControllerClick(onClickLabel = "Search settings") { searchOpen = true }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(14.dp))
                    Text(
                        text = if (search.isBlank()) "Search settings" else search,
                        color = if (search.isBlank()) c.textDim else c.text,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (search.isNotEmpty()) {
                        Text(
                            "CLEAR",
                            color = c.textMuted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .clickable { search = "" }
                                .padding(horizontal = 5.dp, vertical = 5.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    SettingsHubSection.entries.forEachIndexed { idx, item ->
                        SettingsRailTab(
                            icon = item.icon,
                            title = item.title,
                            selected = section == item,
                            modifier = Modifier.focusRequester(railRequesters[idx]),
                            onFocus = { section = item },
                            onClick = { section = item }
                        )
                    }
                }
            }

            // Right options pane
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 2.dp, top = 2.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(c.surfaceElevated).border(1.dp, c.border, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(section.icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(17.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (search.isNotBlank()) "Search Results" else section.title, color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Black)
                        Text(
                            if (search.isNotBlank()) "\"$search\" • ${searchHits.size} match${if (searchHits.size == 1) "" else "es"}"
                            else section.subtitle,
                            color = c.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (search.isNotBlank()) {
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (searchHits.isEmpty()) {
                            Text("No settings match \"$search\"", color = c.textMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
                        } else {
                            searchHits.forEach { hit ->
                                HubNavRow(
                                    icon = hit.section.icon,
                                    title = hit.title,
                                    subtitle = "${hit.section.title} • ${hit.subtitle}",
                                    onClick = {
                                        section = hit.section
                                        search = ""
                                        focusRail(hit.section)
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                } else {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Crossfade(targetState = section, animationSpec = tween(170), label = "settingsPane") { active ->
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                when (active) {
                                    SettingsHubSection.APPEARANCE -> AppearancePane(settings, onUpdateSettings)
                                    SettingsHubSection.VIDEO -> VideoPane(settings, shaderProfiles, onUpdateSettings)
                                    SettingsHubSection.SCREENS -> ScreensPane(settings, dualScreenDetected, onUpdateSettings)
                                    SettingsHubSection.TOUCH -> TouchPane(settings, onUpdateSettings)
                                    SettingsHubSection.CONTROLS -> ControlsPane(settings, onUpdateSettings, onOpenButtonMapping)
                                    SettingsHubSection.AUDIO -> AudioPane(settings, onUpdateSettings)
                                    SettingsHubSection.SYSTEM -> SystemPane(
                                        settings = settings,
                                        onUpdateSettings = onUpdateSettings,
                                        onPickBiosFolder = onPickBiosFolder,
                                        onEditNickname = { editingTextField = "nickname" },
                                        onEditMessage = { editingTextField = "message" }
                                    )
                                    SettingsHubSection.SAVES -> SavesPane(settings, onUpdateSettings, onPickSavesFolder)
                                    SettingsHubSection.LIBRARY -> LibrarySettingsPane(
                                        settings = settings,
                                        artCacheSize = artCacheSize,
                                        onUpdateSettings = onUpdateSettings,
                                        onPickRomFolder = onPickRomFolder,
                                        onScrapeAllArtwork = onScrapeAllArtwork,
                                        onClearArtworkCache = {
                                            onClearArtworkCache()
                                            artCacheSize = "Empty"
                                        }
                                    )
                                    SettingsHubSection.CORE -> CorePane(
                                        settings = settings,
                                        onUpdateSettings = onUpdateSettings,
                                        onShareLogs = onShareLogs,
                                        onOpenSetupWizard = onOpenSetupWizard
                                    )
                                    SettingsHubSection.ABOUT -> AboutPane(
                                        settings = settings,
                                        onOpenUserProfile = onOpenUserProfile,
                                        onCheckForUpdates = onCheckForUpdates
                                    )
                                }
                                Spacer(Modifier.height(24.dp))
                            }
                        }
                    }
                }
            }
        }

        // Search keyboard overlay
        AnimatedVisibility(visible = searchOpen, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
            KeyboardModalOverlay(
                placeholder = "Search settings…",
                value = search,
                maxLen = 32,
                doneLabel = "SEARCH",
                onChange = { search = it },
                onDone = { searchOpen = false }
            )
        }

        // Inline keyboard for DS Firmware nickname / greeting message
        AnimatedVisibility(visible = editingTextField != null, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
            val isNick = editingTextField == "nickname"
            val currentVal = if (isNick) settings.playerName else settings.firmwareMessage
            KeyboardModalOverlay(
                placeholder = if (isNick) "DS Firmware Nickname (max 10)…" else "DS Greeting Message (max 26)…",
                value = currentVal,
                maxLen = if (isNick) 10 else 26,
                doneLabel = "SAVE",
                onChange = { next ->
                    onUpdateSettings(
                        if (isNick) settings.copy(playerName = next)
                        else settings.copy(firmwareMessage = next)
                    )
                },
                onDone = { editingTextField = null }
            )
        }
    }
}

@Composable
private fun AppearancePane(settings: AppSettings, onUpdate: (AppSettings) -> Unit) {
    val c = FlipColors.current
    SettingsGroup("Theme Mode") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ThemeTogglePill("Dark", Icons.Default.DarkMode, settings.darkTheme, Modifier.weight(1f)) {
                onUpdate(settings.copy(darkTheme = true))
            }
            ThemeTogglePill("Light", Icons.Default.LightMode, !settings.darkTheme, Modifier.weight(1f)) {
                onUpdate(settings.copy(darkTheme = false))
            }
        }
    }
    SettingsGroup("Colour Presets") {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            for (rowPresets in ThemePreset.entries.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                    for (preset in rowPresets) {
                        val selected = ThemePreset.fromId(settings.themePreset) == preset
                        val preview = paletteFor(preset, settings.darkTheme, settings.highContrastBorders, settings.oledBlack)
                        var focused by remember { mutableStateOf(false) }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .flipFocusOutline(focused = focused, cornerRadius = 16.dp, unfocusedColor = Color.Transparent)
                                .clip(RoundedCornerShape(16.dp))
                                .background(preview.bg)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = when {
                                        focused -> preview.primary
                                        selected -> preview.primary.copy(alpha = 0.85f)
                                        else -> preview.border
                                    },
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .onFocusChanged { focused = it.isFocused }
                                .flipControllerClick(onClickLabel = "Select ${preset.label} theme") {
                                    onUpdate(settings.copy(themePreset = preset.id))
                                }
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(70.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(preview.bg)
                                    .border(1.dp, preview.border, RoundedCornerShape(11.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(Modifier.size(15.dp).clip(RoundedCornerShape(5.dp)).background(preview.primary))
                                    Box(Modifier.height(5.dp).weight(1f).clip(RoundedCornerShape(3.dp)).background(preview.text.copy(alpha = 0.85f)))
                                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(preview.surfaceElevated).border(1.dp, preview.border, RoundedCornerShape(3.dp)))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Column(
                                        modifier = Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(8.dp)).background(preview.surface).border(1.dp, preview.border, RoundedCornerShape(8.dp)).padding(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Box(Modifier.height(4.dp).fillMaxWidth(0.7f).clip(RoundedCornerShape(2.dp)).background(preview.text.copy(alpha = 0.75f)))
                                        Box(Modifier.height(3.dp).fillMaxWidth(0.45f).clip(RoundedCornerShape(2.dp)).background(preview.textMuted.copy(alpha = 0.7f)))
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(8.dp)).background(preview.surfaceElevated).border(1.dp, preview.border, RoundedCornerShape(8.dp)).padding(5.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Box(Modifier.height(4.dp).fillMaxWidth(0.55f).clip(RoundedCornerShape(2.dp)).background(preview.text.copy(alpha = 0.75f)))
                                        Box(Modifier.height(10.dp).fillMaxWidth(0.8f).clip(RoundedCornerShape(4.dp)).background(preview.primary))
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(preset.label, color = preview.text, fontSize = 12.5.sp, fontWeight = FontWeight.Black)
                                    Text(preset.blurb, color = preview.textMuted, fontSize = 9.5.sp, lineHeight = 12.sp, maxLines = 2)
                                }
                                if (selected) {
                                    Icon(Icons.Default.Check, contentDescription = "Active", tint = preview.primary, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                    if (rowPresets.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    SettingsGroup("Library & Display Polish") {
        SettingsChipSelector(
            title = "Cartridges Per Row",
            subtitle = "Grid density in the main DS cartridge library",
            options = listOf(4 to "4 ACROSS", 5 to "5 ACROSS", 6 to "6 ACROSS"),
            selected = settings.libraryColumns,
            onSelect = { onUpdate(settings.copy(libraryColumns = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Blurred Game Loading Screen", "Display the game's blurred scraped artwork with a 360° spinning 3D cartridge while loading", settings.blurredLoadingScreen) {
            onUpdate(settings.copy(blurredLoadingScreen = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Show Titles Under Cartridges", "Display clean game titles below each cartridge card in the library", settings.showCartridgeTitles) {
            onUpdate(settings.copy(showCartridgeTitles = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Jump Back In Picks", "Pin your two most recently played games at the start of the library", settings.showRecentShelf) {
            onUpdate(settings.copy(showRecentShelf = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("OLED Pure Black", "True #000000 dark backgrounds for OLED handheld displays", settings.oledBlack) {
            onUpdate(settings.copy(oledBlack = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("High-Contrast Borders", "Stronger outlines on cards, controls and focus rings", settings.highContrastBorders) {
            onUpdate(settings.copy(highContrastBorders = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Reduce Motion", "Calmer focus swirl and gentle cartridge transitions", settings.reduceMotion) {
            onUpdate(settings.copy(reduceMotion = it))
        }
    }
}

@Composable
private fun VideoPane(settings: AppSettings, shaders: List<ShaderProfile>, onUpdate: (AppSettings) -> Unit) {
    val c = FlipColors.current
    SettingsGroup("Display & Scaling") {
        SettingsToggleRow("Enable On-Screen Shaders", "Apply GLSL ES 3.00 visual filters (off = raw passthrough)", settings.shadersEnabled) {
            onUpdate(settings.copy(shadersEnabled = it))
        }
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Texture Filtering",
            subtitle = "Base GPU sampling filter for DS framebuffers",
            options = TextureFilterMode.entries.map { it to it.label.uppercase() },
            selected = settings.textureFilter,
            onSelect = { onUpdate(settings.copy(textureFilter = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Integer Scaling", "Scale DS screens strictly by whole pixel multiples (1×, 2×, 3×…)", settings.integerScaling) {
            onUpdate(settings.copy(integerScaling = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Keep 4:3 Aspect Ratio", "Preserve true Nintendo DS proportions (off stretches to fill)", settings.keepAspectRatio) {
            onUpdate(settings.copy(keepAspectRatio = it))
        }
    }

    if (settings.shadersEnabled && shaders.isNotEmpty()) {
        SettingsGroup("Default Shader Profile") {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                shaders.forEach { sp ->
                    SettingsSelectRow(
                        title = sp.name,
                        subtitle = "${sp.description} • ${sp.batteryImpact} battery",
                        selected = settings.defaultShaderProfile == sp.id
                    ) { onUpdate(settings.copy(defaultShaderProfile = sp.id)) }
                }
            }
        }
    }

    SettingsGroup("Performance & Speed") {
        SettingsToggleRow("Threaded 3D Rasterizer", "Offloads DS 3D polygon rendering to a dedicated CPU thread", settings.threaded3D) {
            onUpdate(settings.copy(threaded3D = it))
        }
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Frameskip Mode",
            subtitle = "Skip video copies on demanding titles to maintain full speed",
            options = FrameskipMode.entries.map { it to it.label.uppercase() },
            selected = settings.frameskipMode,
            onSelect = { onUpdate(settings.copy(frameskipMode = it)) }
        )
        if (settings.frameskipMode == FrameskipMode.MANUAL) {
            HorizontalDivider(color = c.border)
            SettingsStepperRow(
                title = "Manual Frameskip Count",
                subtitle = "Number of frames to skip between drawn frames",
                value = settings.frameskipValue,
                min = 1, max = 9,
                suffix = " frames"
            ) { onUpdate(settings.copy(frameskipValue = it)) }
        }
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Fast-Forward Max Speed",
            subtitle = "Target cap when fast-forwarding gameplay",
            options = listOf(2 to "2×", 3 to "3×", 4 to "4×", 6 to "6×", 8 to "8×", 0 to "MAX"),
            selected = settings.fastForwardSpeedCap,
            onSelect = { onUpdate(settings.copy(fastForwardSpeedCap = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Show Performance HUD", "Display live FPS and frame-time pill during gameplay", settings.showPerformanceHud) {
            onUpdate(settings.copy(showPerformanceHud = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Show Fast-Forward / Slow-Mo Badge", "Subtle on-screen indicator when speed modifier is active", settings.showFastForwardIndicator) {
            onUpdate(settings.copy(showFastForwardIndicator = it))
        }
    }
}

@Composable
private fun ScreensPane(settings: AppSettings, dualScreenDetected: Boolean, onUpdate: (AppSettings) -> Unit) {
    val c = FlipColors.current
    SettingsGroup("Single-Screen Layout Preset") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            ScreenLayoutMode.entries.forEach { mode ->
                SettingsSelectRow(
                    title = mode.label,
                    subtitle = when (mode) {
                        ScreenLayoutMode.STACKED -> "Classic vertical top & bottom arrangement"
                        ScreenLayoutMode.SIDE_BY_SIDE -> "Equal left & right screens for widescreen handhelds"
                        ScreenLayoutMode.HYBRID_TOP -> "Large primary top screen with compact touch screen beside it"
                        ScreenLayoutMode.HYBRID_BOTTOM -> "Large primary touch screen for stylus-focused titles"
                        ScreenLayoutMode.SINGLE_TOP -> "Full-screen focus on the top display"
                        ScreenLayoutMode.SINGLE_BOTTOM -> "Full-screen focus on the bottom touch display"
                        ScreenLayoutMode.BOOK_VERTICAL -> "Rotated 90° side-by-side book layout (Brain Age, Hotel Dusk)"
                    },
                    selected = settings.defaultLayout == mode
                ) { onUpdate(settings.copy(defaultLayout = mode)) }
            }
        }
    }
    SettingsGroup("Geometry & Orientation") {
        SettingsSliderRow(
            title = "Screen Gap",
            valueLabel = "${settings.screenGapDp} dp",
            value = settings.screenGapDp.toFloat(),
            range = 0f..32f
        ) { onUpdate(settings.copy(screenGapDp = it.roundToInt())) }
        HorizontalDivider(color = c.border)
        SettingsSliderRow(
            title = "Hybrid Primary Screen Ratio",
            valueLabel = "${(settings.hybridRatio * 100).roundToInt()}%",
            value = settings.hybridRatio,
            range = 0.55f..0.82f
        ) { onUpdate(settings.copy(hybridRatio = it)) }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Swap Top & Bottom by Default", "Flip screen order automatically on launch", settings.screensSwapped) {
            onUpdate(settings.copy(screensSwapped = it))
        }
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Screen Orientation",
            subtitle = "Force gameplay rotation or follow device sensor",
            options = ScreenOrientationMode.entries.map { it to it.label.uppercase() },
            selected = settings.screenOrientation,
            onSelect = { onUpdate(settings.copy(screenOrientation = it)) }
        )
    }
    SettingsGroup("Dual-Screen & External Display") {
        SettingsToggleRow(
            title = "Auto-Detect Dual-Screen Handhelds",
            subtitle = if (dualScreenDetected) "Secondary display currently detected" else "Automatically use second display when connected",
            checked = settings.dualScreenAutoDetect
        ) { onUpdate(settings.copy(dualScreenAutoDetect = it)) }
        HorizontalDivider(color = c.border)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            ExternalDisplayMode.entries.forEach { m ->
                SettingsSelectRow(m.label, m.summary, settings.externalDisplayMode == m) {
                    onUpdate(settings.copy(externalDisplayMode = m))
                }
            }
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("External Display Integer Scale", "Use pixel-perfect integer scaling on the secondary screen", settings.externalIntegerScale) {
            onUpdate(settings.copy(externalIntegerScale = it))
        }
    }
}

@Composable
private fun TouchPane(settings: AppSettings, onUpdate: (AppSettings) -> Unit) {
    val c = FlipColors.current
    SettingsGroup("On-Screen Virtual Controls") {
        SettingsToggleRow("Show On-Screen Touch Controls", "Display virtual D-Pad, ABXY, L/R, Start & Select", settings.showTouchControls) {
            onUpdate(settings.copy(showTouchControls = it))
        }
        if (settings.showTouchControls) {
            HorizontalDivider(color = c.border)
            SettingsToggleRow("Auto-Hide When Controller Detected", "Hide virtual buttons automatically whenever a gamepad or handheld is active", settings.autoHideTouchOnGamepad) {
                onUpdate(settings.copy(autoHideTouchOnGamepad = it))
            }
            HorizontalDivider(color = c.border)
            SettingsSliderRow("Touch Opacity", "${(settings.touchOpacity * 100).roundToInt()}%", settings.touchOpacity, 0.10f..1f) {
                onUpdate(settings.copy(touchOpacity = it))
            }
            HorizontalDivider(color = c.border)
            SettingsChipSelector(
                title = "Control Size",
                subtitle = "Scale of virtual D-Pad and button clusters",
                options = listOf(0.85f to "COMPACT", 1.0f to "STANDARD", 1.25f to "LARGE"),
                selected = listOf(0.85f, 1.0f, 1.25f).minByOrNull { kotlin.math.abs(it - settings.touchControlScale) } ?: 1.0f,
                onSelect = { onUpdate(settings.copy(touchControlScale = it)) }
            )
            HorizontalDivider(color = c.border)
            SettingsChipSelector(
                title = "Virtual Pad Style",
                subtitle = "Visual finish for on-screen buttons",
                options = TouchPadStyle.entries.map { it to it.label.uppercase() },
                selected = settings.touchPadStyle,
                onSelect = { onUpdate(settings.copy(touchPadStyle = it)) }
            )
            HorizontalDivider(color = c.border)
            SettingsToggleRow("Left-Handed Layout", "Swap D-Pad and ABXY clusters horizontally", settings.leftHandedTouch) {
                onUpdate(settings.copy(leftHandedTouch = it))
            }
            HorizontalDivider(color = c.border)
            SettingsToggleRow("Show Start & Select Pills", "Display bottom-center Start and Select controls", settings.showStartSelect) {
                onUpdate(settings.copy(showStartSelect = it))
            }
            HorizontalDivider(color = c.border)
            SettingsToggleRow("Show On-Screen Menu Button", "Add a subtle top-center menu icon for touch-only play", settings.showQuickMenuButton) {
                onUpdate(settings.copy(showQuickMenuButton = it))
            }
            HorizontalDivider(color = c.border)
            SettingsToggleRow("Haptic Button Feedback", "Crisp tactile vibration when pressing virtual buttons", settings.vibrationEnabled) {
                onUpdate(settings.copy(vibrationEnabled = it))
            }
        }
    }
}

@Composable
private fun ControlsPane(settings: AppSettings, onUpdate: (AppSettings) -> Unit, onOpenButtonMapping: () -> Unit) {
    val c = FlipColors.current
    SettingsGroup("Controller Mapping") {
        SettingsActionRow(
            icon = Icons.Default.Gamepad,
            title = "Button & Hotkey Mapping",
            description = "Remap DS controls (A/B/X/Y/L/R/D-Pad) and all 11 emulator hotkeys (Quick Save, Rewind, Swap, Fast Forward…)",
            onClick = onOpenButtonMapping
        )
    }
    SettingsGroup("Analog Sticks, Triggers & Hotkeys") {
        SettingsChipSelector(
            title = "Fast-Forward Hotkey Behavior",
            subtitle = "Hold button down vs press once to toggle",
            options = FastForwardMode.entries.map { it to it.label.uppercase() },
            selected = settings.fastForwardMode,
            onSelect = { onUpdate(settings.copy(fastForwardMode = it)) }
        )
        HorizontalDivider(color = c.border)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Right Analog Stick Mode", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            RightStickMode.entries.forEach { m ->
                SettingsSelectRow(m.label, m.summary, settings.rightStickMode == m) {
                    onUpdate(settings.copy(rightStickMode = m))
                }
            }
        }
        HorizontalDivider(color = c.border)
        SettingsSliderRow("Analog Stick Deadzone", "${(settings.analogDeadzone * 100).roundToInt()}%", settings.analogDeadzone, 0.05f..0.60f) {
            onUpdate(settings.copy(analogDeadzone = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Map L2 / R2 Triggers to DS L / R", "Use analog shoulder triggers alongside L1 / R1", settings.analogTriggersAsLR) {
            onUpdate(settings.copy(analogTriggersAsLR = it))
        }
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Rumble Pak Output",
            subtitle = "Where Slot-2 DS Rumble Pak pulses vibrate",
            options = RumbleDeviceMode.entries.map { it to it.label.uppercase() },
            selected = settings.rumbleDevice,
            onSelect = { onUpdate(settings.copy(rumbleDevice = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Disable Back Button During Gameplay", "Require your dedicated Menu hotkey to open the in-game popup", settings.disableBackButton) {
            onUpdate(settings.copy(disableBackButton = it))
        }
    }
}

@Composable
private fun AudioPane(settings: AppSettings, onUpdate: (AppSettings) -> Unit) {
    val c = FlipColors.current
    SettingsGroup("Sound Engine") {
        SettingsToggleRow("Enable Sound", "Master audio output toggle", settings.soundEnabled) {
            onUpdate(settings.copy(soundEnabled = it))
        }
        HorizontalDivider(color = c.border)
        SettingsSliderRow("Master Volume", "${(settings.masterVolume * 100).roundToInt()}%", settings.masterVolume, 0f..1f) {
            onUpdate(settings.copy(masterVolume = it))
        }
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Audio Interpolation",
            subtitle = "Resampling filter for DS SPU channels",
            options = INTERP_LABELS.mapIndexed { idx, label -> idx to label.uppercase() },
            selected = settings.audioInterpolation,
            onSelect = { onUpdate(settings.copy(audioInterpolation = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Audio Bit Depth",
            subtitle = "Authentic DS 10-bit DAC vs crisp 16-bit output",
            options = AudioBitDepthMode.entries.map { it to it.label },
            selected = settings.audioBitDepth,
            onSelect = { onUpdate(settings.copy(audioBitDepth = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Audio Latency Buffer",
            subtitle = "Lower = snappier response; higher = smoother on heavy scenes",
            options = AudioLatencyLevel.entries.map { it to it.label },
            selected = settings.audioLatency,
            onSelect = { onUpdate(settings.copy(audioLatency = it)) }
        )
    }
    SettingsGroup("DS Microphone") {
        SettingsChipSelector(
            title = "Default Microphone Input",
            subtitle = "Synthetic blow noise, real device microphone, or muted",
            options = listOf("blow" to "BLOW HOTKEY", "device" to "DEVICE MIC", "off" to "OFF"),
            selected = settings.defaultMicSource,
            onSelect = { onUpdate(settings.copy(defaultMicSource = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsSliderRow("Microphone Gain", "${(settings.micGain * 100).roundToInt()}%", settings.micGain, 0.25f..3.0f) {
            onUpdate(settings.copy(micGain = it))
        }
    }
}

@Composable
private fun SystemPane(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickBiosFolder: () -> Unit,
    onEditNickname: () -> Unit,
    onEditMessage: () -> Unit
) {
    val c = FlipColors.current
    SettingsGroup("Nintendo DS Firmware Identity") {
        SettingsActionRow(
            icon = Icons.Default.Badge,
            title = "Firmware Nickname",
            description = settings.playerName.ifBlank { "Player" } + " • Shown inside DS games (Animal Crossing, Mario Kart, PictoChat)",
            onClick = onEditNickname
        )
        HorizontalDivider(color = c.border)
        SettingsActionRow(
            icon = Icons.Default.ChatBubbleOutline,
            title = "Firmware Greeting Message",
            description = settings.firmwareMessage.ifBlank { "None set — tap to enter a custom DS profile message" },
            onClick = onEditMessage
        )
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "System Language",
            subtitle = "Language reported to multi-language DS cartridges",
            options = DS_FIRMWARE_LANGUAGES.mapIndexed { idx, l -> idx to l.uppercase() },
            selected = settings.firmwareLanguage,
            onSelect = { onUpdateSettings(settings.copy(firmwareLanguage = it)) }
        )
        HorizontalDivider(color = c.border)
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Favorite Firmware Color", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(DS_FIRMWARE_COLORS.getOrNull(settings.firmwareColor)?.first ?: "Light Blue", color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            for (row in DS_FIRMWARE_COLORS.indices.chunked(8)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    for (idx in row) {
                        val swatch = Color(DS_FIRMWARE_COLORS[idx].second)
                        val selected = settings.firmwareColor == idx
                        var focused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(26.dp)
                                .flipFocusOutline(focused = focused, cornerRadius = 8.dp, unfocusedColor = Color.Transparent)
                                .clip(RoundedCornerShape(8.dp))
                                .background(swatch)
                                .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else Color.Black.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                                .onFocusChanged { focused = it.isFocused }
                                .flipControllerClick(onClickLabel = DS_FIRMWARE_COLORS[idx].first) {
                                    onUpdateSettings(settings.copy(firmwareColor = idx))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = c.border)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.weight(1f)) {
                SettingsStepperRow(
                    title = "Birthday Month",
                    subtitle = MONTH_NAMES.getOrElse(settings.birthdayMonth - 1) { "Jan" },
                    value = settings.birthdayMonth,
                    min = 1, max = 12,
                    suffix = ""
                ) { onUpdateSettings(settings.copy(birthdayMonth = it)) }
            }
            Box(Modifier.weight(1f)) {
                SettingsStepperRow(
                    title = "Birthday Day",
                    subtitle = "Day of month",
                    value = settings.birthdayDay,
                    min = 1, max = 31,
                    suffix = ""
                ) { onUpdateSettings(settings.copy(birthdayDay = it)) }
            }
        }
    }

    SettingsGroup("Hardware & Real-Time Clock") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Slot-2 (GBA Slot) Accessory", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Slot2AddonType.entries.forEach { addon ->
                SettingsSelectRow(addon.label, addon.summary, settings.defaultSlot2Addon == addon) {
                    onUpdateSettings(settings.copy(defaultSlot2Addon = addon))
                }
            }
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Sync DS Clock to Device Time (RTC)", "Uses your Android device's real-time clock for time-based events", settings.useSystemRtc) {
            onUpdateSettings(settings.copy(useSystemRtc = it))
        }
        if (!settings.useSystemRtc) {
            HorizontalDivider(color = c.border)
            val offsetHrs = (settings.customRtcOffsetSeconds / 3600L).toInt()
            SettingsStepperRow(
                title = "Custom RTC Hour Offset",
                subtitle = "Shift the DS clock forward or backward relative to system time",
                value = offsetHrs,
                min = -720, max = 720,
                suffix = "h"
            ) { onUpdateSettings(settings.copy(customRtcOffsetSeconds = it * 3600L)) }
        }
    }

    SettingsGroup("BIOS, Firmware & DSi Mode (Optional)") {
        SettingsFolderRow(
            title = "System Files Folder (BIOS / Firmware / DSi NAND)",
            description = "All DS games work out of the box with built-in FreeBIOS. Optionally pick a folder with your own legally dumped files for DS Home Menu or full DSi mode.",
            value = settings.biosFolderDisplayName ?: "Using built-in FreeBIOS (no files required)",
            onPick = onPickBiosFolder
        )
        // Detected file pills
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            BiosStatusChip("BIOS9", !settings.dsBios9Path.isNullOrBlank())
            BiosStatusChip("BIOS7", !settings.dsBios7Path.isNullOrBlank())
            BiosStatusChip("FW", !settings.dsFirmwarePath.isNullOrBlank())
            BiosStatusChip("DSi9", !settings.dsiBios9Path.isNullOrBlank())
            BiosStatusChip("DSi7", !settings.dsiBios7Path.isNullOrBlank())
            BiosStatusChip("NAND", !settings.dsiNandPath.isNullOrBlank())
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Use User-Provided BIOS & Firmware", "Flip Native never ships Nintendo system files — provide your own dumps", settings.useUserBiosFirmware) {
            onUpdateSettings(settings.copy(useUserBiosFirmware = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Boot Through DS Firmware Menu", "Launch into the classic DS home screen before starting the cartridge (requires BIOS + bootable firmware)", settings.bootViaFirmware) {
            onUpdateSettings(settings.copy(bootViaFirmware = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Prefer DSi Hardware Mode", "Enable 134 MHz ARM9 & extra RAM for DSi-Enhanced games when DSi BIOS & NAND are configured", settings.preferDsiMode) {
            onUpdateSettings(settings.copy(preferDsiMode = it))
        }
    }
}

@Composable
private fun SavesPane(settings: AppSettings, onUpdate: (AppSettings) -> Unit, onPickSavesFolder: () -> Unit) {
    val c = FlipColors.current
    SettingsGroup("Save Files & States") {
        SettingsFolderRow(
            title = "External Saves Mirror Folder",
            description = "Optional user folder where .sav battery saves are synced automatically alongside internal storage.",
            value = settings.savesFolderDisplayName ?: "Default (App Storage)",
            onPick = onPickSavesFolder
        )
        HorizontalDivider(color = c.border)
        SettingsChipSelector(
            title = "Auto-Save State",
            subtitle = "Automatically snapshot your progress to the Auto-Save slot",
            options = AutosaveInterval.entries.map { it to it.label },
            selected = settings.autosaveInterval,
            onSelect = { onUpdate(settings.copy(autosaveInterval = it)) }
        )
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Auto-Load Latest State on Launch", "Jump straight back to your last auto-save when opening a game", settings.autoloadLastState) {
            onUpdate(settings.copy(autoloadLastState = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Enable Rolling Rewind Buffer", "Captures lightweight in-memory snapshots every 1.5s so you can rewind mistakes instantly", settings.rewindEnabled) {
            onUpdate(settings.copy(rewindEnabled = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Confirm Before Overwriting State", "Ask confirmation before replacing an occupied save state slot", settings.confirmStateOverwrite) {
            onUpdate(settings.copy(confirmStateOverwrite = it))
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Confirm Before Loading State", "Ask confirmation before loading a save state over live gameplay", settings.confirmStateLoad) {
            onUpdate(settings.copy(confirmStateLoad = it))
        }
    }
}

@Composable
private fun LibrarySettingsPane(
    settings: AppSettings,
    artCacheSize: String,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickRomFolder: () -> Unit,
    onScrapeAllArtwork: () -> Unit,
    onClearArtworkCache: () -> Unit
) {
    val c = FlipColors.current
    SettingsGroup("ROM Library") {
        SettingsFolderRow(
            title = "Nintendo DS Games Folder",
            description = "Folder containing your legally dumped .nds, .dsi, .srl, or .zip game files.",
            value = settings.romFolderDisplayName ?: "Not selected",
            onPick = onPickRomFolder
        )
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Scan Subfolders Recursively", "Discover games nested inside subdirectories (up to 4 levels deep)", settings.scanSubfolders) {
            onUpdateSettings(settings.copy(scanSubfolders = it))
        }
    }
    SettingsGroup("Artwork & Background Scraper") {
        SettingsToggleRow("Auto-Scrape DS Box Art & Backgrounds", "Automatically fetches high-resolution game art for cartridge covers and blurred loading backgrounds", settings.autoScrapeArtwork) {
            onUpdateSettings(settings.copy(autoScrapeArtwork = it))
        }
        HorizontalDivider(color = c.border)
        SettingsActionRow(
            icon = Icons.Default.CloudDownload,
            title = "Scrape Missing Artwork Now",
            description = "Download high-res covers & loading backgrounds for all games in your library",
            onClick = onScrapeAllArtwork
        )
        HorizontalDivider(color = c.border)
        SettingsActionRow(
            icon = Icons.Default.DeleteSweep,
            title = "Clear Artwork Cache",
            description = "Currently using $artCacheSize on device",
            onClick = onClearArtworkCache
        )
    }
}

@Composable
private fun CorePane(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onShareLogs: () -> Unit,
    onOpenSetupWizard: () -> Unit
) {
    val c = FlipColors.current
    SettingsGroup("CPU & JIT Execution") {
        SettingsToggleRow("ARM64 Native JIT Recompiler", "High-speed dynamic recompilation for smooth 60 FPS across the entire DS library", settings.jitEnabled) {
            onUpdateSettings(settings.copy(jitEnabled = it))
        }
        if (settings.jitEnabled) {
            HorizontalDivider(color = c.border)
            SettingsStepperRow("JIT Max Block Size", "Larger blocks run faster; reduce to 8–16 if a rare title has timing quirks", settings.jitMaxBlockSize, 1, 32, " ops") {
                onUpdateSettings(settings.copy(jitMaxBlockSize = it))
            }
            HorizontalDivider(color = c.border)
            SettingsToggleRow("JIT Branch Optimizations", "Inline direct static branches inside compiled blocks", settings.jitBranchOpt) {
                onUpdateSettings(settings.copy(jitBranchOpt = it))
            }
            HorizontalDivider(color = c.border)
            SettingsToggleRow("JIT Literal Optimizations", "Constant-fold PC-relative literal pool loads", settings.jitLiteralOpt) {
                onUpdateSettings(settings.copy(jitLiteralOpt = it))
            }
            HorizontalDivider(color = c.border)
            SettingsToggleRow("JIT Fast Memory", "Hardware memory-mapped fastmem table for peak performance", settings.jitFastMemory) {
                onUpdateSettings(settings.copy(jitFastMemory = it))
            }
        }
    }
    SettingsGroup("Power, Cheats & Diagnostics") {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Default Battery Profile", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            BatteryPerfMode.entries.forEach { m ->
                SettingsSelectRow(m.label, m.summary, settings.defaultBatteryMode == m) {
                    onUpdateSettings(settings.copy(defaultBatteryMode = m))
                }
            }
        }
        HorizontalDivider(color = c.border)
        SettingsToggleRow("Enable Cheats Globally", "Master switch for Action Replay cheat codes across all games", settings.cheatsEnabledGlobally) {
            onUpdateSettings(settings.copy(cheatsEnabledGlobally = it))
        }
        HorizontalDivider(color = c.border)
        SettingsActionRow(
            icon = Icons.Default.Share,
            title = "Share Diagnostic Logs",
            description = "Export app and core logs via Android share sheet",
            onClick = onShareLogs
        )
        HorizontalDivider(color = c.border)
        FocusedOutlinedButton(text = "Run First-Run Setup Wizard", modifier = Modifier.fillMaxWidth()) {
            onOpenSetupWizard()
        }
    }
}

@Composable
private fun AboutPane(
    settings: AppSettings,
    onOpenUserProfile: () -> Unit,
    onCheckForUpdates: () -> Unit
) {
    val c = FlipColors.current
    SettingsGroup("User Profile & Portable Backups") {
        SettingsActionRow(
            icon = Icons.Default.Person,
            title = "Open User Profile Studio",
            description = "Signed in as ${settings.playerName} • Customize avatar, export or import saves, states and configs",
            onClick = onOpenUserProfile
        )
    }
    SettingsGroup("Software Updates") {
        SettingsActionRow(
            icon = Icons.Default.Refresh,
            title = "Check for Updates",
            description = "Flip Native v${BuildConfig.VERSION_NAME} — check GitHub for a newer release",
            onClick = onCheckForUpdates
        )
    }
    SettingsGroup("About Flip Native") {
        Text("Flip Native v${BuildConfig.VERSION_NAME}", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Black)
        Text(
            "Controller-first Nintendo DS & DSi emulator for Android dual-screen and single-screen handhelds. Featuring an ARM64 JIT core, interactive 3D DS cartridges, automatic artwork scraping, 13 GLSL shaders, rolling rewind, 10 save-state slots, named Action Replay cheats, and full per-game configuration.",
            color = c.textMuted,
            fontSize = 11.5.sp,
            lineHeight = 16.sp
        )
        Text(
            "Licensed under GPL-3.0-or-later. Flip Native is not affiliated with Nintendo and does not include games, BIOS, firmware, or NAND files.",
            color = c.textDim,
            fontSize = 10.sp,
            lineHeight = 14.sp
        )
    }
}

@Composable
private fun BiosStatusChip(label: String, present: Boolean) {
    val c = FlipColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (present) c.primary.copy(alpha = 0.16f) else c.bg)
            .border(1.dp, if (present) c.primary.copy(alpha = 0.6f) else c.border, RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = if (present) "✓ $label" else label,
            color = if (present) c.primary else c.textDim,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black
        )
    }
}

@Composable
private fun KeyboardModalOverlay(
    placeholder: String,
    value: String,
    maxLen: Int,
    doneLabel: String,
    onChange: (String) -> Unit,
    onDone: () -> Unit
) {
    val c = FlipColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDone() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .fillMaxWidth()
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (value.isBlank()) placeholder else value,
                    color = if (value.isBlank()) c.textDim else c.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDone) {
                    Text("Done", color = c.primary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(22.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .padding(8.dp)
            ) {
                FlipKeyboard(
                    onKey = { key -> if (value.length < maxLen) onChange(value + key) },
                    onBackspace = { onChange(value.dropLast(1)) },
                    onDone = onDone,
                    doneLabel = doneLabel
                )
            }
        }
    }
}

@Composable
private fun SettingsRailTab(
    icon: ImageVector,
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        if (selected) c.primary.copy(alpha = 0.16f) else if (focused) c.surfaceElevated else Color.Transparent,
        tween(150), label = "railBg"
    )
    val fg by animateColorAsState(if (selected) c.primary else c.text, tween(150), label = "railFg")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = if (selected) c.primary.copy(alpha = 0.65f) else Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .flipControllerConfirm(onClick = onClick)
            .focusable()
            .clickable(onClickLabel = title) { onClick() }
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (selected) c.primary.copy(alpha = 0.22f) else c.surfaceElevated)
                .border(1.dp, if (selected) c.primary.copy(alpha = 0.5f) else c.border, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        }
        Text(title, color = fg, fontSize = 11.5.sp, fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (selected) Box(Modifier.size(5.dp).clip(CircleShape).background(c.primary))
    }
}

@Composable
private fun HubNavRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.surfaceElevated).border(0.5.dp, c.border, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(17.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = c.textMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textDim, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = FlipColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title.uppercase(), color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        content()
    }
}

@Composable
internal fun SettingsToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textMuted, fontSize = 10.5.sp, lineHeight = 14.5.sp)
        }
        FlipSettingsSwitch(checked = checked)
    }
}

@Composable
internal fun FlipSettingsSwitch(checked: Boolean) {
    val c = FlipColors.current
    val thumbOffset by animateDpAsState(targetValue = if (checked) 20.dp else 2.dp, label = "switchThumb")
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) c.primary else c.surfaceVariant)
            .border(1.dp, if (checked) c.primary else c.border, RoundedCornerShape(12.dp))
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(start = thumbOffset)
                .size(18.dp)
                .clip(CircleShape)
                .background(if (checked) c.onPrimary else c.textMuted)
        )
    }
}

@Composable
internal fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(valueLabel, color = c.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = c.primary, activeTrackColor = c.primary, inactiveTrackColor = c.surfaceVariant),
            modifier = Modifier
                .fillMaxWidth()
                .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                .clip(RoundedCornerShape(12.dp))
                .onFocusChanged { focused = it.isFocused }
        )
    }
}

@Composable
internal fun SettingsStepperRow(
    title: String,
    subtitle: String,
    value: Int,
    min: Int,
    max: Int,
    suffix: String,
    onChange: (Int) -> Unit
) {
    val c = FlipColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textMuted, fontSize = 10.5.sp, maxLines = 2)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepperIconBtn(Icons.Default.Remove, enabled = value > min) { onChange((value - 1).coerceAtLeast(min)) }
            Text("$value$suffix", color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.widthIn(min = 38.dp))
            StepperIconBtn(Icons.Default.Add, enabled = value < max) { onChange((value + 1).coerceAtMost(max)) }
        }
    }
}

@Composable
private fun StepperIconBtn(icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(30.dp)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 9.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(9.dp))
            .background(if (enabled) c.surfaceElevated else c.bg)
            .border(1.dp, if (focused) c.primary else c.border, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = "Adjust") { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) c.text else c.textDim, modifier = Modifier.size(15.dp))
    }
}

@Composable
internal fun <T> SettingsChipSelector(
    title: String,
    subtitle: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    val c = FlipColors.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (subtitle.isNotBlank()) Text(subtitle, color = c.textMuted, fontSize = 10.5.sp, lineHeight = 14.sp)
        val perRow = if (options.size <= 3) options.size else if (options.size == 4) 2 else 3
        for (chunk in options.chunked(perRow)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                for ((value, label) in chunk) {
                    val isSel = value == selected
                    var focused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 36.dp)
                            .flipFocusOutline(focused = focused, cornerRadius = 10.dp, unfocusedColor = if (isSel) c.primary else c.border)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSel) c.primary else c.bg)
                            .onFocusChanged { focused = it.isFocused }
                            .flipControllerClick(onClickLabel = label) { onSelect(value) }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSel) c.onPrimary else c.text,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                repeat(perRow - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun SettingsSelectRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary.copy(alpha = 0.12f) else c.bg)
            .border(1.dp, if (selected) c.primary.copy(alpha = 0.65f) else c.border, RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (selected) c.primary else c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = c.textMuted, fontSize = 10.sp, lineHeight = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = c.primary, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SettingsActionRow(icon: ImageVector, title: String, description: String, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.bg)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(c.surfaceElevated).border(0.5.dp, c.border, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(17.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(description, color = c.textMuted, fontSize = 10.5.sp, lineHeight = 14.5.sp)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingsFolderRow(title: String, description: String, value: String, onPick: () -> Unit) {
    val c = FlipColors.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(description, color = c.textMuted, fontSize = 10.5.sp, lineHeight = 14.5.sp)
        Spacer(Modifier.height(2.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                color = if (value.startsWith("Not selected")) c.textDim else c.primary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            FocusedOutlinedButton(text = "Choose", icon = Icons.Default.FolderOpen, onClick = onPick)
        }
    }
}

@Composable
private fun FocusedOutlinedButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .flipFocusOutline(focused = focused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(onClick = onClick)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ThemeTogglePill(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .heightIn(min = 46.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = if (selected) c.primary else c.border)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary else c.bg)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) c.onPrimary else c.text, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (selected) c.onPrimary else c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
