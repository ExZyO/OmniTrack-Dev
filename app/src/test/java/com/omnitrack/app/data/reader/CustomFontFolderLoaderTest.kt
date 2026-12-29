package com.omnitrack.app.data.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomFontFolderLoaderTest {

    @Test
    fun mergeCustomFonts_prefersImportedAndFiltersHiddenFolderFonts() {
        val imported = listOf(
            EpubEmbeddedFont("Literata", "/imported/Literata-Regular.ttf", isBold = false, isItalic = false),
            EpubEmbeddedFont("Literata", "/imported/Literata-Bold.ttf", isBold = true, isItalic = false)
        )
        val folder = listOf(
            EpubEmbeddedFont("Literata", "/folder/Literata-Regular.ttf", isBold = false, isItalic = false),
            EpubEmbeddedFont("Bookerly", "/folder/Bookerly-Regular.ttf", isBold = false, isItalic = false),
            EpubEmbeddedFont("Crimson Pro", "/folder/CrimsonPro-Regular.otf", isBold = false, isItalic = false)
        )

        val merged = CustomFontFolderLoader.mergeCustomFonts(
            imported = imported,
            folderFonts = folder,
            hiddenFamilies = setOf("bookerly")
        )
        assertEquals(3, merged.size)
        assertEquals("/imported/Literata-Regular.ttf", merged.first { it.familyName == "Literata" && !it.isBold }.filePath)
        assertTrue(merged.none { it.familyName.equals("Bookerly", ignoreCase = true) })
        assertTrue(merged.any { it.familyName == "Crimson Pro" })
    }

    @Test
    fun buildFamilyInfoList_countsVariantsAndSourcesAccurately() {
        val imported = listOf(
            EpubEmbeddedFont("Literata", "/i/r.ttf", isBold = false, isItalic = false),
            EpubEmbeddedFont("Literata", "/i/b.ttf", isBold = true, isItalic = false),
            EpubEmbeddedFont("Literata", "/i/i.ttf", isBold = false, isItalic = true)
        )
        val folder = listOf(
            EpubEmbeddedFont("Bookerly", "/f/r.ttf", isBold = false, isItalic = false)
        )

        val infos = CustomFontFolderLoader.buildFamilyInfoList(imported, folder, hiddenFamilies = emptySet())
        assertEquals(2, infos.size)
        val bookerly = infos[0]
        val literata = infos[1]
        assertEquals("Bookerly", bookerly.familyName)
        assertEquals(1, bookerly.variantCount)
        assertTrue(bookerly.fromFolder && !bookerly.fromImported)

        assertEquals("Literata", literata.familyName)
        assertEquals(3, literata.variantCount)
        assertTrue(literata.fromImported && !literata.fromFolder)
    }

    @Test
    fun resolveActiveFontAfterRemoval_resetsToBookDefaultWhenActiveRemoved() {
        assertNull(
            CustomFontFolderLoader.resolveActiveFontAfterRemoval("Literata", listOf("literata", "Bookerly"))
        )
        assertEquals(
            "Crimson Pro",
            CustomFontFolderLoader.resolveActiveFontAfterRemoval("Crimson Pro", listOf("Literata"))
        )
        assertNull(
            CustomFontFolderLoader.resolveActiveFontAfterRemoval(null, listOf("Literata"))
        )
    }

    @Test
    fun detectValidFontExtension_recognizesExtensionsAndMagicHeaders() {
        assertEquals("ttf", CustomFontFolderLoader.detectValidFontExtension("Bookerly.ttf", byteArrayOf(0, 0, 0, 0)))
        assertEquals("otf", CustomFontFolderLoader.detectValidFontExtension("Literata.OTF", byteArrayOf(0, 0, 0, 0)))
        assertEquals("otf", CustomFontFolderLoader.detectValidFontExtension("stripped_name", byteArrayOf(0x4F, 0x54, 0x54, 0x4F)))
        assertEquals("ttf", CustomFontFolderLoader.detectValidFontExtension("stripped_name", byteArrayOf(0x00, 0x01, 0x00, 0x00)))
        assertNull(CustomFontFolderLoader.detectValidFontExtension("notes.txt", "hello".toByteArray()))
    }
}
