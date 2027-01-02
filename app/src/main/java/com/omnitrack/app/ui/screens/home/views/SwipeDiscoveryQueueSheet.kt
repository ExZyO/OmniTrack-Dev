package com.omnitrack.app.ui.screens.home.views

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed as lazyRowItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.artwork.CoverAutoHealManager
import com.omnitrack.app.data.artwork.toExternalCoverHealRequest
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.enrichment.WatchProvidersAndAwardsClient
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.search.SearchResultItem
import com.omnitrack.app.data.search.StreamingProviderChip
import com.omnitrack.app.ui.components.NuvioRailPosterCard
import com.omnitrack.app.ui.screens.detail.EphemeralPreviewHolder
import com.omnitrack.app.ui.screens.detail.components.WatchRegionPickerSheet
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeDiscoveryQueueSheet(
    queueItems: List<SearchResultItem>,
    onAddPlanToWatch: (SearchResultItem) -> Unit,
    onSkip: (SearchResultItem) -> Unit,
    onOpenDetails: (SearchResultItem) -> Unit,
    onDismiss: () -> Unit,
    onUndoSkip: ((SearchResultItem) -> Unit)? = null,
    onUndoAdd: ((SearchResultItem) -> Unit)? = null,
    promptCategoriesInQueue: Boolean = true,
    promptGroupInQueue: Boolean = true,
    onTogglePromptCategoriesInQueue: ((Boolean) -> Unit)? = null,
    onTogglePromptGroupInQueue: ((Boolean) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thresholdPx = with(density) { 105.dp.toPx() }
    val exitOffsetPx = with(density) { 460.dp.toPx() }
    val historyStack = remember { mutableStateListOf<Pair<SearchResultItem, Boolean>>() }
    var showQueueOptions by remember { mutableStateOf(false) }

    val currentItem = queueItems.firstOrNull()
    val nextItem = queueItems.getOrNull(1)
    val itemKey = currentItem?.let {
        "${it.mediaType.name}_${it.tmdbId}_${it.anilistId}_${it.title.trim().lowercase()}"
    } ?: "empty"

    ModalBottomSheet(

        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "DISCOVERY QUEUE",
                        color = AccentGold,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = if (queueItems.isNotEmpty()) "${queueItems.size} picks matched for you • Swipe left or right" else "Queue caught up",
                        color = TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onTogglePromptCategoriesInQueue != null || onTogglePromptGroupInQueue != null) {
                        IconButton(onClick = { showQueueOptions = !showQueueOptions }) {
                            Icon(
                                imageVector = Icons.Outlined.FilterList,
                                contentDescription = "Queue Options",
                                tint = if (showQueueOptions) com.omnitrack.app.ui.theme.FilterActiveYellow else TextMuted
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showQueueOptions && (onTogglePromptCategoriesInQueue != null || onTogglePromptGroupInQueue != null)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DarkSurfaceElevated)
                        .border(0.7.dp, GlassBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "QUEUE ADD PROMPTS",
                        color = AccentGold,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    if (onTogglePromptCategoriesInQueue != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onTogglePromptCategoriesInQueue(!promptCategoriesInQueue) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Ask for Categories when adding",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            androidx.compose.material3.Switch(
                                checked = promptCategoriesInQueue,
                                onCheckedChange = onTogglePromptCategoriesInQueue
                            )
                        }
                    }
                    if (onTogglePromptGroupInQueue != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onTogglePromptGroupInQueue(!promptGroupInQueue) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Ask for Groups when adding",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            androidx.compose.material3.Switch(
                                checked = promptGroupInQueue,
                                onCheckedChange = onTogglePromptGroupInQueue
                            )
                        }
                    }
                }
            }

            if (currentItem == null) {
                Text(
                    text = "You've reviewed all queued recommendations right now. Browse categories or change region to refresh.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 28.dp)
                )
                if (historyStack.isNotEmpty() && (onUndoSkip != null || onUndoAdd != null)) {
                    OutlinedButton(
                        onClick = {
                            val (lastItem, wasAdded) = historyStack.removeAt(historyStack.lastIndex)
                            if (wasAdded) {
                                onUndoAdd?.invoke(lastItem) ?: onUndoSkip?.invoke(lastItem)
                            } else {
                                onUndoSkip?.invoke(lastItem)
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(0.8.dp, GlassBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = AccentGold, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Undo Last Choice", color = AccentGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                key(itemKey) {
                    val offsetX = remember { Animatable(0f) }
                    var isCommitting by remember { mutableStateOf(false) }

                    fun triggerSwipe(dir: Int) {
                        if (isCommitting) return
                        isCommitting = true
                        scope.launch {
                            try {
                                offsetX.animateTo(
                                    targetValue = if (dir > 0) exitOffsetPx else -exitOffsetPx,
                                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                                )
                                historyStack.add(currentItem to (dir > 0))
                                if (dir > 0) onAddPlanToWatch(currentItem) else onSkip(currentItem)
                            } finally {
                                isCommitting = false
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(376.dp)
                    ) {
                        if (nextItem != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val progress = (abs(offsetX.value) / thresholdPx).coerceIn(0f, 1f)
                                        val s = 0.93f + 0.07f * progress
                                        scaleX = s
                                        scaleY = s
                                        translationY = (1f - progress) * 14.dp.toPx()
                                        alpha = 0.65f + 0.35f * progress
                                    }
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(DarkSurfaceElevated)
                                    .border(0.8.dp, GlassBorder, RoundedCornerShape(10.dp))
                            ) {
                                SwipeQueueDeckCardContent(item = nextItem)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = offsetX.value
                                    rotationZ = (offsetX.value / 28f).coerceIn(-12f, 12f)
                                }
                                .clip(RoundedCornerShape(10.dp))
                                .background(DarkSurfaceElevated)
                                .border(0.8.dp, GlassBorder, RoundedCornerShape(10.dp))
                                .pointerInput(itemKey) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = {
                                            if (isCommitting) return@detectHorizontalDragGestures
                                            when {
                                                offsetX.value > thresholdPx -> triggerSwipe(1)
                                                offsetX.value < -thresholdPx -> triggerSwipe(-1)
                                                else -> scope.launch {
                                                    offsetX.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMediumLow
                                                        )
                                                    )
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            if (!isCommitting) {
                                                scope.launch {
                                                    offsetX.animateTo(
                                                        targetValue = 0f,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMediumLow
                                                        )
                                                    )
                                                }
                                            }
                                        },
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            if (!isCommitting) {
                                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                    offsetX.snapTo(offsetX.value + dragAmount)
                                                }
                                            }
                                        }
                                    )
                                }
                        ) {
                            SwipeQueueDeckCardContent(item = currentItem)

                            val addAlpha = (offsetX.value / thresholdPx).coerceIn(0f, 1f)
                            val skipAlpha = (-offsetX.value / thresholdPx).coerceIn(0f, 1f)

                            if (addAlpha > 0.02f) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(18.dp)
                                        .graphicsLayer {
                                            alpha = addAlpha
                                            rotationZ = -8f
                                        }
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .border(1.8.dp, AccentJade, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "PLAN TO WATCH",
                                        color = AccentJade,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.8.sp
                                    )
                                }
                            }

                            if (skipAlpha > 0.02f) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(18.dp)
                                        .graphicsLayer {
                                            alpha = skipAlpha
                                            rotationZ = 8f
                                        }
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .border(1.8.dp, Color(0xFFEF4444), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "SKIP",
                                        color = Color(0xFFEF4444),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.8.sp
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { triggerSwipe(-1) },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.8.dp, GlassBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(0.85f)
                                .height(44.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Skip",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (onUndoSkip != null || onUndoAdd != null) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        0.8.dp,
                                        if (historyStack.isNotEmpty()) GlassBorder else Color.White.copy(alpha = 0.04f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable(enabled = historyStack.isNotEmpty()) {
                                        if (!isCommitting && historyStack.isNotEmpty()) {
                                            val (lastItem, wasAdded) = historyStack.removeAt(historyStack.lastIndex)
                                            if (wasAdded) {
                                                onUndoAdd?.invoke(lastItem) ?: onUndoSkip?.invoke(lastItem)
                                            } else {
                                                onUndoSkip?.invoke(lastItem)
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = "Undo",
                                    tint = if (historyStack.isNotEmpty()) TextPrimary else TextMuted.copy(alpha = 0.35f),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(0.8.dp, GlassBorder, RoundedCornerShape(8.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenDetails(currentItem)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Info, contentDescription = "Details", tint = TextPrimary, modifier = Modifier.size(17.dp))
                        }
                        Button(
                            onClick = { triggerSwipe(1) },
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = OnAccentColor),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(44.dp)
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Plan to Watch",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeQueueDeckCardContent(item: SearchResultItem) {
    Box(modifier = Modifier.fillMaxSize()) {
        AsyncImage(
            model = item.coverUrl.ifBlank { item.bannerUrl },
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.48f to Color.Black.copy(alpha = 0.55f),
                        1f to Color.Black.copy(alpha = 0.94f)
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = item.mediaType.displayName.uppercase(Locale.US),
                    color = AccentGold,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
                item.releaseYear?.let {
                    Text(text = it, color = TextSecondary, fontSize = 11.5.sp)
                }
                item.communityScore?.let {
                    Text(
                        text = "★ ${String.format(Locale.US, "%.1f", it)}",
                        color = AccentGold,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Text(
                text = item.title,
                color = TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            item.synopsis?.let {
                Text(
                    text = it,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
            }
        }
    }
}
