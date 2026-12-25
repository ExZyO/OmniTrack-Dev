package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.ImageBitmap
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import com.omnitrack.app.ui.components.CoverGlowBox
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.UserMediaListItem
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextSecondary

/**
 * Full Browsable User Media List Sheet (Anime & Manga List Parity)
 */
@Composable
fun UserMediaListOverlay(
    userId: Int,
    username: String,
    isAnime: Boolean,
    presentationSettings: PresentationSettings? = null,
    backdropBitmap: ImageBitmap? = null,
    backdropTargetUrl: String? = null,
    enrichmentRepository: EnrichmentRepository = remember { EnrichmentRepository() },
    onBack: () -> Unit,
    onOpenMediaPreview: ((RecommendationItem) -> Unit)?
) {
    val listState = rememberSaveable(isAnime, userId, saver = LazyListState.Saver) {
        LazyListState()
    }
    InWindowBottomSheet(
        onDismiss = onBack,
        isAtTop = { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 },
        showDragHandle = false,
        maxHeightFraction = 0.92f
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (presentationSettings?.fallbackBackgroundStyle) {
                FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                    ArtworkBackdrop(
                        image = backdropBitmap,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                FallbackBackgroundStyle.DOMINANT_COLOR -> {
                    CoverGlowBox(
                        imageUrl = backdropTargetUrl,
                        modifier = Modifier.fillMaxSize()
                    ) {}
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                else -> {
                    Box(modifier = Modifier.fillMaxSize().background(AmoledBlack))
                }
            }
            UserMediaListSheetView(
                userId = userId,
                username = username,
                isAnime = isAnime,
                enrichmentRepository = enrichmentRepository,
                listState = listState,
                onBack = onBack,
                onOpenMediaPreview = onOpenMediaPreview
            )
        }
    }
}

@Composable
internal fun UserMediaListSheetView(
    userId: Int,
    username: String,
    isAnime: Boolean,
    enrichmentRepository: EnrichmentRepository,
    onBack: () -> Unit,
    onOpenMediaPreview: ((RecommendationItem) -> Unit)?,
    listState: LazyListState = rememberSaveable(isAnime, userId, saver = LazyListState.Saver) {
        LazyListState()
    }
) {
    val context = LocalContext.current
    var mediaList by remember { mutableStateOf<List<UserMediaListItem>?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedStatusFilter by rememberSaveable { mutableStateOf("ALL") }
    var sortOrder by rememberSaveable { mutableStateOf("SCORE") } // SCORE, TITLE, PROGRESS
    var isReverseSort by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(userId, isAnime) {
        isLoading = true
        mediaList = enrichmentRepository.fetchUserMediaList(userId, isAnime)
        isLoading = false
    }

    val filteredList = remember(mediaList, searchQuery, selectedStatusFilter, sortOrder, isReverseSort) {
        var result = mediaList.orEmpty()
        if (selectedStatusFilter != "ALL") {
            result = result.filter { it.status.equals(selectedStatusFilter, ignoreCase = true) }
        }
        if (searchQuery.isNotBlank()) {
            result = result.filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
        }
        result = when (sortOrder) {
            "TITLE" -> result.sortedBy { it.title }
            "PROGRESS" -> result.sortedByDescending { it.progress }
            else -> result.sortedByDescending { it.score }
        }
        if (isReverseSort) result.reversed() else result
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top Bar: Back, Title, Random Entry Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Column {
                    Text(
                        text = if (isAnime) "Anime List" else "Manga List",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "@$username • ${filteredList.size} entries",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.5.sp
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Prominent Random Entry Pill Button
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AccentGold.copy(alpha = 0.15f))
                        .border(1.dp, AccentGold.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .clickable {
                            if (filteredList.isNotEmpty()) {
                                val randomItem = filteredList.random()
                                onOpenMediaPreview?.invoke(
                                    RecommendationItem(
                                        title = randomItem.title,
                                        coverUrl = randomItem.coverUrl,
                                        mediaType = randomItem.mediaType,
                                        anilistId = randomItem.mediaId
                                    )
                                )
                            }
                        }
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "Random",
                            tint = AccentGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Random",
                            color = AccentGold,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Reverse Order Toggle Button
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isReverseSort) AccentGold.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f))
                        .border(1.dp, if (isReverseSort) AccentGold else Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                        .clickable { isReverseSort = !isReverseSort }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Sort,
                            contentDescription = "Reverse Order",
                            tint = if (isReverseSort) AccentGold else Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isReverseSort) "Desc" else "Asc",
                            color = if (isReverseSort) AccentGold else Color.White.copy(alpha = 0.75f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Search Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
            BasicTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                cursorBrush = SolidColor(AccentGold),
                singleLine = true,
                modifier = Modifier.weight(1f),
                decorationBox = { innerTextField ->
                    if (searchQuery.isEmpty()) {
                        Text("Search title in list...", color = TextMuted, fontSize = 13.sp)
                    }
                    innerTextField()
                }
            )
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(20.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted, modifier = Modifier.size(14.dp))
                }
            }
        }

        // Status Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val statusOptions = if (isAnime) {
                listOf("ALL" to "All", "CURRENT" to "Watching", "COMPLETED" to "Completed", "PAUSED" to "Paused", "DROPPED" to "Dropped", "PLANNING" to "Planning")
            } else {
                listOf("ALL" to "All", "CURRENT" to "Reading", "COMPLETED" to "Completed", "PAUSED" to "Paused", "DROPPED" to "Dropped", "PLANNING" to "Planning")
            }

            statusOptions.forEach { (key, label) ->
                val isSelected = selectedStatusFilter == key
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isSelected) AccentGold else Color.White.copy(alpha = 0.06f))
                        .border(1.dp, if (isSelected) AccentGold else Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .clickable { selectedStatusFilter = key }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) AmoledBlack else TextSecondary,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = AccentGold, modifier = Modifier.size(32.dp))
            }
        } else if (filteredList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text("No entries found", color = TextMuted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(filteredList, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenMediaPreview?.invoke(
                                    RecommendationItem(
                                        title = item.title,
                                        coverUrl = item.coverUrl,
                                        mediaType = item.mediaType,
                                        anilistId = item.mediaId
                                    )
                                )
                            }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(item.coverUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = item.title,
                            modifier = Modifier
                                .width(46.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(6.dp)),
                            contentScale = ContentScale.Crop
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Status Pill
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = item.status,
                                        color = AccentGold,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                // Progress
                                val progressText = if (item.totalProgress != null && item.totalProgress > 0) {
                                    "${item.progress}/${item.totalProgress}"
                                } else {
                                    "${item.progress} eps"
                                }
                                Text(
                                    text = progressText,
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 11.5.sp
                                )

                                if (item.score > 0f) {
                                    Text(
                                        text = "★ ${item.score}",
                                        color = AccentGold,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
