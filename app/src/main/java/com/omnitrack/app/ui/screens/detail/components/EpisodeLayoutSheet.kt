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
                    MediaType.COMIC.name to "Comics",
                    MediaType.MOVIE.name to "Movies"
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
                                .clip(RoundedCornerShape(999.dp))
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
                                    shape = RoundedCornerShape(999.dp)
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

            // Section 2: Card Size Scaling (buffered draft for smooth drag without per-tick DataStore lag)
            var draftScale by remember(currentScale) { androidx.compose.runtime.mutableFloatStateOf(currentScale) }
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

            // Real-time scaled episode card preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.03f))
                    .border(0.6.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                    .padding(12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                val previewThumbW = (116f * draftScale).dp
                val previewThumbH = (65f * draftScale).dp
                when (currentMode) {
                    EpisodeLayoutMode.LIST -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .width((84f * draftScale).dp)
                                    .height((48f * draftScale).dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(AccentGold.copy(alpha = 0.22f))
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Ep 1 · Sample Episode", color = TextPrimary, fontSize = (12.5f * draftScale).coerceIn(11f, 16f).sp, fontWeight = FontWeight.SemiBold)
                                Text("24m · Preview size ${(draftScale * 100).roundToInt()}%", color = TextSecondary, fontSize = (10.5f * draftScale).coerceIn(9.5f, 13.5f).sp)
                            }
                        }
                    }
                    EpisodeLayoutMode.TEXT_ONLY -> {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth().padding(vertical = (4f * draftScale).dp)) {
                            Text("Chapter 1 · Sample Title", color = TextPrimary, fontSize = (13f * draftScale).coerceIn(11f, 17f).sp, fontWeight = FontWeight.SemiBold)
                            Text("Preview row height · ${(draftScale * 100).roundToInt()}%", color = TextSecondary, fontSize = (10.5f * draftScale).coerceIn(9.5f, 13.5f).sp)
                        }
                    }
                    EpisodeLayoutMode.POSTER_GRID -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(
                                modifier = Modifier
                                    .width((72f * draftScale).dp)
                                    .height((104f * draftScale).dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AccentGold.copy(alpha = 0.22f))
                            )
                            Text("Vol. 1", color = TextPrimary, fontSize = (11f * draftScale).coerceIn(10f, 14f).sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(previewThumbW)
                                    .height(previewThumbH)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AccentGold.copy(alpha = 0.22f))
                            )
                            Text("Ep 1 · Live Preview", color = TextPrimary, fontSize = (11.5f * draftScale).coerceIn(10f, 15f).sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Size presets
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
                    text = "Display season poster artwork rail or compact text pills",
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
