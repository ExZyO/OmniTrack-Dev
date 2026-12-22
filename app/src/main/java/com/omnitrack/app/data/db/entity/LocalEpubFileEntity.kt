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
    val chapterCount: Int? = null,
    val subfolderGroup: String? = null,
    val isPinned: Boolean = false,
    val wordCount: Int? = null,
    val readablePath: String? = null,
    val readerChapterIndex: Int = 0,
    val readerBlockIndex: Int = 0,
    val readerScrollOffsetPx: Int = 0,
    val readerProgressPercent: Float = 0f,
    val readerLastOpenedMs: Long = 0L,
    val progressMode: String = "AUTO",
    val chapterOffset: Int = 0,
    val manualProgressLocked: Boolean = false,
    /** Serialized Readium Locator JSON for the last Readium reading position; null if none saved. */
    val readerLocatorJson: String? = null,
    /**
     * Per-book reader engine override, keyed by [uri]: null = inherit the global
     * `useReadiumBetaEngine` setting, 1 = Readium, 0 = Native.
     */
    val readerEngineOverride: Int? = null
)
