package com.omnitrack.app.ui.screens.detail.components

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.R
import com.omnitrack.app.data.db.entity.EpisodeProgressEntity
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.MediaEpisode
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import com.omnitrack.app.ui.components.CoverGlowBox
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Rich AMOLED Volume / Chapter / Episode Detail Sheet.
 * Supports:
 * - On-demand RanobeDB per-volume details (community rating, official synopsis, JP/EN dates, page counts, ISBN, links)
 * - Personal 1.0–10.0 decimal rating, bookmark star, custom chapter/arc label, and reading/watching notes
 * - Smooth left/right swipe & arrow navigation between adjacent volumes/chapters
 * - In-window rendering + Poweramp pull-down-to-step-back gesture
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VolumeChapterDetailSheet(
    episodes: List<MediaEpisode>,
    initialSeasonNumber: Int,
    initialEpisodeNumber: Int,
    seasonLabel: String,
    fallbackCoverUrl: String?,
    isMangaMode: Boolean,
    isLightNovelVolumeMode: Boolean,
    watchedEpisodes: Set<Pair<Int, Int>>,
    useProgressAsWatchedTruth: Boolean,
    currentTotalProgress: Int?,
    episodeMetaMap: Map<Pair<Int, Int>, EpisodeProgressEntity>,
    ranobeBookDetails: Map<Long, EnrichmentRepository.RanobeDbBookDetail>,
    onRequestRanobeBook: (Long, List<Long>) -> Unit,
    onToggleWatched: (MediaEpisode) -> Unit,
    onMarkPreviousWatched: (MediaEpisode) -> Unit,
    onToggleSeasonWatched: (Int) -> Unit,
    onSaveMetadata: (
        seasonNumber: Int,
        episodeNumber: Int,
        userRating: Float?,
        userNote: String?,
        isBookmarked: Boolean,
        customLabel: String?,
        isNoteSpoiler: Boolean
    ) -> Unit,
    onDismiss: () -> Unit,
    connectedEpisodeRatingTrackers: List<String> = emptyList(),
    onSyncEpisodeRatingNow: ((seasonNumber: Int, episodeNumber: Int, rating: Float?, onResult: (String) -> Unit) -> Unit)? = null,
    onShareCommentToTrakt: ((seasonNumber: Int, episodeNumber: Int, comment: String, spoiler: Boolean, onResult: (String) -> Unit) -> Unit)? = null,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity> = emptyMap(),
    onOpenLocalEpub: ((com.omnitrack.app.data.db.entity.LocalEpubFileEntity) -> Unit)? = null,
    onLinkLocalEpubToVolume: ((Int) -> Unit)? = null,
    presentationSettings: PresentationSettings? = null,
    backdropBitmap: ImageBitmap? = null,
    backdropTargetUrl: String? = null
) {
    if (episodes.isEmpty()) return

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val startIdx = remember(episodes, initialSeasonNumber, initialEpisodeNumber) {
        episodes.indexOfFirst {
            it.seasonNumber == initialSeasonNumber && it.episodeNumber == initialEpisodeNumber
        }.takeIf { it >= 0 } ?: 0
    }
    var currentIndex by remember(episodes, initialSeasonNumber, initialEpisodeNumber) {
        mutableIntStateOf(startIdx)
    }
    val ep = episodes.getOrNull(currentIndex.coerceIn(episodes.indices)) ?: return
    val scrollState = rememberScrollState()

    val currentMeta = episodeMetaMap[ep.seasonNumber to ep.episodeNumber]
    val bookId = ep.ranobeBookId
    val ranobeBook = bookId?.let { ranobeBookDetails[it] }

    var personalRating by remember(ep.seasonNumber, ep.episodeNumber) {
        mutableStateOf(currentMeta?.userRating)
    }
    var hasEditedRating by remember(ep.seasonNumber, ep.episodeNumber) {
        mutableStateOf(false)
    }
    var noteDraft by remember(ep.seasonNumber, ep.episodeNumber) {
        mutableStateOf(currentMeta?.userNote.orEmpty())
    }
    var customLabelDraft by remember(ep.seasonNumber, ep.episodeNumber) {
        mutableStateOf(currentMeta?.customLabel.orEmpty())
    }
    var isBookmarkedState by remember(ep.seasonNumber, ep.episodeNumber) {
        mutableStateOf(currentMeta?.isBookmarked ?: false)
    }
    var isNoteSpoilerState by remember(ep.seasonNumber, ep.episodeNumber) {
        mutableStateOf(currentMeta?.isNoteSpoiler ?: false)
    }
    var noteSavedFeedback by remember(ep.seasonNumber, ep.episodeNumber) { mutableStateOf(false) }

    // Sync if external DB update arrives when user hasn't typed
    LaunchedEffect(currentMeta) {
        if (currentMeta != null) {
            if (!hasEditedRating && personalRating == null && currentMeta.userRating != null) {
                personalRating = currentMeta.userRating
            }
            if (noteDraft.isEmpty() && !currentMeta.userNote.isNullOrEmpty()) noteDraft = currentMeta.userNote
            if (customLabelDraft.isEmpty() && !currentMeta.customLabel.isNullOrEmpty()) customLabelDraft = currentMeta.customLabel
            isBookmarkedState = currentMeta.isBookmarked
            isNoteSpoilerState = currentMeta.isNoteSpoiler
        }
    }

    fun persistCurrentEdits() {
        val trimmedNote = noteDraft.trim().takeIf { it.isNotBlank() }
        val trimmedLabel = customLabelDraft.trim().takeIf { it.isNotBlank() }
        val origNote = currentMeta?.userNote?.trim()?.takeIf { it.isNotBlank() }
        val origLabel = currentMeta?.customLabel?.trim()?.takeIf { it.isNotBlank() }
        val changed = personalRating != currentMeta?.userRating ||
            isBookmarkedState != (currentMeta?.isBookmarked ?: false) ||
            isNoteSpoilerState != (currentMeta?.isNoteSpoiler ?: false) ||
            trimmedNote != origNote ||
            trimmedLabel != origLabel
        if (changed) {
            onSaveMetadata(
                ep.seasonNumber,
                ep.episodeNumber,
                personalRating,
                trimmedNote,
                isBookmarkedState,
                trimmedLabel,
                isNoteSpoilerState
            )
        }
    }

    DisposableEffect(ep.seasonNumber, ep.episodeNumber) {
        onDispose {
            persistCurrentEdits()
        }
    }

    // Request RanobeDB per-book details + rolling ±1 prefetch
    LaunchedEffect(currentIndex, bookId) {
        scrollState.scrollTo(0)
        if (bookId != null && bookId > 0L) {
            val prevBookId = episodes.getOrNull(currentIndex - 1)?.ranobeBookId
            val nextBookId = episodes.getOrNull(currentIndex + 1)?.ranobeBookId
            onRequestRanobeBook(bookId, listOfNotNull(nextBookId, prevBookId))
        }
    }

    val isWatched = if (useProgressAsWatchedTruth) {
        ep.episodeNumber <= (currentTotalProgress ?: 0)
    } else {
        (ep.seasonNumber to ep.episodeNumber) in watchedEpisodes
    }
    val isSeasonWatched = episodes.isNotEmpty() && episodes.all { item ->
        if (useProgressAsWatchedTruth) item.episodeNumber <= (currentTotalProgress ?: 0)
        else (item.seasonNumber to item.episodeNumber) in watchedEpisodes
    }

    InWindowBottomSheet(
        onDismiss = {
            persistCurrentEdits()
            onDismiss()
        },
        isAtTop = { scrollState.value == 0 },
        maxHeightFraction = 0.90f,
        backgroundContent = {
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
        }
    ) {
        val swipeScope = rememberCoroutineScope()
        val swipeDensity = androidx.compose.ui.platform.LocalDensity.current
        val swipeThresholdPx = remember(swipeDensity) { with(swipeDensity) { 56.dp.toPx() } }
        val swipeMaxVisualPx = remember(swipeDensity) { with(swipeDensity) { 64.dp.toPx() } }
        val swipeFlickPx = remember(swipeDensity) { with(swipeDensity) { 500.dp.toPx() } }
        val swipeVisualOffsetX = remember { androidx.compose.animation.core.Animatable(0f) }
        val latestEpisodesSize by androidx.compose.runtime.rememberUpdatedState(episodes.size)
        val latestCurrentIndex by androidx.compose.runtime.rememberUpdatedState(currentIndex)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = swipeVisualOffsetX.value }
                .pointerInput(Unit) {
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    var rawDragX = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            rawDragX = 0f
                        },
                        onDragEnd = {
                            val vx = tracker.calculateVelocity().x
                            val idx = latestCurrentIndex
                            val count = latestEpisodesSize
                            if ((rawDragX < -swipeThresholdPx || (rawDragX < -16f && vx < -swipeFlickPx)) && idx < count - 1) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                persistCurrentEdits()
                                currentIndex = idx + 1
                            } else if ((rawDragX > swipeThresholdPx || (rawDragX > 16f && vx > swipeFlickPx)) && idx > 0) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                persistCurrentEdits()
                                currentIndex = idx - 1
                            }
                            swipeScope.launch {
                                swipeVisualOffsetX.animateTo(
                                    0f,
                                    androidx.compose.animation.core.tween(
                                        200,
                                        easing = androidx.compose.animation.core.FastOutSlowInEasing
                                    )
                                )
                            }
                            rawDragX = 0f
                        },
                        onDragCancel = {
                            swipeScope.launch {
                                swipeVisualOffsetX.animateTo(
                                    0f,
                                    androidx.compose.animation.core.tween(
                                        200,
                                        easing = androidx.compose.animation.core.FastOutSlowInEasing
                                    )
                                )
                            }
                            rawDragX = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            if (!change.isConsumed) {
                                change.consume()
                                rawDragX += dragAmount
                                tracker.addPosition(change.uptimeMillis, androidx.compose.ui.geometry.Offset(rawDragX, 0f))
                                val canGoNext = latestCurrentIndex < latestEpisodesSize - 1
                                val canGoPrev = latestCurrentIndex > 0
                                val damped = when {
                                    rawDragX < 0f && !canGoNext -> rawDragX * 0.18f
                                    rawDragX > 0f && !canGoPrev -> rawDragX * 0.18f
                                    else -> rawDragX * 0.42f
                                }.coerceIn(-swipeMaxVisualPx, swipeMaxVisualPx)
                                swipeScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                    swipeVisualOffsetX.snapTo(damped)
                                }
                            }
                        }
                    )
                }
        ) {
            VolumeSheetTopNavStrip(
                seasonLabel = seasonLabel,
                badgeLabel = when {
                    isLightNovelVolumeMode -> "Volume ${ep.episodeNumber} of ${episodes.size}"
                    isMangaMode -> "Chapter ${ep.episodeNumber} of ${episodes.size}"
                    else -> "S${ep.seasonNumber} E${ep.episodeNumber}"
                },
                canPrev = currentIndex > 0,
                canNext = currentIndex < episodes.size - 1,
                onPrev = {
                    if (currentIndex > 0) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        persistCurrentEdits()
                        currentIndex--
                    }
                },
                onNext = {
                    if (currentIndex < episodes.size - 1) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        persistCurrentEdits()
                        currentIndex++
                    }
                },
                onClose = {
                    persistCurrentEdits()
                    onDismiss()
                }
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                VolumeSheetHeadlineRow(
                    ep = ep,
                    fallbackCoverUrl = fallbackCoverUrl,
                    customLabelDraft = customLabelDraft,
                    ranobeBook = ranobeBook,
                    personalRating = personalRating,
                    isMangaMode = isMangaMode,
                    isLightNovelVolumeMode = isLightNovelVolumeMode
                )

                VolumeSheetQuickActionsAndSynopsis(
                    ep = ep,
                    isMangaMode = isMangaMode,
                    isLightNovelVolumeMode = isLightNovelVolumeMode,
                    isWatched = isWatched,
                    isBookmarkedState = isBookmarkedState,
                    isSeasonWatched = isSeasonWatched,
                    watchedAtMs = currentMeta?.watchedAtMs,
                    ranobeBook = ranobeBook,
                    isFetchingBook = bookId != null && bookId > 0L && ranobeBook == null,
                    matchedVolEpub = localEpubByVolumeNumber[ep.episodeNumber],
                    showEpubRow = onLinkLocalEpubToVolume != null || localEpubByVolumeNumber.isNotEmpty(),
                    onToggleWatched = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleWatched(ep)
                    },
                    onToggleBookmark = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isBookmarkedState = !isBookmarkedState
                        onSaveMetadata(
                            ep.seasonNumber,
                            ep.episodeNumber,
                            personalRating,
                            noteDraft.trim().takeIf { it.isNotBlank() },
                            isBookmarkedState,
                            customLabelDraft.trim().takeIf { it.isNotBlank() },
                            isNoteSpoilerState
                        )
                    },
                    onMarkPreviousWatched = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onMarkPreviousWatched(ep)
                    },
                    onToggleSeasonWatched = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleSeasonWatched(ep.seasonNumber)
                    },
                    onOpenLocalEpub = onOpenLocalEpub,
                    onLinkLocalEpubToVolume = onLinkLocalEpubToVolume
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

                // 4. Exact Matching Clean Organic Rating Control (Unrated, 1.0 – 10.0 in 0.1 steps)
                VolumeChapterRatingSection(
                    itemKey = ep.seasonNumber to ep.episodeNumber,
                    rating = personalRating,
                    onLiveRatingChange = { live ->
                        hasEditedRating = true
                        personalRating = live
                    },
                    onRatingChanged = { committed ->
                        hasEditedRating = true
                        personalRating = committed
                        onSaveMetadata(
                            ep.seasonNumber,
                            ep.episodeNumber,
                            committed,
                            noteDraft.trim().takeIf { it.isNotBlank() },
                            isBookmarkedState,
                            customLabelDraft.trim().takeIf { it.isNotBlank() },
                            isNoteSpoilerState
                        )
                    }
                )

                if (!isMangaMode) {
                    val hasNonHalfDecimal = personalRating != null &&
                        kotlin.math.abs((personalRating!! * 2f) - kotlin.math.round(personalRating!! * 2f)) > 0.01f
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (connectedEpisodeRatingTrackers.isNotEmpty()) {
                                    "Auto-syncs to ${connectedEpisodeRatingTrackers.joinToString(" · ")}"
                                } else {
                                    "Connect Trakt or MDBList in Tracker Accounts to sync episode ratings"
                                },
                                fontSize = 11.5.sp,
                                color = Color.White.copy(alpha = 0.62f),
                                modifier = Modifier.weight(1f)
                            )
                            if (connectedEpisodeRatingTrackers.isNotEmpty() && onSyncEpisodeRatingNow != null && personalRating != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.10f))
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSyncEpisodeRatingNow(
                                                ep.seasonNumber,
                                                ep.episodeNumber,
                                                personalRating
                                            ) { msg ->
                                                android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "Sync Now",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AccentGold
                                    )
                                }
                            }
                        }
                        if (hasNonHalfDecimal && connectedEpisodeRatingTrackers.isNotEmpty()) {
                            Text(
                                text = "MDBList syncs in 0.5 steps; Trakt rounds to whole numbers.",
                                fontSize = 10.5.sp,
                                color = Color.White.copy(alpha = 0.48f)
                            )
                        }
                    }
                }

                // 5. Custom Chapter / Arc Label + Personal Notes / Quotes
                VolumeChapterNotesSection(
                    isMangaMode = isMangaMode,
                    isLightNovelVolumeMode = isLightNovelVolumeMode,
                    customLabelDraft = customLabelDraft,
                    onCustomLabelChange = {
                        customLabelDraft = it
                        noteSavedFeedback = false
                    },
                    isNoteSpoilerState = isNoteSpoilerState,
                    onToggleSpoiler = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isNoteSpoilerState = !isNoteSpoilerState
                        noteSavedFeedback = false
                    },
                    noteSavedFeedback = noteSavedFeedback,
                    onSaveClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        persistCurrentEdits()
                        onSaveMetadata(
                            ep.seasonNumber,
                            ep.episodeNumber,
                            personalRating,
                            noteDraft.trim().takeIf { it.isNotBlank() },
                            isBookmarkedState,
                            customLabelDraft.trim().takeIf { it.isNotBlank() },
                            isNoteSpoilerState
                        )
                        noteSavedFeedback = true
                    },
                    noteDraft = noteDraft,
                    onNoteDraftChange = {
                        noteDraft = it
                        noteSavedFeedback = false
                    },
                    showShareToTrakt = !isMangaMode && onShareCommentToTrakt != null && "Trakt" in connectedEpisodeRatingTrackers,
                    onShareToTrakt = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onShareCommentToTrakt?.invoke(
                            ep.seasonNumber,
                            ep.episodeNumber,
                            noteDraft.trim(),
                            isNoteSpoilerState
                        ) { msg ->
                            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                )

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun VolumeChapterNotesSection(
    isMangaMode: Boolean,
    isLightNovelVolumeMode: Boolean,
    customLabelDraft: String,
    onCustomLabelChange: (String) -> Unit,
    isNoteSpoilerState: Boolean,
    onToggleSpoiler: () -> Unit,
    noteSavedFeedback: Boolean,
    onSaveClick: () -> Unit,
    noteDraft: String,
    onNoteDraftChange: (String) -> Unit,
    showShareToTrakt: Boolean,
    onShareToTrakt: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isMangaMode && !isLightNovelVolumeMode) {
            OutlinedTextField(
                value = customLabelDraft,
                onValueChange = onCustomLabelChange,
                singleLine = true,
                label = { Text("Custom Chapter / Arc Label (Optional)", color = Color.White, fontSize = 12.sp) },
                placeholder = { Text("e.g. Arc 3: Traveler / Gehrman Sparrow", color = Color.White, fontSize = 12.5.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentArctic,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = AccentArctic
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    tint = AccentArctic,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Personal Notes & Quotes",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isNoteSpoilerState) Color(0xFFEF4444).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onToggleSpoiler)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (isNoteSpoilerState) "Spoiler ✓" else "Spoiler",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isNoteSpoilerState) Color(0xFFFCA5A5) else Color.White.copy(alpha = 0.72f)
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (noteSavedFeedback) AccentJade.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.30f))
                        .clickable(onClick = onSaveClick)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (noteSavedFeedback) "Saved ✓" else "Save",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (noteSavedFeedback) AccentJade else Color.White
                    )
                }
            }
        }

        OutlinedTextField(
            value = noteDraft,
            onValueChange = onNoteDraftChange,
            minLines = 3,
            maxLines = 6,
            placeholder = {
                Text(
                    text = "Write thoughts, favorite quotes, plot twists, or cliffhanger notes...",
                    color = Color.White,
                    fontSize = 12.5.sp
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentJade,
                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = AccentJade
            ),
            modifier = Modifier.fillMaxWidth()
        )

        if (showShareToTrakt) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .clickable(enabled = noteDraft.trim().length >= 5, onClick = onShareToTrakt)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (isNoteSpoilerState) "Share to Trakt (Spoiler)" else "Share to Trakt",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (noteDraft.trim().length >= 5) AccentGold else Color.White.copy(alpha = 0.40f)
                    )
                }
            }
        }
    }
}

@Composable
private fun VolumeChapterRatingSection(
    itemKey: Any,
    rating: Float?,
    onLiveRatingChange: (Float?) -> Unit,
    onRatingChanged: (Float?) -> Unit
) {
    // 0.9f = Unrated (< 0.95f), 1.0f..10.0f = 0.1 steps (uniform 90 discrete steps -> zero dead zone)
    var sliderValue by remember(itemKey) {
        mutableFloatStateOf(rating?.coerceIn(1.0f, 10.0f) ?: 0.9f)
    }
    var textInput by remember(itemKey) {
        mutableStateOf(if (rating != null && rating >= 1.0f) String.format(Locale.US, "%.1f", rating) else "")
    }
    var isDraggingSlider by remember(itemKey) { mutableStateOf(false) }

    LaunchedEffect(itemKey, rating) {
        if (!isDraggingSlider) {
            val targetVal = rating?.coerceIn(1.0f, 10.0f) ?: 0.9f
            if (kotlin.math.abs(targetVal - sliderValue) > 0.04f) {
                sliderValue = targetVal
                textInput = if (rating != null && rating >= 1.0f) String.format(Locale.US, "%.1f", rating) else ""
            }
        }
    }

    val isUnrated = sliderValue < 0.95f

    fun updateLocalOnly(newScore: Float) {
        if (newScore < 0.95f) {
            sliderValue = 0.9f
            textInput = ""
            onLiveRatingChange(null)
        } else {
            val clamped = ((newScore.coerceIn(1.0f, 10.0f) * 10f).roundToInt()) / 10f
            sliderValue = clamped
            textInput = String.format(Locale.US, "%.1f", clamped)
            onLiveRatingChange(clamped)
        }
    }

    fun commitScore(newScore: Float) {
        if (newScore < 0.95f) {
            sliderValue = 0.9f
            textInput = ""
            onLiveRatingChange(null)
            onRatingChanged(null)
        } else {
            val clamped = ((newScore.coerceIn(1.0f, 10.0f) * 10f).roundToInt()) / 10f
            sliderValue = clamped
            textInput = String.format(Locale.US, "%.1f", clamped)
            onLiveRatingChange(clamped)
            onRatingChanged(clamped)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Your Rating",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = if (isUnrated) "Unrated · Slide Unrated or 1.0 to 10.0" else "Personal rating (${String.format(Locale.US, "%.1f", sliderValue)} / 10.0)",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.90f)
                )
            }

            if (!isUnrated) {
                Text(
                    text = "Clear",
                    color = Color(0xFFEF4444),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { commitScore(0.9f) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        // 1. Unboxed Hero Score (No outlines, no box: open space typography flanked by circular steppers)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RepeatingHoldButton(
                onStep = {
                    if (!isUnrated) {
                        if (sliderValue <= 1.05f) {
                            commitScore(0.9f)
                        } else {
                            commitScore(sliderValue - 0.1f)
                        }
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                Icon(imageVector = Icons.Default.Remove, contentDescription = "Minus 0.1", tint = Color.White)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = if (isUnrated) Color.White.copy(alpha = 0.45f) else AccentGold,
                    modifier = Modifier.size(26.dp)
                )

                if (isUnrated) {
                    Text(
                        text = "Unrated",
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { commitScore(7.0f) }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                } else {
                    BasicTextField(
                        value = textInput,
                        onValueChange = { input ->
                            textInput = input
                            val parsed = input.toFloatOrNull()
                            if (parsed != null) {
                                if (parsed < 0.95f) {
                                    sliderValue = 0.9f
                                    onLiveRatingChange(null)
                                    onRatingChanged(null)
                                } else {
                                    val clamped = ((parsed.coerceIn(1.0f, 10.0f) * 10f).roundToInt()) / 10f
                                    sliderValue = clamped
                                    onLiveRatingChange(clamped)
                                    onRatingChanged(clamped)
                                }
                            }
                        },
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        cursorBrush = SolidColor(AccentGold),
                        singleLine = true,
                        modifier = Modifier.width(100.dp)
                    )

                    Text(
                        text = "/ 10",
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            RepeatingHoldButton(
                onStep = {
                    if (isUnrated) {
                        commitScore(1.0f)
                    } else {
                        commitScore(sliderValue + 0.1f)
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(AccentGold.copy(alpha = 0.20f))
            ) {
                Icon(imageVector = Icons.Default.Add, contentDescription = "Plus 0.1", tint = AccentGold)
            }
        }

        // 2. Smooth Continuous Slider (0.9 = Unrated, 1.0 to 10.0 in uniform 0.1 steps)
        Column(modifier = Modifier.fillMaxWidth()) {
            Slider(
                value = sliderValue,
                onValueChange = {
                    isDraggingSlider = true
                    updateLocalOnly(it)
                },
                onValueChangeFinished = {
                    isDraggingSlider = false
                    commitScore(sliderValue)
                },
                valueRange = 0.9f..10.0f,
                steps = 90,
                colors = SliderDefaults.colors(
                    thumbColor = if (isUnrated) Color.White.copy(alpha = 0.70f) else Color.White,
                    activeTrackColor = if (isUnrated) Color.White.copy(alpha = 0.18f) else AccentGold,
                    inactiveTrackColor = Color.White.copy(alpha = 0.12f)
                ),
                modifier = Modifier.padding(horizontal = 2.dp)
            )

            // Borderless Scale Labels beneath the slider
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Unrated",
                    fontSize = 11.sp,
                    fontWeight = if (isUnrated) FontWeight.Bold else FontWeight.Medium,
                    color = if (isUnrated) AccentGold else Color.White.copy(alpha = 0.90f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { commitScore(0.9f) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
                Text(
                    text = "1.0",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.90f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { commitScore(1.0f) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
                Text(
                    text = "5.0",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.90f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { commitScore(5.0f) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
                Text(
                    text = "10.0",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.90f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { commitScore(10.0f) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }

        // 3. Clean 6 Borderless Delta Stepper Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val deltas = listOf(-1.0f, -0.5f, -0.1f, 0.1f, 0.5f, 1.0f)
            deltas.forEach { delta ->
                val isPos = delta > 0
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isPos) AccentGold.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.08f))
                        .clickable {
                            if (isUnrated) {
                                if (isPos) commitScore(1.0f + delta)
                            } else {
                                val next = sliderValue + delta
                                if (next < 0.95f) commitScore(0.9f) else commitScore(next)
                            }
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isPos) "+${String.format(Locale.US, "%.1f", delta)}" else String.format(Locale.US, "%.1f", delta),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isPos) AccentGold else Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
