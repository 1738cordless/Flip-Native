package com.flipnative.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.model.AppSettings
import com.flipnative.app.ui.theme.FlipColors

@Composable
fun SetupScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickRomFolder: () -> Unit,
    onPickBuildsFolder: () -> Unit,
    onPickSavesFolder: () -> Unit,
    onPickUnifiedFolder: () -> Unit,
    onFinishSetup: () -> Unit
) {
    val c = FlipColors.current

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
                .widthIn(max = 480.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Minimal Geometric Mark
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
                    "v${BuildConfig.VERSION_NAME} • Setup your theme and storage folders",
                    color = c.textMuted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }

            // 1. Theme Picker (Dark vs Light)
            SetupCard("Appearance") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    ThemeChoiceCard(
                        icon = Icons.Default.DarkMode,
                        title = "Dark",
                        subtitle = "Pure OLED Black",
                        selected = settings.darkTheme,
                        previewBg = Color(0xFF000000),
                        previewFg = Color(0xFFFFFFFF),
                        modifier = Modifier.weight(1f)
                    ) { onUpdateSettings(settings.copy(darkTheme = true)) }

                    ThemeChoiceCard(
                        icon = Icons.Default.LightMode,
                        title = "Light",
                        subtitle = "Crisp White",
                        selected = !settings.darkTheme,
                        previewBg = Color(0xFFF6F6F7),
                        previewFg = Color(0xFF09090B),
                        modifier = Modifier.weight(1f)
                    ) { onUpdateSettings(settings.copy(darkTheme = false)) }
                }
            }

            // 2. Storage Locations (ROMs, Builds, Saves, & Same-Folder Toggle)
            SetupCard("Storage & Folders") {
                FolderPickerRow(
                    title = "Games (.nds) Folder",
                    value = settings.romFolderDisplayName ?: "Not selected yet",
                    onPick = onPickRomFolder
                )

                HorizontalDivider(color = c.border)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Use Same Folder for Builds & Saves", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (settings.sameFolderForBuildsAndSaves) "Builds and saves stay together in one folder"
                            else "Choose separate folders for Builds and Saves",
                            color = c.textMuted,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = settings.sameFolderForBuildsAndSaves,
                        onCheckedChange = { same ->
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
                    )
                }

                HorizontalDivider(color = c.border)

                AnimatedVisibility(visible = settings.sameFolderForBuildsAndSaves) {
                    FolderPickerRow(
                        title = "Builds & Saves Folder",
                        value = settings.buildsFolderDisplayName ?: "Default (FlipNative/Builds & Saves)",
                        onPick = onPickUnifiedFolder
                    )
                }

                AnimatedVisibility(visible = !settings.sameFolderForBuildsAndSaves) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FolderPickerRow(
                            title = "Builds Folder",
                            value = settings.buildsFolderDisplayName ?: "Default (FlipNative/Builds)",
                            onPick = onPickBuildsFolder
                        )
                        HorizontalDivider(color = c.border)
                        FolderPickerRow(
                            title = "Saves Folder",
                            value = settings.savesFolderDisplayName ?: "Default (FlipNative/Saves)",
                            onPick = onPickSavesFolder
                        )
                    }
                }
            }

            // 3. Launch Style
            SetupCard("Launch Behavior") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        Text("Always Launch Directly from ROM", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text("Play .nds files straight away without creating a build", color = c.textMuted, fontSize = 11.sp)
                    }
                    Switch(
                        checked = settings.alwaysDirectLaunch,
                        onCheckedChange = { onUpdateSettings(settings.copy(alwaysDirectLaunch = it)) }
                    )
                }
            }

            Button(
                onClick = onFinishSetup,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("GET STARTED", fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SetupCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = FlipColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title.uppercase(), color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        content()
    }
}

@Composable
private fun FolderPickerRow(title: String, value: String, onPick: () -> Unit) {
    val c = FlipColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(value, color = c.textMuted, fontSize = 11.sp)
        }
        OutlinedButton(onClick = onPick, shape = RoundedCornerShape(10.dp)) {
            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text("Choose", fontSize = 12.sp)
        }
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
        targetValue = if (focused) 1.03f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "themeCardScale"
    )
    Column(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(14.dp))
            .background(previewBg)
            .border(
                width = if (selected || focused) 2.dp else 1.dp,
                color = if (selected || focused) c.primary else c.border,
                shape = RoundedCornerShape(14.dp)
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable { onClick() }
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = previewFg, modifier = Modifier.size(22.dp))
        Text(title, color = previewFg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(subtitle, color = previewFg.copy(alpha = 0.65f), fontSize = 10.sp)
    }
}
