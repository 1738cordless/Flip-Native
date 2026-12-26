package com.flipnative.app.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.ArtworkManager
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.LocalFlipReduceMotion

/**
 * Cinematic Nintendo DS / DSi Game Launch & Loading Screen:
 *  - Full-bleed blurred scraped game background with slow Ken Burns atmospheric drift
 *  - Dynamic ambient accent color extracted from the game's own cover art / icon
 *  - Bottom-left editorial title, metadata, hardware pills & animated fluid progress bar
 *  - Bottom-right transparent 3D Nintendo DS cartridge spinning smoothly 360° with orbital ring
 */
@Composable
fun GameLoadingOverlay(
    game: GameEntry,
    stage: String,
    shaderLabel: String,
    dualScreenActive: Boolean,
    useBlurredBackground: Boolean = true,
    autoScrapeArtwork: Boolean = true
) {
    val context = LocalContext.current
    val reduceMotion = LocalFlipReduceMotion.current
    val compact = LocalConfiguration.current.screenHeightDp < 460

    var blurredBitmap by remember(game.id) { mutableStateOf<Bitmap?>(null) }
    var cartArtRev by remember(game.id) { mutableIntStateOf(0) }
    var accentColor by remember(game.id) {
        mutableStateOf(Color(ArtworkManager.extractAccentColor(game.icon)))
    }

    LaunchedEffect(game.id, useBlurredBackground, autoScrapeArtwork) {
        if (useBlurredBackground) {
            val rawBg = ArtworkManager.loadGameBackground(context, game.gameCode, game.cleanTitle, allowNetwork = autoScrapeArtwork)
            if (rawBg != null) {
                accentColor = Color(ArtworkManager.extractAccentColor(rawBg))
                cartArtRev++
            }
            blurredBitmap = ArtworkManager.loadBlurredBackground(context, game.gameCode, game.cleanTitle, allowNetwork = autoScrapeArtwork)
        } else if (autoScrapeArtwork) {
            if (ArtworkManager.fetchOrLoadBoxArt(context, game.gameCode, allowNetwork = true) != null) {
                cartArtRev++
            }
        }
    }

    val infinite = rememberInfiniteTransition(label = "loadingAnim")
    val kenBurnsScale by infinite.animateFloat(
        initialValue = 1.08f,
        targetValue = if (reduceMotion) 1.08f else 1.16f,
        animationSpec = infiniteRepeatable(tween(7500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "kenBurns"
    )
    val shimmerProgress by infinite.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(tween(1550, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "barShimmer"
    )
    val orbitAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "orbitRing"
    )
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseText"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050609))
    ) {
        // 1. Dynamic ambient color wash (instant frame-0 backdrop while blurred art resolves)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.30f),
                            Color(0xFF0A0C12),
                            Color(0xFF040507)
                        ),
                        center = Offset(0.55f, 0.35f),
                        radius = 1200f
                    )
                )
        )

        // 2. Full-bleed blurred scraped game background with slow Ken Burns drift
        AnimatedVisibility(
            visible = blurredBitmap != null,
            enter = fadeIn(tween(420)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize()
        ) {
            blurredBitmap?.takeIf { !it.isRecycled }?.let { bmp ->
                val extraBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(12.dp) else Modifier
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = kenBurnsScale
                            scaleY = kenBurnsScale
                        }
                        .then(extraBlur)
                )
            }
        }

        // 3. Cinematic dark gradient vignette scrim so foreground UI pops cleanly
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x70040509),
                        0.38f to Color(0x52040509),
                        0.72f to Color(0xBA040509),
                        1.0f to Color(0xF0040508)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color(0x99040509),
                        0.48f to Color.Transparent,
                        1.0f to Color(0x7A040509)
                    )
                )
        )

        // Subtle luminous accent horizon along the very bottom edge
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, accentColor.copy(alpha = 0.65f), Color.Transparent)
                    )
                )
        )

        // 4. Top-Left Minimalist Brand & Hardware Status Pill
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = if (compact) 20.dp else 28.dp, vertical = if (compact) 16.dp else 22.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0x6E0B0D14))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Minimal dual-screen mark
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Box(Modifier.width(12.dp).height(4.dp).clip(RoundedCornerShape(1.5.dp)).background(accentColor))
                Box(Modifier.offset(x = 3.dp).width(12.dp).height(4.dp).clip(RoundedCornerShape(1.5.dp)).background(Color.White.copy(alpha = 0.9f)))
            }
            Text(
                text = "FLIP NATIVE",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.4.sp
            )
            Box(Modifier.size(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f)))
            Text(
                text = buildString {
                    append(if (game.profile.jitEnabled) "ARM64 JIT" else "INTERPRETER")
                    if (shaderLabel.isNotBlank()) append("  •  $shaderLabel")
                    if (dualScreenActive) append("  •  DUAL SCREEN")
                },
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
                maxLines = 1
            )
        }

        // 5. Bottom-Left Editorial Game Info & Fluid Loading Bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(if (compact) 0.68f else 0.64f)
                .padding(
                    start = if (compact) 22.dp else 32.dp,
                    bottom = if (compact) 22.dp else 34.dp,
                    end = 16.dp
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)
        ) {
            // System / Game Code / Playtime metadata chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LoadingMetaChip(
                    text = if (game.system.contains("DSi", ignoreCase = true)) "NINTENDO DSi" else "NINTENDO DS",
                    accent = accentColor,
                    filled = true
                )
                LoadingMetaChip(text = game.gameCode.uppercase(), accent = accentColor)
                val sizeMb = (game.sizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
                LoadingMetaChip(text = "$sizeMb MB", accent = accentColor)
                if (game.playTimeSeconds >= 60L) {
                    LoadingMetaChip(text = formatPlayTimeCompact(game.playTimeSeconds), accent = accentColor)
                }
            }

            // Hero Game Title
            Text(
                text = game.cleanTitle,
                color = Color.White,
                style = TextStyle(
                    fontSize = if (compact) 22.sp else 28.sp,
                    lineHeight = if (compact) 25.sp else 32.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.4).sp,
                    shadow = Shadow(color = Color.Black.copy(alpha = 0.65f), offset = Offset(0f, 3f), blurRadius = 10f)
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Subtitle (publisher / genre / year)
            val metaLine = buildList {
                if (game.publisher.isNotBlank() && game.publisher != "Nintendo DS") add(game.publisher)
                if (game.genre.isNotBlank() && game.genre != "Nintendo DS") add(game.genre)
                if (game.releaseYear > 1990) add(game.releaseYear.toString())
            }.joinToString("  •  ")
            if (metaLine.isNotBlank()) {
                Text(
                    text = metaLine,
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = if (compact) 11.sp else 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(if (compact) 2.dp else 4.dp))

            // Fluid luminous loading bar
            Canvas(
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .height(3.5.dp)
            ) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.16f),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
                val barW = size.width * 0.38f
                val startX = (size.width * shimmerProgress) - barW * 0.5f
                val clampedStart = startX.coerceIn(0f, size.width)
                val clampedEnd = (startX + barW).coerceIn(0f, size.width)
                if (clampedEnd > clampedStart) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.15f),
                                accentColor,
                                Color.White
                            ),
                            startX = clampedStart,
                            endX = clampedEnd
                        ),
                        topLeft = Offset(clampedStart, 0f),
                        size = Size(clampedEnd - clampedStart, size.height),
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                    )
                }
            }

            Text(
                text = stage.ifBlank { "Preparing Nintendo DS hardware…" },
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
                maxLines = 1
            )
        }

        // 6. Bottom-Right Spinning 360° 3D DS Cartridge Loading Indicator
        val cartBoxSize = if (compact) 116.dp else 148.dp
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = if (compact) 18.dp else 28.dp,
                    bottom = if (compact) 14.dp else 24.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box(
                modifier = Modifier.size(cartBoxSize),
                contentAlignment = Alignment.Center
            ) {
                // Subtle orbital progress ring cradling the bottom-right 3D cartridge
                Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                    val strokePx = 1.6.dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.08f),
                        style = Stroke(width = strokePx)
                    )
                    if (!reduceMotion) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.68f to Color.Transparent,
                                0.90f to accentColor.copy(alpha = 0.72f),
                                1.0f to Color.White.copy(alpha = 0.92f)
                            ),
                            startAngle = orbitAngle,
                            sweepAngle = 115f,
                            useCenter = false,
                            style = Stroke(width = strokePx * 1.4f, cap = StrokeCap.Round)
                        )
                    }
                }

                // Transparent, studio-lit 3D Nintendo DS cartridge spinning smoothly 360°
                Cartridge3D(
                    game = game,
                    backgroundColor = Color.Transparent,
                    spin = true,
                    spinPeriodMs = if (reduceMotion) 12000L else 3000L,
                    transparent = true,
                    interactive = false,
                    artworkRevision = cartArtRev,
                    modifier = Modifier.size(cartBoxSize * 0.84f)
                )
            }

            Text(
                text = "LOADING",
                color = Color.White.copy(alpha = pulseAlpha * 0.82f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.2.sp
            )
        }
    }
}

@Composable
private fun LoadingMetaChip(text: String, accent: Color, filled: Boolean = false) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (filled) accent.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f))
            .border(
                1.dp,
                if (filled) accent.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.16f),
                RoundedCornerShape(7.dp)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = if (filled) Color.White else Color.White.copy(alpha = 0.86f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.8.sp,
            maxLines = 1
        )
    }
}

fun formatPlayTimeCompact(seconds: Long): String {
    val mins = seconds / 60L
    val hrs = mins / 60L
    val remMins = mins % 60L
    return when {
        hrs > 0 -> "${hrs}h ${remMins}m"
        mins > 0 -> "${mins}m"
        else -> "<1m"
    }
}
