package com.omnitrack.app.ui.screens.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.omnitrack.app.ui.components.TappableSlider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.EpubChapterMeta
import kotlin.math.roundToInt

@Composable
fun ReaderTopBarOverlay(
    visible: Boolean,
    bookTitle: String,
    keepScreenAwake: Boolean,
    showOverflowMenu: Boolean,
    onToggleOverflowMenu: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenBookInfo: () -> Unit,
    onToggleKeepScreenAwake: () -> Unit,
    onOpenReaderSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xF0121212))
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = bookTitle,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpenBookInfo() }
                    .padding(vertical = 8.dp)
            )
            Box {
                IconButton(onClick = { onToggleOverflowMenu(true) }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = Color.White)
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { onToggleOverflowMenu(false) },
                    containerColor = Color(0xFF1A1A1A)
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (keepScreenAwake) "Keep Screen Awake: ON" else "Keep Screen Awake: OFF",
                                color = Color.White
                            )
                        },
                        onClick = {
                            onToggleOverflowMenu(false)
                            onToggleKeepScreenAwake()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Reader Settings", color = Color.White) },
                        onClick = {
                            onToggleOverflowMenu(false)
                            onOpenReaderSettings()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ReaderBottomControlsOverlay(
    visible: Boolean,
    overallProgressFraction: Float,
    chapters: List<EpubChapterMeta>,
    currentChapterIndex: Int,
    isCurrentPositionBookmarked: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onCommitScrubFraction: (Float) -> Unit,
    onOpenMore: () -> Unit,
    onOpenNameReplacement: () -> Unit,
    onOpenArt: () -> Unit,
    onOpenFont: () -> Unit,
    onOpenSearch: () -> Unit,
    onSpeak: () -> Unit,
    onCycleTheme: () -> Unit,
    onOpenAutoScroll: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenContents: () -> Unit,
    // Per-book Readium quick switch; hidden for non-EPUB books.
    showReadiumSwitch: Boolean = false,
    readiumEnabled: Boolean = false,
    onToggleReadium: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var dragPreviewFraction by remember { mutableStateOf<Float?>(null) }
    val displayFraction = dragPreviewFraction ?: overallProgressFraction

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xF5121212))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .navigationBarsPadding()
                .padding(top = 6.dp, bottom = 8.dp)
        ) {
            // Fixed-height chapter title / live scrub preview row (zero vertical layout jump!)
            val preview = dragPreviewFraction
            if (chapters.isNotEmpty()) {
                val activeChIdx = if (preview != null) {
                    (preview.coerceIn(0f, 0.9999f) * chapters.size).toInt().coerceIn(0, chapters.lastIndex)
                } else {
                    currentChapterIndex.coerceIn(0, chapters.lastIndex)
                }
                val targetTitle = chapters[activeChIdx].title
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showReadiumSwitch) {
                        // Compact pill toggle instead of a scaled Switch:
                        // scale(0.8f) still reserved the Switch's full
                        // 52dp layout width next to its label, crowding the
                        // chapter title on phone widths. The pill is only
                        // as wide as its label + state dot, keeping the
                        // same per-book toggle behavior and switch
                        // semantics (role + checked state) for accessibility.
                        // The 32dp-tall outer box preserves the old touch
                        // height without growing the row.
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .height(32.dp)
                                .semantics(mergeDescendants = true) {}
                                .toggleable(
                                    value = readiumEnabled,
                                    role = Role.Switch,
                                    onValueChange = onToggleReadium
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (readiumEnabled) {
                                            Color.White
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        }
                                    )
                                    .border(
                                        width = 0.8.dp,
                                        color = if (readiumEnabled) {
                                            Color.Transparent
                                        } else {
                                            Color.White.copy(alpha = 0.18f)
                                        },
                                        shape = RoundedCornerShape(999.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (readiumEnabled) {
                                                Color(0xFF121212)
                                            } else {
                                                Color.White.copy(alpha = 0.45f)
                                            }
                                        )
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "Readium",
                                    color = if (readiumEnabled) {
                                        Color(0xFF121212)
                                    } else {
                                        Color.White.copy(alpha = 0.75f)
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = if (readiumEnabled) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Medium
                                    },
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Text(
                        text = targetTitle,
                        color = if (preview != null) Color.White else Color.White.copy(alpha = 0.70f),
                        fontSize = 12.sp,
                        fontWeight = if (preview != null) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Edge-to-edge scrubber row with flush 48dp left/right chapter arrows
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 46.dp)
                        .clickable { onPrevChapter() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.ChevronLeft,
                        contentDescription = "Previous chapter",
                        tint = if (currentChapterIndex > 0) Color.White else Color.White.copy(alpha = 0.35f)
                    )
                }

                TappableSlider(
                    value = displayFraction.coerceIn(0f, 1f),
                    onValueChange = { frac -> dragPreviewFraction = frac },
                    onValueChangeFinished = { finalFrac ->
                        dragPreviewFraction = null
                        onCommitScrubFraction(finalFrac)
                    },
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                    modifier = Modifier.weight(1f)
                )

                Text(
                    text = "${(displayFraction * 100f).roundToInt()}%",
                    color = Color.White,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 4.dp)
                )

                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 46.dp)
                        .clickable { onNextChapter() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = "Next chapter",
                        tint = if (currentChapterIndex < chapters.lastIndex) Color.White else Color.White.copy(alpha = 0.35f)
                    )
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

            // Row 1 (5 edge-to-edge): More | Replace | Art | Font | Search
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReaderBottomActionIcon(Icons.Filled.MoreHoriz, "More", onOpenMore, Modifier.weight(1f))
                ReaderBottomActionIcon(Icons.Filled.FindReplace, "Replace", onOpenNameReplacement, Modifier.weight(1f))
                ReaderBottomActionIcon(Icons.Filled.Collections, "Art", onOpenArt, Modifier.weight(1f))
                ReaderBottomActionIcon(Icons.Filled.TextFields, "Font", onOpenFont, Modifier.weight(1f))
                ReaderBottomActionIcon(Icons.Filled.Search, "Search", onOpenSearch, Modifier.weight(1f))
            }

            // Row 2 (5 edge-to-edge): Speak | Theme | Auto-Scroll | Bookmarks | Contents
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReaderBottomActionIcon(Icons.AutoMirrored.Filled.VolumeUp, "Speak", onSpeak, Modifier.weight(1f))
                ReaderBottomActionIcon(Icons.Filled.Contrast, "Theme", onCycleTheme, Modifier.weight(1f))
                ReaderBottomActionIcon(Icons.Filled.SwapVert, "Auto-Scroll", onOpenAutoScroll, Modifier.weight(1f))
                ReaderBottomActionIcon(
                    icon = if (isCurrentPositionBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    label = "Bookmarks",
                    onClick = onOpenBookmarks,
                    modifier = Modifier.weight(1f)
                )
                ReaderBottomActionIcon(Icons.AutoMirrored.Filled.List, "Contents", onOpenContents, Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun ReaderBottomStatusFooter(
    chapterTitle: String,
    chMinsLeft: Int,
    bookMinsLeft: Int,
    curChPage: Int,
    chPages: Int,
    currentPage: Int,
    totalPages: Int,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    val chMinLabel = if (chMinsLeft == 1) "1 min left in chapter" else "$chMinsLeft mins left in chapter"
    val bookLeftLabel = if (bookMinsLeft >= 60) {
        val hrs = bookMinsLeft / 60
        val mins = bookMinsLeft % 60
        val hrWord = if (hrs == 1) "hr" else "hrs"
        val minWord = if (mins == 1) "min" else "mins"
        "$hrs $hrWord $mins $minWord left in book"
    } else {
        val minWord = if (bookMinsLeft == 1) "min" else "mins"
        "$bookMinsLeft $minWord left in book"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = chMinLabel,
                color = Color.White,
                fontSize = 9.5.sp
            )
            Text(
                text = bookLeftLabel,
                color = Color.White,
                fontSize = 9.5.sp
            )
        }
        Spacer(Modifier.height(1.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$chapterTitle ($curChPage/$chPages)",
                color = Color.White,
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$currentPage/$totalPages",
                color = Color.White,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ReaderBottomActionIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            maxLines = 1
        )
    }
}
