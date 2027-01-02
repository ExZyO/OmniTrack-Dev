package com.omnitrack.app.ui.screens.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderTextReplacer
import com.omnitrack.app.data.repository.MediaRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun OmniReaderSelectionToolbarHost(
    context: Context,
    scope: CoroutineScope,
    curSel: ActiveInPlaceSelection,
    epubUri: String,
    currentChapterIndex: Int,
    currentChapterTitle: String,
    overallProgressFraction: Float,
    liveReaderSettings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    repository: MediaRepository,
    prefManager: PreferenceManager,
    onActiveSelectionChange: (ActiveInPlaceSelection?) -> Unit,
    onSearchInitialQueryChange: (String) -> Unit,
    onShowSearchChange: (Boolean) -> Unit,
    onSelectionDismissed: () -> Unit,
    onSelectParagraphOverride: (() -> Unit)?
) {
    val selectionDismissed = remember(curSel) { mutableStateOf(false) }
    val matchedSourceHl = if (curSel.matchesSourceHighlightBounds()) curSel.sourceHighlight else null
    val latestSettingsRef = remember { mutableStateOf(liveReaderSettings) }
    latestSettingsRef.value = liveReaderSettings

    fun saveSelectionHighlight(
        startOff: Int,
        endOff: Int,
        slice: String,
        style: String,
        colorArgb: Int,
        showToast: Boolean
    ) {
        val resolved = resolveSelectionHighlightSave(
            selection = curSel,
            epubUri = epubUri,
            chapterIndex = curSel.chapterIndexOverride.takeIf { it >= 0 } ?: currentChapterIndex,
            chapterTitle = currentChapterTitle,
            overallProgressFraction = overallProgressFraction,
            style = style,
            colorArgb = colorArgb,
            startOffsetOverride = startOff,
            endOffsetOverride = endOff,
            sliceOverride = slice
        )
        val normStyle = resolved.entity.style
        val pendingExisting = if (resolved.isUpdatingExisting) resolved.entity else null
        onActiveSelectionChange(
            curSel.copy(
                style = normStyle,
                colorArgb = colorArgb,
                existingHighlight = pendingExisting
            )
        )
        scope.launch {
            val updatedSettings = latestSettingsRef.value.copy(customHighlightColorArgb = colorArgb)
            latestSettingsRef.value = updatedSettings
            onUpdateLiveSettings(updatedSettings)
            prefManager.setReaderThemeSettings(updatedSettings)
            val savedId = repository.upsertReaderHighlight(resolved.entity)
            val finalId = if (resolved.isUpdatingExisting && resolved.entity.id > 0L) resolved.entity.id else savedId
            val savedEntity = resolved.entity.copy(id = finalId)
            if (!selectionDismissed.value) {
                onActiveSelectionChange(
                    curSel.copy(
                        style = normStyle,
                        colorArgb = colorArgb,
                        existingHighlight = savedEntity,
                        sourceHighlight = savedEntity,
                        sourceStartBlockIndex = curSel.blockIndex,
                        sourceStartOffset = curSel.startOffset,
                        sourceEndBlockIndex = curSel.endBlockIndex,
                        sourceEndBlockOffset = curSel.endBlockOffset
                    )
                )
            }
            if (showToast) {
                Toast.makeText(context, "Highlighted", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val readerBgColor = remember(liveReaderSettings.bgColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(liveReaderSettings.bgColorHex)) }
            .getOrDefault(Color.Black)
    }

    ReaderSelectionToolbar(
        selection = curSel,
        highlightSlotColors = liveReaderSettings.highlightSlotColors,
        readerBackgroundColor = readerBgColor,
        onUpdateHighlightSlot = { slotIdx, pickedArgb ->
            val updatedSlots = withUpdatedHighlightSlotColor(
                stored = latestSettingsRef.value.highlightSlotColors,
                slotIndex = slotIdx,
                colorArgb = pickedArgb
            )
            val updatedSettings = latestSettingsRef.value.copy(
                highlightSlotColors = updatedSlots,
                customHighlightColorArgb = pickedArgb
            )
            latestSettingsRef.value = updatedSettings
            onUpdateLiveSettings(updatedSettings)
            scope.launch {
                prefManager.setReaderThemeSettings(updatedSettings)
            }
        },
        onStyleColorChange = { newStyle, newColor ->
            saveSelectionHighlight(
                startOff = curSel.startOffset,
                endOff = if (curSel.isMultiParagraph) curSel.endBlockOffset else curSel.endOffset,
                slice = curSel.selectedText,
                style = newStyle,
                colorArgb = newColor,
                showToast = false
            )
            selectionDismissed.value = true
            onActiveSelectionChange(null)
            onSelectionDismissed()
        },
        onCopy = { slice ->
            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Quote", slice))
            Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
            onSelectionDismissed()
        },
        onHighlight = { startOff, endOff, slice, style, colorArgb ->
            saveSelectionHighlight(
                startOff = startOff,
                endOff = endOff,
                slice = slice,
                style = style,
                colorArgb = colorArgb,
                showToast = true
            )
            onSelectionDismissed()
        },
        onDictionary = { slice ->
            val url = buildDictionaryLookupUrl(slice, liveReaderSettings.dictUseGoogleDefine)
            if (url != null) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            }
        },
        onSaveNote = { startOff, endOff, slice, style, colorArgb, noteText, imagePath, applyEverywhere ->
            val effectiveNoteStyle = if (curSel.sourceHighlight == null && curSel.existingHighlight == null) "NOTE" else style
            val resolved = resolveSelectionHighlightSave(
                selection = curSel,
                epubUri = epubUri,
                chapterIndex = curSel.chapterIndexOverride.takeIf { it >= 0 } ?: currentChapterIndex,
                chapterTitle = currentChapterTitle,
                overallProgressFraction = overallProgressFraction,
                style = effectiveNoteStyle,
                colorArgb = colorArgb,
                startOffsetOverride = startOff,
                endOffsetOverride = endOff,
                sliceOverride = slice
            )
            scope.launch {
                val updatedSettings = latestSettingsRef.value.copy(customHighlightColorArgb = colorArgb)
                latestSettingsRef.value = updatedSettings
                onUpdateLiveSettings(updatedSettings)
                prefManager.setReaderThemeSettings(updatedSettings)
                repository.upsertReaderHighlight(
                    resolved.entity.copy(
                        noteText = noteText.takeIf { it.isNotBlank() },
                        imagePath = imagePath,
                        applyToEntireBook = applyEverywhere
                    )
                )
            }
            onSelectionDismissed()
        },
        onShare = { slice ->
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, slice)
            }
            context.startActivity(Intent.createChooser(sendIntent, "Share passage"))
        },
        onSearchInBook = { slice ->
            onSearchInitialQueryChange(slice.trim())
            onShowSearchChange(true)
        },
        onTranslate = { slice ->
            runCatching {
                val url = "https://translate.google.com/?sl=auto&tl=en&text=${Uri.encode(slice)}"
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        },
        onWebSearch = { slice ->
            runCatching {
                val url = "https://www.google.com/search?q=${Uri.encode(slice)}"
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        },
        onSelectParagraph = {
            if (onSelectParagraphOverride != null) {
                onSelectParagraphOverride()
            } else {
                onActiveSelectionChange(
                    curSel.copy(
                        startOffset = 0,
                        endOffset = curSel.paragraphText.length,
                        endBlockIndex = curSel.blockIndex,
                        endBlockOffset = curSel.paragraphText.length,
                        multiParagraphText = null
                    )
                )
            }
        },
        onDelete = matchedSourceHl?.let { hl ->
            { scope.launch { repository.deleteReaderHighlight(hl.id) } }
        },
        onDismiss = {
            selectionDismissed.value = true
            onActiveSelectionChange(null)
            onSelectionDismissed()
        }
    )
}

@Composable
internal fun OmniReaderNoteAndPopupOverlays(
    scope: CoroutineScope,
    repository: MediaRepository,
    activeSession: EpubBookSession,
    editingNoteHighlight: ReaderHighlightEntity?,
    onEditingNoteHighlightChange: (ReaderHighlightEntity?) -> Unit,
    activeNotePopup: Pair<ReaderHighlightEntity, Offset?>?,
    activeNoteAnchorBottomY: Float?,
    onActiveNotePopupChange: (Pair<ReaderHighlightEntity, Offset?>?) -> Unit,
    onSelectNoteHighlight: (ReaderHighlightEntity, Offset?) -> Unit,
    activeFootnotePopup: FootnotePopupState?,
    onActiveFootnotePopupChange: (FootnotePopupState?) -> Unit,
    showPositionHistoryPopup: Boolean,
    positionHistory: List<ReaderPositionJumpPoint>,
    onShowPositionHistoryPopupChange: (Boolean) -> Unit,
    onRecordCurrentPositionInHistory: () -> Unit,
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit,
    onRestoreHistoryEntry: ((ReaderPositionJumpPoint) -> Unit)?,
    onViewerNoteImagePathChange: (String?) -> Unit,
    onBack: () -> Unit
) {
    if (editingNoteHighlight != null) {
        ReaderNoteEditorDialog(
            selectedSlice = editingNoteHighlight.selectedText,
            initialNoteText = editingNoteHighlight.noteText.orEmpty(),
            initialImagePath = editingNoteHighlight.imagePath,
            initialApplyToEntireBook = editingNoteHighlight.applyToEntireBook,
            onDismiss = { onEditingNoteHighlightChange(null) },
            onSave = { noteText, imagePath, applyEverywhere ->
                scope.launch {
                    repository.upsertReaderHighlight(
                        editingNoteHighlight.copy(
                            noteText = noteText.takeIf { it.isNotBlank() },
                            imagePath = imagePath,
                            applyToEntireBook = applyEverywhere
                        )
                    )
                }
                onEditingNoteHighlightChange(null)
            }
        )
    }

    if (activeNotePopup != null) {
        val (noteHl, noteAnchor) = activeNotePopup
        ReaderNotePopupCard(
            highlight = noteHl,
            anchorOffset = noteAnchor,
            anchorBottomY = activeNoteAnchorBottomY,
            onEdit = {
                onActiveNotePopupChange(null)
                onEditingNoteHighlightChange(noteHl)
            },
            onSelectHighlight = {
                onActiveNotePopupChange(null)
                onSelectNoteHighlight(noteHl, noteAnchor)
            },
            onDelete = { scope.launch { repository.deleteReaderHighlight(noteHl.id) } },
            onOpenImage = { imgPath ->
                onActiveNotePopupChange(null)
                onViewerNoteImagePathChange(imgPath)
            },
            onDismiss = { onActiveNotePopupChange(null) }
        )
    }

    if (activeFootnotePopup != null) {
        val footnote = activeFootnotePopup
        val destChIdx = footnote.targetChapterIndex
        ReaderFootnotePopover(
            label = footnote.label,
            bodyText = footnote.bodyText,
            anchorOffset = footnote.anchorOffset,
            onOpenFullNote = if (destChIdx != null) {
                {
                    onActiveFootnotePopupChange(null)
                    onRecordCurrentPositionInHistory()
                    scope.launch {
                        val destCh = activeSession.loadChapter(destChIdx)
                        val destBlock = footnote.targetAnchorId?.let { destCh.anchorToBlockIndex[it] } ?: 0
                        onNavigateToChapter(destChIdx, destBlock, 0, false)
                    }
                }
            } else null,
            onDismiss = { onActiveFootnotePopupChange(null) }
        )
    }

    if (showPositionHistoryPopup) {
        ReaderPositionHistoryPopup(
            history = positionHistory,
            onSelectPosition = { entry ->
                onShowPositionHistoryPopupChange(false)
                onRecordCurrentPositionInHistory()
                if (onRestoreHistoryEntry != null) onRestoreHistoryEntry(entry)
                else onNavigateToChapter(entry.chapterIndex, entry.blockIndex, entry.scrollOffsetPx, false)
            },
            onExitReader = {
                onShowPositionHistoryPopupChange(false)
                onBack()
            },
            onDismiss = { onShowPositionHistoryPopupChange(false) }
        )
    }
}

@Composable
internal fun OmniReaderViewersAndTtsHost(
    scope: CoroutineScope,
    repository: MediaRepository,
    prefManager: PreferenceManager,
    activeSession: EpubBookSession,
    activeChapter: ParsedChapterContent,
    currentChapterIndex: Int,
    resolvedCoverModel: String?,
    liveReaderSettings: ReaderThemeSettings,
    onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    compiledReplaceRules: List<CompiledReplaceRule>,
    highlights: List<ReaderHighlightEntity>,
    illustrations: List<EpubIllustration>,
    showRsvpOverlay: Boolean,
    rsvpSeedFraction: Float,
    onShowRsvpOverlayChange: (Boolean) -> Unit,
    viewerNoteImagePath: String?,
    onViewerNoteImagePathChange: (String?) -> Unit,
    viewerIllustrationPath: String?,
    onViewerIllustrationPathChange: (String?) -> Unit,
    ttsFilterCount: Int,
    showTtsOptions: Boolean,
    onShowTtsOptionsChange: (Boolean) -> Unit,
    showTtsVoicePicker: Boolean,
    onShowTtsVoicePickerChange: (Boolean) -> Unit,
    showTtsCharFilters: Boolean,
    onShowTtsCharFiltersChange: (Boolean) -> Unit,
    showTtsConfirmDialog: Boolean,
    onShowTtsConfirmDialogChange: (Boolean) -> Unit,
    onConfirmStartTts: () -> Unit,
    previewVoiceShortName: String?,
    isPreviewLoading: Boolean,
    onPreviewTtsVoice: (String) -> Unit,
    onStopPreviewTtsVoice: () -> Unit,
    onOpenSystemTtsSettings: () -> Unit,
    onRegenerateCurrentTtsLine: (() -> Unit)? = null,
    onRegenerateCurrentTtsChapter: (() -> Unit)? = null
) {
    if (showRsvpOverlay) {
        val chapterWords = remember(activeChapter, compiledReplaceRules) {
            val joined = activeChapter.blocks.mapNotNull { b ->
                when (b) {
                    is EpubBlock.Paragraph -> b.text
                    is EpubBlock.Heading -> b.text
                    is EpubBlock.StyledBox -> b.lines.joinToString(" ") { it.text }
                    else -> null
                }
            }.joinToString(" ")
            val replaced = if (compiledReplaceRules.isEmpty()) joined
            else ReaderTextReplacer.apply(joined, compiledReplaceRules)
            replaced.split(Regex("\\s+")).filter { it.isNotBlank() }
        }
        ReaderRsvpOverlay(
            words = chapterWords,
            initialCursor = (rsvpSeedFraction.coerceIn(0f, 1f) * chapterWords.size).toInt()
                .coerceIn(0, (chapterWords.size - 1).coerceAtLeast(0)),
            wpm = liveReaderSettings.rsvpWpm,
            wordsPerChunk = liveReaderSettings.rsvpWordsPerChunk,
            onClose = { onShowRsvpOverlayChange(false) }
        )
    }

    if (viewerNoteImagePath != null) {
        val notePhotoItems = remember(highlights, viewerNoteImagePath) {
            val ordered = highlights
                .asSequence()
                .filter { !it.imagePath.isNullOrBlank() }
                .sortedWith(compareBy<ReaderHighlightEntity> { it.chapterIndex }.thenBy { it.blockIndex }.thenBy { it.startOffset })
                .mapIndexed { idx, hl ->
                    val path = hl.imagePath!!
                    EpubIllustration(
                        index = idx,
                        chapterIndex = hl.chapterIndex,
                        chapterTitle = hl.chapterTitle.ifBlank { "Note Attachment" },
                        blockIndexInBook = hl.blockIndex,
                        filePath = path,
                        fileName = File(path).name
                    )
                }
                .distinctBy { it.filePath }
                .toList()
            if (ordered.any { it.filePath == viewerNoteImagePath }) ordered
            else listOf(
                EpubIllustration(
                    index = 0,
                    chapterIndex = currentChapterIndex,
                    chapterTitle = "Note Attachment",
                    blockIndexInBook = 0,
                    filePath = viewerNoteImagePath,
                    fileName = File(viewerNoteImagePath).name
                )
            ) + ordered
        }
        val initialNotePhotoIdx = notePhotoItems.indexOfFirst { it.filePath == viewerNoteImagePath }.coerceAtLeast(0)
        ReaderIllustrationViewer(
            bookTitle = "${activeSession.title} — Note Photos",
            illustrations = notePhotoItems,
            initialIndex = initialNotePhotoIdx,
            onDismiss = { onViewerNoteImagePathChange(null) }
        )
    } else if (viewerIllustrationPath != null) {
        val snapshot = illustrations.ifEmpty { activeSession.getCurrentIllustrationsSnapshot() }
        val foundIdx = snapshot.indexOfFirst { it.filePath == viewerIllustrationPath }
        val resolvedList = if (foundIdx >= 0) snapshot
        else listOf(
            EpubIllustration(
                index = 0,
                chapterIndex = currentChapterIndex,
                chapterTitle = activeChapter.title,
                blockIndexInBook = 0,
                filePath = viewerIllustrationPath,
                fileName = File(viewerIllustrationPath).name
            )
        ) + snapshot
        ReaderIllustrationViewer(
            bookTitle = activeSession.title,
            illustrations = resolvedList,
            initialIndex = if (foundIdx >= 0) foundIdx else 0,
            onEnsureIllustrationFile = { illus -> activeSession.ensureIllustrationFile(illus) },
            onDismiss = { onViewerIllustrationPathChange(null) }
        )
    }

    if (showTtsOptions) {
        ReaderTtsOptionsScreen(
            coverModel = resolvedCoverModel,
            settings = liveReaderSettings,
            ttsFilterCount = ttsFilterCount,
            onUpdateSettings = { next ->
                onUpdateLiveSettings(next)
                scope.launch { prefManager.setReaderThemeSettings(next) }
            },
            onOpenVoicePicker = {
                // Keep showTtsOptions open underneath so Android Back returns one level to Read Aloud Options
                onShowTtsVoicePickerChange(true)
            },
            onOpenCharFilters = { onShowTtsCharFiltersChange(true) },
            onOpenSystemTtsSettings = onOpenSystemTtsSettings,
            onRegenerateCurrentLine = onRegenerateCurrentTtsLine,
            onRegenerateCurrentChapter = onRegenerateCurrentTtsChapter,
            onDismiss = { onShowTtsOptionsChange(false) }
        )
    }

    if (showTtsVoicePicker) {
        ReaderTtsVoicePickerScreen(
            coverModel = resolvedCoverModel,
            settings = liveReaderSettings,
            previewVoiceShortName = previewVoiceShortName,
            isPreviewLoading = isPreviewLoading,
            onUpdateSettings = { next ->
                onUpdateLiveSettings(next)
                scope.launch { prefManager.setReaderThemeSettings(next) }
            },
            onPreviewVoice = onPreviewTtsVoice,
            onStopPreview = onStopPreviewTtsVoice,
            onOpenSystemTtsSettings = onOpenSystemTtsSettings,
            onDismiss = { onShowTtsVoicePickerChange(false) }
        )
    }

    if (showTtsCharFilters) {
        ReaderTtsCharFiltersDialog(repository = repository, onDismiss = { onShowTtsCharFiltersChange(false) })
    }

    if (showTtsConfirmDialog) {
        AlertDialog(
            onDismissRequest = { onShowTtsConfirmDialogChange(false) },
            containerColor = Color(0xFF141416),
            title = { Text("Start Read Aloud?", color = Color.White) },
            text = {
                val engineName = when (liveReaderSettings.ttsEngine) {
                    "SYSTEM" -> "Android System TTS"
                    "FISH_API" -> {
                        val opt = com.omnitrack.app.data.reader.tts.FishApiModelOption.resolveOrDefault(liveReaderSettings.ttsFishApiModel)
                        val voice = TtsEngineDisplayNames.sanitizedFishVoice(liveReaderSettings)
                        "Fish API ($voice · ${opt.label} — ${opt.priceHint})"
                    }
                    "MODAL" -> "Modal (${TtsEngineDisplayNames.sanitizedModalVoice(liveReaderSettings)})"
                    else -> "Edge-TTS (${liveReaderSettings.ttsEdgeVoiceDisplay.ifBlank { "Andrew (US)" }})"
                }
                Text("Begin reading aloud from here using $engineName?", color = Color.White.copy(alpha = 0.85f))
            },
            dismissButton = {
                TextButton(onClick = { onShowTtsConfirmDialogChange(false) }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onShowTtsConfirmDialogChange(false)
                        onConfirmStartTts()
                    }
                ) {
                    Text("Start", color = Color(0xFFE2B747))
                }
            }
        )
    }
}
