package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReaderSessionDao {

    @Query("SELECT * FROM reader_sessions WHERE epubUri = :epubUri ORDER BY dateEpochDay DESC, updatedAtMs DESC")
    fun observeForEpub(epubUri: String): Flow<List<ReaderSessionEntity>>

    @Query("SELECT * FROM reader_sessions WHERE epubUri = :epubUri ORDER BY dateEpochDay DESC, updatedAtMs DESC")
    suspend fun getForEpubOnce(epubUri: String): List<ReaderSessionEntity>

    @Query("SELECT * FROM reader_sessions")
    suspend fun getAllOnce(): List<ReaderSessionEntity>

    @Query("SELECT COUNT(*) FROM reader_sessions")
    suspend fun countAll(): Int

    @Query("SELECT * FROM reader_sessions WHERE id > :afterId ORDER BY id ASC LIMIT :limit")
    suspend fun getPageAfterId(afterId: Long, limit: Int): List<ReaderSessionEntity>

    @Query("SELECT * FROM reader_sessions WHERE epubUri = :epubUri AND dateEpochDay = :dateEpochDay LIMIT 1")
    suspend fun getForEpubAndDay(epubUri: String, dateEpochDay: Long): ReaderSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: ReaderSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReaderSessionEntity>)

    @Query("DELETE FROM reader_sessions WHERE epubUri = :epubUri")
    suspend fun deleteAllForEpub(epubUri: String)

    @Query("DELETE FROM reader_sessions WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM reader_sessions")
    suspend fun deleteAll()

    @Query("UPDATE reader_sessions SET epubUri = :targetUri WHERE epubUri = :pendingUri")
    suspend fun reassignEpubUri(pendingUri: String, targetUri: String): Int

    @Query("SELECT DISTINCT epubUri FROM reader_sessions WHERE epubUri LIKE 'pending://%'")
    suspend fun getDistinctPendingUris(): List<String>

    @Query("SELECT DISTINCT epubUri FROM reader_sessions")
    suspend fun getDistinctEpubUris(): List<String>

    @Query("SELECT COALESCE(SUM(wordsRead), 0) FROM reader_sessions")
    fun observeTotalWordsReadAllBooks(): Flow<Long>
}
