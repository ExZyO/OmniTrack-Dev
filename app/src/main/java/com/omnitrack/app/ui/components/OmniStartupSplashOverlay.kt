package com.omnitrack.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private var hasPlayedColdStartSplash = false

/**
 * Ultra-lightweight pure-OLED animated startup splash drawing OmniTrack's orbital aperture logo.
 *
 * Plays once per cold process launch for ~380ms while Home finishes its first layout pass behind
 * it (never waits on network), then cross-fades cleanly into the already-drawn Home screen.
 */
@Composable
fun OmniStartupSplashOverlay(
    homeReady: Boolean,
    modifier: Modifier = Modifier
) {
    var visible by remember { mutableStateOf(!hasPlayedColdStartSplash) }
    if (!visible) return

    val ringSweep = remember { Animatable(0f) }
    val ringRotation = remember { Animatable(-48f) }
    val coreScale = remember { Animatable(0.72f) }
    val textAlpha = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }
    val accent = AccentGold

    LaunchedEffect(Unit) {
        hasPlayedColdStartSplash = true
        launch { ringSweep.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
        launch { ringRotation.animateTo(0f, tween(380, easing = LinearOutSlowInEasing)) }
        launch { coreScale.animateTo(1f, tween(320, easing = FastOutSlowInEasing)) }
        launch {
            delay(80L)
            textAlpha.animateTo(1f, tween(220, easing = LinearOutSlowInEasing))
        }
        // Hard-capped minimum/maximum display: smooth 380ms reveal, never blocks on network.
        delay(380L)
        overlayAlpha.animateTo(0f, tween(210, easing = FastOutSlowInEasing))
        visible = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Canvas(modifier = Modifier.size(96.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = size.minDimension * 0.34f
                val topLeft = Offset(cx - radius, cy - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                val sweep = ringSweep.value

                // Outer Omni Ring (primary arc)
                rotate(degrees = ringRotation.value, pivot = Offset(cx, cy)) {
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = 240f * sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Secondary Intersecting Track Ring (counter-rotating soft arc)
                rotate(degrees = -ringRotation.value * 0.85f, pivot = Offset(cx, cy)) {
                    drawArc(
                        color = accent.copy(alpha = 0.45f),
                        startAngle = 90f,
                        sweepAngle = 215f * sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Soft ambient halo behind central tracking aperture
                drawCircle(
                    color = accent.copy(alpha = 0.16f * sweep),
                    radius = radius * 0.48f * coreScale.value,
                    center = Offset(cx, cy)
                )

                // Central Tracking Aperture
                drawCircle(
                    color = accent,
                    radius = 8.5.dp.toPx() * coreScale.value,
                    center = Offset(cx, cy)
                )

                // Three Orbital Tracker Nodes (top, right, lower-left — matching app icon)
                if (sweep > 0.35f) {
                    val nodeAlpha = ((sweep - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    val nodeColor = Color.White.copy(alpha = nodeAlpha)
                    rotate(degrees = ringRotation.value * 0.5f, pivot = Offset(cx, cy)) {
                        drawCircle(color = nodeColor, radius = 3.2.dp.toPx(), center = Offset(cx, cy - radius))
                        drawCircle(color = nodeColor, radius = 2.6.dp.toPx(), center = Offset(cx + radius, cy))
                        drawCircle(
                            color = nodeColor,
                            radius = 2.6.dp.toPx(),
                            center = Offset(cx - radius * 0.82f, cy + radius * 0.56f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "OMNITRACK",
                color = TextPrimary.copy(alpha = 0.92f * textAlpha.value),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.2.sp
            )
        }
    }
}
