package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.FastForwardMode
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors

private enum class SettingsHubSection(val title: String, val subtitle: String, val icon: ImageVector) {
    PROFILE("User Profile", "Picture, username, export & import user", Icons.Default.Person),
    APPEARANCE("Appearance", "Light / dark theme", Icons.Default.DarkMode),
    LIBRARY("Library", "Build a Library & game tools", Icons.Default.LibraryAdd),
    CONTROLS("Controller & Input", "Touch controls, opacity, fast-forward, button mapping", Icons.Default.Gamepad),
    STORAGE("Storage & Folders", "ROMs, builds, saves & DSi files", Icons.Default.Storage),
    SYSTEM("System & Display", "Dual-screen detection & setup", Icons.Default.Settings),
    ABOUT("About", "Version & app information", Icons.Default.Info)
}

private data class SettingsSearchHit(val section: SettingsHubSection, val title: String, val subtitle: String)

@Composable
fun SettingsScreen(
    settings: AppSettings,
    dualScreenDetected: Boolean,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickRomFolder: () -> Unit,
    onPickBuildsFolder: () -> Unit,
    onPickSavesFolder: () -> Unit,
    onPickUnifiedFolder: () -> Unit,
    onPickDsiFolder: () -> Unit,
    onOpenSetupWizard: () -> Unit,
    onOpenBuildLibrary: () -> Unit,
    onOpenButtonMapping: () -> Unit,
    onOpenUserProfile: () -> Unit,
    onCheckForUpdates: () -> Unit = {}
) {
    val c = FlipColors.current
    var section by remember { mutableStateOf(SettingsHubSection.APPEARANCE) }
    var search by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var hasOpenedSearch by remember { mutableStateOf(false) }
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
    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            hasOpenedSearch = true
        } else if (hasOpenedSearch) {
            kotlinx.coroutines.delay(80)
            runCatching { if (search.isNotBlank()) searchFocus.requestFocus() else focusRail(section) }
        }
    }

    BackHandler(enabled = searchOpen) { searchOpen = false }
    BackHandler(enabled = !searchOpen && search.isNotBlank()) { search = "" }

    val searchHits = remember(search) {
        if (search.isBlank()) emptyList()
        else {
            val entries = listOf(
                SettingsSearchHit(SettingsHubSection.PROFILE, "Username & profile picture", "Edit your user profile"),
                SettingsSearchHit(SettingsHubSection.PROFILE, "Export User", "Backup saves, states and configs"),
                SettingsSearchHit(SettingsHubSection.PROFILE, "Import User", "Restore a user backup"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "Dark Theme", "Switch between dark and light"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "Colour Presets", "Monochrome, Ice Blue, Midnight, Aurora, Ember, Orchid"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "OLED Pure Black", "True black backgrounds for OLED panels"),
                SettingsSearchHit(SettingsHubSection.APPEARANCE, "Reduce Motion", "Calmer focus swirl and cartridge animation"),
                SettingsSearchHit(SettingsHubSection.LIBRARY, "Build a Library", "Compile native builds in one pass"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Hide All Touch Controls", "Never show on-screen buttons"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Touch Opacity", "Transparency of on-screen buttons"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Auto-Hide Touch on Gamepad", "Hide controls when a gamepad is connected"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Fast Forward Mode", "Hold or toggle fast-forward hotkey"),
                SettingsSearchHit(SettingsHubSection.CONTROLS, "Button Mapping", "Remap app hotkeys"),
                SettingsSearchHit(SettingsHubSection.STORAGE, "ROMs Folder", "Where your .nds games live"),
                SettingsSearchHit(SettingsHubSection.STORAGE, "Builds Folder", "Where native builds are stored"),
                SettingsSearchHit(SettingsHubSection.STORAGE, "Saves Folder", "Where .sav and states are stored"),
                SettingsSearchHit(SettingsHubSection.STORAGE, "DSi Folder", "DSi BIOS, firmware and NAND"),
                SettingsSearchHit(SettingsHubSection.SYSTEM, "Dual-Screen Detection", "Detect handheld second displays"),
                SettingsSearchHit(SettingsHubSection.SYSTEM, "Static Core (Experimental)", "Experimental static ARM64 block compilation with JIT fallback"),
                SettingsSearchHit(SettingsHubSection.SYSTEM, "Run Setup Page Again", "Replay first-run setup")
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
            // Left rail: every settings tab lives here, top to bottom
            Column(
                modifier = Modifier
                    .width(214.dp)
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
                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(c.primary), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Tune, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(13.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SETTINGS", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                        Text("Flip Native v${BuildConfig.VERSION_NAME}", color = c.textDim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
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

            // Right pane: the active tab's options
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
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(c.surfaceElevated).border(1.dp, c.border, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                        Icon(section.icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(17.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (search.isNotBlank()) "Search Results" else section.title, color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Black)
                        Text(
                            if (search.isNotBlank()) "\"${search}\" • ${searchHits.size} match${if (searchHits.size == 1) "" else "es"}"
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
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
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
                      Crossfade(targetState = section, animationSpec = tween(180), label = "settingsSectionPane") { active ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when (active) {
                                SettingsHubSection.PROFILE -> SettingsGroup("User Profile") {
                                    SettingsActionRow(
                                        icon = Icons.Default.Person,
                                        title = "Open User Profile",
                                        description = "Change your profile picture and username, export or import your user with saves and per-game configs",
                                        onClick = onOpenUserProfile
                                    )
                                }

                                SettingsHubSection.APPEARANCE -> {
                                    SettingsGroup("Theme") {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                            ThemeTogglePill("Dark", Icons.Default.DarkMode, settings.darkTheme, Modifier.weight(1f)) {
                                                onUpdateSettings(settings.copy(darkTheme = true))
                                            }
                                            ThemeTogglePill("Light", Icons.Default.LightMode, !settings.darkTheme, Modifier.weight(1f)) {
                                                onUpdateSettings(settings.copy(darkTheme = false))
                                            }
                                        }
                                    }
                                    SettingsGroup("Colour Presets") {
                                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                            val presets = com.flipnative.app.ui.theme.ThemePreset.entries
                                            for (rowPresets in presets.chunked(2)) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
                                                    for (preset in rowPresets) {
                                                        val selected = com.flipnative.app.ui.theme.ThemePreset.fromId(settings.themePreset) == preset
                                                        val preview = com.flipnative.app.ui.theme.paletteFor(preset, settings.darkTheme, settings.highContrastBorders, settings.oledBlack)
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
                                                                    onUpdateSettings(settings.copy(themePreset = preset.id))
                                                                }
                                                                 .padding(10.dp),
                                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            // Miniature interface preview built from the real palette
                                                            Column(
                                                                modifier = Modifier
                                                                    .fillMaxWidth()
                                                                    .height(76.dp)
                                                                    .clip(RoundedCornerShape(11.dp))
                                                                    .background(preview.bg)
                                                                    .border(1.dp, preview.border, RoundedCornerShape(11.dp))
                                                                    .padding(8.dp),
                                                                verticalArrangement = Arrangement.spacedBy(5.dp)
                                                            ) {
                                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                                    Box(Modifier.size(16.dp).clip(RoundedCornerShape(5.dp)).background(preview.primary))
                                                                    Box(Modifier.height(5.dp).weight(1f).clip(RoundedCornerShape(3.dp)).background(preview.text.copy(alpha = 0.85f)))
                                                                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(preview.surfaceElevated).border(1.dp, preview.border, RoundedCornerShape(3.dp)))
                                                                }
                                                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                                    Column(
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .height(36.dp)
                                                                            .clip(RoundedCornerShape(8.dp))
                                                                            .background(preview.surface)
                                                                            .border(1.dp, preview.border, RoundedCornerShape(8.dp))
                                                                            .padding(5.dp),
                                                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                                                    ) {
                                                                        Box(Modifier.height(4.dp).fillMaxWidth(0.7f).clip(RoundedCornerShape(2.dp)).background(preview.text.copy(alpha = 0.75f)))
                                                                        Box(Modifier.height(3.dp).fillMaxWidth(0.45f).clip(RoundedCornerShape(2.dp)).background(preview.textMuted.copy(alpha = 0.7f)))
                                                                    }
                                                                    Column(
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .height(36.dp)
                                                                            .clip(RoundedCornerShape(8.dp))
                                                                            .background(preview.surfaceElevated)
                                                                            .border(1.dp, preview.border, RoundedCornerShape(8.dp))
                                                                            .padding(5.dp),
                                                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                                                    ) {
                                                                        Box(Modifier.height(4.dp).fillMaxWidth(0.55f).clip(RoundedCornerShape(2.dp)).background(preview.text.copy(alpha = 0.75f)))
                                                                        Box(Modifier.height(12.dp).fillMaxWidth(0.8f).clip(RoundedCornerShape(4.dp)).background(preview.primary))
                                                                    }
                                                                }
                                                            }
                                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                                Column(modifier = Modifier.weight(1f)) {
                                                                    Text(preset.label, color = preview.text, fontSize = 12.5.sp, fontWeight = FontWeight.Black)
                                                                    Text(preset.blurb, color = preview.textMuted, fontSize = 9.5.sp, lineHeight = 12.5.sp, maxLines = 2)
                                                                }
                                                                if (selected) {
                                                                    Icon(Icons.Default.Check, contentDescription = "Active theme", tint = preview.primary, modifier = Modifier.size(15.dp))
                                                                }
                                                            }
                                                        }
                                                    }
                                                    if (rowPresets.size == 1) {
                                                        Spacer(Modifier.weight(1f))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    SettingsGroup("Interface polish") {
                                        SettingsToggleRow(
                                            title = "OLED Pure Black",
                                            subtitle = "Deepens dark backgrounds to true black for OLED panels",
                                            checked = settings.oledBlack
                                        ) { onUpdateSettings(settings.copy(oledBlack = it)) }
                                        HorizontalDivider(color = c.border)
                                        SettingsToggleRow(
                                            title = "High-Contrast Borders",
                                            subtitle = "Stronger outlines on cards, fields and focus rings",
                                            checked = settings.highContrastBorders
                                        ) { onUpdateSettings(settings.copy(highContrastBorders = it)) }
                                        HorizontalDivider(color = c.border)
                                        SettingsToggleRow(
                                            title = "Reduce Motion",
                                            subtitle = "Calms the focus swirl and 3D cartridge animation",
                                            checked = settings.reduceMotion
                                        ) { onUpdateSettings(settings.copy(reduceMotion = it)) }
                                        HorizontalDivider(color = c.border)
                                        SettingsToggleRow(
                                            title = "Jump Back In Picks",
                                            subtitle = "Pin your two most recent games first with a continue icon",
                                            checked = settings.showRecentShelf
                                        ) { onUpdateSettings(settings.copy(showRecentShelf = it)) }
                                    }
                                }

                                SettingsHubSection.LIBRARY -> SettingsGroup("Library") {
                                    SettingsActionRow(
                                        icon = Icons.Default.LibraryAdd,
                                        title = "Build a Library",
                                        description = "Multi-select games, compile native builds in one pass, and choose per-game which .nds files to keep or remove",
                                        onClick = onOpenBuildLibrary
                                    )
                                }

                                SettingsHubSection.CONTROLS -> {
                                    SettingsGroup("Touch & Controller") {
                                        SettingsToggleRow(
                                            title = "Hide All Touch Controls",
                                            subtitle = "Never show on-screen buttons in any game",
                                            checked = !settings.showTouchControls
                                        ) { hide -> onUpdateSettings(settings.copy(showTouchControls = !hide)) }

                                        if (settings.showTouchControls) {
                                            HorizontalDivider(color = c.border)
                                            SettingsToggleRow(
                                                title = "Auto-Hide Touch on Gamepad Detection",
                                                subtitle = "Hide on-screen controls whenever Flip Native recognizes a controller or handheld",
                                                checked = settings.autoHideTouchOnGamepad
                                            ) { onUpdateSettings(settings.copy(autoHideTouchOnGamepad = it)) }
                                            HorizontalDivider(color = c.border)
                                            var sliderFocused by remember { mutableStateOf(false) }
                                            Column(modifier = Modifier.fillMaxWidth()) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text("Touch Opacity", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                    Text("${(settings.touchOpacity * 100).toInt()}%", color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                }
                                                Slider(
                                                    value = settings.touchOpacity,
                                                    onValueChange = { onUpdateSettings(settings.copy(touchOpacity = it)) },
                                                    valueRange = 0f..1f,
                                                    colors = SliderDefaults.colors(
                                                        thumbColor = c.primary,
                                                        activeTrackColor = c.primary,
                                                        inactiveTrackColor = c.surfaceVariant
                                                    ),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .flipFocusOutline(focused = sliderFocused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .onFocusChanged { sliderFocused = it.isFocused }
                                                )
                                            }
                                            HorizontalDivider(color = c.border)
                                            SettingsToggleRow(
                                                title = "Left-Handed Touch Controls",
                                                subtitle = "Swap the D-pad and ABXY clusters",
                                                checked = settings.leftHandedTouch
                                            ) { onUpdateSettings(settings.copy(leftHandedTouch = it)) }
                                            HorizontalDivider(color = c.border)
                                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("Touch Control Size", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                    listOf(0.85f to "COMPACT", 1.0f to "STANDARD", 1.25f to "LARGE").forEach { (scaleValue, label) ->
                                                        FastForwardChoice(
                                                            title = label,
                                                            subtitle = "${(scaleValue * 100).toInt()}%",
                                                            selected = kotlin.math.abs(settings.touchControlScale - scaleValue) < 0.02f,
                                                            modifier = Modifier.weight(1f)
                                                        ) { onUpdateSettings(settings.copy(touchControlScale = scaleValue)) }
                                                    }
                                                }
                                            }
                                        }
                                        HorizontalDivider(color = c.border)
                                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("Fast Forward Mode", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "Hold: fast-forward only while the hotkey is held down. Toggle: press once to start, press again to stop.",
                                                color = c.textMuted,
                                                fontSize = 11.sp,
                                                lineHeight = 15.sp
                                            )
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                FastForwardChoice(
                                                    title = "HOLD",
                                                    subtitle = "While button is held",
                                                    selected = settings.fastForwardMode == FastForwardMode.HOLD,
                                                    modifier = Modifier.weight(1f)
                                                ) { onUpdateSettings(settings.copy(fastForwardMode = FastForwardMode.HOLD)) }
                                                FastForwardChoice(
                                                    title = "TOGGLE",
                                                    subtitle = "Press to switch on / off",
                                                    selected = settings.fastForwardMode == FastForwardMode.TOGGLE,
                                                    modifier = Modifier.weight(1f)
                                                ) { onUpdateSettings(settings.copy(fastForwardMode = FastForwardMode.TOGGLE)) }
                                            }
                                        }
                                        HorizontalDivider(color = c.border)
                                        SettingsActionRow(
                                            icon = Icons.Default.Build,
                                            title = "Button Mapping",
                                            description = "Remap every in-game hotkey to any controller button",
                                            onClick = onOpenButtonMapping
                                        )
                                    }
                                }

                                SettingsHubSection.STORAGE -> SettingsGroup("Storage & Folders") {
                                    SettingsFolderRow(
                                        title = "ROMs Folder",
                                        description = "Choose the folder where your legally obtained ROM files (.nds) are stored.",
                                        value = settings.romFolderDisplayName ?: "Not selected",
                                        onPick = onPickRomFolder
                                    )
                                    HorizontalDivider(color = c.border)
                                    SettingsToggleRow(
                                        title = "Use Same Folder for Builds & Saves",
                                        subtitle = if (settings.sameFolderForBuildsAndSaves) "Builds and saves stored together" else "Separate folders for Builds and Saves",
                                        checked = settings.sameFolderForBuildsAndSaves
                                    ) { same ->
                                        val updated = if (same && settings.buildsFolderUri != null) {
                                            settings.copy(
                                                sameFolderForBuildsAndSaves = true,
                                                savesFolderUri = settings.buildsFolderUri,
                                                savesFolderDisplayName = settings.buildsFolderDisplayName
                                            )
                                        } else settings.copy(sameFolderForBuildsAndSaves = same)
                                        onUpdateSettings(updated)
                                    }
                                    if (settings.sameFolderForBuildsAndSaves) {
                                        SettingsFolderRow(
                                            title = "Builds & Saves Folder",
                                            description = "Where compiled native builds and .sav save files are stored together.",
                                            value = settings.buildsFolderDisplayName ?: "Default (App Storage)",
                                            onPick = onPickUnifiedFolder
                                        )
                                    } else {
                                        SettingsFolderRow(
                                            title = "Builds Folder",
                                            description = "Where compiled native builds are stored.",
                                            value = settings.buildsFolderDisplayName ?: "Default (App Storage)",
                                            onPick = onPickBuildsFolder
                                        )
                                        HorizontalDivider(color = c.border)
                                        SettingsFolderRow(
                                            title = "Saves Folder",
                                            description = "Where .sav battery save files are kept.",
                                            value = settings.savesFolderDisplayName ?: "Default (App Storage)",
                                            onPick = onPickSavesFolder
                                        )
                                    }
                                    HorizontalDivider(color = c.border)
                                    SettingsFolderRow(
                                        title = "DSi Folder",
                                        description = "Folder containing your legally dumped DSi BIOS, firmware, and NAND files.",
                                        value = settings.dsiFolderDisplayName ?: "Not selected",
                                        onPick = onPickDsiFolder
                                    )
                                }

                                SettingsHubSection.SYSTEM -> {
                                    SettingsGroup("System & Display") {
                                        SettingsToggleRow(
                                            title = "Auto-Detect Dual-Screen Handhelds",
                                            subtitle = if (dualScreenDetected) "Secondary display detected" else "Single-screen mode active",
                                            checked = settings.dualScreenAutoDetect
                                        ) { onUpdateSettings(settings.copy(dualScreenAutoDetect = it)) }
                                        HorizontalDivider(color = c.border)
                                        SettingsToggleRow(
                                            title = "Use User-Provided BIOS & Firmware",
                                            subtitle = "Off: FreeBIOS + built-in firmware. On: use your own legally dumped BIOS/firmware files from your DSi folder. Flip Native never ships Nintendo BIOS, firmware or NAND files — you must provide your own.",
                                            checked = settings.useUserBiosFirmware
                                        ) { onUpdateSettings(settings.copy(useUserBiosFirmware = it)) }
                                        HorizontalDivider(color = c.border)
                                        FocusedOutlinedButton(
                                            text = "Run Setup Page Again",
                                            modifier = Modifier.fillMaxWidth()
                                        ) { onOpenSetupWizard() }
                                    }
                                    SettingsGroup("Experimental") {
                                        SettingsToggleRow(
                                            title = "Static Core (Experimental)",
                                            subtitle = "Compiles supported ARM/Thumb basic blocks to native ARM64 with per-instruction cycle accounting, IRQ/halt/exception checkpoints and a self-modifying-code-safe block cache, falling back to the existing ARM64 JIT for unsupported or non-executable code. Experimental and unverified on-device — may affect timing and stability.",
                                            checked = settings.staticCoreExperimental
                                        ) { onUpdateSettings(settings.copy(staticCoreExperimental = it)) }
                                        if (settings.staticCoreExperimental) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(11.dp))
                                                    .background(c.danger.copy(alpha = 0.10f))
                                                    .border(1.dp, c.danger.copy(alpha = 0.55f), RoundedCornerShape(11.dp))
                                                    .padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    "EXPERIMENTAL STATIC CORE IS ON",
                                                    color = c.danger,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Black,
                                                    letterSpacing = 0.6.sp
                                                )
                                                Text(
                                                    "Verified ARM/Thumb blocks run as native ARM64 with automatic JIT fallback; this is not full static recompilation and on-device behavior is not verified by automated tests. If you see glitches, timing or audio problems, save-state issues or crashes, turn it off to return to the normal ARM64 JIT immediately. The default is off.",
                                                    color = c.text,
                                                    fontSize = 11.sp,
                                                    lineHeight = 15.sp
                                                )
                                                FocusedOutlinedButton(
                                                    text = "Disable Static Core (return to ARM64 JIT)",
                                                    icon = Icons.Default.Close,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) { onUpdateSettings(settings.copy(staticCoreExperimental = false)) }
                                            }
                                        }
                                    }
                                }

                                SettingsHubSection.ABOUT -> {
                                    SettingsGroup("Software Update") {
                                        SettingsActionRow(
                                            icon = Icons.Default.Refresh,
                                            title = "Check for Updates",
                                            description = "You are on Flip Native v${BuildConfig.VERSION_NAME} — tap to check GitHub for a newer release",
                                            onClick = onCheckForUpdates
                                        )
                                    }
                                    SettingsGroup("About") {
                                        Text("Flip Native v${BuildConfig.VERSION_NAME}", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        Text(
                                            "Native Nintendo DS / DSi player for Android with an ARM64 JIT core, per-game profiles, native build compiler, save states, shaders and full controller navigation.",
                                            color = c.textMuted,
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }
                }
                            Spacer(Modifier.height(24.dp))
                        }
                      }
                    }
                }
            }
        }

        // Floating keyboard overlay for settings search
        AnimatedVisibility(visible = searchOpen, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB0000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { searchOpen = false },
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
                            .height(50.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                            .padding(start = 14.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (search.isBlank()) "Search settings..." else search,
                            color = if (search.isBlank()) c.textDim else c.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { searchOpen = false }) {
                            Text("Done", color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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
                            onKey = { key -> if (search.length < 32) search += key },
                            onBackspace = { search = search.dropLast(1) },
                            onDone = { searchOpen = false },
                            doneLabel = "SEARCH"
                        )
                    }
                }
            }
        }
    }
    }

private fun noteSearchActive(open: Boolean): Boolean = open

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
    val bg by androidx.compose.animation.animateColorAsState(
        if (selected) c.primary.copy(alpha = 0.16f) else if (focused) c.surfaceElevated else Color.Transparent,
        tween(170), label = "railTabBg"
    )
    val fg by androidx.compose.animation.animateColorAsState(
        if (selected) c.primary else c.text,
        tween(170), label = "railTabFg"
    )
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
                .size(23.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (selected) c.primary.copy(alpha = 0.22f) else c.surfaceElevated)
                .border(1.dp, if (selected) c.primary.copy(alpha = 0.5f) else c.border, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        }
        Text(title, color = fg, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (selected) {
            Box(Modifier.size(5.dp).clip(RoundedCornerShape(2.5.dp)).background(c.primary))
        }
    }
}

@Composable
private fun HubNavRow(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(14.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.surfaceElevated)
                .border(0.5.dp, c.border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = c.text, modifier = Modifier.size(18.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = c.textMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textDim, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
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
private fun SettingsToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = if (checked) "Turn off $title" else "Turn on $title") { onChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textMuted, fontSize = 11.sp, lineHeight = 15.sp)
        }
        FlipSwitch(checked = checked)
    }
}

@Composable
private fun FlipSwitch(checked: Boolean) {
    val c = FlipColors.current
    val thumbOffset by animateDpAsState(targetValue = if (checked) 20.dp else 2.dp, label = "flipSwitchThumb")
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
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(c.surfaceElevated)
                .border(0.5.dp, c.border, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = c.text, modifier = Modifier.size(17.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(description, color = c.textMuted, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingsFolderRow(title: String, description: String, value: String, onPick: () -> Unit) {
    val c = FlipColors.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(description, color = c.textMuted, fontSize = 11.sp, lineHeight = 15.sp)
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value,
                color = if (value.startsWith("Not selected")) c.textDim else c.textMuted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            FocusedOutlinedButton(text = "Change", icon = Icons.Default.FolderOpen, onClick = onPick)
        }
    }
}

@Composable
private fun FocusedOutlinedButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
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
private fun ThemeTogglePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = if (selected) c.primary else c.border)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary else c.bg)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) c.onPrimary else c.text, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = if (selected) c.onPrimary else c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun FastForwardChoice(
    title: String,
    subtitle: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = if (selected) c.primary else c.border)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary else c.bg)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = "Set fast forward to $title") { onClick() }
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(title, color = if (selected) c.onPrimary else c.text, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
        Text(subtitle, color = if (selected) c.onPrimary else c.textMuted, fontSize = 10.sp, lineHeight = 13.sp)
    }
}
