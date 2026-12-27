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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.audiobook.AudiobookOmnibusMatcher
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookSyncMode
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.data.audiobook.LocalAudiobookScanner
import com.omnitrack.app.data.preferences.PreferenceManager
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Self-contained In-Reader Audiobook & Unified Listen Chooser Host:
 * - Supports single audiobooks AND multi-volume Omnibus EPUBs (multiple `.m4b` files per EPUB).
 * - Syncs Reader <-> Audio chapters bidirectionally (auto-switching omnibus volumes when crossing
 *   volume boundaries and auto-advancing to the next volume when a book ends).
 * - Renders the unified Read Aloud / Audiobook chooser sheet (triggered from the bottom Speak
 *   button), plus Compact Dock / Minimal Strip cleanly lifted above the chapter stats footer.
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
    showListenChooser: Boolean,
    onShowListenChooserChange: (Boolean) -> Unit,
    onStartOrFocusTts: () -> Unit,
    onReaderNavigateToChapter: (Int) -> Unit,
    onDockedBarHeightChanged: (Dp) -> Unit = {},
    bottomFooterVisible: Boolean = true,
    ttsActive: Boolean = false,
    onStopTts: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val controller = app.audiobookController
    val repository = app.repository
    val prefManager = app.preferenceManager
    val scope = rememberCoroutineScope()

    val settings by prefManager.audiobookSettings.collectAsState(initial = PreferenceManager.cachedAudiobookSettings)
    val playerState by controller.uiState.collectAsState()
    val linkedByEpub by remember(epubUri) { repository.observeAudiobooksForEpub(epubUri) }.collectAsState(initial = emptyList())
    val linkedByMedia by remember(mediaId) {
        if (mediaId > 0L) repository.observeAudiobooksForMedia(mediaId) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val linkedVolumes = remember(linkedByEpub, linkedByMedia) {
        AudiobookOmnibusMatcher.sortVolumes((linkedByEpub + linkedByMedia).distinctBy { it.uri })
    }
    val allScannedAudiobooks by remember(repository) { repository.observeAllAudiobooks() }.collectAsState(initial = emptyList())

    val activeUri = playerState.audiobookUri
    val bookmarks by remember(activeUri) {
        if (!activeUri.isNullOrBlank()) repository.observeAudiobookBookmarks(activeUri) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    var expandedFullSheet by remember { mutableStateOf(false) }
    var lastSyncedReaderChapter by remember(epubUri) { mutableIntStateOf(currentReaderChapterIndex) }

    val relocateAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        controller.relocateActiveAudiobook(pickedUri)
        Toast.makeText(context, "Audiobook file relinked", Toast.LENGTH_SHORT).show()
    }

    val addAudiobooksLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { pickedUris ->
        if (pickedUris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            var firstImported: com.omnitrack.app.data.db.entity.LocalAudiobookEntity? = null
            var count = 0
            for (pickedUri in pickedUris) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val imported = LocalAudiobookScanner.importSingleAudiobookFile(
                    context = context,
                    uri = pickedUri,
                    repository = repository,
                    mediaId = mediaId.takeIf { it > 0L },
                    epubUri = epubUri,
                    replaceExistingLinks = false
                )
                if (imported != null) {
                    if (firstImported == null) firstImported = imported
                    count++
                }
            }
            if (firstImported != null) {
                if (ttsActive) onStopTts()
                controller.openAndPlay(firstImported, autoPlay = true)
                onShowControlsChange(true)
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
                val msg = if (count > 1) "Added $count audiobooks to this book" else "Audiobook attached: ${firstImported.displayTitle}"
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not open audio file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val replaceAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        scope.launch {
            val prevUri = controller.uiState.value.audiobookUri
            val imported = LocalAudiobookScanner.importSingleAudiobookFile(
                context = context,
                uri = pickedUri,
                repository = repository,
                mediaId = mediaId.takeIf { it > 0L },
                epubUri = epubUri,
                replaceExistingLinks = false
            )
            if (imported != null) {
                if (prevUri != null && prevUri != imported.uri) {
                    repository.updateAudiobookLinks(prevUri, null, null)
                }
                if (ttsActive) onStopTts()
                controller.openAndPlay(imported, autoPlay = true)
                onShowControlsChange(true)
                Toast.makeText(context, "Replaced with ${imported.displayTitle}", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not open audio file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Mutual audio exclusion: never let Read Aloud (TTS) and Audiobook talk over each other
    LaunchedEffect(ttsActive) {
        if (ttsActive && controller.uiState.value.isPlaying) {
            controller.pause()
        }
    }
    LaunchedEffect(playerState.isPlaying) {
        if (playerState.isPlaying && ttsActive) {
            onStopTts()
        }
    }

    // Report docked bar height so the reader canvas lifts its bottom content above the docked strip
    val dockedVisible = playerState.hasActiveBook && !expandedFullSheet && (showControls || playerState.isPlaying)
    val dockedHeightDp = when {
        !dockedVisible -> 0.dp
        settings.playerStyle == AudiobookPlayerStyle.MINIMAL_STRIP -> 56.dp
        else -> 112.dp
    }
    LaunchedEffect(dockedHeightDp) {
        onDockedBarHeightChanged(dockedHeightDp)
    }

    // When user directly opens Audiobook controls: select the best omnibus volume for the current chapter
    LaunchedEffect(showControls) {
        if (showControls) {
            val matchedVol = AudiobookOmnibusMatcher.findBestVolumeForReaderChapter(linkedVolumes, currentReaderChapterIndex)
            val activeBelongsToThisBook = playerState.hasActiveBook &&
                linkedVolumes.any { it.uri == playerState.audiobookUri }
            if (activeBelongsToThisBook) {
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
            } else if (matchedVol != null) {
                if (ttsActive) onStopTts()
                controller.openAndPlay(matchedVol, autoPlay = true)
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
            } else if (playerState.hasActiveBook) {
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
            } else {
                onShowControlsChange(false)
                onShowListenChooserChange(true)
            }
        }
    }

    // Reader -> Audio chapter sync (only on real chapter changes after opening; auto-switches omnibus volumes)
    LaunchedEffect(currentReaderChapterIndex, linkedVolumes) {
        if (currentReaderChapterIndex == lastSyncedReaderChapter) return@LaunchedEffect
        lastSyncedReaderChapter = currentReaderChapterIndex
        val st = controller.uiState.value
        if (st.hasActiveBook &&
            (st.epubUri == epubUri || (mediaId > 0L && st.mediaId == mediaId))
        ) {
            controller.syncFromReaderChapter(currentReaderChapterIndex, linkedVolumes)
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

    DisposableEffect(Unit) {
        onDispose {
            onDockedBarHeightChanged(0.dp)
            controller.onLeaveReader()
        }
    }

    // Unified Listen & Read Aloud chooser sheet (opened from bottom Speak button)
    if (showListenChooser) {
        ReaderListenChooserSheet(
            currentReaderChapterIndex = currentReaderChapterIndex,
            ttsActive = ttsActive,
            activeAudiobookUri = playerState.audiobookUri,
            isAudiobookPlaying = playerState.isPlaying,
            linkedVolumes = linkedVolumes,
            allScannedAudiobooks = allScannedAudiobooks,
            useCinematicBackdrop = settings.useCinematicBackdrop,
            coverModel = fallbackCoverModel,
            onDismiss = { onShowListenChooserChange(false) },
            onStartOrFocusTts = {
                if (playerState.isPlaying) controller.pause()
                onStartOrFocusTts()
            },
            onStopTts = onStopTts,
            onPlayAudiobook = { vol ->
                if (ttsActive) onStopTts()
                controller.openAndPlay(vol, autoPlay = true)
                onShowControlsChange(true)
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
            },
            onAddAudiobookFiles = { addAudiobooksLauncher.launch(arrayOf("audio/*", "*/*")) },
            onLinkExistingAudiobook = { ab ->
                scope.launch {
                    repository.updateAudiobookLinks(ab.uri, mediaId.takeIf { it > 0L } ?: ab.mediaId, epubUri)
                    if (ttsActive) onStopTts()
                    controller.openAndPlay(ab.copy(mediaId = mediaId.takeIf { it > 0L } ?: ab.mediaId, epubUri = epubUri), autoPlay = true)
                    onShowControlsChange(true)
                    if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
                }
            },
            onUnlinkAudiobook = { vol ->
                scope.launch {
                    repository.updateAudiobookLinks(vol.uri, null, null)
                    if (controller.uiState.value.audiobookUri == vol.uri) {
                        controller.stopAndClose()
                    }
                    Toast.makeText(context, "Unlinked ${vol.displayTitle}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (!playerState.hasActiveBook) return

    val footerClearance = if (bottomFooterVisible) 34.dp else 0.dp

    if (expandedFullSheet) {
        AudiobookFullPlayerSheet(
            state = playerState,
            settings = settings,
            bookmarks = bookmarks,
            linkedVolumes = linkedVolumes,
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
            onMatchCurrentChapter = {
                controller.matchCurrentReaderChapter(currentReaderChapterIndex)
                Toast.makeText(context, "Synced audio chapter to book Ch. ${currentReaderChapterIndex + 1}", Toast.LENGTH_SHORT).show()
            },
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
            onSwitchVolume = { vol -> controller.openAndPlay(vol, autoPlay = true) },
            onAddAudiobookFiles = { addAudiobooksLauncher.launch(arrayOf("audio/*", "*/*")) },
            onReplaceAudiobookFile = { replaceAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
            onUnlinkActiveVolume = {
                val uri = playerState.audiobookUri
                if (uri != null) {
                    scope.launch {
                        repository.updateAudiobookLinks(uri, null, null)
                        expandedFullSheet = false
                        onShowControlsChange(false)
                        controller.stopAndClose()
                        Toast.makeText(context, "Audiobook unlinked from this book", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onRelocateFile = { relocateAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
            onStopAndClose = {
                expandedFullSheet = false
                onShowControlsChange(false)
                controller.stopAndClose()
            },
            modifier = Modifier.fillMaxSize()
        )
    } else if (dockedVisible) {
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
                    bottomFooterClearanceDp = footerClearance,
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
                    onRelocateFile = { relocateAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
                    bottomFooterClearanceDp = footerClearance,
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

    val activeMediaId = playerState.mediaId
    val activeEpubUri = playerState.epubUri
    val siblingByMedia by remember(activeMediaId) {
        if (activeMediaId != null && activeMediaId > 0L) repository.observeAudiobooksForMedia(activeMediaId) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val siblingByEpub by remember(activeEpubUri) {
        if (!activeEpubUri.isNullOrBlank()) repository.observeAudiobooksForEpub(activeEpubUri) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val linkedVolumes = remember(siblingByMedia, siblingByEpub) {
        AudiobookOmnibusMatcher.sortVolumes((siblingByMedia + siblingByEpub).distinctBy { it.uri })
    }

    val relocateGlobalLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        controller.relocateActiveAudiobook(pickedUri)
        Toast.makeText(context, "Audiobook file relinked", Toast.LENGTH_SHORT).show()
    }

    val addGlobalLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { pickedUris ->
        if (pickedUris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            var count = 0
            for (pickedUri in pickedUris) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val imported = LocalAudiobookScanner.importSingleAudiobookFile(
                    context = context,
                    uri = pickedUri,
                    repository = repository,
                    mediaId = activeMediaId,
                    epubUri = activeEpubUri,
                    replaceExistingLinks = false
                )
                if (imported != null) count++
            }
            if (count > 0) Toast.makeText(context, "Added $count audiobook(s)", Toast.LENGTH_SHORT).show()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AudiobookFullPlayerSheet(
            state = playerState,
            settings = settings,
            bookmarks = bookmarks,
            linkedVolumes = linkedVolumes,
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
            onSwitchVolume = { vol -> controller.openAndPlay(vol, autoPlay = true) },
            onAddAudiobookFiles = if (activeMediaId != null || !activeEpubUri.isNullOrBlank()) {
                { addGlobalLauncher.launch(arrayOf("audio/*", "*/*")) }
            } else null,
            onRelocateFile = { relocateGlobalLauncher.launch(arrayOf("audio/*", "*/*")) },
            onStopAndClose = {
                onDismiss()
                controller.stopAndClose()
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
