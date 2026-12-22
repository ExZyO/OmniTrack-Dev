package com.omnitrack.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "reader_bookmarks",
    indices = [
        Index(value = ["epubUri"]),
        Index(value = ["mediaId"])
    ]
)
data class ReaderBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val epubUri: String,
    val mediaId: Long? = null,
    val chapterIndex: Int,
    val blockIndex: Int,
    val scrollOffsetPx: Int = 0,
    val progressPercent: Float = 0f,
    val chapterTitle: String = "",
    val snippet: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    /** Serialized Readium Locator JSON; null for native-engine bookmarks. */
    val locatorJson: String? = null
)
