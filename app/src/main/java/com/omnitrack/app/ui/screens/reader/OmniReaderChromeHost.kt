package com.omnitrack.app.ui.screens.reader

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderMenuAction
import com.omnitrack.app.data.reader.ReaderMenuLayoutConfig
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.ui.screens.audiobook.AudiobookInReaderHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Extracted Reader Chrome (Top Bar, Bottom Bar, Customizable Menu Action Dispatcher,
 * In-Reader Audiobook Host, and Fullscreen Menu Editor) so `OmniReaderLoadedContent` stays
 * comfortably below Android ART's 16,384 DEX instruction JIT ceiling (0 compiler limit alerts).
 */
@Composable
internal fun BoxScope.OmniReaderChromeHost(
    context: Context,
    scope: CoroutineScope,
    epubUri: String,
    mediaId: Long,
    mediaItem: MediaItemEntity?,
    activeSession: EpubBookSession,
    blocks: List<EpubBlock>,
    currentChapterIndex: Int,
    readiumChapterIndex: Int,
    overallProgressFraction: Float,
    liveReaderSettings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    prefManager: PreferenceManager,
    listState: LazyListState,
    continuousLeadingOffset: Int,
    isCurrentPositionBookmarked: Boolean,
    showOverlay: Boolean,
    onShowOverlayChange: (Boolean) -> Unit,
    showTopOverflowMenu: Boolean,
    onShowTopOverflowMenuChange: (Boolean) -> Unit,
    showAudiobookControls: Boolean,
    onShowAudiobookControlsChange: (Boolean) -> Unit,
    showListenChooser: Boolean,
    onShowListenChooserChange: (Boolean) -> Unit,
    showMenuEditor: Boolean,
    onShowMenuEditorChange: (Boolean) -> Unit,
    readerFooterHeightDp: Dp,
    readerBottomOverlayHeightDp: Dp,
    onReaderBottomOverlayHeightChanged: (Dp) -> Unit,
    onAudiobookDockedHeightChanged: (Dp) -> Unit,
    ttsState: ReaderTtsUiState,
    ttsController: ReaderTtsController,
    showTtsControls: Boolean,
    isTtsScreenLocked: Boolean,
    onShowTtsControlsChange: (Boolean) -> Unit,
    onShowTtsConfirmDialogChange: (Boolean) -> Unit,
    onStartOrFocusReadAloud: () -> Unit,
    onShowBookInfoChange: (Boolean) -> Unit,
    onNavOverlayInitialTabChange: (Int?) -> Unit,
    onSearchInitialQueryChange: (String) -> Unit,
    onShowSearchChange: (Boolean) -> Unit,
    onShowNameReplacementChange: (Boolean) -> Unit,
    onShowTypographySheetChange: (Boolean) -> Unit,
    onShowAutoScrollSheetChange: (Boolean) -> Unit,
    onShowRsvpOverlayChange: (Boolean) -> Unit,
    onShowPositionHistoryPopupChange: (Boolean) -> Unit,
    onRecordCurrentPositionInHistory: () -> Unit,
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit,
    onScrubTargetChapterLoaded: (targetCh: Int, targetBlk: Int, loaded: ParsedChapterContent) -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenDetails: ((Long) -> Unit)?,
    onOpenReaderSettings: () -> Unit,
    onOpenBackupImport: () -> Unit = {},
    onBack: () -> Unit,
    readiumEnabled: Boolean,
    showReadiumSwitch: Boolean,
    readiumController: ReadiumReaderController?,
    onToggleReadiumEngine: (Boolean) -> Unit,
    externalHudNotice: Pair<String, Int>? = null,
    isReaderPositionSettled: Boolean = true
) {
    val menuLayout = remember(liveReaderSettings.readerMenuLayoutJson) {
        ReaderMenuLayoutConfig.decode(liveReaderSettings.readerMenuLayoutJson)
    }
    val effectiveChapterIdx = if (readiumEnabled) readiumChapterIndex else currentChapterIndex
    val audiobookApp = remember(context) { context.applicationContext as OmniTrackApplication }
    val audiobookActiveNow = audiobookApp.audiobookController.uiState.value.isPlaying
    var showInReaderSettings by remember { mutableStateOf(false) }
    var showInReaderNameReplacement by remember { mutableStateOf(false) }

    // Instant zero-queue HUD notice (replaces slow stacked Android Toasts on rapid Theme/toggle taps)
    var quickNoticeText by remember { mutableStateOf<String?>(null) }
    var quickNoticeNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(externalHudNotice?.second) {
        val msg = externalHudNotice?.first
        if (!msg.isNullOrBlank()) {
            quickNoticeText = msg
            quickNoticeNonce++
        }
    }
    LaunchedEffect(quickNoticeNonce) {
        if (quickNoticeText != null) {
            delay(1350L)
            quickNoticeText = null
        }
    }
    fun showInstantNotice(msg: String) {
        quickNoticeText = msg
        quickNoticeNonce++
    }

    var showTtsCacheFromMenu by remember { mutableStateOf(false) }

    val dispatchReaderMenuAction: (ReaderMenuAction) -> Unit = { action ->
        when (action) {
            ReaderMenuAction.READIUM -> onToggleReadiumEngine(!readiumEnabled)
            ReaderMenuAction.REPLACE -> { onShowOverlayChange(false); onShowNameReplacementChange(true) }
            ReaderMenuAction.ART -> { onShowOverlayChange(false); onNavOverlayInitialTabChange(4) }
            ReaderMenuAction.FONT -> { onShowOverlayChange(false); onShowTypographySheetChange(true) }
            ReaderMenuAction.SEARCH -> { onShowOverlayChange(false); onSearchInitialQueryChange(""); onShowSearchChange(true) }
            ReaderMenuAction.LISTEN -> {
                onShowOverlayChange(false)
                when {
                    ttsState.isActive -> onShowTtsControlsChange(true)
                    audiobookApp.audiobookController.uiState.value.isPlaying -> onShowAudiobookControlsChange(true)
                    else -> onShowListenChooserChange(true)
                }
            }
            ReaderMenuAction.THEME -> {
                val (updated, label) = if (liveReaderSettings.useCinematicReaderBackground) {
                    liveReaderSettings.copy(
                        useCinematicReaderBackground = false,
                        bgColorHex = "#000000",
                        textColorHex = "#EAEAEA"
                    ) to "OLED Black"
                } else {
                    when (liveReaderSettings.bgColorHex.uppercase()) {
                        "#000000" -> liveReaderSettings.copy(bgColorHex = "#121212", textColorHex = "#E4E4E7") to "Dark"
                        "#121212" -> liveReaderSettings.copy(bgColorHex = "#1A1612", textColorHex = "#E8DFD1") to "Warm Dark"
                        "#1A1612" -> liveReaderSettings.copy(bgColorHex = "#F4ECD8", textColorHex = "#2B2118") to "Sepia"
                        "#F4ECD8" -> liveReaderSettings.copy(bgColorHex = "#FAFAFA", textColorHex = "#18181B") to "Paper"
                        else -> liveReaderSettings.copy(
                            useCinematicReaderBackground = true,
                            bgColorHex = "#000000",
                            textColorHex = "#FFFFFF"
                        ) to "Cinematic"
                    }
                }
                onUpdateLiveSettings(updated)
                scope.launch { prefManager.setReaderThemeSettings(updated) }
                showInstantNotice("Theme · $label")
            }
            ReaderMenuAction.AUTO_SCROLL -> { onShowOverlayChange(false); onShowAutoScrollSheetChange(true) }
            ReaderMenuAction.BOOKMARKS -> { onShowOverlayChange(false); onNavOverlayInitialTabChange(1) }
            ReaderMenuAction.CONTENTS -> { onShowOverlayChange(false); onNavOverlayInitialTabChange(0) }
            ReaderMenuAction.HIGHLIGHTS -> { onShowOverlayChange(false); onNavOverlayInitialTabChange(2) }
            ReaderMenuAction.NOTES -> { onShowOverlayChange(false); onNavOverlayInitialTabChange(3) }
            ReaderMenuAction.READ_ALOUD -> onStartOrFocusReadAloud()
            ReaderMenuAction.TTS_CACHE -> {
                onShowOverlayChange(false)
                showTtsCacheFromMenu = true
            }
            ReaderMenuAction.AUDIOBOOK -> {
                onShowOverlayChange(false)
                onShowAudiobookControlsChange(true)
            }
            ReaderMenuAction.CINEMATIC -> {
                val nextCin = !liveReaderSettings.useCinematicReaderBackground
                val updated = liveReaderSettings.copy(
                    useCinematicReaderBackground = nextCin,
                    textColorHex = if (nextCin) "#FFFFFF" else liveReaderSettings.textColorHex
                )
                onUpdateLiveSettings(updated)
                scope.launch { prefManager.setReaderThemeSettings(updated) }
                showInstantNotice(if (nextCin) "Cinematic · ON" else "Cinematic · OFF")
            }
            ReaderMenuAction.CONTINUOUS -> {
                if (readiumEnabled) {
                    showInstantNotice("Continuous Scroll is Native reader only")
                } else {
                    val nextCont = !liveReaderSettings.continuousChapterScroll
                    val updated = liveReaderSettings.copy(continuousChapterScroll = nextCont)
                    onUpdateLiveSettings(updated)
                    scope.launch { prefManager.setReaderThemeSettings(updated) }
                    showInstantNotice("Continuous Scroll · ${if (nextCont) "ON" else "OFF"}")
                }
            }
            ReaderMenuAction.RSVP -> {
                onShowOverlayChange(false)
                onShowRsvpOverlayChange(true)
            }
            ReaderMenuAction.BOOK_INFO -> { onShowOverlayChange(false); onShowBookInfoChange(true) }
            ReaderMenuAction.DETAILS -> {
                onShowOverlayChange(false)
                if (mediaId > 0L && onOpenDetails != null) {
                    onOpenDetails(mediaId)
                } else {
                    showInstantNotice("Link this book to a Library entry to view Details")
                }
            }
            ReaderMenuAction.KEEP_AWAKE -> {
                val nextAwake = !liveReaderSettings.keepScreenAwake
                val updated = liveReaderSettings.copy(keepScreenAwake = nextAwake)
                onUpdateLiveSettings(updated)
                scope.launch { prefManager.setReaderThemeSettings(updated) }
                showInstantNotice(if (nextAwake) "Keep Screen Awake · ON" else "Keep Screen Awake · OFF")
            }
            ReaderMenuAction.QUICK_BOOKMARK -> onToggleBookmark()
            ReaderMenuAction.HISTORY -> { onShowOverlayChange(false); onShowPositionHistoryPopupChange(true) }
            ReaderMenuAction.PREV_CHAPTER -> {
                if (effectiveChapterIdx > 0) {
                    onNavigateToChapter(effectiveChapterIdx - 1, 0, 0, false)
                } else {
                    showInstantNotice("Already on first chapter")
                }
            }
            ReaderMenuAction.NEXT_CHAPTER -> {
                if (effectiveChapterIdx < activeSession.chapters.lastIndex) {
                    onNavigateToChapter(effectiveChapterIdx + 1, 0, 0, false)
                } else {
                    showInstantNotice("Already on last chapter")
                }
            }
            ReaderMenuAction.SETTINGS -> { onShowOverlayChange(false); showInReaderSettings = true }
        }
    }

    ReaderTopBarOverlay(
        visible = showOverlay && !ttsState.isActive,
        bookTitle = activeSession.title,
        keepScreenAwake = liveReaderSettings.keepScreenAwake,
        showOverflowMenu = showTopOverflowMenu,
        onToggleOverflowMenu = onShowTopOverflowMenuChange,
        onBack = onBack,
        onOpenBookInfo = { onShowOverlayChange(false); onShowBookInfoChange(true) },
        onToggleKeepScreenAwake = {
            val updated = liveReaderSettings.copy(keepScreenAwake = !liveReaderSettings.keepScreenAwake)
            onUpdateLiveSettings(updated)
            scope.launch { prefManager.setReaderThemeSettings(updated) }
        },
        onOpenReaderSettings = {
            onShowOverlayChange(false)
            showInReaderSettings = true
        },
        menuLayout = menuLayout,
        onDispatchAction = dispatchReaderMenuAction,
        onOpenEditMenu = {
            onShowOverlayChange(false)
            onShowMenuEditorChange(true)
        },
        readiumEnabled = readiumEnabled,
        showReadiumSwitch = showReadiumSwitch,
        cinematicEnabled = liveReaderSettings.useCinematicReaderBackground,
        continuousEnabled = liveReaderSettings.continuousChapterScroll && !readiumEnabled,
        modifier = Modifier.align(Alignment.TopCenter)
    )

    ReaderBottomControlsOverlay(
        visible = showOverlay && !ttsState.isActive,
        overallProgressFraction = overallProgressFraction,
        chapters = activeSession.chapters,
        currentChapterIndex = effectiveChapterIdx,
        isCurrentPositionBookmarked = isCurrentPositionBookmarked,
        onPrevChapter = {
            if (effectiveChapterIdx > 0) {
                onNavigateToChapter(effectiveChapterIdx - 1, 0, 0, false)
            }
        },
        onNextChapter = {
            if (effectiveChapterIdx < activeSession.chapters.lastIndex) {
                onNavigateToChapter(effectiveChapterIdx + 1, 0, 0, false)
            }
        },
        onCommitScrubFraction = { frac ->
            onRecordCurrentPositionInHistory()
            val totalCh = activeSession.chapters.size.coerceAtLeast(1)
            val wordCounts = activeSession.getCachedIndex()?.chapterWordCounts
            val (targetCh, innerFrac) = com.omnitrack.app.data.reader.ReaderProgressCalculator
                .resolveChapterAndFractionForBookProgress(
                    bookFraction = frac,
                    chapterWordCounts = wordCounts,
                    totalChapters = totalCh
                )
            if (readiumEnabled) {
                if (wordCounts != null && wordCounts.isNotEmpty()) {
                    readiumController?.goChapterProgression(targetCh, innerFrac.toDouble())
                } else {
                    readiumController?.goFraction(frac)
                }
            } else {
                if (targetCh != currentChapterIndex) {
                    scope.launch {
                        val loaded = withContext(Dispatchers.IO) { activeSession.loadChapter(targetCh) }
                        val weights = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBlockWeights(loaded.blocks)
                        val targetBlk = com.omnitrack.app.data.reader.ReaderProgressCalculator
                            .resolveBlockIndexForChapterFraction(weights, innerFrac)
                        onScrubTargetChapterLoaded(targetCh, targetBlk, loaded)
                        launch(Dispatchers.IO) { activeSession.prefetchAdjacent(targetCh) }
                    }
                } else if (blocks.isNotEmpty()) {
                    val weights = com.omnitrack.app.data.reader.ReaderProgressCalculator.computeBlockWeights(blocks)
                    val targetBlk = com.omnitrack.app.data.reader.ReaderProgressCalculator
                        .resolveBlockIndexForChapterFraction(weights, innerFrac)
                    scope.launch { listState.scrollToItem(continuousLeadingOffset + targetBlk) }
                }
            }
        },
        onOpenMore = { onShowOverlayChange(false); showInReaderSettings = true },
        onOpenNameReplacement = { onShowOverlayChange(false); onShowNameReplacementChange(true) },
        onOpenArt = { onShowOverlayChange(false); onNavOverlayInitialTabChange(4) },
        onOpenFont = { onShowOverlayChange(false); onShowTypographySheetChange(true) },
        onOpenSearch = { onShowOverlayChange(false); onSearchInitialQueryChange(""); onShowSearchChange(true) },
        onSpeak = {
            onShowOverlayChange(false)
            when {
                ttsState.isActive -> onShowTtsControlsChange(true)
                audiobookApp.audiobookController.uiState.value.isPlaying -> onShowAudiobookControlsChange(true)
                else -> onShowListenChooserChange(true)
            }
        },
        onSpeakLongClick = {
            onShowOverlayChange(false)
            onShowListenChooserChange(true)
        },
        speakActive = ttsState.isActive || audiobookActiveNow,
        onCycleTheme = { dispatchReaderMenuAction(ReaderMenuAction.THEME) },
        onOpenAutoScroll = { onShowOverlayChange(false); onShowAutoScrollSheetChange(true) },
        onOpenBookmarks = { onShowOverlayChange(false); onNavOverlayInitialTabChange(1) },
        onOpenContents = { onShowOverlayChange(false); onNavOverlayInitialTabChange(0) },
        showReadiumSwitch = showReadiumSwitch,
        readiumEnabled = readiumEnabled,
        cinematicEnabled = liveReaderSettings.useCinematicReaderBackground,
        continuousEnabled = liveReaderSettings.continuousChapterScroll && !readiumEnabled,
        keepAwakeEnabled = liveReaderSettings.keepScreenAwake,
        ttsActive = ttsState.isActive,
        audiobookActive = audiobookActiveNow,
        onToggleReadium = onToggleReadiumEngine,
        menuLayout = menuLayout,
        onDispatchAction = dispatchReaderMenuAction,
        onBottomBarHeightChanged = onReaderBottomOverlayHeightChanged,
        modifier = Modifier.align(Alignment.BottomCenter)
    )

    val coverFallback = resolveReaderCinematicCoverModel(mediaItem, activeSession.coverPath)

    AudiobookInReaderHost(
        epubUri = epubUri,
        mediaId = mediaId,
        epubChapters = activeSession.chapters,
        currentReaderChapterIndex = if (readiumEnabled) readiumChapterIndex else currentChapterIndex,
        totalReaderChapters = activeSession.chapters.size,
        fallbackCoverModel = coverFallback,
        showControls = showAudiobookControls,
        onShowControlsChange = onShowAudiobookControlsChange,
        showListenChooser = showListenChooser,
        onShowListenChooserChange = onShowListenChooserChange,
        onStartOrFocusTts = onStartOrFocusReadAloud,
        onReaderNavigateToChapter = { targetCh -> onNavigateToChapter(targetCh, 0, 0, false) },
        onDockedBarHeightChanged = onAudiobookDockedHeightChanged,
        readerFooterHeightDp = readerFooterHeightDp,
        readerBottomOverlayHeightDp = if (showOverlay && !ttsState.isActive) readerBottomOverlayHeightDp else 0.dp,
        bottomFooterVisible = !(ttsState.isActive && showTtsControls) && !isTtsScreenLocked,
        ttsActive = ttsState.isActive,
        onStopTts = { ttsController.stop() },
        isReaderPositionSettled = isReaderPositionSettled
    )

    if (showMenuEditor) {
        ReaderMenuEditorSheet(
            currentConfig = menuLayout,
            coverModel = coverFallback,
            useCinematicBackdrop = liveReaderSettings.useCinematicReaderBackground,
            onSave = { saved ->
                val updated = liveReaderSettings.copy(readerMenuLayoutJson = saved.encode())
                onUpdateLiveSettings(updated)
                scope.launch { prefManager.setReaderThemeSettings(updated) }
            },
            onDismiss = { onShowMenuEditorChange(false) }
        )
    }

    // Mount ReaderSettingsScreen as an opaque full-screen overlay inside the reader so the open
    // EPUB session, LazyListState, and Readium WebView stay 100% alive (0ms return, zero reload).
    if (showInReaderSettings) {
        BackHandler(enabled = !showInReaderNameReplacement) {
            com.omnitrack.app.util.DebugBreadcrumbLog.record("BACK", "ReaderSettings", "close_settings", "open", "reader")
            showInReaderSettings = false
        }
        Surface(
            color = com.omnitrack.app.ui.theme.AmoledBlack,
            modifier = Modifier.fillMaxSize()
        ) {
            com.omnitrack.app.ui.screens.settings.ReaderSettingsScreen(
                onBack = {
                    com.omnitrack.app.util.DebugBreadcrumbLog.record("BACK", "ReaderSettings", "close_settings", "open", "reader")
                    showInReaderSettings = false
                },
                onOpenBackupImport = {
                    showInReaderSettings = false
                    onOpenBackupImport()
                },
                onOpenGlobalNameReplacement = {
                    com.omnitrack.app.util.DebugBreadcrumbLog.record("NAV", "ReaderSettings", "open_name_replace", "settings", "name_replace")
                    showInReaderNameReplacement = true
                },
                onToggleReadiumEngine = onToggleReadiumEngine,
                readiumEnabledOverride = readiumEnabled
            )
        }
    }

    if (showInReaderNameReplacement) {
        BackHandler {
            com.omnitrack.app.util.DebugBreadcrumbLog.record("BACK", "NameReplacement", "close_to_settings", "name_replace", "settings")
            showInReaderNameReplacement = false
        }
        ReaderNameReplacementScreen(
            bookTitle = null,
            bookRuleKey = null,
            coverModel = null,
            onDismiss = {
                com.omnitrack.app.util.DebugBreadcrumbLog.record("BACK", "NameReplacement", "close_to_settings", "name_replace", "settings")
                showInReaderNameReplacement = false
            }
        )
    }

    if (showTtsCacheFromMenu) {
        ReaderTtsCacheManagerDialog(onDismiss = { showTtsCacheFromMenu = false })
    }

    // Instant live floating HUD notice (replaces slow Android Toast queueing)
    AnimatedVisibility(
        visible = quickNoticeText != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(top = 64.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xEE0B0B0D))
                .border(0.75.dp, com.omnitrack.app.ui.theme.AccentGold.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = quickNoticeText.orEmpty(),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
