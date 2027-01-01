package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.R
import com.omnitrack.app.data.db.entity.BookEntryEntity
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.BookEntryType
import com.omnitrack.app.data.model.BookFormat
import com.omnitrack.app.data.model.BookTrackingMode
import com.omnitrack.app.data.model.formatBookDuration
import com.omnitrack.app.data.model.formatEstimatedReadTime
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AccentJade
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

internal fun iconForBookFormat(format: BookFormat): Int? = when (format) {
    BookFormat.HARDCOVER, BookFormat.PAPERBACK, BookFormat.ANNOTATED, BookFormat.BILINGUAL -> R.drawable.ic_book_hardcover
    BookFormat.EBOOK -> R.drawable.ic_book_ebook
    BookFormat.AUDIOBOOK -> R.drawable.ic_book_audiobook
}

internal fun computeBookProgressFraction(
    activeMode: BookTrackingMode,
    currentProgress: Double,
    totalPages: Double?,
    currentAudioMins: Int,
    totalAudioMins: Int?
): Float = when (activeMode) {
    BookTrackingMode.AUDIO_MINUTES -> {
        if (totalAudioMins != null && totalAudioMins > 0) (currentAudioMins.toFloat() / totalAudioMins.toFloat()).coerceIn(0f, 1f) else 0f
    }
    BookTrackingMode.PERCENT -> {
        if (totalPages != null && totalPages > 0.0) (currentProgress / totalPages).toFloat().coerceIn(0f, 1f)
        else (currentProgress / 100.0).toFloat().coerceIn(0f, 1f)
    }
    BookTrackingMode.PAGES -> {
        if (totalPages != null && totalPages > 0.0) (currentProgress / totalPages).toFloat().coerceIn(0f, 1f) else 0f
    }
}

internal fun bookStepOptionsFor(activeMode: BookTrackingMode, activeUnit: String): List<Pair<Int, String>> =
    when (activeMode) {
        BookTrackingMode.AUDIO_MINUTES -> listOf(-15 to "−15m", 15 to "+15m", 60 to "+1h")
        BookTrackingMode.PERCENT -> listOf(-5 to "−5%", 5 to "+5%", 10 to "+10%")
        BookTrackingMode.PAGES -> if (activeUnit == "CHAPTERS" || activeUnit == "VOLUMES") {
            listOf(-1 to "−1", 1 to "+1", 5 to "+5")
        } else {
            listOf(-1 to "−1", 10 to "+10", 25 to "+25")
        }
    }

@Composable
internal fun BookProgressHeroAndBar(
    activeMode: BookTrackingMode,
    activeUnit: String,
    unitLabelSingular: String,
    unitLabelPlural: String,
    unitAbbrev: String,
    currentProgress: Double,
    totalPages: Double?,
    currentAudioMins: Int,
    totalAudioMins: Int?,
    onOpenDialog: () -> Unit,
    onStepProgress: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).clickable(onClick = onOpenDialog)) {
            when (activeMode) {
                BookTrackingMode.AUDIO_MINUTES -> {
                    val curStr = formatBookDuration(currentAudioMins) ?: "0m"
                    val totStr = formatBookDuration(totalAudioMins)
                    Text(text = if (totStr != null) "$curStr / $totStr" else curStr, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                    Text(text = "Tap to edit time listened", fontSize = 11.5.sp, color = TextSecondary)
                }
                BookTrackingMode.PERCENT -> {
                    val pct = if (totalPages != null && totalPages > 0.0) {
                        ((currentProgress / totalPages) * 100.0).roundToInt().coerceIn(0, 100)
                    } else currentProgress.roundToInt().coerceIn(0, 100)
                    Text(
                        text = if (totalPages != null && totalPages > 0.0) "$pct% · ${currentProgress.toInt()} / ${totalPages.toInt()} $unitAbbrev" else "$pct% read",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(text = "Tap to set exact percentage", fontSize = 11.5.sp, color = TextSecondary)
                }
                BookTrackingMode.PAGES -> {
                    val cur = currentProgress.toInt()
                    val tot = totalPages?.toInt()
                    val pctSuffix = if (tot != null && tot > 0) " (${((cur.toDouble() / tot) * 100.0).roundToInt().coerceIn(0, 100)}%)" else ""
                    Text(
                        text = if (tot != null && tot > 0) "$cur / $tot $unitLabelPlural$pctSuffix" else "$cur $unitLabelPlural",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(text = "Tap to enter exact $unitLabelSingular", fontSize = 11.5.sp, color = TextSecondary)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val steps = bookStepOptionsFor(activeMode, activeUnit)
            steps.forEachIndexed { idx, (delta, label) ->
                Text(
                    text = label,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (idx == steps.lastIndex) AccentGold else Color.White.copy(alpha = if (delta < 0) 0.72f else 1f),
                    modifier = Modifier.clickable { onStepProgress(delta) }.padding(vertical = 4.dp, horizontal = 2.dp)
                )
            }
        }
    }

    val fraction = computeBookProgressFraction(activeMode, currentProgress, totalPages, currentAudioMins, totalAudioMins)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.14f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(if (fraction >= 1f) AccentJade else AccentGold)
        )
    }
}

@Composable
internal fun BookSpecsAndFormatStrip(
    bookDetailMeta: BookDetailMeta,
    activeFormat: BookFormat,
    activeMode: BookTrackingMode,
    activeUnit: String = "PAGES",
    unitAbbrev: String = "pg",
    totalPages: Double?,
    totalAudioMins: Int?,
    bookTranslator: String?,
    onUpdateFormat: (BookFormat) -> Unit
) {
    // totalPages is totalProgress in the chosen unit; only estimate read time
    // from it when that unit is pages (else use real page-count metadata).
    val col1Val = formatEstimatedReadTime(
        if (com.omnitrack.app.data.model.normalizeProgressUnit(activeUnit) == "PAGES") totalPages?.toInt() else bookDetailMeta.pageCount
    ) ?: "—"
    val col2Val = when {
        bookDetailMeta.lineCount != null && bookDetailMeta.lineCount > 0 ->
            "${String.format(Locale.US, "%,d", bookDetailMeta.lineCount)} lines"
        totalPages != null && totalPages > 0 -> "${totalPages.toInt()} $unitAbbrev"
        else -> "—"
    }
    val col3Val = when {
        activeFormat == BookFormat.AUDIOBOOK || activeMode == BookTrackingMode.AUDIO_MINUTES -> {
            val narr = bookDetailMeta.audiobookNarrator?.takeIf { it.isNotBlank() }
            val dur = formatBookDuration(totalAudioMins)
            when {
                dur != null && narr != null -> "$dur · $narr"
                dur != null -> dur
                narr != null -> narr
                else -> "—"
            }
        }
        else -> formatBookDuration(totalAudioMins) ?: bookTranslator?.take(16) ?: bookDetailMeta.originalLanguage ?: "—"
    }

    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("EST. READ TIME", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 0.8.sp)
            Spacer(Modifier.height(2.dp))
            Text(col1Val, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.10f)))
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(if (bookDetailMeta.lineCount != null) "VERSE LINES" else "LENGTH", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 0.8.sp)
            Spacer(Modifier.height(2.dp))
            Text(col2Val, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.10f)))
        Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                when {
                    activeFormat == BookFormat.AUDIOBOOK || activeMode == BookTrackingMode.AUDIO_MINUTES -> "AUDIOBOOK"
                    totalAudioMins != null -> "AUDIOBOOK"
                    !bookTranslator.isNullOrBlank() -> "TRANSLATOR"
                    else -> "ORIGIN"
                },
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                letterSpacing = 0.8.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(col3Val, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookFormat.entries.forEach { fmt ->
            val selected = activeFormat == fmt
            val iconRes = iconForBookFormat(fmt)
            Column(
                modifier = Modifier.width(IntrinsicSize.Max).clickable { onUpdateFormat(fmt) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (iconRes != null) {
                        Image(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            colorFilter = ColorFilter.tint(if (selected) Color.White else TextSecondary)
                        )
                    }
                    Text(text = fmt.label, color = if (selected) Color.White else TextSecondary, fontSize = 12.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
                Spacer(modifier = Modifier.height(5.dp))
                Box(modifier = Modifier.fillMaxWidth().height(2.dp).background(if (selected) AccentGold else Color.Transparent))
            }
        }
    }
}

@Composable
internal fun BookPartsChecklistSection(
    entries: List<BookEntryEntity>,
    onShowAddEntry: () -> Unit,
    onOpenEntryDetail: (BookEntryEntity) -> Unit,
    onToggleEntryCompleted: (BookEntryEntity) -> Unit
) {
    HorizontalDivider(thickness = 1.dp, color = Color.White.copy(alpha = 0.08f))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val doneCount = entries.count { it.isCompleted }
        Text(
            text = if (entries.isNotEmpty()) "PARTS, CANTOS & REREADS ($doneCount/${entries.size})" else "PARTS, CANTOS & REREADS",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 1.1.sp
        )
        Row(
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onShowAddEntry).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = AccentGold, modifier = Modifier.size(15.dp))
            Text("Log Entry", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AccentGold)
        }
    }

    entries.forEach { entry ->
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onOpenEntryDetail(entry) }.padding(vertical = 7.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (entry.isCompleted) AccentJade else Color.Transparent)
                    .border(1.5.dp, if (entry.isCompleted) AccentJade else Color.White.copy(alpha = 0.34f), CircleShape)
                    .clickable { onToggleEntryCompleted(entry) },
                contentAlignment = Alignment.Center
            ) {
                if (entry.isCompleted) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = AmoledBlack, modifier = Modifier.size(14.dp))
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = entry.entryName, color = if (entry.isCompleted) Color.White.copy(alpha = 0.68f) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                val metaLine = listOfNotNull(
                    BookEntryType.fromName(entry.entryType).label,
                    entry.pagesOrLines?.takeIf { it > 0 }?.let { "$it pg/ln" },
                    entry.translator?.takeIf { it.isNotBlank() },
                    entry.editionLabel?.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                Text(text = metaLine, color = TextSecondary, fontSize = 11.5.sp, maxLines = 2)
            }

            entry.userRating?.let { r ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(top = 2.dp)) {
                    Icon(Icons.Default.Star, contentDescription = null, tint = AccentGold, modifier = Modifier.size(13.dp))
                    Text(formatSmartRating(r.toDouble()), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                }
            }
        }
    }
}
