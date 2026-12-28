package com.omnitrack.app.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.ui.components.SPLASH_ACCENT_MATCH_THEME
import com.omnitrack.app.ui.components.resolveStartupSplashAccent
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import com.omnitrack.app.ui.theme.toThemeColorOrNull
import com.omnitrack.app.ui.theme.toThemeHex

internal val STARTUP_SPLASH_PRESETS: List<Pair<String, String>> = listOf(
    "" to "Default",
    SPLASH_ACCENT_MATCH_THEME to "Match",
    "#E8C26A" to "Gold",
    "#E5484D" to "Crimson",
    "#22C55E" to "Emerald",
    "#A855F7" to "Violet",
    "#3B82F6" to "Ocean",
    "#E8A598" to "Rose",
    "#FFFFFF" to "White"
)

internal fun normalizeSplashAccentHex(raw: String): String {
    val trimmed = raw.trim().uppercase()
    if (trimmed.isEmpty()) return ""
    if (trimmed == SPLASH_ACCENT_MATCH_THEME) return SPLASH_ACCENT_MATCH_THEME
    val parsed = trimmed.toThemeColorOrNull() ?: return trimmed
    return parsed.toThemeHex()
}

internal fun isCustomSplashAccentHex(splashAccentHex: String): Boolean {
    val normalized = normalizeSplashAccentHex(splashAccentHex)
    if (normalized.isEmpty() || normalized == SPLASH_ACCENT_MATCH_THEME) return false
    if (normalized.toThemeColorOrNull() == null) return false
    return STARTUP_SPLASH_PRESETS.none { (presetHex, _) ->
        presetHex.isNotEmpty() && presetHex.equals(normalized, ignoreCase = true)
    }
}

@Composable
internal fun StartupSplashColorSection(
    splashAccentHex: String,
    onSplashAccentHexChange: (String) -> Unit,
    onPreviewSplash: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val themeAccent = AccentGold
    val normalizedHex = remember(splashAccentHex) {
        normalizeSplashAccentHex(splashAccentHex)
    }
    val isCustomSelected = remember(normalizedHex) {
        isCustomSplashAccentHex(normalizedHex)
    }
    val resolvedSplashColor = remember(normalizedHex, themeAccent) {
        resolveStartupSplashAccent(normalizedHex, themeAccent = themeAccent)
    }
    var customEditorOpen by rememberSaveable { mutableStateOf(false) }

    fun emitSplashHex(nextHex: String) {
        val clean = normalizeSplashAccentHex(nextHex)
        if (clean == normalizedHex) return
        onSplashAccentHexChange(clean)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "STARTUP SPLASH COLOR",
                    color = TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp
                )
                Text(
                    text = "Pick an independent color for the launch animation or match your app theme",
                    color = TextSecondary.copy(alpha = 0.72f),
                    fontSize = 11.5.sp
                )
            }
            if (onPreviewSplash != null) {
                Text(
                    text = "Preview",
                    color = themeAccent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable { onPreviewSplash() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            STARTUP_SPLASH_PRESETS.forEach { (hex, label) ->
                val isSelected = normalizedHex == hex
                val swatchColor = when {
                    hex.isEmpty() -> AccentArctic
                    hex == SPLASH_ACCENT_MATCH_THEME -> themeAccent
                    else -> hex.toThemeColorOrNull() ?: AccentArctic
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.03f))
                        .border(
                            width = if (isSelected) 1.2.dp else 0.5.dp,
                            color = if (isSelected) swatchColor else Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable {
                            customEditorOpen = false
                            emitSplashHex(hex)
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(swatchColor),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "Selected",
                                tint = if (swatchColor.luminance() > 0.5f) Color.Black else Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Text(
                        text = label,
                        color = if (isSelected) TextPrimary else TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }

            // Custom chip: shows active custom swatch when a non-preset hex is stored (including legacy Cyan)
            val customBorderColor = when {
                isCustomSelected -> resolvedSplashColor
                customEditorOpen -> themeAccent
                else -> Color.White.copy(alpha = 0.08f)
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isCustomSelected || customEditorOpen) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.03f))
                    .border(
                        width = if (isCustomSelected || customEditorOpen) 1.2.dp else 0.5.dp,
                        color = customBorderColor,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { customEditorOpen = !customEditorOpen }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                if (isCustomSelected) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(resolvedSplashColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = if (resolvedSplashColor.luminance() > 0.5f) Color.Black else Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(customThemeRingBrush())
                            .padding(2.5.dp)
                            .clip(CircleShape)
                            .background(AmoledBlack)
                    )
                }
                Text(
                    text = "Custom",
                    color = if (isCustomSelected || customEditorOpen) TextPrimary else TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = if (isCustomSelected || customEditorOpen) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }

        AnimatedVisibility(visible = customEditorOpen || isCustomSelected) {
            CustomThemeColorPicker(
                label = "Custom Splash Color",
                selectedColor = resolvedSplashColor,
                onColorSelected = { color -> emitSplashHex(color.toThemeHex()) },
                expandedOverride = customEditorOpen,
                onExpandedChange = { customEditorOpen = it },
                showQuickPresets = false,
                placeholderHex = "#4DE3FF"
            )
        }
    }
}
