package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.crossfade
import coil3.size.Scale
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.ui.components.EditorialTypographicCover
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.rememberBoundedArtworkRequest
import com.omnitrack.app.ui.components.resolveEditorialCoverBadge
import com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.TextPrimary
import kotlinx.collections.immutable.ImmutableList

@Composable
internal fun HomeDashboardTopBar(
    selectedCategory: MediaType,
    categoryMenuExpanded: Boolean,
    visibleFilterTabs: ImmutableList<MediaType>,
    fanfictionEnabled: Boolean,
    hasUpdateAvailable: Boolean,
    onToggleMenu: (Boolean) -> Unit,
    onSelectCategory: (MediaType) -> Unit,
    onOpenUpdate: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenCustomizer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        AmoledBlack.copy(alpha = 0.86f),
                        AmoledBlack.copy(alpha = 0.45f),
                        Color.Transparent
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.48f))
                    .clickable { onToggleMenu(true) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (selectedCategory == MediaType.ALL) "All Media" else selectedCategory.displayName,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Filter Category",
                    tint = AccentGold,
                    modifier = Modifier.size(16.dp)
                )
            }

            DropdownMenu(
                expanded = categoryMenuExpanded,
                onDismissRequest = { onToggleMenu(false) },
                containerColor = AmoledBlack
            ) {
                visibleFilterTabs.filter { fanfictionEnabled || it != MediaType.FANFICTION }.forEach { type ->
                    val selected = type == selectedCategory
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (type == MediaType.ALL) "All Media" else type.displayName,
                                    color = if (selected) AccentGold else TextPrimary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.5.sp
                                )
                            }
                        },
                        onClick = {
                            onSelectCategory(type)
                            onToggleMenu(false)
                        }
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasUpdateAvailable) {
                HeroHeaderIconButton(
                    icon = Icons.Default.SystemUpdate,
                    contentDescription = "App Update Available",
                    tint = AccentGold,
                    onClick = onOpenUpdate
                )
            }
            HeroHeaderIconButton(
                icon = Icons.Default.CalendarMonth,
                contentDescription = "Release Calendar",
                tint = TextPrimary,
                onClick = onOpenCalendar
            )
            HeroHeaderIconButton(
                icon = Icons.Default.Search,
                contentDescription = "Search",
                tint = TextPrimary,
                onClick = onOpenSearch
            )
            HeroHeaderIconButton(
                icon = Icons.Default.Tune,
                contentDescription = "Customize Home Layout",
                tint = AccentGold,
                onClick = onOpenCustomizer
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeDashboardContinueActionSheet(
    sheetTarget: MediaCardSummary,
    onDismiss: () -> Unit,
    onItemClick: (Long) -> Unit,
    onQuickProgress: (MediaCardSummary) -> Unit,
    onMarkCompleted: (MediaCardSummary) -> Unit,
    onSetStatus: (MediaCardSummary, TrackingStatus) -> Unit
) {
    val coverThumb = remember(sheetTarget.customCoverPath, sheetTarget.customBannerPath, sheetTarget.artworkRole, sheetTarget.coverUrl, sheetTarget.bannerUrl) {
        ArtworkModelResolver.toCoilModel(ArtworkModelResolver.preferredCover(sheetTarget), preferGridThumbnail = true)
    }
    val sheetThumbReq = rememberBoundedArtworkRequest(
        model = coverThumb,
        widthPx = 160,
        heightPx = 240,
        scale = Scale.FILL,
        crossfade = false
    )
    ModalBottomSheet(
        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(AmoledBlack)
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(64.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(DarkSurfaceCard)
                ) {
                    if (coverThumb != null) {
                        AsyncImage(
                            model = sheetThumbReq ?: coverThumb,
                            contentDescription = sheetTarget.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (sheetTarget.mediaType == MediaType.FANFICTION) {
                        FanficTypographicCover(
                            title = sheetTarget.title,
                            author = sheetTarget.bookAuthor,
                            primaryFandom = sheetTarget.fanficPrimaryFandom,
                            sourceSite = sheetTarget.fanficSourceSite,
                            ratingCode = sheetTarget.fanficRating,
                            wordCount = sheetTarget.fanficWordCount,
                            isCrossover = sheetTarget.fanficIsCrossover,
                            compact = true,
                            isBlurred = false
                        )
                    } else if (shouldUseEditorialCoverFallback(
                            mediaType = sheetTarget.mediaType,
                            isCustomEntry = sheetTarget.isCustomEntry,
                            localEpubUri = sheetTarget.localEpubUri,
                            platform = sheetTarget.platform
                        )
                    ) {
                        EditorialTypographicCover(
                            title = sheetTarget.title,
                            author = sheetTarget.bookAuthor,
                            badgeLabel = resolveEditorialCoverBadge(
                                mediaType = sheetTarget.mediaType,
                                isCustomEntry = sheetTarget.isCustomEntry,
                                localEpubUri = sheetTarget.localEpubUri,
                                platform = sheetTarget.platform
                            ),
                            footerLabel = sheetTarget.mediaType.displayName,
                            compact = true
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = sheetTarget.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatConciseProgress(sheetTarget).ifBlank { sheetTarget.mediaType.displayName },
                        fontSize = 12.5.sp,
                        color = AccentGold,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            ContinueActionSheetRow(
                icon = Icons.Default.Info,
                label = "Go to Details",
                onClick = {
                    onDismiss()
                    onItemClick(sheetTarget.id)
                }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
            ContinueActionSheetRow(
                icon = Icons.Default.Add,
                label = heroPrimaryCtaLabel(sheetTarget),
                accent = true,
                onClick = {
                    onDismiss()
                    onQuickProgress(sheetTarget)
                }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
            ContinueActionSheetRow(
                icon = Icons.Default.Check,
                label = "Mark Completed",
                onClick = {
                    onDismiss()
                    onMarkCompleted(sheetTarget)
                }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
            ContinueActionSheetRow(
                icon = Icons.Default.Pause,
                label = "Move to On Hold",
                onClick = {
                    onDismiss()
                    onSetStatus(sheetTarget, TrackingStatus.ON_HOLD)
                }
            )
        }
    }
}

@Composable
internal fun HomeDashboardSwipeQueueSheet(
    allMedia: ImmutableList<MediaCardSummary>,
    highlights: HomeDiscoverHighlightsState,
    actions: HomeDashboardActions,
    onDismiss: () -> Unit
) {
    val homeQueue = remember(
        allMedia,
        highlights.top10TodayItems,
        highlights.tasteMatchedItems,
        highlights.curatedRowItems,
        highlights.streamingServiceTitles,
        highlights.skippedSwipeKeys
    ) {
        actions.onBuildSwipeQueue(allMedia)
    }
    SwipeDiscoveryQueueSheet(
        queueItems = homeQueue,
        onAddPlanToWatch = { picked ->
            (actions.onAddFromQueue ?: actions.onAddSearchItem)(picked)
            actions.onSkipSwipeQueueItem(picked)
        },
        onSkip = { skipped -> actions.onSkipSwipeQueueItem(skipped) },
        onUndoSkip = { restored -> actions.onUnskipSwipeQueueItem(restored) },
        promptCategoriesInQueue = highlights.promptCategoriesInQueue,
        promptGroupInQueue = highlights.promptGroupInQueue,
        onTogglePromptCategoriesInQueue = actions.onTogglePromptCategoriesInQueue,
        onTogglePromptGroupInQueue = actions.onTogglePromptGroupInQueue,
        onUndoAdd = { undone -> actions.onUndoAddSwipeQueueItem(undone) },
        onOpenDetails = { picked ->
            val inLib = ArtworkModelResolver.findLibraryMatch(
                library = allMedia,
                mediaType = picked.mediaType,
                anilistId = picked.anilistId,
                malId = picked.malId,
                tmdbId = picked.tmdbId,
                imdbId = picked.imdbId,
                vndbId = picked.vndbId,
                openLibraryId = picked.openLibraryId,
                title = picked.title
            )
            if (inLib != null) actions.onItemClick(inLib.id)
            else actions.onPreviewSearchItem(picked)
        },
        onDismiss = onDismiss
    )
}

@Composable
internal fun ContinueActionSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accent) AccentGold else TextPrimary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (accent) AccentGold else TextPrimary
        )
    }
}

@Composable
internal fun HeroHeaderIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

internal fun heroPrimaryCtaLabel(item: MediaCardSummary): String = when (item.mediaType) {
    MediaType.BOOK -> when (BookTrackingMode.fromName(item.bookTrackingMode)) {
        BookTrackingMode.AUDIO_MINUTES -> "+15m Listen"
        BookTrackingMode.PERCENT -> "+5% Read"
        BookTrackingMode.PAGES -> "+10 Pages"
    }
    MediaType.GAME, MediaType.VISUAL_NOVEL -> "+0.5 Hrs"
    MediaType.MOVIE -> "Mark Watched"
    else -> "+1 ${item.mediaType.unitLabel}"
}

