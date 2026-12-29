package com.omnitrack.app.ui.screens.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.MenuBook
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.EpubChapterMeta
import com.omnitrack.app.data.reader.ReaderMenuAction
import com.omnitrack.app.data.reader.ReaderMenuLayoutConfig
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
    menuLayout: ReaderMenuLayoutConfig = ReaderMenuLayoutConfig.STANDARD,
    onDispatchAction: (ReaderMenuAction) -> Unit = {},
    onOpenEditMenu: () -> Unit = {},
    readiumEnabled: Boolean = false,
    showReadiumSwitch: Boolean = false,
    cinematicEnabled: Boolean = false,
    continuousEnabled: Boolean = false,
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
                .background(Color(0xF0000000))
                .statusBarsPadding()
                .displayCutoutPadding()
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
            menuLayout.topBarActions.forEach { key ->
                val act = ReaderMenuAction.fromKey(key) ?: return@forEach
                if (act == ReaderMenuAction.READIUM && !showReadiumSwitch) return@forEach
                IconButton(onClick = { onDispatchAction(act) }) {
                    val isTopDisabled = act == ReaderMenuAction.CONTINUOUS && readiumEnabled
                    val isTopActive = !isTopDisabled && (
                        (act == ReaderMenuAction.READIUM && readiumEnabled) ||
                            (act == ReaderMenuAction.CINEMATIC && cinematicEnabled) ||
                            (act == ReaderMenuAction.CONTINUOUS && continuousEnabled) ||
                            (act == ReaderMenuAction.KEEP_AWAKE && keepScreenAwake)
                        )
                    Icon(
                        imageVector = iconForReaderMenuAction(act),
                        contentDescription = act.label,
                        tint = when {
                            isTopDisabled -> Color.White.copy(alpha = 0.36f)
                            isTopActive -> com.omnitrack.app.ui.theme.AccentGold
                            else -> Color.White
                        },
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Box {
                IconButton(onClick = { onToggleOverflowMenu(true) }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = Color.White)
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { onToggleOverflowMenu(false) },
                    containerColor = com.omnitrack.app.ui.theme.AmoledBlack,
                    modifier = Modifier.heightIn(max = 420.dp)
                ) {
                    menuLayout.overflowActions.forEach { key ->
                        val act = ReaderMenuAction.fromKey(key) ?: return@forEach
                        if (act == ReaderMenuAction.READIUM && !showReadiumSwitch) return@forEach
                        val isOverflowDisabled = act == ReaderMenuAction.CONTINUOUS && readiumEnabled
                        val itemLabel = when (act) {
                            ReaderMenuAction.KEEP_AWAKE -> if (keepScreenAwake) "Keep Screen Awake: ON" else "Keep Screen Awake: OFF"
                            ReaderMenuAction.READIUM -> if (readiumEnabled) "Readium Engine: ON" else "Readium Engine: OFF"
                            ReaderMenuAction.CINEMATIC -> if (cinematicEnabled) "Cinematic Backdrop: ON" else "Cinematic Backdrop: OFF"
                            ReaderMenuAction.CONTINUOUS -> when {
                                readiumEnabled -> "Continuous Scroll (Native only)"
                                continuousEnabled -> "Continuous Scroll: ON"
                                else -> "Continuous Scroll: OFF"
                            }
                            ReaderMenuAction.SETTINGS -> "Reader Settings"
                            else -> act.label
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    itemLabel,
                                    color = if (isOverflowDisabled) Color.White.copy(alpha = 0.45f) else Color.White
                                )
                            },
                            onClick = {
                                onToggleOverflowMenu(false)
                                when (act) {
                                    ReaderMenuAction.KEEP_AWAKE -> onToggleKeepScreenAwake()
                                    ReaderMenuAction.BOOK_INFO -> onOpenBookInfo()
                                    ReaderMenuAction.SETTINGS -> onOpenReaderSettings()
                                    else -> onDispatchAction(act)
                                }
                            }
                        )
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                    DropdownMenuItem(
                        text = { Text("Edit Reader Menu", color = com.omnitrack.app.ui.theme.AccentGold, fontWeight = FontWeight.SemiBold) },
                        onClick = {
                            onToggleOverflowMenu(false)
                            onOpenEditMenu()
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
    onSpeakLongClick: (() -> Unit)? = null,
    speakActive: Boolean = false,
    onCycleTheme: () -> Unit,
    onOpenAutoScroll: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenContents: () -> Unit,
    // Per-book Readium quick switch; hidden for non-EPUB books.
    showReadiumSwitch: Boolean = false,
    readiumEnabled: Boolean = false,
    cinematicEnabled: Boolean = false,
    continuousEnabled: Boolean = false,
    keepAwakeEnabled: Boolean = false,
    ttsActive: Boolean = false,
    audiobookActive: Boolean = false,
    onToggleReadium: (Boolean) -> Unit = {},
    menuLayout: ReaderMenuLayoutConfig = ReaderMenuLayoutConfig.STANDARD,
    onDispatchAction: (ReaderMenuAction) -> Unit = {},
    onBottomBarHeightChanged: (Dp) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    androidx.compose.runtime.LaunchedEffect(visible) {
        if (!visible) onBottomBarHeightChanged(0.dp)
    }
    var dragPreviewFraction by remember { mutableStateOf<Float?>(null) }
    var pendingCommittedFraction by remember { mutableStateOf<Float?>(null) }
    androidx.compose.runtime.LaunchedEffect(pendingCommittedFraction, overallProgressFraction) {
        val target = pendingCommittedFraction ?: return@LaunchedEffect
        if (kotlin.math.abs(overallProgressFraction - target) <= 0.015f) {
            pendingCommittedFraction = null
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(950L)
        if (pendingCommittedFraction == target) {
            pendingCommittedFraction = null
        }
    }
    val displayFraction = dragPreviewFraction ?: pendingCommittedFraction ?: overallProgressFraction

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it },
        exit = fadeOut() + slideOutVertically { it },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xF5000000))
                .onGloballyPositioned { coords ->
                    if (visible) {
                        val hDp = with(density) { coords.size.height.toDp() }
                        onBottomBarHeightChanged(hDp)
                    }
                }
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
                    onValueChange = { frac ->
                        pendingCommittedFraction = null
                        dragPreviewFraction = frac
                    },
                    onValueChangeFinished = { finalFrac ->
                        dragPreviewFraction = null
                        pendingCommittedFraction = finalFrac
                        onCommitScrubFraction(finalFrac)
                    },
                    thumbColor = com.omnitrack.app.ui.theme.AccentGold,
                    activeTrackColor = com.omnitrack.app.ui.theme.AccentGold,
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

            val activeRows = remember(menuLayout, showReadiumSwitch) {
                menuLayout.activeBottomRows(showReadiumSwitch)
            }
            activeRows.forEach { rowSlots ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    rowSlots.forEach { action ->
                        if (action == null) {
                            Spacer(modifier = Modifier.weight(1f))
                        } else {
                            val icon = when (action) {
                                ReaderMenuAction.BOOKMARKS -> if (isCurrentPositionBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
                                else -> iconForReaderMenuAction(action)
                            }
                            val label = when (action) {
                                ReaderMenuAction.READIUM -> if (readiumEnabled) "Readium On" else "Readium"
                                else -> action.label
                            }
                            val isContinuousDisabled = action == ReaderMenuAction.CONTINUOUS && readiumEnabled
                            val isActive = when (action) {
                                ReaderMenuAction.READIUM -> readiumEnabled
                                ReaderMenuAction.LISTEN -> speakActive
                                ReaderMenuAction.READ_ALOUD -> ttsActive
                                ReaderMenuAction.AUDIOBOOK -> audiobookActive
                                ReaderMenuAction.CINEMATIC -> cinematicEnabled
                                ReaderMenuAction.CONTINUOUS -> continuousEnabled && !readiumEnabled
                                ReaderMenuAction.KEEP_AWAKE -> keepAwakeEnabled
                                ReaderMenuAction.QUICK_BOOKMARK -> isCurrentPositionBookmarked
                                else -> false
                            }
                            val onLong = when (action) {
                                ReaderMenuAction.READIUM -> onOpenMore
                                ReaderMenuAction.LISTEN -> onSpeakLongClick
                                else -> null
                            }
                            ReaderBottomActionIcon(
                                icon = icon,
                                label = label,
                                onClick = {
                                    when (action) {
                                        ReaderMenuAction.READIUM -> onToggleReadium(!readiumEnabled)
                                        ReaderMenuAction.REPLACE -> onOpenNameReplacement()
                                        ReaderMenuAction.ART -> onOpenArt()
                                        ReaderMenuAction.FONT -> onOpenFont()
                                        ReaderMenuAction.SEARCH -> onOpenSearch()
                                        ReaderMenuAction.LISTEN -> onSpeak()
                                        ReaderMenuAction.THEME -> onCycleTheme()
                                        ReaderMenuAction.AUTO_SCROLL -> onOpenAutoScroll()
                                        ReaderMenuAction.BOOKMARKS -> onOpenBookmarks()
                                        ReaderMenuAction.CONTENTS -> onOpenContents()
                                        else -> onDispatchAction(action)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                active = isActive,
                                dimmed = isContinuousDisabled,
                                subLabel = if (isContinuousDisabled) "Native only" else null,
                                onLongClick = onLong
                            )
                        }
                    }
                }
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
    val footerTextColor = if (backgroundColor.alpha >= 0.5f && backgroundColor.luminance() > 0.45f) {
        Color(0xFF2B2418)
    } else {
        Color(0xFFEAEAEA)
    }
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
            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = chMinLabel,
                color = footerTextColor,
                fontSize = 9.5.sp
            )
            Text(
                text = bookLeftLabel,
                color = footerTextColor,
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
                color = footerTextColor,
                fontSize = 9.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$currentPage/$totalPages",
                color = footerTextColor,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderBottomActionIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    dimmed: Boolean = false,
    subLabel: String? = null,
    onLongClick: (() -> Unit)? = null
) {
    val tint = when {
        dimmed -> Color.White.copy(alpha = 0.40f)
        active -> com.omnitrack.app.ui.theme.AccentGold
        else -> Color.White
    }
    Column(
        modifier = modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 10.sp,
            maxLines = 1
        )
        if (!subLabel.isNullOrBlank()) {
            Text(
                text = subLabel,
                color = com.omnitrack.app.ui.theme.AccentGold.copy(alpha = 0.78f),
                fontSize = 8.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
