package com.omnitrack.app.data.audiobook

import kotlinx.serialization.Serializable

@Serializable
data class AudiobookChapter(
    val index: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val trackIndex: Int = 0
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

@Serializable
data class AudiobookFolderConfig(
    val id: String,
    val treeUri: String,
    val displayName: String,
    val lastScannedMs: Long = 0L,
    val bookCount: Int = 0
)

@Serializable
enum class AudiobookPlayerStyle(val label: String, val subtitle: String) {
    COMPACT_DOCK("Compact Dock", "2-row dock stays visible at bottom while reading (tap ^ to expand)"),
    FULL_SHEET("Full Cover Sheet", "Opens fullscreen cover player; hides bottom dock completely when minimized to read"),
    MINIMAL_STRIP("Minimal Strip", "Ultra-thin single-row bar stays visible at bottom while reading")
}

@Serializable
enum class AudiobookSyncMode(val label: String, val description: String) {
    MANUAL("Manual", "Navigate chapters independently in reader and audio"),
    FOLLOW_READER("Follow Reader", "Switching chapters in the reader jumps the audiobook"),
    FOLLOW_AUDIO("Follow Audio", "Audio chapter changes turn the reader chapter automatically"),
    TWO_WAY("Two-Way Sync", "Keep reader and audiobook chapters synced in both directions")
}

@Serializable
enum class AudiobookLibraryTrackingMode(val label: String) {
    FURTHEST("Furthest Ahead"),
    FOLLOW_AUDIO("Follow Audio"),
    FOLLOW_READER("Follow Reader"),
    SEPARATE("Keep Separate")
}

@Serializable
enum class AudiobookBackgroundMode(val label: String) {
    KEEP_PLAYING("Keep Playing"),
    PAUSE_ON_EXIT_READER("Pause When Leaving Reader")
}

@Serializable
enum class AudiobookEarbudAction(val label: String) {
    SKIP_FORWARD("Skip Forward"),
    SKIP_BACK("Skip Back"),
    NEXT_CHAPTER("Next Chapter"),
    PREV_CHAPTER("Previous Chapter")
}

@Serializable
data class AudiobookSettings(
    val playerStyle: AudiobookPlayerStyle = AudiobookPlayerStyle.COMPACT_DOCK,
    val useCinematicBackdrop: Boolean = true,
    val defaultSpeed: Float = 1.0f,
    val skipBackSec: Int = 15,
    val skipForwardSec: Int = 15,
    val holdSkipForChapter: Boolean = true,
    val smartRewindEnabled: Boolean = true,
    val smartRewindMaxSec: Int = 8,
    val skipSilenceDefault: Boolean = false,
    val voiceBoostDbDefault: Int = 0,
    val nightLevelingDefault: Boolean = false,
    val sleepTimerFadeOut: Boolean = true,
    val sleepShakeToExtend: Boolean = true,
    val autoNightSleepEnabled: Boolean = false,
    val autoNightStartHour: Int = 22,
    val autoNightEndHour: Int = 6,
    val autoNightMinutes: Int = 30,
    val defaultSyncMode: AudiobookSyncMode = AudiobookSyncMode.TWO_WAY,
    val libraryProgressMode: AudiobookLibraryTrackingMode = AudiobookLibraryTrackingMode.FURTHEST,
    val backgroundBehavior: AudiobookBackgroundMode = AudiobookBackgroundMode.KEEP_PLAYING,
    val showCoverAudioBadge: Boolean = true,
    val earbudDoubleTapAction: AudiobookEarbudAction = AudiobookEarbudAction.SKIP_FORWARD,
    val earbudTripleTapAction: AudiobookEarbudAction = AudiobookEarbudAction.SKIP_BACK,
    val autoScanSiblingEpubFolders: Boolean = true,
    val folders: List<AudiobookFolderConfig> = emptyList(),
    val dismissedAutoLinkUris: Set<String> = emptySet()
)

data class AudiobookJumpPoint(
    val positionMs: Long,
    val chapterIndex: Int,
    val chapterTitle: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class AudiobookSleepUiState(
    val isActive: Boolean = false,
    val endOfChapter: Boolean = false,
    val remainingMs: Long = 0L,
    val isFadingOut: Boolean = false
)

data class AudiobookPlayerUiState(
    val audiobookUri: String? = null,
    val mediaId: Long? = null,
    val epubUri: String? = null,
    val title: String = "",
    val author: String? = null,
    val coverPath: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val chapters: List<AudiobookChapter> = emptyList(),
    val currentChapterIndex: Int = 0,
    val playbackSpeed: Float = 1.0f,
    val skipSilence: Boolean = false,
    val voiceBoostDb: Int = 0,
    val nightLeveling: Boolean = false,
    val usePerBookProfile: Boolean = true,
    val chapterSyncOffset: Int = 0,
    val syncMode: AudiobookSyncMode = AudiobookSyncMode.TWO_WAY,
    val undoJumpPoint: AudiobookJumpPoint? = null,
    val sleepState: AudiobookSleepUiState = AudiobookSleepUiState(),
    val errorMessage: String? = null
) {
    val hasActiveBook: Boolean get() = !audiobookUri.isNullOrBlank()

    val currentChapter: AudiobookChapter? get() = chapters.getOrNull(currentChapterIndex)

    val chapterPositionMs: Long
        get() = currentChapter?.let { (positionMs - it.startMs).coerceIn(0L, it.durationMs) } ?: positionMs

    val chapterDurationMs: Long
        get() = currentChapter?.durationMs?.takeIf { it > 0L } ?: durationMs

    val chapterProgressFraction: Float
        get() = if (chapterDurationMs > 0L) (chapterPositionMs.toFloat() / chapterDurationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val totalProgressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val speedAdjustedBookRemainingMs: Long
        get() = AudiobookTimeMath.speedAdjustedRemainingMs(durationMs - positionMs, playbackSpeed)

    val speedAdjustedChapterRemainingMs: Long
        get() = AudiobookTimeMath.speedAdjustedRemainingMs(chapterDurationMs - chapterPositionMs, playbackSpeed)
}

data class AudiobookReaderJumpTarget(
    val chapterIndex: Int,
    val chapterFraction: Float,
    val audioChapterTitle: String? = null
)

object AudiobookTimeMath {
    fun speedAdjustedRemainingMs(rawRemainingMs: Long, speed: Float): Long {
        val safeRem = rawRemainingMs.coerceAtLeast(0L)
        val safeSpeed = speed.coerceIn(0.5f, 3.5f)
        return (safeRem / safeSpeed).toLong()
    }

    /**
     * Voice-style smart rewind: returns 0ms for quick pauses (< 8s), scaling smoothly from 2s up
     * to [maxRewindSec]s for longer pauses so you regain context effortlessly.
     */
    fun computeSmartRewindMs(pausedDurationMs: Long, maxRewindSec: Int): Long {
        if (maxRewindSec <= 0 || pausedDurationMs < 8_000L) return 0L
        val seconds = when {
            pausedDurationMs < 30_000L -> 2
            pausedDurationMs < 120_000L -> 4
            pausedDurationMs < 600_000L -> 6
            else -> maxRewindSec
        }.coerceAtMost(maxRewindSec)
        return seconds * 1_000L
    }

    /** Maps a reader chapter index to its corresponding audiobook chapter index using [offset]. */
    fun readerToAudioChapter(readerChapterIndex: Int, offset: Int, audioChapterCount: Int): Int {
        if (audioChapterCount <= 0) return 0
        return (readerChapterIndex + offset).coerceIn(0, audioChapterCount - 1)
    }

    /** Maps an audiobook chapter index back to its reader chapter index using [offset]. */
    fun audioToReaderChapter(audioChapterIndex: Int, offset: Int, readerChapterCount: Int): Int {
        if (readerChapterCount <= 0) return 0
        return (audioChapterIndex - offset).coerceIn(0, readerChapterCount - 1)
    }

    /**
     * Resolves whether an ebook opening at [savedReaderChapterIndex] should sync forward/back
     * to the currently active audiobook's live chapter & proportional intra-chapter position.
     *
     * Safeguards:
     * - Strict book identity match (`epubUri` or `mediaId`) so unrelated books are untouched.
     * - Respects `MANUAL` and `FOLLOW_READER` sync modes (never overrides when user disabled audio-to-reader sync).
     * - Supports multi-chapter M4Bs, omnibus negative chapter offsets, AND unchaptered single-file audiobooks
     *   (never clobbers to Chapter 0 when an unchaptered file is at 0:00).
     * - Same-chapter 10% jitter guard preserves the user's exact pixel-accurate saved spot when already aligned.
     */
    fun computeSyncedReaderTarget(
        state: AudiobookPlayerUiState,
        epubUri: String,
        mediaId: Long,
        readerChapterCount: Int,
        savedReaderChapterIndex: Int,
        savedReaderChapterFraction: Float? = null,
        epubChapters: List<com.omnitrack.app.data.reader.EpubChapterMeta> = emptyList()
    ): AudiobookReaderJumpTarget? {
        if (!state.hasActiveBook || readerChapterCount <= 0) return null
        val rawStateUri = state.epubUri?.trim().orEmpty()
        val rawBookUri = epubUri.trim()
        val normStateUri = rawStateUri.takeIf { it.isNotBlank() }?.let {
            runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        }.orEmpty()
        val normBookUri = rawBookUri.takeIf { it.isNotBlank() }?.let {
            runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it)
        }.orEmpty()
        val matchesBook = (rawStateUri.isNotBlank() && rawBookUri.isNotBlank() &&
            (rawStateUri == rawBookUri || (normStateUri.isNotBlank() && normStateUri == normBookUri))) ||
            (mediaId > 0L && state.mediaId == mediaId)
        if (!matchesBook) return null
        if (state.syncMode != AudiobookSyncMode.FOLLOW_AUDIO &&
            state.syncMode != AudiobookSyncMode.TWO_WAY
        ) return null

        val targetCh: Int
        val targetFrac: Float
        if (state.chapters.size > 1) {
            targetCh = if (epubChapters.isNotEmpty()) {
                AudiobookChapterSyncMapper.resolveReaderChapterForAudio(
                    audioChapterIndex = state.currentChapterIndex,
                    epubChapters = epubChapters,
                    audioChapters = state.chapters,
                    chapterSyncOffset = state.chapterSyncOffset
                )
            } else {
                audioToReaderChapter(state.currentChapterIndex, state.chapterSyncOffset, readerChapterCount)
            }
            targetFrac = state.chapterProgressFraction.coerceIn(0f, 0.98f)
        } else {
            if (state.durationMs <= 0L || state.positionMs <= 0L) return null
            if (state.chapterSyncOffset != 0) {
                targetCh = audioToReaderChapter(0, state.chapterSyncOffset, readerChapterCount)
                targetFrac = state.totalProgressFraction.coerceIn(0f, 0.98f)
            } else {
                val exact = state.totalProgressFraction.coerceIn(0f, 0.999f) * readerChapterCount
                targetCh = exact.toInt().coerceIn(0, readerChapterCount - 1)
                targetFrac = (exact - targetCh).coerceIn(0f, 0.98f)
            }
        }

        if (targetCh == savedReaderChapterIndex && savedReaderChapterFraction != null) {
            if (kotlin.math.abs(targetFrac - savedReaderChapterFraction.coerceIn(0f, 1f)) <= 0.10f) {
                return null
            }
        }
        return AudiobookReaderJumpTarget(
            chapterIndex = targetCh,
            chapterFraction = targetFrac,
            audioChapterTitle = state.currentChapter?.title
        )
    }

    fun formatTimestamp(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%d:%02d", m, s)
    }

    fun formatDurationShort(ms: Long): String {
        val totalMin = (ms.coerceAtLeast(0L) / 60_000L).toInt()
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            totalMin > 0 -> "${m}m"
            else -> "<1m"
        }
    }
}
