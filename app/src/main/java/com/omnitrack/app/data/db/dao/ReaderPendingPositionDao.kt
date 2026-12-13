package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omnitrack.app.data.db.entity.ReaderPendingPositionEntity

@Dao
interface ReaderPendingPositionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReaderPendingPositionEntity>)

    @Query("SELECT * FROM reader_pending_positions")
    suspend fun getAllOnce(): List<ReaderPendingPositionEntity>

    @Query("SELECT * FROM reader_pending_positions WHERE normalizedFileName = :normalizedFileName LIMIT 1")
    suspend fun getByFileName(normalizedFileName: String): ReaderPendingPositionEntity?

    @Query("DELETE FROM reader_pending_positions WHERE normalizedFileName = :normalizedFileName")
    suspend fun deleteByFileName(normalizedFileName: String)

    @Query("DELETE FROM reader_pending_positions")
    suspend fun deleteAll()
}
