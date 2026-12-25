package com.omnitrack.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.preferences.DEFAULT_MEDIA_TYPE_ORDER
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomEntryCategoriesSection(
    availableCategories: List<CategoryEntity>,
    selectedCustomCatIds: Set<Long>,
    onToggleCategory: (Long) -> Unit,
    onCreateCategory: ((String, (Long) -> Unit) -> Unit)?,
    showNewCatInline: Boolean,
    onToggleNewCatInline: () -> Unit,
    newCatNameDraft: String,
    onNewCatNameDraftChange: (String) -> Unit,
    onCategoryCreated: (Long) -> Unit,
    onResetNewCatDraft: () -> Unit
) {
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    Text(
        text = "LIBRARY CATEGORIES",
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = TextSecondary,
        letterSpacing = 0.9.sp
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        availableCategories.forEach { cat ->
            val picked = cat.id in selectedCustomCatIds
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (picked) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                    .clickable { onToggleCategory(cat.id) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (picked) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = AccentGold, modifier = Modifier.size(13.dp))
                }
                Text(
                    text = cat.name,
                    fontSize = 12.sp,
                    fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                    color = if (picked) AccentGold else TextSecondary
                )
            }
        }
        if (onCreateCategory != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .clickable(onClick = onToggleNewCatInline)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(13.dp))
                Text("New", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AccentGold)
            }
        }
    }

    AnimatedVisibility(visible = showNewCatInline && onCreateCategory != null) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BasicTextField(
                    value = newCatNameDraft,
                    onValueChange = onNewCatNameDraftChange,
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                    cursorBrush = SolidColor(AccentGold),
                    decorationBox = { inner ->
                        if (newCatNameDraft.isEmpty()) Text("New category name...", color = TextMuted, fontSize = 13.5.sp)
                        inner()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp)
                )
                Text(
                    text = "Add",
                    color = if (newCatNameDraft.trim().isNotEmpty()) AccentGold else TextMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable(enabled = newCatNameDraft.trim().isNotEmpty()) {
                            val name = newCatNameDraft.trim()
                            onCreateCategory?.invoke(name, onCategoryCreated)
                            onResetNewCatDraft()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            HorizontalDivider(color = AccentGold.copy(alpha = 0.45f), thickness = 0.7.dp)
        }
    }
}

@Composable
internal fun CustomEntryParentPickerDialog(
    linkableSeries: List<com.omnitrack.app.data.db.dto.MediaCardSummary>,
    existingItemId: Long?,
    parentPickerQuery: String,
    onQueryChange: (String) -> Unit,
    linkedParentMediaId: Long?,
    fieldColors: androidx.compose.material3.TextFieldColors,
    onSelectParent: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val dialogParents = remember(linkableSeries, existingItemId, parentPickerQuery) {
        val q = parentPickerQuery.trim()
        linkableSeries.filter { s ->
            s.id > 0L &&
                s.id != existingItemId &&
                s.linkedParentMediaId == null &&
                (q.isEmpty() || s.title.contains(q, ignoreCase = true) || s.mediaType.displayName.contains(q, ignoreCase = true))
        }.take(80)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141418),
        title = {
            Text(
                text = "Select Parent Series",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = parentPickerQuery,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Search your library...", color = TextMuted) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (dialogParents.isEmpty()) {
                        Text(
                            text = "No matching library titles found",
                            color = TextMuted,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        dialogParents.forEach { candidate ->
                            val isChosen = candidate.id == linkedParentMediaId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isChosen) AccentGold.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.04f))
                                    .clickable { onSelectParent(candidate.id) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = candidate.title,
                                        color = if (isChosen) AccentGold else TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = candidate.mediaType.displayName,
                                        color = TextMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                if (isChosen) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = AccentGold,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = AccentGold)
            }
        }
    )
}

internal data class CustomEntryInitialFields(
    val selectableTypes: List<MediaType>,
    val selectedType: MediaType,
    val title: String,
    val nativeTitle: String,
    val originCountryCode: String,
    val primaryCreator: String,
    val secondaryCreator: String,
    val releaseYear: String,
    val formatSubtype: String,
    val selectedStatus: TrackingStatus,
    val currentProgressStr: String,
    val totalProgressStr: String,
    val userRatingStr: String,
    val categoryNames: String,
    val synopsis: String,
    val initialCoverUrl: String,
    val coverUrlInput: String,
    val customCoverPath: String?,
    val initialBannerUrl: String,
    val bannerUrlInput: String,
    val customBannerPath: String?,
    val manualProtected: Boolean,
    val linkedParentMediaId: Long?,
    val linkedSeasonNumberStr: String
)

internal fun buildCustomEntryInitialFields(
    existingItem: MediaItemEntity?,
    initialTitle: String,
    initialMediaType: MediaType,
    visibleMediaTypes: List<MediaType>
): CustomEntryInitialFields {
    val base = visibleMediaTypes.filter { it != MediaType.ALL }.ifEmpty { DEFAULT_MEDIA_TYPE_ORDER }
    val existingType = if (existingItem != null && existingItem.mediaType != MediaType.ALL) {
        existingItem.mediaType
    } else {
        null
    }
    val selectableTypes = if (existingType != null && existingType !in base) base + existingType else base
    val selectedType = existingType
        ?: initialMediaType.takeIf { it != MediaType.ALL && it in selectableTypes }
        ?: selectableTypes.firstOrNull()
        ?: MediaType.NOVEL

    if (existingItem == null) {
        return CustomEntryInitialFields(
            selectableTypes = selectableTypes,
            selectedType = selectedType,
            title = initialTitle,
            nativeTitle = "",
            originCountryCode = "",
            primaryCreator = "",
            secondaryCreator = "",
            releaseYear = "",
            formatSubtype = "",
            selectedStatus = TrackingStatus.IN_PROGRESS,
            currentProgressStr = "0",
            totalProgressStr = "",
            userRatingStr = "",
            categoryNames = "",
            synopsis = "",
            initialCoverUrl = "",
            coverUrlInput = "",
            customCoverPath = null,
            initialBannerUrl = "",
            bannerUrlInput = "",
            customBannerPath = null,
            manualProtected = true,
            linkedParentMediaId = null,
            linkedSeasonNumberStr = ""
        )
    }

    val comicPub = existingItem.comicPublisher
    val ficFandom = existingItem.fanficPrimaryFandom
    val secondaryCreator = when {
        !comicPub.isNullOrBlank() -> comicPub
        !ficFandom.isNullOrBlank() -> ficFandom
        else -> existingItem.studioOrNetwork.orEmpty()
    }
    val bFmt = existingItem.bookFormat
    val cFmt = existingItem.comicFormat
    val rawFormat = when {
        !bFmt.isNullOrBlank() -> bFmt
        !cFmt.isNullOrBlank() -> cFmt
        else -> existingItem.platform.orEmpty()
    }
    val formatSubtype = when (rawFormat) {
        "WEB_NOVEL" -> "Webnovel"
        "LIGHT_NOVEL" -> "Light Novel"
        else -> rawFormat
    }
    val curProg = existingItem.currentProgress
    val totProg = existingItem.totalProgress
    val uRating = existingItem.userRating
    val bannerUrl = existingItem.bannerUrl.orEmpty()
    val rawCustomBanner = existingItem.customBannerPath

    return CustomEntryInitialFields(
        selectableTypes = selectableTypes,
        selectedType = selectedType,
        title = existingItem.title,
        nativeTitle = existingItem.nativeTitle.orEmpty(),
        originCountryCode = existingItem.originCountry.orEmpty().trim().uppercase(),
        primaryCreator = existingItem.bookAuthor.orEmpty(),
        secondaryCreator = secondaryCreator,
        releaseYear = existingItem.releaseYear.orEmpty(),
        formatSubtype = formatSubtype,
        selectedStatus = existingItem.status,
        currentProgressStr = if (curProg % 1.0 == 0.0) curProg.toInt().toString() else curProg.toString(),
        totalProgressStr = if (totProg != null) {
            if (totProg % 1.0 == 0.0) totProg.toInt().toString() else totProg.toString()
        } else "",
        userRatingStr = if (uRating != null) {
            if (uRating % 1.0f == 0f) uRating.toInt().toString() else uRating.toString()
        } else "",
        categoryNames = existingItem.categoryNames,
        synopsis = existingItem.synopsis.orEmpty(),
        initialCoverUrl = existingItem.coverUrl.trim(),
        coverUrlInput = existingItem.coverUrl,
        customCoverPath = existingItem.customCoverPath,
        initialBannerUrl = bannerUrl.trim(),
        bannerUrlInput = bannerUrl,
        customBannerPath = if (rawCustomBanner != null && rawCustomBanner != "NONE") rawCustomBanner else null,
        manualProtected = existingItem.isCustomEntry,
        linkedParentMediaId = existingItem.linkedParentMediaId,
        linkedSeasonNumberStr = existingItem.linkedSeasonNumber?.toString().orEmpty()
    )
}
