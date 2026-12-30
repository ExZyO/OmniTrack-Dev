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

internal class BoundaryPullRef(var value: Float = 0f, var didHaptic: Boolean = false)

internal fun locatorHrefAndProgression(json: String?): Pair<String?, Double?> {
    if (json.isNullOrBlank()) return null to null
    return runCatching {
        val obj = JSONObject(json)
        val href = obj.optString("href").takeIf { it.isNotBlank() }
        val prog = obj.optJSONObject("locations")
            ?.takeIf { it.has("progression") }?.optDouble("progression")
        href to prog
    }.getOrDefault(null to null)
}

/**
 * Holds Readium engine state, effects, and handlers outside `OmniReaderScreen`
 * so `OmniReaderScreen` stays well below ART's 16,384 DEX instruction JIT limit.
 */
@Stable
internal class OmniReaderReadiumState(
    val epubUri: String,
    initialLooksLikeEpub: Boolean,
    val controller: ReadiumReaderController
) {
    var looksLikeEpub by mutableStateOf(initialLooksLikeEpub)
    var readerEngineOverride by mutableStateOf<Int?>(null)
    var readerEngineOverrideLoaded by mutableStateOf(false)
    var initialLocatorJson by mutableStateOf<String?>(null)
    var progression by mutableFloatStateOf(0f)
    var liveChapterProgression by mutableDoubleStateOf(0.0)
    var hasLiveJsScrollProg by mutableStateOf(false)
    var optimisticallyRemovedBookmarkIds by mutableStateOf<Set<Long>>(emptySet())
    var chapterIndex by mutableIntStateOf(0)
    var locatorJson by mutableStateOf<String?>(null)
    var locatorEmitted by mutableStateOf(false)
    var pendingNativeToReadiumJump by mutableStateOf<Triple<Int, String, Double>?>(null)
    var pendingAudiobookReadiumSync by mutableStateOf<Pair<Int, Double>?>(null)

    fun isEnabled(globalDefault: Boolean): Boolean =
        looksLikeEpub && readerEngineOverrideLoaded &&
            ((readerEngineOverride ?: if (globalDefault) 1 else 0) == 1)

    fun isPositionBookmarked(
        bookmarks: List<ReaderBookmarkEntity>,
        currentChapterBlockCount: Int = 0
    ): Boolean {
        val (curHref, locProg) = locatorHrefAndProgression(locatorJson)
        val effectiveProg = liveChapterProgression.takeIf { it.isFinite() } ?: locProg
        val estimatedBlock = if (currentChapterBlockCount > 0 && effectiveProg != null) {
            ReadiumParityLogic.blockIndexForProgression(effectiveProg, currentChapterBlockCount)
        } else -1
        val removed = optimisticallyRemovedBookmarkIds
        return bookmarks.any { bm ->
            if (bm.id in removed) return@any false
            if (!bm.locatorJson.isNullOrBlank()) {
                val (bmHref, bmProg) = locatorHrefAndProgression(bm.locatorJson)
                ReadiumParityLogic.bookmarkMatches(
                    bmHref, bmProg, bm.locatorJson,
                    curHref, effectiveProg,
                    // Do not match by identical stale locatorJson when live scroll has moved away.
                    if (locProg != null && effectiveProg != null && abs(effectiveProg - locProg) > ReadiumParityLogic.BOOKMARK_MATCH_TOLERANCE) null else locatorJson
                )
            } else {
                // Cross-mode parity: match bookmarks saved in Normal reader tightly at the exact block.
                // For start-of-chapter bookmarks (block 0), hide the corner ribbon as soon as the user scrolls past the top.
                bm.chapterIndex == chapterIndex &&
                    estimatedBlock >= 0 &&
                    bm.blockIndex == estimatedBlock &&
                    (bm.blockIndex > 0 || (effectiveProg != null && effectiveProg <= 0.008))
            }
        }
    }

    fun onLiveChapterProgression(newChapterProg: Double) {
        hasLiveJsScrollProg = true
        liveChapterProgression = newChapterProg.coerceIn(0.0, 1.0)
    }

    fun onLocatorChanged(
        newProgression: Float,
        newChapterIndex: Int,
        newLocatorJson: String,
        currentChapterIndex: Int,
        onChapterIndexSync: (Int) -> Unit
    ) {
        val chapterChanged = chapterIndex != newChapterIndex
        progression = newProgression
        chapterIndex = newChapterIndex
        if (chapterChanged) {
            hasLiveJsScrollProg = false
        }
        if (newLocatorJson.isNotBlank()) {
            locatorJson = newLocatorJson
            // Only seed from Readium's scrollTop/scrollHeight locator before JS scrollTop/maxScroll arrives,
            // otherwise Readium overwrites live scroll ratio with a different scale and causes bookmark drift/flashing.
            if (!hasLiveJsScrollProg || chapterChanged) {
                locatorHrefAndProgression(newLocatorJson).second?.let { prog ->
                    liveChapterProgression = prog.coerceIn(0.0, 1.0)
                }
            }
        }
        locatorEmitted = true
        if (currentChapterIndex != newChapterIndex) {
            onChapterIndexSync(newChapterIndex)
        }
    }

    fun recordPositionInHistory(
        currentHistory: List<ReaderPositionJumpPoint>,
        session: EpubBookSession?,
        currentChapter: ParsedChapterContent?,
        totalWords: Int = 0
    ): List<ReaderPositionJumpPoint> {
        val currentJson = controller.currentLocatorJson() ?: locatorJson
        val top = currentHistory.firstOrNull()
        if (top != null && top.locatorJson == currentJson && currentJson != null) {
            return currentHistory
        }
        val title = session?.chapters?.getOrNull(chapterIndex)?.title
            ?: currentChapter?.title.orEmpty()
        val entry = ReaderPositionJumpPoint(
            timestampMs = System.currentTimeMillis(),
            chapterIndex = chapterIndex,
            blockIndex = ReadiumParityLogic.blockIndexForProgression(
                controller.chapterProgression,
                currentChapter?.blocks?.size ?: 0
            ),
            scrollOffsetPx = 0,
            pageRatioLabel = ReadiumParityLogic.formatPageRatio(
                progression,
                totalWords,
                session?.chapters?.size ?: 1
            ),
            snippet = controller.currentLocatorText() ?: title,
            locatorJson = currentJson
        )
        return (listOf(entry) + currentHistory.filterNot {
            it.locatorJson == entry.locatorJson && entry.locatorJson != null
        }).take(10)
    }

    fun navigateToChapter(
        scope: CoroutineScope,
        session: EpubBookSession,
        safeIdx: Int,
        blockIdx: Int,
        scrollToBottom: Boolean,
        getCurrentChapterIndex: () -> Int,
        onChapterIndexChange: (Int) -> Unit,
        onChapterLoaded: (ParsedChapterContent) -> Unit
    ) {
        val prevIdx = getCurrentChapterIndex()
        val direction = if (safeIdx < prevIdx) -1 else 1
        onChapterIndexChange(safeIdx)
        chapterIndex = safeIdx
        if (scrollToBottom) {
            controller.goChapterProgression(safeIdx, 0.999, -1, enforceLanding = true)
        } else if (blockIdx > 0) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { session.loadChapter(safeIdx, extractImages = false) }
                if (getCurrentChapterIndex() == safeIdx) onChapterLoaded(loaded)
                val prog = if (loaded.blocks.isEmpty()) 0.0 else
                    blockIdx.toDouble() / loaded.blocks.size
                controller.goChapterProgression(safeIdx, prog, direction = direction)
            }
            return
        } else {
            controller.goChapter(safeIdx, direction = direction)
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { session.loadChapter(safeIdx, extractImages = false) }
            if (getCurrentChapterIndex() == safeIdx) onChapterLoaded(loaded)
        }
    }

    fun navigateToTocNode(
        scope: CoroutineScope,
        session: EpubBookSession,
        node: EpubTocNode,
        safeIdx: Int,
        getCurrentChapterIndex: () -> Int,
        onChapterIndexChange: (Int) -> Unit,
        onChapterLoaded: (ParsedChapterContent) -> Unit
    ) {
        onChapterIndexChange(safeIdx)
        chapterIndex = safeIdx
        if (node.href.isNotBlank()) {
            controller.goHref(node.href, node.anchorId)
        } else {
            controller.goChapter(safeIdx)
        }
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { session.loadChapter(safeIdx, extractImages = false) }
            if (getCurrentChapterIndex() == safeIdx) onChapterLoaded(loaded)
        }
    }

    fun jumpToAnnotation(
        scope: CoroutineScope,
        session: EpubBookSession,
        safeIdx: Int,
        matchText: String,
        compiledReplaceRules: List<CompiledReplaceRule>,
        getCurrentChapterIndex: () -> Int,
        onChapterIndexChange: (Int) -> Unit,
        onChapterLoaded: (ParsedChapterContent) -> Unit
    ) {
        onChapterIndexChange(safeIdx)
        chapterIndex = safeIdx
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { session.loadChapter(safeIdx, extractImages = false) }
            if (getCurrentChapterIndex() == safeIdx) onChapterLoaded(loaded)
            val chapterText = loaded.blocks.joinToString("\n") { b ->
                ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
            }
            val ctx = ReadiumParityLogic.textContext(chapterText, matchText)
            val prog = if (chapterText.isEmpty()) 0.0 else
                chapterText.indexOf(ctx.highlight).coerceAtLeast(0).toDouble() / chapterText.length
            controller.goTextContext(safeIdx, prog, ctx.before, ctx.highlight, ctx.after)
        }
    }

    fun setEngineEnabled(
        enabled: Boolean,
        wasReadium: Boolean,
        scope: CoroutineScope,
        repository: MediaRepository,
        session: EpubBookSession?,
        currentChapter: ParsedChapterContent?,
        compiledReplaceRules: List<CompiledReplaceRule>,
        nativeChapter: Int,
        nativeBlock: Int,
        nativeOffset: Int,
        nativeProgress: Float,
        onClearSelection: () -> Unit,
        onStopAutoScroll: () -> Unit,
        onLoadNativeChapter: (Int, Int) -> Unit,
        onCommitEngineSettings: () -> Unit = {}
    ) {
        if (enabled == wasReadium) return
        onClearSelection()
        if (enabled) onStopAutoScroll()
        scope.launch {
            var resolvedNativeBlock = 0
            runCatching {
                if (wasReadium) {
                    // Capture live JS visible paragraph BEFORE unmounting ReadiumCanvasHost
                    val liveProg = liveChapterProgression.takeIf { it.isFinite() && it > 0.0 }
                        ?: controller.chapterProgression
                    val topSnippet = runCatching { controller.visibleTopParagraphSnippet() }.getOrNull()
                    val loaded = session?.let { s ->
                        withContext(Dispatchers.IO) { runCatching { s.loadChapter(chapterIndex, extractImages = false) }.getOrNull() }
                    } ?: currentChapter
                    resolvedNativeBlock = resolveExactNativeBlock(
                        loaded = loaded,
                        topSnippet = topSnippet,
                        chapterProgression = liveProg,
                        compiledReplaceRules = compiledReplaceRules
                    )
                    repository.updateLocalEpubReaderPosition(
                        uri = epubUri,
                        chapterIndex = chapterIndex,
                        blockIndex = resolvedNativeBlock,
                        scrollOffsetPx = 0,
                        progressPercent = progression * 100f,
                        locatorJson = controller.currentLocatorJson() ?: locatorJson
                    )
                } else {
                    repository.updateLocalEpubReaderPosition(
                        uri = epubUri,
                        chapterIndex = nativeChapter,
                        blockIndex = nativeBlock,
                        scrollOffsetPx = nativeOffset,
                        progressPercent = nativeProgress * 100f
                    )
                }
            }
            runCatching {
                repository.updateReaderEngineOverride(epubUri, if (enabled) 1 else 0)
            }
            onCommitEngineSettings()
            if (enabled) {
                val loaded = currentChapter?.takeIf { it.chapterIndex == nativeChapter }
                    ?: session?.let { s ->
                        withContext(Dispatchers.IO) { runCatching { s.loadChapter(nativeChapter, extractImages = false) }.getOrNull() }
                    }
                val blocks = loaded?.blocks.orEmpty()
                val chapterHref = session?.chapters?.getOrNull(nativeChapter)?.href.orEmpty()
                val exactBlockProg = if (blocks.isNotEmpty()) {
                    (nativeBlock.coerceIn(0, blocks.lastIndex).toDouble() / blocks.size.toDouble())
                        .coerceIn(0.0, 0.999)
                } else 0.0
                val blockText = blocks.getOrNull(nativeBlock)
                    ?.let { ReaderAnnotationLocator.blockPlainText(it, compiledReplaceRules) }
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    .orEmpty()
                val synthesizedJson = if (chapterHref.isNotBlank()) {
                    runCatching {
                        val obj = JSONObject()
                            .put("href", chapterHref)
                            .put("type", "application/xhtml+xml")
                            .put(
                                "locations",
                                JSONObject()
                                    .put("progression", exactBlockProg)
                                    .put("totalProgression", nativeProgress.toDouble().coerceIn(0.0, 1.0))
                            )
                        if (blockText.length >= 6) {
                            val chapterText = blocks.joinToString("\n") { b ->
                                ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
                            }
                            val ctx = ReadiumParityLogic.textContext(chapterText, blockText.take(120))
                            obj.put(
                                "text",
                                JSONObject()
                                    .put("before", ctx.before)
                                    .put("highlight", ctx.highlight.ifBlank { blockText.take(180) })
                                    .put("after", ctx.after)
                            )
                        }
                        obj.toString()
                    }.getOrNull()
                } else null
                initialLocatorJson = synthesizedJson ?: locatorJson?.takeIf { chapterIndex == nativeChapter }
                pendingNativeToReadiumJump = if (blockText.length >= 6 && nativeBlock > 0) {
                    Triple(nativeChapter, blockText.take(160), exactBlockProg)
                } else null
                chapterIndex = nativeChapter
                progression = nativeProgress
                liveChapterProgression = exactBlockProg
                locatorEmitted = false
                readerEngineOverride = 1
            } else {
                pendingNativeToReadiumJump = null
                readerEngineOverride = 0
                onLoadNativeChapter(chapterIndex, resolvedNativeBlock)
            }
            readerEngineOverrideLoaded = true
        }
    }

    private fun resolveExactNativeBlock(
        loaded: ParsedChapterContent?,
        topSnippet: String?,
        chapterProgression: Double,
        compiledReplaceRules: List<CompiledReplaceRule>
    ): Int {
        val blocks = loaded?.blocks.orEmpty()
        if (blocks.isEmpty()) return 0
        val cleanSnippet = topSnippet?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (cleanSnippet.length >= 8) {
            val probe = cleanSnippet.take(48)
            val idx = blocks.indexOfFirst { block ->
                val txt = ReaderAnnotationLocator.blockPlainText(block, compiledReplaceRules)
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    .orEmpty()
                txt.isNotEmpty() && (txt.contains(probe, ignoreCase = true) || cleanSnippet.contains(txt.take(48), ignoreCase = true))
            }
            if (idx >= 0) return idx
        }
        return ReadiumParityLogic.blockIndexForProgression(chapterProgression, blocks.size)
    }

    fun fallbackToNative(
        scope: CoroutineScope,
        repository: MediaRepository,
        onClearSelection: () -> Unit,
        onStopAutoScroll: () -> Unit,
        onLoadNativeChapter: (Int) -> Unit
    ) {
        onClearSelection()
        onStopAutoScroll()
        val flushLocator = controller.currentLocatorJson() ?: locatorJson
        val flushChapter = chapterIndex
        val flushProgression = progression
        val flushEmitted = locatorEmitted
        scope.launch {
            if (flushEmitted && !flushLocator.isNullOrBlank()) {
                runCatching {
                    repository.updateLocalEpubReaderPosition(
                        uri = epubUri,
                        chapterIndex = flushChapter,
                        blockIndex = 0,
                        scrollOffsetPx = 0,
                        progressPercent = flushProgression * 100f,
                        locatorJson = flushLocator
                    )
                }
            }
            runCatching { repository.updateReaderEngineOverride(epubUri, 0) }
        }
        readerEngineOverride = 0
        readerEngineOverrideLoaded = true
        onLoadNativeChapter(chapterIndex)
    }

    fun openIllustrationHref(
        context: Context,
        scope: CoroutineScope,
        href: String,
        illustrations: List<EpubIllustration>,
        session: EpubBookSession?,
        onOpenPath: (String) -> Unit
    ) {
        val base = href.substringBefore('#').substringBefore('?')
            .substringAfterLast('/').lowercase()
        val decodedBase = runCatching { Uri.decode(base) }.getOrDefault(base)
        fun findIn(list: List<EpubIllustration>): EpubIllustration? =
            list.firstOrNull { ill ->
                listOf(
                    ill.fileName,
                    ill.resolvedZipHref.substringAfterLast('/'),
                    ill.filePath.substringAfterLast('/')
                ).any { candidate ->
                    candidate.lowercase() == decodedBase ||
                        runCatching { Uri.decode(candidate) }.getOrDefault(candidate)
                            .lowercase() == decodedBase
                }
            }
        val immediate = findIn(illustrations)
            ?: session?.getCurrentIllustrationsSnapshot()?.let(::findIn)
        scope.launch {
            val illus = immediate ?: run {
                if (session != null) {
                    runCatching { session.buildSearchAndStatsIndex() }
                    findIn(session.getCurrentIllustrationsSnapshot())
                        ?: findIn(session.illustrationsFlow.value)
                } else null
            }
            if (illus == null) {
                Toast.makeText(context, "Illustration not found", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val path = session?.ensureIllustrationFile(illus)
                ?: illus.filePath.takeIf { it.isNotBlank() }
            if (!path.isNullOrBlank()) {
                onOpenPath(path)
            } else {
                Toast.makeText(context, "Illustration not found", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun toggleBookmark(
        context: Context,
        scope: CoroutineScope,
        repository: MediaRepository,
        mediaId: Long,
        bookmarks: List<ReaderBookmarkEntity>,
        session: EpubBookSession?,
        currentChapter: ParsedChapterContent?,
        compiledReplaceRules: List<CompiledReplaceRule> = emptyList()
    ) {
        val chIdx = chapterIndex
        val curLocator = controller.currentLocatorJson() ?: locatorJson
        val (curHref, locProg) = locatorHrefAndProgression(curLocator)
        val initialProg = liveChapterProgression.takeIf { it.isFinite() } ?: locProg ?: controller.chapterProgression
        val initialBlock = ReadiumParityLogic.blockIndexForProgression(
            initialProg,
            currentChapter?.blocks?.size ?: 0
        )
        fun findMatching(prog: Double, block: Int): List<ReaderBookmarkEntity> = bookmarks.filter { bm ->
            if (bm.id in optimisticallyRemovedBookmarkIds) return@filter false
            if (!bm.locatorJson.isNullOrBlank()) {
                val (bmHref, bmProg) = locatorHrefAndProgression(bm.locatorJson)
                ReadiumParityLogic.bookmarkMatches(
                    bmHref, bmProg, bm.locatorJson, curHref, prog,
                    if (locProg != null && abs(prog - locProg) > ReadiumParityLogic.BOOKMARK_MATCH_TOLERANCE) null else curLocator
                )
            } else {
                bm.chapterIndex == chIdx && abs(bm.blockIndex - block) <= 1
            }
        }
        val immediateMatches = findMatching(initialProg, initialBlock)
        if (immediateMatches.isNotEmpty()) {
            val removeIds = immediateMatches.map { it.id }.toSet()
            optimisticallyRemovedBookmarkIds = optimisticallyRemovedBookmarkIds + removeIds
            scope.launch {
                immediateMatches.forEach { repository.deleteReaderBookmarkById(it.id) }
                Toast.makeText(context, "Bookmark removed", Toast.LENGTH_SHORT).show()
            }
            return
        }
        scope.launch {
            val liveJsRatio = runCatching { controller.readCurrentScrollRatioAsync() }.getOrNull()
            val effectiveProg = liveJsRatio ?: initialProg
            if (liveJsRatio != null) {
                hasLiveJsScrollProg = true
                liveChapterProgression = liveJsRatio
            }
            val estBlock = ReadiumParityLogic.blockIndexForProgression(
                effectiveProg,
                currentChapter?.blocks?.size ?: 0
            )
            val lateMatches = findMatching(effectiveProg, estBlock)
            if (lateMatches.isNotEmpty()) {
                val removeIds = lateMatches.map { it.id }.toSet()
                optimisticallyRemovedBookmarkIds = optimisticallyRemovedBookmarkIds + removeIds
                lateMatches.forEach { repository.deleteReaderBookmarkById(it.id) }
                Toast.makeText(context, "Bookmark removed", Toast.LENGTH_SHORT).show()
            } else {
                val title = session?.chapters?.getOrNull(chIdx)?.title
                    ?: currentChapter?.title.orEmpty()
                // Capture the actual first visible paragraph/sentence on screen (not the chapter title!)
                val visibleSnippet = runCatching { controller.visibleTopParagraphSnippet() }
                    .getOrNull()
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    ?.take(280)
                    ?.takeIf { it.length >= 4 }
                val locatorSnippet = controller.currentLocatorText()
                    ?.replace(Regex("\\s+"), " ")?.trim()?.take(280)
                    ?.takeIf { it.isNotBlank() }
                val snippet = visibleSnippet ?: locatorSnippet ?: title
                val loaded = currentChapter?.takeIf { it.chapterIndex == chIdx }
                    ?: session?.let { s ->
                        withContext(Dispatchers.IO) { runCatching { s.loadChapter(chIdx, extractImages = false) }.getOrNull() }
                    }
                val exactBlock = resolveExactNativeBlock(
                    loaded = loaded,
                    topSnippet = visibleSnippet ?: locatorSnippet,
                    chapterProgression = effectiveProg,
                    compiledReplaceRules = compiledReplaceRules
                )
                // Enrich saved locatorJson with exact live scroll ratio and visible text context
                val enrichedLocator = runCatching {
                    val baseObj = if (!curLocator.isNullOrBlank()) JSONObject(curLocator) else JSONObject()
                    if (baseObj.optString("href").isBlank()) {
                        session?.chapters?.getOrNull(chIdx)?.href?.takeIf { it.isNotBlank() }?.let {
                            baseObj.put("href", it).put("type", "application/xhtml+xml")
                        }
                    }
                    val locs = baseObj.optJSONObject("locations") ?: JSONObject()
                    locs.put("progression", effectiveProg.coerceIn(0.0, 1.0))
                    locs.put("totalProgression", progression.toDouble().coerceIn(0.0, 1.0))
                    baseObj.put("locations", locs)
                    if (!visibleSnippet.isNullOrBlank()) {
                        val txtObj = baseObj.optJSONObject("text") ?: JSONObject()
                        if (txtObj.optString("highlight").isBlank()) {
                            txtObj.put("highlight", visibleSnippet.take(180))
                        }
                        baseObj.put("text", txtObj)
                    }
                    baseObj.toString()
                }.getOrNull() ?: curLocator
                repository.insertReaderBookmark(
                    ReaderBookmarkEntity(
                        epubUri = epubUri,
                        mediaId = mediaId.takeIf { it > 0L },
                        chapterIndex = chIdx,
                        blockIndex = exactBlock,
                        scrollOffsetPx = 0,
                        progressPercent = progression,
                        chapterTitle = title,
                        snippet = snippet,
                        locatorJson = enrichedLocator
                    )
                )
                Toast.makeText(context, "Bookmarked", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun handleFootnoteHref(
        context: Context,
        scope: CoroutineScope,
        session: EpubBookSession?,
        href: String,
        label: String,
        getCurrentChapterIndex: () -> Int,
        onRecordHistory: () -> Unit,
        onClearSelection: () -> Unit,
        onChapterIndexChange: (Int) -> Unit,
        onChapterLoaded: (ParsedChapterContent) -> Unit,
        onShowFootnotePopup: (FootnotePopupState) -> Unit
    ) {
        val s = session ?: return
        scope.launch {
            when (val target = s.resolveHrefToTarget(chapterIndex, href)) {
                is EpubLinkTarget.Footnote -> onShowFootnotePopup(
                    FootnotePopupState(
                        label = label.ifBlank { target.id },
                        bodyText = target.text,
                        anchorOffset = null,
                        targetChapterIndex = target.targetChapterIndex,
                        targetAnchorId = target.targetAnchorId
                    )
                )
                is EpubLinkTarget.InternalChapter -> {
                    onRecordHistory()
                    onClearSelection()
                    onChapterIndexChange(target.chapterIndex)
                    chapterIndex = target.chapterIndex
                    controller.goHref(href)
                    scope.launch {
                        val loaded = withContext(Dispatchers.IO) {
                            s.loadChapter(target.chapterIndex, extractImages = false)
                        }
                        if (getCurrentChapterIndex() == target.chapterIndex) {
                            onChapterLoaded(loaded)
                        }
                    }
                }
                is EpubLinkTarget.ExternalUrl -> runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                }
                null -> {
                    AppLogger.d("ReaderLink", "Readium link '$href' from ch=$chapterIndex -> unresolved target (staying put)")
                }
            }
        }
    }
}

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

@Composable
internal fun rememberChapterSwitchNestedScroll(
    densityLocal: Density,
    listState: LazyListState,
    haptic: HapticFeedback,
    boundaryPullRef: BoundaryPullRef,
    liveReaderSettings: ReaderThemeSettings,
    session: EpubBookSession?,
    currentChapterIndex: Int,
    activeSelection: ActiveInPlaceSelection?,
    ttsActive: Boolean,
    gestureStartedAtBottomProvider: () -> Boolean,
    gestureStartedAtTopProvider: () -> Boolean,
    lastChapterSwitchMsProvider: () -> Long,
    onLastChapterSwitchMsChange: (Long) -> Unit,
    onNavigateToChapter: (targetIdx: Int, blockIdx: Int, scrollOffsetPx: Int, scrollToBottom: Boolean) -> Unit
): NestedScrollConnection {
    val latestSettings by rememberUpdatedState(liveReaderSettings)
    val latestSession by rememberUpdatedState(session)
    val latestChapterIndex by rememberUpdatedState(currentChapterIndex)
    val latestSelection by rememberUpdatedState(activeSelection)
    val latestTtsActive by rememberUpdatedState(ttsActive)

    return remember(densityLocal, listState, haptic, boundaryPullRef) {
        fun resolveThresholdPx(startedAtEdge: Boolean): Float = with(densityLocal) {
            when {
                latestSettings.continuousChapterScroll -> 40.dp.toPx()
                startedAtEdge -> 72.dp.toPx()
                latestSettings.chapterPullToSwitch -> 130.dp.toPx()
                else -> 92.dp.toPx()
            }
        }
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput ||
                    latestSelection != null ||
                    latestTtsActive ||
                    latestSettings.continuousChapterScroll ||
                    !latestSettings.chapterPullToSwitch
                ) {
                    return Offset.Zero
                }
                val s = latestSession ?: return Offset.Zero
                val canNext = latestChapterIndex < s.chapters.lastIndex
                val canPrev = latestChapterIndex > 0
                val atBottom = !listState.canScrollForward
                val atTop = !listState.canScrollBackward

                if (canNext && (boundaryPullRef.value < 0f || (atBottom && available.y < 0f))) {
                    val next = (boundaryPullRef.value + available.y).coerceAtMost(0f)
                    val threshold = resolveThresholdPx(gestureStartedAtBottomProvider())
                    if (abs(next) >= threshold && !boundaryPullRef.didHaptic) {
                        boundaryPullRef.didHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (abs(next) < threshold) {
                        boundaryPullRef.didHaptic = false
                    }
                    boundaryPullRef.value = next
                    return Offset(0f, available.y)
                }

                if (canPrev && (boundaryPullRef.value > 0f || (atTop && available.y > 0f))) {
                    val next = (boundaryPullRef.value + available.y).coerceAtLeast(0f)
                    val threshold = resolveThresholdPx(gestureStartedAtTopProvider())
                    if (next >= threshold && !boundaryPullRef.didHaptic) {
                        boundaryPullRef.didHaptic = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (next < threshold) {
                        boundaryPullRef.didHaptic = false
                    }
                    boundaryPullRef.value = next
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (abs(consumed.y) > 1f && boundaryPullRef.value != 0f) {
                    boundaryPullRef.value = 0f
                    boundaryPullRef.didHaptic = false
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val pull = boundaryPullRef.value
                boundaryPullRef.value = 0f
                boundaryPullRef.didHaptic = false
                if (latestSettings.continuousChapterScroll || !latestSettings.chapterPullToSwitch) return Velocity.Zero
                val s = latestSession ?: return Velocity.Zero
                val now = System.currentTimeMillis()
                if (latestSelection == null && now - lastChapterSwitchMsProvider() > 500L) {
                    val nextThresh = resolveThresholdPx(gestureStartedAtBottomProvider())
                    val prevThresh = resolveThresholdPx(gestureStartedAtTopProvider())
                    if (pull <= -nextThresh && latestChapterIndex < s.chapters.lastIndex) {
                        onLastChapterSwitchMsChange(now)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNavigateToChapter(latestChapterIndex + 1, 0, 0, false)
                        return available
                    } else if (pull >= prevThresh && latestChapterIndex > 0) {
                        onLastChapterSwitchMsChange(now)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onNavigateToChapter(latestChapterIndex - 1, 0, 0, true)
                        return available
                    }
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                boundaryPullRef.value = 0f
                boundaryPullRef.didHaptic = false
                return Velocity.Zero
            }
        }
    }
}

internal fun recordNativePositionInHistory(
    currentHistory: List<ReaderPositionJumpPoint>,
    session: EpubBookSession?,
    currentChapter: ParsedChapterContent?,
    currentChapterIndex: Int,
    listState: LazyListState,
    bookIndex: EpubBookIndex?,
    continuousLeadingOffset: Int = 0
): List<ReaderPositionJumpPoint> {
    val s = session ?: return currentHistory
    val ch = currentChapter ?: return currentHistory
    val curBlk = (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceIn(0, (ch.blocks.size - 1).coerceAtLeast(0))
    val curOff = listState.firstVisibleItemScrollOffset.coerceAtLeast(0)
    val top = currentHistory.firstOrNull()
    if (top != null && top.chapterIndex == currentChapterIndex && top.blockIndex == curBlk) {
        return currentHistory
    }

    val totalCh = s.chapters.size.coerceAtLeast(1)
    val chFrac = if (ch.blocks.isNotEmpty()) curBlk.toFloat() / ch.blocks.size.toFloat() else 0f
    val overallPct = ((currentChapterIndex + chFrac) / totalCh.toFloat()).coerceIn(0f, 1f)
    val totalWords = bookIndex?.totalWords ?: max(1, ch.wordCount * totalCh)
    val totalPages = max(1, (totalWords / 250.0).roundToInt())
    val currentPage = (totalPages * overallPct).roundToInt().coerceIn(1, totalPages)

    val rawSnippet = ch.blocks.drop(curBlk).firstNotNullOfOrNull { b ->
        when (b) {
            is EpubBlock.Paragraph -> b.text.takeIf { it.isNotBlank() }
            is EpubBlock.Heading -> b.text.takeIf { it.isNotBlank() }
            is EpubBlock.StyledBox -> b.lines.firstOrNull()?.text?.takeIf { it.isNotBlank() }
            else -> null
        }
    }?.replace(Regex("\\s+"), " ")?.trim()?.take(90) ?: ch.title

    val entry = ReaderPositionJumpPoint(
        timestampMs = System.currentTimeMillis(),
        chapterIndex = currentChapterIndex,
        blockIndex = curBlk,
        scrollOffsetPx = curOff,
        pageRatioLabel = "$currentPage/$totalPages",
        snippet = rawSnippet
    )
    return (listOf(entry) + currentHistory.filterNot {
        it.chapterIndex == entry.chapterIndex && it.blockIndex == entry.blockIndex
    }).take(10)
}

internal fun ReaderBookmarkEntity.matchesNativePosition(
    currentChapterIndex: Int,
    activeBlockIndex: Int,
    scrollOffsetPx: Int
): Boolean {
    if (chapterIndex != currentChapterIndex) return false
    if (blockIndex != activeBlockIndex) return false
    return abs(this.scrollOffsetPx - scrollOffsetPx) <= 80
}

internal fun toggleNativeBookmarkAtCurrentPosition(
    context: Context,
    scope: CoroutineScope,
    repository: MediaRepository,
    epubUri: String,
    mediaId: Long,
    currentChapter: ParsedChapterContent?,
    currentChapterIndex: Int,
    listState: LazyListState,
    overallProgressFraction: Float,
    bookmarks: List<ReaderBookmarkEntity>,
    continuousLeadingOffset: Int = 0
) {
    val ch = currentChapter ?: return
    val curBlockIdx = (listState.firstVisibleItemIndex - continuousLeadingOffset).coerceIn(0, (ch.blocks.size - 1).coerceAtLeast(0))
    val curOffset = listState.firstVisibleItemScrollOffset
    val matching = bookmarks.filter {
        it.matchesNativePosition(
            currentChapterIndex = currentChapterIndex,
            activeBlockIndex = curBlockIdx,
            scrollOffsetPx = curOffset
        )
    }
    scope.launch {
        if (matching.isNotEmpty()) {
            matching.forEach { repository.deleteReaderBookmarkById(it.id) }
            Toast.makeText(context, "Bookmark removed", Toast.LENGTH_SHORT).show()
        } else {
            val snippetText = buildString {
                for (offset in 0..2) {
                    val b = ch.blocks.getOrNull(curBlockIdx + offset) ?: break
                    val txt = when (b) {
                        is EpubBlock.Paragraph -> b.text.trim()
                        is EpubBlock.Heading -> b.text.trim()
                        else -> ""
                    }
                    if (txt.isBlank()) continue
                    if (isNotEmpty()) append('\n')
                    append(txt)
                    if (length >= 260) break
                }
            }.take(280)
            repository.insertReaderBookmark(
                ReaderBookmarkEntity(
                    epubUri = epubUri,
                    mediaId = mediaId.takeIf { it > 0L },
                    chapterIndex = currentChapterIndex,
                    blockIndex = curBlockIdx,
                    scrollOffsetPx = curOffset,
                    progressPercent = overallProgressFraction,
                    chapterTitle = ch.title,
                    snippet = snippetText
                )
            )
            Toast.makeText(context, "Bookmarked", Toast.LENGTH_SHORT).show()
        }
    }
}

/**
 * Pure JVM-safe anchor lookup mirroring TOC anchor parity: exact -> percent-decoded -> lowercase ->
 * case-insensitive match. Returns null when the fragment does not exist in [anchorToBlockIndex].
 */
internal fun resolveAnchorBlockIndex(
    anchorToBlockIndex: Map<String, Int>,
    rawAnchor: String
): Int? {
    if (rawAnchor.isBlank() || anchorToBlockIndex.isEmpty()) return null
    anchorToBlockIndex[rawAnchor]?.let { return it }
    val decoded = com.omnitrack.app.data.reader.EpubHrefResolver.decodePercentPath(rawAnchor)
    anchorToBlockIndex[decoded]?.let { return it }
    val lowerRaw = rawAnchor.lowercase(Locale.ROOT)
    anchorToBlockIndex[lowerRaw]?.let { return it }
    val lowerDecoded = decoded.lowercase(Locale.ROOT)
    anchorToBlockIndex[lowerDecoded]?.let { return it }
    return anchorToBlockIndex.entries.firstOrNull { (k, _) ->
        k.equals(rawAnchor, ignoreCase = true) || k.equals(decoded, ignoreCase = true)
    }?.value
}

internal fun handleNativeLinkClick(
    context: Context,
    scope: CoroutineScope,
    session: EpubBookSession?,
    currentChapterIndex: Int,
    rawHref: String,
    label: String,
    anchorOffset: Offset,
    onRecordHistory: () -> Unit,
    onNavigateToChapter: (Int, Int) -> Unit,
    onShowFootnotePopup: (FootnotePopupState) -> Unit
) {
    val s = session ?: return
    scope.launch {
        when (val target = s.resolveHrefToTarget(currentChapterIndex, rawHref)) {
            is EpubLinkTarget.Footnote -> {
                AppLogger.d(
                    "ReaderLink",
                    "Link '$rawHref' from ch=$currentChapterIndex -> footnote id='${target.id}' targetCh=${target.targetChapterIndex} anchor='${target.targetAnchorId}'"
                )
                onShowFootnotePopup(
                    FootnotePopupState(
                        label = label.ifBlank { target.id },
                        bodyText = target.text,
                        anchorOffset = anchorOffset,
                        targetChapterIndex = target.targetChapterIndex,
                        targetAnchorId = target.targetAnchorId
                    )
                )
            }
            is EpubLinkTarget.InternalChapter -> {
                val destCh = withContext(Dispatchers.IO) { s.loadChapter(target.chapterIndex) }
                val rawAnchor = target.anchorId
                val destBlock = if (rawAnchor != null) {
                    val found = resolveAnchorBlockIndex(destCh.anchorToBlockIndex, rawAnchor)
                    if (found == null) {
                        AppLogger.d(
                            "ReaderLink",
                            "Link '$rawHref' from ch=$currentChapterIndex -> unresolved anchor='$rawAnchor' in ch=${target.chapterIndex} (staying put)"
                        )
                        return@launch
                    }
                    found
                } else {
                    0
                }
                AppLogger.d(
                    "ReaderLink",
                    "Link '$rawHref' from ch=$currentChapterIndex -> ch=${target.chapterIndex} blk=$destBlock anchor='$rawAnchor'"
                )
                onRecordHistory()
                onNavigateToChapter(target.chapterIndex, destBlock)
            }
            is EpubLinkTarget.ExternalUrl -> {
                AppLogger.d("ReaderLink", "Link '$rawHref' from ch=$currentChapterIndex -> external url='${target.url}'")
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.url)))
                }
            }
            null -> {
                AppLogger.d("ReaderLink", "Link '$rawHref' from ch=$currentChapterIndex -> unresolved target (staying put)")
            }
        }
    }
}

/**
 * Returns a negative LazyListState scroll offset that places a jumped-to paragraph/highlight
 * comfortably near the vertical center (~36% down from top), keeping it completely clear of
 * both top status/camera chrome and the bottom Jump Navigator bar / footer / audiobook dock.
 */
internal fun centeredScrollOffsetForList(listState: LazyListState): Int {
    val viewportH = listState.layoutInfo.viewportSize.height
    return if (viewportH > 0) -(viewportH * 0.36f).toInt() else 0
}

internal fun performNativeAnnotationJumpAndRepair(
    scope: CoroutineScope,
    session: EpubBookSession,
    currentChapter: ParsedChapterContent?,
    currentChapterIndex: Int,
    bookIndex: EpubBookIndex?,
    listState: LazyListState,
    chapterIdx: Int,
    blockIdx: Int,
    matchText: String,
    scrollOffsetPx: Int,
    continuousLeadingOffset: Int = 0,
    locatorJson: String? = null,
    compiledReplaceRules: List<CompiledReplaceRule> = emptyList(),
    isBookmarkJump: Boolean = false,
    onFlashJumpBlock: (Pair<Int, Int>) -> Unit,
    onApplyLoadedChapter: (chIdx: Int, loaded: ParsedChapterContent, destBlk: Int, destOffsetPx: Int) -> Unit,
    onFallbackNavigate: (base: Int, blockIdx: Int, scrollOffsetPx: Int) -> Unit,
    onRepair: suspend (resolvedCh: Int, resolvedBlk: Int, startOff: Int, endOff: Int, title: String) -> Unit
): Job {
    val base = chapterIdx.coerceIn(0, session.chapters.lastIndex)
    val probe = matchText.trim()
    val moonPosHint = ReaderAnnotationLocator.extractMoonPosHint(locatorJson)
        ?: scrollOffsetPx.takeIf { blockIdx == 0 && it > 120 && locatorJson.isNullOrBlank() }
    val activeCh = currentChapter
    val lead = continuousLeadingOffset.coerceAtLeast(0)
    if (base == currentChapterIndex && activeCh != null && activeCh.blocks.isNotEmpty()) {
        val safeHint = blockIdx.coerceIn(0, activeCh.blocks.lastIndex)
        val hintText = ReaderAnnotationLocator.blockPlainText(activeCh.blocks[safeHint], compiledReplaceRules).orEmpty()
        val normHint = ReaderAnnotationLocator.normalizeForProbeMatch(hintText)
        val normProbeHead = ReaderAnnotationLocator.normalizeForProbeMatch(probe).take(16)
        val needsUnanchoredLocate = blockIdx == 0 && (moonPosHint != null || scrollOffsetPx > 120) && probe.length >= 3
        val exactNativeBookmark = isBookmarkJump && !needsUnanchoredLocate && (
            probe.length < 3 ||
                normProbeHead.isEmpty() ||
                normHint.contains(normProbeHead, ignoreCase = true) ||
                blockIdx > 0
            )
        if (exactNativeBookmark || (!needsUnanchoredLocate && (probe.length < 3 || (normProbeHead.isNotEmpty() && normHint.contains(normProbeHead, ignoreCase = true))))) {
            if (!isBookmarkJump) {
                onFlashJumpBlock(base to safeHint)
            }
            val targetOffset = if (isBookmarkJump) scrollOffsetPx.coerceAtLeast(0) else centeredScrollOffsetForList(listState)
            return scope.launch { listState.scrollToItem(lead + safeHint, targetOffset) }
        }
        val directLoc = ReaderAnnotationLocator.locateInBlocks(
            blocks = activeCh.blocks,
            targetText = probe,
            moonPosHint = moonPosHint,
            compiledReplaceRules = compiledReplaceRules
        )
        if (directLoc != null) {
            val safeBlk = directLoc.blockIndex.coerceIn(0, activeCh.blocks.lastIndex)
            if (!isBookmarkJump) {
                onFlashJumpBlock(base to safeBlk)
            }
            val targetOffset = if (isBookmarkJump) {
                if (safeBlk == blockIdx) scrollOffsetPx.coerceAtLeast(0) else 0
            } else {
                centeredScrollOffsetForList(listState)
            }
            return scope.launch {
                listState.scrollToItem(lead + safeBlk, targetOffset)
                launch(Dispatchers.IO) {
                    runCatching { onRepair(base, safeBlk, directLoc.startOffset, directLoc.endOffset, activeCh.title) }
                }
            }
        }
    }
    return scope.launch {
        if (isBookmarkJump && blockIdx > 0 && moonPosHint == null) {
            val loaded = withContext(Dispatchers.Default) { session.loadChapter(base) }
            val safeDest = blockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            val hintText = ReaderAnnotationLocator.blockPlainText(loaded.blocks[safeDest], compiledReplaceRules).orEmpty()
            val normHint = ReaderAnnotationLocator.normalizeForProbeMatch(hintText)
            val normProbeHead = ReaderAnnotationLocator.normalizeForProbeMatch(probe).take(16)
            if (probe.length < 3 || normProbeHead.isEmpty() || normHint.contains(normProbeHead, ignoreCase = true)) {
                onApplyLoadedChapter(base, loaded, safeDest, scrollOffsetPx.coerceAtLeast(0))
                launch(Dispatchers.IO) { session.prefetchAdjacent(base) }
                return@launch
            }
        }
        if (probe.length >= 3) {
            val resolved = withContext(Dispatchers.Default) {
                val baseLoaded = session.loadChapter(base)
                val baseLoc = ReaderAnnotationLocator.locateInBlocks(
                    blocks = baseLoaded.blocks,
                    targetText = probe,
                    moonPosHint = moonPosHint,
                    compiledReplaceRules = compiledReplaceRules
                )
                if (baseLoc != null) return@withContext Triple(base, baseLoaded, baseLoc)

                val cleanedProbes = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(probe)
                    .map { ReaderAnnotationLocator.normalizeForProbeMatch(it).lowercase(Locale.ROOT).take(36) }
                    .filter { it.length >= 4 }
                    .distinct()
                    .take(4)
                val ftsCandidates = if (cleanedProbes.isNotEmpty()) {
                    session.queryFtsCandidateChapters(cleanedProbes.first())
                } else null
                val candidateChapters = buildList {
                    val mmap = session.getTextMmapStore()
                    val totalCh = mmap?.chapterCount ?: bookIndex?.searchChapters?.size ?: 0
                    if (!ftsCandidates.isNullOrEmpty()) {
                        val orderedFts = ftsCandidates.filter { it != base }.sortedBy { abs(it - base) }
                        if (cleanedProbes.isNotEmpty() && (mmap != null || bookIndex != null)) {
                            orderedFts.forEach { candCh ->
                                val normText = if (mmap != null) {
                                    ReaderAnnotationLocator.normalizeForProbeMatch(
                                        mmap.readChapterText(candCh)
                                    ).lowercase(Locale.ROOT)
                                } else {
                                    bookIndex?.searchChapters?.getOrNull(candCh)?.blocks?.firstOrNull()
                                        ?.probeNormalizedLower().orEmpty()
                                }
                                val hit = normText.isNotEmpty() && cleanedProbes.any { p -> normText.contains(p) }
                                if (hit && candCh !in this) add(candCh)
                            }
                        } else {
                            orderedFts.take(8).forEach { if (it !in this) add(it) }
                        }
                    }
                    if (cleanedProbes.isNotEmpty() && isEmpty() && totalCh > 0) {
                        for (candCh in 0 until totalCh) {
                            if (candCh == base) continue
                            val normText = if (mmap != null) {
                                ReaderAnnotationLocator.normalizeForProbeMatch(
                                    mmap.readChapterText(candCh)
                                ).lowercase(Locale.ROOT)
                            } else {
                                bookIndex?.searchChapters?.getOrNull(candCh)?.blocks?.firstOrNull()
                                    ?.probeNormalizedLower().orEmpty()
                            }
                            if (normText.isNotEmpty() && cleanedProbes.any { p -> normText.contains(p) } && candCh !in this) {
                                add(candCh)
                            }
                        }
                    }
                    for (delta in 1..4) {
                        val prev = base - delta
                        val next = base + delta
                        if (prev >= 0 && prev !in this) add(prev)
                        if (next <= session.chapters.lastIndex && next !in this) add(next)
                    }
                }
                for (candCh in candidateChapters) {
                    val loaded = session.loadChapter(candCh)
                    val loc = ReaderAnnotationLocator.locateInBlocks(
                        blocks = loaded.blocks,
                        targetText = probe,
                        moonPosHint = moonPosHint,
                        compiledReplaceRules = compiledReplaceRules
                    )
                    if (loc != null) return@withContext Triple(candCh, loaded, loc)
                }
                null
            }
            if (resolved != null) {
                val (candCh, loaded, loc) = resolved
                AppLogger.d("ReaderJump", "Jump ch=$chapterIdx blk=$blockIdx probe='${probe.take(28)}' -> resolvedCh=$candCh blk=${loc.blockIndex}")
                val safeDest = loc.blockIndex.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
                val destOffsetPx = if (isBookmarkJump) {
                    if (candCh == base && safeDest == blockIdx) scrollOffsetPx.coerceAtLeast(0) else 0
                } else {
                    centeredScrollOffsetForList(listState)
                }
                onApplyLoadedChapter(candCh, loaded, safeDest, destOffsetPx)
                if (!isBookmarkJump) {
                    onFlashJumpBlock(candCh to safeDest)
                }
                launch(Dispatchers.IO) {
                    runCatching { onRepair(candCh, safeDest, loc.startOffset, loc.endOffset, loaded.title) }
                    session.prefetchAdjacent(candCh)
                }
                return@launch
            }
        }
        AppLogger.d("ReaderJump", "Jump fallback ch=$base blk=$blockIdx probe='${probe.take(28)}'")
        if (!isBookmarkJump) {
            onFlashJumpBlock(base to blockIdx)
        }
        onFallbackNavigate(base, blockIdx, if (blockIdx == 0 && scrollOffsetPx > 120) 0 else scrollOffsetPx)
    }
}
