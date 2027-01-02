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
