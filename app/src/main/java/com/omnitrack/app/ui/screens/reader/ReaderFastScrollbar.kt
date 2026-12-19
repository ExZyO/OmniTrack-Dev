package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Lightweight, zero-lag draggable fast scrollbar for LazyColumn lists (TOC, Bookmarks, Highlights, Notes).
 */
@Composable
fun ReaderListFastScrollbar(
    listState: LazyListState,
    totalItems: Int,
    modifier: Modifier = Modifier
) {
    if (totalItems <= 8) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val scrollFraction by remember(listState, totalItems) {
        derivedStateOf {
            val visibleCount = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
            val maxFirst = (totalItems - visibleCount).coerceAtLeast(1)
            (listState.firstVisibleItemIndex.toFloat() / maxFirst.toFloat()).coerceIn(0f, 1f)
        }
    }
    val activeFraction = if (isDragging) dragFraction else scrollFraction

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(24.dp)
            .padding(vertical = 8.dp)
    ) {
        val trackHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val thumbHeightDp = 46.dp
        val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
        val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)

        fun scrollToFraction(frac: Float) {
            val clamped = frac.coerceIn(0f, 1f)
            dragFraction = clamped
            if (clamped >= 0.99f) {
                scope.launch { listState.scrollToItem((totalItems - 1).coerceAtLeast(0), 10_000) }
            } else {
                val targetIdx = (clamped * (totalItems - 1)).roundToInt().coerceIn(0, (totalItems - 1).coerceAtLeast(0))
                scope.launch { listState.scrollToItem(targetIdx, 0) }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(24.dp)
                .pointerInput(totalItems, usableTrackPx) {
                    detectTapGestures { pos ->
                        scrollToFraction((pos.y - thumbHeightPx / 2f) / usableTrackPx)
                    }
                }
                .pointerInput(totalItems, usableTrackPx) {
                    detectVerticalDragGestures(
                        onDragStart = { pos ->
                            isDragging = true
                            scrollToFraction((pos.y - thumbHeightPx / 2f) / usableTrackPx)
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            scrollToFraction((change.position.y - thumbHeightPx / 2f) / usableTrackPx)
                        }
                    )
                },
            contentAlignment = Alignment.TopEnd
        ) {
            Box(
                modifier = Modifier
                    .padding(end = 3.dp)
                    .offset { IntOffset(0, (activeFraction * usableTrackPx).roundToInt()) }
                    .width(if (isDragging) 6.dp else 4.dp)
                    .height(thumbHeightDp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = if (isDragging) 0.92f else 0.45f))
            )
        }
    }
}

/**
 * Lightweight, zero-lag draggable fast scrollbar for LazyVerticalGrid (Art gallery).
 */
@Composable
fun ReaderGridFastScrollbar(
    gridState: LazyGridState,
    totalItems: Int,
    modifier: Modifier = Modifier
) {
    if (totalItems <= 6) return
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val scrollFraction by remember(gridState, totalItems) {
        derivedStateOf {
            val visibleCount = gridState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
            val maxFirst = (totalItems - visibleCount).coerceAtLeast(1)
            (gridState.firstVisibleItemIndex.toFloat() / maxFirst.toFloat()).coerceIn(0f, 1f)
        }
    }
    val activeFraction = if (isDragging) dragFraction else scrollFraction

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .width(24.dp)
            .padding(vertical = 8.dp)
    ) {
        val trackHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val thumbHeightDp = 46.dp
        val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
        val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)

        fun scrollToFraction(frac: Float) {
            val clamped = frac.coerceIn(0f, 1f)
            dragFraction = clamped
            if (clamped >= 0.99f) {
                scope.launch { gridState.scrollToItem((totalItems - 1).coerceAtLeast(0), 10_000) }
            } else {
                val targetIdx = (clamped * (totalItems - 1)).roundToInt().coerceIn(0, (totalItems - 1).coerceAtLeast(0))
                scope.launch { gridState.scrollToItem(targetIdx, 0) }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(24.dp)
                .pointerInput(totalItems, usableTrackPx) {
                    detectTapGestures { pos ->
                        scrollToFraction((pos.y - thumbHeightPx / 2f) / usableTrackPx)
                    }
                }
                .pointerInput(totalItems, usableTrackPx) {
                    detectVerticalDragGestures(
                        onDragStart = { pos ->
                            isDragging = true
                            scrollToFraction((pos.y - thumbHeightPx / 2f) / usableTrackPx)
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            scrollToFraction((change.position.y - thumbHeightPx / 2f) / usableTrackPx)
                        }
                    )
                },
            contentAlignment = Alignment.TopEnd
        ) {
            Box(
                modifier = Modifier
                    .padding(end = 3.dp)
                    .offset { IntOffset(0, (activeFraction * usableTrackPx).roundToInt()) }
                    .width(if (isDragging) 6.dp else 4.dp)
                    .height(thumbHeightDp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = if (isDragging) 0.92f else 0.45f))
            )
        }
    }
}
