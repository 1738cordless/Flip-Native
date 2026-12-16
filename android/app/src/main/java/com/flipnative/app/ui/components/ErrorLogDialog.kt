package com.flipnative.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ErrorLogDialog(
    error: ErrorPrompt,
    onShareLogs: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = FlipColors.current
    val cardShape = RoundedCornerShape(20.dp)
    val buttonShape = RoundedCornerShape(13.dp)
    var shareFocused by remember { mutableStateOf(false) }
    var dismissFocused by remember { mutableStateOf(false) }
    val handleShare: () -> Unit = {
        onShareLogs()
        onDismiss()
    }

    BasicAlertDialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(),
                shape = cardShape,
                color = c.surface,
                contentColor = c.text,
                border = BorderStroke(1.dp, c.border),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(c.danger.copy(alpha = 0.12f))
                            .border(1.dp, c.danger.copy(alpha = 0.32f), RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = c.danger,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Text(
                        error.title,
                        color = c.text,
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        error.message,
                        color = c.textMuted,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState())
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .flipFocusOutline(
                                    focused = dismissFocused,
                                    cornerRadius = 13.dp,
                                    unfocusedColor = Color.Transparent
                                )
                                .onFocusChanged { dismissFocused = it.isFocused }
                                .flipControllerConfirm(onClick = onDismiss),
                            shape = buttonShape,
                            border = BorderStroke(1.dp, if (dismissFocused) c.borderStrong else c.border),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = c.text
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) {
                            Text(
                                "Dismiss",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = handleShare,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .flipFocusOutline(
                                    focused = shareFocused,
                                    cornerRadius = 13.dp,
                                    unfocusedColor = Color.Transparent
                                )
                                .onFocusChanged { shareFocused = it.isFocused }
                                .flipControllerConfirm(onClick = handleShare),
                            shape = buttonShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.primary,
                                contentColor = c.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
                        ) {
                            Text(
                                "Share Logs",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
