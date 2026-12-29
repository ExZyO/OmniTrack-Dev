package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalAudiobookDao {

    @Query("SELECT * FROM local_audiobooks ORDER BY lastPlayedMs DESC, displayTitle ASC")
    fun observeAll(): Flow<List<LocalAudiobookEntity>>

    @Query("SELECT * FROM local_audiobooks ORDER BY lastPlayedMs DESC, displayTitle ASC")
    suspend fun getAllOnce(): List<LocalAudiobookEntity>

    @Query("SELECT * FROM local_audiobooks WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): LocalAudiobookEntity?

    @Query("SELECT * FROM local_audiobooks WHERE mediaId = :mediaId ORDER BY sortOrder ASC, chapterSyncOffset DESC, lastPlayedMs DESC, displayTitle ASC")
    fun observeAllForMedia(mediaId: Long): Flow<List<LocalAudiobookEntity>>

    @Query("SELECT * FROM local_audiobooks WHERE mediaId = :mediaId ORDER BY lastPlayedMs DESC LIMIT 1")
    fun observeForMedia(mediaId: Long): Flow<LocalAudiobookEntity?>

    @Query("SELECT * FROM local_audiobooks WHERE mediaId = :mediaId ORDER BY sortOrder ASC, chapterSyncOffset DESC, lastPlayedMs DESC, displayTitle ASC")
    suspend fun getForMediaOnce(mediaId: Long): List<LocalAudiobookEntity>

    @Query("SELECT * FROM local_audiobooks WHERE epubUri = :epubUri ORDER BY sortOrder ASC, chapterSyncOffset DESC, lastPlayedMs DESC, displayTitle ASC")
    fun observeAllForEpub(epubUri: String): Flow<List<LocalAudiobookEntity>>

    @Query("SELECT * FROM local_audiobooks WHERE epubUri = :epubUri ORDER BY lastPlayedMs DESC LIMIT 1")
    fun observeForEpub(epubUri: String): Flow<LocalAudiobookEntity?>

    @Query("SELECT * FROM local_audiobooks WHERE epubUri = :epubUri ORDER BY sortOrder ASC, chapterSyncOffset DESC, lastPlayedMs DESC, displayTitle ASC")
    suspend fun getAllForEpubOnce(epubUri: String): List<LocalAudiobookEntity>

    @Query("SELECT * FROM local_audiobooks WHERE epubUri = :epubUri ORDER BY lastPlayedMs DESC LIMIT 1")
    suspend fun getForEpubOnce(epubUri: String): LocalAudiobookEntity?

    @Query("SELECT DISTINCT mediaId FROM local_audiobooks WHERE mediaId IS NOT NULL")
    fun observeLinkedMediaIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocalAudiobookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LocalAudiobookEntity>)

    @Query("UPDATE local_audiobooks SET positionMs = :positionMs, chapterIndex = :chapterIndex, lastPlayedMs = :lastPlayedMs WHERE uri = :uri")
    suspend fun updatePosition(uri: String, positionMs: Long, chapterIndex: Int, lastPlayedMs: Long)

    @Query(
        "UPDATE local_audiobooks SET playbackSpeed = :speed, skipSilence = :skipSilence, " +
            "voiceBoostDb = :voiceBoostDb, nightLeveling = :nightLeveling, usePerBookProfile = :usePerBookProfile WHERE uri = :uri"
    )
    suspend fun updateAudioProfile(
        uri: String,
        speed: Float,
        skipSilence: Boolean?,
        voiceBoostDb: Int?,
        nightLeveling: Boolean?,
        usePerBookProfile: Boolean
    )

    @Query("UPDATE local_audiobooks SET chapterSyncOffset = :offset, syncMode = :syncMode WHERE uri = :uri")
    suspend fun updateSyncSettings(uri: String, offset: Int, syncMode: String?)

    @Query("UPDATE local_audiobooks SET chapterSyncOffset = :offset WHERE uri = :uri")
    suspend fun updateChapterSyncOffset(uri: String, offset: Int)

    @Query("UPDATE local_audiobooks SET sortOrder = :sortOrder WHERE uri = :uri")
    suspend fun updateSortOrder(uri: String, sortOrder: Int)

    @Query("UPDATE local_audiobooks SET mediaId = :mediaId, epubUri = :epubUri WHERE uri = :uri")
    suspend fun updateLinks(uri: String, mediaId: Long?, epubUri: String?)

    @Query("UPDATE local_audiobooks SET durationMs = :durationMs WHERE uri = :uri")
    suspend fun updateDuration(uri: String, durationMs: Long)

    @Query("UPDATE local_audiobooks SET mediaId = NULL WHERE mediaId = :mediaId AND uri != :keepUri")
    suspend fun unlinkMediaIdExcept(mediaId: Long, keepUri: String)

    @Query("UPDATE local_audiobooks SET epubUri = NULL WHERE epubUri = :epubUri AND uri != :keepUri")
    suspend fun unlinkEpubUriExcept(epubUri: String, keepUri: String)

    @Query("DELETE FROM local_audiobooks WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM local_audiobooks WHERE mediaId = :mediaId")
    suspend fun deleteByMediaId(mediaId: Long)

    @Query("DELETE FROM local_audiobooks WHERE folderId = :folderId")
    suspend fun deleteByFolder(folderId: String)

    @Query("DELETE FROM local_audiobooks")
    suspend fun deleteAll()

    @Query("UPDATE local_audiobooks SET mediaId = NULL, epubUri = NULL")
    suspend fun unlinkAll()
}
