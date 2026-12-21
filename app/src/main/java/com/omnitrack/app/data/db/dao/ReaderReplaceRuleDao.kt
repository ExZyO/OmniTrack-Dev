package com.omnitrack.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReaderReplaceRuleDao {

    @Query(
        """
        SELECT * FROM reader_replace_rules
        WHERE isTtsFilter = :isTtsFilter
          AND (scopeKey = 'GLOBAL' OR scopeKey = :bookKey)
        ORDER BY CASE WHEN scopeKey = 'GLOBAL' THEN 1 ELSE 0 END, sortOrder ASC, id ASC
        """
    )
    fun observeBookAndGlobalRules(bookKey: String, isTtsFilter: Boolean = false): Flow<List<ReaderReplaceRuleEntity>>

    @Query(
        """
        SELECT * FROM reader_replace_rules
        WHERE scopeKey = :scopeKey AND isTtsFilter = :isTtsFilter
        ORDER BY sortOrder ASC, id ASC
        """
    )
    fun observeForScope(scopeKey: String, isTtsFilter: Boolean = false): Flow<List<ReaderReplaceRuleEntity>>

    @Query(
        """
        SELECT * FROM reader_replace_rules
        WHERE scopeKey = :scopeKey AND isTtsFilter = :isTtsFilter
        ORDER BY sortOrder ASC, id ASC
        """
    )
    suspend fun getForScopeOnce(scopeKey: String, isTtsFilter: Boolean = false): List<ReaderReplaceRuleEntity>

    @Query("SELECT * FROM reader_replace_rules")
    suspend fun getAllOnce(): List<ReaderReplaceRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<ReaderReplaceRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: ReaderReplaceRuleEntity): Long

    @Query("DELETE FROM reader_replace_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM reader_replace_rules WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM reader_replace_rules WHERE scopeKey = :scopeKey AND isTtsFilter = :isTtsFilter")
    suspend fun deleteScope(scopeKey: String, isTtsFilter: Boolean = false)

    @Query("DELETE FROM reader_replace_rules")
    suspend fun deleteAll()

    @Query("UPDATE reader_replace_rules SET scopeKey = :targetScopeKey WHERE scopeKey = :pendingScopeKey")
    suspend fun reassignScopeKey(pendingScopeKey: String, targetScopeKey: String): Int

    @Query("SELECT DISTINCT scopeKey FROM reader_replace_rules WHERE scopeKey LIKE 'pending://%'")
    suspend fun getDistinctPendingScopeKeys(): List<String>

    @Transaction
    suspend fun replaceScopeRules(
        scopeKey: String,
        isTtsFilter: Boolean,
        rules: List<ReaderReplaceRuleEntity>
    ) {
        deleteScope(scopeKey, isTtsFilter)
        if (rules.isNotEmpty()) {
            upsertAll(rules.mapIndexed { idx, r ->
                r.copy(id = 0L, scopeKey = scopeKey, isTtsFilter = isTtsFilter, sortOrder = idx)
            })
        }
    }
}
