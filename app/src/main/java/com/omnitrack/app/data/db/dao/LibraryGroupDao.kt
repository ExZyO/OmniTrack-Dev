package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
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

    @Query("SELECT * FROM library_groups WHERE parentGroupId = :parentId ORDER BY name COLLATE NOCASE ASC")
    fun observeChildGroups(parentId: Long): Flow<List<LibraryGroupEntity>>

    @Query("SELECT * FROM library_groups WHERE parentGroupId = :parentId ORDER BY name COLLATE NOCASE ASC")
    suspend fun getChildGroupsOnce(parentId: Long): List<LibraryGroupEntity>

    @Query("SELECT * FROM library_group_items ORDER BY groupId ASC, sortOrder ASC, addedAtMs ASC")
    fun getAllMemberships(): Flow<List<LibraryGroupItemEntity>>

    @Query("SELECT * FROM library_group_items ORDER BY groupId ASC, sortOrder ASC, addedAtMs ASC")
    suspend fun getAllMembershipsOnce(): List<LibraryGroupItemEntity>

    @Query("SELECT * FROM library_group_items WHERE groupId = :groupId ORDER BY sortOrder ASC, addedAtMs ASC")
    fun observeMembershipsForGroup(groupId: Long): Flow<List<LibraryGroupItemEntity>>

    @Query("SELECT * FROM library_group_items WHERE mediaId = :mediaId LIMIT 1")
    fun observeMembershipForMedia(mediaId: Long): Flow<LibraryGroupItemEntity?>

    @Query("SELECT * FROM library_group_items WHERE mediaId = :mediaId LIMIT 1")
    suspend fun getMembershipForMediaOnce(mediaId: Long): LibraryGroupItemEntity?

    @Query("SELECT groupId FROM library_group_items WHERE mediaId = :mediaId")
    fun observeGroupIdsForMedia(mediaId: Long): Flow<List<Long>>

    @Query("SELECT groupId FROM library_group_items WHERE mediaId = :mediaId")
    suspend fun getGroupIdsForMediaOnce(mediaId: Long): List<Long>

    @Query("SELECT mediaId FROM library_group_items WHERE groupId = :groupId")
    suspend fun getMemberIdsForGroupOnce(groupId: Long): List<Long>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM library_group_items WHERE groupId = :groupId")
    suspend fun getMaxSortOrderForGroup(groupId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: LibraryGroupEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllGroups(groups: List<LibraryGroupEntity>)

    @Update
    suspend fun updateGroup(group: LibraryGroupEntity)

    @Query("UPDATE library_groups SET name = :name, updatedAtMs = :updatedAtMs WHERE id = :groupId")
    suspend fun renameGroup(groupId: Long, name: String, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE library_groups SET customCoverPath = :coverPath, updatedAtMs = :updatedAtMs WHERE id = :groupId")
    suspend fun updateGroupCover(groupId: Long, coverPath: String?, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE library_groups SET updatedAtMs = :updatedAtMs WHERE id = :groupId")
    suspend fun touchGroup(groupId: Long, updatedAtMs: Long = System.currentTimeMillis())

    @Query("DELETE FROM library_groups WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: Long)

    @Query("SELECT id FROM library_groups WHERE parentGroupId = :parentId")
    suspend fun getChildGroupIdsOnce(parentId: Long): List<Long>

    @Query("DELETE FROM library_groups WHERE parentGroupId = :parentId")
    suspend fun deleteChildGroups(parentId: Long)

    @Query("DELETE FROM library_groups")
    suspend fun deleteAllGroups()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMembershipsIgnore(memberships: List<LibraryGroupItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMembership(membership: LibraryGroupItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemberships(memberships: List<LibraryGroupItemEntity>)

    @Query("DELETE FROM library_group_items WHERE mediaId = :mediaId")
    suspend fun removeMediaFromGroup(mediaId: Long)

    @Query("DELETE FROM library_group_items WHERE groupId = :groupId AND mediaId = :mediaId")
    suspend fun removeMediaFromSpecificGroup(groupId: Long, mediaId: Long)

    @Query("DELETE FROM library_group_items WHERE mediaId IN (:mediaIds)")
    suspend fun removeMediaIdsFromGroups(mediaIds: List<Long>)

    @Query("DELETE FROM library_group_items WHERE groupId = :groupId AND mediaId IN (:mediaIds)")
    suspend fun removeMediaIdsFromSpecificGroup(groupId: Long, mediaIds: List<Long>)

    @Query("DELETE FROM library_group_items")
    suspend fun deleteAllMemberships()

    @Query("UPDATE library_group_items SET sortOrder = :sortOrder WHERE groupId = :groupId AND mediaId = :mediaId")
    suspend fun updateMemberSortOrder(groupId: Long, mediaId: Long, sortOrder: Int)

    @Transaction
    suspend fun reorderGroupMembers(groupId: Long, orderedMediaIds: List<Long>) {
        orderedMediaIds.forEachIndexed { idx, mediaId ->
            updateMemberSortOrder(groupId, mediaId, idx)
        }
    }

    @Transaction
    suspend fun assignMediaIdsToGroup(groupId: Long, mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        val existingIds = getMemberIdsForGroupOnce(groupId).toSet()
        val toInsert = mediaIds.distinct().filter { it !in existingIds }
        if (toInsert.isEmpty()) return
        val baseOrder = getMaxSortOrderForGroup(groupId) + 1
        val now = System.currentTimeMillis()
        val entities = toInsert.mapIndexed { offset, mediaId ->
            LibraryGroupItemEntity(
                mediaId = mediaId,
                groupId = groupId,
                sortOrder = baseOrder + offset,
                addedAtMs = now
            )
        }
        insertMembershipsIgnore(entities)
        touchGroup(groupId, now)
    }

    @Transaction
    suspend fun setGroupsForMedia(mediaId: Long, targetGroupIds: Set<Long>) {
        val currentIds = getGroupIdsForMediaOnce(mediaId).toSet()
        val toAdd = targetGroupIds - currentIds
        val toRemove = currentIds - targetGroupIds
        toRemove.forEach { gId ->
            removeMediaFromSpecificGroup(gId, mediaId)
            touchGroup(gId)
        }
        val now = System.currentTimeMillis()
        toAdd.forEach { gId ->
            val nextOrder = getMaxSortOrderForGroup(gId) + 1
            insertMembershipsIgnore(
                listOf(
                    LibraryGroupItemEntity(
                        mediaId = mediaId,
                        groupId = gId,
                        sortOrder = nextOrder,
                        addedAtMs = now
                    )
                )
            )
            touchGroup(gId, now)
        }
    }

    @Transaction
    suspend fun updateGroupsForMediaList(
        mediaIds: List<Long>,
        addGroupIds: Set<Long>,
        removeGroupIds: Set<Long>
    ) {
        val distinctIds = mediaIds.filter { it > 0L }.distinct()
        if (distinctIds.isEmpty()) return
        removeGroupIds.forEach { gId ->
            removeMediaIdsFromSpecificGroup(gId, distinctIds)
            touchGroup(gId)
        }
        addGroupIds.forEach { gId ->
            assignMediaIdsToGroup(gId, distinctIds)
        }
    }
}
