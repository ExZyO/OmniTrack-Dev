package com.omnitrack.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomEntryMediaAndArtworkSection(
    selectableTypes: List<MediaType>,
    selectedType: MediaType,
    onSelectType: (MediaType) -> Unit,
    previewCoverModel: Any?,
    previewBannerModel: Any?,
    coverUrlInput: String,
    bannerUrlInput: String,
    title: String,
    nativeTitle: String,
    originCountryCode: String,
    onPickCoverFile: () -> Unit,
    onPickBannerFile: () -> Unit,
    onCoverUrlChange: (String) -> Unit,
    onBannerUrlChange: (String) -> Unit,
    onTitleChange: (String) -> Unit,
    onNativeTitleChange: (String) -> Unit,
    onOriginCountryChange: (String) -> Unit,
    fieldColors: TextFieldColors
) {
    Text(
        text = "MEDIA CATEGORY",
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
        selectableTypes.forEach { type ->
            val selected = selectedType == type
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                    .clickable { onSelectType(type) }
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Text(
                    text = type.displayName,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) AccentGold else TextSecondary
                )
            }
        }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

    Text(
        text = "ARTWORK",
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = TextSecondary,
        letterSpacing = 0.9.sp
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(70.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .clickable(onClick = onPickCoverFile),
            contentAlignment = Alignment.Center
        ) {
            if (previewCoverModel != null) {
                AsyncImage(
                    model = previewCoverModel,
                    contentDescription = "Cover Preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Default.Image, contentDescription = null, tint = TextSecondary)
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable(onClick = onPickCoverFile)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = AccentGold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Cover File", fontSize = 11.5.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable(onClick = onPickBannerFile)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, tint = AccentGold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (previewBannerModel != null) "Change Banner" else "Banner File",
                        fontSize = 11.5.sp,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedTextField(
                value = coverUrlInput,
                onValueChange = onCoverUrlChange,
                label = { Text("Cover URL (optional)") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    OutlinedTextField(
        value = bannerUrlInput,
        onValueChange = onBannerUrlChange,
        label = { Text("Wide Banner URL (optional)") },
        singleLine = true,
        colors = fieldColors,
        modifier = Modifier.fillMaxWidth()
    )

    OutlinedTextField(
        value = title,
        onValueChange = onTitleChange,
        label = { Text("Title *") },
        singleLine = true,
        colors = fieldColors,
        modifier = Modifier.fillMaxWidth()
    )

    OutlinedTextField(
        value = nativeTitle,
        onValueChange = onNativeTitleChange,
        label = { Text("Alternative / Native Title") },
        singleLine = true,
        colors = fieldColors,
        modifier = Modifier.fillMaxWidth()
    )

    Text(
        text = "ORIGIN / LANGUAGE (OPTIONAL)",
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = TextSecondary,
        letterSpacing = 0.9.sp
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        listOf(
            "" to "Auto",
            "CN" to "Chinese",
            "JP" to "Japanese",
            "KR" to "Korean",
            "US" to "English",
            "FR" to "French",
            "ES" to "Spanish",
            "DE" to "German",
            "RU" to "Russian"
        ).forEach { (code, label) ->
            val selected = originCountryCode == code
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                    .clickable { onOriginCountryChange(code) }
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) AccentGold else TextSecondary
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomEntryCreatorsAndProgressSection(
    selectedType: MediaType,
    primaryCreatorLabel: String,
    secondaryCreatorLabel: String,
    formatPlaceholder: String,
    primaryCreator: String,
    secondaryCreator: String,
    formatSubtype: String,
    releaseYear: String,
    selectedStatus: TrackingStatus,
    selectedProgressUnit: String,
    currentProgressStr: String,
    totalProgressStr: String,
    userRatingStr: String,
    onPrimaryCreatorChange: (String) -> Unit,
    onSecondaryCreatorChange: (String) -> Unit,
    onFormatSubtypeChange: (String) -> Unit,
    onReleaseYearChange: (String) -> Unit,
    onStatusChange: (TrackingStatus) -> Unit,
    onProgressUnitChange: (String) -> Unit,
    onCurrentProgressChange: (String) -> Unit,
    onTotalProgressChange: (String) -> Unit,
    onUserRatingChange: (String) -> Unit,
    fieldColors: TextFieldColors
) {
    Text(
        text = "CREATORS & STUDIO",
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        color = TextSecondary,
        letterSpacing = 0.9.sp
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = primaryCreator,
            onValueChange = onPrimaryCreatorChange,
            label = { Text(primaryCreatorLabel) },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = secondaryCreator,
            onValueChange = onSecondaryCreatorChange,
            label = { Text(secondaryCreatorLabel) },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.weight(1f)
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = formatSubtype,
            onValueChange = onFormatSubtypeChange,
            label = { Text("Format ($formatPlaceholder)") },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.weight(1.4f)
        )
        OutlinedTextField(
            value = releaseYear,
            onValueChange = { raw -> onReleaseYearChange(raw.filter { c -> c.isDigit() || c == '-' }.take(10)) },
            label = { Text("Year") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = fieldColors,
            modifier = Modifier.weight(0.75f)
        )
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

    Text(
        text = "TRACKING STATUS",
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
        listOf(
            TrackingStatus.IN_PROGRESS,
            TrackingStatus.PLAN_TO_TRACK,
            TrackingStatus.COMPLETED,
            TrackingStatus.ON_HOLD,
            TrackingStatus.DROPPED
        ).forEach { st ->
            val selected = selectedStatus == st
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                    .clickable { onStatusChange(st) }
                    .padding(horizontal = 11.dp, vertical = 7.dp)
            ) {
                Text(
                    text = st.labelFor(selectedType),
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) AccentGold else TextSecondary
                )
            }
        }
    }

    if (selectedType == MediaType.BOOK || selectedType == MediaType.NOVEL) {
        val unitOptions = listOf("PAGES" to "Pages", "CHAPTERS" to "Chapters", "VOLUMES" to "Volumes")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Unit:",
                fontSize = 12.sp,
                color = TextSecondary,
                fontWeight = FontWeight.Medium
            )
            unitOptions.forEach { (key, label) ->
                val sel = selectedProgressUnit == key
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) AccentGold.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
                        .border(
                            width = 0.75.dp,
                            color = if (sel) AccentGold else Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable { onProgressUnitChange(key) }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        color = if (sel) AccentGold else TextSecondary
                    )
                }
            }
        }
    }

    val effectiveUnitLabel = when {
        selectedType == MediaType.BOOK || selectedType == MediaType.NOVEL -> when (selectedProgressUnit) {
            "VOLUMES" -> "Vol"
            "CHAPTERS" -> "Ch"
            else -> "Pages"
        }
        else -> selectedType.unitLabel
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = currentProgressStr,
            onValueChange = onCurrentProgressChange,
            label = { Text("Progress ($effectiveUnitLabel)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = fieldColors,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = totalProgressStr,
            onValueChange = onTotalProgressChange,
            label = { Text("Total") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = fieldColors,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = userRatingStr,
            onValueChange = onUserRatingChange,
            label = { Text("Score /10") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            colors = fieldColors,
            modifier = Modifier.weight(0.9f)
        )
    }
}

@Composable
internal fun CustomEntrySeriesLinkAndLockSection(
    linkedParentSummary: MediaCardSummary?,
    linkedParentMediaId: Long?,
    showLinkBlock: Boolean,
    linkedSeasonNumberStr: String,
    hasExistingItem: Boolean,
    manualProtected: Boolean,
    onOpenParentPicker: () -> Unit,
    onUnlinkParent: () -> Unit,
    onLinkedSeasonNumberChange: (String) -> Unit,
    onManualProtectedChange: (Boolean) -> Unit,
    fieldColors: TextFieldColors
) {
    if (showLinkBlock) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Link,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Link to Existing Series (Optional)",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenParentPicker)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = linkedParentSummary?.title
                            ?: linkedParentMediaId?.let { "Linked Series #$it" }
                            ?: "Tap to pick a parent series in your library",
                        color = if (linkedParentMediaId != null) TextPrimary else TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (linkedParentMediaId != null) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (linkedParentSummary != null) {
                        Text(
                            text = "${linkedParentSummary.mediaType.displayName} • Appears in parent's seasons",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                if (linkedParentMediaId != null) {
                    TextButton(onClick = onUnlinkParent) {
                        Text("Unlink", color = Color(0xFFEF4444), fontSize = 12.sp)
                    }
                }
            }
            if (linkedParentMediaId != null) {
                OutlinedTextField(
                    value = linkedSeasonNumberStr,
                    onValueChange = { raw -> onLinkedSeasonNumberChange(raw.filter { it.isDigit() }) },
                    label = { Text("Season / Part # (e.g. 2)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (hasExistingItem) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onManualProtectedChange(!manualProtected) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Manual Protection (Lock Details)",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    text = "Prevents background enrichment from overwriting custom fields",
                    fontSize = 11.5.sp,
                    color = TextSecondary
                )
            }
            Switch(
                checked = manualProtected,
                onCheckedChange = onManualProtectedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = OnAccentColor,
                    checkedTrackColor = AccentGold,
                    uncheckedThumbColor = TextSecondary,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
                )
            )
        }
    }
}

internal fun buildUpdatedCustomEntry(
    existingItem: MediaItemEntity?,
    selectedType: MediaType,
    title: String,
    nativeTitle: String,
    originCountryCode: String,
    primaryCreator: String,
    secondaryCreator: String,
    formatSubtype: String,
    releaseYear: String,
    selectedStatus: TrackingStatus,
    currentProgressStr: String,
    totalProgressStr: String,
    userRatingStr: String,
    categoryNames: String,
    synopsis: String,
    initialCoverUrl: String,
    coverUrlInput: String,
    customCoverPath: String?,
    pickedLocalCover: Boolean,
    initialBannerUrl: String,
    bannerUrlInput: String,
    customBannerPath: String?,
    pickedLocalBanner: Boolean,
    manualProtected: Boolean,
    linkedParentMediaId: Long?,
    linkedSeasonNumberStr: String
): MediaItemEntity {
    val curProg = currentProgressStr.trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val totProg = totalProgressStr.trim().toDoubleOrNull()?.takeIf { it > 0.0 }
    val score = userRatingStr.trim().toFloatOrNull()?.coerceIn(0f, 10f)?.takeIf { it > 0f }
    val primaryTrim = primaryCreator.trim().takeIf { it.isNotBlank() }
    val secondaryTrim = secondaryCreator.trim().takeIf { it.isNotBlank() }
    val fmtTrim = formatSubtype.trim().takeIf { it.isNotBlank() }
    val base = existingItem ?: MediaItemEntity(
        title = title.trim(),
        coverUrl = "",
        mediaType = selectedType
    )
    val coverUrlTrim = coverUrlInput.trim()
    val coverUrlEdited = coverUrlTrim != initialCoverUrl && !pickedLocalCover
    val finalCustomCover = when {
        coverUrlEdited -> null
        customCoverPath != null -> customCoverPath
        coverUrlTrim.isBlank() -> null
        else -> base.customCoverPath
    }
    val resolvedCoverUrl = coverUrlTrim.ifBlank { finalCustomCover ?: base.coverUrl }
    val bannerUrlTrim = bannerUrlInput.trim()
    val bannerUrlEdited = bannerUrlTrim != initialBannerUrl && !pickedLocalBanner
    val finalCustomBanner = when {
        bannerUrlEdited -> null
        customBannerPath != null -> customBannerPath
        bannerUrlTrim.isBlank() -> null
        else -> base.customBannerPath
    }
    val resolvedBannerUrl = bannerUrlTrim.takeIf { it.isNotBlank() }
    // Manual Protection is auto-toggled on visibly in the editor sheet when
    // metadata is edited; an explicit user off there is respected here.
    // primaryCreator always maps to bookAuthor (label varies by type), so
    // comparing primaryTrim against bookAuthor is the correct field.
    return base.copy(
        title = title.trim(),
        nativeTitle = nativeTitle.trim().takeIf { it.isNotBlank() },
        originCountry = originCountryCode.takeIf { it.isNotBlank() },
        synopsis = synopsis.trim().takeIf { it.isNotBlank() },
        coverUrl = resolvedCoverUrl,
        bannerUrl = resolvedBannerUrl,
        customCoverPath = finalCustomCover,
        customBannerPath = finalCustomBanner,
        mediaType = selectedType,
        status = selectedStatus,
        currentProgress = curProg,
        playtimeHours = if (selectedType == MediaType.VISUAL_NOVEL || selectedType == MediaType.GAME) curProg else base.playtimeHours,
        totalProgress = totProg,
        userRating = score,
        releaseYear = releaseYear.trim().takeIf { it.isNotBlank() },
        categoryNames = categoryNames.trim(),
        bookAuthor = primaryTrim,
        comicPublisher = if (selectedType == MediaType.COMIC) secondaryTrim else base.comicPublisher,
        fanficPrimaryFandom = if (selectedType == MediaType.FANFICTION) secondaryTrim else base.fanficPrimaryFandom,
        studioOrNetwork = if (selectedType != MediaType.COMIC && selectedType != MediaType.FANFICTION) secondaryTrim else base.studioOrNetwork,
        bookFormat = if (selectedType == MediaType.BOOK) fmtTrim else base.bookFormat,
        comicFormat = if (selectedType == MediaType.COMIC) fmtTrim else base.comicFormat,
        platform = if (selectedType != MediaType.BOOK && selectedType != MediaType.COMIC) fmtTrim else base.platform,
        isCustomEntry = manualProtected,
        linkedParentMediaId = linkedParentMediaId,
        linkedSeasonNumber = if (linkedParentMediaId != null) {
            linkedSeasonNumberStr.trim().toIntOrNull()?.coerceAtLeast(1) ?: 2
        } else null,
        lastUpdated = System.currentTimeMillis()
    )
}
