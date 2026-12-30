package com.omnitrack.app.ui.screens.reader

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.reader.EpubIllustration
import com.omnitrack.app.data.reader.ReaderImageExporter
import java.io.File
import kotlinx.coroutines.launch

/**
 * Full-screen illustration viewer matching OmniTrack's Home/Details cover viewer feel:
 * silky 1x..5x pinch zoom, double-tap 2.5x zoom, smooth 2D pan without HorizontalPager
 * gesture fights, unobtrusive page counter, zero captions/arrows, and hold-to-save.
 */
@Composable
fun ReaderIllustrationViewer(
    bookTitle: String,
    illustrations: List<EpubIllustration>,
    initialIndex: Int,
    onEnsureIllustrationFile: (suspend (EpubIllustration) -> String?)? = null,
    onDismiss: () -> Unit
) {
    if (illustrations.isEmpty()) return
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val safeInitial = initialIndex.coerceIn(0, illustrations.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { illustrations.size })

    var currentScale by remember { mutableFloatStateOf(1f) }
    var showSaveSheet by remember { mutableStateOf(false) }
    var isSavingAll by remember { mutableStateOf(false) }
    var saveProgressText by remember { mutableStateOf("") }

    // Reset zoom flag whenever page changes
    LaunchedEffect(pagerState.currentPage) {
        currentScale = 1f
    }

    val currentIllus = illustrations[pagerState.currentPage]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentScale <= 1.02f,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val illus = illustrations[page]
            val loadState by produceState<Pair<Boolean, String?>>(
                initialValue = true to null,
                illus.filePath,
                illus.resolvedZipHref
            ) {
                val existingPath = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val f = File(illus.filePath)
                    if (f.exists() && f.length() >= 256L) f.absolutePath else null
                }
                if (existingPath != null) {
                    value = false to existingPath
                } else if (onEnsureIllustrationFile != null) {
                    value = false to onEnsureIllustrationFile(illus)
                } else {
                    value = false to null
                }
            }
            val isLoadingFile = loadState.first
            val resolvedFilePath = loadState.second
            var scale by remember(page) { mutableFloatStateOf(1f) }
            var offset by remember(page) { mutableStateOf(Offset.Zero) }
            var containerSize by remember(page) { mutableStateOf(IntSize.Zero) }

            LaunchedEffect(pagerState.currentPage) {
                if (pagerState.currentPage != page) {
                    scale = 1f
                    offset = Offset.Zero
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSize = it }
                    .pointerInput(page) {
                        detectTapGestures(
                            onTap = {
                                if (showSaveSheet) showSaveSheet = false
                            },
                            onDoubleTap = { tapOffset ->
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                    currentScale = 1f
                                } else {
                                    val targetScale = 2.5f
                                    val maxX = (containerSize.width * (targetScale - 1f)) / 2f
                                    val maxY = (containerSize.height * (targetScale - 1f)) / 2f
                                    val dx = ((containerSize.width / 2f - tapOffset.x) * (targetScale - 1f)).coerceIn(-maxX, maxX)
                                    val dy = ((containerSize.height / 2f - tapOffset.y) * (targetScale - 1f)).coerceIn(-maxY, maxY)
                                    scale = targetScale
                                    offset = Offset(dx, dy)
                                    currentScale = targetScale
                                }
                            },
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                showSaveSheet = true
                            }
                        )
                    }
                    .pointerInput(page) {
                        // Only consume pointers on 2+ finger pinch or 1-finger pan PAST touchSlop
                        // when zoomed in (> 1.02x), so double-taps always reach detectTapGestures
                        // both when zooming IN and zooming OUT!
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var panAccum = Offset.Zero
                            var lockedGesture = false
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2) {
                                    lockedGesture = true
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                                    if (newScale > 1.02f) {
                                        val maxX = (containerSize.width * (newScale - 1f)) / 2f
                                        val maxY = (containerSize.height * (newScale - 1f)) / 2f
                                        scale = newScale
                                        offset = Offset(
                                            x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                            y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                        )
                                        currentScale = newScale
                                    } else {
                                        scale = 1f
                                        offset = Offset.Zero
                                        currentScale = 1f
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (scale > 1.02f && pressedCount == 1) {
                                    val pan = event.calculatePan()
                                    panAccum += pan
                                    if (!lockedGesture && panAccum.getDistance() > touchSlop) {
                                        lockedGesture = true
                                    }
                                    if (lockedGesture) {
                                        val maxX = (containerSize.width * (scale - 1f)) / 2f
                                        val maxY = (containerSize.height * (scale - 1f)) / 2f
                                        offset = Offset(
                                            x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                            y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                        )
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (resolvedFilePath != null) {
                    AsyncImage(
                        model = File(resolvedFilePath),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                } else if (isLoadingFile) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(28.dp)
                    )
                } else {
                    Text(
                        text = "Unable to load illustration",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 13.sp
                    )
                }
            }
        }

        // Subtle unobtrusive top counter & borderless close icon — auto-hide while zooming in
        AnimatedVisibility(
            visible = currentScale <= 1.02f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding().displayCutoutPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${illustrations.size}",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Hold-to-Save Bottom Sheet
        AnimatedVisibility(
            visible = showSaveSheet,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                    .background(Color(0xFF141414))
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                if (isSavingAll) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = saveProgressText.ifBlank { "Saving illustrations…" },
                            color = Color.White,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                scope.launch {
                                    val saved = ReaderImageExporter.saveSingleIllustration(
                                        context = context,
                                        bookTitle = bookTitle,
                                        illustration = currentIllus
                                    ).isSuccess
                                    showSaveSheet = false
                                    Toast.makeText(
                                        context,
                                        if (saved) "Image saved to Gallery" else "Failed to save image",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, tint = Color.White)
                        Text("Save Image", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                isSavingAll = true
                                saveProgressText = "Saving ${illustrations.size} illustrations…"
                                scope.launch {
                                    val count = ReaderImageExporter.saveAllIllustrations(
                                        context = context,
                                        bookTitle = bookTitle,
                                        illustrations = illustrations
                                    ).getOrDefault(0)
                                    isSavingAll = false
                                    showSaveSheet = false
                                    Toast.makeText(
                                        context,
                                        "Saved $count of ${illustrations.size} illustrations to Gallery",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Filled.Collections, contentDescription = null, tint = Color.White)
                        Text(
                            text = "Save All Images in This Book (${illustrations.size})",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
