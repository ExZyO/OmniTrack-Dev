package com.omnitrack.app.ui.screens.reader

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Full-screen Book Information screen with Details-style cinematic blurred cover backdrop
 * and frameless pure-black rows (no pill stat boxes, crisp white foregrounds).
 */
@Composable
fun ReaderBookInfoScreen(
    session: EpubBookSession,
    bookIndex: EpubBookIndex?,
    currentChapterIndex: Int,
    currentChapterTitle: String,
    overallPercent: Float,
    sessions: List<ReaderSessionEntity>,
    userRatingOutOf10: Float?,
    isFavorite: Boolean,
    hasLinkedMediaEntry: Boolean,
    onSetRatingOutOf10: (Float?) -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenDetailsPage: (() -> Unit)?,
    onDismiss: () -> Unit,
    totalWordsReadAllBooks: Long = 0L,
    coverModelOverride: String? = null
) {
    val numFmt = NumberFormat.getIntegerInstance(Locale.US)
    val totalWords = bookIndex?.totalWords ?: 0
    val totalChars = bookIndex?.totalChars ?: 0
    val totalPages = max(1, (totalWords / 250.0).roundToInt())
    val currentPage = (totalPages * overallPercent.coerceIn(0f, 1f)).roundToInt().coerceIn(1, totalPages)

    val totalDurationSec = sessions.sumOf { it.durationSeconds.toLong() }
    val totalHours = totalDurationSec / 3600.0
    val weightedWpm = if (totalDurationSec > 0L) {
        val totalWordsRead = sessions.sumOf { it.wordsRead.toLong() }
        ((totalWordsRead * 60.0) / totalDurationSec).roundToInt().coerceIn(120, 1200)
    } else {
        280
    }

    val currentChapterWords = bookIndex?.chapterWordCounts?.getOrNull(currentChapterIndex) ?: 1800
    val minsLeftInChapter = max(1, (currentChapterWords / weightedWpm.toDouble()).roundToInt())
    val wordsReadInBook = (overallPercent.coerceIn(0f, 1f) * totalWords).roundToInt().coerceIn(0, totalWords)
    val wordsLeftInBook = (totalWords - wordsReadInBook).coerceAtLeast(0)
    val effectiveAllBooksWords = maxOf(totalWordsReadAllBooks, sessions.sumOf { it.wordsRead.toLong() })
    val totalMinsLeftInBook = max(0, (wordsLeftInBook / weightedWpm.toDouble()).roundToInt())
    val hoursLeftInBook = totalMinsLeftInBook / 60
    val remMinsLeftInBook = totalMinsLeftInBook % 60

    val filledStars = ((userRatingOutOf10 ?: 0f) / 2f).roundToInt().coerceIn(0, 5)
    val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)

    ReaderCinematicBackdrop(coverModel = coverModelOverride ?: session.coverPath) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding().displayCutoutPadding()
                .navigationBarsPadding()
        ) {
            // Header bar with Back, Title, and 5-star rating bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Book information",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    for (star in 1..5) {
                        val selected = star <= filledStars
                        Icon(
                            imageVector = if (selected) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = "Rate $star stars",
                            tint = Color.White,
                            modifier = Modifier
                                .size(24.dp)
                                .clickable {
                                    if (filledStars == star) {
                                        onSetRatingOutOf10(null)
                                    } else {
                                        onSetRatingOutOf10(star * 2f)
                                    }
                                }
                                .padding(2.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Cover + Title + Author + Synopsis
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            val coverExists by androidx.compose.runtime.produceState(
                                initialValue = false,
                                session.coverPath
                            ) {
                                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    val p = session.coverPath
                                    !p.isNullOrBlank() && File(p).exists()
                                }
                            }
                            if (coverExists && !session.coverPath.isNullOrBlank()) {
                                AsyncImage(
                                    model = File(session.coverPath),
                                    contentDescription = session.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(86.dp)
                                        .height(124.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = session.title,
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!session.author.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = session.author,
                                        color = Color.White.copy(alpha = 0.85f),
                                        fontSize = 14.sp
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "${(overallPercent * 100f).roundToInt()}% read · ${session.chapters.size} chapters",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 13.sp
                                )
                            }
                        }

                        if (!session.synopsis.isNullOrBlank()) {
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = session.synopsis,
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 14.sp,
                                lineHeight = 20.sp
                            )
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                }

                // File & Book Metadata (Frameless rows)
                item {
                    InfoSectionHeader("BOOK & FILE")
                    InfoPlainRow("Filename", session.displayFileName)
                    InfoPlainRow("Location", session.displayLocation)
                    InfoPlainRow("File Size", formatFileSize(session.fileSizeBytes))
                    InfoPlainRow(
                        "Length",
                        if (totalWords > 0) {
                            "${numFmt.format(totalChars)} chars · ${numFmt.format(totalWords)} words"
                        } else {
                            "Indexing…"
                        }
                    )
                    InfoPlainRow(
                        "Structure",
                        "${numFmt.format(totalPages)} pages · ${numFmt.format(session.chapters.size)} chapters"
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                }

                // Reading Progress & Estimates (Frameless rows)
                item {
                    InfoSectionHeader("READING PROGRESS & ESTIMATES")
                    val formattedChapterPos = currentChapterTitle.trim().ifBlank {
                        "Chapter ${currentChapterIndex + 1}"
                    }
                    InfoPlainRow(
                        "Current Position",
                        "Page ${numFmt.format(currentPage)} of ${numFmt.format(totalPages)} · $formattedChapterPos"
                    )
                    InfoPlainRow(
                        "Words Read (This Book)",
                        if (totalWords > 0) "${numFmt.format(wordsReadInBook)} words" else "Indexing…"
                    )
                    InfoPlainRow(
                        "Words Left (This Book)",
                        if (totalWords > 0) "${numFmt.format(wordsLeftInBook)} words" else "Indexing…"
                    )
                    InfoPlainRow(
                        "Total Words Read (All Books)",
                        "${numFmt.format(effectiveAllBooksWords)} words"
                    )
                    InfoPlainRow(
                        "Total Reading Hours",
                        String.format(Locale.US, "%.2f hours", totalHours)
                    )
                    InfoPlainRow(
                        "Average Reading Speed",
                        "$weightedWpm words per minute"
                    )
                    InfoPlainRow(
                        "Time Remaining (Chapter)",
                        "$minsLeftInChapter min left"
                    )
                    InfoPlainRow(
                        "Time Remaining (Book)",
                        if (totalWords > 0) "${hoursLeftInBook}h ${remMinsLeftInBook}m left" else "Calculating…"
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                }

                // Daily Reading History
                item {
                    InfoSectionHeader("DAILY READING HISTORY (${sessions.size} SESSIONS)")
                }
                if (sessions.isEmpty()) {
                    item {
                        Text(
                            text = "No reading sessions logged yet. Keep reading to track your daily speed and progress.",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                        )
                    }
                } else {
                    items(sessions.take(60), key = { it.id }) { s ->
                        val mins = s.durationSeconds / 60
                        val secs = s.durationSeconds % 60
                        val durStr = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                        val pctStr = String.format(Locale.US, "%.1f%%", s.progressPercent)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = dateFmt.format(Date(s.dateEpochDay * 86_400_000L)),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "$durStr · ${s.avgWpm} w/m",
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 12.sp
                                )
                            }
                            Text(
                                text = pctStr,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        HorizontalDivider(
                            color = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.padding(horizontal = 18.dp)
                        )
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            // Footer actions: OPEN ENTRY | FAVORITE | OK
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (hasLinkedMediaEntry && onOpenDetailsPage != null) {
                    Text(
                        text = "OPEN ENTRY",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenDetailsPage() }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onToggleFavorite() }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = "Favorite",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isFavorite) "FAVORITED" else "FAVORITE",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Text(
                        text = "OK",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onDismiss() }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoSectionHeader(title: String) {
    Text(
        text = title,
        color = Color.White.copy(alpha = 0.78f),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 6.dp)
    )
}

@Composable
private fun InfoPlainRow(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 12.sp
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "Unknown"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
