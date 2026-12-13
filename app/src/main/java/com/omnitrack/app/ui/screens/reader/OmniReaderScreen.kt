package com.omnitrack.app.ui.screens.reader

import android.content.Intent
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.NativeEpubParser
import com.omnitrack.app.data.reader.ParsedEpubBook
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OmniReaderScreen(
    epubUri: String,
    mediaId: Long,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val repository = app.repository
    val prefManager = app.preferenceManager
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val themeSettings by prefManager.readerThemeSettings.collectAsState(
        initial = PreferenceManager.cachedReaderThemeSettings
    )
    val bookmarks by remember(epubUri) {
        repository.observeReaderBookmarks(epubUri)
    }.collectAsState(initial = emptyList())

    var parsedBook by remember(epubUri) { mutableStateOf<ParsedEpubBook?>(null) }
    var epubEntity by remember(epubUri) { mutableStateOf<LocalEpubFileEntity?>(null) }
    var loadError by remember(epubUri) { mutableStateOf<String?>(null) }
    var hasRestoredPosition by remember(epubUri) { mutableStateOf(false) }

    var showOverlay by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var tocInitialTab by remember { mutableIntStateOf(0) }
    var showBookInfoSheet by remember { mutableStateOf(false) }
    var zoomIllustrationIndex by remember { mutableStateOf<Int?>(null) }
    var pinchToastSize by remember { mutableStateOf<Float?>(null) }

    val listState = rememberLazyListState()

    val pickFontFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scope.launch {
            prefManager.updateReaderThemeSettings { it.copy(customFontFolderUri = uri.toString()) }
            Toast.makeText(context, "Custom fonts folder saved", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(epubUri) {
        loadError = null
        val row = repository.getLocalEpubByUri(epubUri)
        epubEntity = row
        val result = runCatching { NativeEpubParser.parseEpub(context, epubUri) }
        result.onSuccess { book ->
            parsedBook = book
            if (row != null && row.wordCount == null && book.totalWords > 0) {
                repository.updateLocalEpubWordCountAndPath(epubUri, book.totalWords, row.readablePath)
                epubEntity = row.copy(wordCount = book.totalWords)
            }
        }.onFailure { err ->
            loadError = err.message ?: "Could not open EPUB file"
        }
    }

    LaunchedEffect(parsedBook, epubEntity) {
        val book = parsedBook ?: return@LaunchedEffect
        if (!hasRestoredPosition) {
            val savedBlock = (epubEntity?.readerBlockIndex ?: 0).coerceIn(0, (book.blocks.lastIndex).coerceAtLeast(0))
            val savedOffset = (epubEntity?.readerScrollOffsetPx ?: 0).coerceAtLeast(0)
            if (savedBlock > 0 || savedOffset > 0) {
                listState.scrollToItem(savedBlock, savedOffset)
            }
            hasRestoredPosition = true
        }
    }

    // Build embedded FontFamily map from EPUB's bundled .ttf / .otf files
    val embeddedFontFamilies = remember(parsedBook, themeSettings.useEmbeddedFonts) {
        val book = parsedBook
        if (book == null || !themeSettings.useEmbeddedFonts) emptyMap()
        else buildMap<String, FontFamily> {
            book.embeddedFonts.forEach { ef ->
                runCatching {
                    val tf = Typeface.createFromFile(File(ef.filePath))
                    if (tf != null) {
                        putIfAbsent(ef.familyName.lowercase(), FontFamily(tf))
                    }
                }
            }
        }
    }

    val primaryBodyFontFamily = remember(embeddedFontFamilies, themeSettings.useEmbeddedFonts) {
        if (themeSettings.useEmbeddedFonts && embeddedFontFamilies.isNotEmpty()) {
            embeddedFontFamilies.values.first()
        } else {
            FontFamily.Serif
        }
    }

    val currentBlockIndex by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    val currentScrollOffset by remember { derivedStateOf { listState.firstVisibleItemScrollOffset } }

    val currentChapter by remember(parsedBook) {
        derivedStateOf {
            val book = parsedBook ?: return@derivedStateOf null
            val idx = currentBlockIndex.coerceIn(0, book.blocks.lastIndex.coerceAtLeast(0))
            val chapIdx = book.blocks.getOrNull(idx)?.chapterIndex ?: 0
            book.chapters.getOrNull(chapIdx) ?: book.chapters.firstOrNull()
        }
    }

    val progressFraction by remember(parsedBook) {
        derivedStateOf {
            val book = parsedBook ?: return@derivedStateOf 0f
            val total = book.blocks.size.coerceAtLeast(1)
            (currentBlockIndex.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
    }

    val activeBookmarkAtSpot by remember(bookmarks) {
        derivedStateOf {
            bookmarks.firstOrNull { bm ->
                abs(bm.blockIndex - currentBlockIndex) <= 1 &&
                    (bm.blockIndex != currentBlockIndex || abs(bm.scrollOffsetPx - currentScrollOffset) <= 120)
            }
        }
    }

    fun persistCurrentPosition(forceSyncLibrary: Boolean = false) {
        val book = parsedBook ?: return
        val chap = currentChapter ?: return
        val blockIdx = listState.firstVisibleItemIndex.coerceAtLeast(0)
        val scrollPx = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
        val pct = ((blockIdx.toFloat() / book.blocks.size.coerceAtLeast(1).toFloat()) * 100f).coerceIn(0f, 100f)

        scope.launch {
            repository.updateLocalEpubReaderPosition(
                uri = epubUri,
                chapterIndex = chap.index,
                blockIndex = blockIdx,
                scrollOffsetPx = scrollPx,
                progressPercent = pct
            )
            val entity = epubEntity
            if (entity != null) {
                epubEntity = entity.copy(
                    readerChapterIndex = chap.index,
                    readerBlockIndex = blockIdx,
                    readerScrollOffsetPx = scrollPx,
                    readerProgressPercent = pct
                )
            }
            val targetMediaId = mediaId.takeIf { it > 0L } ?: entity?.mediaId ?: return@launch
            val locked = entity?.manualProgressLocked == true
            val mode = entity?.progressMode ?: "AUTO"
            if (locked || mode == "LOCAL_ONLY") return@launch

            val mediaItem = repository.getMediaByIdOnce(targetMediaId) ?: return@launch
            val allEpubs = repository.getLocalEpubsForMediaOnce(targetMediaId)
            val isMultiVolume = allEpubs.size > 1 && (mode == "AUTO" || mode == "VOLUMES")
            val nextProgress: Double? = when {
                isMultiVolume -> {
                    val finishedCount = allEpubs.count {
                        val p = if (it.uri == epubUri) pct else it.readerProgressPercent
                        p >= 95f
                    }
                    finishedCount.takeIf { it > 0 }?.toDouble()
                }
                else -> {
                    val offset = entity?.chapterOffset ?: 0
                    val storyIndex = book.chapters.take(chap.index + 1).count { it.isStoryChapter }
                    val detected = if (mode == "AUTO") (chap.detectedChapterNumber ?: storyIndex) else storyIndex
                    (detected + offset).takeIf { it > 0 }?.toDouble()
                }
            }
            if (nextProgress != null && (forceSyncLibrary || nextProgress > mediaItem.currentProgress)) {
                repository.updateMedia(mediaItem.copy(currentProgress = nextProgress))
            }
        }
    }

    // Debounced auto-save on scroll idle
    LaunchedEffect(currentBlockIndex, currentScrollOffset, parsedBook) {
        if (parsedBook == null || !hasRestoredPosition) return@LaunchedEffect
        delay(1200L)
        persistCurrentPosition(forceSyncLibrary = false)
    }

    DisposableEffect(Unit) {
        onDispose {
            persistCurrentPosition(forceSyncLibrary = false)
        }
    }

    LaunchedEffect(pinchToastSize) {
        if (pinchToastSize != null) {
            delay(900L)
            pinchToastSize = null
        }
    }

    fun toggleTopRightBookmark() {
        val book = parsedBook ?: return
        val chap = currentChapter ?: return
        val existing = activeBookmarkAtSpot
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            if (existing != null) {
                repository.deleteReaderBookmarkById(existing.id)
                Toast.makeText(context, "Bookmark removed", Toast.LENGTH_SHORT).show()
            } else {
                val snippet = when (val b = book.blocks.getOrNull(currentBlockIndex)) {
                    is EpubBlock.Paragraph -> b.text.take(90)
                    is EpubBlock.Heading -> b.text.take(90)
                    else -> chap.title
                }
                repository.insertReaderBookmark(
                    ReaderBookmarkEntity(
                        epubUri = epubUri,
                        mediaId = mediaId.takeIf { it > 0L } ?: epubEntity?.mediaId,
                        chapterIndex = chap.index,
                        blockIndex = currentBlockIndex,
                        scrollOffsetPx = currentScrollOffset,
                        progressPercent = progressFraction * 100f,
                        chapterTitle = chap.title,
                        snippet = snippet
                    )
                )
                Toast.makeText(context, "Bookmarked exact scroll spot", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val bgColor = remember(themeSettings.bgColorHex) { parseReaderColor(themeSettings.bgColorHex, Color.Black) }
    val textColor = remember(themeSettings.textColorHex) { parseReaderColor(themeSettings.textColorHex, Color(0xFFE2E4E8)) }
    val footerColor = remember(themeSettings.footerColorHex) { parseReaderColor(themeSettings.footerColorHex, Color(0xFF767B86)) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        when {
            loadError != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Could not open EPUB", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(loadError.orEmpty(), color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Text(
                        text = "Go Back",
                        color = AccentGold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(onClick = onBack)
                            .padding(8.dp)
                    )
                }
            }

            parsedBook == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentGold, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                }
            }

            else -> {
                val book = parsedBook!!
                Column(modifier = Modifier.fillMaxSize()) {
                    // Main Scrolling OLED Reading Canvas + 2-finger pinch-to-zoom font
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(themeSettings.fontSizeSp) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var activeSize = themeSettings.fontSizeSp
                                    do {
                                        val event = awaitPointerEvent()
                                        if (event.changes.count { it.pressed } >= 2) {
                                            val zoom = event.calculateZoom()
                                            if (abs(zoom - 1f) > 0.015f) {
                                                activeSize = (activeSize * zoom).coerceIn(12f, 28f)
                                                pinchToastSize = activeSize
                                                scope.launch {
                                                    prefManager.updateReaderThemeSettings {
                                                        it.copy(fontSizeSp = activeSize)
                                                    }
                                                }
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                    ) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                start = themeSettings.horizontalMarginDp.dp,
                                end = themeSettings.horizontalMarginDp.dp,
                                top = 36.dp,
                                bottom = 36.dp
                            ),
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .clickable(
                                    interactionSource = null,
                                    indication = null,
                                    onClick = { showOverlay = !showOverlay }
                                )
                        ) {
                            itemsIndexed(
                                items = book.blocks,
                                key = { idx, _ -> idx }
                            ) { _, block ->
                                when (block) {
                                    is EpubBlock.Heading -> {
                                        val ff = block.fontFamily?.lowercase()?.let { embeddedFontFamilies[it] }
                                            ?: primaryBodyFontFamily
                                        val sizeSp = when (block.level) {
                                            1 -> themeSettings.fontSizeSp + 6f
                                            2 -> themeSettings.fontSizeSp + 4f
                                            else -> themeSettings.fontSizeSp + 2f
                                        }
                                        Text(
                                            text = block.text,
                                            color = textColor,
                                            fontFamily = ff,
                                            fontSize = sizeSp.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = (sizeSp * 1.3f).sp,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 20.dp, bottom = 12.dp)
                                        )
                                    }

                                    is EpubBlock.Paragraph -> {
                                        val paraFf = block.fontFamily?.lowercase()?.let { embeddedFontFamilies[it] }
                                            ?: primaryBodyFontFamily
                                        val annotated = remember(block, themeSettings.italicBody, embeddedFontFamilies) {
                                            buildAnnotatedString {
                                                append(block.text)
                                                block.spans.forEach { sp ->
                                                    val s = sp.start.coerceIn(0, block.text.length)
                                                    val e = sp.end.coerceIn(s, block.text.length)
                                                    if (e > s) {
                                                        val spanFf = when {
                                                            sp.monospace -> FontFamily.Monospace
                                                            sp.fontFamily != null -> embeddedFontFamilies[sp.fontFamily.lowercase()]
                                                            else -> null
                                                        }
                                                        addStyle(
                                                            SpanStyle(
                                                                fontStyle = if (sp.italic) FontStyle.Italic else null,
                                                                fontWeight = if (sp.bold) FontWeight.Bold else null,
                                                                textDecoration = if (sp.underline) TextDecoration.Underline else null,
                                                                fontFamily = spanFf
                                                            ),
                                                            start = s,
                                                            end = e
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            text = annotated,
                                            color = textColor,
                                            fontFamily = paraFf,
                                            fontStyle = if (themeSettings.italicBody) FontStyle.Italic else FontStyle.Normal,
                                            fontSize = themeSettings.fontSizeSp.sp,
                                            lineHeight = (themeSettings.fontSizeSp * themeSettings.lineHeightMultiplier).sp,
                                            letterSpacing = 0.2.sp,
                                            textAlign = if (block.isCentered) TextAlign.Center else TextAlign.Start,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(bottom = if (block.tightNext) 2.dp else themeSettings.paragraphSpacingDp.dp)
                                        )
                                    }

                                    is EpubBlock.Illustration -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 14.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .combinedClickable(
                                                    onClick = { showOverlay = !showOverlay },
                                                    onLongClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        zoomIllustrationIndex = block.illustrationIndex
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            AsyncImage(
                                                model = File(block.filePath),
                                                contentDescription = block.caption,
                                                contentScale = ContentScale.FillWidth,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }

                                    is EpubBlock.Divider -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 18.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            HorizontalDivider(
                                                color = textColor.copy(alpha = 0.22f),
                                                thickness = 0.8.dp,
                                                modifier = Modifier.fillMaxWidth(0.32f)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Top-right exact scroll-position bookmark hotspot
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .statusBarsPadding()
                                .size(56.dp)
                                .clickable(
                                    interactionSource = null,
                                    indication = null,
                                    onClick = { toggleTopRightBookmark() }
                                ),
                            contentAlignment = Alignment.TopEnd
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = activeBookmarkAtSpot != null,
                                enter = fadeIn() + slideInVertically(initialOffsetY = { -it / 2 }),
                                exit = fadeOut() + slideOutVertically(targetOffsetY = { -it / 2 })
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bookmark,
                                    contentDescription = "Bookmarked",
                                    tint = AccentGold,
                                    modifier = Modifier
                                        .padding(top = 6.dp, end = 10.dp)
                                        .size(22.dp)
                                )
                            }
                        }

                        // Floating pinch font-size indicator
                        androidx.compose.animation.AnimatedVisibility(
                            visible = pinchToastSize != null,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.Black.copy(alpha = 0.78f))
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.1f sp", pinchToastSize ?: themeSettings.fontSizeSp),
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Exact Two-Tier Compact Bottom Status Footer
                    ReaderTwoTierFooter(
                        book = book,
                        chapterIndex = currentChapter?.index ?: 0,
                        currentBlockIndex = currentBlockIndex,
                        bgColor = bgColor,
                        footerColor = footerColor
                    )
                }

                // Middle-Tap Dark Top Header
                AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xF018191F))
                            .statusBarsPadding()
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            persistCurrentPosition(forceSyncLibrary = false)
                            onBack()
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                        Text(
                            text = currentChapter?.title?.takeIf { it.isNotBlank() } ?: book.title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            showOverlay = false
                            showBookInfoSheet = true
                        }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Book Info", tint = Color.White)
                        }
                    }
                }

                // Middle-Tap 3-Row Bottom Control Overlay
                AnimatedVisibility(
                    visible = showOverlay,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xF2121318))
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        // Row 1: Progress Scrubber with Chevrons & %
                        var scrubFraction by remember(progressFraction) { mutableFloatStateOf(progressFraction) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val prevChap = ((currentChapter?.index ?: 0) - 1).coerceAtLeast(0)
                                    val targetBlock = book.chapters.getOrNull(prevChap)?.startBlockIndex ?: 0
                                    scope.launch { listState.scrollToItem(targetBlock, 0) }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Previous Chapter", tint = Color.White)
                            }
                            Slider(
                                value = scrubFraction,
                                onValueChange = { scrubFraction = it },
                                onValueChangeFinished = {
                                    val target = (scrubFraction * book.blocks.lastIndex.coerceAtLeast(0)).toInt()
                                    scope.launch { listState.scrollToItem(target, 0) }
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = AccentGold,
                                    activeTrackColor = AccentGold,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val nextChap = ((currentChapter?.index ?: 0) + 1).coerceAtMost(book.chapters.lastIndex.coerceAtLeast(0))
                                    val targetBlock = book.chapters.getOrNull(nextChap)?.startBlockIndex ?: 0
                                    scope.launch { listState.scrollToItem(targetBlock, 0) }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Next Chapter", tint = Color.White)
                            }
                            Text(
                                text = "${(scrubFraction * 100f).toInt()}%",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                        // Row 2: 5 Quick Action Icons
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            OverlayToolButton(Icons.Default.MoreHoriz, "More") {
                                showOverlay = false
                                showBookInfoSheet = true
                            }
                            OverlayToolButton(Icons.Default.CloudDownload, "Pull") {
                                val savedBlock = (epubEntity?.readerBlockIndex ?: 0).coerceIn(0, book.blocks.lastIndex.coerceAtLeast(0))
                                val savedOffset = (epubEntity?.readerScrollOffsetPx ?: 0).coerceAtLeast(0)
                                scope.launch { listState.scrollToItem(savedBlock, savedOffset) }
                                Toast.makeText(context, "Restored saved reading position", Toast.LENGTH_SHORT).show()
                            }
                            OverlayToolButton(Icons.Default.CloudUpload, "Push") {
                                persistCurrentPosition(forceSyncLibrary = true)
                                Toast.makeText(context, "Reading position saved", Toast.LENGTH_SHORT).show()
                            }
                            OverlayToolButtonText("A±", "Theme") {
                                showOverlay = false
                                showThemeSheet = true
                            }
                            OverlayToolButton(Icons.Default.Search, "Search") {
                                Toast.makeText(context, "Full-book instant search arrives in Milestone 2", Toast.LENGTH_SHORT).show()
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)

                        // Row 3: 5 Primary Toolbar Icons
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            OverlayToolButton(Icons.AutoMirrored.Filled.VolumeUp, "Speak") {
                                Toast.makeText(context, "Zero-Delay Read Aloud arrives in Milestone 2", Toast.LENGTH_SHORT).show()
                            }
                            OverlayToolButton(Icons.AutoMirrored.Filled.FormatAlignLeft, "Layout") {
                                showOverlay = false
                                showThemeSheet = true
                            }
                            OverlayToolButton(Icons.Default.SwapVert, "Scroll") {
                                val nextChap = ((currentChapter?.index ?: 0) + 1).coerceAtMost(book.chapters.lastIndex.coerceAtLeast(0))
                                val target = book.chapters.getOrNull(nextChap)?.startBlockIndex ?: 0
                                scope.launch { listState.animateScrollToItem(target) }
                            }
                            OverlayToolButton(Icons.Outlined.BookmarkBorder, "Mark") {
                                showOverlay = false
                                tocInitialTab = 1
                                showTocSheet = true
                            }
                            OverlayToolButton(Icons.AutoMirrored.Filled.List, "TOC") {
                                showOverlay = false
                                tocInitialTab = 0
                                showTocSheet = true
                            }
                        }
                    }
                }

                // Sheets
                if (showThemeSheet) {
                    ReaderCustomThemeSheet(
                        settings = themeSettings,
                        embeddedFontNames = book.embeddedFonts.map { it.familyName }.distinct(),
                        onUpdateSettings = { transform ->
                            scope.launch { prefManager.updateReaderThemeSettings(transform) }
                        },
                        onPickCustomFontFolder = { pickFontFolderLauncher.launch(null) },
                        onDismiss = { showThemeSheet = false }
                    )
                }

                if (showTocSheet) {
                    ReaderTocAndIllustrationsSheet(
                        book = book,
                        currentChapterIndex = currentChapter?.index ?: 0,
                        bookmarks = bookmarks,
                        initialTab = tocInitialTab,
                        onJumpToBlock = { blockIdx, offsetPx ->
                            val safe = blockIdx.coerceIn(0, book.blocks.lastIndex.coerceAtLeast(0))
                            scope.launch { listState.scrollToItem(safe, offsetPx.coerceAtLeast(0)) }
                        },
                        onDeleteBookmark = { id ->
                            scope.launch { repository.deleteReaderBookmarkById(id) }
                        },
                        onOpenIllustrationViewer = { illusIdx ->
                            zoomIllustrationIndex = illusIdx
                        },
                        onDismiss = { showTocSheet = false }
                    )
                }

                if (showBookInfoSheet) {
                    ReaderBookInfoAndProgressSheet(
                        book = book,
                        epubEntity = epubEntity,
                        onUpdateProgressSettings = { mode, offset, locked ->
                            scope.launch {
                                repository.updateLocalEpubProgressSettings(epubUri, mode, offset, locked)
                                epubEntity = epubEntity?.copy(
                                    progressMode = mode,
                                    chapterOffset = offset,
                                    manualProgressLocked = locked
                                )
                            }
                        },
                        onDismiss = { showBookInfoSheet = false }
                    )
                }

                zoomIllustrationIndex?.let { startIdx ->
                    ReaderIllustrationViewer(
                        bookTitle = book.title,
                        illustrations = book.illustrations,
                        initialIndex = startIdx,
                        onDismiss = { zoomIllustrationIndex = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderTwoTierFooter(
    book: ParsedEpubBook,
    chapterIndex: Int,
    currentBlockIndex: Int,
    bgColor: Color,
    footerColor: Color
) {
    val chap = book.chapters.getOrNull(chapterIndex) ?: book.chapters.firstOrNull()
    val chapBlockCount = (chap?.blockCount ?: 1).coerceAtLeast(1)
    val posInChap = (currentBlockIndex - (chap?.startBlockIndex ?: 0)).coerceIn(0, chapBlockCount)
    val chapRatio = (posInChap.toFloat() / chapBlockCount.toFloat()).coerceIn(0f, 1f)

    val chapWordsLeft = ((chap?.wordCount ?: 0) * (1f - chapRatio)).toInt().coerceAtLeast(0)
    val chapMinsLeft = max(1, chapWordsLeft / 250)

    val wordsReadTotal = (chap?.cumulativeWordsBefore ?: 0) + ((chap?.wordCount ?: 0) * chapRatio).toInt()
    val bookWordsLeft = (book.totalWords - wordsReadTotal).coerceAtLeast(0)
    val bookMinsLeft = max(1, bookWordsLeft / 250)
    val bookTimeLabel = if (bookMinsLeft >= 60) {
        "${bookMinsLeft / 60}h ${bookMinsLeft % 60}m left"
    } else {
        "$bookMinsLeft min left"
    }

    val chapTotalPages = max(1, (chap?.wordCount ?: 275) / 275)
    val chapCurrentPage = ((chapRatio * chapTotalPages).toInt() + 1).coerceIn(1, chapTotalPages)
    val bookTotalPages = max(1, book.totalWords / 275)
    val bookCurrentPage = ((wordsReadTotal.toFloat() / book.totalWords.coerceAtLeast(1)) * bookTotalPages)
        .toInt()
        .coerceIn(1, bookTotalPages)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("$chapMinsLeft min left", color = footerColor, fontSize = 10.sp, maxLines = 1)
            Text(bookTimeLabel, color = footerColor, fontSize = 10.sp, maxLines = 1)
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "${chap?.title ?: book.title} · $chapCurrentPage/$chapTotalPages",
                color = footerColor,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 62.dp)
            )
            Text(
                text = "$bookCurrentPage/$bookTotalPages",
                color = footerColor,
                fontSize = 10.sp,
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        }
    }
}

@Composable
private fun OverlayToolButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp)
    }
}

@Composable
private fun OverlayToolButtonText(
    symbol: String,
    label: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(symbol, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp)
    }
}
