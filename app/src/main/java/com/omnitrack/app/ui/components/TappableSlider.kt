package com.omnitrack.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

private fun mapSliderXToValue(
    xPx: Float,
    widthPx: Float,
    thumbPadPx: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int
): Float {
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val usable = (widthPx - thumbPadPx * 2f).coerceAtLeast(1f)
    val rawFrac = ((xPx - thumbPadPx) / usable).coerceIn(0f, 1f)
    val snappedFrac = if (steps > 0) {
        val intervals = steps + 1
        (rawFrac * intervals).roundToInt().toFloat() / intervals.toFloat()
    } else {
        rawFrac
    }
    return (range.start + snappedFrac * span).coerceIn(range.start, range.endInclusive)
}

/**
 * Tap-to-seek and drag slider that lets users tap anywhere along the track
 * to jump straight to that value immediately without fighting small thumbs
 * or blocking parent vertical scroll containers.
 */
@Composable
fun TappableSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: ((Float) -> Unit)? = null,
    onDragStateChange: ((Boolean) -> Unit)? = null,
    thumbColor: Color = Color.White,
    activeTrackColor: Color = Color.White,
    inactiveTrackColor: Color = Color.White.copy(alpha = 0.25f)
) {
    val latestEnabled by rememberUpdatedState(enabled)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestOnDragStateChange by rememberUpdatedState(onDragStateChange)

    val density = LocalDensity.current
    val thumbPadPx = remember(density) { with(density) { 12.dp.toPx() } }
    var isDragging by remember { mutableStateOf(false) }

    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val displayFraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val alphaMul = if (enabled) 1f else 0.4f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture
                    val startPos = down.position
                    var lockedHorizontal = false
                    var bailedVertical = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break

                            if (change.changedToUpIgnoreConsumed()) {
                                if (!bailedVertical) {
                                    val finalVal = mapSliderXToValue(change.position.x, size.width.toFloat(), thumbPadPx, latestRange, latestSteps)
                                    latestOnValueChange(finalVal)
                                    val onDone = latestOnFinished
                                    if (onDone != null) onDone(finalVal)
                                    change.consume()
                                }
                                break
                            }

                            val dx = change.position.x - startPos.x
                            val dy = change.position.y - startPos.y
                            if (!lockedHorizontal) {
                                if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.15f) {
                                    bailedVertical = true
                                    break
                                }
                                if (abs(dx) > touchSlop * 0.4f) {
                                    lockedHorizontal = true
                                    isDragging = true
                                    latestOnDragStateChange?.invoke(true)
                                }
                            }
                            if (lockedHorizontal) {
                                change.consume()
                                val nextVal = mapSliderXToValue(change.position.x, size.width.toFloat(), thumbPadPx, latestRange, latestSteps)
                                latestOnValueChange(nextVal)
                            }
                        }
                    } finally {
                        if (isDragging) {
                            isDragging = false
                            latestOnDragStateChange?.invoke(false)
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val trackTop = cy - trackHeight / 2f
            val trackStart = thumbPadPx
            val trackEnd = (size.width - thumbPadPx).coerceAtLeast(trackStart)
            val usableWidth = (trackEnd - trackStart).coerceAtLeast(1f)
            val thumbX = trackStart + displayFraction * usableWidth
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            drawRoundRect(
                color = inactiveTrackColor.copy(alpha = inactiveTrackColor.alpha * alphaMul),
                topLeft = Offset(trackStart, trackTop),
                size = Size(usableWidth, trackHeight),
                cornerRadius = corner
            )
            drawRoundRect(
                color = activeTrackColor.copy(alpha = activeTrackColor.alpha * alphaMul),
                topLeft = Offset(trackStart, trackTop),
                size = Size((thumbX - trackStart).coerceAtLeast(0f), trackHeight),
                cornerRadius = corner
            )

            if (steps in 1..30) {
                val intervals = steps + 1
                val dotRadius = 1.5.dp.toPx()
                for (i in 0..intervals) {
                    val f = i.toFloat() / intervals.toFloat()
                    val dotX = trackStart + f * usableWidth
                    val dotColor = if (f <= displayFraction) {
                        Color.Black.copy(alpha = 0.28f * alphaMul)
                    } else {
                        Color.White.copy(alpha = 0.35f * alphaMul)
                    }
                    drawCircle(color = dotColor, radius = dotRadius, center = Offset(dotX, cy))
                }
            }

            val thumbRadius = (if (isDragging) 11.dp else 9.dp).toPx()
            drawCircle(
                color = thumbColor.copy(alpha = thumbColor.alpha * alphaMul),
                radius = thumbRadius,
                center = Offset(thumbX, cy)
            )
        }
    }
}
