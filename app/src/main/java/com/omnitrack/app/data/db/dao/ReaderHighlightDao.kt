package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReaderHighlightDao {

    @Query("SELECT * FROM reader_highlights WHERE epubUri = :epubUri ORDER BY chapterIndex ASC, blockIndex ASC, startOffset ASC")
    fun observeForEpub(epubUri: String): Flow<List<ReaderHighlightEntity>>

    @Query("SELECT * FROM reader_highlights WHERE epubUri = :epubUri ORDER BY chapterIndex ASC, blockIndex ASC, startOffset ASC")
    suspend fun getForEpubOnce(epubUri: String): List<ReaderHighlightEntity>

    @Query("SELECT * FROM reader_highlights")
    suspend fun getAllOnce(): List<ReaderHighlightEntity>

    @Query("SELECT COUNT(*) FROM reader_highlights")
    suspend fun countAll(): Int

    @Query("SELECT * FROM reader_highlights WHERE id > :afterId ORDER BY id ASC LIMIT :limit")
    suspend fun getPageAfterId(afterId: Long, limit: Int): List<ReaderHighlightEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(highlight: ReaderHighlightEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReaderHighlightEntity>)

    @Query("UPDATE reader_highlights SET noteText = :noteText, style = :style, colorArgb = :colorArgb WHERE id = :id")
    suspend fun updateStyleAndNote(id: Long, style: String, colorArgb: Int, noteText: String?)

    @Query("SELECT * FROM reader_highlights WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: Long): ReaderHighlightEntity?

    @Query("DELETE FROM reader_highlights WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM reader_highlights WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM reader_highlights WHERE epubUri = :epubUri")
    suspend fun deleteAllForEpub(epubUri: String)

    @Query("DELETE FROM reader_highlights")
    suspend fun deleteAll()

    @Query("UPDATE reader_highlights SET epubUri = :targetUri WHERE epubUri = :pendingUri")
    suspend fun reassignEpubUri(pendingUri: String, targetUri: String): Int

    @Query("SELECT DISTINCT epubUri FROM reader_highlights WHERE epubUri LIKE 'pending://%'")
    suspend fun getDistinctPendingUris(): List<String>

    @Query("SELECT DISTINCT epubUri FROM reader_highlights")
    suspend fun getDistinctEpubUris(): List<String>
}
