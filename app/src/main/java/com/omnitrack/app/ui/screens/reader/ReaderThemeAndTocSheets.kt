package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.ParsedEpubBook
import com.omnitrack.app.data.reader.ReaderImageExporter
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.io.File
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderCustomThemeSheet(
    settings: ReaderThemeSettings,
    embeddedFontNames: List<String>,
    onUpdateSettings: ((ReaderThemeSettings) -> ReaderThemeSettings) -> Unit,
    onPickCustomFontFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Text(
                text = "Custom Theme & Fonts",
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Embedded EPUB Fonts Switch
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Use Book's Embedded Fonts", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (embeddedFontNames.isNotEmpty()) {
                            "Active from EPUB: ${embeddedFontNames.take(3).joinToString(" · ")}"
                        } else {
                            "No embedded fonts bundled in this EPUB — using default Serif"
                        },
                        color = if (embeddedFontNames.isNotEmpty()) AccentGold.copy(alpha = 0.85f) else TextMuted,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = settings.useEmbeddedFonts,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(useEmbeddedFonts = enabled) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = OnAccentColor, checkedTrackColor = AccentGold)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onPickCustomFontFolder)
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Custom Phone Fonts Folder", color = TextSecondary, fontSize = 13.sp)
                Text(
                    text = if (settings.customFontFolderUri.isNullOrBlank()) "Choose Folder" else "Change",
                    color = AccentGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Direct Custom Colors
            Column(modifier = Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Background & Text Color", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                val colorPairs = listOf(
                    Triple("#000000", "#E2E4E8", "OLED Black"),
                    Triple("#0F1116", "#DDE1E9", "Deep Charcoal"),
                    Triple("#17130E", "#E6DCC8", "Dark Sepia"),
                    Triple("#F5EFE0", "#231F1A", "Warm Paper")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    colorPairs.forEach { (bgHex, txtHex, _) ->
                        val active = settings.bgColorHex.equals(bgHex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(parseReaderColor(bgHex, Color.Black))
                                .border(
                                    width = if (active) 2.dp else 1.dp,
                                    color = if (active) AccentGold else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable {
                                    onUpdateSettings { it.copy(bgColorHex = bgHex, textColorHex = txtHex) }
                                }
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            // Live Typography Sliders
            Column(modifier = Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ReaderSliderRow(
                    label = "Font Size",
                    valueLabel = String.format(Locale.US, "%.1f sp", settings.fontSizeSp),
                    value = settings.fontSizeSp,
                    range = 12f..28f,
                    onValueChange = { v -> onUpdateSettings { it.copy(fontSizeSp = v) } }
                )
                ReaderSliderRow(
                    label = "Line Height",
                    valueLabel = String.format(Locale.US, "%.2fx", settings.lineHeightMultiplier),
                    value = settings.lineHeightMultiplier,
                    range = 1.2f..2.1f,
                    onValueChange = { v -> onUpdateSettings { it.copy(lineHeightMultiplier = v) } }
                )
                ReaderSliderRow(
                    label = "Paragraph Gap",
                    valueLabel = "${settings.paragraphSpacingDp.toInt()} dp",
                    value = settings.paragraphSpacingDp,
                    range = 4f..30f,
                    onValueChange = { v -> onUpdateSettings { it.copy(paragraphSpacingDp = v) } }
                )
                ReaderSliderRow(
                    label = "Side Margins",
                    valueLabel = "${settings.horizontalMarginDp.toInt()} dp",
                    value = settings.horizontalMarginDp,
                    range = 8f..36f,
                    onValueChange = { v -> onUpdateSettings { it.copy(horizontalMarginDp = v) } }
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Italic Body Text", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Switch(
                    checked = settings.italicBody,
                    onCheckedChange = { enabled -> onUpdateSettings { it.copy(italicBody = enabled) } },
                    colors = SwitchDefaults.colors(checkedThumbColor = OnAccentColor, checkedTrackColor = AccentGold)
                )
            }
        }
    }
}

@Composable
private fun ReaderSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = TextSecondary, fontSize = 12.sp)
            Text(valueLabel, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = value.coerceIn(range),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = AccentGold,
                activeTrackColor = AccentGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderTocAndIllustrationsSheet(
    book: ParsedEpubBook,
    currentChapterIndex: Int,
    bookmarks: List<ReaderBookmarkEntity>,
    initialTab: Int = 0,
    onJumpToBlock: (Int, Int) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onOpenIllustrationViewer: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var isSavingAll by remember { mutableStateOf(false) }
    var saveProgress by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .navigationBarsPadding()
        ) {
            // Frameless 3-tab header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                val tabs = listOf(
                    "Chapters (${book.chapters.size})",
                    "Bookmarks (${bookmarks.size})",
                    "Illustrations (${book.illustrations.size})"
                )
                tabs.forEachIndexed { idx, label ->
                    val active = selectedTab == idx
                    Column(
                        modifier = Modifier.clickable { selectedTab = idx },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = label,
                            color = if (active) AccentGold else TextMuted,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .height(2.dp)
                                .fillMaxWidth(0.18f)
                                .background(if (active) AccentGold else Color.Transparent)
                        )
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            when (selectedTab) {
                0 -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                    ) {
                        items(book.chapters, key = { it.index }) { ch ->
                            val isCurrent = ch.index == currentChapterIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onJumpToBlock(ch.startBlockIndex, 0)
                                        onDismiss()
                                    }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = ch.title,
                                    color = if (isCurrent) AccentGold else TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                                )
                                Text(
                                    text = formatCompactWords(ch.wordCount),
                                    color = TextMuted,
                                    fontSize = 11.sp
                                )
                            }
                            HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                        }
                    }
                }

                1 -> {
                    if (bookmarks.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Tap the top-right corner while reading to bookmark your exact scroll spot.",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 32.dp)
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
                        ) {
                            items(bookmarks, key = { it.id }) { bm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onJumpToBlock(bm.blockIndex, bm.scrollOffsetPx)
                                            onDismiss()
                                        }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${bm.chapterTitle} · ${bm.progressPercent.toInt()}%",
                                            color = AccentGold,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (bm.snippet.isNotBlank()) {
                                            Text(
                                                text = bm.snippet,
                                                color = TextPrimary,
                                                fontSize = 12.5.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(top = 3.dp)
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Delete Bookmark",
                                            tint = TextMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.5.dp)
                            }
                        }
                    }
                }

                else -> {
                    if (book.illustrations.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No illustrations found in this EPUB.", color = TextSecondary, fontSize = 13.sp)
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Tap to jump · Hold to zoom",
                                    color = TextMuted,
                                    fontSize = 11.5.sp
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .clickable(enabled = !isSavingAll) {
                                            isSavingAll = true
                                            saveProgress = "0 / ${book.illustrations.size}"
                                            scope.launch {
                                                val res = ReaderImageExporter.saveAllIllustrations(
                                                    context = context,
                                                    bookTitle = book.title,
                                                    illustrations = book.illustrations,
                                                    onProgress = { cur, tot -> saveProgress = "$cur / $tot" }
                                                )
                                                isSavingAll = false
                                                val n = res.getOrDefault(0)
                                                Toast.makeText(
                                                    context,
                                                    "Saved $n image${if (n == 1) "" else "s"} to Pictures/OmniTrack",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        }
                                        .padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (isSavingAll) {
                                        CircularProgressIndicator(
                                            color = AccentGold,
                                            strokeWidth = 1.8.dp,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(saveProgress, color = TextPrimary, fontSize = 11.sp)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.Download,
                                            contentDescription = null,
                                            tint = AccentGold,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Save All Images",
                                            color = TextPrimary,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }

                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(book.illustrations, key = { it.index }) { illus ->
                                    Column(
                                        modifier = Modifier.combinedClickable(
                                            onClick = {
                                                onJumpToBlock(illus.blockIndexInBook, 0)
                                                onDismiss()
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                onDismiss()
                                                onOpenIllustrationViewer(illus.index)
                                            }
                                        )
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(0.76f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xFF101218))
                                        ) {
                                            AsyncImage(
                                                model = File(illus.filePath),
                                                contentDescription = illus.caption.ifBlank { illus.chapterTitle },
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = "#${illus.index + 1}",
                                                    color = Color.White,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        Text(
                                            text = illus.chapterTitle,
                                            color = TextPrimary,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderBookInfoAndProgressSheet(
    book: ParsedEpubBook,
    epubEntity: LocalEpubFileEntity?,
    onUpdateProgressSettings: (mode: String, offset: Int, locked: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember(epubEntity?.progressMode) { mutableStateOf(epubEntity?.progressMode ?: "AUTO") }
    var offset by remember(epubEntity?.chapterOffset) { mutableIntStateOf(epubEntity?.chapterOffset ?: 0) }
    var locked by remember(epubEntity?.manualProgressLocked) { mutableStateOf(epubEntity?.manualProgressLocked ?: false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(book.title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            book.author?.takeIf { it.isNotBlank() }?.let {
                Text("by $it", color = TextSecondary, fontSize = 13.sp)
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            InfoKeyValueRow("Word Count", "${NumberFormat.getIntegerInstance(Locale.US).format(book.totalWords)} words")
            InfoKeyValueRow("Chapters", "${book.chapters.size} sections (${book.chapters.count { it.isStoryChapter }} story)")
            InfoKeyValueRow("Illustrations", "${book.illustrations.size}")
            InfoKeyValueRow(
                "Embedded Fonts",
                book.embeddedFonts.map { it.familyName }.distinct().takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "None"
            )
            epubEntity?.readablePath?.takeIf { it.isNotBlank() }?.let { path ->
                InfoKeyValueRow("File Location", "/$path")
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

            Text("Library Progress Mode", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            val modes = listOf(
                "AUTO" to "Auto",
                "EPUB_CHAPTERS" to "Chapters",
                "VOLUMES" to "Volumes",
                "LOCAL_ONLY" to "Local Only"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                modes.forEach { (key, label) ->
                    val active = mode == key
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) AccentGold else Color.Transparent)
                            .border(
                                0.8.dp,
                                if (active) AccentGold else Color.White.copy(alpha = 0.16f),
                                RoundedCornerShape(999.dp)
                            )
                            .clickable {
                                mode = key
                                onUpdateProgressSettings(mode, offset, locked)
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (active) OnAccentColor else TextSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Chapter Number Offset", color = TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Text("Shift chapter sync if EPUB has extra front/bonus chapters", color = TextMuted, fontSize = 11.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = {
                        offset -= 1
                        onUpdateProgressSettings(mode, offset, locked)
                    }) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease", tint = TextPrimary, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = if (offset > 0) "+$offset" else "$offset",
                        color = AccentGold,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = {
                        offset += 1
                        onUpdateProgressSettings(mode, offset, locked)
                    }) {
                        Icon(Icons.Default.Add, contentDescription = "Increase", tint = TextPrimary, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Lock Manual Progress", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Keep your manual chapter or volume progress untouched by automatic reader updates",
                        color = TextMuted,
                        fontSize = 11.5.sp
                    )
                }
                Switch(
                    checked = locked,
                    onCheckedChange = { next ->
                        locked = next
                        onUpdateProgressSettings(mode, offset, locked)
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = OnAccentColor, checkedTrackColor = AccentGold)
                )
            }
        }
    }
}

@Composable
private fun InfoKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(label, color = TextMuted, fontSize = 12.5.sp, modifier = Modifier.padding(end = 16.dp))
        Text(value, color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
    }
}

fun parseReaderColor(hex: String, fallback: Color): Color {
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
}

fun formatCompactWords(words: Int): String {
    return when {
        words >= 1_000_000 -> String.format(Locale.US, "%.2fM words", words / 1_000_000.0)
        words >= 1_000 -> String.format(Locale.US, "%.1fk words", words / 1_000.0)
        else -> "$words words"
    }
}
