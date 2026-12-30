package com.omnitrack.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.toThemeColorOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private var hasPlayedColdStartSplash = false

internal const val SPLASH_ACCENT_MATCH_THEME = "MATCH"

internal fun resolveStartupSplashAccent(
    splashAccentHex: String,
    themeAccent: Color = AccentGold,
    defaultAccent: Color = AccentArctic
): Color {
    val trimmed = splashAccentHex.trim()
    if (trimmed.isEmpty()) return defaultAccent
    if (trimmed.equals(SPLASH_ACCENT_MATCH_THEME, ignoreCase = true)) return themeAccent
    return trimmed.toThemeColorOrNull() ?: defaultAccent
}

/**
 * Flagship 1.2-second animated cold-start splash screen for OmniTrack:
 * 1. Symbol enters large at screen center with a crisp energetic wind-up tilt (-20°) and draws
 *    its orbital rings, core tracking aperture, and 3 white orbital nodes.
 * 2. Symbol springs smoothly back to upright (+2.6° -> -2.2° -> 0°), scales down to lockup size,
 *    and glides left to make room for the horizontal wordmark.
 * 3. Each letter of "OMNITRACK" sweeps in cleanly from the right with horizontal elastic stretch
 *    (0.62 -> 1.00) and a subtle upward settle bounce, clipped cleanly next to the symbol.
 * 4. Holds briefly as a crisp horizontal lockup on pure OLED black (tinted subtly with the user's
 *    active Settings theme accent), then cross-fades straight into the already-rendered Home screen.
 *
 * Pure Compose Canvas + Text (zero Lottie parsing overhead, razor-sharp 120Hz vector frames,
 * never blocks on network).
 */
@Composable
fun OmniStartupSplashOverlay(
    homeReady: Boolean,
    splashAccentHex: String = "",
    previewMode: Boolean = false,
    onPreviewFinished: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var visible by remember(previewMode) { mutableStateOf(previewMode || !hasPlayedColdStartSplash) }
    if (!visible) return

    val density = LocalDensity.current
    val themeAccent = AccentGold
    val accent = remember(splashAccentHex, themeAccent) {
        resolveStartupSplashAccent(splashAccentHex, themeAccent = themeAccent)
    }
    val letters = remember { "OMNITRACK".toList() }

    // Symbol transforms (60/120Hz 1200ms motion curve)
    // On cold start, frame 0 starts 100% drawn at literal screen center matching ic_splash_emblem.xml
    // so Android's OS splash hands off with zero blink or jump.
    val symbolScale = remember { Animatable(1.88f) }
    val symbolRotation = remember { Animatable(0f) }
    val symbolShiftX = remember { Animatable(1f) } // 1f = dead-center of screen, 0f = resting left of wordmark
    val symbolDraw = remember(previewMode) { Animatable(if (previewMode) 0f else 1f) }
    val accentBlend = remember(previewMode) { Animatable(if (previewMode) 1f else 0f) }
    val glowAlpha = remember { Animatable(0f) }
    var measuredWordmarkWidthPx by remember { mutableStateOf(0f) }

    // Staggered elastic letter reveals (O-M-N-I-T-R-A-C-K)
    val letterProgress = remember { letters.map { Animatable(0f) } }
    val letterBounceY = remember { letters.map { Animatable(0f) } }

    // Whole-overlay exit fade
    val overlayAlpha = remember { Animatable(1f) }

    val smoothEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
    val snappyOut = remember { CubicBezierEasing(0.16f, 1f, 0.3f, 1f) }

    LaunchedEffect(Unit) {
        if (!previewMode) hasPlayedColdStartSplash = true
        // Wait 1 frame so first frame presents immediately without jumping keyframes
        withFrameNanos { }

        // Ambient glow bloom
        launch {
            glowAlpha.animateTo(1f, tween(340, easing = LinearOutSlowInEasing))
            delay(520L)
            glowAlpha.animateTo(0.45f, tween(320, easing = FastOutSlowInEasing))
        }

        // Smoothly morph from OS splash blue into user's chosen splash color (zero snap)
        if (!previewMode) {
            launch {
                accentBlend.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
            }
        } else {
            // Vector orbital ring draw-in for Settings Preview
            launch {
                symbolDraw.animateTo(1f, tween(380, easing = smoothEase))
            }
        }

        // Symbol energetic wind-up tilt -> spring settle
        launch {
            symbolRotation.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 820
                    0f at 0
                    -20f at 200 using FastOutSlowInEasing
                    2.6f at 370 using FastOutSlowInEasing
                    -2.4f at 480 using FastOutSlowInEasing
                    1.6f at 610 using FastOutSlowInEasing
                    0f at 820 using LinearOutSlowInEasing
                }
            )
        }

        // Symbol scale: starts large at center -> settles smoothly to 1.0x lockup size
        launch {
            symbolScale.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 780
                    1.88f at 0
                    1.52f at 360 using smoothEase
                    1.16f at 590 using smoothEase
                    0.985f at 720 using FastOutSlowInEasing
                    1.0f at 780 using LinearOutSlowInEasing
                }
            )
        }

        // Symbol glides from screen center to left edge of horizontal lockup
        launch {
            delay(270L)
            symbolShiftX.animateTo(0f, tween(470, easing = snappyOut))
        }

        // Staggered letter-by-letter elastic sweep + subtle upward bounce
        letters.forEachIndexed { idx, _ ->
            launch {
                val startDelay = 420L + idx * 36L
                delay(startDelay)
                launch {
                    letterProgress[idx].animateTo(1f, tween(290, easing = snappyOut))
                }
                delay(175L)
                letterBounceY[idx].animateTo(
                    targetValue = 0f,
                    animationSpec = keyframes {
                        durationMillis = 220
                        0f at 0
                        -3.5f at 95 using FastOutSlowInEasing
                        0f at 220 using LinearOutSlowInEasing
                    }
                )
            }
        }

        // Hold crisp full lockup cleanly, then smooth fade into already-drawn Home
        delay(1180L)
        overlayAlpha.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
        visible = false
        onPreviewFinished?.invoke()
    }

    val emblemSizePx = with(density) { 54.dp.toPx() }
    val lockupGapPx = with(density) { 12.dp.toPx() }
    val fallbackWordmarkWidthPx = with(density) { 164.dp.toPx() }
    val effectiveWordmarkWidthPx = if (measuredWordmarkWidthPx > 0f) measuredWordmarkWidthPx else fallbackWordmarkWidthPx
    val emblemRestingTx = -(lockupGapPx + effectiveWordmarkWidthPx) / 2f
    val wordmarkRestingTx = (emblemSizePx + lockupGapPx) / 2f
    val letterSlidePx = with(density) { 28.dp.toPx() }
    val liveAccent = lerp(AccentArctic, accent, accentBlend.value.coerceIn(0f, 1f))

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        // Subtle radial theme glow behind the lockup (pure OLED edges)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gAlpha = glowAlpha.value
            if (gAlpha > 0.01f) {
                val r = size.minDimension * 0.42f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            liveAccent.copy(alpha = 0.14f * gAlpha),
                            liveAccent.copy(alpha = 0.04f * gAlpha),
                            Color.Transparent
                        ),
                        center = center,
                        radius = r
                    ),
                    radius = r,
                    center = center
                )
            }
        }

        // Horizontal Elastic Letter-by-Letter Wordmark ("OMNITRACK"), positioned to the right of the resting emblem
        Row(
            modifier = Modifier
                .onSizeChanged { measuredWordmarkWidthPx = it.width.toFloat() }
                .graphicsLayer { translationX = wordmarkRestingTx }
                .clipToBounds(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            letters.forEachIndexed { idx, ch ->
                val p = letterProgress[idx].value
                val bounceDp = letterBounceY[idx].value
                val bouncePx = with(density) { bounceDp.dp.toPx() }
                val stretchX = 0.62f + 0.38f * p
                val tx = (1f - p) * letterSlidePx
                val letterAlpha = (p * 1.45f).coerceIn(0f, 1f)
                Text(
                    text = ch.toString(),
                    color = if (idx < 4) TextPrimary else TextPrimary.copy(alpha = 0.94f),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.4.sp,
                    modifier = Modifier.graphicsLayer {
                        alpha = letterAlpha
                        translationX = tx
                        translationY = bouncePx
                        scaleX = stretchX
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                )
            }
        }

        // OmniTrack Orbital Emblem: starts at literal 0px screen center (matching ic_splash_emblem),
        // then smoothly glides left to emblemRestingTx as the wordmark sweeps in.
        Canvas(
            modifier = Modifier
                .size(54.dp)
                .graphicsLayer {
                    translationX = (1f - symbolShiftX.value) * emblemRestingTx
                    scaleX = symbolScale.value
                    scaleY = symbolScale.value
                    rotationZ = symbolRotation.value
                }
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val radius = size.minDimension * 0.39f
            val topLeft = Offset(cx - radius, cy - radius)
            val arcSize = Size(radius * 2f, radius * 2f)
            val sweep = symbolDraw.value

            // Outer Omni Ring (primary arc matching ic_launcher_foreground.xml)
            drawArc(
                color = liveAccent,
                startAngle = -90f,
                sweepAngle = 242f * sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
            )

            // Secondary Intersecting Track Ring
            rotate(degrees = 180f, pivot = Offset(cx, cy)) {
                drawArc(
                    color = liveAccent.copy(alpha = 0.48f),
                    startAngle = -90f,
                    sweepAngle = 215f * sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Soft inner glow around tracking aperture
            drawCircle(
                color = liveAccent.copy(alpha = 0.20f * sweep * glowAlpha.value),
                radius = radius * 0.50f,
                center = Offset(cx, cy)
            )

            // Central Tracking Aperture
            drawCircle(
                color = liveAccent,
                radius = 6.2.dp.toPx() * (0.4f + 0.6f * sweep),
                center = Offset(cx, cy)
            )

            // Three crisp white Orbital Tracker Nodes (12 o'clock, 3 o'clock, 8 o'clock)
            if (sweep > 0.25f) {
                val nodeAlpha = ((sweep - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val nodeColor = Color.White.copy(alpha = nodeAlpha)
                drawCircle(color = nodeColor, radius = 2.4.dp.toPx(), center = Offset(cx, cy - radius))
                drawCircle(color = nodeColor, radius = 2.0.dp.toPx(), center = Offset(cx + radius, cy))
                drawCircle(
                    color = nodeColor,
                    radius = 2.0.dp.toPx(),
                    center = Offset(cx - radius * 0.82f, cy + radius * 0.56f)
                )
            }
        }
    }
}
