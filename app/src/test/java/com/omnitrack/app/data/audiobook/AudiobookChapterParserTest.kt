package com.omnitrack.app.data.audiobook

import androidx.annotation.OptIn
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class AudiobookChapterParserTest {

    @Test
    fun readChpl_parsesNeroChaptersAccurately() {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeByte(1) // version 1
        dos.write(ByteArray(7)) // flags + reserved
        dos.writeByte(2) // 2 chapters
        // Chapter 1: 0ms, "Prologue"
        dos.writeLong(0L)
        dos.writeByte("Prologue".length)
        dos.writeBytes("Prologue")
        // Chapter 2: 65_000ms (65_000 * 10_000 in 100ns units), "Chapter 1"
        dos.writeLong(65_000L * 10_000L)
        dos.writeByte("Chapter 1".length)
        dos.writeBytes("Chapter 1")
        dos.flush()

        val rawMarks = AudiobookChapterParser.readChpl(ParsableByteArray(baos.toByteArray()))
        assertEquals(2, rawMarks.size)
        assertEquals(0L, rawMarks[0].startMs)
        assertEquals("Prologue", rawMarks[0].name)
        assertEquals(65_000L, rawMarks[1].startMs)
        assertEquals("Chapter 1", rawMarks[1].name)

        val chapters = AudiobookChapterParser.normalizeMarksToChapters(rawMarks, totalDurationMs = 180_000L)
        assertEquals(2, chapters.size)
        assertEquals(65_000L, chapters[0].endMs)
        assertEquals(180_000L, chapters[1].endMs)
    }

    @Test
    fun speedAdjustedRemainingMs_scalesCleanlyWithPlaybackSpeed() {
        // 60 minutes remaining at 1.5x speed = 40 minutes real wall-clock time
        val raw = 60L * 60_000L
        assertEquals(40L * 60_000L, AudiobookTimeMath.speedAdjustedRemainingMs(raw, 1.5f))
        assertEquals(30L * 60_000L, AudiobookTimeMath.speedAdjustedRemainingMs(raw, 2.0f))
        assertEquals(raw, AudiobookTimeMath.speedAdjustedRemainingMs(raw, 1.0f))
    }

    @Test
    fun smartRewind_scalesByPauseDurationAndRespectsMax() {
        assertEquals(0L, AudiobookTimeMath.computeSmartRewindMs(pausedDurationMs = 3_000L, maxRewindSec = 8))
        assertEquals(2_000L, AudiobookTimeMath.computeSmartRewindMs(pausedDurationMs = 15_000L, maxRewindSec = 8))
        assertEquals(4_000L, AudiobookTimeMath.computeSmartRewindMs(pausedDurationMs = 60_000L, maxRewindSec = 8))
        assertEquals(8_000L, AudiobookTimeMath.computeSmartRewindMs(pausedDurationMs = 900_000L, maxRewindSec = 8))
        assertEquals(5_000L, AudiobookTimeMath.computeSmartRewindMs(pausedDurationMs = 900_000L, maxRewindSec = 5))
    }

    @Test
    fun chapterSyncOffset_mapsBidirectionallyWithClamping() {
        assertEquals(43, AudiobookTimeMath.readerToAudioChapter(readerChapterIndex = 42, offset = 1, audioChapterCount = 100))
        assertEquals(42, AudiobookTimeMath.audioToReaderChapter(audioChapterIndex = 43, offset = 1, readerChapterCount = 100))
        assertEquals(0, AudiobookTimeMath.readerToAudioChapter(readerChapterIndex = 0, offset = -3, audioChapterCount = 100))
        assertEquals(99, AudiobookTimeMath.readerToAudioChapter(readerChapterIndex = 99, offset = 5, audioChapterCount = 100))
    }

    @Test
    fun formatTimestamp_handlesMinutesAndHours() {
        assertEquals("14:22", AudiobookTimeMath.formatTimestamp((14 * 60 + 22) * 1000L))
        assertEquals("1:05:09", AudiobookTimeMath.formatTimestamp((3600 + 5 * 60 + 9) * 1000L))
        assertTrue(AudiobookTimeMath.formatDurationShort(2 * 3600_000L + 15 * 60_000L) == "2h 15m")
    }

    @Test
    fun omnibusMatcher_resolvesVolumesByChapterSpanAndAutoAdvances() {
        val json = Json { ignoreUnknownKeys = true }
        fun makeChapters(count: Int): String = json.encodeToString(
            ListSerializer(AudiobookChapter.serializer()),
            List(count) { i -> AudiobookChapter(i, "Ch ${i + 1}", i * 60_000L, (i + 1) * 60_000L, 0) }
        )
        // Omnibus: Book 1 covers EPUB Ch 0..39 (offset 0), Book 2 covers EPUB Ch 40..84 (offset -40), Book 3 covers Ch 85..119 (offset -85)
        val b1 = LocalAudiobookEntity(uri = "ab://b1", fileName = "Book 1.m4b", displayTitle = "Series Book 1", chapterSyncOffset = 0, chaptersJson = makeChapters(40))
        val b2 = LocalAudiobookEntity(uri = "ab://b2", fileName = "Book 2.m4b", displayTitle = "Series Book 2", chapterSyncOffset = -40, chaptersJson = makeChapters(45))
        val b3 = LocalAudiobookEntity(uri = "ab://b3", fileName = "Book 3.m4b", displayTitle = "Series Book 3", chapterSyncOffset = -85, chaptersJson = makeChapters(35))
        val unsorted = listOf(b3, b1, b2)

        val sorted = AudiobookOmnibusMatcher.sortVolumes(unsorted)
        assertEquals(listOf("ab://b1", "ab://b2", "ab://b3"), sorted.map { it.uri })

        assertEquals("ab://b1", AudiobookOmnibusMatcher.findBestVolumeForReaderChapter(unsorted, 12)?.uri)
        assertEquals("ab://b2", AudiobookOmnibusMatcher.findBestVolumeForReaderChapter(unsorted, 40)?.uri)
        assertEquals("ab://b2", AudiobookOmnibusMatcher.findBestVolumeForReaderChapter(unsorted, 70)?.uri)
        assertEquals("ab://b3", AudiobookOmnibusMatcher.findBestVolumeForReaderChapter(unsorted, 90)?.uri)

        assertEquals("ab://b2", AudiobookOmnibusMatcher.findNextVolume(unsorted, "ab://b1")?.uri)
        assertEquals("ab://b3", AudiobookOmnibusMatcher.findNextVolume(unsorted, "ab://b2")?.uri)
        assertNull(AudiobookOmnibusMatcher.findNextVolume(unsorted, "ab://b3"))

        // One-tap Match Current Chapter: reader at Ch 40, audio at Ch 0 -> offset -40
        val offset = AudiobookOmnibusMatcher.computeSyncOffsetForCurrentChapter(readerChapterIndex = 40, audioChapterIndex = 0)
        assertEquals(-40, offset)
        assertEquals(0, AudiobookTimeMath.readerToAudioChapter(40, offset, 45))
        assertEquals(40, AudiobookTimeMath.audioToReaderChapter(0, offset, 200))

        // Manual reorder takes priority when explicit sortOrder is assigned
        val reordered = AudiobookOmnibusMatcher.sortVolumes(
            listOf(b1.copy(sortOrder = 2), b2.copy(sortOrder = 1), b3.copy(sortOrder = 3))
        )
        assertEquals(listOf("ab://b2", "ab://b1", "ab://b3"), reordered.map { it.uri })

        // Auto-Align chains volumes back-to-back starting from EPUB Ch 0
        val aligned = AudiobookOmnibusMatcher.computeAutoAlignedOffsets(listOf(b1, b2, b3), firstStartReaderChapter = 0)
        assertEquals(0, aligned["ab://b1"])
        assertEquals(-40, aligned["ab://b2"])
        assertEquals(-85, aligned["ab://b3"])
    }
}
