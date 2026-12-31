package com.omnitrack.app.data.reader

import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BookIndexCancellationTest {

    @Test
    fun writeChaptersAtomicallyTo_stopsEarlyAndCleansTempFilesWhenCancelled() {
        val tempDir = Files.createTempDirectory("omnitrack_mmap_cancel_test").toFile()
        try {
            val cancelled = AtomicBoolean(false)
            val generated = AtomicInteger(0)

            val wrote = BookTextMmapStore.writeChaptersAtomicallyTo(
                dir = tempDir,
                binFileName = BookTextMmapStore.BIN_FILE_NAME,
                idxFileName = BookTextMmapStore.IDX_FILE_NAME,
                chapterCount = 100,
                isCancelled = { cancelled.get() }
            ) { idx ->
                val count = generated.incrementAndGet()
                if (count == 3) cancelled.set(true)
                "Chapter $idx body text"
            }

            assertFalse(wrote)
            assertEquals(3, generated.get())
            assertFalse(File(tempDir, BookTextMmapStore.BIN_FILE_NAME).exists())
            assertFalse(File(tempDir, BookTextMmapStore.IDX_FILE_NAME).exists())
            assertFalse(File(tempDir, "${BookTextMmapStore.BIN_FILE_NAME}.tmp").exists())
            assertFalse(File(tempDir, "${BookTextMmapStore.IDX_FILE_NAME}.tmp").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
