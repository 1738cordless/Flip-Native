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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.model.AppSettings
import com.flipnative.app.ui.components.FlipKeyboard
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import java.io.File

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
    var editingName by remember { mutableStateOf(false) }
    var draftName by remember { mutableStateOf(settings.playerName) }

    BackHandler(enabled = editingName) { editingName = false }
    BackHandler(enabled = !editingName) { onBack() }

    val avatarBitmap = remember(settings.userAvatarPath) {
        settings.userAvatarPath?.let { p ->
            runCatching { BitmapFactory.decodeFile(p)?.asImageBitmap() }.getOrNull()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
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

            // Profile hero card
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
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(c.surfaceElevated)
                        .border(2.dp, c.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarBitmap != null) {
                        Image(
                            bitmap = avatarBitmap,
                            contentDescription = "Profile picture",
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.Medium,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Default.Person, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(46.dp))
                    }
                }
                ProfileActionRow(
                    icon = Icons.Default.PhotoCamera,
                    title = "Change Profile Picture",
                    subtitle = "Pick any image from your device",
                    onClick = onPickAvatar
                )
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

            // Portable backup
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

        AnimatedVisibility(
            visible = editingName,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(130))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color(0xB0000000))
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
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {}
                                )
                                .padding(8.dp)
                        ) {
                            FlipKeyboard(
                                onKey = { key ->
                                    if (draftName.length < 10) draftName = (draftName + key).take(10)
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
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 13.dp,
                unfocusedColor = if (emphasized) c.primary else c.border
            )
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
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(36.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp, unfocusedColor = androidx.compose.ui.graphics.Color.Transparent)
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
