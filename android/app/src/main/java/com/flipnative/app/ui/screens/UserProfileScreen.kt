package com.flipnative.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.model.AppSettings
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import kotlinx.coroutines.delay
import java.io.File

private const val ICONS_PER_PAGE = 12
private const val ICON_GRID_GAP = 7

@Composable
fun UserProfileScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onPickAvatar: () -> Unit,
    onExportUser: () -> Unit,
    onImportUser: () -> Unit,
    onBack: () -> Unit,
    onPickerActiveChanged: (Boolean) -> Unit = {}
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
    val avatarFocus = remember { FocusRequester() }
    val firstIconFocus = remember { FocusRequester() }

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
    LaunchedEffect(iconFilter) {
        pickerPage = 0
        focusAsset = null
        if (pickerOpen) {
            delay(90)
            runCatching { firstIconFocus.requestFocus() }
        }
    }
    LaunchedEffect(pageCount) { if (pickerPage >= pageCount) pickerPage = (pageCount - 1).coerceAtLeast(0) }

    BackHandler(enabled = editingName) { editingName = false }
    BackHandler(enabled = !editingName && pickerOpen) { pickerOpen = false }
    BackHandler(enabled = !editingName && !pickerOpen) { onBack() }

    val avatarBitmap = remember(settings.userAvatarPath) {
        settings.userAvatarPath?.let { p -> runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull() }
    }

    // Let MainActivity gate its own L1/R1 navigation while the picker is open.
    DisposableEffect(Unit) {
        onDispose { onPickerActiveChanged(false) }
    }
    LaunchedEffect(pickerOpen, editingName) {
        onPickerActiveChanged(pickerOpen || editingName)
    }

    // Keep controller focus alive: profile -> avatar, picker -> first tile, back -> avatar.
    LaunchedEffect(pickerOpen, pickerPage, editingName) {
        delay(90)
        runCatching {
            when {
                editingName -> Unit
                pickerOpen -> firstIconFocus.requestFocus()
                else -> avatarFocus.requestFocus()
            }
        }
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
            val sourceLabel = when {
                previewName == null -> "No icon selected"
                previewName.startsWith("ds_") -> "Nintendo DS icon"
                else -> "Nintendo 3DS icon"
            }

            fun previousPage() {
                pickerPage = (pickerPage - 1).coerceAtLeast(0)
                focusAsset = null
            }
            fun nextPage() {
                pickerPage = (pickerPage + 1).coerceAtMost(pageCount - 1)
                focusAsset = null
            }

            @Composable
            fun PickerControls(fillWidth: Boolean) {
                Row(
                    modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier).height(32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("all" to "All", "ds" to "DS", "3ds" to "3DS").forEach { (id, label) ->
                        val active = iconFilter == id
                        var pillFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .height(30.dp)
                                .flipFocusOutline(focused = pillFocused, cornerRadius = 10.dp, unfocusedColor = Color.Transparent)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) c.primary else c.surfaceElevated)
                                .border(1.dp, if (active) c.primary else c.border, RoundedCornerShape(10.dp))
                                .onFocusChanged { pillFocused = it.isFocused }
                                .flipControllerClick(onClickLabel = "Show $label icons") {
                                    iconFilter = id
                                    focusAsset = null
                                }
                                .padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = if (active) c.onPrimary else c.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.3.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val arrowMod = Modifier.size(30.dp)
                    PagerButton(icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft, label = "Previous page", enabled = pickerPage > 0, modifier = arrowMod) { previousPage() }
                    Text("${pickerPage + 1} / $pageCount", color = c.text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    PagerButton(icon = Icons.AutoMirrored.Filled.KeyboardArrowRight, label = "Next page", enabled = pickerPage < pageCount - 1, modifier = arrowMod) { nextPage() }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(c.bg)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                            when (ev.nativeKeyEvent.keyCode) {
                                android.view.KeyEvent.KEYCODE_BUTTON_L1 -> {
                                    previousPage()
                                    true
                                }
                                android.view.KeyEvent.KEYCODE_BUTTON_R1 -> {
                                    nextPage()
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }
            ) {
                val wide = maxWidth >= 560.dp
                val columns = if (wide) 4 else 3
                val rows = if (wide) 3 else 4
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Header
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        ProfileIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            label = "Back to profile",
                            onClick = { pickerOpen = false }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Profile Picture", color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Black)
                            Text("${filteredIcons.size} Nintendo DS & 3DS home-screen icons", color = c.textMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (statusNote != null) {
                            Text(statusNote ?: "", color = c.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    if (wide) {
                        Row(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PickerPreviewPanel(
                                bitmap = previewBitmap,
                                playerName = settings.playerName,
                                sourceLabel = sourceLabel,
                                modifier = Modifier.width(196.dp).fillMaxHeight()
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(c.surface)
                                    .border(1.dp, c.border, RoundedCornerShape(20.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PickerControls(fillWidth = true)
                                IconGrid(
                                    icons = filteredIcons,
                                    page = pickerPage,
                                    columns = columns,
                                    rows = rows,
                                    currentAssetName = currentAssetName,
                                    firstFocus = firstIconFocus,
                                    onFocused = { focusAsset = it },
                                    onSelect = { selectIcon(it) },
                                    modifier = Modifier.fillMaxWidth().weight(1f)
                                )
                            }
                        }
                    } else {
                        // Compact preview strip + full-width square grid
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(c.surface)
                                .border(1.dp, c.border, RoundedCornerShape(18.dp))
                                .padding(9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(c.surfaceElevated)
                                    .border(1.5.dp, c.primary.copy(alpha = 0.55f), RoundedCornerShape(15.dp))
                                    .padding(7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (previewBitmap != null) {
                                    Image(
                                        bitmap = previewBitmap,
                                        contentDescription = "Active profile picture",
                                        contentScale = ContentScale.Fit,
                                        filterQuality = FilterQuality.None,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(26.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    settings.playerName.ifBlank { "Player" },
                                    color = c.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(sourceLabel, color = c.textMuted, fontSize = 10.sp, maxLines = 1)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(c.surface)
                                .border(1.dp, c.border, RoundedCornerShape(20.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PickerControls(fillWidth = true)
                            IconGrid(
                                icons = filteredIcons,
                                page = pickerPage,
                                columns = columns,
                                rows = rows,
                                currentAssetName = currentAssetName,
                                firstFocus = firstIconFocus,
                                onFocused = { focusAsset = it },
                                onSelect = { selectIcon(it) },
                                modifier = Modifier.fillMaxWidth().weight(1f)
                            )
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxSize().background(c.bg)) {
                val wide = maxWidth >= 560.dp
                val displayName = settings.playerName.ifBlank { "Player" }
                val hasCustomAvatar = settings.userAvatarPath != null
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Top bar
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        ProfileIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("USER PROFILE", color = c.textDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                            Text(
                                "Your player identity",
                                color = c.text,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    AnimatedVisibility(visible = statusNote != null, enter = fadeIn(tween(170)), exit = fadeOut(tween(130))) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(11.dp))
                                .background(c.primary.copy(alpha = 0.14f))
                                .border(1.dp, c.primary.copy(alpha = 0.45f), RoundedCornerShape(11.dp))
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(statusNote ?: "", color = c.primary, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Hero identity card
                    val heroShape = RoundedCornerShape(26.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(heroShape)
                            .background(Brush.verticalGradient(listOf(c.surfaceElevated, c.surface)))
                            .border(1.dp, c.border, heroShape)
                            .padding(18.dp)
                    ) {
                        if (wide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                ProfileAvatar(
                                    bitmap = avatarBitmap,
                                    size = 132.dp,
                                    focusRequester = avatarFocus,
                                    onClick = { pickerOpen = true }
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(11.dp)
                                ) {
                                    ProfileNameBlock(name = displayName, wide = true, centered = false)
                                    EditNameButton {
                                        draftName = settings.playerName
                                        editingName = true
                                    }
                                    IdentityStatsRow(
                                        hasCustomAvatar = hasCustomAvatar,
                                        nameLength = displayName.length
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(11.dp)
                            ) {
                                ProfileAvatar(
                                    bitmap = avatarBitmap,
                                    size = 112.dp,
                                    focusRequester = avatarFocus,
                                    onClick = { pickerOpen = true }
                                )
                                ProfileNameBlock(name = displayName, wide = false, centered = true)
                                EditNameButton {
                                    draftName = settings.playerName
                                    editingName = true
                                }
                                IdentityStatsRow(
                                    hasCustomAvatar = hasCustomAvatar,
                                    nameLength = displayName.length
                                )
                            }
                        }
                    }

                    // Backup & transfer card
                    val backupShape = RoundedCornerShape(24.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(backupShape)
                            .background(c.surface)
                            .border(1.dp, c.border, backupShape)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(c.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, tint = c.primary, modifier = Modifier.size(17.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Backup & transfer", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Black)
                                Text(
                                    "Move your whole profile to another device in one .zip",
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (wide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ProfileActionRow(
                                    icon = Icons.Default.UploadFile,
                                    title = "Export User",
                                    subtitle = "Name, picture, saves, states & configs",
                                    emphasized = true,
                                    modifier = Modifier.weight(1f),
                                    onClick = onExportUser
                                )
                                ProfileActionRow(
                                    icon = Icons.Default.Download,
                                    title = "Import User",
                                    subtitle = "Restore a backup from a .zip file",
                                    modifier = Modifier.weight(1f),
                                    onClick = onImportUser
                                )
                            }
                        } else {
                            ProfileActionRow(
                                icon = Icons.Default.UploadFile,
                                title = "Export User",
                                subtitle = "Name, picture, saves, states & configs",
                                emphasized = true,
                                onClick = onExportUser
                            )
                            ProfileActionRow(
                                icon = Icons.Default.Download,
                                title = "Import User",
                                subtitle = "Restore a backup from a .zip file",
                                onClick = onImportUser
                            )
                        }
                    }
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
                        TextButton(
                            onClick = { editingName = false },
                            modifier = Modifier.flipControllerConfirm { editingName = false }
                        ) {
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
private fun ProfileAvatar(
    bitmap: ImageBitmap?,
    size: Dp,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier = Modifier
            .size(size)
            .focusRequester(focusRequester)
            .flipFocusOutline(focused = focused, cornerRadius = 31.dp, unfocusedColor = Color.Transparent)
            .clip(shape)
            .background(c.bg)
            .border(if (focused) 2.dp else 1.dp, if (focused) c.primary else c.borderStrong, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = "Change profile picture") { onClick() }
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Profile picture",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    Icons.Default.Person,
                    contentDescription = null,
                    tint = c.textMuted,
                    modifier = Modifier.size(size * 0.46f)
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(28.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.primary)
                .border(2.dp, c.surface, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Edit, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(13.dp))
        }
    }
}

@Composable
private fun ProfileNameBlock(
    name: String,
    wide: Boolean,
    centered: Boolean
) {
    val c = FlipColors.current
    Column(horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
        Text("NICKNAME", color = c.textDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
        Spacer(Modifier.height(3.dp))
        Text(
            name,
            color = c.text,
            fontSize = if (wide) 30.sp else 26.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(c.primary))
            Text("DS & 3DS profile name", color = c.textMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun EditNameButton(onClick: () -> Unit) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .flipFocusOutline(focused = focused, cornerRadius = 13.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(13.dp))
            .background(c.bg)
            .border(1.dp, if (focused) c.primary else c.border, RoundedCornerShape(13.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = "Edit username") { onClick() }
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(Icons.Default.Edit, contentDescription = null, tint = c.primary, modifier = Modifier.size(14.dp))
        Text("Edit name", color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun IdentityStatsRow(
    hasCustomAvatar: Boolean,
    nameLength: Int
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IdentityStat(value = if (hasCustomAvatar) "Custom" else "Default", label = "PICTURE", modifier = Modifier.weight(1f))
        IdentityStat(value = "$nameLength/10", label = "NICKNAME", modifier = Modifier.weight(1f))
        IdentityStat(value = ".zip", label = "BACKUP", modifier = Modifier.weight(1f))
    }
}

@Composable
private fun IdentityStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val c = FlipColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.bg)
            .border(1.dp, c.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Text(
            value,
            color = c.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            color = c.textDim,
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.9.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun PickerPreviewPanel(
    bitmap: ImageBitmap?,
    playerName: String,
    sourceLabel: String,
    modifier: Modifier = Modifier
) {
    val c = FlipColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(c.surface)
            .border(1.dp, c.border, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("LIVE PREVIEW", color = c.textDim, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .size(108.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(c.surfaceElevated)
                .border(2.dp, c.primary.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "Active profile picture",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Default.Person, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(50.dp))
            }
        }
        Spacer(Modifier.height(11.dp))
        Text(
            playerName.ifBlank { "Player" },
            color = c.text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(sourceLabel, color = c.textMuted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun IconGrid(
    icons: List<String>,
    page: Int,
    columns: Int,
    rows: Int,
    currentAssetName: String?,
    firstFocus: FocusRequester,
    onFocused: (String) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val gap = ICON_GRID_GAP.dp
    val start = page * ICONS_PER_PAGE
    val pageIcons = icons.drop(start).take(ICONS_PER_PAGE)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // Exact square tile that always fits the weighted grid area on both axes.
        val tileW = (maxWidth - gap * (columns - 1)) / columns
        val tileH = (maxHeight - gap * (rows - 1)) / rows
        val tile = minOf(tileW, tileH).coerceAtLeast(0.dp)
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            for (row in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (col in 0 until columns) {
                        val idx = row * columns + col
                        val assetName = pageIcons.getOrNull(idx)
                        if (assetName != null) {
                            val bmp = remember(assetName) {
                                runCatching {
                                    context.assets.open("profile_icons/$assetName").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                                }.getOrNull()
                            }
                            IconCell(
                                bitmap = bmp,
                                selected = assetName == currentAssetName,
                                tileSize = tile,
                                modifier = Modifier
                                    .size(tile)
                                    .then(if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier),
                                onFocused = { onFocused(assetName) },
                                onClick = { onSelect(assetName) }
                            )
                        } else {
                            Spacer(Modifier.size(tile))
                        }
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
    tileSize: Dp = 96.dp,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.035f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "iconCellScale"
    )
    val corner = (tileSize * 0.16f).coerceIn(8.dp, 14.dp)
    val cellPadding = (tileSize * 0.12f).coerceIn(6.dp, 12.dp)
    val cellShape = RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .flipFocusOutline(focused = focused, cornerRadius = corner, unfocusedColor = Color.Transparent)
            .clip(cellShape)
            .background(if (focused) c.primary.copy(alpha = 0.12f) else c.surfaceElevated)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = when {
                    focused -> c.primary
                    selected -> c.primary.copy(alpha = 0.75f)
                    else -> c.border
                },
                shape = cellShape
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .flipControllerClick(onClickLabel = "Choose this profile icon") { onClick() }
            .padding(cellPadding),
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
            Icon(
                Icons.Default.Person,
                contentDescription = null,
                tint = c.textDim,
                modifier = Modifier.size(if (tileSize < 48.dp) 16.dp else 24.dp)
            )
        }
        if (selected) {
            val badge = if (tileSize < 56.dp) 13.dp else 15.dp
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(badge)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(if (tileSize < 56.dp) 8.dp else 9.dp))
            }
        }
    }
}

@Composable
private fun PagerButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 9.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(9.dp))
            .background(if (enabled) c.surfaceElevated else c.surfaceElevated.copy(alpha = 0.4f))
            .border(1.dp, c.border, RoundedCornerShape(9.dp))
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) c.text else c.textDim, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun ProfileActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .flipFocusOutline(focused = focused, cornerRadius = 16.dp, unfocusedColor = if (emphasized) c.primary else c.border)
            .clip(shape)
            .background(if (emphasized) c.primary else c.bg)
            .border(1.dp, if (emphasized) c.primary else c.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = title) { onClick() }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(if (emphasized) c.onPrimary.copy(alpha = 0.16f) else c.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = if (emphasized) c.onPrimary else c.text, modifier = Modifier.size(17.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = if (emphasized) c.onPrimary else c.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(
                subtitle,
                color = if (emphasized) c.onPrimary.copy(alpha = 0.72f) else c.textMuted,
                fontSize = 10.5.sp,
                lineHeight = 14.sp
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = if (emphasized) c.onPrimary.copy(alpha = 0.85f) else c.textDim,
            modifier = Modifier.size(18.dp)
        )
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
