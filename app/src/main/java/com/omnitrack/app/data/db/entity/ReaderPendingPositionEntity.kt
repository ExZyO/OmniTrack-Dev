package com.omnitrack.app.data.db.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Holds imported reading positions for books not yet added to OmniTrack's library.
 * The moment the user imports or opens a matching EPUB, the saved position auto-attaches.
 */
@Serializable
@Immutable
@Entity(tableName = "reader_pending_positions")
data class ReaderPendingPositionEntity(
    @PrimaryKey
    val normalizedFileName: String,
    val chapterIndex: Int = 0,
    val charOffset: Int = 0,
    val progressPercent: Float = 0f,
    val updatedAtMs: Long = System.currentTimeMillis(),
    /** Serialized Readium Locator JSON carried through claim; null for native positions. */
    val locatorJson: String? = null
)
