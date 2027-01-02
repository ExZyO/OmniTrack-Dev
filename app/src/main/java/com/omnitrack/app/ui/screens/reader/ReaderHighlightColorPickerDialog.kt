package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.omnitrack.app.ui.components.TappableSlider
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val DEFAULT_HIGHLIGHT_RENDER_ALPHA = 0.44f

internal val HIGHLIGHT_PICKER_PRESETS: List<Int> = listOf(
    0xFFA65C9C.toInt(), // Muted Plum
    0xFF4A90A4.toInt(), // Slate Cyan
    0xFFB86B5A.toInt(), // Terracotta
    0xFF5C946E.toInt(), // Sage Green
    0xFFAD9654.toInt(), // Warm Ochre
    0xFFD97706.toInt(), // Amber
    0xFFE11D48.toInt(), // Crimson Rose
    0xFF7C3AED.toInt(), // Deep Violet
    0xFF2563EB.toInt(), // Royal Blue
    0xFF0D9488.toInt(), // Teal
    0xFF65A30D.toInt(), // Moss Lime
    0xFFEAB308.toInt()  // Highlight Gold
)

/**
 * Normalizes persisted highlight slot colours to always contain exactly 5 entries,
 * filling missing or invalid slots from [PRESET_HIGHLIGHT_COLORS].
 */
internal fun normalizeHighlightSlotColors(stored: List<Int>): List<Int> {
    return List(PRESET_HIGHLIGHT_COLORS.size) { index ->
        stored.getOrNull(index)?.takeIf { it != 0 } ?: PRESET_HIGHLIGHT_COLORS[index]
    }
}

/**
 * Returns the updated 5-slot colour list with [slotIndex] replaced by [colorArgb].
 */
internal fun withUpdatedHighlightSlotColor(stored: List<Int>, slotIndex: Int, colorArgb: Int): List<Int> {
    val normalized = normalizeHighlightSlotColors(stored).toMutableList()
    if (slotIndex in normalized.indices) {
        normalized[slotIndex] = colorArgb
    }
    return normalized
}

/**
 * Converts a transparency percentage (0 = solid, 90 = very transparent) to an ARGB alpha byte (26..254).
 * Uses 254 (never 255) for 0% transparency so custom solid highlights render solid instead of
 * falling back to the legacy 0xFF 44%-opacity sentinel.
 */
internal fun transparencyPercentToAlphaByte(transparencyPercent: Float): Int {
    val opacity = (1f - (transparencyPercent.coerceIn(0f, 90f) / 100f)).coerceIn(0.10f, 1f)
    return (opacity * 254f).roundToInt().coerceIn(26, 254)
}

internal object HighlightPickerTransparencyMemory {
    @Volatile
    var lastSelectedTransparencyPct: Float? = null
}

/**
 * Converts an ARGB alpha byte (0..255) to a transparency percentage (0..90).
 * - Preserves any explicitly saved slot transparency (`26..254`).
 * - For untouched default/legacy slots (`0` or `255`), preserves [lastSelectedTransparencyPct]
 *   if the user has chosen one, otherwise defaults to 0% (solid).
 */
internal fun initialPickerTransparencyPercent(
    colorArgb: Int,
    lastSelectedTransparencyPct: Float? = null
): Float {
    val alphaByte = (colorArgb ushr 24) and 0xFF
    if (alphaByte == 254) return 0f
    if (alphaByte == 0 || alphaByte == 255) {
        return lastSelectedTransparencyPct?.coerceIn(0f, 90f) ?: 0f
    }
    val opacity = (alphaByte / 254f).coerceIn(0.10f, 1f)
    return ((1f - opacity) * 100f).coerceIn(0f, 90f)
}

internal fun composeHighlightArgb(red: Int, green: Int, blue: Int, alpha: Int): Int {
    return ((alpha and 0xFF) shl 24) or
        ((red and 0xFF) shl 16) or
        ((green and 0xFF) shl 8) or
        (blue and 0xFF)
}

internal fun formatHighlightHexArgb(colorArgb: Int): String {
    val a = (colorArgb ushr 24) and 0xFF
    val r = (colorArgb ushr 16) and 0xFF
    val g = (colorArgb ushr 8) and 0xFF
    val b = colorArgb and 0xFF
    return String.format("#%02X%02X%02X%02X", a, r, g, b)
}

/**
 * Parses either `#RRGGBB` (preserving [fallbackAlphaByte]) or `#AARRGGBB` into an ARGB Int.
 * Returns null if the input is not a valid 6- or 8-digit hex string.
 */
internal fun parseHighlightHexArgb(raw: String, fallbackAlphaByte: Int): Int? {
    val cleaned = raw.trim().removePrefix("#").uppercase()
    return when (cleaned.length) {
        6 -> {
            val rgb = cleaned.toLongOrNull(16) ?: return null
            ((fallbackAlphaByte.coerceIn(26, 254) and 0xFF) shl 24) or (rgb.toInt() and 0x00FFFFFF)
        }
        8 -> {
            val argb = cleaned.toLongOrNull(16) ?: return null
            val rawAlpha = ((argb ushr 24) and 0xFF).toInt().coerceIn(26, 254)
            (rawAlpha shl 24) or (argb.toInt() and 0x00FFFFFF)
        }
        else -> null
    }
}

private fun rgbToHsvTriple(r: Int, g: Int, b: Int): Triple<Float, Float, Float> {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val max = maxOf(rf, gf, bf)
    val min = minOf(rf, gf, bf)
    val delta = max - min
    val hue = when {
        delta <= 0.0001f -> 0f
        max == rf -> 60f * (((gf - bf) / delta) % 6f)
        max == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val sat = if (max <= 0.0001f) 0f else (delta / max).coerceIn(0f, 1f)
    return Triple(hue, sat, max.coerceIn(0f, 1f))
}

private fun hsvToRgbTriple(hue: Float, sat: Float, value: Float): Triple<Int, Int, Int> {
    val h = ((hue % 360f) + 360f) % 360f
    val s = sat.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val x = c * (1f - kotlin.math.abs(((h / 60f) % 2f) - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Triple(
        ((r1 + m) * 255f).roundToInt().coerceIn(0, 255),
        ((g1 + m) * 255f).roundToInt().coerceIn(0, 255),
        ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    )
}

/**
 * Pure AMOLED borderless colour picker for customising any of the 5 highlight slots (or picking a one-off colour).
 * Features a clean left-side colour preview composited over the active reading page background,
 * draggable circular colour wheel, individual R/G/B and Transparency sliders, preset swatches,
 * and editable HEX code underneath.
 */
@Composable
internal fun ReaderHighlightColorPickerDialog(
    initialColorArgb: Int,
    slotIndex: Int? = null,
    defaultSlotColorArgb: Int? = null,
    readerBackgroundColor: Color = AmoledBlack,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var red by remember(initialColorArgb) { mutableIntStateOf((initialColorArgb ushr 16) and 0xFF) }
    var green by remember(initialColorArgb) { mutableIntStateOf((initialColorArgb ushr 8) and 0xFF) }
    var blue by remember(initialColorArgb) { mutableIntStateOf(initialColorArgb and 0xFF) }
    var transparencyPct by remember(initialColorArgb) {
        mutableFloatStateOf(
            initialPickerTransparencyPercent(
                colorArgb = initialColorArgb,
                lastSelectedTransparencyPct = HighlightPickerTransparencyMemory.lastSelectedTransparencyPct
            )
        )
    }
    val alphaByte = transparencyPercentToAlphaByte(transparencyPct)
    val currentArgb = composeHighlightArgb(red, green, blue, alphaByte)
    var hexInput by remember(initialColorArgb) { mutableStateOf(formatHighlightHexArgb(currentArgb)) }
    var hexDirty by remember(initialColorArgb) { mutableStateOf(false) }

    fun syncRgb(newR: Int, newG: Int, newB: Int, newTransparencyPct: Float = transparencyPct) {
        red = newR.coerceIn(0, 255)
        green = newG.coerceIn(0, 255)
        blue = newB.coerceIn(0, 255)
        transparencyPct = newTransparencyPct.coerceIn(0f, 90f)
        val nextAlpha = transparencyPercentToAlphaByte(transparencyPct)
        hexInput = formatHighlightHexArgb(composeHighlightArgb(red, green, blue, nextAlpha))
        hexDirty = false
    }

    val (wheelHue, wheelSat, wheelVal) = rgbToHsvTriple(red, green, blue)
    val effectiveWheelVal = wheelVal.coerceAtLeast(0.25f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = AmoledBlack,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = if (slotIndex != null) "Highlight Colour ${slotIndex + 1}" else "Custom Highlight Colour",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (slotIndex != null) {
                                "Customise this slot and apply immediately"
                            } else {
                                "Pick any colour and transparency"
                            },
                            color = TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                    if (defaultSlotColorArgb != null) {
                        Text(
                            text = "Reset",
                            color = AccentGold,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable {
                                    syncRgb(
                                        newR = (defaultSlotColorArgb ushr 16) and 0xFF,
                                        newG = (defaultSlotColorArgb ushr 8) and 0xFF,
                                        newB = defaultSlotColorArgb and 0xFF,
                                        newTransparencyPct = initialPickerTransparencyPercent(defaultSlotColorArgb)
                                    )
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Spacer(Modifier.height(14.dp))

                // Preview on the left + Colour wheel on the right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier.width(106.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HighlightPreviewSwatch(
                            colorArgb = currentArgb,
                            readerBackgroundColor = readerBackgroundColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(106.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        val transpRounded = transparencyPct.roundToInt().coerceIn(0, 90)
                        Text(
                            text = if (transpRounded == 0) "Solid (0%)" else "$transpRounded% transp.",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }

                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        HighlightWheelCanvas(
                            hue = wheelHue,
                            saturation = wheelSat,
                            value = effectiveWheelVal,
                            onHueSaturationChanged = { h, s ->
                                val (nr, ng, nb) = hsvToRgbTriple(h, s, effectiveWheelVal)
                                syncRgb(nr, ng, nb)
                            }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Preset swatches
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HIGHLIGHT_PICKER_PRESETS.chunked(6).forEach { rowColors ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            rowColors.forEach { preset ->
                                val pr = (preset ushr 16) and 0xFF
                                val pg = (preset ushr 8) and 0xFF
                                val pb = preset and 0xFF
                                val isMatch = red == pr && green == pg && blue == pb
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset))
                                        .then(
                                            if (isMatch) Modifier.border(2.dp, Color.White, CircleShape)
                                            else Modifier
                                        )
                                        .clickable { syncRgb(pr, pg, pb) }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Spacer(Modifier.height(10.dp))

                // Individual R, G, B, and Transparency sliders
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HighlightChannelSliderRow(
                        label = "Red",
                        valueText = "$red",
                        value = red / 255f,
                        activeColor = Color(0xFFEF4444),
                        onValueChange = { syncRgb((it * 255f).roundToInt(), green, blue) }
                    )
                    HighlightChannelSliderRow(
                        label = "Green",
                        valueText = "$green",
                        value = green / 255f,
                        activeColor = Color(0xFF22C55E),
                        onValueChange = { syncRgb(red, (it * 255f).roundToInt(), blue) }
                    )
                    HighlightChannelSliderRow(
                        label = "Blue",
                        valueText = "$blue",
                        value = blue / 255f,
                        activeColor = Color(0xFF3B82F6),
                        onValueChange = { syncRgb(red, green, (it * 255f).roundToInt()) }
                    )
                    HighlightChannelSliderRow(
                        label = "Transp.",
                        valueText = "${transparencyPct.roundToInt()}%",
                        value = (transparencyPct / 90f).coerceIn(0f, 1f),
                        activeColor = AccentGold,
                        onValueChange = {
                            val pct = it * 90f
                            HighlightPickerTransparencyMemory.lastSelectedTransparencyPct = pct
                            syncRgb(red, green, blue, pct)
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Editable HEX code underneath
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "HEX",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    BasicTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            val filtered = raw.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(9)
                            hexInput = filtered
                            hexDirty = true
                            val parsed = parseHighlightHexArgb(filtered, alphaByte)
                            if (parsed != null) {
                                red = (parsed ushr 16) and 0xFF
                                green = (parsed ushr 8) and 0xFF
                                blue = parsed and 0xFF
                                val parsedAlpha = (parsed ushr 24) and 0xFF
                                transparencyPct = if (parsedAlpha >= 254) {
                                    0f
                                } else {
                                    ((1f - (parsedAlpha / 254f)) * 100f).coerceIn(0f, 90f)
                                }
                                hexDirty = false
                            }
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = if (hexDirty) Color(0xFFF87171) else TextPrimary,
                            fontSize = 13.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End
                        ),
                        cursorBrush = SolidColor(AccentGold),
                        modifier = Modifier
                            .width(126.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Spacer(Modifier.height(8.dp))

                // Actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cancel",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "OK",
                        color = AccentGold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable {
                                HighlightPickerTransparencyMemory.lastSelectedTransparencyPct = transparencyPct
                                onConfirm(currentArgb)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightPreviewSwatch(
    colorArgb: Int,
    readerBackgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(readerBackgroundColor)
            .background(Color(colorArgb))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
    )
}

@Composable
private fun HighlightWheelCanvas(
    hue: Float,
    saturation: Float,
    value: Float,
    onHueSaturationChanged: (Float, Float) -> Unit
) {
    val latestCallback by rememberUpdatedState(onHueSaturationChanged)
    val sweepColors = remember {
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
    Canvas(
        modifier = Modifier
            .size(168.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val radius = (minOf(size.width, size.height) / 2f - 8.dp.toPx()).coerceAtLeast(1f)
                    fun emit(pos: Offset) {
                        val dx = pos.x - cx
                        val dy = pos.y - cy
                        val angle = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 360.0) % 360.0
                        val sat = (hypot(dx, dy) / radius).coerceIn(0f, 1f)
                        latestCallback(angle.toFloat(), sat)
                    }
                    emit(down.position)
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
                        emit(change.position)
                    }
                }
            }
    ) {
        val radius = (size.minDimension / 2f) - 8.dp.toPx()
        val center = Offset(size.width / 2f, size.height / 2f)
        if (radius > 0f) {
            drawCircle(
                brush = Brush.sweepGradient(colors = sweepColors, center = center),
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
            val dim = ((1f - value.coerceIn(0f, 1f)) * 0.72f).coerceIn(0f, 0.72f)
            if (dim > 0.01f) {
                drawCircle(color = Color.Black.copy(alpha = dim), radius = radius, center = center)
            }
            val rad = hue * (PI / 180.0)
            val dist = saturation.coerceIn(0f, 1f) * radius
            val marker = Offset(center.x + (cos(rad) * dist).toFloat(), center.y + (sin(rad) * dist).toFloat())
            drawCircle(
                color = Color.Black.copy(alpha = 0.8f),
                radius = 9.dp.toPx(),
                center = marker,
                style = Stroke(width = 2.dp.toPx())
            )
            val (mr, mg, mb) = hsvToRgbTriple(hue, saturation, value)
            drawCircle(
                color = Color(composeHighlightArgb(mr, mg, mb, 255)),
                radius = 6.5.dp.toPx(),
                center = marker
            )
            drawCircle(
                color = Color.White,
                radius = 7.dp.toPx(),
                center = marker,
                style = Stroke(width = 1.6.dp.toPx())
            )
        }
    }
}

@Composable
private fun HighlightChannelSliderRow(
    label: String,
    valueText: String,
    value: Float,
    activeColor: Color,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 11.5.sp,
            modifier = Modifier.width(50.dp)
        )
        TappableSlider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            thumbColor = Color.White,
            activeTrackColor = activeColor,
            inactiveTrackColor = Color.White.copy(alpha = 0.16f),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valueText,
            color = TextMuted,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            modifier = Modifier.width(34.dp)
        )
    }
}
