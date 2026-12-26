package com.flipnative.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * Deliberately lightweight: no background artwork, blur, scrims, accent washes, chips, progress bar
 * or stage readout, and no artwork loading on the main thread. The cartridge loads its own cached
 * sticker on its GL thread. The 3D view is rendered OPAQUE (`transparent = false`) over
 * [LoadingBackground] so no alpha-composited edge halo can appear around the spinning silhouette.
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
    val reduceMotion = LocalFlipReduceMotion.current
    val title = game.cleanTitle.trim().ifBlank { game.gameCode.trim().uppercase().ifBlank { "Flip Native" } }

    // One-shot, subtle enter: title fades/rises, cartridge settles from 94% -> 100%. Skipped entirely
    // under reduce-motion (targets are already 1f on first composition, duration 0).
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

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
                    textAlign = TextAlign.Center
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
                // Opaque render: clear color == screen background, so the spinning cartridge has no
                // alpha channel to composite against and cannot form a halo/bloom around its edges.
                Cartridge3D(
                    game = game,
                    backgroundColor = LoadingBackground,
                    spin = true,
                    spinPeriodMs = if (reduceMotion) 14000L else 4200L,
                    transparent = false,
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
