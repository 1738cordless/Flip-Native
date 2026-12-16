package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.data.DownloadProgress
import com.flipnative.app.data.ReleaseInfo
import com.flipnative.app.data.UpdateManager
import com.flipnative.app.ui.theme.FlipColors
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(
    initialRelease: ReleaseInfo?,
    onDismiss: () -> Unit
) {
    val c = FlipColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var release by remember { mutableStateOf(initialRelease) }
    var checking by remember { mutableStateOf(initialRelease == null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<DownloadProgress?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun runCheck() {
        errorMsg = null
        checking = true
        scope.launch {
            UpdateManager.checkForUpdate()
                .onSuccess { release = it }
                .onFailure { errorMsg = it.message ?: "Could not reach GitHub" }
            checking = false
        }
    }

    LaunchedEffect(Unit) {
        if (initialRelease == null) runCheck()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { if (!downloading) onDismiss() },
        sheetState = sheetState,
        containerColor = c.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 6.dp)
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(c.borderStrong)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                SheetIconBadge(icon = Icons.Default.SystemUpdate, tint = c.primary)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (release?.isNewer == true) "Update Available" else "Flip Native Updater",
                        color = c.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (release?.isNewer == true) "A new build is ready — installed v${BuildConfig.VERSION_NAME}"
                        else "Installed: v${BuildConfig.VERSION_NAME}",
                        color = c.textMuted,
                        fontSize = 12.sp
                    )
                }
                if (!checking && !downloading) {
                    IconButton(onClick = { runCheck() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Recheck", tint = c.textMuted)
                    }
                }
            }

            if (checking) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 12.dp)
                ) {
                    CircularProgressIndicator(color = c.primary, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text("Checking GitHub releases & tags...", color = c.textMuted, fontSize = 13.sp)
                }
            } else if (errorMsg != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.danger.copy(alpha = 0.08f))
                        .border(1.dp, c.danger.copy(alpha = 0.32f), RoundedCornerShape(16.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SheetIconBadge(
                            icon = Icons.Default.ErrorOutline,
                            tint = c.danger,
                            containerColor = c.danger.copy(alpha = 0.14f),
                            borderColor = c.danger.copy(alpha = 0.32f)
                        )
                        Text(
                            "Update Failed",
                            color = c.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        errorMsg!!,
                        color = c.textMuted,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
                OutlinedButton(
                    onClick = { runCheck() },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Retry", fontWeight = FontWeight.Bold)
                }
            } else {
                val rel = release
                if (rel != null && rel.isNewer) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.bg)
                            .border(1.dp, c.border, RoundedCornerShape(16.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SheetIconBadge(icon = Icons.Default.Download, tint = c.primary)
                            Text(
                                "v${BuildConfig.VERSION_NAME} → ${rel.tagName}",
                                color = c.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            rel.releaseNotes,
                            color = c.textMuted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (rel.pendingBuild) {
                        OutlinedButton(
                            onClick = { runCheck() },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("APK Building — Check Again", fontWeight = FontWeight.Bold)
                        }
                    } else if (downloading) {
                        val p = progress
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { p?.fraction ?: 0f },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                color = c.primary,
                                trackColor = c.surfaceVariant
                            )
                            val mbDone = (p?.downloadedBytes ?: 0L) / (1024f * 1024f)
                            val mbTot = (p?.totalBytes ?: 0L) / (1024f * 1024f)
                            Text(
                                if (mbTot > 0f) "Downloading %.1f / %.1f MB (%d%%)".format(mbDone, mbTot, ((p?.fraction ?: 0f) * 100).toInt())
                                else "Downloading %.1f MB...".format(mbDone),
                                color = c.textMuted,
                                fontSize = 12.sp
                            )
                        }
                    } else if (downloadedApk != null) {
                        Button(
                            onClick = {
                                if (!UpdateManager.canInstallPackages(context)) {
                                    UpdateManager.openUnknownAppsSettings(context)
                                } else {
                                    UpdateManager.launchInstaller(context, downloadedApk!!)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                if (UpdateManager.canInstallPackages(context)) "Install v${rel.versionName} Now"
                                else "Allow Install Permission & Continue",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                downloading = true
                                errorMsg = null
                                scope.launch {
                                    UpdateManager.downloadApk(context, rel) { p -> progress = p }
                                        .onSuccess { file ->
                                            downloadedApk = file
                                            downloading = false
                                            if (UpdateManager.canInstallPackages(context)) {
                                                UpdateManager.launchInstaller(context, file)
                                            }
                                        }
                                        .onFailure {
                                            errorMsg = it.message ?: "Download failed"
                                            downloading = false
                                        }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Download & Update to v${rel.versionName}", fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.bg)
                            .border(1.dp, c.border, RoundedCornerShape(16.dp))
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SheetIconBadge(icon = Icons.Default.CheckCircle, tint = c.primary)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Up to Date", color = c.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                "Flip Native v${BuildConfig.VERSION_NAME} is the latest build.",
                                color = c.textMuted,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 36dp rounded icon container shared by the sheet header and status cards. */
@Composable
private fun SheetIconBadge(
    icon: ImageVector,
    tint: Color,
    containerColor: Color = tint.copy(alpha = 0.12f),
    borderColor: Color = tint.copy(alpha = 0.28f)
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}
