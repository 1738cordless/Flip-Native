package com.flipnative.app.ui.components

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flipnative.app.data.ArtworkManager
import com.flipnative.app.model.GameEntry
import com.flipnative.app.ui.theme.LocalFlipReduceMotion

/**
 * Solid near-black launch backdrop shared by the Compose screen and the cartridge's GL clear color,
 * so the opaque 3D surface is pixel-identical to the surrounding screen (no seam, no alpha halo).
 */
private val LoadingBackground = Color(0xFF050506)

/**
 * Minimal game launch screen: a solid near-black backdrop showing ONLY the game title and a large,
 * smoothly spinning 3D cartridge.
 *
 * Clean, cinematic and minimal: the game's best available artwork fills the background as a soft
 * blurred full-bleed wash with a gentle drift and dark vignette, while the title and a smoothly
 * spinning transparent 3D cartridge sit centered on top. Artwork loading/blur runs off the main
 * thread and fades in cleanly; no chips, progress bars, stage text or orbital glow.
 *
 * Layout adapts to compact landscape (e.g. 731x411), small phones and portrait via BoxWithConstraints.
 * Reduce-motion turns off the one-shot enter fade/scale and slows the spin instead of stopping it.
 */
@Suppress("UNUSED_PARAMETER")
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
    val title = game.cleanTitle.trim().ifBlank { game.gameCode.trim().uppercase().ifBlank { "Flip Native" } }
    var blurredArt by remember(game.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(game.id, game.gameCode, game.cleanTitle, useBlurredBackground, autoScrapeArtwork) {
        blurredArt = null
        if (!useBlurredBackground) return@LaunchedEffect
        val loaded = runCatching {
            ArtworkManager.loadBlurredBackground(
                context = context.applicationContext,
                gameCode = game.gameCode,
                cleanTitle = game.cleanTitle,
                allowNetwork = autoScrapeArtwork
            )
        }.getOrNull()
        if (loaded != null && !loaded.isRecycled) blurredArt = loaded
    }

    // One-shot, subtle enter: title fades/rises, cartridge settles from 94% -> 100%. Skipped entirely
    // under reduce-motion (targets are already 1f on first composition, duration 0).
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val artAlpha by animateFloatAsState(
        targetValue = if (blurredArt != null) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 520, easing = FastOutSlowInEasing),
        label = "loadingArtAlpha"
    )
    val infinite = rememberInfiniteTransition(label = "loadingDrift")
    val driftScale by infinite.animateFloat(
        initialValue = 1.05f,
        targetValue = if (reduceMotion) 1.05f else 1.12f,
        animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing), RepeatMode.Reverse),
        label = "loadingDriftScale"
    )

    val titleAlpha by animateFloatAsState(
        targetValue = if (entered || reduceMotion) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 460, easing = FastOutSlowInEasing),
        label = "loadingTitleAlpha"
    )
    val cartScale by animateFloatAsState(
        targetValue = if (entered || reduceMotion) 1f else 0.94f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 560, easing = FastOutSlowInEasing),
        label = "loadingCartScale"
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(LoadingBackground),
        contentAlignment = Alignment.Center
    ) {
        val landscape = maxWidth > maxHeight
        val horizontalPadding = if (landscape) 48.dp else 28.dp

        // Fit title + cartridge into the smaller axis so compact 731x411 screens never clip.
        val cartSize = if (landscape) {
            minOf(maxHeight * 0.66f, (maxWidth - horizontalPadding * 2) * 0.44f)
        } else {
            minOf(maxWidth * 0.88f, maxHeight * 0.56f)
        }

        val titleBaseSp = if (landscape) maxHeight.value * 0.088f else maxWidth.value * 0.108f
        val titleSp = (titleBaseSp * titleFitFactor(title.length)).coerceIn(18f, 46f).sp

        // 1. Best available artwork, pre-blurred off the main thread and faded in softly.
        val bg = blurredArt?.takeIf { !it.isRecycled }
        if (bg != null) {
            val extraBlur = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(8.dp) else Modifier
            Image(
                bitmap = remember(bg) { bg.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = artAlpha
                        scaleX = driftScale
                        scaleY = driftScale
                    }
                    .then(extraBlur)
            )
        }

        // 2. Soft dark vignette/scrim: keeps the title crisp and the cartridge clean against any art.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x9A040507),
                        0.42f to Color(0x5C040507),
                        0.78f to Color(0x8A040507),
                        1.0f to Color(0xD4040507)
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color.Transparent, Color(0x66040507)),
                        center = Offset(0.5f, 0.5f),
                        radius = 1100f
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                color = Color(0xFFF7F7FA),
                style = TextStyle(
                    fontSize = titleSp,
                    lineHeight = titleSp * 1.08f,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.5).sp,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(color = Color.Black.copy(alpha = 0.72f), offset = Offset(0f, 3f), blurRadius = 14f)
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha
                    translationY = (1f - titleAlpha) * 10.dp.toPx()
                }
            )

            Spacer(Modifier.height(if (landscape) 10.dp else 16.dp))

            Box(
                modifier = Modifier
                    .size(cartSize)
                    .graphicsLayer {
                        scaleX = cartScale
                        scaleY = cartScale
                    }
            ) {
                // Transparent studio render over the blurred artwork; lighting is calibrated so the
                // spinning silhouette stays crisp with no glow/halo.
                Cartridge3D(
                    game = game,
                    backgroundColor = Color.Transparent,
                    spin = true,
                    spinPeriodMs = if (reduceMotion) 14000L else 4200L,
                    transparent = true,
                    interactive = false,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

/** Shrinks the title for long names so it stays on <= 2 lines on narrow portrait screens. */
private fun titleFitFactor(length: Int): Float = when {
    length <= 14 -> 1f
    length <= 20 -> 0.88f
    length <= 28 -> 0.76f
    length <= 38 -> 0.64f
    length <= 50 -> 0.54f
    else -> 0.46f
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
