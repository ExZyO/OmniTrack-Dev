package com.omnitrack.app.data.audiobook

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.ExtractorInput
import com.omnitrack.app.util.AppLogger
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ParsedAudiobookMeta(
    val title: String,
    val author: String?,
    val durationMs: Long,
    val coverPath: String?,
    val chapters: List<AudiobookChapter>
)

internal data class RawChapterMark(val startMs: Long, val name: String)

/**
 * Battle-tested MP4/M4B chapter extractor adapted from PaulWoitaschek/Voice's
 * `Mp4ChapterExtractor` + `Mp4Boxes` + `Mp4Input`.
 *
 * Supports:
 * - Nero `moov/udta/chpl` chapter boxes
 * - QuickTime `tref/chap` text-track chapters (UTF-8, UTF-16BE, UTF-16LE BOMs)
 * - 64-bit `co64` offsets for >4 GB `.m4b` audiobooks
 * - Random-access `DataSource` seeking (works directly on Android SAF `content://` URIs)
 * - Corrupt box-count bounds protection
 */
@OptIn(UnstableApi::class)
object AudiobookChapterParser {

    private const val HEADER_SIZE = 8
    private const val LONG_HEADER_SIZE = 16
    private const val MAX_PAYLOAD_SIZE = 1024 * 1024L
    private const val MAX_SKIP_BY_READING = 256 * 1024L
    private const val TRACK = "moov/trak"
    private const val SAMPLE_TABLE = "$TRACK/mdia/minf/stbl"

    internal class Mp4Boxes {
        val tracks = mutableListOf<Mp4Track>()
        var neroChapters: List<RawChapterMark> = emptyList()

        fun chapterTrack(): Mp4Track? =
            tracks
                .flatMap { it.chapterTrackIds }
                .firstNotNullOfOrNull { id -> tracks.firstOrNull { it.id == id && !it.isVideo } }
    }

    internal class Mp4Track {
        var id: Int? = null
        var isVideo = false
        var chapterTrackIds: List<Int> = emptyList()
        var timeScale: Long? = null
        var durations: List<SttsEntry> = emptyList()
        var stscEntries: List<StscEntry> = emptyList()
        var chunkOffsets: List<Long> = emptyList()
        var sampleSizes: SampleSizes? = null
    }

    internal class SampleSizes(
        val count: Int,
        private val uniformSize: Int,
        private val sizes: IntArray
    ) {
        operator fun get(index: Int): Int = if (uniformSize != 0) uniformSize else sizes[index]
    }

    internal data class SttsEntry(val sampleCount: Long, val sampleDuration: Long)
    internal data class StscEntry(val firstChunk: Long, val samplesPerChunk: Int)

    private class Mp4Input(
        private val dataSource: DataSource,
        private val uri: Uri
    ) {
        private var input: ExtractorInput = open(0L)
        private var isOpen = true
        val position: Long get() = input.position

        fun readFully(target: ByteArray, offset: Int, length: Int): Boolean = try {
            input.readFully(target, offset, length, true)
        } catch (_: EOFException) {
            false
        }

        fun skip(length: Long): Boolean = if (length <= MAX_SKIP_BY_READING) {
            try {
                input.skipFully(length.toInt(), true)
            } catch (_: EOFException) {
                false
            }
        } else {
            reopen(input.position + length)
        }

        fun seekTo(position: Long): Boolean = (isOpen && position == input.position) || reopen(position)

        private fun reopen(position: Long): Boolean {
            isOpen = try {
                dataSource.close()
                input = open(position)
                true
            } catch (_: IOException) {
                false
            }
            return isOpen
        }

        private fun open(position: Long): ExtractorInput {
            val length = dataSource.open(DataSpec.Builder().setUri(uri).setPosition(position).build())
            return DefaultExtractorInput(dataSource, position, length)
        }
    }

    private val boxReaders: Map<String, Mp4Boxes.(ParsableByteArray) -> Unit> = mapOf(
        "moov/udta/chpl" to { neroChapters = readChpl(it) },
        "$TRACK/tkhd" to { tracks.last().id = readTkhd(it) },
        "$TRACK/tref/chap" to { tracks.last().chapterTrackIds = readChap(it) },
        "$TRACK/mdia/mdhd" to { tracks.last().timeScale = readMdhd(it) },
        "$TRACK/mdia/hdlr" to { tracks.last().isVideo = readHdlr(it) == "vide" },
        "$SAMPLE_TABLE/stts" to { tracks.last().durations = readStts(it) },
        "$SAMPLE_TABLE/stsc" to { tracks.last().stscEntries = readStsc(it) },
        "$SAMPLE_TABLE/stsz" to { tracks.last().sampleSizes = readStsz(it) },
        "$SAMPLE_TABLE/stco" to { tracks.last().chunkOffsets = readStco(it) },
        "$SAMPLE_TABLE/co64" to { tracks.last().chunkOffsets = readCo64(it) }
    )

    internal fun readChpl(box: ParsableByteArray): List<RawChapterMark> {
        if (box.bytesLeft() < 5) return emptyList()
        val version = box.readUnsignedByte()
        val skip = if (version == 0) 3 else 7
        if (box.bytesLeft() < skip + 1) return emptyList()
        box.skipBytes(skip)
        val count = box.readUnsignedByte()
        val out = ArrayList<RawChapterMark>(count)
        repeat(count) {
            if (box.bytesLeft() < 9) return out
            val start = box.readUnsignedLongToLong()
            val nameLen = box.readUnsignedByte().coerceAtMost(box.bytesLeft())
            val name = box.readString(nameLen)
            out += RawChapterMark(startMs = start / 10_000L, name = name)
        }
        return out
    }

    private fun readTkhd(box: ParsableByteArray): Int {
        box.skipTimes()
        return if (box.bytesLeft() >= 4) box.readUnsignedIntToInt() else 0
    }

    private fun readMdhd(box: ParsableByteArray): Long {
        box.skipTimes()
        return if (box.bytesLeft() >= 4) box.readUnsignedInt() else 1000L
    }

    private fun ParsableByteArray.skipTimes() {
        if (bytesLeft() < 1) return
        val version = readUnsignedByte()
        val bytes = 3 + if (version == 0) 8 else 16
        if (bytesLeft() >= bytes) skipBytes(bytes)
    }

    private fun readChap(box: ParsableByteArray): List<Int> =
        List(box.bytesLeft() / 4) { box.readUnsignedIntToInt() }

    internal fun readHdlr(box: ParsableByteArray): String {
        if (box.bytesLeft() < 12) return ""
        box.skipBytes(8)
        return box.readString(4)
    }

    internal fun readStts(box: ParsableByteArray): List<SttsEntry> =
        List(box.readEntryCount(entrySize = 8)) {
            SttsEntry(sampleCount = box.readUnsignedInt(), sampleDuration = box.readUnsignedInt())
        }

    private fun readStsc(box: ParsableByteArray): List<StscEntry> =
        List(box.readEntryCount(entrySize = 12)) {
            StscEntry(firstChunk = box.readUnsignedInt(), samplesPerChunk = box.readUnsignedIntToInt())
                .also { if (box.bytesLeft() >= 4) box.skipBytes(4) }
        }

    private fun readStsz(box: ParsableByteArray): SampleSizes {
        if (box.bytesLeft() < 12) return SampleSizes(0, 0, IntArray(0))
        box.skipBytes(4)
        val uniformSize = box.readUnsignedIntToInt()
        val count = box.readUnsignedIntToInt()
        val sizes = if (uniformSize == 0) {
            IntArray(count.coerceAtMost(box.bytesLeft() / 4)) { box.readUnsignedIntToInt() }
        } else {
            IntArray(0)
        }
        return SampleSizes(if (uniformSize == 0) sizes.size else count, uniformSize, sizes)
    }

    private fun readStco(box: ParsableByteArray): List<Long> =
        List(box.readEntryCount(entrySize = 4)) { box.readUnsignedInt() }

    private fun readCo64(box: ParsableByteArray): List<Long> =
        List(box.readEntryCount(entrySize = 8)) { box.readUnsignedLongToLong() }

    private fun ParsableByteArray.readEntryCount(entrySize: Int): Int {
        if (bytesLeft() < 8) return 0
        skipBytes(4)
        return readUnsignedIntToInt().coerceAtMost(bytesLeft() / entrySize)
    }

    suspend fun extractMp4Chapters(context: Context, uri: Uri, totalDurationMs: Long): List<AudiobookChapter> =
        withContext(Dispatchers.IO) {
            val dataSource = DefaultDataSource.Factory(context).createDataSource()
            try {
                val input = Mp4Input(dataSource, uri)
                val boxes = Mp4Boxes()
                readBoxes(input, parentPath = null, end = Long.MAX_VALUE, boxes = boxes)
                val rawMarks = boxes.neroChapters.ifEmpty {
                    boxes.chapterTrack()?.let { readChapterTrack(input, it) }.orEmpty()
                }
                normalizeMarksToChapters(rawMarks, totalDurationMs)
            } catch (e: Exception) {
                AppLogger.w("AudiobookParser", "MP4 chapter extraction failed: ${e.message}")
                emptyList()
            } finally {
                runCatching { dataSource.close() }
            }
        }

    internal fun normalizeMarksToChapters(rawMarks: List<RawChapterMark>, totalDurationMs: Long): List<AudiobookChapter> {
        if (rawMarks.isEmpty()) return emptyList()
        val sorted = rawMarks.sortedBy { it.startMs }
        return sorted.mapIndexed { idx, mark ->
            val start = mark.startMs.coerceAtLeast(0L)
            val nextStart = sorted.getOrNull(idx + 1)?.startMs ?: totalDurationMs.coerceAtLeast(start)
            val end = nextStart.coerceAtLeast(start)
            val cleanTitle = mark.name.trim().ifBlank { "Chapter ${idx + 1}" }
            AudiobookChapter(index = idx, title = cleanTitle, startMs = start, endMs = end, trackIndex = 0)
        }
    }

    private fun readBoxes(input: Mp4Input, parentPath: String?, end: Long, boxes: Mp4Boxes): Boolean {
        val header = ParsableByteArray(LONG_HEADER_SIZE)
        while (input.position < end) {
            header.setPosition(0)
            if (!input.readFully(header.data, 0, HEADER_SIZE)) return false
            var size = header.readUnsignedInt()
            val type = header.readString(4)
            var headerSize = HEADER_SIZE
            if (size == 1L) {
                if (!input.readFully(header.data, HEADER_SIZE, 8)) return false
                size = header.readUnsignedLongToLong()
                headerSize = LONG_HEADER_SIZE
            }
            if (size < headerSize) return true
            val payloadSize = size - headerSize
            val payloadEnd = input.position + payloadSize
            val path = if (parentPath == null) type else "$parentPath/$type"
            val reader = boxReaders[path]
            when {
                path == "moof" -> return false
                reader != null && payloadSize <= MAX_PAYLOAD_SIZE -> {
                    val payload = ParsableByteArray(payloadSize.toInt())
                    if (!input.readFully(payload.data, 0, payloadSize.toInt())) return false
                    boxes.reader(payload)
                    if (boxes.neroChapters.isNotEmpty()) return false
                }
                reader == null && boxReaders.keys.any { it.startsWith("$path/") } -> {
                    if (path == TRACK) boxes.tracks += Mp4Track()
                    if (!readBoxes(input, path, payloadEnd, boxes)) return false
                }
            }
            if (input.position < payloadEnd && !input.skip(payloadEnd - input.position)) return false
        }
        return true
    }

    private fun readChapterTrack(input: Mp4Input, track: Mp4Track): List<RawChapterMark> {
        val timeScale = track.timeScale?.takeIf { it > 0L } ?: return emptyList()
        val sampleSizes = track.sampleSizes ?: return emptyList()
        val sampleDurations = track.durations
            .asSequence()
            .flatMap { entry ->
                generateSequence { entry.sampleDuration }
                    .take(entry.sampleCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            .iterator()
        val chapters = mutableListOf<RawChapterMark>()
        var position = 0L
        var sampleIndex = 0
        track.chunkOffsets.forEachIndexed { chunkIndex, chunkOffset ->
            var sampleOffset = chunkOffset
            val samplesInChunk = track.stscEntries.lastOrNull { it.firstChunk <= chunkIndex + 1 }?.samplesPerChunk ?: 1
            repeat(samplesInChunk) {
                if (sampleIndex >= sampleSizes.count) return chapters
                val sampleSize = sampleSizes[sampleIndex]
                if (sampleSize >= 2) {
                    val name = readChapterName(input, sampleOffset, sampleSize) ?: return chapters
                    chapters += RawChapterMark(startMs = position * 1000L / timeScale, name = name)
                }
                if (sampleDurations.hasNext()) position += sampleDurations.next()
                sampleOffset += sampleSize
                sampleIndex++
            }
        }
        return chapters
    }

    private fun readChapterName(input: Mp4Input, offset: Long, sampleSize: Int): String? {
        val length = ParsableByteArray(2)
        if (!input.seekTo(offset) || !input.readFully(length.data, 0, 2)) return null
        val text = ByteArray(length.readUnsignedShort().coerceAtMost(sampleSize - 2))
        if (!input.readFully(text, 0, text.size)) return null
        val bom = if (text.size >= 2) ParsableByteArray(text).readUnsignedShort() else 0
        return when (bom) {
            0xFEFF -> String(text, 2, text.size - 2, Charsets.UTF_16BE)
            0xFFFE -> String(text, 2, text.size - 2, Charsets.UTF_16LE)
            else -> String(text, Charsets.UTF_8)
        }
    }

    suspend fun parseSingleAudioFile(
        context: Context,
        uri: Uri,
        fileName: String
    ): ParsedAudiobookMeta = withContext(Dispatchers.IO) {
        val fallbackTitle = fileName.substringBeforeLast('.').replace('_', ' ').trim().ifBlank { "Audiobook" }
        var title = fallbackTitle
        var author: String? = null
        var durationMs = 0L
        var coverPath: String? = null

        val retriever = MediaMetadataRetriever()
        runCatching {
            retriever.setDataSource(context, uri)
            val metaAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
            val metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
            title = metaAlbum?.takeIf { it.isNotBlank() } ?: metaTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle
            author = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
                    ?.takeIf { it.isNotBlank() }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val artBytes = retriever.embeddedPicture
            if (artBytes != null && artBytes.isNotEmpty()) {
                coverPath = saveCoverBytes(context, uri.toString(), artBytes)
            }
        }
        runCatching { retriever.release() }

        val lower = fileName.lowercase()
        val chapters = if (lower.endsWith(".m4b") || lower.endsWith(".m4a") || lower.endsWith(".mp4")) {
            extractMp4Chapters(context, uri, durationMs)
        } else {
            emptyList()
        }.ifEmpty {
            listOf(AudiobookChapter(index = 0, title = title, startMs = 0L, endMs = durationMs, trackIndex = 0))
        }

        ParsedAudiobookMeta(
            title = title,
            author = author,
            durationMs = durationMs.coerceAtLeast(chapters.lastOrNull()?.endMs ?: 0L),
            coverPath = coverPath,
            chapters = chapters
        )
    }

    private fun saveCoverBytes(context: Context, key: String, bytes: ByteArray): String? = runCatching {
        val dir = File(context.filesDir, "covers/audiobooks").apply { mkdirs() }
        val hash = MessageDigest.getInstance("MD5").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        val target = File(dir, "ab_${hash}.jpg")
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val maxDim = 900
        val scaled = if (bmp.width > maxDim || bmp.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
                .also { if (it !== bmp) bmp.recycle() }
        } else bmp
        FileOutputStream(target).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 88, out) }
        scaled.recycle()
        target.absolutePath
    }.getOrNull()
}
