package com.omnitrack.app.ui.screens.reader

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.EpubBookSession
import com.omnitrack.app.data.reader.EpubTocNode
import com.omnitrack.app.data.reader.ParsedChapterContent
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun performLoadNativeChapterAt(
    scope: CoroutineScope,
    session: EpubBookSession?,
    listState: LazyListState,
    targetIdx: Int,
    targetBlockIdx: Int = 0,
    onClearSelection: () -> Unit,
    onApplyLoaded: (safeIdx: Int, loaded: ParsedChapterContent, safeBlk: Int) -> Unit
) {
    val s = session ?: return
    if (s.chapters.isEmpty()) return
    val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
    onClearSelection()
    scope.launch {
        val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
        val safeBlk = targetBlockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
        listState.requestScrollToItem(safeBlk, 0)
        onApplyLoaded(safeIdx, loaded, safeBlk)
        launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
    }
}

internal fun performNavigateToChapter(
    scope: CoroutineScope,
    session: EpubBookSession?,
    readiumEnabled: Boolean,
    readiumState: OmniReaderReadiumState,
    listState: LazyListState,
    targetIdx: Int,
    blockIdx: Int = 0,
    scrollOffsetPx: Int = 0,
    scrollToBottom: Boolean = false,
    currentChapterIndexProvider: () -> Int,
    onClearSelection: () -> Unit,
    onSetChapterIndex: (Int) -> Unit,
    onSetChapter: (ParsedChapterContent) -> Unit,
    onApplyNativeLoaded: (safeIdx: Int, loaded: ParsedChapterContent, destBlk: Int, scrollToBottom: Boolean) -> Unit
) {
    val s = session ?: return
    if (s.chapters.isEmpty()) return
    val safeIdx = targetIdx.coerceIn(0, s.chapters.lastIndex)
    onClearSelection()
    if (readiumEnabled) {
        readiumState.navigateToChapter(
            scope, s, safeIdx, blockIdx, scrollToBottom,
            currentChapterIndexProvider,
            onSetChapterIndex,
            onSetChapter
        )
        return
    }
    scope.launch {
        val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
        val destBlk = if (scrollToBottom) {
            (loaded.blocks.size - 1).coerceAtLeast(0)
        } else {
            blockIdx.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
        }
        val destOff = if (scrollToBottom) 100_000 else scrollOffsetPx.coerceAtLeast(0)
        listState.requestScrollToItem(destBlk, destOff)
        onApplyNativeLoaded(safeIdx, loaded, destBlk, scrollToBottom)
        launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
    }
}

internal fun performNavigateToTocNode(
    scope: CoroutineScope,
    session: EpubBookSession?,
    readiumEnabled: Boolean,
    readiumState: OmniReaderReadiumState,
    listState: LazyListState,
    node: EpubTocNode,
    currentChapterIndexProvider: () -> Int,
    onCancelActiveJump: () -> Unit,
    onSetActiveJumpJob: (Job) -> Unit,
    onClearSelection: () -> Unit,
    onSetChapterIndex: (Int) -> Unit,
    onSetChapter: (ParsedChapterContent) -> Unit,
    onApplyNativeTocLoaded: (safeIdx: Int, loaded: ParsedChapterContent) -> Unit
) {
    val s = session ?: return
    if (s.chapters.isEmpty()) return
    val resolvedFromHref = if (node.chapterIndex == 0 && node.href.isNotBlank()) {
        s.resolveChapterIndexByHref(node.href)
    } else null
    val safeIdx = (resolvedFromHref ?: node.chapterIndex).coerceIn(0, s.chapters.lastIndex)
    onClearSelection()
    if (readiumEnabled) {
        onCancelActiveJump()
        readiumState.navigateToTocNode(
            scope, s, node, safeIdx,
            currentChapterIndexProvider,
            onSetChapterIndex,
            onSetChapter
        )
        return
    }
    onCancelActiveJump()
    onSetActiveJumpJob(
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { s.loadChapter(safeIdx) }
            val destBlock = node.anchorId?.let { rawAnchor ->
                loaded.anchorToBlockIndex[rawAnchor]
                    ?: loaded.anchorToBlockIndex[Uri.decode(rawAnchor)]
                    ?: loaded.anchorToBlockIndex[rawAnchor.lowercase()]
            } ?: 0
            AppLogger.d("ReaderTOC", "TOC jump '${node.title}' href='${node.href}' anchor='${node.anchorId}' -> ch=$safeIdx blk=$destBlock")
            val safeDest = destBlock.coerceIn(0, (loaded.blocks.size - 1).coerceAtLeast(0))
            listState.requestScrollToItem(safeDest, 0)
            onApplyNativeTocLoaded(safeIdx, loaded)
            launch(Dispatchers.IO) { s.prefetchAdjacent(safeIdx) }
        }
    )
}

@Composable
internal fun BoxScope.OmniReaderLoadingState() {
    Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp)
        Spacer(Modifier.height(14.dp))
        Text("Opening book…", color = Color.White, fontSize = 14.sp)
    }
}

@Composable
internal fun BoxScope.OmniReaderLoadErrorState(
    loadError: String,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier.align(Alignment.Center).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Could not open EPUB", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(loadError, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White)
                .clickable { onBack() }
                .padding(horizontal = 22.dp, vertical = 10.dp)
        ) {
            Text("Go Back", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}
