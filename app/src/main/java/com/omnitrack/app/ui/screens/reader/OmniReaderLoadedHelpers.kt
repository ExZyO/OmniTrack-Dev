package com.omnitrack.app.ui.screens.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.CompiledReplaceRule
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.data.reader.ReaderAnnotationLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun performReadiumTextJump(
    scope: CoroutineScope,
    controller: ReadiumReaderController?,
    activeSession: EpubBookSession,
    compiledReplaceRules: List<CompiledReplaceRule>,
    chIdx: Int,
    matchText: String,
    recordHistory: Boolean = true,
    occurrenceInChapter: Int = -1,
    caseSensitive: Boolean = false,
    wholeWord: Boolean = false,
    expectedChapterTitle: String = "",
    moonPosHint: Int? = null,
    isBookmarkJump: Boolean = false,
    onRecordCurrentPositionInHistory: () -> Unit,
    onLoadedChapter: (Int, ParsedChapterContent, Int) -> Unit,
    onResolvedChapter: (suspend (resolvedCh: Int, resolvedBlk: Int, title: String) -> Unit)? = null
) {
    if (controller == null) return
    if (recordHistory) onRecordCurrentPositionInHistory()
    scope.launch {
        val maxCh = (activeSession.chapters.size - 1).coerceAtLeast(0)
        var resolvedCh = chIdx.coerceIn(0, maxCh)
        var loaded = withContext(Dispatchers.IO) { activeSession.loadChapter(resolvedCh) }
        val probe = matchText.trim()
        var resolvedBlockIdx = 0
        var resolvedCharIdx = -1

        if (occurrenceInChapter < 0) {
            val (bestCh, bestLoaded, bestLoc) = withContext(Dispatchers.Default) {
                val directLoc = if (probe.length >= 3) {
                    ReaderAnnotationLocator.locateInBlocks(
                        blocks = loaded.blocks,
                        targetText = probe,
                        moonPosHint = moonPosHint,
                        compiledReplaceRules = compiledReplaceRules
                    )
                } else null
                if (directLoc != null) {
                    return@withContext Triple(resolvedCh, loaded, directLoc)
                }
                val cleanTitle = expectedChapterTitle.trim()
                val titleMatchedCh = if (cleanTitle.length >= 3) {
                    activeSession.chapters.indexOfFirst { it.title.trim().equals(cleanTitle, ignoreCase = true) }
                        .takeIf { it >= 0 && it != resolvedCh }
                } else null
                val candidates = buildList {
                    if (titleMatchedCh != null) add(titleMatchedCh)
                    for (delta in 1..4) {
                        val next = resolvedCh + delta
                        val prev = resolvedCh - delta
                        if (next in 0..maxCh && next !in this) add(next)
                        if (prev in 0..maxCh && prev !in this) add(prev)
                    }
                    if (probe.length >= 4) {
                        val cleaned = ReaderAnnotationLocator.cleanBookmarkOrHighlightProbes(probe)
                            .firstOrNull { it.length >= 4 }
                        if (!cleaned.isNullOrBlank()) {
                            val fts = activeSession.queryFtsCandidateChapters(cleaned.take(32))
                            fts?.sortedBy { kotlin.math.abs(it - resolvedCh) }
                                ?.take(8)
                                ?.forEach { if (it in 0..maxCh && it !in this) add(it) }
                        }
                    }
                }
                if (probe.length >= 3) {
                    for (cand in candidates) {
                        val candLoaded = activeSession.loadChapter(cand)
                        val candLoc = ReaderAnnotationLocator.locateInBlocks(
                            blocks = candLoaded.blocks,
                            targetText = probe,
                            moonPosHint = moonPosHint,
                            compiledReplaceRules = compiledReplaceRules
                        )
                        if (candLoc != null) {
                            return@withContext Triple(cand, candLoaded, candLoc)
                        }
                    }
                }
                if (titleMatchedCh != null) {
                    val titleLoaded = activeSession.loadChapter(titleMatchedCh)
                    return@withContext Triple(titleMatchedCh, titleLoaded, null)
                }
                Triple(resolvedCh, loaded, null)
            }
            resolvedCh = bestCh
            loaded = bestLoaded
            if (bestLoc != null) {
                resolvedBlockIdx = bestLoc.blockIndex.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
                val blockTexts = loaded.blocks.map { b ->
                    ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
                }
                resolvedCharIdx = blockTexts.take(resolvedBlockIdx).sumOf { it.length + 1 } +
                    bestLoc.startOffset.coerceAtLeast(0)
            }
            if (onResolvedChapter != null && (resolvedCh != chIdx || resolvedBlockIdx > 0)) {
                launch(Dispatchers.IO) {
                    runCatching { onResolvedChapter(resolvedCh, resolvedBlockIdx, loaded.title) }
                }
            }
        }

        onLoadedChapter(resolvedCh, loaded, resolvedBlockIdx)
        val chapterText = loaded.blocks.joinToString("\n") { b ->
            ReaderAnnotationLocator.blockPlainText(b, compiledReplaceRules).orEmpty()
        }
        val logic = com.omnitrack.app.data.reader.ReadiumParityLogic
        if (occurrenceInChapter >= 0) {
            val occIdx = logic.occurrenceIndex(
                chapterText = chapterText,
                query = matchText,
                occurrence = occurrenceInChapter,
                caseSensitive = caseSensitive,
                wholeWord = wholeWord
            )
            val ctx = logic.textContext(chapterText, matchText, startIndex = occIdx)
            val prog = if (chapterText.isEmpty()) 0.0 else
                (if (occIdx >= 0) occIdx
                else chapterText.indexOf(ctx.highlight).coerceAtLeast(0))
                    .toDouble() / chapterText.length
            controller.goTextContext(resolvedCh, prog, ctx.before, ctx.highlight, ctx.after, isBookmarkJump = isBookmarkJump)
        } else if (resolvedBlockIdx == 0 && resolvedCharIdx <= 0) {
            controller.goChapter(resolvedCh)
        } else if (resolvedCharIdx >= 0 && chapterText.isNotEmpty()) {
            val safeStart = resolvedCharIdx.coerceIn(0, chapterText.lastIndex)
            val sliceLen = probe.length.coerceIn(4, 140).coerceAtMost(chapterText.length - safeStart)
            val snippetAtSpot = chapterText.substring(safeStart, (safeStart + sliceLen).coerceAtMost(chapterText.length))
                .substringBefore('\n').trim().ifBlank { probe.take(100) }
            val ctx = logic.textContext(chapterText, snippetAtSpot, startIndex = safeStart)
            val prog = safeStart.toDouble() / chapterText.length.coerceAtLeast(1)
            controller.goTextContext(resolvedCh, prog, ctx.before, ctx.highlight, ctx.after, isBookmarkJump = isBookmarkJump)
        } else if (probe.length >= 3) {
            val ctx = logic.textContext(chapterText, probe)
            val prog = if (chapterText.isEmpty()) 0.0 else
                chapterText.indexOf(ctx.highlight).coerceAtLeast(0).toDouble() / chapterText.length
            controller.goTextContext(resolvedCh, prog, ctx.before, ctx.highlight, ctx.after, isBookmarkJump = isBookmarkJump)
        } else {
            controller.goChapter(resolvedCh)
        }
    }
}

internal fun computeJumpBarBottomPaddingDp(
    footerHeightDp: Dp,
    audiobookDockedHeightDp: Dp,
    defaultUndockedDp: Dp
): Dp = if (audiobookDockedHeightDp > 0.dp) {
    footerHeightDp.coerceAtLeast(46.dp) + audiobookDockedHeightDp + 10.dp
} else {
    footerHeightDp.coerceAtLeast(defaultUndockedDp) + 6.dp
}

internal fun computePinchHudBottomPaddingDp(
    footerHeightDp: Dp,
    audiobookDockedHeightDp: Dp,
    hasActiveJumpBar: Boolean
): Dp {
    if (audiobookDockedHeightDp > 0.dp) {
        val base = footerHeightDp.coerceAtLeast(46.dp) + audiobookDockedHeightDp
        return base + if (hasActiveJumpBar) 68.dp else 14.dp
    }
    return if (hasActiveJumpBar) {
        footerHeightDp.coerceAtLeast(46.dp) + 60.dp
    } else {
        54.dp
    }
}

internal fun computeNativeCanvasBottomPaddingDp(
    footerHeightDp: Dp,
    footerVisible: Boolean,
    hasActiveJumpBar: Boolean,
    audiobookDockedHeightDp: Dp,
    ttsControlsVisible: Boolean
): Dp {
    if (ttsControlsVisible) return 216.dp
    val footerReserve = if (footerVisible) footerHeightDp.coerceAtLeast(48.dp) + 12.dp else 0.dp
    val jumpReserve = if (hasActiveJumpBar) 56.dp else 0.dp
    val audioReserve = if (audiobookDockedHeightDp > 0.dp) audiobookDockedHeightDp + 8.dp else 0.dp
    return footerReserve + jumpReserve + audioReserve
}

@Composable
internal fun BoxScope.ReadiumPinchHudAndJumpBar(
    pinchHudFontSize: Int?,
    fallbackFontSizeSp: Int,
    activeJumpSession: ReaderJumpSession?,
    readiumController: ReadiumReaderController,
    onActiveJumpSessionChange: (ReaderJumpSession?) -> Unit,
    onReadiumJumpToTarget: (ReaderJumpTarget, String, Boolean, Boolean) -> Unit,
    onSearchInitialQueryChange: (String) -> Unit,
    onShowSearchChange: (Boolean) -> Unit,
    onNavOverlayInitialTabChange: (Int?) -> Unit,
    onNavigateToChapter: (Int, Int, Int, Boolean) -> Unit,
    audiobookDockedHeightDp: Dp = 0.dp,
    readerFooterHeightDp: Dp = 44.dp
) {
    val pinchBottomDp = computePinchHudBottomPaddingDp(
        footerHeightDp = readerFooterHeightDp,
        audiobookDockedHeightDp = audiobookDockedHeightDp,
        hasActiveJumpBar = activeJumpSession != null
    )
    val jumpBottomDp = computeJumpBarBottomPaddingDp(
        footerHeightDp = readerFooterHeightDp,
        audiobookDockedHeightDp = audiobookDockedHeightDp,
        defaultUndockedDp = 40.dp
    )
    AnimatedVisibility(
        visible = pinchHudFontSize != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = pinchBottomDp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xDD1A1A1A))
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "Font Size ${pinchHudFontSize ?: fallbackFontSizeSp}",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
    activeJumpSession?.let { jumpSes ->
        ReaderJumpNavigatorBar(
            session = jumpSes,
            onPrevious = {
                val total = jumpSes.totalCount
                if (total > 0) {
                    val idx = if (jumpSes.currentIndex > 0) jumpSes.currentIndex - 1 else total - 1
                    onActiveJumpSessionChange(jumpSes.copy(currentIndex = idx))
                    jumpSes.targetAt(idx)?.let { t ->
                        onReadiumJumpToTarget(t, jumpSes.query, jumpSes.caseSensitive, jumpSes.wholeWord)
                    }
                }
            },
            onNext = {
                val total = jumpSes.totalCount
                if (total > 0) {
                    val idx = (jumpSes.currentIndex + 1) % total
                    onActiveJumpSessionChange(jumpSes.copy(currentIndex = idx))
                    jumpSes.targetAt(idx)?.let { t ->
                        onReadiumJumpToTarget(t, jumpSes.query, jumpSes.caseSensitive, jumpSes.wholeWord)
                    }
                }
            },
            onReturnToList = {
                when (jumpSes.mode) {
                    ReaderJumpMode.SEARCH -> {
                        onSearchInitialQueryChange(jumpSes.query)
                        onShowSearchChange(true)
                    }
                    ReaderJumpMode.BOOKMARKS -> onNavOverlayInitialTabChange(1)
                    ReaderJumpMode.HIGHLIGHTS -> onNavOverlayInitialTabChange(2)
                    ReaderJumpMode.NOTES -> onNavOverlayInitialTabChange(3)
                }
            },
            onReturnToOrigin = {
                val restored = jumpSes.originLocatorJson
                    ?.takeIf { it.isNotBlank() }
                    ?.let { readiumController.goLocatorJson(it) } == true
                if (!restored) {
                    onNavigateToChapter(
                        jumpSes.originChapterIndex,
                        jumpSes.originBlockIndex, 0, false
                    )
                }
            },
            onDismiss = { onActiveJumpSessionChange(null) },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(if (audiobookDockedHeightDp > 0.dp) Modifier.navigationBarsPadding() else Modifier)
                .padding(bottom = jumpBottomDp)
        )
    }
}
