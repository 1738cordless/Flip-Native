package com.flipnative.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import com.flipnative.app.ui.theme.FlipColors

/** Compact swirl-outlined back button shared by secondary screens. */
@Composable
fun FlipBackButton(
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(36.dp)
            .flipFocusOutline(focused = focused, cornerRadius = 11.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(c.surface)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(enabled = enabled, onClick = onClick)
            .focusable(enabled)
            .clickable(enabled = enabled, onClickLabel = "Back") { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
            tint = if (enabled) c.text else c.textDim,
            modifier = Modifier.size(17.dp)
        )
    }
}
