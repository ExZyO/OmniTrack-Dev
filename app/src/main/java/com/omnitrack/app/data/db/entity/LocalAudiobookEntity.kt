package com.omnitrack.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "local_audiobooks",
    indices = [
        Index(value = ["mediaId"]),
        Index(value = ["epubUri"]),
        Index(value = ["folderId"])
    ]
)
data class LocalAudiobookEntity(
    @PrimaryKey val uri: String,
    val folderId: String = "",
    val mediaId: Long? = null,
    val epubUri: String? = null,
    val fileName: String,
    val displayTitle: String,
    val author: String? = null,
    val coverPath: String? = null,
    val isMultiFileFolder: Boolean = false,
    val trackUrisJson: String? = null,
    val chaptersJson: String? = null,
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val chapterIndex: Int = 0,
    val playbackSpeed: Float = 1.0f,
    val chapterSyncOffset: Int = 0,
    val syncMode: String? = null,
    val skipSilence: Boolean? = null,
    val voiceBoostDb: Int? = null,
    val nightLeveling: Boolean? = null,
    val usePerBookProfile: Boolean = true,
    val lastPlayedMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val sortOrder: Int = 0
)
