package com.omnitrack.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "local_epub_files",
    indices = [
        Index(value = ["mediaId"]),
        Index(value = ["folderId"])
    ]
)
data class LocalEpubFileEntity(
    @PrimaryKey val uri: String,
    val folderId: String,
    val mediaId: Long? = null,
    val fileName: String,
    val displayTitle: String,
    val seriesTitle: String,
    val author: String? = null,
    val volumeNumber: Int? = null,
    val volumeLabel: String? = null,
    val volumeSortKey: Float? = null,
    val coverPath: String? = null,
    val lastModifiedMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val moonProgressPercent: Float? = null,
    val moonChapterIndex: Int? = null,
    val moonLastReadMs: Long? = null,
    val manualSortOrder: Int? = null,
    val chapterCount: Int? = null
)
