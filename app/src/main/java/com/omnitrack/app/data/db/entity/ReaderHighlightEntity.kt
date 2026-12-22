package com.omnitrack.app.data.db.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Immutable
@Entity(
    tableName = "reader_highlights",
    indices = [
        Index(value = ["epubUri"])
    ]
)
data class ReaderHighlightEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val epubUri: String,
    val chapterIndex: Int,
    val blockIndex: Int,
    val startOffset: Int = 0,
    val endOffset: Int = 0,
    val selectedText: String,
    val style: String = "HIGHLIGHT", // HIGHLIGHT | UNDERLINE | STRIKE | WAVY
    val colorArgb: Int = 0xFFA65C9C.toInt(),
    val noteText: String? = null,
    val imagePath: String? = null,
    val applyToEntireBook: Boolean = false,
    val progressPercent: Float = 0f,
    val chapterTitle: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    /** Serialized Readium Locator JSON; null for native-engine highlights. */
    val locatorJson: String? = null
)
