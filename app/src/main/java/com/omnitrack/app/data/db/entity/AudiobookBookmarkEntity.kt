package com.omnitrack.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "audiobook_bookmarks",
    indices = [Index(value = ["audiobookUri"])]
)
data class AudiobookBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val audiobookUri: String,
    val mediaId: Long? = null,
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val positionMs: Long = 0L,
    val note: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)
