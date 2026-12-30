package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.model.FanficThreadmarkCategory
import com.omnitrack.app.data.model.FanficWorkStatus
import com.omnitrack.app.data.model.formatWordCount
import com.omnitrack.app.ui.components.repeatingClickable
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlin.math.roundToInt

internal fun buildFanficReadingTimeSubtitle(
    curChInt: Int,
    totChInt: Int?,
    progressFraction: Float,
    totalWords: Int?,
    wordsReadEstimate: Int?
): String {
    val parts = mutableListOf<String>()
    if (totChInt != null && totChInt > 0) {
        parts.add("${(progressFraction * 100f).roundToInt()}%")
    }
    if (totalWords != null && totalWords > 0) {
        val readFmt = formatWordCount(wordsReadEstimate ?: 0).ifBlank { "0w" }.removeSuffix(" words")
        val totFmt = formatWordCount(totalWords)
        parts.add("~$readFmt of $totFmt read")
        val remainingWords = (totalWords - (wordsReadEstimate ?: 0)).coerceAtLeast(0)
        if (remainingWords > 0) {
            val minsLeft = (remainingWords / 250.0).roundToInt().coerceAtLeast(1)
            val timeStr = if (minsLeft >= 60) {
                val h = minsLeft / 60
                val m = minsLeft % 60
                if (m > 0) "~${h}h ${m}m left" else "~${h}h left"
            } else {
                "~${minsLeft}m left"
            }
            parts.add(timeStr)
        } else if (curChInt > 0) {
            parts.add("Caught up")
        }
    }
    return parts.joinToString(" \u00B7 ")
}

@Composable
internal fun FanficHeroProgressHeader(
    curChInt: Int,
    totChInt: Int?,
    currentProgress: Double,
    progressFraction: Float,
    readingTimeSubtitle: String,
    onOpenMetadataEditor: () -> Unit,
    onStepProgress: (Double) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenMetadataEditor)
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (totChInt != null && totChInt > 0) "$curChInt / $totChInt Ch" else "$curChInt Ch",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TextPrimary,
                    letterSpacing = (-0.5).sp
                )
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Edit Progress & Story Info",
                    tint = TextSecondary.copy(alpha = 0.65f),
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(14.dp)
                )
            }
            if (readingTimeSubtitle.isNotBlank()) {
                Text(
                    text = readingTimeSubtitle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.07f))
                    .repeatingClickable(enabled = currentProgress > 0.0, onClick = { onStepProgress(-1.0) }),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "-1 Chapter",
                    tint = if (currentProgress > 0.0) TextPrimary else TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(17.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(AccentGold.copy(alpha = 0.18f))
                    .repeatingClickable(onClick = { onStepProgress(1.0) }),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "+1 Chapter",
                    tint = AccentGold,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progressFraction)
                .height(3.dp)
                .clip(CircleShape)
                .background(AccentGold)
        )
    }
}

@Composable
internal fun FanficWorkStatusAndActionsRow(
    workStatus: FanficWorkStatus,
    isCheckingUpdates: Boolean,
    hasMirrors: Boolean,
    updateBannerMessage: String?,
    onUpdateWorkStatus: (FanficWorkStatus) -> Unit,
    onCheckUpdates: () -> Unit,
    onSearchFandomArt: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FanficWorkStatus.entries.forEach { st ->
            val sel = workStatus == st
            val stColor = when (st) {
                FanficWorkStatus.COMPLETE -> AccentJade
                FanficWorkStatus.ONGOING -> AccentGold
                FanficWorkStatus.HIATUS -> Color(0xFFF59E0B)
                FanficWorkStatus.DEAD -> Color(0xFFEF4444)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (sel) stColor.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                    .clickable { onUpdateWorkStatus(st) }
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = st.label,
                    color = if (sel) stColor else TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.width(4.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(AccentGold.copy(alpha = 0.14f))
                .clickable(enabled = !isCheckingUpdates && hasMirrors, onClick = onCheckUpdates)
                .padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isCheckingUpdates) {
                    CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 1.6.dp, color = AccentGold)
                    Text("Checking...", color = AccentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = AccentGold, modifier = Modifier.size(12.dp))
                    Text("Check Updates", color = AccentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .clickable(onClick = onSearchFandomArt)
                .padding(horizontal = 9.dp, vertical = 4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.Image, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(12.dp))
                Text("Fandom Art", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (!updateBannerMessage.isNullOrBlank()) {
        Text(
            text = updateBannerMessage,
            color = AccentJade,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
internal fun FanficUnderlineTabsBar(
    availableCategories: List<FanficThreadmarkCategory>,
    chapters: List<FanficChapterEntity>,
    mirrorCount: Int,
    activeTabIndex: Int,
    isSourcesTab: Boolean,
    onSelectTab: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            availableCategories.forEachIndexed { idx, cat ->
                val count = chapters.count { FanficThreadmarkCategory.fromRaw(it.category) == cat }
                val selected = activeTabIndex == idx
                val tabTitle = if (cat == FanficThreadmarkCategory.MAIN) "Chapters ($count)" else "${cat.label} ($count)"
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { onSelectTab(idx) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = tabTitle,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) AccentGold else TextSecondary,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(if (selected) AccentGold else Color.Transparent)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .clickable { onSelectTab(availableCategories.size) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Sources ($mirrorCount)",
                    fontSize = 13.sp,
                    fontWeight = if (isSourcesTab) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSourcesTab) AccentGold else TextSecondary,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(if (isSourcesTab) AccentGold else Color.Transparent)
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    }
}
