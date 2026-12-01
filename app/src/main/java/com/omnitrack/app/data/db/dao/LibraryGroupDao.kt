package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.omnitrack.app.data.db.entity.LibraryGroupEntity
import com.omnitrack.app.data.db.entity.LibraryGroupItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryGroupDao {

    @Query("SELECT * FROM library_groups ORDER BY updatedAtMs DESC, name COLLATE NOCASE ASC")
    fun getAllGroups(): Flow<List<LibraryGroupEntity>>

    @Query("SELECT * FROM library_groups ORDER BY updatedAtMs DESC, name COLLATE NOCASE ASC")
    suspend fun getAllGroupsOnce(): List<LibraryGroupEntity>

    @Query("SELECT * FROM library_groups WHERE id = :groupId LIMIT 1")
    fun observeGroupById(groupId: Long): Flow<LibraryGroupEntity?>

    @Query("SELECT * FROM library_groups WHERE id = :groupId LIMIT 1")
    suspend fun getGroupByIdOnce(groupId: Long): LibraryGroupEntity?

    @Query("SELECT * FROM library_group_items ORDER BY groupId ASC, sortOrder ASC, addedAtMs ASC")
    fun getAllMemberships(): Flow<List<LibraryGroupItemEntity>>

    @Query("SELECT * FROM library_group_items WHERE groupId = :groupId ORDER BY sortOrder ASC, addedAtMs ASC")
    fun observeMembershipsForGroup(groupId: Long): Flow<List<LibraryGroupItemEntity>>

    @Query("SELECT * FROM library_group_items WHERE mediaId = :mediaId LIMIT 1")
    fun observeMembershipForMedia(mediaId: Long): Flow<LibraryGroupItemEntity?>

    @Query("SELECT * FROM library_group_items WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getMembershipForMediaOnce(mediaId: Long): LibraryGroupItemEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM library_group_items WHERE groupId = :groupId")
    suspend fun getMaxSortOrderForGroup(groupId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: LibraryGroupEntity): Long

    @Query("UPDATE library_groups SET name = :name, updatedAtMs = :updatedAtMs WHERE id = :groupId")
    suspend fun renameGroup(groupId: Long, name: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE library_groups SET updatedAtMs = :updatedAtMs WHERE id = :groupId")
    suspend fun touchGroup(groupId: Long, updatedAtMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM library_groups WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMembership(membership: LibraryGroupItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemberships(memberships: List<LibraryGroupItemEntity>)

    @Query("DELETE FROM library_group_items WHERE mediaId = :mediaId")
    suspend fun removeMediaFromGroup(mediaId: Long)

    @Query("DELETE FROM library_group_items WHERE mediaId IN (:mediaIds)")
    suspend fun removeMediaIdsFromGroups(mediaIds: List<Long>)

    @Query("UPDATE library_group_items SET sortOrder = :sortOrder WHERE groupId = :groupId AND mediaId = :mediaId")
    suspend fun updateMemberSortOrder(groupId: Long, mediaId: Long, sortOrder: Int)

    @Transaction
    suspend fun reorderGroupMembers(groupId: Long, orderedMediaIds: List<Long>) {
        orderedMediaIds.forEachIndexed { idx, mediaId ->
            updateMemberSortOrder(groupId, mediaId, idx)
        }
        touchGroup(groupId)
    }

    @Transaction
    suspend fun assignMediaIdsToGroup(groupId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        val baseOrder = getMaxSortOrderForGroup(groupId) + 1
        val now = System.currentTimeMillis()
        val entities = mediaIds.distinct().mapIndexed { offset, mediaId ->
            LibraryGroupItemEntity(
                mediaId = mediaId,
                groupId = groupId,
                sortOrder = baseOrder + offset,
                addedAtMs = now
            )
        }
        upsertMemberships(entities)
        touchGroup(groupId, now)
    }
}
