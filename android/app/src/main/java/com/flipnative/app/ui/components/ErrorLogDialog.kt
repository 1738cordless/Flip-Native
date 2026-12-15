package com.flipnative.app.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.ui.theme.FlipColors

data class ErrorPrompt(
    val title: String,
    val message: String
)

/**
 * Contextual diagnostic prompt — ONLY shown when a build fails, a game fails to launch,
 * or a crash occurs. Keeps the main UI 100% free of a Logs tab.
 */
@Composable
fun ErrorLogDialog(
    error: ErrorPrompt,
    onShareLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = FlipColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(20.dp),
        icon = { Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = c.danger) },
        title = { Text(error.title, color = c.text, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = { Text(error.message, color = c.textMuted, fontSize = 13.sp) },
        confirmButton = {
            Button(onClick = {
                onShareLogs()
                onDismiss()
            }, shape = RoundedCornerShape(10.dp)) {
                Text("Share Logs", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Dismiss", color = c.textMuted)
            }
        }
    )
}
