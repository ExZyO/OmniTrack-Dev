package com.omnitrack.app.ui.screens.audiobook

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import com.omnitrack.app.data.audiobook.AudiobookChapterSyncMapper
import com.omnitrack.app.data.audiobook.AudiobookOmnibusMatcher
import com.omnitrack.app.data.audiobook.AudiobookPlayerStyle
import com.omnitrack.app.data.audiobook.AudiobookSyncMode
import com.omnitrack.app.data.audiobook.AudiobookTimeMath
import com.omnitrack.app.data.audiobook.LocalAudiobookScanner
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.reader.EpubChapterMeta
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Self-contained In-Reader Audiobook & Unified Listen Chooser Host:
 * - Supports single audiobooks AND multi-volume Omnibus EPUBs (multiple `.m4b` files per EPUB)
 *   with drag-to-reorder, Assign Start Chapter, Auto-Align, and safe Unlink+Undo.
 * - Compact Dock's Sleep (Night) button opens Sleep Timer directly on top of the reader.
 * - Docked bars sit cleanly above the exact measured chapter stats footer AND glide smoothly
 *   above the Reader Bottom Menu whenever it pops up.
 */
@Composable
fun BoxScope.AudiobookInReaderHost(
    epubUri: String,
    mediaId: Long,
    epubChapters: List<EpubChapterMeta> = emptyList(),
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
    readerFooterHeightDp: Dp = 44.dp,
    readerBottomOverlayHeightDp: Dp = 0.dp,
    bottomFooterVisible: Boolean = true,
    ttsActive: Boolean = false,
    onStopTts: () -> Unit = {},
    isReaderPositionSettled: Boolean = true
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
    var showCompactSleepSheet by remember { mutableStateOf(false) }
    var lastSyncedReaderChapter by remember(epubUri) { mutableIntStateOf(currentReaderChapterIndex) }
    var readerToAudioSyncArmed by remember(epubUri) { mutableStateOf(false) }
    var appliedPlayerStyle by remember { mutableStateOf(settings.playerStyle) }

    // Keep the Full Cover player open when the user changes Player Style inside its 3-dot menu
    // (don't kick them back to the reader); their new Compact/Minimal dock applies as soon as they
    // collapse or minimize the full player.
    LaunchedEffect(settings.playerStyle) {
        if (settings.playerStyle != appliedPlayerStyle) {
            appliedPlayerStyle = settings.playerStyle
        }
    }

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
            var firstImported: LocalAudiobookEntity? = null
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

    // Mutual audio exclusion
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

    // Full Cover Sheet hides the bottom dock completely when minimized so reading stays 100% clean;
    // tapping Listen reopens Full Cover immediately. Compact Dock & Minimal Strip stay docked.
    val dockedVisible = playerState.hasActiveBook &&
        !expandedFullSheet &&
        settings.playerStyle != AudiobookPlayerStyle.FULL_SHEET &&
        (showControls || playerState.isPlaying)
    var measuredDockedBarHeightDp by remember(settings.playerStyle) { mutableStateOf(0.dp) }
    val fallbackDockedHeightDp = when {
        !dockedVisible -> 0.dp
        settings.playerStyle == AudiobookPlayerStyle.MINIMAL_STRIP -> 62.dp
        else -> 122.dp
    }
    val dockedHeightDp = if (!dockedVisible) 0.dp else {
        measuredDockedBarHeightDp.takeIf { it > 0.dp } ?: fallbackDockedHeightDp
    }
    LaunchedEffect(dockedHeightDp) {
        onDockedBarHeightChanged(dockedHeightDp)
    }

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

    LaunchedEffect(currentReaderChapterIndex, linkedVolumes, isReaderPositionSettled) {
        if (!isReaderPositionSettled) {
            lastSyncedReaderChapter = currentReaderChapterIndex
            readerToAudioSyncArmed = false
            return@LaunchedEffect
        }
        if (!readerToAudioSyncArmed) {
            // Snapshot the settled initial chapter without yanking an already-playing audiobook backwards.
            lastSyncedReaderChapter = currentReaderChapterIndex
            readerToAudioSyncArmed = true
            return@LaunchedEffect
        }
        if (currentReaderChapterIndex == lastSyncedReaderChapter) return@LaunchedEffect
        lastSyncedReaderChapter = currentReaderChapterIndex
        val st = controller.uiState.value
        if (st.hasActiveBook &&
            (st.epubUri == epubUri || (mediaId > 0L && st.mediaId == mediaId))
        ) {
            controller.syncFromReaderChapter(currentReaderChapterIndex, linkedVolumes, epubChapters)
        }
    }

    LaunchedEffect(controller, epubUri, mediaId, totalReaderChapters, epubChapters) {
        controller.audioChapterChangedEvents.collect { (uri, audioChIdx) ->
            val st = controller.uiState.value
            val matchesThisBook = st.audiobookUri == uri &&
                (st.epubUri == epubUri || (mediaId > 0L && st.mediaId == mediaId))
            if (matchesThisBook &&
                (st.syncMode == AudiobookSyncMode.FOLLOW_AUDIO || st.syncMode == AudiobookSyncMode.TWO_WAY)
            ) {
                val targetReaderCh = if (epubChapters.isNotEmpty()) {
                    AudiobookChapterSyncMapper.resolveReaderChapterForAudio(
                        audioChapterIndex = audioChIdx,
                        epubChapters = epubChapters,
                        audioChapters = st.chapters,
                        chapterSyncOffset = st.chapterSyncOffset
                    )
                } else {
                    AudiobookTimeMath.audioToReaderChapter(
                        audioChapterIndex = audioChIdx,
                        offset = st.chapterSyncOffset,
                        readerChapterCount = totalReaderChapters
                    )
                }
                if (targetReaderCh != currentReaderChapterIndex) {
                    lastSyncedReaderChapter = targetReaderCh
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

    val handleUnlinkVolume: (LocalAudiobookEntity) -> Unit = { vol ->
        scope.launch {
            repository.updateAudiobookLinks(vol.uri, null, null)
            prefManager.updateAudiobookSettings { cur ->
                cur.copy(dismissedAutoLinkUris = cur.dismissedAutoLinkUris + vol.uri)
            }
            if (controller.uiState.value.audiobookUri == vol.uri) {
                controller.stopAndClose()
            }
        }
    }
    val handleRelinkVolume: (LocalAudiobookEntity) -> Unit = { vol ->
        scope.launch {
            repository.updateAudiobookLinks(vol.uri, mediaId.takeIf { it > 0L } ?: vol.mediaId, epubUri)
            prefManager.updateAudiobookSettings { cur ->
                cur.copy(dismissedAutoLinkUris = cur.dismissedAutoLinkUris - vol.uri)
            }
        }
    }

    // Unified Listen & Read Aloud chooser sheet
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
                    prefManager.updateAudiobookSettings { cur ->
                        cur.copy(dismissedAutoLinkUris = cur.dismissedAutoLinkUris - ab.uri)
                    }
                    if (ttsActive) onStopTts()
                    controller.openAndPlay(ab.copy(mediaId = mediaId.takeIf { it > 0L } ?: ab.mediaId, epubUri = epubUri), autoPlay = true)
                    onShowControlsChange(true)
                    if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) expandedFullSheet = true
                }
            },
            onUnlinkAudiobook = handleUnlinkVolume
        )
    }

    if (!playerState.hasActiveBook) return

    val targetClearanceDp = when {
        readerBottomOverlayHeightDp > 0.dp -> readerBottomOverlayHeightDp
        bottomFooterVisible -> readerFooterHeightDp.coerceAtLeast(42.dp)
        else -> 0.dp
    }
    val animatedClearanceDp by animateDpAsState(
        targetValue = targetClearanceDp,
        animationSpec = tween(durationMillis = 190),
        label = "audiobook_dock_clearance"
    )

    if (expandedFullSheet) {
        AudiobookFullPlayerSheet(
            state = playerState,
            settings = settings,
            bookmarks = bookmarks,
            linkedVolumes = linkedVolumes,
            epubChapters = epubChapters,
            currentReaderChapterIndex = currentReaderChapterIndex,
            fallbackCoverModel = fallbackCoverModel,
            isInsideReader = true,
            onCollapse = {
                expandedFullSheet = false
                if (settings.playerStyle == AudiobookPlayerStyle.FULL_SHEET) {
                    onShowControlsChange(false)
                }
            },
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
                controller.matchCurrentReaderChapter(currentReaderChapterIndex, epubChapters)
                val chTitle = epubChapters.getOrNull(currentReaderChapterIndex)?.title?.takeIf { it.isNotBlank() }
                    ?: "Ch. ${currentReaderChapterIndex + 1}"
                Toast.makeText(context, "Synced audio chapter to $chTitle", Toast.LENGTH_SHORT).show()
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
            onReorderVolumes = { orderedUris -> scope.launch { repository.reorderAudiobooks(orderedUris) } },
            onAssignVolumeStartChapter = { uri, startCh ->
                controller.updateVolumeStartChapterOffset(uri, startCh)
                Toast.makeText(context, "Assigned start chapter to Ch. ${startCh + 1}", Toast.LENGTH_SHORT).show()
            },
            onAutoAlignVolumes = { ordered ->
                scope.launch {
                    val baseStart = ordered.firstOrNull()?.let { AudiobookOmnibusMatcher.startReaderChapterOf(it).coerceAtLeast(0) } ?: 0
                    val map = AudiobookOmnibusMatcher.computeAutoAlignedOffsets(ordered, firstStartReaderChapter = baseStart)
                    map.forEach { (uri, offset) ->
                        controller.updateVolumeStartChapterOffset(uri, -offset)
                    }
                    Toast.makeText(context, "Auto-aligned ${map.size} volumes from Ch. ${baseStart + 1}", Toast.LENGTH_SHORT).show()
                }
            },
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
            onUnlinkVolume = handleUnlinkVolume,
            onRelinkVolume = handleRelinkVolume,
            onRelocateFile = { relocateAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
            onStopAndClose = {
                expandedFullSheet = false
                onShowControlsChange(false)
                controller.stopAndClose()
            },
            modifier = Modifier.fillMaxSize()
        )
    } else if (dockedVisible) {
        val handleStopAndClose = {
            expandedFullSheet = false
            showCompactSleepSheet = false
            onShowControlsChange(false)
            controller.stopAndClose()
        }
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
                    onPrevChapter = { controller.previousChapter() },
                    onNextChapter = { controller.nextChapter() },
                    onExpand = { expandedFullSheet = true },
                    onStopAndClose = handleStopAndClose,
                    onBarHeightChanged = { measuredDockedBarHeightDp = it },
                    bottomFooterClearanceDp = animatedClearanceDp,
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
                    onOpenSleep = { showCompactSleepSheet = true },
                    onExpand = { expandedFullSheet = true },
                    onStopAndClose = handleStopAndClose,
                    onRelocateFile = { relocateAudioLauncher.launch(arrayOf("audio/*", "*/*")) },
                    onBarHeightChanged = { measuredDockedBarHeightDp = it },
                    bottomFooterClearanceDp = animatedClearanceDp,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }

        if (showCompactSleepSheet) {
            BackHandler { showCompactSleepSheet = false }
            val sleepCover = remember(playerState.coverPath, fallbackCoverModel) {
                playerState.coverPath?.takeIf { it.isNotBlank() } ?: fallbackCoverModel
            }
            AudiobookSleepTimerSheet(
                sleepState = playerState.sleepState,
                settings = settings,
                coverModel = sleepCover,
                onDismiss = { showCompactSleepSheet = false },
                onStartMinutes = { controller.startSleepTimerMinutes(it) },
                onStartEndOfChapter = { controller.startSleepEndOfChapter() },
                onExtend = { controller.extendSleepTimer(10) },
                onCancel = { controller.cancelSleepTimer() },
                onUpdateSettings = { transform -> scope.launch { prefManager.updateAudiobookSettings(transform) } }
            )
        }
    }
}

/**
 * Global standalone Full Cover Player modal host mounted at the app root.
 */
@Composable
fun AudiobookGlobalFullPlayerOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    onOpenEbook: ((epubUri: String, mediaId: Long) -> Unit)? = null,
    onOpenMediaDetails: ((mediaId: Long) -> Unit)? = null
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
    val linkedEpubsForMedia by remember(activeMediaId) {
        if (activeMediaId != null && activeMediaId > 0L) repository.observeLocalEpubsForMedia(activeMediaId) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val resolvedEpubUri = remember(activeEpubUri, linkedEpubsForMedia, playerState.title) {
        activeEpubUri?.takeIf { it.isNotBlank() }
            ?: AudiobookOmnibusMatcher.pickBestEpubForAudiobook(linkedEpubsForMedia, playerState.title)
                ?.uri?.takeIf { it.isNotBlank() }
    }
    val linkEpubLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(pickedUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val uriStr = pickedUri.toString()
        val abUri = playerState.audiobookUri
        scope.launch {
            if (!abUri.isNullOrBlank()) {
                repository.updateAudiobookLinks(abUri, activeMediaId, uriStr)
            }
            onDismiss()
            onOpenEbook?.invoke(uriStr, activeMediaId ?: -1L)
        }
    }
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
            onReorderVolumes = { orderedUris -> scope.launch { repository.reorderAudiobooks(orderedUris) } },
            onAutoAlignVolumes = { ordered ->
                scope.launch {
                    val baseStart = ordered.firstOrNull()?.let { AudiobookOmnibusMatcher.startReaderChapterOf(it).coerceAtLeast(0) } ?: 0
                    val map = AudiobookOmnibusMatcher.computeAutoAlignedOffsets(ordered, firstStartReaderChapter = baseStart)
                    map.forEach { (uri, offset) ->
                        controller.updateVolumeStartChapterOffset(uri, -offset)
                    }
                    Toast.makeText(context, "Auto-aligned ${map.size} volumes from Ch. ${baseStart + 1}", Toast.LENGTH_SHORT).show()
                }
            },
            onAddAudiobookFiles = if (activeMediaId != null || !activeEpubUri.isNullOrBlank()) {
                { addGlobalLauncher.launch(arrayOf("audio/*", "*/*")) }
            } else null,
            onOpenEbook = if (onOpenEbook != null && !resolvedEpubUri.isNullOrBlank()) {
                {
                    val abUri = playerState.audiobookUri
                    if (activeEpubUri.isNullOrBlank() && !abUri.isNullOrBlank()) {
                        scope.launch { repository.updateAudiobookLinks(abUri, activeMediaId, resolvedEpubUri) }
                    }
                    onDismiss()
                    onOpenEbook(resolvedEpubUri, activeMediaId ?: -1L)
                }
            } else null,
            onLinkEbookFile = if (onOpenEbook != null && resolvedEpubUri.isNullOrBlank()) {
                { linkEpubLauncher.launch(arrayOf("application/epub+zip", "*/*")) }
            } else null,
            onOpenMediaDetails = if (onOpenMediaDetails != null && activeMediaId != null && activeMediaId > 0L) {
                {
                    onDismiss()
                    onOpenMediaDetails(activeMediaId)
                }
            } else null,
            onUnlinkVolume = { vol ->
                scope.launch {
                    repository.updateAudiobookLinks(vol.uri, null, null)
                    if (controller.uiState.value.audiobookUri == vol.uri) {
                        onDismiss()
                        controller.stopAndClose()
                    }
                }
            },
            onRelinkVolume = { vol ->
                scope.launch { repository.updateAudiobookLinks(vol.uri, activeMediaId, activeEpubUri) }
            },
            onRelocateFile = { relocateGlobalLauncher.launch(arrayOf("audio/*", "*/*")) },
            onStopAndClose = {
                onDismiss()
                controller.stopAndClose()
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
