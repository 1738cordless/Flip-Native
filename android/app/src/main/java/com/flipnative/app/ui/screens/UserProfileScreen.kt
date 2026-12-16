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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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

private const val ICONS_PER_PAGE = 12
private const val ICON_COLUMNS = 4
private const val ICON_ROWS = 3
private val ICON_TILE = 96.dp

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
            val sourceLabel = when {
                previewName == null -> "No icon selected"
                previewName.startsWith("ds_") -> "Nintendo DS icon"
                else -> "Nintendo 3DS icon"
            }

            @Composable
            fun DemoPanel(modifier: Modifier = Modifier, compact: Boolean = false) {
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
                    Spacer(Modifier.height(if (compact) 7.dp else 12.dp))
                    // Square demo tile — same 1:1 proportion as the icon tiles on the right
                    Box(
                        modifier = Modifier
                            .size(if (compact) 80.dp else ICON_TILE)
                            .clip(RoundedCornerShape(if (compact) 18.dp else 22.dp))
                            .background(c.surfaceElevated)
                            .border(2.dp, c.primary.copy(alpha = 0.55f), RoundedCornerShape(if (compact) 18.dp else 22.dp))
                            .padding(if (compact) 12.dp else 12.dp),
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
                            Icon(Icons.Default.Person, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(if (compact) 36.dp else 50.dp))
                        }
                    }
                    Spacer(Modifier.height(if (compact) 6.dp else 11.dp))
                    Text(
                        settings.playerName.ifBlank { "Player" },
                        color = c.text,
                        fontSize = if (compact) 15.sp else 18.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(sourceLabel, color = c.textMuted, fontSize = 10.sp, maxLines = 1)
                    if (!compact) {
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(c.surfaceElevated)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("A USE  •  B BACK", color = c.textDim, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.7.sp)
                        }
                    }
                }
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
                                .flipControllerClick(onClickLabel = "Show $label icons") { iconFilter = id }
                                .padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = if (active) c.onPrimary else c.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.3.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    val arrowMod = Modifier.size(30.dp)
                    PagerButton(icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft, label = "Previous page", enabled = pickerPage > 0, modifier = arrowMod) {
                        pickerPage = (pickerPage - 1).coerceAtLeast(0); focusAsset = null
                    }
                    Text("${pickerPage + 1} / $pageCount", color = c.text, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    PagerButton(icon = Icons.AutoMirrored.Filled.KeyboardArrowRight, label = "Next page", enabled = pickerPage < pageCount - 1, modifier = arrowMod) {
                        pickerPage = (pickerPage + 1).coerceAtMost(pageCount - 1); focusAsset = null
                    }
                }
            }

            @Composable
            fun IconGrid(columns: Int, modifier: Modifier = Modifier) {
                val start = pickerPage * ICONS_PER_PAGE
                val pageIcons = filteredIcons.drop(start).take(ICONS_PER_PAGE)
                val rows = ICONS_PER_PAGE / columns
                Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (row in 0 until rows) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)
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
                                        modifier = Modifier.weight(1f).aspectRatio(1f).then(if (idx == 0) Modifier.focusRequester(firstIconFocus) else Modifier),
                                        onFocused = { focusAsset = assetName },
                                        onClick = { selectIcon(assetName) }
                                    )
                                    if (idx == 0) {
                                        // Prevent D-pad left/up from hopping unpredictably off the demo pane
                                        // (focus search stays geometric between cells)
                                    }
                                } else {
                                    Box(modifier = Modifier.weight(1f).aspectRatio(1f))
                                }
                            }
                        }
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize().background(c.bg)) {
                val wide = maxWidth >= 560.dp
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Header
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        ProfileIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            label = "Back to profile",
                            modifier = Modifier.focusRequester(backFocus),
                            onClick = { pickerOpen = false }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Profile Picture", color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Black)
                            Text("${filteredIcons.size} Nintendo DS & 3DS home-screen icons", color = c.textMuted, fontSize = 10.sp)
                        }
                        if (statusNote != null) {
                            Text(statusNote ?: "", color = c.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (wide) {
                        Row(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DemoPanel(modifier = Modifier.width(190.dp).fillMaxHeight(), compact = false)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(c.surface)
                                    .border(1.dp, c.border, RoundedCornerShape(20.dp))
                                    .padding(7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PickerControls(fillWidth = true)
                                IconGrid(columns = 4)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(18.dp)).padding(9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            DemoPanel(modifier = Modifier.weight(1f), compact = true)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text("${filteredIcons.size} DS & 3DS icons", color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text("Move focus to preview, A to use, B to go back.", color = c.textMuted, fontSize = 9.5.sp, lineHeight = 13.sp)
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(c.surface)
                                .border(1.dp, c.border, RoundedCornerShape(20.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PickerControls(fillWidth = true)
                            IconGrid(columns = 3)
                        }
                    }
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
                        Box(
                            modifier = Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.surfaceElevated)
                                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                                .padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "TAP OR A TO CHANGE",
                                color = c.textMuted,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.4.sp
                            )
                        }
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
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.035f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "iconCellScale"
    )
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .flipFocusOutline(focused = focused, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) c.primary.copy(alpha = 0.12f) else c.surfaceElevated)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = when {
                    focused -> c.primary
                    selected -> c.primary.copy(alpha = 0.75f)
                    else -> c.border
                },
                shape = RoundedCornerShape(14.dp)
            )
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .flipControllerClick(onClickLabel = "Choose this profile icon") { onClick() }
            .padding(10.dp),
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
            Icon(Icons.Default.Person, contentDescription = null, tint = c.textDim, modifier = Modifier.size(24.dp))
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(15.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(9.dp))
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
