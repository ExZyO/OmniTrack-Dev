package com.omnitrack.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.ui.screens.detail.components.VN_ROUTE_TYPES
import com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoChoice
import com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoPickerSheet
import com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoSelection
import com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoThumb
import com.omnitrack.app.ui.screens.detail.components.formatRouteTypeLabel
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale

@Composable
internal fun CustomEntryVnRoutesSection(
    vnRouteDrafts: List<CustomVnRouteDraft>,
    onUpdateVnRouteDrafts: (List<CustomVnRouteDraft>) -> Unit,
    showAddRouteComposer: Boolean,
    onToggleShowAddRouteComposer: () -> Unit,
    draftRoutePhoto: VnRoutePhotoSelection,
    onPickDraftPhoto: () -> Unit,
    onEditDraftPhotoAt: (Int) -> Unit,
    draftRouteName: String,
    onDraftRouteNameChange: (String) -> Unit,
    draftRouteType: String,
    onDraftRouteTypeChange: (String) -> Unit,
    draftRouteHours: String,
    onDraftRouteHoursChange: (String) -> Unit,
    draftRouteCompleted: Boolean,
    onToggleDraftCompleted: () -> Unit,
    draftRouteSpoiler: Boolean,
    onToggleDraftSpoiler: () -> Unit,
    onResetDraftInputs: () -> Unit,
    fieldColors: androidx.compose.material3.TextFieldColors
) {
    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "ROUTES & ENDINGS",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                letterSpacing = 0.9.sp
            )
            if (vnRouteDrafts.isNotEmpty()) {
                Text(
                    text = "(${vnRouteDrafts.size})",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentGold
                )
            }
        }
        Text(
            text = if (showAddRouteComposer) "Close" else "+ Add Route",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = AccentGold,
            modifier = Modifier
                .clickable(onClick = onToggleShowAddRouteComposer)
                .padding(vertical = 2.dp)
        )
    }

    AnimatedVisibility(visible = showAddRouteComposer) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.clickable(onClick = onPickDraftPhoto),
                    contentAlignment = Alignment.Center
                ) {
                    if (!draftRoutePhoto.imageUrl.isNullOrBlank()) {
                        VnRoutePhotoThumb(
                            imageUrl = draftRoutePhoto.imageUrl,
                            focalX = draftRoutePhoto.focalX,
                            focalY = draftRoutePhoto.focalY,
                            zoom = draftRoutePhoto.zoom,
                            contentDescription = "Route Photo",
                            size = 48.dp,
                            cornerRadius = 10.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .border(0.8.dp, AccentGold.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = "Add route photo",
                                tint = AccentGold,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = draftRouteName,
                    onValueChange = onDraftRouteNameChange,
                    label = { Text("Route / Ending Name") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                VN_ROUTE_TYPES.forEach { (key, label) ->
                    val selected = draftRouteType == key
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable { onDraftRouteTypeChange(key) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) AccentGold else TextSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (selected) AccentGold else Color.Transparent)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = draftRouteHours,
                    onValueChange = { next ->
                        if (next.length <= 6 && next.all { it.isDigit() || it == '.' }) {
                            onDraftRouteHoursChange(next)
                        }
                    },
                    label = { Text("Hours (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = fieldColors,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clickable(onClick = onToggleDraftCompleted)
                        .padding(vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (draftRouteCompleted) AccentGold else Color.Transparent)
                            .border(
                                1.2.dp,
                                if (draftRouteCompleted) AccentGold else TextSecondary,
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (draftRouteCompleted) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = OnAccentColor, modifier = Modifier.size(11.dp))
                        }
                    }
                    Text("Done", fontSize = 12.sp, color = if (draftRouteCompleted) AccentGold else TextSecondary, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clickable(onClick = onToggleDraftSpoiler)
                        .padding(vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (draftRouteSpoiler) AccentGold else Color.Transparent)
                            .border(
                                1.2.dp,
                                if (draftRouteSpoiler) AccentGold else TextSecondary,
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (draftRouteSpoiler) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = OnAccentColor, modifier = Modifier.size(11.dp))
                        }
                    }
                    Text("Spoiler", fontSize = 12.sp, color = if (draftRouteSpoiler) AccentGold else TextSecondary, fontWeight = FontWeight.SemiBold)
                }
            }

            val canAddRoute = draftRouteName.trim().isNotBlank()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = {
                        val cleanName = draftRouteName.trim()
                        if (cleanName.isNotEmpty()) {
                            onUpdateVnRouteDrafts(
                                vnRouteDrafts + CustomVnRouteDraft(
                                    routeName = cleanName,
                                    routeType = draftRouteType,
                                    imageUrl = draftRoutePhoto.imageUrl,
                                    imageFocalX = draftRoutePhoto.focalX,
                                    imageFocalY = draftRoutePhoto.focalY,
                                    imageZoom = draftRoutePhoto.zoom,
                                    playtimeHours = draftRouteHours.trim().toDoubleOrNull()?.takeIf { it > 0.0 },
                                    isCompleted = draftRouteCompleted,
                                    isSpoiler = draftRouteSpoiler
                                )
                            )
                            onResetDraftInputs()
                        }
                    },
                    enabled = canAddRoute,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentGold,
                        contentColor = OnAccentColor
                    ),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Route", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (vnRouteDrafts.isEmpty() && !showAddRouteComposer) {
        Text(
            text = "No routes added \u00B7 Tap + Add Route (hours optional)",
            fontSize = 12.sp,
            color = TextMuted,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleShowAddRouteComposer)
                .padding(vertical = 4.dp)
        )
    } else if (vnRouteDrafts.isNotEmpty()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            vnRouteDrafts.forEachIndexed { idx, draft ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (draft.isCompleted) AccentGold else Color.Transparent)
                            .border(
                                1.3.dp,
                                if (draft.isCompleted) AccentGold else Color.White.copy(alpha = 0.5f),
                                CircleShape
                            )
                            .clickable {
                                onUpdateVnRouteDrafts(
                                    vnRouteDrafts.mapIndexed { i, itemDraft ->
                                        if (i == idx) itemDraft.copy(isCompleted = !itemDraft.isCompleted) else itemDraft
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (draft.isCompleted) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = OnAccentColor, modifier = Modifier.size(12.dp))
                        }
                    }

                    Box(
                        modifier = Modifier.clickable { onEditDraftPhotoAt(idx) },
                        contentAlignment = Alignment.Center
                    ) {
                        VnRoutePhotoThumb(
                            imageUrl = draft.imageUrl,
                            focalX = draft.imageFocalX,
                            focalY = draft.imageFocalY,
                            zoom = draft.imageZoom,
                            contentDescription = draft.routeName,
                            size = 42.dp,
                            cornerRadius = 8.dp,
                            fallbackText = draft.routeName.take(2).uppercase()
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = draft.routeName,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val metaParts = buildList {
                            add(formatRouteTypeLabel(draft.routeType))
                            draft.playtimeHours?.takeIf { it > 0.0 }?.let { h ->
                                add(if (h % 1.0 == 0.0) "${h.toInt()}h" else String.format(Locale.US, "%.1fh", h))
                            }
                            if (draft.isSpoiler) add("Spoiler")
                        }
                        Text(
                            text = metaParts.joinToString(" \u00B7 "),
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Remove route",
                        tint = TextMuted,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable {
                                onUpdateVnRouteDrafts(vnRouteDrafts.filterIndexed { i, _ -> i != idx })
                            }
                    )
                }
                if (idx < vnRouteDrafts.lastIndex) {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.07f), thickness = 0.6.dp)
                }
            }
        }
    }
}

@Composable
internal fun CustomEntryDraftRoutePhotoHost(
    existingItem: MediaItemEntity?,
    title: String,
    selectedType: MediaType,
    coverUrlInput: String,
    bannerUrlInput: String,
    customCoverPath: String?,
    customBannerPath: String?,
    vnMeta: com.omnitrack.app.data.model.VnDetailMeta?,
    vnRouteDrafts: List<CustomVnRouteDraft>,
    activeDraftEditIdx: Int?,
    draftRouteName: String,
    draftRoutePhoto: VnRoutePhotoSelection,
    onUpdateDrafts: (List<CustomVnRouteDraft>) -> Unit,
    onUpdateDraftPhoto: (VnRoutePhotoSelection) -> Unit,
    onDismiss: () -> Unit
) {
    val draftPhotoExtraChoices = remember(customCoverPath, coverUrlInput, customBannerPath, bannerUrlInput) {
        buildList {
            customBannerPath?.takeIf { it.isNotBlank() && it != "NONE" }?.let {
                add(VnRoutePhotoChoice(it, "Entry Banner", "Current"))
            }
            bannerUrlInput.trim().takeIf { it.isNotBlank() }?.let {
                add(VnRoutePhotoChoice(it, "Banner URL", "Current"))
            }
            customCoverPath?.takeIf { it.isNotBlank() }?.let {
                add(VnRoutePhotoChoice(it, "Entry Cover", "Current"))
            }
            coverUrlInput.trim().takeIf { it.isNotBlank() }?.let {
                add(VnRoutePhotoChoice(it, "Cover URL", "Current"))
            }
        }
    }
    val editingDraft = activeDraftEditIdx?.let { vnRouteDrafts.getOrNull(it) }
    val initialSel = if (editingDraft != null) {
        VnRoutePhotoSelection(
            imageUrl = editingDraft.imageUrl,
            focalX = editingDraft.imageFocalX,
            focalY = editingDraft.imageFocalY,
            zoom = editingDraft.imageZoom
        )
    } else {
        draftRoutePhoto
    }
    val sheetTitle = editingDraft?.routeName ?: draftRouteName.ifBlank { "New Route" }
    val previewEntity = remember(existingItem, title, selectedType, coverUrlInput, bannerUrlInput, customCoverPath, customBannerPath) {
        existingItem ?: title.trim().takeIf { it.isNotBlank() }?.let { t ->
            MediaItemEntity(
                title = t,
                coverUrl = coverUrlInput.trim(),
                bannerUrl = bannerUrlInput.trim().takeIf { it.isNotBlank() },
                customCoverPath = customCoverPath,
                customBannerPath = customBannerPath,
                mediaType = selectedType
            )
        }
    }
    VnRoutePhotoPickerSheet(
        routeTitle = sheetTitle,
        initialSelection = initialSel,
        mediaItem = previewEntity,
        vnMeta = vnMeta,
        extraImageCandidates = draftPhotoExtraChoices,
        onApply = { sel ->
            if (activeDraftEditIdx != null && activeDraftEditIdx in vnRouteDrafts.indices) {
                onUpdateDrafts(
                    vnRouteDrafts.mapIndexed { i, d ->
                        if (i == activeDraftEditIdx) {
                            d.copy(
                                imageUrl = sel.imageUrl,
                                imageFocalX = sel.focalX,
                                imageFocalY = sel.focalY,
                                imageZoom = sel.zoom
                            )
                        } else d
                    }
                )
            } else {
                onUpdateDraftPhoto(sel)
            }
        },
        onDismiss = onDismiss
    )
}
