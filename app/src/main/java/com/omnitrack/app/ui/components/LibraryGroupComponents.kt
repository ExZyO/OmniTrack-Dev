package com.omnitrack.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.LibraryGroupCardStyle
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@Immutable
data class LibraryGroupPreviewItem(
    val coverUrl: String? = null,
    val title: String,
    val author: String? = null,
    val mediaType: MediaType = MediaType.BOOK,
    val isCustomEntry: Boolean = false,
    val localEpubUri: String? = null,
    val platform: String? = null,
    val fanficFandom: String? = null,
    val fanficSiteCode: String? = null,
    val fanficRating: String? = null,
    val fanficWordCount: Int? = null,
    val fanficIsCrossover: Boolean = false
)

@Immutable
data class LibraryGroupCardModel(
    val groupId: Long,
    val name: String,
    val itemCount: Int,
    val previewCoverUrls: List<String> = emptyList(),
    val updatedAtMs: Long,
    val previewItems: List<LibraryGroupPreviewItem> = emptyList(),
    val isPinned: Boolean = false
)

@Composable
private fun GroupPreviewCoverTile(
    item: LibraryGroupPreviewItem?,
    fallbackUrl: String? = null,
    mini: Boolean,
    modifier: Modifier = Modifier
) {
    val primaryCover = item?.coverUrl?.takeIf { it.isNotBlank() } ?: fallbackUrl?.takeIf { it.isNotBlank() }
    val secondaryFallback = fallbackUrl?.takeIf { it.isNotBlank() && it != primaryCover }
    var primaryFailed by remember(primaryCover) { mutableStateOf(false) }
    val rawCover = if (!primaryFailed) primaryCover else secondaryFallback
    val coilModel = remember(rawCover) {
        ArtworkModelResolver.toCoilModel(rawCover, preferGridThumbnail = true)
    }
    val thumbSizePx = if (mini) 220 else 360
    val thumbRequest = rememberBoundedArtworkRequest(
        model = coilModel,
        widthPx = thumbSizePx,
        heightPx = (thumbSizePx * 1.45f).toInt(),
        scale = coil3.size.Scale.FILL,
        crossfade = false
    )
    var loadFailed by remember(coilModel) { mutableStateOf(false) }

    if (thumbRequest != null && !loadFailed) {
        AsyncImage(
            model = thumbRequest,
            contentDescription = item?.title,
            contentScale = ContentScale.Crop,
            onError = {
                if (!primaryFailed && secondaryFallback != null) primaryFailed = true
                else loadFailed = true
            },
            modifier = modifier.fillMaxSize()
        )
    } else if (item != null) {
        if (item.mediaType == MediaType.FANFICTION) {
            FanficTypographicCover(
                title = item.title,
                author = item.author,
                primaryFandom = item.fanficFandom,
                sourceSite = item.fanficSiteCode,
                ratingCode = item.fanficRating,
                wordCount = item.fanficWordCount,
                isCrossover = item.fanficIsCrossover,
                compact = true,
                modifier = modifier.fillMaxSize()
            )
        } else {
            EditorialTypographicCover(
                title = item.title,
                author = item.author,
                badgeLabel = resolveEditorialCoverBadge(
                    mediaType = item.mediaType,
                    isCustomEntry = item.isCustomEntry,
                    localEpubUri = item.localEpubUri,
                    platform = item.platform
                ),
                footerLabel = item.mediaType.displayName,
                compact = true,
                mini = mini,
                modifier = modifier.fillMaxSize()
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryGroupGridCard(
    group: LibraryGroupCardModel,
    style: LibraryGroupCardStyle,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    modifier: Modifier = Modifier
) {
    val items = group.previewItems.take(4)
    val covers = group.previewCoverUrls.take(4)
    val selectedBorderMod = if (isSelectionMode && isSelected) {
        Modifier.border(2.dp, AccentGold, RoundedCornerShape(10.dp))
    } else Modifier
    Column(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
        when (style) {
            LibraryGroupCardStyle.STACK_PEEK -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 7.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(topStart = 7.dp, topEnd = 7.dp))
                            .background(Color.White.copy(alpha = 0.24f))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(DarkSurfaceCard)
                            .then(selectedBorderMod)
                    ) {
                        val leadItem = items.firstOrNull()
                        val leadUrl = covers.firstOrNull()
                        if (leadItem != null || !leadUrl.isNullOrBlank()) {
                            GroupPreviewCoverTile(
                                item = leadItem,
                                fallbackUrl = leadUrl,
                                mini = false
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        GroupCountCornerBadge(
                            count = group.itemCount,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp)
                        )
                    }
                }
            }

            LibraryGroupCardStyle.SPLIT_SHOWCASE -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurfaceCard)
                        .then(selectedBorderMod)
                        .padding(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1.45f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(7.dp))
                                .background(DarkSurfaceElevated)
                        ) {
                            GroupPreviewCoverTile(
                                item = items.getOrNull(0),
                                fallbackUrl = covers.getOrNull(0),
                                mini = true
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(DarkSurfaceElevated)
                            ) {
                                GroupPreviewCoverTile(
                                    item = items.getOrNull(1) ?: items.getOrNull(0),
                                    fallbackUrl = covers.getOrNull(1) ?: covers.getOrNull(0),
                                    mini = true
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(DarkSurfaceElevated)
                            ) {
                                GroupPreviewCoverTile(
                                    item = items.getOrNull(2) ?: items.getOrNull(1),
                                    fallbackUrl = covers.getOrNull(2) ?: covers.getOrNull(1),
                                    mini = true
                                )
                            }
                        }
                    }
                    GroupCountCornerBadge(
                        count = group.itemCount,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                    )
                }
            }

            LibraryGroupCardStyle.BENTO_GRID -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurfaceCard)
                        .then(selectedBorderMod)
                        .padding(3.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        for (rowIdx in 0..1) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                for (colIdx in 0..1) {
                                    val idx = rowIdx * 2 + colIdx
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(DarkSurfaceElevated)
                                    ) {
                                        GroupPreviewCoverTile(
                                            item = items.getOrNull(idx),
                                            fallbackUrl = covers.getOrNull(idx),
                                            mini = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                    GroupCountCornerBadge(
                        count = group.itemCount,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                    )
                }
            }
        }
        if (group.isPinned) {
            Box(
                modifier = Modifier
                    .align(if (isSelectionMode) Alignment.BottomEnd else Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(AmoledBlack.copy(alpha = 0.84f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PushPin,
                    contentDescription = "Pinned",
                    tint = AccentGold,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        if (isSelectionMode) {
            MultiSelectCheckBadge(
                selected = isSelected,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            )
        }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = group.name,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 15.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryGroupListRow(
    group: LibraryGroupCardModel,
    style: LibraryGroupCardStyle,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    modifier: Modifier = Modifier
) {
    val items = group.previewItems.take(4)
    val covers = group.previewCoverUrls.take(4)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isSelectionMode && isSelected) Modifier.background(AccentGold.copy(alpha = 0.10f), RoundedCornerShape(8.dp))
                else Modifier
            )
            .drawBehind {
                drawLine(
                    color = Color.White.copy(alpha = 0.08f),
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    strokeWidth = 0.6.dp.toPx()
                )
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(64.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .background(DarkSurfaceElevated)
        ) {
            when (style) {
                LibraryGroupCardStyle.BENTO_GRID -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        for (r in 0..1) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                for (c in 0..1) {
                                    val idx = r * 2 + c
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(DarkSurfaceCard)
                                    ) {
                                        GroupPreviewCoverTile(
                                            item = items.getOrNull(idx),
                                            fallbackUrl = covers.getOrNull(idx),
                                            mini = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    val leadItem = items.firstOrNull()
                    val leadUrl = covers.firstOrNull()
                    if (leadItem != null || !leadUrl.isNullOrBlank()) {
                        GroupPreviewCoverTile(
                            item = leadItem,
                            fallbackUrl = leadUrl,
                            mini = true
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (group.isPinned) {
                    Icon(
                        imageVector = Icons.Default.PushPin,
                        contentDescription = "Pinned",
                        tint = AccentGold,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = group.name,
                    color = TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (group.itemCount == 1) "1 entry" else "${group.itemCount} entries",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        if (isSelectionMode) {
            MultiSelectCheckBadge(selected = isSelected)
        } else {
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun GroupCountCornerBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(AmoledBlack.copy(alpha = 0.78f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Folder,
            contentDescription = null,
            tint = AccentGold,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = count.toString(),
            color = AccentGold,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Pure visual selector for the 3 Group Folder styles without generic "Style A / B / C" labels.
 */
@Composable
fun VisualGroupStylePicker(
    selectedStyle: LibraryGroupCardStyle,
    onSelectStyle: (LibraryGroupCardStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LibraryGroupCardStyle.entries.forEach { style ->
            val selected = style == selectedStyle
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) AccentGold.copy(alpha = 0.12f) else DarkSurfaceElevated)
                    .border(
                        width = if (selected) 1.5.dp else 0.75.dp,
                        color = if (selected) AccentGold else Color.White.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelectStyle(style) }
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 2.5f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AmoledBlack.copy(alpha = 0.45f))
                        .padding(6.dp)
                ) {
                    when (style) {
                        LibraryGroupCardStyle.STACK_PEEK -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                        .background(Color.White.copy(alpha = 0.2f))
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 5.dp)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                        .background(Color.White.copy(alpha = 0.35f))
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AccentGold.copy(alpha = if (selected) 0.48f else 0.28f))
                                )
                            }
                        }

                        LibraryGroupCardStyle.SPLIT_SHOWCASE -> {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1.4f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(AccentGold.copy(alpha = if (selected) 0.50f else 0.28f))
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = 0.26f))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = 0.18f))
                                    )
                                }
                            }
                        }

                        LibraryGroupCardStyle.BENTO_GRID -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(AccentGold.copy(alpha = if (selected) 0.50f else 0.28f))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = 0.24f))
                                    )
                                }
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = 0.20f))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color.White.copy(alpha = 0.14f))
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    text = style.title,
                    color = if (selected) AccentGold else TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
