package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.BuildManager
import com.flipnative.app.data.BuildProgress
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.components.DsCartridgeCover
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import kotlinx.coroutines.launch

/**
 * Centered floating game popup: cartridge hero, clean metadata strip, optional inline
 * native-build compilation, and full controller focus with B-to-close support.
 */
@Composable
fun FloatingGamePopup(
    game: GameEntry,
    alwaysDirectLaunch: Boolean,
    buildManager: BuildManager,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onOpenProfile: () -> Unit,
    onBuildSuccess: () -> Unit,
    onBuildError: (String) -> Unit
) {
    val c = FlipColors.current
    val scope = rememberCoroutineScope()
    var removeOriginal by remember(game.id) { mutableStateOf(false) }
    var building by remember(game.id) { mutableStateOf(false) }
    var buildProgress by remember(game.id) { mutableStateOf<BuildProgress?>(null) }
    var justBuilt by remember(game.id) { mutableStateOf(game.isBuilt) }

    val primaryFocusRequester = remember { FocusRequester() }
    val directPreferred = alwaysDirectLaunch || game.profile.directLaunchFromRom
    val isDsi = game.system.contains("DSi", ignoreCase = true)
    val sizeMb = (game.sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
    val aotBlocks = game.arm9AotBlocks + game.arm7AotBlocks

    // Controller B / Back closes the popup cleanly; while building, back is consumed (no dismissal)
    BackHandler {
        if (!building) onDismiss()
    }

    fun startBuild() {
        if (building) return
        building = true
        buildProgress = null
        scope.launch {
            val res = buildManager.compileNativeBuild(game, removeOriginal) { p ->
                buildProgress = p
            }
            building = false
            if (res.success) {
                justBuilt = true
                onBuildSuccess()
            } else {
                onBuildError(res.error ?: "Unknown error")
            }
        }
    }

    // Land controller focus on the primary action when opening and when build state flips
    LaunchedEffect(game.id) {
        runCatching { primaryFocusRequester.requestFocus() }
    }
    LaunchedEffect(justBuilt, building) {
        if (!building) {
            kotlinx.coroutines.delay(80)
            runCatching { primaryFocusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xC2000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { if (!building) onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = true,
            enter = scaleIn(
                initialScale = 0.93f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy)
            ) + fadeIn(tween(150)),
            exit = scaleOut(targetScale = 0.95f) + fadeOut(tween(110))
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 18.dp)
                    .fillMaxWidth()
                    .widthIn(max = 430.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(c.surface)
                    .border(1.dp, c.borderStrong, RoundedCornerShape(24.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .animateContentSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header: cartridge hero + clean title + metadata chips
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    DsCartridgeCover(
                        game = game,
                        modifier = Modifier.width(92.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = game.cleanTitle,
                            color = c.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            lineHeight = 19.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${game.publisher} • ${game.genre} • ${game.releaseYear}",
                            color = c.textMuted,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            MetaChip(if (isDsi) "NINTENDO DSi" else "NINTENDO DS")
                            MetaChip(
                                text = when {
                                    justBuilt -> "NATIVE BUILD"
                                    directPreferred -> "DIRECT ROM"
                                    else -> "ROM"
                                },
                                emphasized = justBuilt
                            )
                        }
                    }
                }

                // Compact metadata strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(c.bg)
                        .border(1.dp, c.border, RoundedCornerShape(13.dp))
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PopupMeta("SYSTEM", if (isDsi) "DSi" else "DS")
                    PopupMeta("SIZE", "$sizeMb MB")
                    PopupMeta("CODE", game.gameCode)
                    PopupMeta(
                        label = "STATE",
                        value = when {
                            justBuilt -> "BUILT"
                            building -> "BUILDING"
                            else -> "ROM"
                        }
                    )
                }

                if (justBuilt && aotBlocks > 0) {
                    Text(
                        text = "Native build ready • $aotBlocks ARM9/ARM7 AOT blocks indexed",
                        color = c.textDim,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (building) {
                    BuildProgressPanel(buildProgress)
                } else {
                    // Optional cleanup toggle before compiling a build
                    if (!justBuilt && !game.sourceUri.isNullOrBlank()) {
                        var checkFocused by remember { mutableStateOf(false) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .flipFocusOutline(
                                    focused = checkFocused,
                                    cornerRadius = 10.dp,
                                    unfocusedColor = Color.Transparent
                                )
                                .onFocusChanged { checkFocused = it.isFocused }
                                .focusable()
                                .clickable { removeOriginal = !removeOriginal }
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                        ) {
                            Checkbox(
                                checked = removeOriginal,
                                onCheckedChange = { removeOriginal = it }
                            )
                            Text(
                                "Remove original .nds after verified build",
                                color = c.textMuted,
                                fontSize = 11.sp
                            )
                        }
                    }

                    // Primary action
                    var primaryFocused by remember { mutableStateOf(false) }
                    val primaryChain = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .focusRequester(primaryFocusRequester)
                        .flipFocusOutline(
                            focused = primaryFocused,
                            cornerRadius = 12.dp,
                            unfocusedColor = Color.Transparent
                        )
                        .onFocusChanged { primaryFocused = it.isFocused }

                    when {
                        justBuilt -> Button(
                            onClick = onPlay,
                            modifier = primaryChain,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "PLAY NATIVE BUILD",
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp,
                                fontSize = 13.sp
                            )
                        }

                        directPreferred -> Button(
                            onClick = onPlay,
                            modifier = primaryChain,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "LAUNCH FROM ROM",
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp,
                                fontSize = 13.sp
                            )
                        }

                        else -> Button(
                            onClick = { startBuild() },
                            modifier = primaryChain,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "MAKE NATIVE BUILD",
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp,
                                fontSize = 13.sp
                            )
                        }
                    }

                    // Secondary actions
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        var leftFocused by remember { mutableStateOf(false) }
                        var rightFocused by remember { mutableStateOf(false) }
                        val btnHeight = 42.dp

                        when {
                            justBuilt -> OutlinedButton(
                                onClick = {
                                    if (buildManager.deleteBuild(game)) {
                                        justBuilt = false
                                        buildProgress = null
                                        onBuildSuccess()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(btnHeight)
                                    .flipFocusOutline(leftFocused, 11.dp, Color.Transparent)
                                    .onFocusChanged { leftFocused = it.isFocused },
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text("Delete Build", fontSize = 12.sp, color = c.danger)
                            }

                            directPreferred -> OutlinedButton(
                                onClick = { startBuild() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(btnHeight)
                                    .flipFocusOutline(leftFocused, 11.dp, Color.Transparent)
                                    .onFocusChanged { leftFocused = it.isFocused },
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text("Make Build", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }

                            else -> OutlinedButton(
                                onClick = onPlay,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(btnHeight)
                                    .flipFocusOutline(leftFocused, 11.dp, Color.Transparent)
                                    .onFocusChanged { leftFocused = it.isFocused },
                                shape = RoundedCornerShape(11.dp)
                            ) {
                                Text("Direct Play", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenProfile,
                            modifier = Modifier
                                .weight(1f)
                                .height(btnHeight)
                                .flipFocusOutline(rightFocused, 11.dp, Color.Transparent)
                                .onFocusChanged { rightFocused = it.isFocused },
                            shape = RoundedCornerShape(11.dp)
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Config", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildProgressPanel(progress: BuildProgress?) {
    val c = FlipColors.current
    val fraction = (progress?.progress ?: 0f).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = progress?.stage ?: "Preparing native build",
                color = c.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${(fraction * 100).toInt()}%",
                color = c.textMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = c.primary,
            trackColor = c.surfaceVariant
        )
        Text(
            text = progress?.detail ?: "Indexing ARM9 & ARM7 code blocks…",
            color = c.textDim,
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MetaChip(text: String, emphasized: Boolean = false) {
    val c = FlipColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (emphasized) c.primary else c.surfaceElevated)
            .border(
                width = 0.5.dp,
                color = if (emphasized) c.primary else c.border,
                shape = RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = if (emphasized) c.onPrimary else c.textMuted,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun PopupMeta(label: String, value: String) {
    val c = FlipColors.current
    Column {
        Text(
            text = label,
            color = c.textDim,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp
        )
        Text(
            text = value,
            color = c.text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
