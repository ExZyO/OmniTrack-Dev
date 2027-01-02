package com.omnitrack.app.ui.screens.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.tts.FishApiModelOption
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import com.omnitrack.app.data.reader.tts.TtsCacheSnapshot
import com.omnitrack.app.data.reader.tts.VmTtsBatchSummary
import com.omnitrack.app.data.reader.tts.VmTtsLocalConfig
import com.omnitrack.app.data.reader.tts.VmTtsStorageSnapshot
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.OnAccentColor

/**
 * Lightweight in-memory UI snapshot cache so reopening TTS Audio Cache renders the last known
 * phone cache + Remote VM queue on frame 1 with zero blank reload flash or vertical shift,
 * while silently refreshing in the background.
 */
internal object TtsCacheUiSessionCache {
    @Volatile var lastSnapshot: TtsCacheSnapshot? = null
    @Volatile var lastVmConfig: VmTtsLocalConfig? = null
    @Volatile var lastVmBatches: List<VmTtsBatchSummary>? = null
    @Volatile var lastVmStorage: VmTtsStorageSnapshot? = null
}

/**
 * Shared theme-aware palette for all Read Aloud, Voices & Engine, TTS Cache, and Remote VM screens.
 * Respects OLED black, dark, cinematic, and light/white app or reader themes while preserving
 * OmniTrack's flat borderless hairline-divider aesthetic.
 */
@Immutable
data class TtsMenuPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val divider: Color,
    val dividerStrong: Color,
    val accent: Color,
    val onAccent: Color,
    val subtleFill: Color,
    val selectedFill: Color,
    val success: Color,
    val danger: Color,
    val isLight: Boolean
)

@Composable
fun rememberTtsMenuPalette(readerBackgroundOverride: Color? = null): TtsMenuPalette {
    val bg = readerBackgroundOverride ?: AmoledBlack
    val isLight = bg.luminance() > 0.5f
    val accent = AccentGold
    val onAccent = OnAccentColor
    return if (isLight) {
        TtsMenuPalette(
            background = bg,
            surface = Color(0xFFF3F4F6),
            surfaceElevated = Color(0xFFE5E7EB),
            textPrimary = Color(0xFF111827),
            textSecondary = Color(0xFF374151),
            textMuted = Color(0xFF6B7280),
            divider = Color.Black.copy(alpha = 0.09f),
            dividerStrong = Color.Black.copy(alpha = 0.16f),
            accent = accent,
            onAccent = onAccent,
            subtleFill = Color.Black.copy(alpha = 0.05f),
            selectedFill = accent.copy(alpha = 0.16f),
            success = Color(0xFF15803D),
            danger = Color(0xFFDC2626),
            isLight = true
        )
    } else {
        TtsMenuPalette(
            background = bg,
            surface = DarkSurface,
            surfaceElevated = DarkSurfaceElevated,
            textPrimary = Color.White,
            textSecondary = Color.White.copy(alpha = 0.72f),
            textMuted = Color.White.copy(alpha = 0.52f),
            divider = Color.White.copy(alpha = 0.08f),
            dividerStrong = Color.White.copy(alpha = 0.15f),
            accent = accent,
            onAccent = onAccent,
            subtleFill = Color.White.copy(alpha = 0.07f),
            selectedFill = accent.copy(alpha = 0.14f),
            success = Color(0xFF22D37C),
            danger = Color(0xFFF87171),
            isLight = false
        )
    }
}

/**
 * Single centralized engine display label mapping used across Chooser, Voices & Engine,
 * Read Aloud Options, Dock, Pre-generate, Cache Manager, and Remote VM screens.
 */
object TtsEngineDisplayNames {
    fun engineLabel(engineKey: String): String = when (engineKey.uppercase()) {
        "MODAL", "MODAL_FISH" -> "Modal"
        "FISH_API" -> "Fish API"
        "SYSTEM" -> "System TTS"
        else -> "Edge-TTS"
    }

    fun sanitizedFishVoice(settings: ReaderThemeSettings): String =
        FishPregenEstimator.sanitizeVoiceDisplay(
            rawDisplay = settings.ttsFishApiVoiceDisplay,
            rawReferenceId = settings.ttsFishApiVoiceId
        )

    fun sanitizedModalVoice(settings: ReaderThemeSettings): String =
        settings.ttsModalVoiceName.trim().ifBlank { "No voice selected" }

    fun activeEngineSummary(settings: ReaderThemeSettings): String = when (settings.ttsEngine.uppercase()) {
        "SYSTEM" -> {
            val v = settings.ttsSystemVoiceDisplay.ifBlank { "System default" }
            "System TTS · $v"
        }
        "FISH_API" -> {
            val opt = FishApiModelOption.resolveOrDefault(settings.ttsFishApiModel)
            "Fish API · ${opt.label} · ${sanitizedFishVoice(settings)}"
        }
        "MODAL" -> "Modal · ${sanitizedModalVoice(settings)}"
        else -> "Edge-TTS · ${settings.ttsEdgeVoiceDisplay.ifBlank { "Andrew (US)" }}"
    }

    fun activeVoiceSummary(engineKey: String, settings: ReaderThemeSettings): String = when (engineKey.uppercase()) {
        "MODAL", "MODAL_FISH" -> sanitizedModalVoice(settings)
        "FISH_API" -> {
            val opt = FishApiModelOption.resolveOrDefault(settings.ttsFishApiModel)
            "${sanitizedFishVoice(settings)} · ${opt.label}"
        }
        "SYSTEM" -> settings.ttsSystemVoiceDisplay.ifBlank { "System default" }
        else -> settings.ttsEdgeVoiceDisplay.ifBlank { "Andrew (US)" }
    }
}
