package com.omnitrack.app.data.reader

import com.omnitrack.app.data.preferences.ReaderThemeSettings
import kotlin.math.abs

enum class ReaderIndentMode(val key: String, val label: String) {
    PUBLISHER("PUBLISHER", "Publisher"),
    ALWAYS("ALWAYS", "Always"),
    NEVER("NEVER", "Never");

    companion object {
        fun fromKey(key: String?): ReaderIndentMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: PUBLISHER
    }
}

enum class ReaderAlignmentMode(val key: String, val label: String) {
    PUBLISHER("PUBLISHER", "Publisher"),
    LEFT("LEFT", "Left"),
    JUSTIFY("JUSTIFY", "Justify");

    companion object {
        fun fromKey(key: String?): ReaderAlignmentMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: PUBLISHER
    }
}

enum class ReaderHyphenationMode(val key: String, val label: String) {
    PUBLISHER("PUBLISHER", "Publisher"),
    ON("ON", "On"),
    OFF("OFF", "Off");

    companion object {
        fun fromKey(key: String?): ReaderHyphenationMode =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: PUBLISHER
    }
}

/**
 * Pure, Android-free typography resolution & migration policy shared between
 * Native Compose rendering, Readium CSS injection, and JVM unit tests so both
 * engines render identical Publisher / Override semantics.
 */
object ReaderTypographyPolicy {
    const val DEFAULT_CUSTOM_INDENT_EM = 1.5f
    const val DEFAULT_PUBLISHER_FALLBACK_LINE_HEIGHT = 1.45f
    const val LEGACY_DEFAULT_LINE_HEIGHT = 1.56f
    const val LEGACY_DEFAULT_PARAGRAPH_SPACING_DP = 18f

    /**
     * One-time migration for pre-b588 saved [ReaderThemeSettings] JSON:
     * - Indent, Alignment, and Hyphenation adopt the new Publisher default cleanly.
     * - Line Spacing and Paragraph Spacing preserve Custom mode if the user had
     *   previously customized those sliders away from the old defaults (1.56x / 18dp),
     *   and adopt Publisher mode if they were untouched (or on fresh installs).
     */
    fun migrateTypographySettings(raw: ReaderThemeSettings): ReaderThemeSettings {
        if (raw.typographyPublisherMigratedV1) return raw
        val keepCustomLineHeight = abs(raw.lineHeightMultiplier - LEGACY_DEFAULT_LINE_HEIGHT) > 0.005f
        val keepCustomParagraphSpacing = abs(raw.paragraphSpacingDp - LEGACY_DEFAULT_PARAGRAPH_SPACING_DP) > 0.05f
        return raw.copy(
            usePublisherLineHeight = !keepCustomLineHeight,
            usePublisherParagraphSpacing = !keepCustomParagraphSpacing,
            typographyPublisherMigratedV1 = true
        )
    }

    fun indentMode(settings: ReaderThemeSettings): ReaderIndentMode =
        ReaderIndentMode.fromKey(settings.paragraphIndentMode)

    fun alignmentMode(settings: ReaderThemeSettings): ReaderAlignmentMode =
        ReaderAlignmentMode.fromKey(settings.textAlignMode)

    fun hyphenationMode(settings: ReaderThemeSettings): ReaderHyphenationMode =
        ReaderHyphenationMode.fromKey(settings.hyphenationMode)

    fun effectiveLineHeightForMetrics(settings: ReaderThemeSettings): Float =
        if (settings.usePublisherLineHeight) DEFAULT_PUBLISHER_FALLBACK_LINE_HEIGHT else settings.lineHeightMultiplier

    /**
     * Resolves first-line paragraph indent in `em` for Native rendering:
     * - PUBLISHER: exact EPUB `text-indent` when > 0.05em (clamped safely), 0 when absent or <= 0.05em.
     * - ALWAYS: uniform [DEFAULT_CUSTOM_INDENT_EM] on regular body prose, excluding structural blocks
     *   (headings, dividers, first paragraph after heading/divider, centered/right, blockquotes,
     *   footnotes, lists, preformatted, drop-caps).
     * - NEVER: 0f everywhere.
     */
    fun resolveNativeFirstLineIndentEm(
        mode: ReaderIndentMode,
        publisherTextIndentEm: Float?,
        suppressAutoIndentAfter: Boolean,
        isStructuralNonIndentBlock: Boolean,
        isCenteredOrRightOrDividerOrDropCap: Boolean
    ): Float = when (mode) {
        ReaderIndentMode.NEVER -> 0f
        ReaderIndentMode.PUBLISHER -> {
            if (isCenteredOrRightOrDividerOrDropCap) {
                0f
            } else {
                publisherTextIndentEm?.takeIf { it > 0.05f }?.coerceIn(0.25f, 3.5f) ?: 0f
            }
        }
        ReaderIndentMode.ALWAYS -> {
            if (isStructuralNonIndentBlock || isCenteredOrRightOrDividerOrDropCap || suppressAutoIndentAfter) {
                0f
            } else {
                DEFAULT_CUSTOM_INDENT_EM
            }
        }
    }

    /**
     * Resolves canonical text alignment ("center", "right", "justify", "left") for Native paragraphs:
     * structural center/right/preformatted always preserved; prose follows [mode].
     */
    fun resolveNativeCanonicalAlign(
        mode: ReaderAlignmentMode,
        explicitAlign: String?,
        isSceneDivider: Boolean,
        isCentered: Boolean,
        isRightAligned: Boolean,
        preserveWhitespace: Boolean
    ): String {
        if (isSceneDivider || explicitAlign == "center" || isCentered) return "center"
        if (explicitAlign == "right" || isRightAligned) return "right"
        if (preserveWhitespace) return "left"
        return when (mode) {
            ReaderAlignmentMode.PUBLISHER -> when (explicitAlign) {
                "justify" -> "justify"
                "left" -> "left"
                else -> "left"
            }
            ReaderAlignmentMode.LEFT -> "left"
            ReaderAlignmentMode.JUSTIFY -> "justify"
        }
    }

    /**
     * Resolves effective line-height multiplier for a Native paragraph.
     */
    fun resolveNativeLineHeightMultiplier(
        usePublisherLineHeight: Boolean,
        customLineHeightMultiplier: Float,
        publisherLineHeightScale: Float?,
        preserveWhitespace: Boolean,
        isFootnote: Boolean
    ): Float {
        if (usePublisherLineHeight) {
            return publisherLineHeightScale?.coerceIn(1.05f, 2.5f)
                ?: DEFAULT_PUBLISHER_FALLBACK_LINE_HEIGHT
        }
        return if (preserveWhitespace || isFootnote) {
            publisherLineHeightScale?.coerceIn(1.1f, 2.2f) ?: customLineHeightMultiplier
        } else {
            customLineHeightMultiplier
        }
    }

    /**
     * Resolves whether hyphenation should be active for a Native paragraph.
     * Unlike the legacy behavior, `ON` applies to both left-aligned and justified prose
     * (matching Readium's `hyphens: auto`).
     */
    fun resolveNativeShouldHyphenate(
        mode: ReaderHyphenationMode,
        publisherHyphens: String?,
        preserveWhitespace: Boolean
    ): Boolean {
        if (preserveWhitespace) return false
        return when (mode) {
            ReaderHyphenationMode.ON -> true
            ReaderHyphenationMode.OFF -> false
            ReaderHyphenationMode.PUBLISHER -> publisherHyphens.equals("auto", ignoreCase = true)
        }
    }

    /**
     * Resolves Native paragraph font size honoring publisher `fontSizeScale` on footnotes too
     * instead of forcing a fixed `-2.5sp` shrink.
     */
    fun resolveNativeParagraphFontSizeSp(
        baseFontSizeSp: Float,
        publisherFontSizeScale: Float?,
        isFootnote: Boolean,
        isSceneDivider: Boolean
    ): Float = when {
        publisherFontSizeScale != null ->
            (baseFontSizeSp * publisherFontSizeScale.coerceIn(0.65f, 2.0f)).coerceAtLeast(11f)
        isFootnote -> (baseFontSizeSp * 0.88f).coerceAtLeast(12f)
        isSceneDivider -> (baseFontSizeSp * 0.90f).coerceAtLeast(13f)
        else -> baseFontSizeSp
    }

    /**
     * Resolves Native bottom margin (in dp) for a paragraph when Publisher paragraph spacing is active:
     * - Honors explicit publisher `margin-bottom` (including 0dp for print-indented books).
     * - When the EPUB declares neither top nor bottom margin and has no first-line indent,
     *   applies a gentle browser-like `<p>` margin (~0.65em) unless `tightNext` is set.
     */
    fun resolveNativePublisherBottomMarginDp(
        marginTopEm: Float?,
        marginBottomEm: Float?,
        resolvedIndentEm: Float,
        fontSizeSp: Float,
        isSceneDivider: Boolean,
        tightNext: Boolean
    ): Float {
        if (isSceneDivider) {
            return marginBottomEm?.takeIf { it > 0f }?.let { (it * fontSizeSp).coerceIn(0f, 48f) } ?: 14f
        }
        if (marginBottomEm != null) {
            return (marginBottomEm * fontSizeSp).coerceIn(0f, 48f)
        }
        if (tightNext) return 0f
        // Print-indented paragraphs with no explicit margin usually sit flush or near-flush;
        // unindented paragraphs with no declared margins get standard browser `<p>` separation.
        return if (marginTopEm == null && resolvedIndentEm <= 0.05f) {
            (0.65f * fontSizeSp).coerceIn(6f, 20f)
        } else {
            0f
        }
    }
}
