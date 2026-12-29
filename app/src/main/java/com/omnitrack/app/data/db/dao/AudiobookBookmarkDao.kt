package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AudiobookBookmarkDao {

    @Query("SELECT * FROM audiobook_bookmarks WHERE audiobookUri = :audiobookUri ORDER BY positionMs ASC, createdAtMs ASC")
    fun observeForAudiobook(audiobookUri: String): Flow<List<AudiobookBookmarkEntity>>

    @Query("SELECT * FROM audiobook_bookmarks WHERE audiobookUri = :audiobookUri ORDER BY positionMs ASC, createdAtMs ASC")
    suspend fun getForAudiobookOnce(audiobookUri: String): List<AudiobookBookmarkEntity>

    @Query("SELECT * FROM audiobook_bookmarks ORDER BY id ASC")
    suspend fun getAllOnce(): List<AudiobookBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: AudiobookBookmarkEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(bookmarks: List<AudiobookBookmarkEntity>)

    @Query("DELETE FROM audiobook_bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM audiobook_bookmarks")
    suspend fun deleteAll()

    @Query("DELETE FROM audiobook_bookmarks WHERE audiobookUri = :audiobookUri")
    suspend fun deleteForAudiobook(audiobookUri: String)

    @Query("UPDATE audiobook_bookmarks SET audiobookUri = :newUri WHERE audiobookUri = :oldUri")
    suspend fun reassignAudiobookUri(oldUri: String, newUri: String): Int
}
