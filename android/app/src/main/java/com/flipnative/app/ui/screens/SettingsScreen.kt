package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.model.AppSettings
import com.flipnative.app.model.FastForwardMode
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import kotlinx.coroutines.launch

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
    onOpenButtonMapping: () -> Unit
) {
    val c = FlipColors.current
    var editingName by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf(settings.playerName) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    BackHandler(enabled = editingName) {
        editingName = false
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Appearance (live Light / Dark switcher)
            SettingsGroup("Appearance") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ThemeTogglePill("Dark", Icons.Default.DarkMode, settings.darkTheme, Modifier.weight(1f)) {
                        onUpdateSettings(settings.copy(darkTheme = true))
                    }
                    ThemeTogglePill("Light", Icons.Default.LightMode, !settings.darkTheme, Modifier.weight(1f)) {
                        onUpdateSettings(settings.copy(darkTheme = false))
                    }
                }
            }

            // Player Profile — custom on-screen keyboard, never the system IME
            SettingsGroup("Player Profile") {
                var nameRowFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .flipFocusOutline(focused = nameRowFocused, cornerRadius = 12.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.bg)
                        .onFocusChanged { nameRowFocused = it.isFocused }
                        .focusable()
                        .clickable(onClickLabel = "Edit DS system name") {
                            draftName = settings.playerName
                            editingName = true
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("DS System Name", color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            settings.playerName.ifBlank { "Player" },
                            color = c.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Shown in games that read the DS nickname",
                            color = c.textMuted,
                            fontSize = 11.sp
                        )
                    }
                    Icon(Icons.Default.Edit, contentDescription = "Edit Name", tint = c.textMuted, modifier = Modifier.size(16.dp))
                }
            }

            // Library Tools
            SettingsGroup("Library") {
                SettingsActionRow(
                    icon = Icons.Default.LibraryAdd,
                    title = "Build a Library",
                    description = "Multi-select games, compile native builds in one pass, and choose per-game which .nds files to keep or remove",
                    onClick = onOpenBuildLibrary
                )
            }

            // Controller, Touch, and Button Mapping
            SettingsGroup("Controller & Input") {
                SettingsToggleRow(
                    title = "Hide All Touch Controls",
                    subtitle = "Never show on-screen buttons in any game",
                    checked = !settings.showTouchControls
                ) { hide -> onUpdateSettings(settings.copy(showTouchControls = !hide)) }

                // Touch-specific options disappear entirely when touch controls are hidden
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
                            Text(
                                "${(settings.touchOpacity * 100).toInt()}%",
                                color = c.textMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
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
                }

                HorizontalDivider(color = c.border)

                SettingsToggleRow(
                    title = "Auto-Detect Dual-Screen Handhelds",
                    subtitle = if (dualScreenDetected) "Secondary display detected" else "Single-screen mode active",
                    checked = settings.dualScreenAutoDetect
                ) { onUpdateSettings(settings.copy(dualScreenAutoDetect = it)) }

                HorizontalDivider(color = c.border)

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Fast Forward Mode", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Hold: fast-forward only while the hotkey is held down. Toggle: press once to start, press again to stop.",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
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

            // Storage & Folders
            SettingsGroup("Storage & Folders") {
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
                    } else {
                        settings.copy(sameFolderForBuildsAndSaves = same)
                    }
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

                HorizontalDivider(color = c.border)

                FocusedOutlinedButton(
                    text = "Run Setup Page Again",
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                scope.launch {
                                    scrollState.animateScrollTo(scrollState.maxValue)
                                }
                            }
                        }
                ) { onOpenSetupWizard() }
            }

            Text(
                text = "Flip Native v${BuildConfig.VERSION_NAME}",
                color = c.textDim,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 2.dp, bottom = 72.dp)
            )
        }

        // Floating keyboard overlay for the DS system name: hovering input bar + keyboard
        AnimatedVisibility(
            visible = editingName,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(130))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB0000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { editingName = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                AnimatedVisibility(
                    visible = editingName,
                    enter = slideInVertically(animationSpec = tween(220)) { it / 3 } + fadeIn(tween(180)),
                    exit = slideOutVertically(animationSpec = tween(150)) { it / 4 } + fadeOut(tween(120))
                ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Hovering input bar above the keyboard
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(start = 14.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "DS SYSTEM NAME",
                                color = c.textDim,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                draftName.ifBlank { "Player" },
                                color = if (draftName.isBlank()) c.textDim else c.text,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            "${draftName.length}/10",
                            color = c.textDim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = { editingName = false }) {
                            Text("Cancel", color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Keyboard panel
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong, RoundedCornerShape(22.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(8.dp)
                    ) {
                        FlipKeyboard(
                            onKey = { key ->
                                if (draftName.length < 10) {
                                    draftName = (draftName + key).take(10)
                                }
                            },
                            onBackspace = { draftName = draftName.dropLast(1) },
                            onDone = {
                                onUpdateSettings(settings.copy(playerName = draftName.ifBlank { "Player" }))
                                editingName = false
                            },
                            doneLabel = "SAVE"
                        )
                    }
                }
                }
            }
        }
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
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClickLabel = if (checked) "Turn off $title" else "Turn on $title") { onChange(!checked) }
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

/** Clean monochrome switch used inside fully focusable rows. */
@Composable
private fun FlipSwitch(checked: Boolean) {
    val c = FlipColors.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        label = "flipSwitchThumb"
    )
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
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.bg)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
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
            Spacer(Modifier.height(1.dp))
            Text(description, color = c.textMuted, fontSize = 11.sp, lineHeight = 15.sp)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = c.textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingsFolderRow(
    title: String,
    description: String,
    value: String,
    onPick: () -> Unit
) {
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
            FocusedOutlinedButton(
                text = "Change",
                icon = Icons.Default.FolderOpen,
                onClick = onPick
            )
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
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 11.dp,
                unfocusedColor = if (selected) c.primary else c.border
            )
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary else c.bg)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(vertical = 10.dp),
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
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 11.dp,
                unfocusedColor = if (selected) c.primary else c.border
            )
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) c.primary else c.bg)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClickLabel = "Set fast forward to $title") { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            title,
            color = if (selected) c.onPrimary else c.text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.6.sp
        )
        Text(
            subtitle,
            color = if (selected) c.onPrimary.copy(alpha = 0.7f) else c.textMuted,
            fontSize = 9.5.sp,
            lineHeight = 12.sp
        )
    }
}
