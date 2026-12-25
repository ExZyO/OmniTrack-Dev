package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.FanficChapterEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.FanficRating
import com.omnitrack.app.data.model.FanficSite
import com.omnitrack.app.data.model.FanficSourceLink
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FanficMetadataAndTagsSection(
    item: MediaItemEntity,
    meta: com.omnitrack.app.data.model.FanficMetaPayload,
    primarySite: FanficSite,
    rating: FanficRating,
    revealSensitiveTags: Boolean,
    onRevealSensitiveTags: () -> Unit,
    expandAllFreeform: Boolean,
    onToggleExpandFreeform: () -> Unit,
    onTagClick: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.07f), thickness = 0.6.dp)
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            @Composable
            fun SpecDotText(text: String) {
                Text(
                    text = text,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary
                )
            }

            SpecDotText(primarySite.shortBadge)
            SpecDotText(rating.label)
            if (item.fanficIsCrossover) {
                SpecDotText("Crossover")
            }

            if (primarySite == FanficSite.WATTPAD) {
                meta.kudosCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.Star, contentDescription = "Votes", tint = AccentGold, modifier = Modifier.size(13.dp))
                        SpecDotText("${formatCompactFanficCount(count)} votes")
                    }
                }
                meta.hitsCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.Visibility, contentDescription = "Reads", tint = TextSecondary, modifier = Modifier.size(13.dp))
                        SpecDotText("${formatCompactFanficCount(count)} reads")
                    }
                }
                meta.commentsCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.ChatBubbleOutline, contentDescription = "Comments", tint = TextSecondary, modifier = Modifier.size(12.5.dp))
                        SpecDotText("${formatCompactFanficCount(count)} comments")
                    }
                }
                meta.bookmarksCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.Bookmark, contentDescription = "Reading lists", tint = TextSecondary, modifier = Modifier.size(12.5.dp))
                        SpecDotText("${formatCompactFanficCount(count)} lists")
                    }
                }
            } else {
                meta.kudosCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.Favorite, contentDescription = "Kudos", tint = Color(0xFFF472B6), modifier = Modifier.size(12.5.dp))
                        SpecDotText("${formatCompactFanficCount(count)} kudos")
                    }
                }
                meta.bookmarksCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.Bookmark, contentDescription = "Bookmarks", tint = TextSecondary, modifier = Modifier.size(12.5.dp))
                        SpecDotText("${formatCompactFanficCount(count)} bookmarks")
                    }
                }
                meta.hitsCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.Visibility, contentDescription = "Hits", tint = TextSecondary, modifier = Modifier.size(13.dp))
                        SpecDotText("${formatCompactFanficCount(count)} hits")
                    }
                }
                meta.commentsCount?.takeIf { it > 0 }?.let { count ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(imageVector = Icons.Default.ChatBubbleOutline, contentDescription = "Comments", tint = TextSecondary, modifier = Modifier.size(12.5.dp))
                        SpecDotText("${formatCompactFanficCount(count)} comments")
                    }
                }
            }

            meta.updatedDate?.takeIf { it.isNotBlank() }?.let { SpecDotText("Updated $it") }
            meta.language?.takeIf { it.isNotBlank() }?.let { SpecDotText(it) }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.07f), thickness = 0.6.dp)
    }

    val allFandoms = remember(meta.fandoms, item.fanficPrimaryFandom) {
        if (meta.fandoms.isNotEmpty()) meta.fandoms
        else listOfNotNull(item.fanficPrimaryFandom?.takeIf { it.isNotBlank() })
    }
    val hasTagData = allFandoms.isNotEmpty() || meta.warnings.isNotEmpty() ||
        meta.relationships.isNotEmpty() || meta.characters.isNotEmpty() || meta.freeformTags.isNotEmpty()

    if (hasTagData) {
        if (!revealSensitiveTags) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .clickable(onClick = onRevealSensitiveTags)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Visibility, contentDescription = null, tint = AccentGold, modifier = Modifier.size(15.dp))
                Text(
                    text = "Tap to reveal ${rating.label} warnings, ships & tags",
                    color = AccentGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (allFandoms.isNotEmpty()) {
                    FramelessClickableTagGroup(label = "FANDOM", tags = allFandoms, tagColor = Color(0xFF93C5FD), onTagClick = onTagClick)
                }
                if (meta.warnings.isNotEmpty()) {
                    FramelessClickableTagGroup(label = "WARNINGS", tags = meta.warnings, tagColor = Color(0xFFFCA5A5), onTagClick = onTagClick)
                }
                if (meta.relationships.isNotEmpty()) {
                    FramelessClickableTagGroup(label = "SHIPS", tags = meta.relationships, tagColor = AccentGold, onTagClick = onTagClick)
                }
                if (meta.characters.isNotEmpty()) {
                    FramelessClickableTagGroup(label = "CHARACTERS", tags = meta.characters, tagColor = Color(0xFF6EE7B7), onTagClick = onTagClick)
                }
                if (meta.freeformTags.isNotEmpty()) {
                    val shownTags = if (expandAllFreeform) meta.freeformTags else meta.freeformTags.take(10)
                    FramelessClickableTagGroup(
                        label = "TAGS",
                        tags = shownTags,
                        tagColor = TextSecondary,
                        trailingActionLabel = if (meta.freeformTags.size > 10) {
                            if (expandAllFreeform) "Show less" else "+${meta.freeformTags.size - 10} more"
                        } else null,
                        onTrailingActionClick = onToggleExpandFreeform,
                        onTagClick = onTagClick
                    )
                }
            }
        }
    }
}

@Composable
internal fun FanficSourcesTabContent(
    mirrorList: List<FanficSourceLink>,
    isCheckingUpdates: Boolean,
    onShowAddMirror: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onOpenChapterInWebView: (String, FanficSite, FanficChapterEntity?) -> Unit,
    onRemoveMirror: (FanficSourceLink) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Primary & Linked Mirror URLs",
                color = TextSecondary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "+ Link Mirror",
                    color = AccentGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onShowAddMirror)
                )
                if (mirrorList.isNotEmpty()) {
                    Text(
                        text = if (isCheckingUpdates) "Checking..." else "\u21BB Check All",
                        color = AccentJade,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(enabled = !isCheckingUpdates, onClick = onCheckUpdates)
                    )
                }
            }
        }

        if (mirrorList.isEmpty()) {
            Text(
                text = "No source URL linked yet. Tap '+ Link Mirror' above to attach AO3, FF.net, SpaceBattles, Sufficient Velocity, or QQ.",
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            mirrorList.forEach { link ->
                val linkSite = FanficSite.fromCode(link.site)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenExternalUrl(link.url) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(linkSite.accentHex))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = linkSite.shortBadge,
                            color = Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = link.url,
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sub = listOfNotNull(
                            if (link.isPrimary) "Primary Source" else "Mirror",
                            link.lastChapterCount?.let { "$it ch" },
                            link.lastUpdatedLabel?.takeIf { it.isNotBlank() }
                        ).joinToString(" \u00B7 ")
                        Text(sub, color = TextSecondary, fontSize = 10.5.sp)
                    }
                    Text(
                        text = "WebView",
                        color = AccentGold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(AccentGold.copy(alpha = 0.14f))
                            .clickable { onOpenChapterInWebView(link.url, linkSite, null) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    IconButton(
                        onClick = { onOpenExternalUrl(link.url) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open in External Browser",
                            tint = TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    if (!link.isPrimary) {
                        IconButton(
                            onClick = { onRemoveMirror(link) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Remove Mirror",
                                tint = TextMuted,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.05f), thickness = 0.5.dp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FramelessClickableTagGroup(
    label: String,
    tags: List<String>,
    tagColor: Color,
    trailingActionLabel: String? = null,
    onTrailingActionClick: (() -> Unit)? = null,
    onTagClick: (String) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = "$label:",
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = TextMuted,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(end = 2.dp, top = 1.dp)
        )
        tags.forEachIndexed { idx, tag ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tag,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tagColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onTagClick(tag) }
                        .padding(horizontal = 2.dp)
                )
                if (idx < tags.lastIndex) {
                    Text(
                        text = " \u00B7 ",
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                }
            }
        }
        if (trailingActionLabel != null && onTrailingActionClick != null) {
            Text(
                text = trailingActionLabel,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .clickable(onClick = onTrailingActionClick)
            )
        }
    }
}

internal fun formatCompactFanficCount(count: Int): String = when {
    count >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", count / 1_000_000.0).replace(".0M", "M")
    count >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", count / 1_000.0).replace(".0K", "K")
    else -> count.toString()
}
