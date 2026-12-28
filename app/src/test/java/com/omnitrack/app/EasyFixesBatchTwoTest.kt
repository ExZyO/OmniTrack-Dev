package com.omnitrack.app

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.components.CoverGlowCache
import com.omnitrack.app.ui.screens.reader.resolveReaderCinematicCoverModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EasyFixesBatchTwoTest {

    @Test
    fun readerCinematicCoverPrefersLibraryCustomCoverOverEmbeddedEpubCover() {
        val tempDir = Files.createTempDirectory("omnitrack_cover_test").toFile()
        try {
            val greenCover = File(tempDir, "42_cover_green.webp").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val embeddedYellow = File(tempDir, "epub_embedded_yellow.jpg").apply { writeBytes(byteArrayOf(9, 8, 7)) }

            val item = MediaItemEntity(
                id = 42L,
                title = "Sample Novel",
                coverUrl = "https://example.com/original.jpg",
                customCoverPath = greenCover.absolutePath,
                mediaType = MediaType.NOVEL
            )

            assertEquals(
                greenCover.absolutePath,
                resolveReaderCinematicCoverModel(item, embeddedYellow.absolutePath)
            )
            assertEquals(
                "https://example.com/original.jpg",
                resolveReaderCinematicCoverModel(item.copy(customCoverPath = null), embeddedYellow.absolutePath)
            )
            assertEquals(
                embeddedYellow.absolutePath,
                resolveReaderCinematicCoverModel(null, embeddedYellow.absolutePath)
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun paletteTsvRoundTripsLegacyAndStampedEntries() {
        val legacy = CoverGlowCache.parsePaletteTsvLine("ff112233\thttps://example.com/cover.jpg")
        assertNotNull(legacy)
        assertEquals("https://example.com/cover.jpg", legacy!!.first)
        assertEquals(0xFF112233.toInt(), legacy.second)
        assertNull(legacy.third)

        val formatted = CoverGlowCache.formatPaletteTsvLine("/data/covers/custom/1_cover.webp", 0xFF00AA44.toInt(), "1700000000:4096")
        assertNotNull(formatted)
        val parsed = CoverGlowCache.parsePaletteTsvLine(formatted!!)
        assertNotNull(parsed)
        assertEquals("/data/covers/custom/1_cover.webp", parsed!!.first)
        assertEquals(0xFF00AA44.toInt(), parsed.second)
        assertEquals("1700000000:4096", parsed.third)
    }

    @Test
    fun localFileStampDetectsInPlaceReplacementAndIdentifiesLocalPaths() {
        assertTrue(CoverGlowCache.isLocalFilePath("/data/user/0/app/covers/a.webp"))
        assertTrue(CoverGlowCache.isLocalFilePath("file:///data/user/0/app/covers/a.webp"))
        assertFalse(CoverGlowCache.isLocalFilePath("https://example.com/cover.jpg"))

        val tempFile = Files.createTempFile("omnitrack_stamp_", ".webp").toFile()
        try {
            tempFile.writeBytes(byteArrayOf(1, 2, 3))
            val stamp1 = CoverGlowCache.readLocalFileStamp(tempFile.absolutePath)
            assertNotNull(stamp1)

            tempFile.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7))
            tempFile.setLastModified(tempFile.lastModified() + 5_000L)
            val stamp2 = CoverGlowCache.readLocalFileStamp(tempFile.absolutePath)
            assertNotNull(stamp2)
            assertNotEquals(stamp1, stamp2)
        } finally {
            tempFile.delete()
        }
    }
}
