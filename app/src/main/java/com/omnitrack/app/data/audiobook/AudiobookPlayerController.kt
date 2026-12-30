package com.omnitrack.app.data.audiobook

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.omnitrack.app.data.db.entity.AudiobookBookmarkEntity
import com.omnitrack.app.data.db.entity.LocalAudiobookEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Singleton Media3 audiobook playback controller (adapted from Voice's proven chapter-mark,
 * smart-rewind, audio-focus, and sleep-timer architecture).
 *
 * All ExoPlayer interactions strictly execute on [Dispatchers.Main.immediate]; persistence and
 * chapter parsing execute on [Dispatchers.IO].
 */
@OptIn(UnstableApi::class)
class AudiobookPlayerController(
    private val context: Context,
    private val repository: MediaRepository,
    private val prefManager: PreferenceManager
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _uiState = MutableStateFlow(AudiobookPlayerUiState())
    val uiState: StateFlow<AudiobookPlayerUiState> = _uiState.asStateFlow()

    private val _audioChapterChangedEvents = MutableSharedFlow<Pair<String, Int>>(extraBufferCapacity = 4)
    val audioChapterChangedEvents: SharedFlow<Pair<String, Int>> = _audioChapterChangedEvents.asSharedFlow()

    private val _showGlobalFullPlayer = MutableStateFlow(false)
    val showGlobalFullPlayer: StateFlow<Boolean> = _showGlobalFullPlayer.asStateFlow()

    fun openGlobalFullPlayer() {
        if (_uiState.value.hasActiveBook) _showGlobalFullPlayer.value = true
    }

    fun dismissGlobalFullPlayer() {
        _showGlobalFullPlayer.value = false
    }

    private val audioEffects = AudiobookAudioEffects()
    private val sleepTimer = AudiobookSleepTimer(
        context = context,
        scope = mainScope,
        onSetVolume = { vol -> exoPlayerOrNull?.volume = vol },
        onTimerExpired = { pause() }
    )

    private var exoPlayerOrNull: ExoPlayer? = null
    private var activeEntity: LocalAudiobookEntity? = null
    private var trackUris: List<String> = emptyList()
    private var trackStartOffsetsMs: List<Long> = emptyList()
    private var positionPollJob: Job? = null
    private var lastPausedAtMs: Long = 0L
    private var openRequestSeq: Long = 0L
    private var lastSavedAtMs: Long = 0L
    private var lastReportedChapterIndex: Int = -1
    private var suppressAudioChapterEventsUntilMs: Long = 0L

    init {
        mainScope.launch {
            sleepTimer.state.collect { sleepUi ->
                _uiState.update { it.copy(sleepState = sleepUi) }
            }
        }
    }

    internal fun ensurePlayer(): ExoPlayer {
        exoPlayerOrNull?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()
        val player = ExoPlayer.Builder(context)
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    lastPausedAtMs = System.currentTimeMillis()
                    persistCurrentPosition(forceLibraryUpdate = true)
                } else {
                    startPositionPoller()
                    sleepTimer.maybeStartAutoNight(PreferenceManager.cachedAudiobookSettings)
                }
                _uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    applyCurrentAudioEffects()
                    syncPositionFromPlayer()
                } else if (playbackState == Player.STATE_ENDED) {
                    persistCurrentPosition(forceLibraryUpdate = true)
                    maybeAutoAdvanceToNextOmnibusVolume()
                }
                _uiState.update { it.copy(isBuffering = buffering) }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                applyCurrentAudioEffects()
            }

            override fun onPlayerError(error: PlaybackException) {
                val isOom = generateSequence<Throwable>(error) { it.cause }.any { it is OutOfMemoryError }
                if (isOom) {
                    runCatching { com.omnitrack.app.data.reader.NativeEpubParser.clearMemoryCache() }
                    runCatching { coil3.SingletonImageLoader.get(context).memoryCache?.clear() }
                    if (com.omnitrack.app.BuildConfig.DEBUG) {
                        com.omnitrack.app.util.DebugHealthTelemetry.recordSilentError(
                            "AudiobookOOM",
                            error.message ?: "OutOfMemoryError"
                        )
                    }
                }
                com.omnitrack.app.util.DebugBreadcrumbLog.record(
                    category = "AUDIO",
                    screen = "AudiobookPlayer",
                    action = if (isOom) "playback_oom" else "playback_error",
                    detail = "code=${error.errorCodeName}"
                )
                AppLogger.e("AudiobookPlayer", "Playback error (oom=$isOom): ${error.message}", error)
                val friendlyMessage = if (isOom) {
                    "Not enough free memory to open this large audiobook chapter table. Try closing other heavy books or retrying."
                } else {
                    error.localizedMessage ?: "Unable to play audiobook file"
                }
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = friendlyMessage
                    )
                }
            }
        })
        exoPlayerOrNull = player
        return player
    }

    fun openAndPlay(entity: LocalAudiobookEntity, autoPlay: Boolean = true) {
        val reqSeq = ++openRequestSeq
        mainScope.launch {
            val isSameBook = activeEntity?.uri == entity.uri && exoPlayerOrNull != null
            if (isSameBook) {
                if (autoPlay) play()
                return@launch
            }
            persistCurrentPosition(forceLibraryUpdate = true)
            if (reqSeq != openRequestSeq) return@launch
            activeEntity = entity
            lastPausedAtMs = 0L
            lastReportedChapterIndex = entity.chapterIndex

            val chapters = AudiobookPlayerPersistence.decodeChapters(entity)
            val tracks = AudiobookPlayerPersistence.decodeTrackUris(entity)
            trackUris = tracks
            trackStartOffsetsMs = AudiobookPlayerPersistence.computeTrackOffsets(chapters, tracks.size)

            val settings = PreferenceManager.cachedAudiobookSettings
            val usePerBook = entity.usePerBookProfile
            val effSpeed = (if (usePerBook) entity.playbackSpeed else settings.defaultSpeed).coerceIn(0.5f, 3.0f)
            val effSkipSilence = if (usePerBook) (entity.skipSilence ?: settings.skipSilenceDefault) else settings.skipSilenceDefault
            val effBoost = if (usePerBook) (entity.voiceBoostDb ?: settings.voiceBoostDbDefault) else settings.voiceBoostDbDefault
            val effNight = if (usePerBook) (entity.nightLeveling ?: settings.nightLevelingDefault) else settings.nightLevelingDefault
            val effSync = entity.syncMode?.let { runCatching { AudiobookSyncMode.valueOf(it) }.getOrNull() }
                ?: settings.defaultSyncMode

            val resolvedChapterIdx = AudiobookPlayerPersistence.findChapterIndexForPosition(chapters, entity.positionMs)
            lastReportedChapterIndex = resolvedChapterIdx
            // Validate cover file existence ONCE on IO so Compose UI surfaces never call File.exists() on the main thread.
            val validatedCoverPath = withContext(Dispatchers.IO) {
                entity.coverPath?.takeIf { it.isNotBlank() && File(it).exists() }
            }
            if (reqSeq != openRequestSeq) return@launch
            _uiState.value = AudiobookPlayerUiState(
                audiobookUri = entity.uri,
                mediaId = entity.mediaId,
                epubUri = entity.epubUri,
                title = entity.displayTitle,
                author = entity.author,
                coverPath = validatedCoverPath,
                isPlaying = false,
                isBuffering = true,
                positionMs = entity.positionMs.coerceAtLeast(0L),
                durationMs = entity.durationMs.coerceAtLeast(chapters.lastOrNull()?.endMs ?: 0L),
                chapters = chapters,
                currentChapterIndex = resolvedChapterIdx,
                playbackSpeed = effSpeed,
                skipSilence = effSkipSilence,
                voiceBoostDb = effBoost,
                nightLeveling = effNight,
                usePerBookProfile = usePerBook,
                chapterSyncOffset = entity.chapterSyncOffset,
                syncMode = effSync,
                sleepState = sleepTimer.state.value,
                errorMessage = null
            )

            // Trim idle EPUB memory cache before opening a new audiobook so large M4B sample tables have headroom.
            runCatching { com.omnitrack.app.data.reader.NativeEpubParser.clearMemoryCache() }
            val player = ensurePlayer()
            val artUri = validatedCoverPath?.let { Uri.fromFile(File(it)) }
            val mediaItems = tracks.mapIndexed { idx, uriStr ->
                val chTitle = chapters.firstOrNull { it.trackIndex == idx }?.title ?: entity.displayTitle
                MediaItem.Builder()
                    .setUri(Uri.parse(uriStr))
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(chTitle)
                            .setAlbumTitle(entity.displayTitle)
                            .setArtist(entity.author.orEmpty())
                            .setArtworkUri(artUri)
                            .build()
                    )
                    .build()
            }
            player.setMediaItems(mediaItems, false)
            seekInternal(entity.positionMs.coerceAtLeast(0L), recordUndo = false)
            player.setPlaybackSpeed(effSpeed)
            player.skipSilenceEnabled = effSkipSilence
            player.prepare()
            applyCurrentAudioEffects()
            if (autoPlay) {
                startForegroundServiceIfNeeded()
                player.play()
            }
        }
    }

    fun play() {
        mainScope.launch {
            val player = exoPlayerOrNull ?: return@launch
            val settings = PreferenceManager.cachedAudiobookSettings
            if (settings.smartRewindEnabled && lastPausedAtMs > 0L && !player.isPlaying) {
                val pausedFor = System.currentTimeMillis() - lastPausedAtMs
                val rewindMs = AudiobookTimeMath.computeSmartRewindMs(pausedFor, settings.smartRewindMaxSec)
                if (rewindMs > 0L) {
                    val target = (currentGlobalPositionMs() - rewindMs).coerceAtLeast(0L)
                    seekInternal(target, recordUndo = false)
                }
            }
            lastPausedAtMs = 0L
            sleepTimer.ensureFullVolumeIfNotFading()
            startForegroundServiceIfNeeded()
            player.play()
        }
    }

    fun pause() {
        mainScope.launch {
            sleepTimer.onManualPause()
            exoPlayerOrNull?.pause()
            persistCurrentPosition(forceLibraryUpdate = true)
        }
    }

    fun togglePlayPause() {
        mainScope.launch {
            val player = exoPlayerOrNull ?: return@launch
            if (player.isPlaying) pause() else play()
        }
    }

    fun stopAndClose() {
        openRequestSeq++
        mainScope.launch {
            syncPositionFromPlayer()
            val snapshot = _uiState.value
            if (snapshot.audiobookUri != null) {
                val now = System.currentTimeMillis()
                lastSavedAtMs = now
                ioScope.launch {
                    AudiobookPlayerPersistence.savePositionAndSyncLibrary(snapshot, now, true, repository)
                }
            }
            sleepTimer.cancel()
            positionPollJob?.cancel()
            positionPollJob = null
            lastPausedAtMs = 0L
            audioEffects.release()
            exoPlayerOrNull?.stop()
            exoPlayerOrNull?.clearMediaItems()
            exoPlayerOrNull?.release()
            exoPlayerOrNull = null
            activeEntity = null
            _showGlobalFullPlayer.value = false
            _uiState.value = AudiobookPlayerUiState()
            runCatching { context.stopService(Intent(context, AudiobookPlaybackService::class.java)) }
        }
    }

    fun relocateActiveAudiobook(newUri: Uri, displayName: String? = null) {
        val oldUri = _uiState.value.audiobookUri ?: return
        ioScope.launch {
            val migrated = repository.relinkAudiobookUri(oldUri, newUri.toString(), displayName)
            if (migrated != null) {
                openAndPlay(migrated, autoPlay = true)
            }
        }
    }

    fun onLeaveReader() {
        val behavior = PreferenceManager.cachedAudiobookSettings.backgroundBehavior
        if (behavior == AudiobookBackgroundMode.PAUSE_ON_EXIT_READER && _uiState.value.isPlaying) {
            pause()
        }
    }

    fun skipForward(seconds: Int = PreferenceManager.cachedAudiobookSettings.skipForwardSec) {
        mainScope.launch {
            val cur = currentGlobalPositionMs()
            val max = _uiState.value.durationMs.coerceAtLeast(cur)
            seekInternal((cur + seconds * 1000L).coerceIn(0L, max), recordUndo = true)
        }
    }

    fun skipBack(seconds: Int = PreferenceManager.cachedAudiobookSettings.skipBackSec) {
        mainScope.launch {
            val cur = currentGlobalPositionMs()
            seekInternal((cur - seconds * 1000L).coerceAtLeast(0L), recordUndo = true)
        }
    }

    fun seekToGlobalPosition(positionMs: Long, recordUndo: Boolean = true) {
        mainScope.launch {
            seekInternal(positionMs, recordUndo = recordUndo)
        }
    }

    fun seekToChapterFraction(fraction: Float) {
        mainScope.launch {
            val st = _uiState.value
            val ch = st.currentChapter
            val target = if (ch != null && ch.durationMs > 0L) {
                ch.startMs + (fraction.coerceIn(0f, 1f) * ch.durationMs).toLong()
            } else {
                (fraction.coerceIn(0f, 1f) * st.durationMs).toLong()
            }
            seekInternal(target, recordUndo = true)
        }
    }

    fun jumpToChapter(chapterIndex: Int, fromReaderSync: Boolean = false) {
        mainScope.launch {
            val chapters = _uiState.value.chapters
            val safeIdx = chapterIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0))
            val target = chapters.getOrNull(safeIdx) ?: return@launch
            if (fromReaderSync) {
                lastReportedChapterIndex = safeIdx
                suppressAudioChapterEventsUntilMs = System.currentTimeMillis() + 1_200L
            }
            seekInternal(target.startMs, recordUndo = !fromReaderSync)
        }
    }

    fun nextChapter() {
        val st = _uiState.value
        if (st.currentChapterIndex + 1 < st.chapters.size) {
            jumpToChapter(st.currentChapterIndex + 1)
        }
    }

    fun previousChapter() {
        val st = _uiState.value
        val curCh = st.currentChapter
        if (curCh != null && st.positionMs - curCh.startMs > 3_500L) {
            seekToGlobalPosition(curCh.startMs, recordUndo = true)
        } else if (st.currentChapterIndex > 0) {
            jumpToChapter(st.currentChapterIndex - 1)
        } else {
            seekToGlobalPosition(0L, recordUndo = true)
        }
    }

    fun undoLastJump() {
        mainScope.launch {
            val point = _uiState.value.undoJumpPoint ?: return@launch
            _uiState.update { it.copy(undoJumpPoint = null) }
            seekInternal(point.positionMs, recordUndo = false)
        }
    }

    fun syncFromReaderChapter(
        readerChapterIndex: Int,
        linkedVolumes: List<LocalAudiobookEntity> = emptyList(),
        epubChapters: List<com.omnitrack.app.data.reader.EpubChapterMeta> = emptyList()
    ) {
        val st = _uiState.value
        if (!st.hasActiveBook) return
        if (st.syncMode != AudiobookSyncMode.FOLLOW_READER && st.syncMode != AudiobookSyncMode.TWO_WAY) return
        // Omnibus auto-switch: if multiple volumes are linked and another volume covers this
        // EPUB chapter range, switch cleanly to that volume instead of clamping at Book 1's end.
        if (linkedVolumes.size > 1) {
            val best = AudiobookOmnibusMatcher.findBestVolumeForReaderChapter(linkedVolumes, readerChapterIndex)
            if (best != null && best.uri != st.audiobookUri) {
                val bestChapters = AudiobookPlayerPersistence.decodeChapters(best)
                val targetIdx = AudiobookChapterSyncMapper.resolveAudioChapterForReader(
                    readerChapterIndex = readerChapterIndex,
                    epubChapters = epubChapters,
                    audioChapters = bestChapters,
                    chapterSyncOffset = best.chapterSyncOffset
                ) ?: return
                val targetChStart = bestChapters.getOrNull(targetIdx)?.startMs ?: 0L
                val wasPlaying = st.isPlaying
                suppressAudioChapterEventsUntilMs = System.currentTimeMillis() + 1_500L
                openAndPlay(best.copy(positionMs = targetChStart, chapterIndex = targetIdx), autoPlay = wasPlaying)
                return
            }
        }
        val targetAudioIdx = AudiobookChapterSyncMapper.resolveAudioChapterForReader(
            readerChapterIndex = readerChapterIndex,
            epubChapters = epubChapters,
            audioChapters = st.chapters,
            chapterSyncOffset = st.chapterSyncOffset
        ) ?: return
        if (targetAudioIdx != st.currentChapterIndex) {
            jumpToChapter(targetAudioIdx, fromReaderSync = true)
        }
    }

    fun matchCurrentReaderChapter(
        readerChapterIndex: Int,
        epubChapters: List<com.omnitrack.app.data.reader.EpubChapterMeta> = emptyList()
    ) {
        val curAudioIdx = _uiState.value.currentChapterIndex
        setChapterSyncOffset(
            AudiobookChapterSyncMapper.computeAlignedOffset(
                readerChapterIndex = readerChapterIndex,
                audioChapterIndex = curAudioIdx,
                epubChapters = epubChapters
            )
        )
    }

    fun updateLinkedBook(mediaId: Long?, epubUri: String?) {
        _uiState.update { st ->
            st.copy(
                mediaId = mediaId ?: st.mediaId,
                epubUri = epubUri?.takeIf { it.isNotBlank() } ?: st.epubUri
            )
        }
    }

    fun computeSyncedReaderTarget(
        epubUri: String,
        mediaId: Long,
        readerChapterCount: Int,
        savedReaderChapterIndex: Int,
        savedReaderChapterFraction: Float? = null,
        epubChapters: List<com.omnitrack.app.data.reader.EpubChapterMeta> = emptyList()
    ): AudiobookReaderJumpTarget? = AudiobookTimeMath.computeSyncedReaderTarget(
        state = _uiState.value,
        epubUri = epubUri,
        mediaId = mediaId,
        readerChapterCount = readerChapterCount,
        savedReaderChapterIndex = savedReaderChapterIndex,
        savedReaderChapterFraction = savedReaderChapterFraction,
        epubChapters = epubChapters
    )

    fun setPlaybackSpeed(speed: Float) {
        mainScope.launch {
            val safe = speed.coerceIn(0.5f, 3.0f)
            exoPlayerOrNull?.setPlaybackSpeed(safe)
            _uiState.update { it.copy(playbackSpeed = safe) }
            persistAudioProfile()
        }
    }

    fun setSkipSilence(enabled: Boolean) {
        mainScope.launch {
            exoPlayerOrNull?.skipSilenceEnabled = enabled
            _uiState.update { it.copy(skipSilence = enabled) }
            persistAudioProfile()
        }
    }

    fun setVoiceBoostDb(db: Int) {
        mainScope.launch {
            val safe = db.coerceIn(0, 15)
            _uiState.update { it.copy(voiceBoostDb = safe) }
            applyCurrentAudioEffects()
            persistAudioProfile()
        }
    }

    fun setNightLeveling(enabled: Boolean) {
        mainScope.launch {
            _uiState.update { it.copy(nightLeveling = enabled) }
            applyCurrentAudioEffects()
            persistAudioProfile()
        }
    }

    fun setUsePerBookProfile(enabled: Boolean) {
        mainScope.launch {
            _uiState.update { it.copy(usePerBookProfile = enabled) }
            persistAudioProfile()
        }
    }

    fun setChapterSyncOffset(offset: Int) {
        mainScope.launch {
            val clamped = offset.coerceIn(-5000, 5000)
            _uiState.update { it.copy(chapterSyncOffset = clamped) }
            val uri = _uiState.value.audiobookUri ?: return@launch
            val modeName = _uiState.value.syncMode.name
            ioScope.launch { repository.updateAudiobookSyncSettings(uri, clamped, modeName) }
        }
    }

    fun updateVolumeStartChapterOffset(uri: String, startReaderChapterIndex: Int) {
        val offset = (-startReaderChapterIndex).coerceIn(-5000, 5000)
        if (_uiState.value.audiobookUri == uri) {
            _uiState.update { it.copy(chapterSyncOffset = offset) }
        }
        ioScope.launch { repository.updateAudiobookStartChapterOffset(uri, offset) }
    }

    private fun maybeAutoAdvanceToNextOmnibusVolume() {
        val st = _uiState.value
        val curUri = st.audiobookUri ?: return
        val epub = st.epubUri
        val mId = st.mediaId
        if (epub.isNullOrBlank() && (mId == null || mId <= 0L)) return
        ioScope.launch {
            val byEpub = if (!epub.isNullOrBlank()) repository.getAudiobooksForEpubOnce(epub) else emptyList()
            val byMedia = if (mId != null && mId > 0L) repository.getAudiobooksForMediaOnce(mId) else emptyList()
            val all = (byEpub + byMedia).distinctBy { it.uri }
            val nextVol = AudiobookOmnibusMatcher.findNextVolume(all, curUri) ?: return@launch
            val nextStart = nextVol.copy(positionMs = 0L, chapterIndex = 0)
            openAndPlay(nextStart, autoPlay = true)
            _audioChapterChangedEvents.tryEmit(nextVol.uri to 0)
        }
    }

    fun setSyncMode(mode: AudiobookSyncMode) {
        mainScope.launch {
            _uiState.update { it.copy(syncMode = mode) }
            val uri = _uiState.value.audiobookUri ?: return@launch
            val offset = _uiState.value.chapterSyncOffset
            ioScope.launch { repository.updateAudiobookSyncSettings(uri, offset, mode.name) }
        }
    }

    fun startSleepTimerMinutes(minutes: Int) {
        val settings = PreferenceManager.cachedAudiobookSettings
        sleepTimer.startMinutes(minutes, settings.sleepTimerFadeOut, settings.sleepShakeToExtend)
    }

    fun startSleepEndOfChapter() {
        val settings = PreferenceManager.cachedAudiobookSettings
        sleepTimer.startEndOfChapter(settings.sleepTimerFadeOut, settings.sleepShakeToExtend)
    }

    fun extendSleepTimer(extraMinutes: Int = 10) = sleepTimer.extendByMinutes(extraMinutes)
    fun cancelSleepTimer() = sleepTimer.cancel()

    fun addTimestampBookmark(note: String = "") {
        val st = _uiState.value
        val uri = st.audiobookUri ?: return
        val ch = st.currentChapter
        val bm = AudiobookBookmarkEntity(
            audiobookUri = uri,
            mediaId = st.mediaId,
            chapterIndex = st.currentChapterIndex,
            chapterTitle = ch?.title ?: "Chapter ${st.currentChapterIndex + 1}",
            positionMs = st.positionMs,
            note = note.trim(),
            createdAtMs = System.currentTimeMillis()
        )
        ioScope.launch { repository.upsertAudiobookBookmark(bm) }
    }

    fun handleEarbudAction(action: AudiobookEarbudAction) {
        when (action) {
            AudiobookEarbudAction.SKIP_FORWARD -> skipForward()
            AudiobookEarbudAction.SKIP_BACK -> skipBack()
            AudiobookEarbudAction.NEXT_CHAPTER -> nextChapter()
            AudiobookEarbudAction.PREV_CHAPTER -> previousChapter()
        }
    }

    private fun seekInternal(targetGlobalMs: Long, recordUndo: Boolean) {
        val player = exoPlayerOrNull ?: return
        val st = _uiState.value
        val prevPos = currentGlobalPositionMs()
        if (recordUndo && kotlin.math.abs(targetGlobalMs - prevPos) >= 4_000L) {
            val now = System.currentTimeMillis()
            val existingUndo = st.undoJumpPoint
            val isRapidChain = existingUndo != null && (now - existingUndo.createdAtMs) < 5_000L
            val nextUndo = if (isRapidChain) {
                existingUndo!!.copy(createdAtMs = now)
            } else {
                val prevCh = st.currentChapter
                AudiobookJumpPoint(
                    positionMs = prevPos,
                    chapterIndex = st.currentChapterIndex,
                    chapterTitle = prevCh?.title ?: "Chapter ${st.currentChapterIndex + 1}",
                    createdAtMs = now
                )
            }
            _uiState.update { it.copy(undoJumpPoint = nextUndo) }
        }
        val clamped = targetGlobalMs.coerceAtLeast(0L)
        if (trackStartOffsetsMs.size <= 1) {
            player.seekTo(0, clamped)
        } else {
            val trackIdx = trackStartOffsetsMs.indexOfLast { it <= clamped }.coerceAtLeast(0)
            val localPos = (clamped - trackStartOffsetsMs[trackIdx]).coerceAtLeast(0L)
            player.seekTo(trackIdx, localPos)
        }
        syncPositionFromPlayer()
        persistCurrentPosition(forceLibraryUpdate = false)
    }

    private fun currentGlobalPositionMs(): Long {
        val player = exoPlayerOrNull ?: return _uiState.value.positionMs
        val idx = player.currentMediaItemIndex.coerceIn(0, (trackStartOffsetsMs.size - 1).coerceAtLeast(0))
        val base = trackStartOffsetsMs.getOrElse(idx) { 0L }
        return (base + player.currentPosition.coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    private fun startPositionPoller() {
        if (positionPollJob?.isActive == true) return
        positionPollJob = mainScope.launch {
            while (isActive) {
                val player = exoPlayerOrNull ?: break
                syncPositionFromPlayer()
                val now = System.currentTimeMillis()
                if (now - lastSavedAtMs >= 10_000L) {
                    persistCurrentPosition(forceLibraryUpdate = false)
                }
                if (!player.isPlaying) break
                delay(500L)
            }
        }
    }

    private fun syncPositionFromPlayer() {
        val player = exoPlayerOrNull ?: return
        val pos = currentGlobalPositionMs()
        val playerDur = player.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        val st = _uiState.value
        val effectiveDur = maxOf(st.durationMs, if (trackStartOffsetsMs.size <= 1) playerDur else st.durationMs)
        val updatedChapters = if (st.chapters.size == 1 && st.chapters[0].endMs <= 0L && effectiveDur > 0L) {
            st.audiobookUri?.let { uri -> ioScope.launch { repository.updateAudiobookDuration(uri, effectiveDur) } }
            listOf(st.chapters[0].copy(endMs = effectiveDur))
        } else {
            st.chapters
        }
        val newChIdx = AudiobookPlayerPersistence.findChapterIndexForPosition(updatedChapters, pos)
        val crossedChapter = lastReportedChapterIndex >= 0 && newChIdx != lastReportedChapterIndex
        if (crossedChapter) {
            lastReportedChapterIndex = newChIdx
            sleepTimer.onChapterBoundaryReached()
            if (System.currentTimeMillis() >= suppressAudioChapterEventsUntilMs) {
                st.audiobookUri?.let { uri ->
                    _audioChapterChangedEvents.tryEmit(uri to newChIdx)
                }
            }
        }
        _uiState.update {
            it.copy(
                positionMs = pos,
                durationMs = effectiveDur,
                chapters = updatedChapters,
                currentChapterIndex = newChIdx
            )
        }
    }

    private fun applyCurrentAudioEffects() {
        val sessionId = exoPlayerOrNull?.audioSessionId ?: 0
        if (sessionId > 0 && sessionId != C.AUDIO_SESSION_ID_UNSET) {
            val st = _uiState.value
            audioEffects.apply(sessionId, st.voiceBoostDb, st.nightLeveling)
        }
    }

    private fun persistAudioProfile() {
        val st = _uiState.value
        ioScope.launch { AudiobookPlayerPersistence.saveAudioProfile(st, repository, prefManager) }
    }

    private fun persistCurrentPosition(forceLibraryUpdate: Boolean) {
        val st = _uiState.value
        if (st.audiobookUri == null) return
        val now = System.currentTimeMillis()
        lastSavedAtMs = now
        ioScope.launch { AudiobookPlayerPersistence.savePositionAndSyncLibrary(st, now, forceLibraryUpdate, repository) }
    }

    private fun startForegroundServiceIfNeeded() {
        runCatching {
            val intent = Intent(context, AudiobookPlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure { err ->
            AppLogger.w("AudiobookPlayer", "Could not start playback service: ${err.message}")
        }
    }
}
