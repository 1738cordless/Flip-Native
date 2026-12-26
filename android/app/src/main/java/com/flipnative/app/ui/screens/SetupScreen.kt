package com.flipnative.app.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.model.AppSettings
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import com.flipnative.app.ui.theme.ThemePreset
import com.flipnative.app.ui.theme.paletteFor
import kotlinx.coroutines.delay

@Composable
fun SetupScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickRomFolder: () -> Unit,
    onPickSavesFolder: () -> Unit,
    onFinishSetup: () -> Unit
) {
    val c = FlipColors.current
    val firstFocus = remember { FocusRequester() }
    var ctaFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 500.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            // Minimal Dual-Screen Emblem
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .offset(x = (-6).dp)
                        .width(34.dp)
                        .height(13.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.primary)
                )
                Box(
                    modifier = Modifier
                        .offset(x = 6.dp)
                        .width(34.dp)
                        .height(13.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.primary)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "FLIP NATIVE",
                    color = c.text,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.2.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "v${BuildConfig.VERSION_NAME}  •  Nintendo DS & DSi Emulator Setup",
                    color = c.textMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }

            // 1. Appearance & Palette
            SetupCard("Appearance") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThemeChoiceCard(
                        icon = Icons.Default.DarkMode,
                        title = "Dark",
                        subtitle = "Studio Dark / OLED",
                        selected = settings.darkTheme,
                        previewBg = Color(0xFF06070B),
                        previewFg = Color(0xFFFFFFFF),
                        modifier = Modifier.weight(1f).focusRequester(firstFocus)
                    ) { onUpdateSettings(settings.copy(darkTheme = true)) }

                    ThemeChoiceCard(
                        icon = Icons.Default.LightMode,
                        title = "Light",
                        subtitle = "Crisp Daylight",
                        selected = !settings.darkTheme,
                        previewBg = Color(0xFFF6F6F8),
                        previewFg = Color(0xFF09090B),
                        modifier = Modifier.weight(1f)
                    ) { onUpdateSettings(settings.copy(darkTheme = false)) }
                }

                HorizontalDivider(color = c.border)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Colour Theme", color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        ThemePreset.entries.forEach { preset ->
                            val swatch = paletteFor(preset, settings.darkTheme).primary
                            val active = settings.themePreset == preset.id
                            var focused by remember { mutableStateOf(false) }
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .flipFocusOutline(focused = focused, cornerRadius = 13.dp, unfocusedColor = Color.Transparent)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .border(if (active) 2.5.dp else 1.dp, if (active) c.text else c.border, CircleShape)
                                    .onFocusChanged { focused = it.isFocused }
                                    .flipControllerClick(onClickLabel = preset.label) {
                                        onUpdateSettings(settings.copy(themePreset = preset.id))
                                    }
                            )
                        }
                    }
                }
            }

            // 2. Game Library & Optional External Saves
            SetupCard("Games & Saves") {
                FolderPickerRow(
                    title = "Nintendo DS Games Folder",
                    value = settings.romFolderDisplayName ?: "Pick folder with .nds, .dsi, or .zip games",
                    emptyValue = settings.romFolderDisplayName == null,
                    onPick = onPickRomFolder
                )
                HorizontalDivider(color = c.border)
                FolderPickerRow(
                    title = "External Saves Folder (Optional)",
                    value = settings.savesFolderDisplayName ?: "App storage (tap to mirror .sav files)",
                    emptyValue = settings.savesFolderDisplayName == null,
                    onPick = onPickSavesFolder
                )
            }

            // 3. Artwork & Loading Experience
            SetupCard("Cartridges & Loading Screen") {
                SetupToggleRow(
                    title = "Auto-Scrape DS Box Art & Backgrounds",
                    subtitle = "Automatically fetches official covers for 3D cartridges and loading screens",
                    checked = settings.autoScrapeArtwork
                ) { onUpdateSettings(settings.copy(autoScrapeArtwork = it)) }
                HorizontalDivider(color = c.border)
                SetupToggleRow(
                    title = "Blurred Game Loading Screen",
                    subtitle = "Displays each game's blurred artwork with its spinning 3D cartridge",
                    checked = settings.blurredLoadingScreen
                ) { onUpdateSettings(settings.copy(blurredLoadingScreen = it)) }
            }

            Button(
                onClick = onFinishSetup,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .flipFocusOutline(focused = ctaFocused, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
                    .onFocusChanged { ctaFocused = it.isFocused }
                    .flipControllerConfirm { onFinishSetup() },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary)
            ) {
                Text("GET STARTED", fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, fontSize = 13.sp)
            }

            Text(
                "D-PAD TO MOVE  •  A TO SELECT",
                color = c.textDim,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.1.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SetupCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = FlipColors.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.border, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.width(3.dp).height(10.dp).clip(RoundedCornerShape(2.dp)).background(c.primary))
            Text(title.uppercase(), color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        content()
    }
}

@Composable
private fun SetupToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onCheckedChange(!checked) }
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textMuted, fontSize = 11.sp, lineHeight = 15.sp)
        }
        FlipSwitch(checked = checked)
    }
}

@Composable
private fun FlipSwitch(checked: Boolean) {
    val c = FlipColors.current
    val thumbOffset by animateDpAsState(targetValue = if (checked) 20.dp else 2.dp, label = "setupSwitchThumb")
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
private fun FolderPickerRow(
    title: String,
    value: String,
    emptyValue: Boolean,
    onPick: () -> Unit
) {
    val c = FlipColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(value, color = if (emptyValue) c.textDim else c.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SetupChooseButton(onClick = onPick)
    }
}

@Composable
private fun SetupChooseButton(onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .heightIn(min = 40.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 12.dp, unfocusedColor = Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm { onClick() },
        border = BorderStroke(1.dp, if (focused) c.primary else c.border),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.surfaceElevated, contentColor = c.text),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text("Choose", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ThemeChoiceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    previewBg: Color,
    previewFg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "themeCardScale"
    )
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .heightIn(min = 114.dp)
            .scale(scale)
            .flipFocusOutline(focused = focused, cornerRadius = 16.dp, unfocusedColor = if (selected) c.primary else c.border)
            .clip(shape)
            .background(previewBg)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = "Select $title theme") { onClick() }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(previewFg.copy(alpha = 0.08f))
                .border(1.dp, previewFg.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = previewFg, modifier = Modifier.size(18.dp))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = previewFg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(subtitle, color = previewFg.copy(alpha = 0.68f), fontSize = 10.sp, textAlign = TextAlign.Center)
        }
        Box(
            modifier = Modifier
                .height(18.dp)
                .clip(RoundedCornerShape(50))
                .background(if (selected) previewFg else Color.Transparent)
                .border(1.dp, previewFg.copy(alpha = if (selected) 1f else 0.22f), RoundedCornerShape(50))
                .padding(horizontal = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (selected) "ACTIVE" else "SELECT",
                color = if (selected) previewBg else previewFg.copy(alpha = 0.72f),
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp
            )
        }
    }
}
