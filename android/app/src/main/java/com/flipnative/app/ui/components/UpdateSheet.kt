package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.BuildConfig
import com.flipnative.app.data.DownloadProgress
import com.flipnative.app.data.ReleaseInfo
import com.flipnative.app.data.UpdateManager
import com.flipnative.app.ui.theme.*
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet(
    initialRelease: ReleaseInfo?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var release by remember { mutableStateOf(initialRelease) }
    var checking by remember { mutableStateOf(initialRelease == null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<DownloadProgress?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (release == null) {
            checking = true
            UpdateManager.checkForUpdate()
                .onSuccess { release = it }
                .onFailure { errorMsg = it.message ?: "Could not reach GitHub" }
            checking = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!downloading) onDismiss() },
        containerColor = FlipSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.SystemUpdate, contentDescription = null, tint = FlipPrimary, modifier = Modifier.size(24.dp))
                Column {
                    Text("Flip Native Updater", color = FlipText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Installed: v${BuildConfig.VERSION_NAME}", color = FlipTextMuted, fontSize = 12.sp)
                }
            }

            if (checking) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 12.dp)
                ) {
                    CircularProgressIndicator(color = FlipPrimary, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text("Checking GitHub releases...", color = FlipTextMuted, fontSize = 13.sp)
                }
            } else if (errorMsg != null) {
                Text(errorMsg!!, color = FlipRed, fontSize = 13.sp)
                OutlinedButton(
                    onClick = {
                        errorMsg = null
                        checking = true
                        scope.launch {
                            UpdateManager.checkForUpdate()
                                .onSuccess { release = it }
                                .onFailure { errorMsg = it.message ?: "Update check failed" }
                            checking = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Retry") }
            } else {
                val rel = release
                if (rel != null && rel.isNewer) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(FlipBg)
                            .border(1.dp, FlipBorder, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            "v${BuildConfig.VERSION_NAME}  →  v${rel.versionName}",
                            color = FlipPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(rel.releaseNotes, color = FlipTextMuted, fontSize = 12.sp, maxLines = 6)
                    }

                    if (downloading) {
                        val p = progress
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { p?.fraction ?: 0f },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                color = FlipPrimary,
                                trackColor = FlipSurfaceVariant
                            )
                            val mbDone = (p?.downloadedBytes ?: 0L) / (1024f * 1024f)
                            val mbTot = (p?.totalBytes ?: 0L) / (1024f * 1024f)
                            Text(
                                if (mbTot > 0f) "Downloading %.1f / %.1f MB (%d%%)".format(mbDone, mbTot, ((p?.fraction ?: 0f) * 100).toInt())
                                else "Downloading %.1f MB...".format(mbDone),
                                color = FlipTextMuted,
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
                            .background(FlipBg)
                            .border(1.dp, FlipBorder, RoundedCornerShape(16.dp))
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = FlipPrimary)
                        Column {
                            Text("Up to Date", color = FlipText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Flip Native v${BuildConfig.VERSION_NAME} is the latest version.", color = FlipTextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}
