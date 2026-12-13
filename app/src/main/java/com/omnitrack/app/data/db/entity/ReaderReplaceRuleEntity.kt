package com.omnitrack.app.data.db.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Immutable
@Entity(
    tableName = "reader_replace_rules",
    indices = [
        Index(value = ["scopeKey"]),
        Index(value = ["isTtsFilter"])
    ]
)
data class ReaderReplaceRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val scopeKey: String = "GLOBAL",
    val originalText: String,
    val replacementText: String = "",
    val isRegex: Boolean = false,
    val caseSensitive: Boolean = false,
    val isTtsFilter: Boolean = false,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0
)
