package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBlock
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import com.omnitrack.app.data.reader.ReaderTextReplacer
import java.io.File
import kotlin.math.hypot

internal val LINK_NIGHT_BLUE = Color(0xFF8A94D6)
internal val NOTE_ACCENT_BAR = Color(0xFFC49A6C)
internal val SCENARIO_BORDER_GRAY = Color(0xFF666666)
internal val SELECTION_HANDLE_BLUE = Color(0xFF2196F3)
internal val SEARCH_MATCH_ACTIVE_GOLD = Color(0xFFB46900)
internal val SEARCH_MATCH_SECONDARY_GOLD = Color(0x45F3C64F)
internal val SEARCH_MATCH_GOLD = Color(0x99F3C64F)
internal val TTS_WORD_ACTIVE_TEAL = Color(0xFF1B8F8C)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReaderChapterBlockItem(
    block: EpubBlock,
    blockIndex: Int,
    settings: ReaderThemeSettings,
    canvasTextColor: Color,
    bodyFontFamily: FontFamily,
    fontRegistry: ReaderFontRegistry = ReaderFontRegistry.DEFAULT,
    suppressAutoIndentAfter: Boolean = false,
    baseFontStyle: FontStyle,
    textAlign: TextAlign,
    indentPrefix: String,
    compiledReplaceRules: List<CompiledReplaceRule>,
    blockHighlights: List<ReaderHighlightEntity>,
    bookWideHighlights: List<ReaderHighlightEntity> = emptyList(),
    activeSelection: ActiveInPlaceSelection? = null,
    selectionProvider: () -> ActiveInPlaceSelection? = { activeSelection },
    selectionRegistry: ReaderSelectionLayoutRegistry? = null,
    activeSearchHighlightQuery: String? = null,
    activeSearchCaseSensitive: Boolean = false,
    activeSearchWholeWord: Boolean = false,
    activeSearchPrimaryRange: IntRange? = null,
    activeTtsSentenceRange: IntRange? = null,
    activeTtsWordRange: IntRange? = null,
    ttsSentenceRangeProvider: () -> IntRange? = { activeTtsSentenceRange },
    ttsWordRangeProvider: () -> IntRange? = { activeTtsWordRange },
    ttsHighlightColor: Color = Color(0xFF0E5E5D),
    projectedBlockHighlights: List<Pair<ReaderHighlightEntity, IntRange>>? = null,
    allBlocks: List<EpubBlock> = emptyList(),
    isJumpFlashTarget: Boolean = false,
    onLongPressDragStateChange: ((isDragging: Boolean, rootTouch: Offset?) -> Unit)? = null,
    compactPrevImage: Boolean = false,
    compactNextImage: Boolean = false,
    onToggleOverlayOrStopScroll: () -> Unit,
    onLinkClick: (href: String, label: String, anchorOffset: Offset) -> Unit,
    onTapHighlight: (highlight: ReaderHighlightEntity, hitStart: Int, hitEnd: Int, blockText: String, anchorOffset: Offset) -> Unit,
    onSelectExistingHighlight: (highlight: ReaderHighlightEntity, hitStart: Int, hitEnd: Int, blockText: String, anchorOffset: Offset) -> Unit,
    onStartSelection: (ActiveInPlaceSelection) -> Unit,
    onUpdateSelection: (ActiveInPlaceSelection) -> Unit,
    onClearSelection: () -> Unit,
    onOpenIllustration: (filePath: String) -> Unit
) {
    when (block) {
        is EpubBlock.Heading -> ReaderHeadingBlockItem(
            block = block,
            blockIndex = blockIndex,
            settings = settings,
            canvasTextColor = canvasTextColor,
            bodyFontFamily = bodyFontFamily,
            fontRegistry = fontRegistry,
            compiledReplaceRules = compiledReplaceRules,
            blockHighlights = blockHighlights,
            bookWideHighlights = bookWideHighlights,
            projectedBlockHighlights = projectedBlockHighlights,
            selectionProvider = selectionProvider,
            selectionRegistry = selectionRegistry,
            activeSearchHighlightQuery = activeSearchHighlightQuery,
            activeSearchCaseSensitive = activeSearchCaseSensitive,
            activeSearchWholeWord = activeSearchWholeWord,
            activeSearchPrimaryRange = activeSearchPrimaryRange,
            ttsSentenceRangeProvider = ttsSentenceRangeProvider,
            ttsWordRangeProvider = ttsWordRangeProvider,
            ttsHighlightColor = ttsHighlightColor,
            allBlocks = allBlocks,
            isJumpFlashTarget = isJumpFlashTarget,
            onLongPressDragStateChange = onLongPressDragStateChange,
            onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
            onLinkClick = onLinkClick,
            onTapHighlight = onTapHighlight,
            onSelectExistingHighlight = onSelectExistingHighlight,
            onStartSelection = onStartSelection,
            onUpdateSelection = onUpdateSelection,
            onClearSelection = onClearSelection
        )

        is EpubBlock.Paragraph -> ReaderParagraphBlockItem(
            block = block,
            blockIndex = blockIndex,
            settings = settings,
            canvasTextColor = canvasTextColor,
            bodyFontFamily = bodyFontFamily,
            fontRegistry = fontRegistry,
            suppressAutoIndentAfter = suppressAutoIndentAfter,
            baseFontStyle = baseFontStyle,
            indentPrefix = indentPrefix,
            compiledReplaceRules = compiledReplaceRules,
            blockHighlights = blockHighlights,
            bookWideHighlights = bookWideHighlights,
            projectedBlockHighlights = projectedBlockHighlights,
            selectionProvider = selectionProvider,
            selectionRegistry = selectionRegistry,
            activeSearchHighlightQuery = activeSearchHighlightQuery,
            activeSearchCaseSensitive = activeSearchCaseSensitive,
            activeSearchWholeWord = activeSearchWholeWord,
            activeSearchPrimaryRange = activeSearchPrimaryRange,
            ttsSentenceRangeProvider = ttsSentenceRangeProvider,
            ttsWordRangeProvider = ttsWordRangeProvider,
            ttsHighlightColor = ttsHighlightColor,
            allBlocks = allBlocks,
            isJumpFlashTarget = isJumpFlashTarget,
            onLongPressDragStateChange = onLongPressDragStateChange,
            onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
            onLinkClick = onLinkClick,
            onTapHighlight = onTapHighlight,
            onSelectExistingHighlight = onSelectExistingHighlight,
            onStartSelection = onStartSelection,
            onUpdateSelection = onUpdateSelection,
            onClearSelection = onClearSelection
        )

        is EpubBlock.StyledBox -> ReaderStyledBoxBlock(
            block = block,
            blockIndex = blockIndex,
            settings = settings,
            canvasTextColor = canvasTextColor,
            bodyFontFamily = bodyFontFamily,
            fontRegistry = fontRegistry,
            compiledReplaceRules = compiledReplaceRules,
            blockHighlights = blockHighlights,
            bookWideHighlights = bookWideHighlights,
            projectedBlockHighlights = projectedBlockHighlights,
            activeSelection = activeSelection,
            selectionProvider = selectionProvider,
            selectionRegistry = selectionRegistry,
            activeSearchHighlightQuery = activeSearchHighlightQuery,
            activeSearchCaseSensitive = activeSearchCaseSensitive,
            activeSearchWholeWord = activeSearchWholeWord,
            activeSearchPrimaryRange = activeSearchPrimaryRange,
            activeTtsSentenceRange = activeTtsSentenceRange,
            activeTtsWordRange = activeTtsWordRange,
            ttsSentenceRangeProvider = ttsSentenceRangeProvider,
            ttsWordRangeProvider = ttsWordRangeProvider,
            ttsHighlightColor = ttsHighlightColor,
            allBlocks = allBlocks,
            isJumpFlashTarget = isJumpFlashTarget,
            onLongPressDragStateChange = onLongPressDragStateChange,
            onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
            onLinkClick = onLinkClick,
            onTapHighlight = onTapHighlight,
            onSelectExistingHighlight = onSelectExistingHighlight,
            onStartSelection = onStartSelection,
            onUpdateSelection = onUpdateSelection,
            onClearSelection = onClearSelection
        )

        is EpubBlock.Table -> ReaderRichTableBlock(
            block = block,
            settings = settings,
            canvasTextColor = canvasTextColor,
            fontRegistry = fontRegistry
        )

        is EpubBlock.Illustration -> ReaderIllustrationBlockItem(
            block = block,
            settings = settings,
            canvasTextColor = canvasTextColor,
            fontRegistry = fontRegistry,
            compactPrevImage = compactPrevImage,
            compactNextImage = compactNextImage,
            selectionProvider = selectionProvider,
            onClearSelection = onClearSelection,
            onToggleOverlayOrStopScroll = onToggleOverlayOrStopScroll,
            onOpenIllustration = onOpenIllustration
        )

        is EpubBlock.Divider -> ReaderPublisherDivider(
            block = block,
            canvasTextColor = canvasTextColor
        )
    }
}
