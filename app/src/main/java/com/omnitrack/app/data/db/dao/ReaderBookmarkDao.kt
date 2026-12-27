package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReaderBookmarkDao {
    @Query("SELECT * FROM reader_bookmarks WHERE epubUri = :epubUri ORDER BY chapterIndex ASC, blockIndex ASC, scrollOffsetPx ASC")
    fun observeForEpub(epubUri: String): Flow<List<ReaderBookmarkEntity>>

    @Query("SELECT * FROM reader_bookmarks WHERE epubUri = :epubUri ORDER BY chapterIndex ASC, blockIndex ASC, scrollOffsetPx ASC")
    suspend fun getForEpubOnce(epubUri: String): List<ReaderBookmarkEntity>

    @Query("SELECT * FROM reader_bookmarks")
    suspend fun getAllOnce(): List<ReaderBookmarkEntity>

    @Query("SELECT COUNT(*) FROM reader_bookmarks")
    suspend fun countAll(): Int

    @Query("SELECT * FROM reader_bookmarks WHERE id > :afterId ORDER BY id ASC LIMIT :limit")
    suspend fun getPageAfterId(afterId: Long, limit: Int): List<ReaderBookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: ReaderBookmarkEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReaderBookmarkEntity>)

    @Query("SELECT * FROM reader_bookmarks WHERE id = :id LIMIT 1")
    suspend fun getByIdOnce(id: Long): ReaderBookmarkEntity?

    @Query("DELETE FROM reader_bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM reader_bookmarks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM reader_bookmarks WHERE epubUri = :epubUri")
    suspend fun deleteForEpub(epubUri: String)

    @Query("DELETE FROM reader_bookmarks")
    suspend fun deleteAll()

    @Query("UPDATE reader_bookmarks SET epubUri = :targetUri WHERE epubUri = :pendingUri")
    suspend fun reassignEpubUri(pendingUri: String, targetUri: String): Int

    @Query("SELECT DISTINCT epubUri FROM reader_bookmarks WHERE epubUri LIKE 'pending://%'")
    suspend fun getDistinctPendingUris(): List<String>

    @Query("SELECT DISTINCT epubUri FROM reader_bookmarks")
    suspend fun getDistinctEpubUris(): List<String>

    @Query("UPDATE reader_bookmarks SET mediaId = :mediaId WHERE epubUri = :epubUri AND (mediaId IS NULL OR mediaId <= 0)")
    suspend fun assignMediaIdIfMissing(epubUri: String, mediaId: Long): Int
}
