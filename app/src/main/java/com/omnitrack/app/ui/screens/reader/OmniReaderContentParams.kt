package com.omnitrack.app.ui.screens.reader

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.ReaderBookmarkEntity
import com.omnitrack.app.data.db.entity.ReaderHighlightEntity
import com.omnitrack.app.data.db.entity.ReaderReplaceRuleEntity
import com.omnitrack.app.data.db.entity.ReaderSessionEntity
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBookIndex
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.LocatedAnnotation
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.tts.ReaderTtsController
import com.omnitrack.app.data.reader.tts.ReaderTtsUiState
import com.omnitrack.app.data.repository.MediaRepository
import kotlinx.coroutines.CoroutineScope

/**
 * Cohesive parameter bundles for [OmniReaderLoadedContent] so neither `OmniReaderScreen` nor
 * `OmniReaderLoadedContent` incurs Compose debug dirty-bitmask bloat from 130+ flat parameters.
 */
internal class OmniReaderSessionData(
    val context: Context,
    val scope: CoroutineScope,
    val epubUri: String,
    val mediaId: Long,
    val mediaItem: MediaItemEntity?,
    val bookRuleKey: String,
    val activeSession: EpubBookSession,
    val activeChapter: ParsedChapterContent,
    val currentChapterIndex: Int,
    val currentChapterProvider: () -> ParsedChapterContent?,
    val currentChapterIndexProvider: () -> Int,
    val bookIndex: EpubBookIndex?,
    val indexProgress: Pair<Int, Int>,
    val overallProgressFraction: Float,
    val liveReaderSettings: ReaderThemeSettings,
    val onUpdateLiveSettings: (ReaderThemeSettings) -> Unit,
    val canvasTextColor: Color,
    val effectiveCanvasBg: Color,
    val bodyFontFamily: FontFamily,
    val fontRegistry: ReaderFontRegistry,
    val compiledReplaceRules: List<CompiledReplaceRule>,
    val compiledTtsFilters: List<CompiledReplaceRule>,
    val ttsFilterRules: List<ReaderReplaceRuleEntity>,
    val currentChapterHighlights: List<ReaderHighlightEntity>,
    val bookWideHighlights: List<ReaderHighlightEntity>,
    val bookmarks: List<ReaderBookmarkEntity>,
    val highlights: List<ReaderHighlightEntity>,
    val sessions: List<ReaderSessionEntity>,
    val totalWordsReadAllBooks: Long,
    val illustrations: List<EpubIllustration>,
    val positionHistory: List<ReaderPositionJumpPoint>,
    val searchHistory: List<String>,
    val isCurrentPositionBookmarked: Boolean,
    val externalHudNotice: Pair<String, Int>?,
    val isReaderPositionSettled: Boolean
)

internal class OmniReaderCanvasControls(
    val listState: LazyListState,
    val selectionRegistry: ReaderSelectionLayoutRegistry,
    val chapterSearchHitsCache: HashMap<String, List<LocatedAnnotation>>,
    val swipeOffsetX: Animatable<Float, AnimationVector1D>,
    val swipeAlpha: Animatable<Float, AnimationVector1D>,
    val chapterSwitchNestedScroll: NestedScrollConnection,
    val onCanvasBoundsChanged: (Float, Float) -> Unit,
    val onGestureStartedAtEdges: (Boolean, Boolean) -> Unit,
    val lastChapterSwitchMsProvider: () -> Long,
    val onLastChapterSwitchMsChange: (Long) -> Unit,
    val onLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int) -> Unit,
    val onPromoteContinuousChapter: (loaded: ParsedChapterContent, blockIdx: Int, scrollOffsetPx: Int) -> Unit,
    val continuousLeadingOffset: Int,
    val onContinuousLeadingOffsetChange: (Int) -> Unit,
    val continuousResetNonce: Int,
    val hasPendingJumpScroll: Boolean,
    val onScrubTargetChapterLoaded: (targetCh: Int, targetBlk: Int, loaded: ParsedChapterContent) -> Unit,
    val onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit,
    val onNavigateToTocNode: (EpubTocNode) -> Unit,
    val onJumpToAnnotationAndRepair: (Int, Int, String, Int, String?, Boolean, suspend (Int, Int, Int, Int, String) -> Unit) -> Unit,
    val onRecordCurrentPositionInHistory: () -> Unit,
    val onLinkClick: (String, String, Offset) -> Unit,
    val onLinkClickInChapter: ((chapterIndex: Int, href: String, label: String, anchorOffset: Offset) -> Unit)?,
    val onToggleBookmark: () -> Unit,
    val onOpenDetails: ((Long) -> Unit)?,
    val onOpenReaderSettings: () -> Unit,
    val onOpenBackupImport: () -> Unit,
    val onPickCustomFontFolder: () -> Unit,
    val onBack: () -> Unit
)

internal class OmniReaderTtsAndDeps(
    val ttsController: ReaderTtsController,
    val ttsState: ReaderTtsUiState,
    val prefManager: PreferenceManager,
    val repository: MediaRepository,
    val haptic: HapticFeedback,
    val densityLocal: Density
)

internal class OmniReaderReadiumBridgeParams(
    val readiumEnabled: Boolean,
    val showReadiumSwitch: Boolean,
    val readiumController: ReadiumReaderController?,
    val readiumInitialLocatorJson: String?,
    val onReadiumLocatorChanged: (progression: Float, chapterIndex: Int, locatorJson: String) -> Unit,
    val onReadiumLiveChapterProgressionChanged: (Double) -> Unit,
    val onToggleReadiumEngine: (Boolean) -> Unit,
    val onReadiumFallbackToNative: () -> Unit,
    val onOpenReadiumIllustrationHref: (String) -> Unit,
    val readiumChapterIndex: Int,
    val readiumChapterProgression: () -> Double,
    val onReadiumFootnoteHref: (String, String) -> Unit,
    val onRestoreHistoryEntry: ((ReaderPositionJumpPoint) -> Unit)?
)
