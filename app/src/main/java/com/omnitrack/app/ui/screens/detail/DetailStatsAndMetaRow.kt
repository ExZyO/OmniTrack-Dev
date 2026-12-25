package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.screens.detail.components.statusColor
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.formatBookDuration
import com.omnitrack.app.ui.screens.detail.components.formatSmartRating
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.TextPrimary

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun UnboxedStatsRow(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    onEditProgress: () -> Unit,
    onEditStatus: () -> Unit,
    onEditScore: () -> Unit,
    onOpenTrackers: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statsCtx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val statsScope = rememberCoroutineScope()
    val prefManager = remember(statsCtx) {
        (statsCtx.applicationContext as com.omnitrack.app.OmniTrackApplication).preferenceManager
    }
    val unboundTrackerMap by remember(prefManager) {
        prefManager.unboundTrackerKeys
    }.collectAsState(initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedUnboundTrackerKeys)
    val perEntryProgressUnits by remember(prefManager) {
        prefManager.perEntryProgressUnits
    }.collectAsState(initial = emptyMap())
    val entryProgressUnit = remember(item.id, perEntryProgressUnits) {
        item.id.takeIf { it > 0L }?.let { perEntryProgressUnits[it] }
    }
    var showProgressUnitMenu by remember { mutableStateOf(false) }
    val supportsUnitPicker = item.id > 0L && (
        item.mediaType == MediaType.BOOK ||
            item.mediaType == MediaType.NOVEL ||
            item.mediaType == MediaType.MANGA
        )
    val boundCount = remember(item, unboundTrackerMap) {
        val suppressed = if (item.id > 0L) unboundTrackerMap[item.id].orEmpty() else emptySet()
        com.omnitrack.app.domain.rules.OmniTrackDisplayRules.countBoundTrackers(
            item = item,
            unboundKeys = suppressed,
            mdblistEnabled = com.omnitrack.app.data.preferences.PreferenceManager.cachedMdblistTrackerEnabled
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val strokeW = 1.dp.toPx()
                val dividerColor = Color.White.copy(alpha = 0.10f)
                drawLine(dividerColor, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = strokeW)
                drawLine(dividerColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = strokeW)
            }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Section 1: Option A - Clean Minimalist Counter (Long-press to switch Pages / Chapters / Volumes)
        Box {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .combinedClickable(
                        onClick = onEditProgress,
                        onLongClick = if (supportsUnitPicker) {
                            {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showProgressUnitMenu = true
                            }
                        } else null
                    )
                    .padding(vertical = 4.dp, horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val progressNumber = when {
                    item.mediaType == MediaType.GAME || item.mediaType == MediaType.VISUAL_NOVEL ->
                        String.format("%.1f hrs", item.playtimeHours)
                    item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.AUDIO_MINUTES ->
                        formatBookDuration(item.bookAudioMinutes ?: 0) ?: "0m"
                    item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.PERCENT -> {
                        val tot = item.totalProgress?.takeIf { it > 0.0 }
                        val pct = if (tot != null) ((item.currentProgress / tot) * 100.0).toInt().coerceIn(0, 100) else item.currentProgress.toInt().coerceIn(0, 100)
                        "$pct%"
                    }
                    else -> "${item.currentProgress.toInt()}${item.totalProgress?.let { " / ${it.toInt()}" } ?: ""}"
                }
                Text(
                    text = progressNumber,
                    color = TextPrimary,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.2).sp
                )
                val statsUnitLabel = when {
                    item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.AUDIO_MINUTES -> "AUDIOBOOK"
                    item.mediaType == MediaType.BOOK && BookTrackingMode.fromName(item.bookTrackingMode) == BookTrackingMode.PERCENT -> "READ"
                    !entryProgressUnit.isNullOrBlank() -> entryProgressUnit.uppercase()
                    item.mediaType == MediaType.NOVEL && com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                        item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                    ) == "LIGHT_NOVEL" -> "VOLUMES"
                    else -> item.mediaType.unitLabel.uppercase()
                }
                Text(
                    text = statsUnitLabel,
                    color = AccentArctic,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            }
            if (supportsUnitPicker) {
                val unitOptions = if (item.mediaType == MediaType.BOOK) {
                    listOf("PAGES" to "Pages", "CHAPTERS" to "Chapters", "VOLUMES" to "Volumes")
                } else {
                    listOf("CHAPTERS" to "Chapters", "VOLUMES" to "Volumes")
                }
                val activeUnit = entryProgressUnit?.uppercase() ?: when {
                    item.mediaType == MediaType.BOOK -> "PAGES"
                    item.mediaType == MediaType.NOVEL && com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                        item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                    ) == "LIGHT_NOVEL" -> "VOLUMES"
                    else -> "CHAPTERS"
                }
                DropdownMenu(
                    expanded = showProgressUnitMenu,
                    onDismissRequest = { showProgressUnitMenu = false },
                    containerColor = Color(0xFF1A1A1E)
                ) {
                    unitOptions.forEach { (key, label) ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    color = if (activeUnit == key) AccentGold else Color.White,
                                    fontWeight = if (activeUnit == key) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            onClick = {
                                showProgressUnitMenu = false
                                statsScope.launch {
                                    prefManager.setEntryProgressUnit(item.id, key)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Vertical hairline
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )

        // Section 2: Status with Glowing Dot
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { onEditStatus() }
                .padding(vertical = 4.dp, horizontal = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(item.status.statusColor())
            )
            Column {
                Text(
                    text = item.status.labelFor(item.mediaType),
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "STATUS",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        // Vertical hairline
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )

        // Section 3: Rating Score
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { onEditScore() }
                .padding(vertical = 4.dp, horizontal = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = AccentGold,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    text = item.userRating?.let { formatSmartRating(it.toDouble()) } ?: "Rate",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "SCORE",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
        }

        // Vertical hairline
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(Color.White.copy(alpha = 0.12f))
        )

        // Section 4: Trackers Pill (Chimanew Option 2)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { onOpenTrackers() }
                .padding(vertical = 4.dp, horizontal = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (boundCount > 0) AccentJade else Color.White.copy(alpha = 0.35f))
            )
            Column {
                Text(
                    text = if (boundCount > 0) "$boundCount Bound" else "None",
                    color = if (boundCount > 0) AccentJade else TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "TRACKERS",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

@Composable
internal fun DetailNuvioMetaRow(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    centered: Boolean = false
) {
    val releaseYearText = item.releaseYear?.trim()?.takeIf { it.isNotBlank() }
    val genres = item.categoryNames.split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString(", ")
        .takeIf { it.isNotBlank() }

    val releaseLine = when {
        releaseYearText != null -> releaseYearText
        else -> genres
    }

    val runtimeText = item.runtimeMinutes?.let { minutes ->
        val h = minutes / 60
        val m = minutes % 60
        when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    val ageBadge = item.contentRating?.trim()?.takeIf { it.isNotBlank() }

    if (releaseLine != null || runtimeText != null || ageBadge != null) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (centered) {
                Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
            } else {
                Arrangement.spacedBy(14.dp)
            },
            modifier = Modifier
                .then(if (centered) Modifier.fillMaxWidth() else Modifier)
                .padding(vertical = 4.dp)
        ) {
            releaseLine?.let { line ->
                Text(
                    text = line,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            runtimeText?.let { rt ->
                Text(
                    text = rt,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            ageBadge?.let { badge ->
                Box(
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.60f),
                            shape = RoundedCornerShape(6.dp)
                        )
                        .padding(horizontal = 7.dp, vertical = 2.5.dp)
                ) {
                    Text(
                        text = badge,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

