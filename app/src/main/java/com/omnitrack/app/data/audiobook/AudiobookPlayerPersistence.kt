package com.omnitrack.app.data.audiobook

import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

internal object AudiobookPlayerPersistence {

    private val json = Json { ignoreUnknownKeys = true }

    fun decodeChapters(entity: LocalAudiobookEntity): List<AudiobookChapter> {
        val raw = entity.chaptersJson?.takeIf { it.isNotBlank() }
        val parsed = if (raw != null) {
            runCatching { json.decodeFromString(ListSerializer(AudiobookChapter.serializer()), raw) }.getOrDefault(emptyList())
        } else emptyList()
        return parsed.ifEmpty {
            listOf(AudiobookChapter(0, entity.displayTitle, 0L, entity.durationMs, 0))
        }
    }

    fun decodeTrackUris(entity: LocalAudiobookEntity): List<String> {
        val raw = entity.trackUrisJson?.takeIf { it.isNotBlank() }
        val parsed = if (raw != null) {
            runCatching { json.decodeFromString(ListSerializer(String.serializer()), raw) }.getOrDefault(emptyList())
        } else emptyList()
        return parsed.ifEmpty { listOf(entity.uri) }
    }

    fun computeTrackOffsets(chapters: List<AudiobookChapter>, trackCount: Int): List<Long> {
        if (trackCount <= 1) return listOf(0L)
        return List(trackCount) { idx ->
            chapters.firstOrNull { it.trackIndex == idx }?.startMs ?: 0L
        }
    }

    fun findChapterIndexForPosition(chapters: List<AudiobookChapter>, posMs: Long): Int {
        if (chapters.isEmpty()) return 0
        val idx = chapters.indexOfLast { it.startMs <= posMs + 250L }
        return idx.coerceIn(0, chapters.lastIndex)
    }

    suspend fun saveAudioProfile(
        state: AudiobookPlayerUiState,
        repository: MediaRepository,
        prefManager: PreferenceManager
    ) {
        val uri = state.audiobookUri ?: return
        repository.updateAudiobookProfile(
            uri = uri,
            speed = state.playbackSpeed,
            skipSilence = state.skipSilence,
            voiceBoostDb = state.voiceBoostDb,
            nightLeveling = state.nightLeveling,
            usePerBookProfile = state.usePerBookProfile
        )
        if (!state.usePerBookProfile) {
            prefManager.updateAudiobookSettings {
                it.copy(
                    defaultSpeed = state.playbackSpeed,
                    skipSilenceDefault = state.skipSilence,
                    voiceBoostDbDefault = state.voiceBoostDb,
                    nightLevelingDefault = state.nightLeveling
                )
            }
        }
    }

    suspend fun savePositionAndSyncLibrary(
        state: AudiobookPlayerUiState,
        now: Long,
        forceLibraryUpdate: Boolean,
        repository: MediaRepository
    ) {
        val uri = state.audiobookUri ?: return
        runCatching { repository.updateAudiobookPosition(uri, state.positionMs, state.currentChapterIndex, now) }
        val mediaId = state.mediaId
        val totalCh = state.chapters.size
        val trackingMode = PreferenceManager.cachedAudiobookSettings.libraryProgressMode
        if (forceLibraryUpdate && mediaId != null && mediaId > 0L && totalCh > 0 &&
            (trackingMode == AudiobookLibraryTrackingMode.FOLLOW_AUDIO || trackingMode == AudiobookLibraryTrackingMode.FURTHEST)
        ) {
            runCatching {
                val item = repository.getMediaByIdOnce(mediaId) ?: return@runCatching
                // Apply chapterSyncOffset sign convention (readerIdx = audioIdx - offset) so
                // multi-volume omnibus audiobooks report the true omnibus chapter number.
                val audioChapterNum = (state.currentChapterIndex - state.chapterSyncOffset + 1).coerceAtLeast(1).toDouble()
                val shouldUpdate = when (trackingMode) {
                    AudiobookLibraryTrackingMode.FOLLOW_AUDIO -> true
                    AudiobookLibraryTrackingMode.FURTHEST -> audioChapterNum > item.currentProgress
                    else -> false
                }
                if (shouldUpdate) {
                    repository.updateMedia(item.copy(currentProgress = audioChapterNum, lastUpdated = now))
                }
            }
        }
    }
}
