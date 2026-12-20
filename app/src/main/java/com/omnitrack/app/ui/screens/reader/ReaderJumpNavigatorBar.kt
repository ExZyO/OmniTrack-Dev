package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ReaderJumpMode {
    SEARCH,
    BOOKMARKS,
    HIGHLIGHTS,
    NOTES
}

data class ReaderJumpTarget(
    val chapterIndex: Int,
    val blockIndex: Int,
    val scrollOffsetPx: Int = 0,
    val matchText: String = "",
    val label: String = "",
    val occurrenceInChapter: Int = -1,
    val highlightId: Long = 0L,
    val startOffset: Int = -1,
    val endOffset: Int = -1,
    val bookmarkId: Long = 0L
)

data class ReaderJumpSession(
    val mode: ReaderJumpMode,
    val query: String,
    val targets: List<ReaderJumpTarget>,
    val currentIndex: Int,
    val originChapterIndex: Int,
    val originBlockIndex: Int,
    val originScrollOffsetPx: Int,
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val activeBlockIndex: Int = -1,
    val activeMatchStart: Int = -1,
    val activeMatchEnd: Int = -1
)

/**
 * Persistent OLED bottom navigator bar docked above the reading footer when jumping from
 * Search, Bookmarks, Highlights, or Notes. Dismissed ONLY by tapping X or pressing Back.
 */
@Composable
fun ReaderJumpNavigatorBar(
    session: ReaderJumpSession,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReturnToList: () -> Unit,
    onReturnToOrigin: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val total = session.targets.size
    val displayPos = if (total > 0) "${(session.currentIndex + 1).coerceIn(1, total)} / $total" else "0 / 0"

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xF0121212))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
            .height(44.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Return to origin reading position button (where the user was before jumping)
        IconButton(onClick = onReturnToOrigin, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Undo,
                contentDescription = "Back to where I was",
                tint = Color(0xFFF3E58D),
                modifier = Modifier.size(20.dp)
            )
        }

        // Return to full Search / Bookmarks / Highlights / Notes list (icon only)
        IconButton(onClick = onReturnToList, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = if (session.mode == ReaderJumpMode.SEARCH) {
                    Icons.Filled.Search
                } else {
                    Icons.AutoMirrored.Filled.FormatListBulleted
                },
                contentDescription = "Return to list",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        // Prev / Counter / Next stepper
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onPrevious,
                enabled = total > 1,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = "Previous",
                    tint = if (total > 1) Color.White else Color.White.copy(alpha = 0.3f),
                    modifier = Modifier.size(22.dp)
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = total > 0) { onReturnToList() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = displayPos,
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            IconButton(
                onClick = onNext,
                enabled = total > 1,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Next",
                    tint = if (total > 1) Color.White else Color.White.copy(alpha = 0.3f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Close (X) button
        IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Close navigator",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
