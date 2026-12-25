package com.omnitrack.app.ui.screens.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.omnitrack.app.ui.components.ChapterStepper
import androidx.compose.runtime.DisposableEffect
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.model.parseVndbBbCodeSegments
import com.omnitrack.app.data.enrichment.AwardWinnerEntry
import com.omnitrack.app.ui.components.FormattedRichText
import com.omnitrack.app.ui.screens.detail.components.DetailGameTrackingSection
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary

@Composable
internal fun DetailPreviewAddToLibraryBar(
    onAddToLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onAddToLibrary,
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = AccentGold,
            contentColor = OnAccentColor
        )
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            tint = OnAccentColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Add to Library",
            color = OnAccentColor,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

internal fun findAwardWinnerLibraryMatch(
    library: List<MediaItemEntity>,
    winner: AwardWinnerEntry
): MediaItemEntity? {
    val winnerImdb = winner.imdbId?.trim()?.takeIf { it.isNotBlank() }
    if (winnerImdb != null) {
        library.firstOrNull { it.imdbId?.trim()?.equals(winnerImdb, ignoreCase = true) == true }?.let { return it }
    }
    val winnerTmdb = winner.tmdbId?.takeIf { it > 0L }
    if (winnerTmdb != null) {
        val isWinnerMovie = winner.mediaType == MediaType.MOVIE
        library.firstOrNull {
            it.tmdbId == winnerTmdb && (it.mediaType == MediaType.MOVIE) == isWinnerMovie
        }?.let { return it }
    }
    fun normalizeAwardTitle(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]"), "")
    val normWinnerTitle = normalizeAwardTitle(winner.title)
    if (normWinnerTitle.isBlank()) return null
    library.firstOrNull {
        it.mediaType == winner.mediaType && normalizeAwardTitle(it.title) == normWinnerTitle
    }?.let { return it }
    val winnerYear = winner.year?.toString()
    if (winnerYear != null) {
        library.firstOrNull {
            it.releaseYear == winnerYear && normalizeAwardTitle(it.title) == normWinnerTitle
        }?.let { return it }
    }
    return library.firstOrNull { normalizeAwardTitle(it.title) == normWinnerTitle }
}

@Composable
internal fun DetailSynopsisSection(
    synopsis: String,
    dominantAccent: Color,
    isVisualNovel: Boolean = false,
    vnSpoilerLevel: VnSpoilerLevel = VnSpoilerLevel.MINOR
) {
    val context = LocalContext.current
    var synopsisExpanded by remember { mutableStateOf(false) }
    var canExpandSynopsis by remember { mutableStateOf(false) }
    var revealedSpoilerIndices by remember(synopsis) { mutableStateOf<Set<Int>>(emptySet()) }
    var isSpeaking by remember { mutableStateOf(false) }
    var ttsInstance by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }

    val baseClean = remember(synopsis) {
        synopsis
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""<[^>]*>"""), "")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .replace(Regex("""\s*[\(\[]\s*$"""), "")
            .trim()
    }
    val vnSegments = remember(baseClean, isVisualNovel) {
        if (isVisualNovel) parseVndbBbCodeSegments(baseClean) else emptyList()
    }
    val hasInlineVnSpoilers = remember(vnSegments) { vnSegments.any { it.second } }
    val cleanText = remember(baseClean, vnSegments, hasInlineVnSpoilers, isVisualNovel) {
        when {
            hasInlineVnSpoilers -> vnSegments.filter { !it.second }.joinToString(" ") { it.first.trim() }.trim()
            isVisualNovel -> vnSegments.joinToString("") { it.first }.trim()
            else -> baseClean
        }
    }

    LaunchedEffect(cleanText) {
        if (isSpeaking) {
            ttsInstance?.stop()
            isSpeaking = false
        }
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            ttsInstance?.stop()
            ttsInstance?.shutdown()
            ttsInstance = null
        }
    }

    if (cleanText.isBlank() && !hasInlineVnSpoilers) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp)
            .animateContentSize()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Overview",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )

            // Dartotsu Synopsis SpeakButton
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isSpeaking) dominantAccent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f))
                    .clickable {
                        if (isSpeaking) {
                            ttsInstance?.stop()
                            isSpeaking = false
                        } else {
                            val existing = ttsInstance
                            if (existing != null) {
                                existing.speak(cleanText, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "synopsis_tts")
                                isSpeaking = true
                            } else {
                                isSpeaking = true
                                var createdTts: android.speech.tts.TextToSpeech? = null
                                createdTts = android.speech.tts.TextToSpeech(context) { status ->
                                    if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                                        createdTts?.language = java.util.Locale.ENGLISH
                                        createdTts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                                            override fun onStart(utteranceId: String?) { isSpeaking = true }
                                            override fun onDone(utteranceId: String?) { isSpeaking = false }
                                            @Deprecated("Deprecated in Java")
                                            override fun onError(utteranceId: String?) { isSpeaking = false }
                                        })
                                        createdTts?.speak(cleanText, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "synopsis_tts")
                                    } else {
                                        isSpeaking = false
                                    }
                                }
                                ttsInstance = createdTts
                            }
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (isSpeaking) Icons.Default.StopCircle else Icons.Default.VolumeUp,
                        contentDescription = if (isSpeaking) "Stop reading" else "Read synopsis",
                        tint = if (isSpeaking) dominantAccent else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isSpeaking) "Stop" else "Listen",
                        color = if (isSpeaking) dominantAccent else Color.White.copy(alpha = 0.85f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    enabled = canExpandSynopsis && (!hasInlineVnSpoilers || !synopsisExpanded),
                    onClick = { synopsisExpanded = !synopsisExpanded }
                )
        ) {
            if (isVisualNovel && hasInlineVnSpoilers && synopsisExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vnSegments.forEachIndexed { idx, (segText, isSpoilerSeg) ->
                        if (isSpoilerSeg && vnSpoilerLevel != VnSpoilerLevel.ALL && idx !in revealedSpoilerIndices) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(6.dp))
                                    .clickable { revealedSpoilerIndices = revealedSpoilerIndices + idx }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = "Spoiler — tap to reveal",
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        } else {
                            Text(
                                text = segText.trim(),
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                }
            } else {
                val previewText = if (hasInlineVnSpoilers && cleanText.isBlank()) {
                    "[Contains plot spoiler — tap to expand]"
                } else {
                    cleanText
                }
                FormattedRichText(
                    rawText = previewText,
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    maxLines = if (synopsisExpanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { textLayoutResult ->
                        if (!synopsisExpanded) {
                            canExpandSynopsis = textLayoutResult.hasVisualOverflow ||
                                textLayoutResult.lineCount > 3 ||
                                hasInlineVnSpoilers
                        }
                    }
                )
            }
        }
        if (canExpandSynopsis) {
            Text(
                text = if (synopsisExpanded) "Show less" else "Read more",
                color = dominantAccent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clickable { synopsisExpanded = !synopsisExpanded }
                    .padding(top = 4.dp)
            )
        }
    }
}

@Composable
internal fun DetailProgressSection(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    onUpdateProgress: (Double) -> Unit,
    onUpdatePlaytime: (Double) -> Unit,
    onTogglePlatform: (String) -> Unit,
    onUpdateStatus: (TrackingStatus) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        when (item.mediaType) {
            MediaType.MANGA, MediaType.NOVEL, MediaType.COMIC, MediaType.FANFICTION -> {
                ChapterStepper(
                    unitLabel = item.mediaType.unitLabel,
                    currentProgress = item.currentProgress,
                    totalProgress = item.totalProgress,
                    onProgressChanged = onUpdateProgress
                )
            }

            MediaType.GAME -> {
                // Retired legacy boxed GameProgressCard; rendered by borderless DetailGameTrackingSection
            }

            MediaType.VISUAL_NOVEL -> {
                ChapterStepper(
                    unitLabel = item.mediaType.unitLabel,
                    currentProgress = item.currentProgress,
                    totalProgress = item.totalProgress,
                    onProgressChanged = onUpdateProgress,
                    isDecimal = true,
                    step = 0.5
                )
            }

            MediaType.MOVIE -> {
                val isWatched = item.status == TrackingStatus.COMPLETED
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdateStatus(
                                if (isWatched) TrackingStatus.PLAN_TO_TRACK else TrackingStatus.COMPLETED
                            )
                        }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(if (isWatched) AccentJade else Color(0x22FFFFFF)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isWatched) {
                                Text("✓", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            text = if (isWatched) "Watched" else "Mark as Watched",
                            color = if (isWatched) AccentJade else TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        )
                    }

                    Text(
                        text = if (isWatched) "Completed" else "Plan to Watch",
                        color = if (isWatched) AccentJade else TextMuted,
                        fontSize = 13.sp
                    )
                }
            }

            else -> {}
        }
    }
}

