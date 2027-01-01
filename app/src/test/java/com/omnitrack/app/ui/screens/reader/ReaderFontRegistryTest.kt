package com.omnitrack.app.ui.screens.reader

import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Regression: fontless EPUBs (no embedded fonts, no CSS font-family) rendered in a comic
 * custom-folder font in native publisher mode, because EPUB_DEFAULT picked the first family
 * in the merged embedded+custom map.
 */
class ReaderFontRegistryTest {

    // Sentinels: Monospace stands in for a comic custom-folder font, SansSerif for an embedded one.
    private val comicCustom = FontFamily.Monospace
    private val embedded = FontFamily.SansSerif

    @Test
    fun publisherPrimary_fontlessBookWithCustomFolder_isSerifNotCustom() {
        val families = linkedMapOf("comic custom" to comicCustom)
        assertEquals(FontFamily.Serif, selectPublisherPrimaryFont(families, emptySet()))
    }

    @Test
    fun publisherPrimary_bookWithEmbeddedFont_usesEmbeddedNotCustom() {
        val families = linkedMapOf("comic custom" to comicCustom, "book face" to embedded)
        assertEquals(embedded, selectPublisherPrimaryFont(families, setOf("book face")))
    }

    @Test
    fun resolveFont_genericSerif_neverPartialMatchesCustomFamily() {
        val registry = ReaderFontRegistry(
            primaryBodyFont = FontFamily.Serif,
            familiesByNormName = mapOf("comic serif" to comicCustom),
            userOverrodeBodyFont = false
        )
        assertEquals(FontFamily.Serif, registry.resolveFont("serif"))
        assertEquals(FontFamily.Serif, registry.resolveFont(null))
    }

    @Test
    fun resolveFont_genericKeyword_neverHijackedByCustomFileNamedSerif() {
        // A custom-folder file literally named serif.ttf must not hijack generic CSS.
        val registry = ReaderFontRegistry(
            primaryBodyFont = FontFamily.Serif,
            familiesByNormName = mapOf("serif" to comicCustom, "monospace" to comicCustom),
            userOverrodeBodyFont = false
        )
        assertEquals(FontFamily.Serif, registry.resolveFont("serif"))
        assertEquals(FontFamily.Monospace, registry.resolveFont("monospace"))
    }

    @Test
    fun resolveFont_scriptSubstringName_isNotCursive() {
        val registry = ReaderFontRegistry(
            primaryBodyFont = FontFamily.Serif,
            familiesByNormName = emptyMap(),
            userOverrodeBodyFont = false
        )
        assertNotEquals(FontFamily.Cursive, registry.resolveFont("Manuscript"))
        assertEquals(FontFamily.Serif, registry.resolveFont("Brush Script MT"))
        // Explicit generic cursive still maps to Cursive.
        assertEquals(FontFamily.Cursive, registry.resolveFont("cursive"))
    }

    @Test
    fun resolveFont_exactAndEmbeddedPartial_stillResolve() {
        val registry = ReaderFontRegistry(
            primaryBodyFont = FontFamily.Serif,
            familiesByNormName = mapOf("book face" to embedded, "comic custom" to comicCustom),
            userOverrodeBodyFont = false,
            embeddedNormNames = setOf("book face")
        )
        assertEquals(embedded, registry.resolveFont("Book Face"))
        assertEquals(embedded, registry.resolveFont("Book Face Bold"))
        // Partial match against a custom-folder family must not leak into publisher rendering.
        assertEquals(FontFamily.Serif, registry.resolveFont("Comic Custom Bold"))
    }

    @Test
    fun resolveFont_commaStack_triesFamiliesInOrder() {
        val registry = ReaderFontRegistry(
            primaryBodyFont = FontFamily.SansSerif,
            familiesByNormName = emptyMap(),
            userOverrodeBodyFont = false
        )
        assertEquals(FontFamily.Serif, registry.resolveFont("Georgia, serif"))
        assertEquals(FontFamily.Serif, registry.resolveFont("\"Unknown Face\", serif"))
        assertEquals(FontFamily.SansSerif, registry.resolveFont("Unknown Face, sans-serif"))
    }

    @Test
    fun resolveFont_userOverride_winsExceptMono() {
        val registry = ReaderFontRegistry(
            primaryBodyFont = comicCustom,
            familiesByNormName = mapOf("book face" to embedded),
            userOverrodeBodyFont = true,
            embeddedNormNames = setOf("book face")
        )
        assertEquals(comicCustom, registry.resolveFont("Book Face"))
        assertEquals(comicCustom, registry.resolveFont("Brush Script MT"))
        assertEquals(FontFamily.Monospace, registry.resolveFont("Courier New"))
    }
}
