package com.omnitrack.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.HsvColor
import com.omnitrack.app.ui.theme.OmniAppTheme
import com.omnitrack.app.ui.theme.OmniQuickAccentColor
import com.omnitrack.app.ui.theme.OmniThemePalettes
import com.omnitrack.app.ui.theme.OmniThemeSettings
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import com.omnitrack.app.ui.theme.toHsv
import com.omnitrack.app.ui.theme.toThemeColorOrNull
import com.omnitrack.app.ui.theme.toThemeHex
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
internal fun CircularHsvColorWheel(
    hsv: HsvColor,
    onDragStateChange: (Boolean) -> Unit,
    onHsvChanged: (HsvColor) -> Unit
) {
    val currentHsv by rememberUpdatedState(hsv)
    val currentOnHsvChanged by rememberUpdatedState(onHsvChanged)
    val currentOnDragState by rememberUpdatedState(onDragStateChange)
    val hueColors = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(188.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        currentOnDragState(true)
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val insetPx = 10.dp.toPx()
                        val radius = (minOf(size.width, size.height) / 2f - insetPx).coerceAtLeast(1f)
                        fun emitAt(pos: Offset) {
                            val (h, s) = wheelPointToHueSaturation(pos.x - cx, pos.y - cy, radius)
                            currentOnHsvChanged(currentHsv.copy(hue = h, saturation = s))
                        }
                        emitAt(down.position)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                emitAt(change.position)
                            }
                        } finally {
                            currentOnDragState(false)
                        }
                    }
                }
        ) {
            val radius = (size.minDimension / 2f) - 10.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)
            if (radius > 0f) {
                drawCircle(
                    brush = Brush.sweepGradient(colors = hueColors, center = center),
                    radius = radius,
                    center = center
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White, Color.Transparent),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
                val dimAlpha = ((1f - hsv.value.coerceIn(0f, 1f)) * 0.85f).coerceIn(0f, 0.85f)
                if (dimAlpha > 0.01f) {
                    drawCircle(
                        color = Color.Black.copy(alpha = dimAlpha),
                        radius = radius,
                        center = center
                    )
                }
                drawCircle(
                    color = Color.White.copy(alpha = 0.16f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                val (dx, dy) = hueSaturationToWheelOffset(hsv.hue, hsv.saturation, radius)
                val marker = Offset(center.x + dx, center.y + dy)
                val liveColor = hsv.toColor()
                drawCircle(
                    color = Color.Black.copy(alpha = 0.72f),
                    radius = 10.dp.toPx(),
                    center = marker,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = liveColor,
                    radius = 7.5.dp.toPx(),
                    center = marker
                )
                drawCircle(
                    color = Color.White,
                    radius = 8.5.dp.toPx(),
                    center = marker,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
    }
}

@Composable
internal fun BrightnessPicker(
    hsv: HsvColor,
    onDragStateChange: (Boolean) -> Unit,
    onValueChanged: (Float) -> Unit
) {
    val currentOnValueChanged by rememberUpdatedState(onValueChanged)
    val currentOnDragState by rememberUpdatedState(onDragStateChange)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    currentOnDragState(true)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    fun emitValue(x: Float) {
                        currentOnValueChanged((x / w).coerceIn(0f, 1f))
                    }
                    emitValue(down.position.x)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            emitValue(change.position.x)
                        }
                    } finally {
                        currentOnDragState(false)
                    }
                }
            }
    ) {
        val trackHeight = 16.dp.toPx()
        val trackTop = (size.height - trackHeight) / 2f
        val radius = 6.dp.toPx()
        val brightColor = HsvColor(hsv.hue, hsv.saturation, 1f).toColor()
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(Color.Black, brightColor)),
            topLeft = Offset(0f, trackTop),
            size = Size(size.width, trackHeight),
            cornerRadius = CornerRadius(radius, radius)
        )
        drawRoundRect(
            color = Color.White.copy(alpha = 0.16f),
            topLeft = Offset(0f, trackTop),
            size = Size(size.width, trackHeight),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = 0.75.dp.toPx())
        )
        val markerX = hsv.value.coerceIn(0f, 1f) * size.width
        val liveColor = hsv.toColor()
        drawCircle(
            color = Color.Black.copy(alpha = 0.72f),
            radius = 9.5.dp.toPx(),
            center = Offset(markerX, size.height / 2f)
        )
        drawCircle(
            color = liveColor,
            radius = 8.dp.toPx(),
            center = Offset(markerX, size.height / 2f)
        )
        drawCircle(
            color = Color.White,
            radius = 8.dp.toPx(),
            center = Offset(markerX, size.height / 2f),
            style = Stroke(width = 2.dp.toPx())
        )
    }
}
