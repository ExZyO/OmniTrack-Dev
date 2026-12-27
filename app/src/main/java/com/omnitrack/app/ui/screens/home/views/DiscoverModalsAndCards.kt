package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.ui.components.GeminiModelSelectorSection
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.screens.home.DiscoverShelfState
import com.omnitrack.app.ui.screens.home.HomeViewModel
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverModalsHost(
    showModelPickerSheet: Boolean,
    onDismissModelPicker: () -> Unit,
    geminiModel: String,
    customGeminiModel: String,
    useCustomGeminiModel: Boolean,
    onSelectPresetModel: (String) -> Unit,
    onSelectCustomModelMode: () -> Unit,
    onCustomModelChange: (String) -> Unit,
    showSwipeQueueSheet: Boolean,
    onDismissSwipeQueue: () -> Unit,
    homeViewModel: HomeViewModel?,
    prefManager: PreferenceManager,
    allMedia: ImmutableList<MediaCardSummary>,
    top10TodayItems: ImmutableList<SearchResultItem>,
    tasteMatchedItems: ImmutableList<SearchResultItem>,
    curatedRowItems: ImmutableList<SearchResultItem>,
    streamingServiceTitles: ImmutableList<SearchResultItem>,
    discoverShelves: ImmutableMap<String, DiscoverShelfState>,
    skippedSwipeKeys: ImmutableSet<String>,
    onAddFromQueue: (SearchResultItem) -> Unit,
    onItemClick: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    if (showModelPickerSheet) {
        ModalBottomSheet(
            modifier = Modifier.safeSheetInsets(),
            onDismissRequest = onDismissModelPicker,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = AmoledBlack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Search AI Model",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                GeminiModelSelectorSection(
                    geminiModel = geminiModel,
                    customGeminiModel = customGeminiModel,
                    useCustomGeminiModel = useCustomGeminiModel,
                    onSelectPreset = onSelectPresetModel,
                    onSelectCustomMode = onSelectCustomModelMode,
                    onCustomModelChange = onCustomModelChange
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
    if (showSwipeQueueSheet && homeViewModel != null) {
        val queue = remember(
            allMedia,
            top10TodayItems,
            tasteMatchedItems,
            curatedRowItems,
            streamingServiceTitles,
            discoverShelves,
            skippedSwipeKeys
        ) {
            homeViewModel.buildSwipeQueue(allMedia)
        }
        val queuePromptCats by prefManager.promptCategoriesInQueue.collectAsState(
            initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedPromptCategoriesInQueue
        )
        val queuePromptGrps by prefManager.promptGroupInQueue.collectAsState(
            initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedPromptGroupInQueue
        )
        SwipeDiscoveryQueueSheet(
            queueItems = queue,
            onAddPlanToWatch = { picked ->
                onAddFromQueue(picked)
                homeViewModel.skipSwipeQueueItem(picked)
            },
            onSkip = { skipped -> homeViewModel.skipSwipeQueueItem(skipped) },
            onUndoSkip = { restored -> homeViewModel.unskipSwipeQueueItem(restored) },
            onUndoAdd = { undone -> homeViewModel.undoAddSwipeQueueItem(undone) },
            promptCategoriesInQueue = queuePromptCats,
            promptGroupInQueue = queuePromptGrps,
            onTogglePromptCategoriesInQueue = { enabled ->
                scope.launch { prefManager.setPromptCategoriesInQueue(enabled) }
            },
            onTogglePromptGroupInQueue = { enabled ->
                scope.launch { prefManager.setPromptGroupInQueue(enabled) }
            },
            onOpenDetails = { picked ->
                val inLib = findLibraryMatch(allMedia, picked)
                if (inLib != null) {
                    onItemClick(inLib.id)
                } else {
                    EphemeralPreviewHolder.previewItem = picked.toMediaItemEntity()
                    onItemClick(-1L)
                }
            },
            onDismiss = onDismissSwipeQueue
        )
    }
}

@Composable
internal fun DiscoverHeroSkeletonBanner() {
    val pulse = rememberInfiniteTransition(label = "discover_hero_skeleton")
    val alpha by pulse.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_skel_alpha"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(224.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = alpha))
    )
}

@Composable
internal fun DiscoverShelfSkeletonRow(
    title: String,
    isSquare: Boolean,
    onHideShelf: () -> Unit
) {
    val pulse = rememberInfiniteTransition(label = "discover_skeleton")
    val alpha by pulse.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_alpha"
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Icon(
                imageVector = Icons.Default.VisibilityOff,
                contentDescription = "Hide Shelf",
                tint = TextSecondary.copy(alpha = 0.55f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onHideShelf)
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(5) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .width(114.dp)
                            .height(if (isSquare) 114.dp else 171.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = alpha))
                    )
                    Box(
                        modifier = Modifier
                            .width(86.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White.copy(alpha = alpha))
                    )
                }
            }
        }
    }
}

@Composable
internal fun DiscoverCustomEntryCard(
    query: String,
    suggestedType: MediaType,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.04f))
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(AccentGold.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = AccentGold,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (query.isNotBlank()) "Can't find \"$query\"?" else "Create Custom Entry",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Add manually as ${suggestedType.displayName} with custom cover, synopsis & progress",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
            Text(
                text = "Create",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold
            )
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
    }
}
