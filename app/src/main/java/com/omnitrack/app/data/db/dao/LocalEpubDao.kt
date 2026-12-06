package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalEpubDao {
    @Query("SELECT * FROM local_epub_files WHERE mediaId = :mediaId ORDER BY COALESCE(volumeSortKey, 999999.0) ASC, COALESCE(volumeNumber, 99999) ASC, displayTitle ASC")
    fun observeForMedia(mediaId: Long): Flow<List<LocalEpubFileEntity>>

    @Query("SELECT * FROM local_epub_files WHERE mediaId = :mediaId ORDER BY COALESCE(volumeSortKey, 999999.0) ASC, COALESCE(volumeNumber, 99999) ASC, displayTitle ASC")
    suspend fun getForMediaOnce(mediaId: Long): List<LocalEpubFileEntity>

    @Query("SELECT * FROM local_epub_files WHERE folderId = :folderId ORDER BY seriesTitle ASC, COALESCE(volumeSortKey, 999999.0) ASC, COALESCE(volumeNumber, 99999) ASC")
    suspend fun getForFolderOnce(folderId: String): List<LocalEpubFileEntity>

    @Query("SELECT * FROM local_epub_files")
    suspend fun getAllOnce(): List<LocalEpubFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LocalEpubFileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: LocalEpubFileEntity)

    @Query("UPDATE local_epub_files SET volumeLabel = :label, volumeSortKey = :sortKey WHERE uri = :uri")
    suspend fun updateVolumeLabel(uri: String, label: String?, sortKey: Float?)

    @Query("DELETE FROM local_epub_files WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM local_epub_files WHERE folderId = :folderId")
    suspend fun deleteByFolder(folderId: String)

    @Query("DELETE FROM local_epub_files WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("UPDATE local_epub_files SET mediaId = :newMediaId WHERE mediaId = :oldMediaId")
    suspend fun reassignMediaId(oldMediaId: Long, newMediaId: Long)
}
