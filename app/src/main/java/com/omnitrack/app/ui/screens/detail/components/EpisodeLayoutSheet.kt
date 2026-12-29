package com.omnitrack.app.ui.screens.detail.components

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.EpisodeLayoutMode
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.components.EpisodeLayoutWireframe
import com.omnitrack.app.ui.components.SeasonSelectorWireframe
import com.omnitrack.app.ui.components.VisualOptionTile
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpisodeLayoutSheet(
    preferenceManager: PreferenceManager,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val globalMode by preferenceManager.episodeLayoutMode.collectAsState(initial = EpisodeLayoutMode.HORIZONTAL)
    val categoryLayoutModes by preferenceManager.categoryEpisodeLayoutModes.collectAsState(initial = emptyMap())
    var selectedCategoryKey by remember { mutableStateOf<String?>(null) }
    val currentMode = selectedCategoryKey?.let { categoryLayoutModes[it] } ?: globalMode
    val currentScale by preferenceManager.episodeLayoutScale.collectAsState(initial = 1.0f)
    val seasonViewMode by preferenceManager.seasonViewMode.collectAsState(initial = "Posters")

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
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                )
            }

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Episode Layout & Sizing",
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Customize series & anime tracking presentation",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Category scope selector (All Default or per-category override)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "APPLY TO CATEGORY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                    color = AccentGold
                )
                val catOptions = listOf(
                    null to "All (Default)",
                    MediaType.ANIME.name to "Anime",
                    MediaType.SHOW.name to "Shows",
                    MediaType.MANGA.name to "Manga",
                    MediaType.NOVEL.name to "Novels",
                    MediaType.COMIC.name to "Comics"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    catOptions.forEach { (key, label) ->
                        val isSelected = selectedCategoryKey == key
                        val hasCustom = key != null && categoryLayoutModes.containsKey(key)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isSelected) AccentGold.copy(alpha = 0.2f)
                                    else Color.White.copy(alpha = 0.06f)
                                )
                                .border(
                                    width = 0.75.dp,
                                    color = when {
                                        isSelected -> AccentGold
                                        hasCustom -> AccentGold.copy(alpha = 0.55f)
                                        else -> Color.White.copy(alpha = 0.14f)
                                    },
                                    shape = RoundedCornerShape(6.dp)
                                )
                                .clickable { selectedCategoryKey = key }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) AccentGold else TextPrimary
                            )
                            if (hasCustom) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(AccentGold)
                                )
                            }
                        }
                    }
                }
            }

            // Section 1: Episode Layout Mode (2x2 Visual Wireframes)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LAYOUT STYLE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                    color = AccentGold
                )
                val activeCatKey = selectedCategoryKey
                if (activeCatKey != null && categoryLayoutModes.containsKey(activeCatKey)) {
                    Text(
                        text = "Reset to Default",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                scope.launch { preferenceManager.setCategoryEpisodeLayoutMode(activeCatKey, null) }
                            }
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
            }

            val modeEntries = listOf(
                Triple(EpisodeLayoutMode.HORIZONTAL, "Horizontal Carousel", "16:9 widescreen cards"),
                Triple(EpisodeLayoutMode.LIST, "Compact List", "Thumbnail & title rows"),
                Triple(EpisodeLayoutMode.VERTICAL_CARD, "Hero Cards", "Full-width 16:9 stack"),
                Triple(EpisodeLayoutMode.POSTER_GRID, "Poster Grid", "3-column cover grid"),
                Triple(EpisodeLayoutMode.TEXT_ONLY, "Text Checklist", "Clean text-only rows (Books style)")
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                modeEntries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { (mode, title, subtitle) ->
                            VisualOptionTile(
                                title = title,
                                subtitle = subtitle,
                                isSelected = currentMode == mode,
                                modifier = Modifier.weight(1f),
                                previewHeight = 64.dp,
                                onClick = {
                                    scope.launch {
                                        val activeCatKey = selectedCategoryKey
                                        if (activeCatKey == null) {
                                            preferenceManager.updateEpisodeLayoutMode(mode)
                                        } else {
                                            preferenceManager.setCategoryEpisodeLayoutMode(activeCatKey, mode)
                                        }
                                    }
                                }
                            ) {
                                EpisodeLayoutWireframe(mode = mode)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.6.dp
            )

            // Section 2: Live 1:1 Preview + Card Size Scaling (size controls shown only for resizable layouts)
            var draftScale by remember(currentScale) { androidx.compose.runtime.mutableFloatStateOf(currentScale) }
            val supportsCardSizeScaling = currentMode == EpisodeLayoutMode.HORIZONTAL ||
                currentMode == EpisodeLayoutMode.LIST ||
                currentMode == EpisodeLayoutMode.VERTICAL_CARD

            // True 1:1 live preview using the exact same episode card composables as the Details page
            val isNovelPreview = selectedCategoryKey == MediaType.NOVEL.name
            val isMangaPreview = selectedCategoryKey == MediaType.MANGA.name
            var previewWatched by remember { mutableStateOf(false) }
            val sampleEpisodes = remember(isNovelPreview, isMangaPreview) {
                if (isNovelPreview) {
                    listOf(
                        MediaEpisode(1L, 1, 1, "Volume 1: Awakening", "The journey begins beyond the northern wall.", null, "2024-04-12", null, 8.7f),
                        MediaEpisode(2L, 2, 1, "Volume 2: Ashen Crown", "Old alliances fracture as winter closes in.", null, "2024-09-18", null, 8.9f),
                        MediaEpisode(3L, 3, 1, "Volume 3: Starfall", "A reckoning under the eclipse.", null, "2025-02-05", null, 9.1f)
                    )
                } else if (isMangaPreview) {
                    listOf(
                        MediaEpisode(1L, 1, 1, "Chapter 1: First Blade", "A quiet town wakes to an unexpected visitor.", null, "2024-03-10", null, 8.6f),
                        MediaEpisode(2L, 2, 1, "Chapter 2: Crossing", "A vow is sealed at the eastern gate.", null, "2024-03-17", null, 8.8f),
                        MediaEpisode(3L, 3, 1, "Chapter 3: Echoes", "Shadows gather in the valley below.", null, "2024-03-24", null, 8.9f)
                    )
                } else {
                    listOf(
                        MediaEpisode(1L, 1, 1, "Pilot", "An unexpected discovery sets the entire series in motion.", null, "2024-10-04", 46, 8.8f),
                        MediaEpisode(2L, 2, 1, "Second Signal", "The team follows the trail into uncharted territory.", null, "2024-10-11", 44, 8.6f),
                        MediaEpisode(3L, 3, 1, "Point of No Return", "Tensions boil over as a hidden truth surfaces.", null, "2024-10-18", 48, 9.0f)
                    )
                }
            }
            val primarySample = sampleEpisodes.first()

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "LIVE 1:1 PREVIEW",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    color = TextSecondary
                )
                when (currentMode) {
                    EpisodeLayoutMode.HORIZONTAL -> {
                        val cardWidth = if (isNovelPreview) {
                            (146.dp * draftScale).coerceAtLeast(124.dp)
                        } else {
                            (296.dp * draftScale).coerceAtLeast(220.dp)
                        }
                        val cardHeight = if (isNovelPreview) {
                            (214.dp * draftScale).coerceAtLeast(180.dp)
                        } else {
                            (184.dp * draftScale).coerceAtLeast(136.dp)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            sampleEpisodes.take(2).forEachIndexed { idx, ep ->
                                EpisodeHorizontalCard(
                                    episode = ep,
                                    isWatched = if (idx == 0) previewWatched else false,
                                    fallbackImageUrl = null,
                                    cardWidth = cardWidth,
                                    cardHeight = cardHeight,
                                    onToggleWatched = { if (idx == 0) previewWatched = !previewWatched },
                                    onOpenDetail = {},
                                    onLongPress = {},
                                    isMangaMode = isMangaPreview,
                                    isLightNovelVolumeMode = isNovelPreview
                                )
                            }
                        }
                    }
                    EpisodeLayoutMode.LIST -> {
                        val listCardHeight = if (isNovelPreview) {
                            (116.dp * draftScale).coerceAtLeast(98.dp)
                        } else {
                            (120.dp * draftScale).coerceAtLeast(96.dp)
                        }
                        val listImageWidth = if (isNovelPreview) {
                            (78.dp * draftScale).coerceAtLeast(66.dp)
                        } else {
                            (120.dp * draftScale).coerceAtLeast(96.dp)
                        }
                        EpisodeListCardItem(
                            episode = primarySample,
                            isWatched = previewWatched,
                            fallbackImageUrl = null,
                            cardHeight = listCardHeight,
                            imageWidth = listImageWidth,
                            onToggleWatched = { previewWatched = !previewWatched },
                            onOpenDetail = {},
                            onLongPress = {},
                            isMangaMode = isMangaPreview,
                            isLightNovelVolumeMode = isNovelPreview
                        )
                    }
                    EpisodeLayoutMode.VERTICAL_CARD -> {
                        EpisodeVerticalCardItem(
                            episode = primarySample,
                            isWatched = previewWatched,
                            fallbackImageUrl = null,
                            scale = draftScale,
                            onToggleWatched = { previewWatched = !previewWatched },
                            onOpenDetail = {},
                            onLongPress = {},
                            isMangaMode = isMangaPreview,
                            isLightNovelVolumeMode = isNovelPreview
                        )
                    }
                    EpisodeLayoutMode.POSTER_GRID -> {
                        LightNovelVolumePosterRow(
                            rowItems = sampleEpisodes,
                            isEpWatched = { it.id == 1L && previewWatched },
                            fallbackCoverUrl = null,
                            episodeMetaMap = emptyMap(),
                            onToggleWatched = { if (it.id == 1L) previewWatched = !previewWatched },
                            onOpenDetail = {},
                            onLongPress = {}
                        )
                    }
                    EpisodeLayoutMode.TEXT_ONLY -> {
                        EpisodeTextOnlyChecklistRow(
                            episode = primarySample,
                            isWatched = previewWatched,
                            onToggleWatched = { previewWatched = !previewWatched },
                            onOpenDetail = {},
                            onLongPress = {},
                            isMangaMode = isMangaPreview,
                            isLightNovelVolumeMode = isNovelPreview
                        )
                    }
                }
            }

            // Size presets & slider (only for layouts whose card dimensions respond to size scaling)
            if (supportsCardSizeScaling) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "EPISODE CARD SIZE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                        color = AccentGold
                    )
                    Text(
                        text = "${(draftScale * 100).roundToInt()}%",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = AccentGold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "Compact" to 0.85f,
                        "Standard" to 1.0f,
                        "Expanded" to 1.15f,
                        "Large" to 1.30f
                    ).forEach { (label, scaleVal) ->
                        val isSelected = kotlin.math.abs(draftScale - scaleVal) < 0.05f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isSelected) AccentGold.copy(alpha = 0.16f)
                                    else Color.White.copy(alpha = 0.05f)
                                )
                                .clickable {
                                    draftScale = scaleVal
                                    scope.launch { preferenceManager.updateEpisodeLayoutScale(scaleVal) }
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) AccentGold else TextSecondary
                            )
                        }
                    }
                }

                Slider(
                    value = draftScale,
                    onValueChange = { draftScale = it },
                    onValueChangeFinished = {
                        val committed = draftScale.coerceIn(0.80f, 1.35f)
                        scope.launch { preferenceManager.updateEpisodeLayoutScale(committed) }
                    },
                    valueRange = 0.80f..1.35f,
                    colors = SliderDefaults.colors(
                        thumbColor = AccentGold,
                        activeTrackColor = AccentGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                    )
                )
            }

            HorizontalDivider(
                color = Color.White.copy(alpha = 0.08f),
                thickness = 0.6.dp
            )

            // Section 3: Seasons View Mode (2-column Visual Wireframe Picker)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "SEASON SELECTOR DEFAULT",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                    color = AccentGold
                )
                Text(
                    text = "Display season poster artwork rail or compact text chips",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(
                    Triple("Posters", "Poster Rail", "Visual season covers"),
                    Triple("Text", "Compact Chips", "Clean horizontal labels")
                ).forEach { (mode, title, subtitle) ->
                    VisualOptionTile(
                        title = title,
                        subtitle = subtitle,
                        isSelected = seasonViewMode == mode,
                        modifier = Modifier.weight(1f),
                        previewHeight = 58.dp,
                        onClick = {
                            scope.launch { preferenceManager.updateSeasonViewMode(mode) }
                        }
                    ) {
                        SeasonSelectorWireframe(isPosters = (mode == "Posters"))
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
