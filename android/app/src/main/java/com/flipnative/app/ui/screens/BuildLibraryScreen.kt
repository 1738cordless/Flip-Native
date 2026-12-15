package com.flipnative.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.BuildManager
import com.flipnative.app.data.BuildProgress
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.components.DsCartridgeCover
import com.flipnative.app.ui.components.FlipBackButton
import com.flipnative.app.ui.components.flipControllerClick
import com.flipnative.app.ui.components.flipControllerConfirm
import com.flipnative.app.ui.components.flipFocusOutline
import com.flipnative.app.ui.theme.FlipColors
import kotlinx.coroutines.launch

/**
 * "Build a Library": a clean multi-select workbench that compiles every selected game into a
 * native build in one pass. Users choose globally whether original .nds files are kept or
 * deleted after verified build, and can override keep/delete per selected game.
 */
@Composable
fun BuildLibraryScreen(
    games: List<GameEntry>,
    buildManager: BuildManager,
    onBack: () -> Unit,
    onBuildChanged: () -> Unit,
    onReportError: (String, String) -> Unit
) {
    val c = FlipColors.current
    val scope = rememberCoroutineScope()

    val supported = remember(games) {
        games.filter { it.isSupported }.sortedBy { it.cleanTitle.lowercase() }
    }
    val buildable = remember(supported) { supported.filter { !it.isBuilt } }
    val builtCount = supported.count { it.isBuilt }

    var selected by remember { mutableStateOf(setOf<String>()) }
    var globalDelete by remember { mutableStateOf(false) }
    var perGameDelete by remember { mutableStateOf(mapOf<String, Boolean>()) }

    var building by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(listOf<GameEntry>()) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var currentProgress by remember { mutableStateOf<BuildProgress?>(null) }
    var outcomes by remember { mutableStateOf(mapOf<String, Boolean>()) }
    var failureMessages by remember { mutableStateOf(listOf<String>()) }
    var finishedSummary by remember { mutableStateOf<String?>(null) }

    // Keep selection valid across rescans (built games or removed ROMs drop out)
    LaunchedEffect(supported.map { it.id + ":" + it.isBuilt }) {
        val validUnbuilt = supported.filter { !it.isBuilt }.map { it.id }.toSet()
        selected = selected.intersect(validUnbuilt)
    }

    BackHandler {
        if (!building) onBack()
    }

    fun startBuild() {
        if (building || selected.isEmpty()) return
        val q = supported.filter { it.id in selected && !it.isBuilt }
        if (q.isEmpty()) return
        building = true
        queue = q
        currentIndex = 0
        currentProgress = null
        outcomes = emptyMap()
        failureMessages = emptyList()
        finishedSummary = null
        scope.launch {
            var okCount = 0
            val failures = mutableListOf<String>()
            q.forEachIndexed { idx, game ->
                currentIndex = idx
                currentProgress = null
                val deleteOriginal = perGameDelete[game.id] ?: globalDelete
                val res = buildManager.compileNativeBuild(game, deleteOriginal) { p ->
                    currentProgress = p
                }
                outcomes = outcomes + (game.id to res.success)
                if (res.success) {
                    okCount++
                } else {
                    failures.add("${game.cleanTitle}: ${res.error ?: "Unknown error"}")
                    failureMessages = failures.toList()
                }
            }
            building = false
            currentProgress = null
            finishedSummary = if (failures.isEmpty()) {
                "All $okCount ${if (okCount == 1) "build" else "builds"} completed successfully."
            } else {
                "Built $okCount of ${q.size} games • ${failures.size} failed."
            }
            if (okCount > 0) onBuildChanged()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp)
                .padding(top = 10.dp, bottom = 10.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            ) {
                FlipBackButton(enabled = !building, onClick = onBack)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Build a Library", color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Text(
                        if (building) "Compiling native builds — keep Flip Native open"
                        else "Select games and compile native builds in one pass",
                        color = c.textMuted,
                        fontSize = 11.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                ) {
                    Text(
                        "$builtCount / ${supported.size} BUILT",
                        color = c.textDim,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.7.sp
                    )
                }
            }

            AnimatedVisibility(
                visible = building,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                if (building) {
                    val active = queue.getOrNull(currentIndex)
                    val fraction = if (queue.isEmpty()) 0f else {
                        ((currentIndex + (currentProgress?.progress ?: 0f)) / queue.size).coerceIn(0f, 1f)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(c.surface)
                            .border(1.dp, c.borderStrong, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (active != null) {
                                DsCartridgeCover(game = active, modifier = Modifier.width(42.dp))
                            } else {
                                Box(
                                    modifier = Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(c.bg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Build, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "COMPILING NATIVE BUILDS",
                                    color = c.textDim,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.9.sp
                                )
                                Text(
                                    active?.cleanTitle ?: "Preparing build queue",
                                    color = c.text,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    currentProgress?.stage ?: "Preparing ROM payload",
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "${(fraction * 100).toInt()}%",
                                    color = c.text,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    "${currentIndex + 1} / ${queue.size}",
                                    color = c.textDim,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = c.primary,
                            trackColor = c.surfaceVariant
                        )
                        Text(
                            currentProgress?.detail ?: "Building AOT block index & verifying CRC32…",
                            color = c.textDim,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (building) {
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp)
                ) {
                    items(queue, key = { it.id }) { g ->
                        val idx = queue.indexOf(g)
                        val done = outcomes[g.id]
                        val statusText = when {
                            done == true -> "BUILT"
                            done == false -> "FAILED"
                            idx == currentIndex -> "BUILDING…"
                            else -> "QUEUED"
                        }
                        BuildQueueStatusRow(
                            game = g,
                            statusText = statusText,
                            failed = done == false,
                            current = idx == currentIndex && done == null
                        )
                    }
                }
                Text(
                    "Keep Flip Native open while builds compile. You can change .nds keep/delete next time.",
                    color = c.textDim,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
            } else {
                // Global keep/delete card for original .nds files
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(18.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "ORIGINAL .NDS FILES",
                            color = c.textDim,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.9.sp
                        )
                        Text(
                            "After verified build",
                            color = c.textDim,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ChoiceSegment(
                            label = "KEEP .NDS",
                            subtitle = "Files stay where they are",
                            selected = !globalDelete,
                            modifier = Modifier.weight(1f)
                        ) {
                            globalDelete = false
                            perGameDelete = emptyMap()
                            finishedSummary = null
                        }
                        ChoiceSegment(
                            label = "DELETE .NDS",
                            subtitle = "Free space after verified build",
                            selected = globalDelete,
                            modifier = Modifier.weight(1f)
                        ) {
                            globalDelete = true
                            perGameDelete = emptyMap()
                            finishedSummary = null
                        }
                    }
                    Text(
                        "Override any selected game individually from its card below.",
                        color = c.textDim,
                        fontSize = 9.5.sp,
                        lineHeight = 13.sp
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Selection toolbar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "${selected.size} SELECTED • ${buildable.size} READY",
                        color = c.textDim,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.7.sp,
                        modifier = Modifier.weight(1f)
                    )
                    SmallActionChip(
                        label = "SELECT ALL",
                        enabled = buildable.isNotEmpty()
                    ) {
                        selected = buildable.map { it.id }.toSet()
                        finishedSummary = null
                    }
                    SmallActionChip(
                        label = "CLEAR",
                        enabled = selected.isNotEmpty()
                    ) {
                        selected = emptySet()
                        perGameDelete = emptyMap()
                        finishedSummary = null
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 14.dp)
                ) {
                    if (finishedSummary != null) {
                        item(key = "summary") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(c.surface)
                                    .border(
                                        1.dp,
                                        if (failureMessages.isEmpty()) c.borderStrong else c.danger.copy(alpha = 0.6f),
                                        RoundedCornerShape(15.dp)
                                    )
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        if (failureMessages.isEmpty()) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (failureMessages.isEmpty()) c.primary else c.danger,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        finishedSummary ?: "",
                                        color = c.text,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                failureMessages.forEach { msg ->
                                    Text(
                                        msg,
                                        color = c.danger,
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (supported.isEmpty()) {
                        item(key = "empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.VideogameAsset, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(32.dp))
                                Text("No supported games found", color = c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    "Add your .nds folder in Settings → Storage & Folders first.",
                                    color = c.textMuted,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    items(supported, key = { it.id }) { g ->
                        val effectiveDelete = perGameDelete[g.id] ?: globalDelete
                        BuildSelectRow(
                            game = g,
                            selected = g.id in selected,
                            built = g.isBuilt,
                            deleteOriginal = effectiveDelete,
                            overridden = perGameDelete.containsKey(g.id),
                            onToggleSelect = {
                                if (!g.isBuilt) {
                                    selected = if (g.id in selected) selected - g.id else selected + g.id
                                    if (g.id !in selected) perGameDelete = perGameDelete - g.id
                                    finishedSummary = null
                                }
                            },
                            onToggleDelete = {
                                val next = !effectiveDelete
                                perGameDelete = if (next == globalDelete) {
                                    perGameDelete - g.id
                                } else {
                                    perGameDelete + (g.id to next)
                                }
                            }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                FocusedPrimaryButton(
                    text = when {
                        selected.isEmpty() -> "SELECT GAMES TO BUILD"
                        selected.size == 1 -> "BUILD 1 SELECTED GAME"
                        else -> "BUILD ${selected.size} SELECTED GAMES"
                    },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    onClick = { startBuild() }
                )
                Text(
                    "Builds save to Builds/<Game Name>/ and can be launched directly from your library",
                    color = c.textDim,
                    fontSize = 9.5.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ChoiceSegment(
    label: String,
    subtitle: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 12.dp,
                unfocusedColor = if (selected) c.primary else c.border
            )
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.primary else c.bg)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            label,
            color = if (selected) c.onPrimary else c.text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.6.sp
        )
        Text(
            subtitle,
            color = if (selected) c.onPrimary.copy(alpha = 0.7f) else c.textMuted,
            fontSize = 9.5.sp,
            lineHeight = 12.sp
        )
    }
}

@Composable
private fun SmallActionChip(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.45f)
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 9.dp, unfocusedColor = c.border)
            .clip(RoundedCornerShape(9.dp))
            .background(c.surface)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(enabled = enabled, onClickLabel = label) { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = c.textMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
    }
}

@Composable
private fun BuildSelectRow(
    game: GameEntry,
    selected: Boolean,
    built: Boolean,
    deleteOriginal: Boolean,
    overridden: Boolean,
    onToggleSelect: () -> Unit,
    onToggleDelete: () -> Unit
) {
    val c = FlipColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(15.dp)
    val isDsi = game.system.contains("DSi", ignoreCase = true)
    val sizeMb = (game.sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (built) 0.58f else 1f)
            .flipFocusOutline(
                focused = focused,
                cornerRadius = 15.dp,
                unfocusedColor = when {
                    selected -> c.primary
                    else -> c.border
                }
            )
            .clip(shape)
            .background(if (selected) c.surfaceElevated else c.surface)
            .border(1.dp, if (selected) c.borderStrong else c.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerClick(
                enabled = !built,
                onClickLabel = if (selected) "Deselect ${game.cleanTitle}" else "Select ${game.cleanTitle}"
            ) { onToggleSelect() }
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // Custom checkbox
        Box(
            modifier = Modifier
                .size(21.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (selected) c.primary else if (built) c.surfaceVariant else Color.Transparent)
                .border(
                    width = 1.5.dp,
                    color = if (selected || built) c.primary else c.borderStrong,
                    shape = RoundedCornerShape(6.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = c.onPrimary, modifier = Modifier.size(14.dp))
            } else if (built) {
                Icon(Icons.Default.Check, contentDescription = null, tint = c.textDim, modifier = Modifier.size(12.dp))
            }
        }

        // Authentic mini cartridge cover
        Box(
            modifier = Modifier.width(42.dp),
            contentAlignment = Alignment.Center
        ) {
            DsCartridgeCover(game = game, modifier = Modifier.fillMaxWidth())
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = game.cleanTitle,
                color = if (built) c.textMuted else c.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.sp
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = buildString {
                        append(if (isDsi) "DSi" else "DS")
                        append(" • ")
                        append(sizeMb)
                        append(" MB • ")
                        append(game.gameCode)
                    },
                    color = c.textDim,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                if (selected && !built) {
                    var chipFocused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .flipFocusOutline(
                                focused = chipFocused,
                                cornerRadius = 7.dp,
                                unfocusedColor = if (deleteOriginal) c.primary else c.borderStrong
                            )
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (deleteOriginal) c.primary else c.bg)
                            .onFocusChanged { chipFocused = it.isFocused }
                            .flipControllerClick(onClickLabel = "Toggle original .nds handling for ${game.cleanTitle}") {
                                onToggleDelete()
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = (if (deleteOriginal) "DELETE .NDS" else "KEEP .NDS") + if (overridden) " *" else "",
                            color = if (deleteOriginal) c.onPrimary else c.textMuted,
                            fontSize = 7.8.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (built) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.bg)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 7.dp, vertical = 4.dp)
            ) {
                Text(
                    "BUILT",
                    color = c.textDim,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
            }
        }
    }
}

@Composable
private fun BuildQueueStatusRow(
    game: GameEntry,
    statusText: String,
    failed: Boolean,
    current: Boolean
) {
    val c = FlipColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.surface)
            .border(1.dp, if (current) c.borderStrong else c.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        if (current) {
            CircularProgressIndicator(
                color = c.primary,
                strokeWidth = 2.dp,
                modifier = Modifier.size(17.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (failed) c.danger.copy(alpha = 0.18f) else c.surfaceElevated)
                    .border(0.5.dp, if (failed) c.danger else c.border, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (failed) Icons.Default.ErrorOutline else Icons.Default.Check,
                    contentDescription = null,
                    tint = if (failed) c.danger else c.textMuted,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        DsCartridgeCover(game = game, modifier = Modifier.width(32.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = game.cleanTitle,
                color = c.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = game.gameCode,
                color = c.textDim,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
        }
        Text(
            text = statusText,
            color = if (failed) c.danger else if (current) c.text else c.textDim,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.6.sp
        )
    }
}

@Composable
private fun FocusedPrimaryButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .flipFocusOutline(focused = focused && enabled, cornerRadius = 14.dp, unfocusedColor = Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .flipControllerConfirm(enabled = enabled) { onClick() }
    ) {
        Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(7.dp))
        Text(text, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp, fontSize = 12.5.sp)
    }
}
