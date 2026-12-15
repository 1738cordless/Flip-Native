package com.flipnative.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.LogManager
import com.flipnative.app.ui.theme.*

@Composable
fun LogsScreen(onNotify: (String) -> Unit) {
    val context = LocalContext.current
    var reportText by remember { mutableStateOf(LogManager.buildFullReport(context)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FlipBg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Diagnostics & Logs", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = FlipText)
        Text(
            "Share this report if a game crashes, stutters, or fails to build.",
            color = FlipTextMuted,
            fontSize = 12.sp
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { LogManager.shareLogs(context) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Share Logs")
            }
            FilledTonalButton(
                onClick = {
                    LogManager.copyToClipboard(context)
                    onNotify("Logs copied to clipboard")
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Copy")
            }
            IconButton(onClick = { reportText = LogManager.buildFullReport(context) }) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = FlipPrimary)
            }
            IconButton(onClick = {
                LogManager.clearAll()
                reportText = LogManager.buildFullReport(context)
                onNotify("Logs cleared")
            }) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear", tint = FlipRed)
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = FlipSurface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            Text(
                text = reportText,
                color = FlipText,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState())
            )
        }
        Spacer(Modifier.height(64.dp))
    }
}
