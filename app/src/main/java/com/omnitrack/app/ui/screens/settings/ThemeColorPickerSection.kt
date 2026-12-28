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
fun ThemeColorPickerSection(
    themeSettings: OmniThemeSettings,
    onSelectTheme: (OmniAppTheme) -> Unit,
    onToggleAmoledBlack: (Boolean) -> Unit,
    onCustomFirstColorChange: (String) -> Unit,
    onCustomSecondColorChange: (String) -> Unit,
    onSplashAccentHexChange: (String) -> Unit = {},
    onPreviewSplash: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val firstColor = remember(themeSettings.customFirstHex) {
        themeSettings.customFirstHex.toThemeColorOrNull() ?: Color(0xFFE8C26A)
    }
    val secondColor = remember(themeSettings.customSecondHex) {
        themeSettings.customSecondHex.toThemeColorOrNull() ?: Color(0xFF35D6E8)
    }

    val classicThemes = remember {
        listOf(
            OmniAppTheme.GOLD,
            OmniAppTheme.WHITE,
            OmniAppTheme.CRIMSON,
            OmniAppTheme.OCEAN,
            OmniAppTheme.VIOLET,
            OmniAppTheme.EMERALD,
            OmniAppTheme.AMBER,
            OmniAppTheme.ROSE
        )
    }
    val enhancedThemes = remember {
        listOf(
            OmniAppTheme.MESSENGER,
            OmniAppTheme.AMETHYST,
            OmniAppTheme.BLOSSOM,
            OmniAppTheme.LAGOON,
            OmniAppTheme.SUNSET,
            OmniAppTheme.CUSTOM
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "CLASSIC ACCENTS",
            color = TextSecondary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp
        )
        OmniThemeGrid(
            themes = classicThemes,
            selectedTheme = themeSettings.theme,
            customFirst = firstColor,
            customSecond = secondColor,
            onThemeSelected = onSelectTheme
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        Text(
            text = "ENHANCED & CUSTOM",
            color = TextSecondary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp
        )
        OmniThemeGrid(
            themes = enhancedThemes,
            selectedTheme = themeSettings.theme,
            customFirst = firstColor,
            customSecond = secondColor,
            onThemeSelected = onSelectTheme
        )

        AnimatedVisibility(visible = themeSettings.theme == OmniAppTheme.CUSTOM) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                CustomThemeColorPicker(
                    label = "Primary Accent Color",
                    selectedColor = firstColor,
                    onColorSelected = { color -> onCustomFirstColorChange(color.toThemeHex()) }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                CustomThemeColorPicker(
                    label = "Secondary Accent Color",
                    selectedColor = secondColor,
                    onColorSelected = { color -> onCustomSecondColorChange(color.toThemeHex()) }
                )
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleAmoledBlack(!themeSettings.amoledBlack) }
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Pure AMOLED Black Canvas",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Keep pitch-black #000000 canvas or use subtle theme-tinted darkness",
                    color = TextSecondary,
                    fontSize = 11.5.sp
                )
            }
            Switch(
                checked = themeSettings.amoledBlack,
                onCheckedChange = onToggleAmoledBlack,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = OnAccentColor,
                    checkedTrackColor = AccentGold,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.14f)
                )
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        StartupSplashColorSection(
            splashAccentHex = themeSettings.splashAccentHex,
            onSplashAccentHexChange = onSplashAccentHexChange,
            onPreviewSplash = onPreviewSplash
        )
    }
}

@Composable
private fun OmniThemeGrid(
    themes: List<OmniAppTheme>,
    selectedTheme: OmniAppTheme,
    customFirst: Color,
    customSecond: Color,
    onThemeSelected: (OmniAppTheme) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val spacing = 10.dp
        val columns = ((maxWidth + spacing) / (76.dp + spacing))
            .toInt()
            .coerceIn(3, 4)

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            themes.chunked(columns).forEach { rowThemes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing)
                ) {
                    rowThemes.forEach { theme ->
                        OmniThemeChip(
                            theme = theme,
                            isSelected = theme == selectedTheme,
                            customFirst = customFirst,
                            customSecond = customSecond,
                            onClick = { onThemeSelected(theme) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(columns - rowThemes.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun OmniThemeChip(
    theme: OmniAppTheme,
    isSelected: Boolean,
    customFirst: Color,
    customSecond: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = OmniThemePalettes.resolve(
        OmniThemeSettings(
            theme = theme,
            amoledBlack = true,
            customFirstHex = customFirst.toThemeHex(),
            customSecondHex = customSecond.toThemeHex()
        )
    )
    val previewBrush = OmniThemePalettes.previewBrush(theme, customFirst, customSecond)
    val checkTint = if (palette.accent.luminance() > 0.48f) Color.Black else Color.White

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) palette.accent.copy(alpha = 0.08f) else palette.background.copy(alpha = 0.65f))
            .border(
                width = if (isSelected) 1.3.dp else 0.6.dp,
                color = if (isSelected) palette.accent else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Miniature UI surface & swatch preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surfaceCard)
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            if (theme == OmniAppTheme.CUSTOM) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .align(Alignment.CenterStart)
                        .clip(CircleShape)
                        .background(customThemeRingBrush())
                        .padding(2.5.dp)
                        .clip(CircleShape)
                        .background(AmoledBlack),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .align(Alignment.CenterStart)
                        .clip(CircleShape)
                        .background(previewBrush),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = checkTint,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(start = 26.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                horizontalAlignment = Alignment.End
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.28f))
                )
                Box(
                    modifier = Modifier
                        .size(width = 18.dp, height = 3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(palette.accent)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = theme.displayName,
            fontSize = 11.sp,
            color = if (isSelected) TextPrimary else TextSecondary,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

internal fun customThemeRingBrush(): Brush = Brush.sweepGradient(
    listOf(
        Color(0xFFFF004D),
        Color(0xFFFFD23F),
        Color(0xFF00E676),
        Color(0xFF00D9FF),
        Color(0xFF3D5AFE),
        Color(0xFFFF4FD8),
        Color(0xFFFF004D)
    )
)

internal fun sanitizeHexInput(raw: String): String {
    val trimmed = raw.trim().uppercase()
    if (trimmed.isEmpty()) return ""
    val hasHash = trimmed.startsWith("#")
    val hexDigits = trimmed.removePrefix("#").filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
    return if (hasHash) "#$hexDigits" else hexDigits
}

internal fun wheelPointToHueSaturation(dx: Float, dy: Float, radius: Float): Pair<Float, Float> {
    if (radius <= 0f) return 0f to 0f
    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val hue = ((angleDeg % 360f) + 360f) % 360f
    val saturation = (hypot(dx.toDouble(), dy.toDouble()).toFloat() / radius).coerceIn(0f, 1f)
    return hue to saturation
}

internal fun hueSaturationToWheelOffset(hue: Float, saturation: Float, radius: Float): Pair<Float, Float> {
    val rad = Math.toRadians(hue.toDouble())
    val clampedRadius = saturation.coerceIn(0f, 1f) * radius.coerceAtLeast(0f)
    return (cos(rad).toFloat() * clampedRadius) to (sin(rad).toFloat() * clampedRadius)
}

@Composable
internal fun CustomThemeColorPicker(
    label: String,
    selectedColor: Color,
    onColorSelected: (Color) -> Unit,
    expandedOverride: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    showQuickPresets: Boolean = true,
    placeholderHex: String = "#E8C26A"
) {
    var internalExpanded by rememberSaveable(label) { mutableStateOf(false) }
    val expanded = expandedOverride ?: internalExpanded
    val setExpanded: (Boolean) -> Unit = { next ->
        if (onExpandedChange != null) onExpandedChange(next) else internalExpanded = next
    }
    var isDragging by remember { mutableStateOf(false) }
    var hexValue by rememberSaveable(label) { mutableStateOf(selectedColor.toThemeHex()) }
    var hsv by remember {
        val seed = hexValue.toThemeColorOrNull() ?: selectedColor
        mutableStateOf(seed.toHsv())
    }
    val lastEmitMsRef = remember { longArrayOf(0L) }
    val lastCommittedHexRef = remember { arrayOf(selectedColor.toThemeHex()) }
    val currentOnColorSelected by rememberUpdatedState(onColorSelected)

    fun commitColor(color: Color, force: Boolean = false) {
        val hex = color.toThemeHex()
        if (hex == lastCommittedHexRef[0]) return
        val now = System.currentTimeMillis()
        if (!force && now - lastEmitMsRef[0] < 75L) return
        lastEmitMsRef[0] = now
        lastCommittedHexRef[0] = hex
        currentOnColorSelected(color)
    }

    LaunchedEffect(selectedColor) {
        val externalHex = selectedColor.toThemeHex()
        lastCommittedHexRef[0] = externalHex
        if (!isDragging && externalHex != hsv.toColor().toThemeHex()) {
            hsv = selectedColor.toHsv()
            hexValue = externalHex
        }
    }

    val displayColor = if (isDragging) hsv.toColor() else selectedColor
    val isHexError = hexValue.isNotEmpty() && hexValue.toThemeColorOrNull() == null

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { setExpanded(!expanded) }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    fontSize = 13.5.sp,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${displayColor.toThemeHex()} \u00B7 Tap to adjust color",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    fontFamily = FontFamily.Monospace
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                        .padding(3.dp)
                        .clip(CircleShape)
                        .background(displayColor)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (showQuickPresets) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OmniQuickAccentColor.entries.forEach { option ->
                    val selected = option.color.toThemeHex() == displayColor.toThemeHex()
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .semantics { contentDescription = option.label }
                            .border(
                                width = if (selected) 2.dp else 0.8.dp,
                                color = if (selected) Color.White else Color.White.copy(alpha = 0.16f),
                                shape = CircleShape
                            )
                            .padding(3.dp)
                            .clip(CircleShape)
                            .background(option.color)
                            .clickable {
                                hsv = option.color.toHsv()
                                hexValue = option.color.toThemeHex()
                                commitColor(option.color, force = true)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = if (option.color.luminance() > 0.52f) Color.Black else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularHsvColorWheel(
                    hsv = hsv,
                    onDragStateChange = { dragging ->
                        isDragging = dragging
                        if (!dragging) {
                            commitColor(hsv.toColor(), force = true)
                        }
                    },
                    onHsvChanged = { updated ->
                        hsv = updated
                        val c = updated.toColor()
                        hexValue = c.toThemeHex()
                        commitColor(c, force = false)
                    }
                )
                BrightnessPicker(
                    hsv = hsv,
                    onDragStateChange = { dragging ->
                        isDragging = dragging
                        if (!dragging) {
                            commitColor(hsv.toColor(), force = true)
                        }
                    },
                    onValueChanged = { value ->
                        val updated = hsv.copy(value = value)
                        hsv = updated
                        val c = updated.toColor()
                        hexValue = c.toThemeHex()
                        commitColor(c, force = false)
                    }
                )
                OutlinedTextField(
                    value = hexValue,
                    onValueChange = { input ->
                        val sanitized = sanitizeHexInput(input)
                        hexValue = sanitized
                        sanitized.toThemeColorOrNull()?.let { parsed ->
                            hsv = parsed.toHsv()
                            commitColor(parsed, force = true)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = isHexError,
                    label = { Text("Hex color", fontSize = 11.5.sp) },
                    placeholder = { Text(placeholderHex) },
                    supportingText = if (isHexError) {
                        { Text("Enter a 6-digit hex code like $placeholderHex", fontSize = 11.sp) }
                    } else null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentGold
                    )
                )
            }
        }
    }
}

