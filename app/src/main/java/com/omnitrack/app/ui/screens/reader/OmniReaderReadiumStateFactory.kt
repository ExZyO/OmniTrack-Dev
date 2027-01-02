package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubLinkTarget
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReadiumParityLogic
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.data.repository.MediaRepository
import com.omnitrack.app.util.AppLogger
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject


@Composable
internal fun rememberOmniReaderReadiumState(
    epubUri: String,
    repository: MediaRepository,
    liveReaderSettings: ReaderThemeSettings,
    ttsState: ReaderTtsUiState,
    showTtsControls: Boolean = false,
    currentChapter: ParsedChapterContent?,
    currentChapterIndex: Int,
    compiledReplaceRules: List<CompiledReplaceRule>
): OmniReaderReadiumState {
    val looksLikeEpub = remember(epubUri) {
        val detected = com.omnitrack.app.data.reader.TextBookFormat.detectFromNameOrUri(null, epubUri)
        detected == null || detected.isEpub
    }
    val state = remember(epubUri) {
        OmniReaderReadiumState(
            epubUri = epubUri,
            initialLooksLikeEpub = looksLikeEpub,
            controller = ReadiumReaderController()
        )
    }
    val readiumEnabled = state.isEnabled(liveReaderSettings.useReadiumBetaEngine)

    LaunchedEffect(epubUri, liveReaderSettings.useReadiumBetaEngine) {
        runCatching {
            state.readerEngineOverride = repository.getReaderEngineOverride(epubUri)
            val saved = repository.getLocalEpubByUri(epubUri)
            val detectedFromSaved = com.omnitrack.app.data.reader.TextBookFormat.detectFromNameOrUri(
                saved?.fileName,
                epubUri
            )
            if (detectedFromSaved != null) {
                state.looksLikeEpub = detectedFromSaved.isEpub
            }
            if (state.initialLocatorJson == null) {
                state.initialLocatorJson = saved?.readerLocatorJson
            }
            if (state.locatorJson == null) {
                state.locatorJson = saved?.readerLocatorJson
                state.chapterIndex = saved?.readerChapterIndex ?: 0
                state.progression = ((saved?.readerProgressPercent ?: 0f) / 100f)
                    .coerceIn(0f, 1f)
            }
        }
        state.readerEngineOverrideLoaded = true
    }

    // Debounced Readium position persist (650ms).
    LaunchedEffect(readiumEnabled, state.progression, state.chapterIndex, state.locatorJson) {
        if (!readiumEnabled || !state.locatorEmitted) return@LaunchedEffect
        val locator = state.locatorJson ?: return@LaunchedEffect
        delay(650L)
        runCatching {
            repository.updateLocalEpubReaderPosition(
                uri = epubUri,
                chapterIndex = state.chapterIndex,
                blockIndex = 0,
                scrollOffsetPx = 0,
                progressPercent = state.progression * 100f,
                locatorJson = locator
            )
        }
    }

    // Flush the last Readium position on exit.
    val flushSnapshot by rememberUpdatedState(
        Triple(readiumEnabled && state.locatorEmitted, state.chapterIndex, state.progression) to
            state.locatorJson
    )
    DisposableEffect(epubUri) {
        onDispose {
            val (flags, locator) = flushSnapshot
            val (enabled, chIdx, prog) = flags
            if (enabled && !locator.isNullOrBlank()) {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        repository.updateLocalEpubReaderPosition(
                            uri = epubUri,
                            chapterIndex = chIdx,
                            blockIndex = 0,
                            scrollOffsetPx = 0,
                            progressPercent = prog * 100f,
                            locatorJson = locator
                        )
                    }
                }
            }
        }
    }

    // Exact paragraph handoff after switching Native -> Readium: once the WebView finishes
    // loading the target chapter, scroll via DOM text range to the exact paragraph instead of
    // leaving it at rough blockIndex/blocks.size progression.
    LaunchedEffect(readiumEnabled, state.locatorEmitted, state.pendingNativeToReadiumJump) {
        if (!readiumEnabled || !state.locatorEmitted) return@LaunchedEffect
        val pending = state.pendingNativeToReadiumJump ?: return@LaunchedEffect
        val (targetCh, targetText, fallbackProg) = pending
        state.pendingNativeToReadiumJump = null
        delay(120L)
        val loaded = currentChapter?.takeIf { it.chapterIndex == targetCh }
        val chapterText = loaded?.blocks?.joinToString("\n") { b ->
            ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
        }.orEmpty()
        val ctx = if (chapterText.isNotEmpty()) {
            ReadiumParityLogic.textContext(chapterText, targetText.take(120))
        } else {
            ReadiumParityLogic.TextContext("", targetText.take(120), "")
        }
        state.controller.goTextContext(
            sessionChapterIndex = targetCh,
            progression = fallbackProg,
            before = ctx.before,
            highlight = ctx.highlight.ifBlank { targetText.take(120) },
            after = ctx.after
        )
    }

    // Sync Readium to the currently playing audiobook's chapter & proportional progression
    // when opening an ebook while its audiobook is active (Library Book button / Full Player / Details).
    LaunchedEffect(readiumEnabled, state.locatorEmitted, state.pendingAudiobookReadiumSync) {
        if (!readiumEnabled || !state.locatorEmitted) return@LaunchedEffect
        val pending = state.pendingAudiobookReadiumSync ?: return@LaunchedEffect
        val (targetCh, targetProg) = pending
        state.pendingAudiobookReadiumSync = null
        state.chapterIndex = targetCh
        state.liveChapterProgression = targetProg.coerceIn(0.0, 1.0)
        state.controller.goChapterProgression(targetCh, targetProg.coerceIn(0.0, 1.0), direction = 1, enforceLanding = null)
    }

    // TTS sentence follow + auto-scroll into view + clear highlight on stop.
    LaunchedEffect(
        readiumEnabled, ttsState.isActive,
        ttsState.currentSegment?.index, showTtsControls, currentChapter
    ) {
        if (!readiumEnabled) return@LaunchedEffect
        if (!ttsState.isActive) {
            state.controller.applyTtsDecoration(null, 0)
            state.controller.clearTtsWordDecoration()
            return@LaunchedEffect
        }
        val seg = ttsState.currentSegment ?: return@LaunchedEffect
        val ch = currentChapter ?: return@LaunchedEffect
        val blockTexts = ch.blocks.map { b ->
            ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
        }
        val chapterText = blockTexts.joinToString("\n")
        val chapterChars = chapterText.length.coerceAtLeast(1)
        val segChar = (blockTexts.take(seg.blockIndex)
            .sumOf { it.length + 1 } + seg.startOffsetInBlock).coerceIn(0, chapterChars - 1)
        val prog = ReadiumParityLogic.progressionForChar(segChar, chapterChars)
        if (state.chapterIndex != currentChapterIndex) {
            state.controller.goChapterProgression(currentChapterIndex, prog)
        }
        val ctx = ReadiumParityLogic.textContext(
            chapterText = chapterText,
            matchText = seg.displayText,
            startIndex = segChar
        )
        state.controller.applyTtsDecoration(
            currentChapterIndex, prog, ctx.before, ctx.highlight, ctx.after,
            liveReaderSettings.ttsHighlightColorArgb
        )
        state.controller.ensureTtsDecorationVisible(
            fallbackProgression = prog,
            ttsControlsVisible = showTtsControls
        )
    }

    // Live spoken word highlight layered cleanly on top of the active TTS sentence in Readium.
    LaunchedEffect(
        readiumEnabled,
        ttsState.isActive,
        ttsState.currentSegment?.index,
        ttsState.activeWordStartInBlock,
        ttsState.activeWordEndInBlock,
        currentChapter
    ) {
        if (!readiumEnabled) return@LaunchedEffect
        val seg = ttsState.currentSegment
        val ch = currentChapter
        val ws = ttsState.activeWordStartInBlock
        val we = ttsState.activeWordEndInBlock
        if (!ttsState.isActive || seg == null || ch == null || ws < 0 || we <= ws) {
            state.controller.clearTtsWordDecoration()
            return@LaunchedEffect
        }
        val blockTexts = ch.blocks.map { b ->
            ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
        }
        val blockTxt = blockTexts.getOrNull(seg.blockIndex).orEmpty()
        val safeS = ws.coerceIn(0, blockTxt.length)
        val safeE = we.coerceIn(safeS, blockTxt.length)
        val word = blockTxt.substring(safeS, safeE).trim()
        if (word.isEmpty()) {
            state.controller.clearTtsWordDecoration()
            return@LaunchedEffect
        }
        val chapterText = blockTexts.joinToString("\n")
        val chapterChars = chapterText.length.coerceAtLeast(1)
        val wordChar = (blockTexts.take(seg.blockIndex).sumOf { it.length + 1 } + safeS)
            .coerceIn(0, chapterChars - 1)
        val prog = ReadiumParityLogic.progressionForChar(wordChar, chapterChars)
        val ctx = ReadiumParityLogic.textContext(
            chapterText = chapterText,
            matchText = word,
            startIndex = wordChar
        )
        state.controller.applyTtsWordDecoration(
            sessionChapterIndex = currentChapterIndex,
            progression = prog,
            before = ctx.before,
            highlight = ctx.highlight,
            after = ctx.after,
            tintArgb = 0xFF2DD4BF.toInt()
        )
    }

    return state
}

@Composable
internal fun OmniReaderBackHandler(
    context: Context,
    viewerNoteImagePath: String?,
    onClearViewerNoteImagePath: () -> Unit,
    viewerIllustrationPath: String?,
    onClearViewerIllustrationPath: () -> Unit,
    showRsvpOverlay: Boolean,
    onCloseRsvpOverlay: () -> Unit,
    showTtsCharFilters: Boolean,
    onCloseTtsCharFilters: () -> Unit,
    showTtsConfirmDialog: Boolean,
    onCloseTtsConfirmDialog: () -> Unit,
    showTtsVoicePicker: Boolean,
    onCloseTtsVoicePicker: () -> Unit,
    showTtsOptions: Boolean,
    onCloseTtsOptions: () -> Unit,
    editingNoteHighlight: Any?,
    onClearEditingNoteHighlight: () -> Unit,
    activeSelection: ActiveInPlaceSelection?,
    onClearActiveSelection: () -> Unit,
    activeNotePopup: Any?,
    onClearActiveNotePopup: () -> Unit,
    activeFootnotePopup: FootnotePopupState?,
    onClearActiveFootnotePopup: () -> Unit,
    showTopOverflowMenu: Boolean,
    onCloseTopOverflowMenu: () -> Unit,
    showNameReplacement: Boolean,
    onCloseNameReplacement: () -> Unit,
    showSearch: Boolean,
    onCloseSearch: () -> Unit,
    showTypographySheet: Boolean,
    onCloseTypographySheet: () -> Unit,
    showAutoScrollSheet: Boolean,
    onCloseAutoScrollSheet: () -> Unit,
    navOverlayInitialTab: Int?,
    onCloseNavOverlay: () -> Unit,
    showBookInfo: Boolean,
    onCloseBookInfo: () -> Unit,
    showOverlay: Boolean,
    onCloseOverlay: () -> Unit,
    activeJumpSession: ReaderJumpSession?,
    onClearActiveJumpSession: () -> Unit,
    showPositionHistoryPopup: Boolean,
    onShowPositionHistoryPopupChange: (Boolean) -> Unit,
    hasPositionHistory: Boolean,
    ttsState: ReaderTtsUiState,
    ttsController: ReaderTtsController,
    isTtsScreenLocked: Boolean,
    isAutoScrolling: Boolean = false,
    onStopAutoScroll: () -> Unit = {},
    onShowTtsControlsChange: (Boolean) -> Unit,
    onIsTtsScreenLockedChange: (Boolean) -> Unit
) {
    val hasAnyOverlayOpen = viewerNoteImagePath != null ||
        viewerIllustrationPath != null ||
        showRsvpOverlay ||
        showTtsCharFilters ||
        showTtsConfirmDialog ||
        showTtsVoicePicker ||
        showTtsOptions ||
        editingNoteHighlight != null ||
        activeSelection != null ||
        activeNotePopup != null ||
        activeFootnotePopup != null ||
        showTopOverflowMenu ||
        showNameReplacement ||
        showSearch ||
        showTypographySheet ||
        showAutoScrollSheet ||
        navOverlayInitialTab != null ||
        showBookInfo ||
        showOverlay ||
        activeJumpSession != null

    BackHandler(
        enabled = hasAnyOverlayOpen ||
            isAutoScrolling ||
            ttsState.isActive ||
            isTtsScreenLocked ||
            showPositionHistoryPopup ||
            hasPositionHistory
    ) {
        when {
            viewerNoteImagePath != null -> onClearViewerNoteImagePath()
            viewerIllustrationPath != null -> onClearViewerIllustrationPath()
            showRsvpOverlay -> onCloseRsvpOverlay()
            showTtsCharFilters -> onCloseTtsCharFilters()
            showTtsConfirmDialog -> onCloseTtsConfirmDialog()
            showTtsVoicePicker -> onCloseTtsVoicePicker()
            showTtsOptions -> onCloseTtsOptions()
            editingNoteHighlight != null -> onClearEditingNoteHighlight()
            activeSelection != null -> onClearActiveSelection()
            activeNotePopup != null -> onClearActiveNotePopup()
            activeFootnotePopup != null -> onClearActiveFootnotePopup()
            showTopOverflowMenu -> onCloseTopOverflowMenu()
            showNameReplacement -> onCloseNameReplacement()
            showSearch -> onCloseSearch()
            showTypographySheet -> onCloseTypographySheet()
            showAutoScrollSheet -> onCloseAutoScrollSheet()
            navOverlayInitialTab != null -> onCloseNavOverlay()
            showBookInfo -> onCloseBookInfo()
            isAutoScrolling -> onStopAutoScroll()
            isTtsScreenLocked -> Toast.makeText(
                context, "Screen locked — tap Unlock", Toast.LENGTH_SHORT
            ).show()
            ttsState.isActive && ttsState.isPlaying -> {
                ttsController.pause()
                onShowTtsControlsChange(true)
                Toast.makeText(
                    context,
                    "Read Aloud paused — press Back again to stop",
                    Toast.LENGTH_SHORT
                ).show()
            }
            ttsState.isActive && !ttsState.isPlaying -> {
                ttsController.stop()
                onShowTtsControlsChange(false)
                onIsTtsScreenLockedChange(false)
            }
            showOverlay -> onCloseOverlay()
            activeJumpSession != null -> onClearActiveJumpSession()
            showPositionHistoryPopup -> onShowPositionHistoryPopupChange(false)
            hasPositionHistory -> onShowPositionHistoryPopupChange(true)
        }
    }
}
