package com.omnitrack.app.ui.screens.audiobook

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookSettings
import com.omnitrack.app.data.audiobook.AudiobookSyncMode
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.data.audiobook.LocalAudiobookScanner
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Self-contained In-Reader Audiobook Host:
 * - Auto-detects any audiobook linked to the open [epubUri] or [mediaId].
 * - Syncs Reader <-> Audio chapters bidirectionally using the per-book sync mode & offset.
 * - Renders the chosen docked player style (Compact Dock / Minimal Strip) or expands into the
 *   Full Cover Sheet (with Cinematic backdrop & Settings theme), plus handles file attach/change.
 */
@Composable
fun BoxScope.AudiobookInReaderHost(
    epubUri: String,
    mediaId: Long,
    currentReaderChapterIndex: Int,
    totalReaderChapters: Int,
    fallbackCoverModel: String?,
    showControls: Boolean,
    onShowControlsChange: (Boolean) -> Unit,
    onReaderNavigateToChapter: (Int) -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val controller = app.audiobookController
    val repository = app.repository
    val prefManager = app.preferenceManager
    val scope = rememberCoroutineScope()

    val settings by prefManager.audiobookSettings.collectAsState(initial = PreferenceManager.cachedAudiobookSettings)
    val playerState by controller.uiState.collectAsState()
    val linkedByEpub by remember(epubUri) { repository.observeAudiobookForEpub(epubUri) }.collectAsState(initial = null)
    val linkedByMedia by remember(mediaId) {
        if (mediaId > 0L) repository.observeAudiobookForMedia(mediaId) else flowOf(null)
    }.collectAsState(initial = null)
    val linkedBook = linkedByEpub ?: linkedByMedia

    val activeUri = playerState.audiobookUri
    val bookmarks by remember(activeUri) {
        if (!activeUri.isNullOrBlank()) repository.observeAudiobookBookmarks(activeUri) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    var expandedFullSheet by remember { mutableStateOf(false) }

    val attachAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scope.launch {
            val imported = LocalAudiobookScanner.importSingleAudiobookFile(
                context = context,
                uri = pickedUri,
                repository = repository,
                mediaId = mediaId.takeIf { it > 0L },
                epubUri = epubUri
            )
            if (imported != null) {
                controller.openAndPlay(imported, autoPlay = true)
                onShowControlsChange(true)
                Toast.makeText(context, "Audiobook attached: ${imported.displayTitle}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not open audio file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // When user opens Audiobook controls from the reader menu: start linked book or prompt to attach one
    LaunchedEffect(showControls) {
        if (showControls) {
            if (playerState.hasActiveBook) {
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
            } else if (linkedBook != null) {
                controller.openAndPlay(linkedBook, autoPlay = true)
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
            } else {
                onShowControlsChange(false)
                attachAudioLauncher.launch(arrayOf("audio/*", "*/*"))
            }
        }
    }

    // Reader -> Audio chapter sync
    LaunchedEffect(currentReaderChapterIndex, playerState.audiobookUri, playerState.syncMode, playerState.chapterSyncOffset) {
        if (playerState.hasActiveBook &&
            (playerState.epubUri == epubUri || (mediaId > 0L && playerState.mediaId == mediaId))
        ) {
            controller.syncFromReaderChapter(currentReaderChapterIndex)
        }
    }

    // Audio -> Reader chapter sync
    LaunchedEffect(controller, epubUri, mediaId, totalReaderChapters) {
        controller.audioChapterChangedEvents.collect { (uri, audioChIdx) ->
            val st = controller.uiState.value
            val matchesThisBook = st.audiobookUri == uri &&
                (st.epubUri == epubUri || (mediaId > 0L && st.mediaId == mediaId))
            if (matchesThisBook &&
                (st.syncMode == AudiobookSyncMode.FOLLOW_AUDIO || st.syncMode == AudiobookSyncMode.TWO_WAY)
            ) {
                val targetReaderCh = AudiobookTimeMath.audioToReaderChapter(
                    audioChapterIndex = audioChIdx,
                    offset = st.chapterSyncOffset,
                    readerChapterCount = totalReaderChapters
                )
                if (targetReaderCh != currentReaderChapterIndex) {
                    onReaderNavigateToChapter(targetReaderCh)
                }
            }
        }
    }

    // Respect user's background playback preference on leaving reader
    DisposableEffect(Unit) {
        onDispose { controller.onLeaveReader() }
    }

    if (!playerState.hasActiveBook) return

    if (expandedFullSheet) {
        AudiobookFullPlayerSheet(
            state = playerState,
            settings = settings,
            bookmarks = bookmarks,
            fallbackCoverModel = fallbackCoverModel,
            isInsideReader = true,
            onCollapse = { expandedFullSheet = false },
            onTogglePlayPause = { controller.togglePlayPause() },
            onSkipBack = { controller.skipBack() },
            onSkipForward = { controller.skipForward() },
            onPrevChapter = { controller.previousChapter() },
            onNextChapter = { controller.nextChapter() },
            onSeekChapterFraction = { controller.seekToChapterFraction(it) },
            onUndoJump = { controller.undoLastJump() },
            onSetSpeed = { controller.setPlaybackSpeed(it) },
            onSetSkipSilence = { controller.setSkipSilence(it) },
            onSetVoiceBoostDb = { controller.setVoiceBoostDb(it) },
            onSetNightLeveling = { controller.setNightLeveling(it) },
            onSetUsePerBookProfile = { controller.setUsePerBookProfile(it) },
            onSetChapterSyncOffset = { controller.setChapterSyncOffset(it) },
            onSetSyncMode = { controller.setSyncMode(it) },
            onUpdateSettings = { transform -> scope.launch { prefManager.updateAudiobookSettings(transform) } },
            onStartSleepMinutes = { controller.startSleepTimerMinutes(it) },
            onStartSleepEndOfChapter = { controller.startSleepEndOfChapter() },
            onExtendSleep = { controller.extendSleepTimer(10) },
            onCancelSleep = { controller.cancelSleepTimer() },
            onJumpToChapter = { controller.jumpToChapter(it) },
            onAddBookmark = { controller.addTimestampBookmark(it) },
            onJumpToBookmark = { controller.seekToGlobalPosition(it.positionMs) },
            onDeleteBookmark = { id -> scope.launch { repository.deleteAudiobookBookmarkById(id) } },
            onAttachAudiobookFile = { attachAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
            onStopAndClose = {
                expandedFullSheet = false
                onShowControlsChange(false)
                controller.stopAndClose()
            },
            modifier = Modifier.fillMaxSize()
        )
    } else if (showControls || playerState.isPlaying) {
        val cycleSpeed = {
            val presets = listOf(1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
            val next = presets.firstOrNull { it > playerState.playbackSpeed + 0.05f } ?: presets.first()
            controller.setPlaybackSpeed(next)
        }
        when (settings.playerStyle) {
            AudiobookPlayerStyle.MINIMAL_STRIP -> {
                AudiobookMinimalStrip(
                    state = playerState,
                    settings = settings,
                    onTogglePlayPause = { controller.togglePlayPause() },
                    onSkipBack = { controller.skipBack() },
                    onSkipForward = { controller.skipForward() },
                    onExpand = { expandedFullSheet = true },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
            else -> {
                AudiobookCompactDock(
                    state = playerState,
                    settings = settings,
                    onTogglePlayPause = { controller.togglePlayPause() },
                    onSkipBack = { controller.skipBack() },
                    onSkipForward = { controller.skipForward() },
                    onPrevChapter = { controller.previousChapter() },
                    onNextChapter = { controller.nextChapter() },
                    onCycleSpeed = cycleSpeed,
                    onOpenSleep = { expandedFullSheet = true },
                    onExpand = { expandedFullSheet = true },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}

/**
 * Global standalone Full Cover Player modal host mounted at the app root (opened from the Global
 * Mini-Bar or the Details `Listen` button).
 */
@Composable
fun AudiobookGlobalFullPlayerOverlay(
    visible: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val controller = app.audiobookController
    val repository = app.repository
    val prefManager = app.preferenceManager
    val scope = rememberCoroutineScope()

    val settings by prefManager.audiobookSettings.collectAsState(initial = PreferenceManager.cachedAudiobookSettings)
    val playerState by controller.uiState.collectAsState()
    if (!playerState.hasActiveBook) return

    val activeUri = playerState.audiobookUri
    val bookmarks by remember(activeUri) {
        if (!activeUri.isNullOrBlank()) repository.observeAudiobookBookmarks(activeUri) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    Box(modifier = Modifier.fillMaxSize()) {
        AudiobookFullPlayerSheet(
            state = playerState,
            settings = settings,
            bookmarks = bookmarks,
            isInsideReader = false,
            onCollapse = onDismiss,
            onTogglePlayPause = { controller.togglePlayPause() },
            onSkipBack = { controller.skipBack() },
            onSkipForward = { controller.skipForward() },
            onPrevChapter = { controller.previousChapter() },
            onNextChapter = { controller.nextChapter() },
            onSeekChapterFraction = { controller.seekToChapterFraction(it) },
            onUndoJump = { controller.undoLastJump() },
            onSetSpeed = { controller.setPlaybackSpeed(it) },
            onSetSkipSilence = { controller.setSkipSilence(it) },
            onSetVoiceBoostDb = { controller.setVoiceBoostDb(it) },
            onSetNightLeveling = { controller.setNightLeveling(it) },
            onSetUsePerBookProfile = { controller.setUsePerBookProfile(it) },
            onSetChapterSyncOffset = { controller.setChapterSyncOffset(it) },
            onSetSyncMode = { controller.setSyncMode(it) },
            onUpdateSettings = { transform -> scope.launch { prefManager.updateAudiobookSettings(transform) } },
            onStartSleepMinutes = { controller.startSleepTimerMinutes(it) },
            onStartSleepEndOfChapter = { controller.startSleepEndOfChapter() },
            onExtendSleep = { controller.extendSleepTimer(10) },
            onCancelSleep = { controller.cancelSleepTimer() },
            onJumpToChapter = { controller.jumpToChapter(it) },
            onAddBookmark = { controller.addTimestampBookmark(it) },
            onJumpToBookmark = { controller.seekToGlobalPosition(it.positionMs) },
            onDeleteBookmark = { id -> scope.launch { repository.deleteAudiobookBookmarkById(id) } },
            onAttachAudiobookFile = null,
            onStopAndClose = {
                onDismiss()
                controller.stopAndClose()
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
