package com.omnitrack.app.ui.screens.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ReaderPositionJumpPoint(
    val timestampMs: Long,
    val chapterIndex: Int,
    val blockIndex: Int,
    val scrollOffsetPx: Int,
    val pageRatioLabel: String,
    val snippet: String,
    val locatorJson: String? = null
)

/**
 * Dark semi-transparent modal popup shown when pressing Back after jumping around in a book
 * (e.g., via footnotes, TOC, search, bookmarks, or progress scrubber):
 * - High-opacity dark card (~95% black) with thin dark-gray border
 * - Single-line rows: 24-hour timestamp | indigo page/total ratio | white text preview
 * - Bottom divider with left-aligned crisp white Exit button.
 */
@Composable
fun ReaderPositionHistoryPopup(
    history: List<ReaderPositionJumpPoint>,
    onSelectPosition: (ReaderPositionJumpPoint) -> Unit,
    onExitReader: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    BackHandler { onDismiss() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xF20B0B0B))
                .border(1.dp, Color(0xFF222222), RoundedCornerShape(10.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp)
            ) {
                if (history.isEmpty()) {
                    Text(
                        text = "No jump history yet. Jumping via Contents, Search, Bookmarks, Footnotes, or the progress bar saves your previous spot here so you can jump back anytime.",
                        color = Color(0xFF9E9EA4),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                    )
                }
                history.forEach { entry ->
                    val timeLabel = remember(entry.timestampMs) {
                        timeFormatter.format(Date(entry.timestampMs))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPosition(entry) }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = timeLabel,
                            color = Color(0xFF9E9EA4),
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                        Text(
                            text = entry.pageRatioLabel,
                            color = Color(0xFF7C8CFF),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                        Text(
                            text = entry.snippet.ifBlank { "Chapter ${entry.chapterIndex + 1}" },
                            color = Color.White,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clickable { onExitReader() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "Exit Book",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Box(
                    modifier = Modifier
                        .clickable { onDismiss() }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        text = "Close",
                        color = com.omnitrack.app.ui.theme.AccentGold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
