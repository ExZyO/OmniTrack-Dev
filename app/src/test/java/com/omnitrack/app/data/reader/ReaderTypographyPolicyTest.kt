package com.omnitrack.app.data.reader

import com.omnitrack.app.data.preferences.ReaderThemeSettings
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTypographyPolicyTest {

    @Test
    fun migration_keepsCustomLineAndParagraphSlidersWhenChangedFromLegacyDefaults() {
        val legacyCustom = ReaderThemeSettings(
            lineHeightMultiplier = 1.85f,
            paragraphSpacingDp = 8f,
            typographyPublisherMigratedV1 = false
        )
        val migrated = ReaderTypographyPolicy.migrateTypographySettings(legacyCustom)
        assertTrue(migrated.typographyPublisherMigratedV1)
        assertFalse("Custom line spacing must stay Custom after migration", migrated.usePublisherLineHeight)
        assertFalse("Custom paragraph spacing must stay Custom after migration", migrated.usePublisherParagraphSpacing)
        assertEquals(1.85f, migrated.lineHeightMultiplier, 0.001f)
        assertEquals(8f, migrated.paragraphSpacingDp, 0.01f)
        // Indent, alignment, and hyphenation default to Publisher
        assertEquals(ReaderIndentMode.PUBLISHER, ReaderTypographyPolicy.indentMode(migrated))
        assertEquals(ReaderAlignmentMode.PUBLISHER, ReaderTypographyPolicy.alignmentMode(migrated))
        assertEquals(ReaderHyphenationMode.PUBLISHER, ReaderTypographyPolicy.hyphenationMode(migrated))
    }

    @Test
    fun migration_adoptsPublisherWhenLegacySlidersWereUntouched() {
        val legacyDefault = ReaderThemeSettings(
            lineHeightMultiplier = ReaderTypographyPolicy.LEGACY_DEFAULT_LINE_HEIGHT,
            paragraphSpacingDp = ReaderTypographyPolicy.LEGACY_DEFAULT_PARAGRAPH_SPACING_DP,
            typographyPublisherMigratedV1 = false
        )
        val migrated = ReaderTypographyPolicy.migrateTypographySettings(legacyDefault)
        assertTrue(migrated.typographyPublisherMigratedV1)
        assertTrue(migrated.usePublisherLineHeight)
        assertTrue(migrated.usePublisherParagraphSpacing)
    }

    @Test
    fun migration_doesNotOverwriteAlreadyMigratedSettings() {
        val alreadyMigrated = ReaderThemeSettings(
            lineHeightMultiplier = ReaderTypographyPolicy.LEGACY_DEFAULT_LINE_HEIGHT,
            usePublisherLineHeight = false,
            paragraphSpacingDp = ReaderTypographyPolicy.LEGACY_DEFAULT_PARAGRAPH_SPACING_DP,
            usePublisherParagraphSpacing = false,
            typographyPublisherMigratedV1 = true
        )
        val result = ReaderTypographyPolicy.migrateTypographySettings(alreadyMigrated)
        assertFalse(result.usePublisherLineHeight)
        assertFalse(result.usePublisherParagraphSpacing)
    }

    @Test
    fun nativeIndent_respectsPublisherAlwaysAndNeverIdenticallyToReadium() {
        // Publisher: exact positive em preserved; 0 or absent stays 0
        assertEquals(
            2.1f,
            ReaderTypographyPolicy.resolveNativeFirstLineIndentEm(
                mode = ReaderIndentMode.PUBLISHER,
                publisherTextIndentEm = 2.1f,
                suppressAutoIndentAfter = false,
                isStructuralNonIndentBlock = false,
                isCenteredOrRightOrDividerOrDropCap = false
            ),
            0.001f
        )
        assertEquals(
            0f,
            ReaderTypographyPolicy.resolveNativeFirstLineIndentEm(
                mode = ReaderIndentMode.PUBLISHER,
                publisherTextIndentEm = null,
                suppressAutoIndentAfter = false,
                isStructuralNonIndentBlock = false,
                isCenteredOrRightOrDividerOrDropCap = false
            ),
            0.001f
        )
        assertEquals(
            0f,
            ReaderTypographyPolicy.resolveNativeFirstLineIndentEm(
                mode = ReaderIndentMode.PUBLISHER,
                publisherTextIndentEm = 0f,
                suppressAutoIndentAfter = false,
                isStructuralNonIndentBlock = false,
                isCenteredOrRightOrDividerOrDropCap = false
            ),
            0.001f
        )

        // Always: uniform 1.5em on prose, 0 after headings/dividers or on structural blocks
        assertEquals(
            1.5f,
            ReaderTypographyPolicy.resolveNativeFirstLineIndentEm(
                mode = ReaderIndentMode.ALWAYS,
                publisherTextIndentEm = 0f,
                suppressAutoIndentAfter = false,
                isStructuralNonIndentBlock = false,
                isCenteredOrRightOrDividerOrDropCap = false
            ),
            0.001f
        )
        assertEquals(
            0f,
            ReaderTypographyPolicy.resolveNativeFirstLineIndentEm(
                mode = ReaderIndentMode.ALWAYS,
                publisherTextIndentEm = 2.0f,
                suppressAutoIndentAfter = true,
                isStructuralNonIndentBlock = false,
                isCenteredOrRightOrDividerOrDropCap = false
            ),
            0.001f
        )

        // Never: removes even explicit publisher indent
        assertEquals(
            0f,
            ReaderTypographyPolicy.resolveNativeFirstLineIndentEm(
                mode = ReaderIndentMode.NEVER,
                publisherTextIndentEm = 2.0f,
                suppressAutoIndentAfter = false,
                isStructuralNonIndentBlock = false,
                isCenteredOrRightOrDividerOrDropCap = false
            ),
            0.001f
        )
    }

    @Test
    fun nativeAlignment_respectsPublisherLeftJustifyAndPreservesCenterRight() {
        assertEquals(
            "justify",
            ReaderTypographyPolicy.resolveNativeCanonicalAlign(
                mode = ReaderAlignmentMode.PUBLISHER,
                explicitAlign = "justify",
                isSceneDivider = false,
                isCentered = false,
                isRightAligned = false,
                preserveWhitespace = false
            )
        )
        assertEquals(
            "left",
            ReaderTypographyPolicy.resolveNativeCanonicalAlign(
                mode = ReaderAlignmentMode.PUBLISHER,
                explicitAlign = null,
                isSceneDivider = false,
                isCentered = false,
                isRightAligned = false,
                preserveWhitespace = false
            )
        )
        assertEquals(
            "left",
            ReaderTypographyPolicy.resolveNativeCanonicalAlign(
                mode = ReaderAlignmentMode.LEFT,
                explicitAlign = "justify",
                isSceneDivider = false,
                isCentered = false,
                isRightAligned = false,
                preserveWhitespace = false
            )
        )
        assertEquals(
            "center",
            ReaderTypographyPolicy.resolveNativeCanonicalAlign(
                mode = ReaderAlignmentMode.JUSTIFY,
                explicitAlign = "center",
                isSceneDivider = false,
                isCentered = true,
                isRightAligned = false,
                preserveWhitespace = false
            )
        )
    }

    @Test
    fun nativeHyphenation_worksForLeftAndJustifiedWhenOn_andRespectsCssInPublisherMode() {
        assertTrue(
            ReaderTypographyPolicy.resolveNativeShouldHyphenate(
                mode = ReaderHyphenationMode.PUBLISHER,
                publisherHyphens = "auto",
                preserveWhitespace = false
            )
        )
        assertFalse(
            ReaderTypographyPolicy.resolveNativeShouldHyphenate(
                mode = ReaderHyphenationMode.PUBLISHER,
                publisherHyphens = null,
                preserveWhitespace = false
            )
        )
        assertTrue(
            ReaderTypographyPolicy.resolveNativeShouldHyphenate(
                mode = ReaderHyphenationMode.ON,
                publisherHyphens = "none",
                preserveWhitespace = false
            )
        )
        assertFalse(
            ReaderTypographyPolicy.resolveNativeShouldHyphenate(
                mode = ReaderHyphenationMode.OFF,
                publisherHyphens = "auto",
                preserveWhitespace = false
            )
        )
    }

    @Test
    fun nativeFootnoteFontSize_honorsPublisherScaleBeforeFallback() {
        assertEquals(
            21f * 0.78f,
            ReaderTypographyPolicy.resolveNativeParagraphFontSizeSp(
                baseFontSizeSp = 21f,
                publisherFontSizeScale = 0.78f,
                isFootnote = true,
                isSceneDivider = false
            ),
            0.01f
        )
        assertEquals(
            21f * 0.88f,
            ReaderTypographyPolicy.resolveNativeParagraphFontSizeSp(
                baseFontSizeSp = 21f,
                publisherFontSizeScale = null,
                isFootnote = true,
                isSceneDivider = false
            ),
            0.01f
        )
    }

    @Test
    fun nativePublisherParagraphSpacing_honorsZeroMarginAndUnindentedFallback() {
        assertEquals(
            0f,
            ReaderTypographyPolicy.resolveNativePublisherBottomMarginDp(
                marginTopEm = 0f,
                marginBottomEm = 0f,
                resolvedIndentEm = 1.5f,
                fontSizeSp = 20f,
                isSceneDivider = false,
                tightNext = false
            ),
            0.01f
        )
        val unstyledGap = ReaderTypographyPolicy.resolveNativePublisherBottomMarginDp(
            marginTopEm = null,
            marginBottomEm = null,
            resolvedIndentEm = 0f,
            fontSizeSp = 20f,
            isSceneDivider = false,
            tightNext = false
        )
        assertTrue("Unstyled unindented paragraphs need readable separation", unstyledGap >= 10f)
    }

    @Test
    fun cssCascadeEngine_inheritsLineHeightAndParsesHyphens() {
        val css = "body { line-height: 1.75; hyphens: auto; } p { text-indent: 1.8em; }"
        val sheet = EpubCssCascadeEngine.parseStylesheet(css)
        val doc = Jsoup.parse("<html><body><p>Hello world</p></body></html>")
        val bodyStyle = EpubCssCascadeEngine.resolveElementStyle(doc.body(), sheet)
        val pStyle = EpubCssCascadeEngine.resolveElementStyle(doc.selectFirst("p")!!, sheet, bodyStyle)
        assertEquals(1.75f, pStyle.lineHeightScale ?: 0f, 0.01f)
        assertEquals("auto", pStyle.hyphens)
        assertEquals(1.8f, pStyle.textIndentEm ?: 0f, 0.01f)
    }
}
