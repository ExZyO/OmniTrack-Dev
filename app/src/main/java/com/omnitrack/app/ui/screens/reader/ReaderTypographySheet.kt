package com.omnitrack.app.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Borderless Pure-OLED / Cinematic-backed Typography & Reading Style sheet matching OmniTrack's
 * modern Audiobook & Reader Menu sheets.
 * - Solid OLED black or live blurred Cinematic Backdrop by default for crisp readability.
 * - While actively dragging ANY slider, fades the backdrop and other controls to 100% transparent
 *   while keeping only the dragged slider subtly visible so you see text changes live on the book.
 * - Zero pills, zero boxy borders, camera-cutout safe, BackHandler wired.
 */
@Composable
fun ReaderTypographySheet(
    coverModel: String?,
    settings: ReaderThemeSettings,
    embeddedFontNames: List<String>,
    readiumEnabled: Boolean = false,
    onUpdateSettings: (ReaderThemeSettings) -> Unit,
    onCommitSettings: (ReaderThemeSettings) -> Unit = onUpdateSettings,
    onPickCustomFontFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }

    val wholeSp = floor(settings.fontSizeSp.toDouble()).toInt().coerceIn(12, 42)
    val fineTenth = (((settings.fontSizeSp - wholeSp) * 10f).roundToInt()).coerceIn(0, 9)
    val accent = AccentGold
    val latestDraft = remember { arrayOf(settings) }
    latestDraft[0] = settings
    var showCustomFontsManager by remember { mutableStateOf(false) }

    var activeDraggingSlider by remember { mutableStateOf<String?>(null) }
    val isDraggingAny = activeDraggingSlider != null
    val scrimAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 0.62f,
        animationSpec = tween(140),
        label = "typoScrimAlpha"
    )
    val sheetBgAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 1f,
        animationSpec = tween(140),
        label = "typoSheetBgAlpha"
    )
    val inactiveUiAlpha by animateFloatAsState(
        targetValue = if (isDraggingAny) 0f else 1f,
        animationSpec = tween(140),
        label = "typoInactiveUiAlpha"
    )
    fun rowAlpha(key: String): Float = when {
        !isDraggingAny -> 1f
        activeDraggingSlider == key -> 0.48f
        else -> 0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrimAlpha))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .statusBarsPadding()
            .displayCutoutPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        val innerContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                TypographySheetHeader(
                    inactiveUiAlpha = inactiveUiAlpha,
                    accent = accent,
                    onResetSliders = {
                        val updated = resetTypographySliders(latestDraft[0])
                        latestDraft[0] = updated
                        onUpdateSettings(updated)
                        onCommitSettings(updated)
                    },
                    onDismiss = onDismiss
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TypographySlidersSection(
                        settings = settings,
                        wholeSp = wholeSp,
                        fineTenth = fineTenth,
                        accent = accent,
                        latestDraft = latestDraft,
                        rowAlpha = ::rowAlpha,
                        onDragStateChange = { activeDraggingSlider = it },
                        onUpdateSettings = onUpdateSettings,
                        onCommitSettings = onCommitSettings
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = inactiveUiAlpha },
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TypographyLayoutAndFontSection(
                            settings = settings,
                            embeddedFontNames = embeddedFontNames,
                            accent = accent,
                            onUpdateSettings = onUpdateSettings,
                            onCommitSettings = onCommitSettings,
                            onOpenCustomFontsManager = { showCustomFontsManager = true }
                        )
                        TypographyBehaviorSection(
                            settings = settings,
                            readiumEnabled = readiumEnabled,
                            onUpdateSettings = onUpdateSettings,
                            onCommitSettings = onCommitSettings
                        )
                    }
                }
            }
        }

        val sheetMod = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.86f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )

        Box(modifier = sheetMod) {
            if (sheetBgAlpha > 0.01f) {
                Box(modifier = Modifier.matchParentSize().graphicsLayer { alpha = sheetBgAlpha }) {
                    if (settings.useCinematicReaderBackground) {
                        ReaderCinematicBackdrop(
                            coverModel = coverModel,
                            topAlpha = 0.34f,
                            fillMaxSize = true,
                            modifier = Modifier.fillMaxSize()
                        ) { }
                    } else {
                        Box(modifier = Modifier.fillMaxSize().background(AmoledBlack))
                    }
                }
            }
            innerContent()
        }

        if (showCustomFontsManager) {
            CustomFontsManagerSheet(
                settings = settings,
                onCommitSettings = { next ->
                    onUpdateSettings(next)
                    onCommitSettings(next)
                },
                onDismiss = { showCustomFontsManager = false }
            )
        }
    }
}
