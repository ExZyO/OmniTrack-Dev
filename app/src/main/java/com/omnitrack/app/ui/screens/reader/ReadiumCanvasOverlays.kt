package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.data.reader.ReaderProgressCalculator
import com.omnitrack.app.data.reader.ReaderTypographyPolicy
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
internal fun ReadiumErrorCard(
    errorMessage: String,
    onFallbackToNative: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .padding(24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.82f))
            .padding(20.dp)
    ) {
        Text(
            text = "Readium (Beta) couldn't open this book",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.padding(top = 8.dp))
        Text(
            text = errorMessage,
            color = Color(0xFFB8BCC6),
            fontSize = 14.sp
        )
        Spacer(Modifier.padding(top = 16.dp))
        TextButton(onClick = onFallbackToNative) {
            Text("Open in Native Reader")
        }
    }
}

@Composable
internal fun ReadiumSlowLoadingOverlay(
    epubUri: String,
    loading: Boolean,
    hasFirstLocator: Boolean,
    onFallbackToNative: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showSpinner by remember(epubUri) { mutableStateOf(false) }
    var showSlowFallback by remember(epubUri) { mutableStateOf(false) }
    LaunchedEffect(epubUri, loading, hasFirstLocator) {
        showSpinner = false
        showSlowFallback = false
        delay(450L)
        showSpinner = true
        delay(5000L)
        if (loading || !hasFirstLocator) {
            showSlowFallback = true
        }
    }
    if (showSlowFallback) {
        Column(
            modifier = modifier
                .padding(24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.86f))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Readium is taking too long on this book",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.padding(top = 6.dp))
            Text(
                text = "Large or complex EPUBs can stall Readium. You can switch to the Native reader or go back.",
                color = Color(0xFFB8BCC6),
                fontSize = 13.sp
            )
            Spacer(Modifier.padding(top = 12.dp))
            TextButton(onClick = onFallbackToNative) {
                Text("Open in Native Reader", color = Color(0xFFFACC15))
            }
            TextButton(onClick = onBack) {
                Text("Go Back", color = Color.White)
            }
        }
    } else if (showSpinner) {
        CircularProgressIndicator(
            modifier = modifier,
            color = Color.White
        )
    }
}

@Composable
internal fun ReadiumHighlightHandlesOverlay(
    startTip: Offset,
    endTip: Offset
) {
    val halfW = with(LocalDensity.current) { 12.dp.toPx() }
    val handleColor = Color(0xFF2196F3)
    listOf(startTip, endTip).forEach { tip ->
        Canvas(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (tip.x - halfW).roundToInt(),
                        (tip.y - 2f).roundToInt()
                    )
                }
                .size(width = 24.dp, height = 28.dp)
        ) {
            val w = size.width
            val h = size.height
            val p = Path().apply {
                moveTo(w / 2f, 0f)
                lineTo(w, h * 0.38f)
                lineTo(w, h)
                lineTo(0f, h)
                lineTo(0f, h * 0.38f)
                close()
            }
            drawPath(p, color = handleColor)
        }
    }
}

@Composable
internal fun ReadiumBookmarkCorner(
    isCurrentPositionBookmarked: Boolean,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(56.dp)
            .clickable(onClick = onToggleBookmark),
        contentAlignment = Alignment.TopEnd
    ) {
        if (isCurrentPositionBookmarked) {
            Icon(
                imageVector = Icons.Filled.Bookmark,
                contentDescription = "Bookmarked",
                tint = Color.White,
                modifier = Modifier
                    .padding(top = 6.dp, end = 10.dp)
                    .size(22.dp)
            )
        }
    }
}

@Composable
internal fun ReadiumCanvasFooter(
    chapterTitles: List<String>,
    chapterWordCounts: List<Int>,
    chapterIndexState: Int,
    chapterProgression: Float,
    progression: Float,
    totalWords: Int,
    settings: ReaderThemeSettings,
    gestureFrameRef: ReadiumGestureFrameLayout?,
    liveScrollHeightPx: Double,
    liveViewportHeightPx: Double,
    liveScrollTopPx: Double,
    calibratedWordsPerScreen: Double,
    onCalibratedWordsPerScreenChange: (Double) -> Unit,
    backgroundColor: Color,
    onFooterHeightChanged: (Dp) -> Unit
) {
    val chapterCount = chapterTitles.size.coerceAtLeast(1)
    val chapterWordCountsArray = remember(chapterWordCounts) {
        if (chapterWordCounts.isEmpty()) null else chapterWordCounts.toIntArray()
    }
    val fallbackChWords = chapterWordCounts
        .getOrNull(chapterIndexState)?.takeIf { it > 0 }
        ?: (if (totalWords > 0) totalWords / chapterCount else 250).coerceAtLeast(1)
    val footerDensity = LocalDensity.current
    val hostWdp = gestureFrameRef?.width?.takeIf { it > 0 }?.let { with(footerDensity) { it.toDp().value } } ?: 360f
    val hostHdp = gestureFrameRef?.height?.takeIf { it > 0 }?.let { with(footerDensity) { it.toDp().value } } ?: 700f
    val effectiveReadiumLineMul = ReaderTypographyPolicy.effectiveLineHeightForMetrics(settings)
    val fallbackWordsPerScreen = ReaderProgressCalculator.estimateWordsPerScreen(
        viewportWidthDp = hostWdp,
        viewportHeightDp = hostHdp,
        fontSizeSp = settings.fontSizeSp,
        lineHeightMultiplier = effectiveReadiumLineMul,
        horizontalMarginDp = settings.horizontalMarginDp.toFloat()
    )
    val readiumVertPadCssPx = 48.0
    val readiumLineHeightCssPx = (settings.fontSizeSp * effectiveReadiumLineMul).toDouble()
    val progressStats = ReaderProgressCalculator.computeFooterStats(
        chapterIndex = chapterIndexState,
        chapterFraction = chapterProgression,
        chapterWordCount = fallbackChWords,
        chapterWordCounts = chapterWordCountsArray,
        totalWordsOverride = totalWords,
        totalChapters = chapterCount,
        fallbackBookFraction = progression,
        chapterHeightPx = liveScrollHeightPx,
        viewportHeightPx = liveViewportHeightPx,
        scrollTopPx = liveScrollTopPx,
        verticalPaddingPx = readiumVertPadCssPx,
        lineHeightPx = readiumLineHeightCssPx,
        calibratedWordsPerScreen = calibratedWordsPerScreen,
        fallbackWordsPerScreen = fallbackWordsPerScreen
    )
    LaunchedEffect(progressStats.measuredWordsPerScreen) {
        if (progressStats.measuredWordsPerScreen > 0.0 &&
            abs(progressStats.measuredWordsPerScreen - calibratedWordsPerScreen) > 0.5
        ) {
            onCalibratedWordsPerScreenChange(progressStats.measuredWordsPerScreen)
        }
    }
    ReaderBottomStatusFooter(
        chapterTitle = chapterTitles.getOrNull(chapterIndexState) ?: "Chapter ${chapterIndexState + 1}",
        chMinsLeft = progressStats.chMinsLeft,
        bookMinsLeft = progressStats.bookMinsLeft,
        curChPage = progressStats.curChPage,
        chPages = progressStats.chPages,
        currentPage = progressStats.currentPage,
        totalPages = progressStats.totalPages,
        backgroundColor = backgroundColor,
        modifier = Modifier.onGloballyPositioned { coords ->
            val hDp = with(footerDensity) { coords.size.height.toDp() }
            if (hDp > 0.dp) onFooterHeightChanged(hDp)
        }
    )
}
