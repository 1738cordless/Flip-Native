package com.flipnative.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.BackupManager
import com.flipnative.app.model.AppSettings
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import kotlinx.coroutines.delay
import java.io.File

private const val ICONS_PER_PAGE = 16
private const val ICON_COLUMNS = 4

@Composable
fun UserProfileScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickAvatar: () -> Unit,
    onExportUser: () -> Unit,
    onImportUser: () -> Unit,
    onBack: () -> Unit
) {
    val c = FlipColors.current
    val context = LocalContext.current
    var editingName by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf(settings.playerName) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerPage by remember { mutableIntStateOf(0) }
    var iconFilter by remember { mutableStateOf("all") }
    var focusAsset by remember { mutableStateOf<String?>(null) }
    var statusNote by remember { mutableStateOf<String?>(null) }

    val iconAssets = remember {
        runCatching {
            context.assets.list("profile_icons")?.filter { it.endsWith(".png") }?.sorted() ?: emptyList()
        }.getOrDefault(emptyList())
    }
    val filteredIcons = remember(iconAssets, iconFilter) {
        when (iconFilter) {
            "ds" -> iconAssets.filter { it.startsWith("ds_") }
            "3ds" -> iconAssets.filter { it.startsWith("3ds_") }
            else -> iconAssets
        }
    }
    val pageCount = ((filteredIcons.size + ICONS_PER_PAGE - 1) / ICONS_PER_PAGE).coerceAtLeast(1)
    LaunchedEffect(iconFilter) { pickerPage = 0; focusAsset = null }
    LaunchedEffect(pageCount) { if (pickerPage >= pageCount) pickerPage = (pageCount - 1).coerceAtLeast(0) }

    BackHandler(enabled = editingName) { editingName = false }
    BackHandler(enabled = !editingName && pickerOpen) { pickerOpen = false }
    BackHandler(enabled = !editingName && !pickerOpen) { onBack() }

    val avatarBitmap = remember(settings.userAvatarPath) {
        settings.userAvatarPath?.let { p -> runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull() }
    }
    val avatarFocus = remember { FocusRequester() }
    val firstIconFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }

    LaunchedEffect(pickerOpen, pickerPage) {
        delay(70)
        runCatching { if (pickerOpen) firstIconFocus.requestFocus() else avatarFocus.requestFocus() }
    }
    LaunchedEffect(statusNote) {
        if (statusNote != null) { delay(2200); statusNote = null }
    }

    fun selectIcon(assetName: String) {
        runCatching {
            val dest = File(context.filesDir, "profile_icon_$assetName")
            context.assets.open("profile_icons/$assetName").use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            }
            onUpdateSettings(settings.copy(userAvatarPath = dest.absolutePath))
            statusNote = "Profile icon updated"
            pickerOpen = false
        }.onFailure { statusNote = "Could not load that icon" }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        if (pickerOpen) {
            val currentAssetName = remember(settings.userAvatarPath) {
                settings.userAvatarPath?.substringAfterLast("profile_icon_", "")?.takeIf { it.startsWith("ds_") || it.startsWith("3ds_") }?.substringBeforeLast(".png")
            }
            val previewName = focusAsset ?: currentAssetName
            val previewBitmap = remember(previewName) {
                previewName?.let { n ->
                    runCatching { context.assets.open("profile_icons/$n").use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                // Clean header
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    ProfileIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = "Back to profile",
                        modifier = Modifier.focusRequester(backFocus),
                        onClick = { pickerOpen = false }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Profile Picture", color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Black)
                        Text("Choose a Nintendo DS or 3DS home-screen icon", color = c.textMuted, fontSize = 10.5.sp)
                    }
                }

                // Live preview card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(18.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(c.surfaceElevated)
                            .border(2.dp, c.primary.copy(alpha = 0.8f), RoundedCornerShape(21.dp))
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (previewBitmap != null) {
                            Image(previewBitmap, contentDescription = "Preview", contentScale = ContentScale.Fit, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Default.Person, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(38.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("LIVE PREVIEW", color = c.textDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                        Text(settings.playerName.ifBlank { "Player" }, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Black)
                        val sourceLabel = when {
                            previewName == null -> "No icon selected yet"
                            previewName.startsWith("ds_") -> "Nintendo DS icon"
                            else -> "Nintendo 3DS icon"
                        }
                        Text(sourceLabel, color = c.textMuted, fontSize = 10.5.sp)
                        Text("Move focus to preview • press A to use", color = c.textDim, fontSize = 9.5.sp)
                    }
                }

                // Source filter + page bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    listOf("all" to "All", "ds" to "DS", "3ds" to "3DS").forEach { (id, label) ->
                        val active = iconFilter == id
                        var pillFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .flipFocusOutline(focused = pillFocused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (active) c.primary else c.surface)
                                .border(1.dp, if (active) c.primary else c.border, RoundedCornerShape(11.dp))
                                .onFocusChanged { pillFocused = it.isFocused }
                                .flipControllerClick(onClickLabel = "Show $label icons") { iconFilter = id },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = if (active) c.onPrimary else c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.4.sp)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PagerButton(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        label = "Previous page",
                        enabled = pickerPage > 0
                    ) { pickerPage = (pickerPage - 1).coerceAtLeast(0); focusAsset = null }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Page ${pickerPage + 1} of $pageCount",
                            color = c.text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text("${filteredIcons.size} icons", color = c.textDim, fontSize = 9.sp)
                    }
                    PagerButton(
                        icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        label = "Next page",
                        enabled = pickerPage < pageCount - 1
                    ) { pickerPage = (pickerPage + 1).coerceAtMost(pageCount - 1); focusAsset = null }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    for (p in 0 until pageCount) {
                        Box(
                            modifier = Modifier
                                .height(4.dp)
                                .weight(1f)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (p == pickerPage) c.primary else c.border)
                        )
                    }
                }

                val start = pickerPage * ICONS_PER_PAGE
                val pageIcons = filteredIcons.drop(start).take(ICONS_PER_PAGE)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    for (row in 0 until 4) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            for (col in 0 until ICON_COLUMNS) {
                                val idx = row * ICON_COLUMNS + col
                                val assetName = pageIcons.getOrNull(idx)
                                val cellModifier = Modifier.weight(1f)
                                if (assetName != null) {
                                    val bmp = remember(assetName) {
                                        runCatching {
                                            context.assets.open("profile_icons/$assetName").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                                        }.getOrNull()
                                    }
                                    IconCell(
                                        bitmap = bmp,
                                        selected = assetName == currentAssetName,
                                        modifier = cellModifier.then(if (idx == 0) Modifier.focusRequester(firstIconFocus) else Modifier),
                                        onFocused = { focusAsset = assetName },
                                        onClick = { selectIcon(assetName) }
                                    )
                                } else {
                                    Box(modifier = cellModifier.height(72.dp))
                                }
                            }
                        }
                    }
                }
                if (statusNote != null) {
                    Text(statusNote ?: "", color = c.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    ProfileIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("User Profile", color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Black)
                        Text("Your identity, saves & game configs in one portable profile", color = c.textMuted, fontSize = 11.sp)
                    }
                }
                if (statusNote != null) {
                    Text(statusNote ?: "", color = c.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(20.dp))
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Tapping the profile picture opens the dedicated icon customization page
                    var avatarFocused by remember { mutableStateOf(false) }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(112.dp)
                                .focusRequester(avatarFocus)
                                .flipFocusOutline(focused = avatarFocused, cornerRadius = 26.dp, unfocusedColor = Color.Transparent)
                                .clip(RoundedCornerShape(24.dp))
                                .background(c.surfaceElevated)
                                .border(2.dp, if (avatarFocused) c.primary else c.borderStrong, RoundedCornerShape(24.dp))
                                .onFocusChanged { avatarFocused = it.isFocused }
                                .flipControllerClick(onClickLabel = "Customize profile picture") { pickerOpen = true }
                                .padding(10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (avatarBitmap != null) {
                                Image(
                                    bitmap = avatarBitmap,
                                    contentDescription = "Profile picture",
                                    contentScale = ContentScale.Fit,
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Default.Person, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(52.dp))
                            }
                        }
                        Text(
                            "Tap your picture to choose a Nintendo DS / 3DS icon",
                            color = c.textMuted,
                            fontSize = 10.sp
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(c.bg)
                            .border(1.dp, c.border, RoundedCornerShape(13.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("USERNAME", color = c.textDim, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                            Text(settings.playerName.ifBlank { "Player" }, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Used as your DS nickname in games", color = c.textMuted, fontSize = 10.5.sp)
                        }
                        ProfileIconButton(Icons.Default.Edit, "Edit username") {
                            draftName = settings.playerName
                            editingName = true
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text("PORTABLE USER BACKUP", color = c.textDim, fontSize = 9.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Text(
                        "Export your username, profile picture, every battery save, all save states and all per-game configs into one .zip — then import it on another device to pick up exactly where you left off.",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    ProfileActionRow(
                        icon = Icons.Default.UploadFile,
                        title = "Export User",
                        subtitle = "Save name, picture, saves, states & game configs to a .zip file",
                        emphasized = true,
                        onClick = onExportUser
                    )
                    ProfileActionRow(
                        icon = Icons.Default.Download,
                        title = "Import User",
                        subtitle = "Restore a user backup from a .zip file",
                        onClick = onImportUser
                    )
                }
            }
        }

        AnimatedVisibility(visible = editingName, enter = fadeIn(tween(170)), exit = fadeOut(tween(130))) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB0000000))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { editingName = false },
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
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong, RoundedCornerShape(16.dp))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                            .padding(start = 14.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("USERNAME", color = c.textDim, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                            Text(
                                draftName.ifBlank { "Player" },
                                color = if (draftName.isBlank()) c.textDim else c.text,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text("${draftName.length}/10", color = c.textDim, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { editingName = false }) {
                            Text("Cancel", color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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
                            onKey = { key -> if (draftName.length < 10) draftName = (draftName + key).take(10) },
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

@Composable
private fun IconCell(
    bitmap: ImageBitmap?,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(74.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 16.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(16.dp))
            .background(if (focused) c.primary.copy(alpha = 0.13f) else c.surface)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = when {
                    focused -> c.primary
                    selected -> c.primary.copy(alpha = 0.75f)
                    else -> c.border
                },
                shape = RoundedCornerShape(16.dp)
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .flipControllerClick(onClickLabel = "Choose this profile icon") { onClick() }
            .padding(11.dp),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.None,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Default.Person, contentDescription = null, tint = c.textDim, modifier = Modifier.size(28.dp))
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(10.dp))
            }
        }
    }
}

@Composable
private fun PagerButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(38.dp)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(if (enabled) c.surface else c.surface.copy(alpha = 0.4f))
            .border(1.dp, c.border, RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) c.text else c.textDim, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun ProfileActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    emphasized: Boolean = false,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 13.dp, unfocusedColor = if (emphasized) c.primary else c.border)
            .clip(RoundedCornerShape(13.dp))
            .background(if (emphasized) c.primary else c.bg)
            .border(1.dp, if (emphasized) c.primary else c.border, RoundedCornerShape(13.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = if (emphasized) c.onPrimary else c.text, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = if (emphasized) c.onPrimary else c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = if (emphasized) c.onPrimary.copy(alpha = 0.72f) else c.textMuted, fontSize = 10.5.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
private fun ProfileIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(36.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(11.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(11.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = c.text, modifier = Modifier.size(18.dp))
    }
}
