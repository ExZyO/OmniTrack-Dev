package com.omnitrack.app.ui.screens.reader

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.omnitrack.app.ui.components.TappableSlider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.roundToInt

val PRESET_HIGHLIGHT_COLORS = listOf(
    0xFFA65C9C.toInt(), // Muted Plum
    0xFF4A90A4.toInt(), // Muted Slate Cyan
    0xFFB86B5A.toInt(), // Muted Terracotta
    0xFF5C946E.toInt(), // Muted Sage Green
    0xFFAD9654.toInt()  // Muted Warm Ochre
)

/**
 * Active in-place text selection on a paragraph in the reading canvas.
 *
 * Keeps immutable provenance (`sourceHighlight` + `source*` bounds) so dragging handles away
 * from and back to an existing highlight's original bounds still updates in-place, while saving
 * resized bounds inserts a new nested highlight row without overwriting the original.
 */
data class ActiveInPlaceSelection(
    val blockIndex: Int,
    val paragraphText: String,
    val startOffset: Int,
    val endOffset: Int,
    val style: String = "HIGHLIGHT",
    val colorArgb: Int = PRESET_HIGHLIGHT_COLORS.first(),
    val existingHighlight: ReaderHighlightEntity? = null,
    val anchorOffset: Offset? = null,
    val anchorBottomY: Float? = null,
    val endBlockIndex: Int = blockIndex,
    val endBlockOffset: Int = endOffset,
    val multiParagraphText: String? = null,
    val sourceHighlight: ReaderHighlightEntity? = existingHighlight,
    val sourceStartBlockIndex: Int = blockIndex,
    val sourceStartOffset: Int = startOffset,
    val sourceEndBlockIndex: Int = endBlockIndex,
    val sourceEndBlockOffset: Int = endBlockOffset,
    // Readium selection provenance: serialized locator + session chapter.
    val locatorJson: String? = null,
    val chapterIndexOverride: Int = -1
) {
    val isMultiParagraph: Boolean
        get() = endBlockIndex != blockIndex && !multiParagraphText.isNullOrBlank()

    /**
     * Returns true only when the current selection still matches the exact bounds of the
     * originally tapped/loaded [sourceHighlight] (handles single- and multi-paragraph spans).
     */
    fun matchesSourceHighlightBounds(): Boolean {
        val src = sourceHighlight ?: return false
        if (src.id <= 0L) return false
        return blockIndex == sourceStartBlockIndex &&
            startOffset == sourceStartOffset &&
            endBlockIndex == sourceEndBlockIndex &&
            endBlockOffset == sourceEndBlockOffset
    }

    val selectedText: String
        get() {
            if (!multiParagraphText.isNullOrBlank() && endBlockIndex != blockIndex) {
                return multiParagraphText
            }
            val s = startOffset.coerceIn(0, paragraphText.length)
            val e = endOffset.coerceIn(s, paragraphText.length)
            return paragraphText.substring(s, e)
        }
}

/**
 * Pure save-time decision for creating a new layered highlight vs updating an existing highlight
 * in place. Shared by color/style pills and the explicit "Highlight" action button.
 */
data class ResolvedHighlightSave(
    val entity: ReaderHighlightEntity,
    val isUpdatingExisting: Boolean
)

fun resolveSelectionHighlightSave(
    selection: ActiveInPlaceSelection,
    epubUri: String,
    chapterIndex: Int,
    chapterTitle: String,
    overallProgressFraction: Float,
    style: String,
    colorArgb: Int,
    startOffsetOverride: Int = selection.startOffset,
    endOffsetOverride: Int = if (selection.isMultiParagraph) selection.endBlockOffset else selection.endOffset,
    sliceOverride: String = selection.selectedText,
    locatorJson: String? = selection.locatorJson
): ResolvedHighlightSave {
    val normStyle = if (style == "SOLID") "HIGHLIGHT" else style
    val effectiveSel = if (!selection.isMultiParagraph &&
        (startOffsetOverride != selection.startOffset || endOffsetOverride != selection.endOffset)
    ) {
        selection.copy(startOffset = startOffsetOverride, endOffset = endOffsetOverride, endBlockOffset = endOffsetOverride)
    } else {
        selection
    }
    val updateExisting = effectiveSel.matchesSourceHighlightBounds()
    val src = if (updateExisting) effectiveSel.sourceHighlight else null
    val savedSlice = if (effectiveSel.isMultiParagraph) effectiveSel.selectedText else sliceOverride
    val entity = ReaderHighlightEntity(
        id = src?.id ?: 0L,
        epubUri = epubUri,
        chapterIndex = chapterIndex,
        blockIndex = effectiveSel.blockIndex,
        startOffset = if (effectiveSel.isMultiParagraph) effectiveSel.startOffset else startOffsetOverride,
        endOffset = if (effectiveSel.isMultiParagraph) effectiveSel.endBlockOffset else endOffsetOverride,
        selectedText = savedSlice,
        noteText = src?.noteText,
        imagePath = src?.imagePath,
        applyToEntireBook = src?.applyToEntireBook ?: false,
        colorArgb = colorArgb,
        style = normStyle,
        progressPercent = src?.progressPercent ?: (overallProgressFraction * 100f),
        chapterTitle = src?.chapterTitle ?: chapterTitle,
        locatorJson = locatorJson ?: src?.locatorJson
    )
    return ResolvedHighlightSave(entity = entity, isUpdatingExisting = updateExisting)
}

internal fun buildDictionaryLookupUrl(
    selectedText: String,
    useGoogleDefine: Boolean
): String? {
    val trimmed = selectedText.trim()
    if (trimmed.isEmpty()) return null
    return if (useGoogleDefine) {
        val collapsed = trimmed.replace(Regex("\\s+"), " ")
        val cleaned = collapsed.trim { !it.isLetterOrDigit() }.ifBlank { collapsed }
        val encoded = java.net.URLEncoder.encode("define $cleaned", "UTF-8")
        "https://www.google.com/search?q=$encoded"
    } else {
        val word = trimmed.substringBefore(' ')
        if (word.isBlank()) null else "https://en.wiktionary.org/wiki/$word"
    }
}

/**
 * Compact 3-tier floating selection toolbar anchored directly above/below the selected text
 * on the reading canvas (no RangeSlider or duplicate preview):
 * - Tier 1: 4 style toggles (Highlight T, Underline T, Strike T, Wavy T~) + Share icon
 * - Tier 2: 5 rounded color pills + perfectly centered borderless crisp white '+'
 * - Tier 3: Optional Delete icon + divider + Copy | Highlight | Dict. | Note | More
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderSelectionToolbar(
    selection: ActiveInPlaceSelection,
    onStyleColorChange: (style: String, colorArgb: Int) -> Unit,
    onCopy: (selectedText: String) -> Unit,
    onHighlight: (startOffset: Int, endOffset: Int, selectedText: String, style: String, colorArgb: Int) -> Unit,
    onDictionary: (selectedText: String) -> Unit,
    onSaveNote: (
        startOffset: Int,
        endOffset: Int,
        selectedText: String,
        style: String,
        colorArgb: Int,
        noteText: String,
        imagePath: String?,
        applyToEntireBook: Boolean
    ) -> Unit,
    onShare: (selectedText: String) -> Unit,
    onSearchInBook: (selectedText: String) -> Unit,
    onTranslate: (selectedText: String) -> Unit,
    onWebSearch: (selectedText: String) -> Unit,
    onSelectParagraph: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    highlightSlotColors: List<Int> = PRESET_HIGHLIGHT_COLORS,
    readerBackgroundColor: Color = Color.Black,
    onUpdateHighlightSlot: ((slotIndex: Int, colorArgb: Int) -> Unit)? = null
) {
    val selectedSlice = selection.selectedText
    var activeStyle by remember(
        selection.sourceHighlight?.id,
        selection.existingHighlight?.id,
        selection.blockIndex,
        selection.startOffset,
        selection.endBlockOffset,
        selection.style
    ) {
        mutableStateOf(if (selection.style == "SOLID") "HIGHLIGHT" else selection.style)
    }
    var activeColorArgb by remember(
        selection.sourceHighlight?.id,
        selection.existingHighlight?.id,
        selection.blockIndex,
        selection.startOffset,
        selection.endBlockOffset,
        selection.colorArgb
    ) {
        mutableIntStateOf(selection.colorArgb)
    }
    var showCustomColorPicker by remember { mutableStateOf(false) }
    var editingSlotIndex by remember { mutableStateOf<Int?>(null) }
    var showNoteDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    val resolvedSlots = remember(highlightSlotColors) { normalizeHighlightSlotColors(highlightSlotColors) }
    val haptics = LocalHapticFeedback.current

    val density = LocalDensity.current
    var toolbarHeightPx by remember { mutableIntStateOf(with(density) { 132.dp.roundToPx() }) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val marginTopPx = with(density) { 52.dp.toPx() }
        val marginBottomPx = with(density) { 56.dp.toPx() }
        val topGapPx = with(density) { 20.dp.toPx() }
        // Generous bottom clearance so the toolbar NEVER covers Chromium/Native blue teardrop
        // selection handles sticking ~48dp below the bottom line of the selection.
        val bottomGapPx = with(density) { 68.dp.toPx() }
        val anchorY = selection.anchorOffset?.y ?: (screenHeightPx * 0.42f)
        val anchorBottom = selection.anchorBottomY?.takeIf { it >= anchorY }
            ?: (anchorY + with(density) { 44.dp.toPx() })
        val maxY = (screenHeightPx - toolbarHeightPx - marginBottomPx).coerceAtLeast(marginTopPx)
        val fitsAbove = anchorY - toolbarHeightPx - topGapPx >= marginTopPx
        val fitsBelow = anchorBottom + bottomGapPx + toolbarHeightPx <= screenHeightPx - marginBottomPx
        val spaceAbove = (anchorY - marginTopPx).coerceAtLeast(0f)
        val spaceBelow = (screenHeightPx - marginBottomPx - anchorBottom).coerceAtLeast(0f)
        val yPx = when {
            fitsAbove -> (anchorY - toolbarHeightPx - topGapPx).coerceIn(marginTopPx, maxY)
            fitsBelow -> (anchorBottom + bottomGapPx).coerceIn(marginTopPx, maxY)
            spaceBelow > spaceAbove -> maxY
            else -> marginTopPx
        }

        Column(
            modifier = Modifier
                .offset { IntOffset(0, yPx.roundToInt()) }
                .onSizeChanged { if (it.height > 0) toolbarHeightPx = it.height }
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF1F1F1F))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(4.dp))
                .padding(top = 6.dp, bottom = 4.dp)
        ) {
            // Tier 1: 4 crisp white 'T' style toggles + Share
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StyleToggleButton(
                    styleKey = "HIGHLIGHT",
                    accentColor = Color(activeColorArgb),
                    active = activeStyle == "HIGHLIGHT",
                    onClick = {
                        activeStyle = "HIGHLIGHT"
                        onStyleColorChange("HIGHLIGHT", activeColorArgb)
                    }
                )
                StyleToggleButton(
                    styleKey = "UNDERLINE",
                    accentColor = Color(activeColorArgb),
                    active = activeStyle == "UNDERLINE",
                    onClick = {
                        activeStyle = "UNDERLINE"
                        onStyleColorChange("UNDERLINE", activeColorArgb)
                    }
                )
                StyleToggleButton(
                    styleKey = "STRIKE",
                    accentColor = Color(activeColorArgb),
                    active = activeStyle == "STRIKE",
                    onClick = {
                        activeStyle = "STRIKE"
                        onStyleColorChange("STRIKE", activeColorArgb)
                    }
                )
                StyleToggleButton(
                    styleKey = "WAVY",
                    accentColor = Color(activeColorArgb),
                    active = activeStyle == "WAVY",
                    onClick = {
                        activeStyle = "WAVY"
                        onStyleColorChange("WAVY", activeColorArgb)
                    }
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable {
                            onShare(selectedSlice)
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Tier 2: 5 customisable rounded colour pills (tap to apply, long-press to customise slot) + '+'
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                resolvedSlots.forEachIndexed { slotIndex, argb ->
                    val selected = activeColorArgb == argb
                    val alphaByte = (argb ushr 24) and 0xFF
                    val pillAlpha = if (alphaByte in 1..254) {
                        (alphaByte / 255f).coerceIn(0.10f, 1f)
                    } else {
                        1f
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 44.dp)
                            .combinedClickable(
                                onClick = {
                                    activeColorArgb = argb
                                    onStyleColorChange(activeStyle, argb)
                                },
                                onLongClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    editingSlotIndex = slotIndex
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 38.dp, height = 18.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(readerBackgroundColor)
                                .background(Color(argb).copy(alpha = pillAlpha))
                                .then(
                                    if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(9.dp))
                                    else Modifier.border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(9.dp))
                                )
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clickable { showCustomColorPicker = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Custom color",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.14f))

            // Tier 3: Optional Delete icon + divider + Copy | Highlight | Dict. | Note | More
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    IconButton(
                        onClick = {
                            onDelete()
                            onDismiss()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Delete highlight",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(18.dp)
                            .background(Color.White.copy(alpha = 0.22f))
                    )
                }
                HighlightActionLabel("Copy") {
                    onCopy(selectedSlice)
                    onDismiss()
                }
                HighlightActionLabel("Highlight") {
                    onHighlight(selection.startOffset, selection.endOffset, selectedSlice, activeStyle, activeColorArgb)
                    onDismiss()
                }
                HighlightActionLabel("Dict.") {
                    onDictionary(selectedSlice)
                    onDismiss()
                }
                HighlightActionLabel("Note") {
                    showNoteDialog = true
                }
                Box {
                    HighlightActionLabel("More") {
                        showMoreMenu = true
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        containerColor = Color(0xFF1F1F1F)
                    ) {
                        DropdownMenuItem(
                            text = { Text("Search in Book", color = Color.White) },
                            onClick = {
                                showMoreMenu = false
                                onSearchInBook(selectedSlice)
                                onDismiss()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Translate", color = Color.White) },
                            onClick = {
                                showMoreMenu = false
                                onTranslate(selectedSlice)
                                onDismiss()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Web Search", color = Color.White) },
                            onClick = {
                                showMoreMenu = false
                                onWebSearch(selectedSlice)
                                onDismiss()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Select Paragraph", color = Color.White) },
                            onClick = {
                                showMoreMenu = false
                                onSelectParagraph()
                            }
                        )
                    }
                }
            }
        }
    }

    val slotIdxToEdit = editingSlotIndex
    if (slotIdxToEdit != null) {
        val currentSlotArgb = resolvedSlots.getOrElse(slotIdxToEdit) { PRESET_HIGHLIGHT_COLORS.first() }
        val defaultSlotArgb = PRESET_HIGHLIGHT_COLORS.getOrElse(slotIdxToEdit) { PRESET_HIGHLIGHT_COLORS.first() }
        ReaderHighlightColorPickerDialog(
            initialColorArgb = currentSlotArgb,
            slotIndex = slotIdxToEdit,
            defaultSlotColorArgb = defaultSlotArgb,
            readerBackgroundColor = readerBackgroundColor,
            onDismiss = { editingSlotIndex = null },
            onConfirm = { picked ->
                onUpdateHighlightSlot?.invoke(slotIdxToEdit, picked)
                activeColorArgb = picked
                editingSlotIndex = null
                onStyleColorChange(activeStyle, picked)
            }
        )
    }

    if (showCustomColorPicker) {
        ReaderHighlightColorPickerDialog(
            initialColorArgb = activeColorArgb,
            readerBackgroundColor = readerBackgroundColor,
            onDismiss = { showCustomColorPicker = false },
            onConfirm = { picked ->
                activeColorArgb = picked
                // Save & apply the custom highlight color once (avoid double-upsert with onStyleColorChange).
                onHighlight(selection.startOffset, selection.endOffset, selectedSlice, activeStyle, picked)
                showCustomColorPicker = false
                onDismiss()
            }
        )
    }

    if (showNoteDialog) {
        ReaderNoteEditorDialog(
            selectedSlice = selectedSlice,
            initialNoteText = selection.existingHighlight?.noteText.orEmpty(),
            initialImagePath = selection.existingHighlight?.imagePath,
            initialApplyToEntireBook = selection.existingHighlight?.applyToEntireBook ?: false,
            onDismiss = { showNoteDialog = false },
            onSave = { noteText, imagePath, applyEverywhere ->
                onSaveNote(
                    selection.startOffset,
                    selection.endOffset,
                    selectedSlice,
                    activeStyle,
                    activeColorArgb,
                    noteText,
                    imagePath,
                    applyEverywhere
                )
                showNoteDialog = false
                onDismiss()
            }
        )
    }
}

@Composable
fun ReaderNoteEditorDialog(
    selectedSlice: String,
    initialNoteText: String,
    initialImagePath: String?,
    initialApplyToEntireBook: Boolean,
    onDismiss: () -> Unit,
    onSave: (noteText: String, imagePath: String?, applyToEntireBook: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var noteDraft by remember { mutableStateOf(initialNoteText) }
    var attachedImagePath by remember { mutableStateOf(initialImagePath) }
    var applyEverywhere by remember { mutableStateOf(initialApplyToEntireBook) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val savedPath = copyNoteImageToInternalStorage(context, uri)
                if (savedPath != null) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        attachedImagePath = savedPath
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141414),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Note", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = selectedSlice.take(140),
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    placeholder = { Text("Write your note…", color = Color.White.copy(alpha = 0.5f)) },
                    minLines = 2,
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Attach Picture row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                            .clickable { imagePicker.launch("image/*") }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Image,
                            contentDescription = "Attach picture",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (attachedImagePath != null) "Change Picture" else "Attach Picture",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (!attachedImagePath.isNullOrBlank()) {
                        Text(
                            text = "Remove",
                            color = Color(0xFFFF8A80),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clickable { attachedImagePath = null }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }

                val currentImg = attachedImagePath
                val currentImgExists by androidx.compose.runtime.produceState(initialValue = false, currentImg) {
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        !currentImg.isNullOrBlank() && File(currentImg).exists()
                    }
                }
                if (currentImgExists && !currentImg.isNullOrBlank()) {
                    var showFullscreenPreview by remember(currentImg) { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 220.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                            .clickable { showFullscreenPreview = true }
                    ) {
                        AsyncImage(
                            model = File(currentImg),
                            contentDescription = "Note attachment",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 220.dp)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fullscreen,
                                contentDescription = "View full screen",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (showFullscreenPreview) {
                        Dialog(
                            onDismissRequest = { showFullscreenPreview = false },
                            properties = DialogProperties(usePlatformDefaultWidth = false)
                        ) {
                            ReaderIllustrationViewer(
                                illustrations = listOf(
                                    com.omnitrack.app.data.reader.EpubIllustration(
                                        index = 0,
                                        chapterIndex = 0,
                                        chapterTitle = "Note Attachment",
                                        blockIndexInBook = 0,
                                        filePath = currentImg,
                                        fileName = File(currentImg).name,
                                        caption = noteDraft.trim()
                                    )
                                ),
                                initialIndex = 0,
                                bookTitle = "Note Attachment",
                                onDismiss = { showFullscreenPreview = false }
                            )
                        }
                    }
                }

                // Highlight this word everywhere in this book
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { applyEverywhere = !applyEverywhere }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = applyEverywhere,
                        onCheckedChange = { applyEverywhere = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = Color.White,
                            uncheckedColor = Color.White.copy(alpha = 0.7f),
                            checkmarkColor = Color.Black
                        )
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Highlight this word everywhere in this book",
                        color = Color.White,
                        fontSize = 13.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(noteDraft.trim(), attachedImagePath, applyEverywhere) }) {
                Text("Save", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.White)
            }
        }
    )
}

private fun copyNoteImageToInternalStorage(context: Context, uri: Uri): String? {
    return runCatching {
        val dir = File(context.filesDir, "reader_note_images").apply { mkdirs() }
        val outFile = File(dir, "note_${UUID.randomUUID()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        } ?: return null
        if (outFile.exists() && outFile.length() > 0L) outFile.absolutePath else null
    }.getOrNull()
}

@Composable
private fun StyleToggleButton(
    styleKey: String,
    accentColor: Color,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 32.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (active) Color.White.copy(alpha = 0.22f) else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        when (styleKey) {
            "HIGHLIGHT" -> Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(accentColor.copy(alpha = 0.85f))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "T",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold
                )
            }
            "STRIKE" -> Text(
                text = "T",
                color = Color.White,
                fontSize = 16.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                textDecoration = TextDecoration.LineThrough
            )
            "UNDERLINE" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "T",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                )
                Box(
                    modifier = Modifier
                        .width(16.dp)
                        .height(2.dp)
                        .background(accentColor)
                )
            }
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "T",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                )
                Canvas(modifier = Modifier.size(width = 18.dp, height = 4.dp)) {
                    val path = Path().apply {
                        val seg = size.width / 3f
                        val midY = size.height / 2f
                        moveTo(0f, midY)
                        quadraticTo(seg * 0.5f, 0f, seg, midY)
                        quadraticTo(seg * 1.5f, size.height, seg * 2f, midY)
                        quadraticTo(seg * 2.5f, 0f, size.width, midY)
                    }
                    drawPath(
                        path = path,
                        color = accentColor,
                        style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

@Composable
private fun HighlightActionLabel(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable { onClick() }
            .padding(horizontal = 7.dp, vertical = 8.dp)
    )
}

/**
 * Floating speech-bubble note popover anchored directly above or below the exact noted word
 * without dim-masking the screen; auto-dismissed by OmniReaderScreen on scroll.
 */
@Composable
fun ReaderNotePopupCard(
    highlight: ReaderHighlightEntity,
    anchorOffset: Offset? = null,
    anchorBottomY: Float? = null,
    onEdit: () -> Unit,
    onSelectHighlight: (() -> Unit)? = null,
    onDelete: () -> Unit,
    onOpenImage: (String) -> Unit = {},
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val noteBg = Color(0xFFF3E58D)
    val noteInk = Color(0xFF141414)
    val density = LocalDensity.current
    val bodyScrollState = rememberScrollState()
    // Consume all leftover scroll & fling deltas inside the card so scrolling a long note
    // (or hitting its top/bottom edge) NEVER scrolls the book underneath or triggers auto-dismiss!
    val consumeCardNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = available

            override suspend fun onPostFling(
                consumed: Velocity,
                available: Velocity
            ): Velocity = available
        }
    }
    var cardHeightPx by remember { mutableIntStateOf(with(density) { 120.dp.roundToPx() }) }
    var cardBoundsY by remember { mutableStateOf(0f..0f) }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize()
    ) {
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val maxCardHeightDp = (maxHeight * 0.46f)
            .coerceIn(160.dp, 340.dp)
            .coerceAtMost((maxHeight - 96.dp).coerceAtLeast(136.dp))
        val sidePadPx = with(density) { 16.dp.toPx() }
        val caretW = with(density) { 16.dp.toPx() }
        val caretH = with(density) { 9.dp.toPx() }
        val topSafePx = with(density) { 36.dp.toPx() }
        val bottomSafePx = with(density) { 48.dp.toPx() }
        val gapPx = with(density) { 6.dp.toPx() }

        val anchorX = anchorOffset?.x ?: (screenWidthPx * 0.5f)
        val anchorY = anchorOffset?.y ?: (screenHeightPx * 0.5f)
        val effectiveBottomY = anchorBottomY?.takeIf { it > anchorY + with(density) { 8.dp.toPx() } }
            ?: (anchorY + with(density) { 40.dp.toPx() })
        val totalBubbleH = cardHeightPx + caretH
        val spaceAbove = anchorY - topSafePx - gapPx
        val spaceBelow = (screenHeightPx - bottomSafePx) - (effectiveBottomY + gapPx)
        val placeAbove = spaceAbove >= totalBubbleH || (spaceAbove > spaceBelow && spaceBelow < totalBubbleH)
        val maxY = (screenHeightPx - totalBubbleH - bottomSafePx).coerceAtLeast(topSafePx)
        val yPx = if (placeAbove) {
            (anchorY - totalBubbleH - gapPx).coerceIn(topSafePx, maxY)
        } else {
            (effectiveBottomY + gapPx).coerceIn(topSafePx, maxY)
        }
        cardBoundsY = yPx..(yPx + cardHeightPx + caretH)
        val caretStartPx = (anchorX - sidePadPx - caretW / 2f)
            .coerceIn(with(density) { 14.dp.toPx() }, (screenWidthPx - sidePadPx * 2f - caretW - with(density) { 14.dp.toPx() }).coerceAtLeast(14f))
        val caretStartDp = with(density) { caretStartPx.toDp() }

        Column(
            modifier = Modifier
                .offset { IntOffset(0, yPx.roundToInt()) }
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            if (!placeAbove) {
                Canvas(
                    modifier = Modifier
                        .padding(start = caretStartDp)
                        .size(width = 16.dp, height = 9.dp)
                ) {
                    val path = Path().apply {
                        moveTo(size.width / 2f, 0f)
                        lineTo(size.width, size.height)
                        lineTo(0f, size.height)
                        close()
                    }
                    drawPath(path, color = noteBg)
                }
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = noteBg,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxCardHeightDp)
                    .nestedScroll(consumeCardNestedScroll)
                    .pointerInput(highlight.id) {
                        detectDragGestures { change, _ -> change.consume() }
                    }
                    .onSizeChanged { if (it.height > 0) cardHeightPx = it.height }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (highlight.applyToEntireBook) {
                        Text(
                            text = "${highlight.selectedText} · Everywhere in book",
                            color = noteInk.copy(alpha = 0.68f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(bodyScrollState)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onEdit
                                )
                        ) {
                            Text(
                                text = highlight.noteText?.takeIf { it.isNotBlank() } ?: highlight.selectedText,
                                color = noteInk,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                fontFamily = FontFamily.Serif
                            )
                            val imgPath = highlight.imagePath
                            val imgExists by androidx.compose.runtime.produceState(initialValue = false, imgPath) {
                                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    !imgPath.isNullOrBlank() && File(imgPath).exists()
                                }
                            }
                            if (imgExists && !imgPath.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 100.dp, max = 180.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.25f))
                                        .clickable { onOpenImage(imgPath) }
                                ) {
                                    AsyncImage(
                                        model = File(imgPath),
                                        contentDescription = "Note image",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 100.dp, max = 180.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .padding(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Fullscreen,
                                            contentDescription = "View full screen",
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (bodyScrollState.canScrollForward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(22.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, noteBg)
                                        )
                                    )
                            )
                        }
                    }
                    if (bodyScrollState.maxValue > 0) {
                        Spacer(Modifier.height(6.dp))
                        HorizontalDivider(color = noteInk.copy(alpha = 0.14f))
                        Spacer(Modifier.height(4.dp))
                    } else {
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onSelectHighlight != null) {
                            Text(
                                text = "Select",
                                color = noteInk.copy(alpha = 0.78f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable { onSelectHighlight() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Text(
                            text = "Edit",
                            color = noteInk.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { onEdit() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        Text(
                            text = "Delete",
                            color = noteInk.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable {
                                    onDelete()
                                    onDismiss()
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = noteInk, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            if (placeAbove) {
                Canvas(
                    modifier = Modifier
                        .padding(start = caretStartDp)
                        .size(width = 16.dp, height = 9.dp)
                ) {
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width / 2f, size.height)
                        close()
                    }
                    drawPath(path, color = noteBg)
                }
            }
        }
    }
}
