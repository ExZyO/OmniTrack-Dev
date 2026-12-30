package com.omnitrack.app.ui

import com.omnitrack.app.data.model.BookFormat
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.reader.ScannedBookFile
import com.omnitrack.app.data.reader.ScannedBookFolder
import com.omnitrack.app.ui.screens.detail.components.bookStepOptionsFor
import com.omnitrack.app.ui.screens.detail.components.computeBookProgressFraction
import com.omnitrack.app.ui.screens.detail.components.formatVolumeDate
import com.omnitrack.app.ui.screens.detail.components.iconForBookFormat
import com.omnitrack.app.ui.screens.reader.LocalBookSortMode
import com.omnitrack.app.ui.screens.reader.PickerListRow
import com.omnitrack.app.ui.screens.reader.filterAndSortBookFolders
import com.omnitrack.app.ui.screens.reader.flattenPickerRows
import com.omnitrack.app.ui.screens.reader.formatPickerFileSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave4SplitParityTest {

    @Test
    fun computeBookProgressFraction_clampsAndHandlesAllModes() {
        assertEquals(0.5f, computeBookProgressFraction(BookTrackingMode.PAGES, 50.0, 100.0, 0, null), 0.001f)
        assertEquals(1.0f, computeBookProgressFraction(BookTrackingMode.PAGES, 140.0, 100.0, 0, null), 0.001f)
        assertEquals(0.0f, computeBookProgressFraction(BookTrackingMode.PAGES, 50.0, null, 0, null), 0.001f)
        assertEquals(0.25f, computeBookProgressFraction(BookTrackingMode.PERCENT, 25.0, null, 0, null), 0.001f)
        assertEquals(0.5f, computeBookProgressFraction(BookTrackingMode.AUDIO_MINUTES, 0.0, null, 30, 60), 0.001f)
        assertEquals(0.0f, computeBookProgressFraction(BookTrackingMode.AUDIO_MINUTES, 0.0, null, 30, 0), 0.001f)
    }

    @Test
    fun bookStepOptionsAndIcons_matchTrackingModeAndUnit() {
        assertEquals(listOf(-1, 1, 5), bookStepOptionsFor(BookTrackingMode.PAGES, "CHAPTERS").map { it.first })
        assertEquals(listOf(-1, 10, 25), bookStepOptionsFor(BookTrackingMode.PAGES, "PAGES").map { it.first })
        assertEquals(listOf(-5, 5, 10), bookStepOptionsFor(BookTrackingMode.PERCENT, "PAGES").map { it.first })
        assertEquals(listOf(-15, 15, 60), bookStepOptionsFor(BookTrackingMode.AUDIO_MINUTES, "PAGES").map { it.first })
        BookFormat.entries.forEach { format ->
            assertNotNull(iconForBookFormat(format))
        }
    }

    @Test
    fun filterAndSortBookFolders_filtersFormatSizeDuplicatesAndSorts() {
        val dup = ScannedBookFile("uri://1", "BookA.epub", "epub", 2048L, 1000L, "Series", "Arc 1", "Series/Arc 1/BookA.epub", "dup-a")
        val dupCopy = ScannedBookFile("uri://2", "BookA_copy.epub", "epub", 2048L, 2000L, "Series", "Arc 1", "Series/Arc 1/BookA_copy.epub", "dup-a")
        val tinyTxt = ScannedBookFile("uri://3", "Notes.txt", "txt", 100L, 3000L, "Misc", null, "Misc/Notes.txt", "dup-n")
        val folders = listOf(
            ScannedBookFolder("Misc", "Misc", 3000L, listOf(tinyTxt)),
            ScannedBookFolder("Series", "Series", 2000L, listOf(dup, dupCopy))
        )

        val result = filterAndSortBookFolders(
            scannedFolders = folders,
            searchQuery = "",
            sortMode = LocalBookSortMode.FILENAME,
            selectedFormats = setOf("epub"),
            minBytes = 1024L,
            ignoreDuplicates = true,
            onlyInBackup = false,
            importedBackupBookKeys = emptySet(),
            backupStemSet = emptySet()
        )
        assertEquals(1, result.size)
        assertEquals("Series", result.first().title)
        assertEquals(1, result.first().files.size)
        assertEquals("uri://1", result.first().files.first().uri)
    }

    @Test
    fun flattenPickerRows_emitsUniqueKeysSubGroupsAndFileSizes() {
        val f1 = ScannedBookFile("uri://same", "Vol1.epub", "epub", 2 * 1024 * 1024L, 1000L, "Saga", "Part 1", "Saga/Part 1/Vol1.epub", "k1")
        val f2 = ScannedBookFile("uri://same", "Vol2.epub", "epub", 512L, 2000L, "Saga", "Part 1", "Saga/Part 1/Vol2.epub", "k2")
        val rows = flattenPickerRows(
            filteredFolders = listOf(ScannedBookFolder("Saga", "Saga", 2000L, listOf(f1, f2))),
            sortMode = LocalBookSortMode.FILENAME,
            isFileAlreadyImported = { it.fileName == "Vol1.epub" }
        )
        val keys = rows.map { it.stableKey }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(rows.any { it is PickerListRow.SubGroupHeader && it.subGroup == "Part 1" })
        val fileRows = rows.filterIsInstance<PickerListRow.FileRow>()
        assertEquals(2, fileRows.size)
        assertTrue(fileRows[0].alreadyImported)
        assertEquals("2.0 MB", fileRows[0].sizeLabel)
        assertEquals("1 KB", formatPickerFileSize(512L))
        assertEquals("0 KB", formatPickerFileSize(0L))
    }

    @Test
    fun formatVolumeDate_formatsIsoDatesFallsBackAndHandlesBlank() {
        assertNull(formatVolumeDate(null))
        assertNull(formatVolumeDate("   "))
        assertEquals("Jan 5, 2024", formatVolumeDate("2024-01-05"))
        assertEquals("2024-99-99", formatVolumeDate("2024-99-99"))
    }
}
