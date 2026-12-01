package com.omnitrack.app.data.db.entity

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Immutable
@Entity(
    tableName = "library_group_items",
    primaryKeys = ["groupId", "mediaId"],
    foreignKeys = [
        ForeignKey(
            entity = LibraryGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["mediaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["groupId", "sortOrder"]),
        Index(value = ["mediaId"])
    ]
)
data class LibraryGroupItemEntity(
    val mediaId: Long,
    val groupId: Long,
    val sortOrder: Int = 0,
    val addedAtMs: Long = System.currentTimeMillis()
)
