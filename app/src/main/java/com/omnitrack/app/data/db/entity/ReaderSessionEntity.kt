package com.omnitrack.app.data.db.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Immutable
@Entity(
    tableName = "reader_sessions",
    indices = [
        Index(value = ["epubUri"])
    ]
)
data class ReaderSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val epubUri: String,
    val dateEpochDay: Long,
    val durationSeconds: Int = 0,
    val wordsRead: Int = 0,
    val avgWpm: Int = 0,
    val progressPercent: Float = 0f,
    val updatedAtMs: Long = System.currentTimeMillis()
)
