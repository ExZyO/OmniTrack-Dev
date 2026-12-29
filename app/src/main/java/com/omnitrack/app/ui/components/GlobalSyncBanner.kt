package com.omnitrack.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.sync.GlobalSyncTask
import kotlin.math.roundToInt

private val WhiteSyncBannerBg = Color(0xFFF6F7F9)
private val WhiteSyncBannerFg = Color(0xFF121418)
private val WhiteSyncBannerTrack = Color(0x1F121418)
private val ErrorSyncBannerBg = Color(0xFF3A1216)
private val ErrorSyncBannerFg = Color(0xFFFCA5A5)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlobalSyncBanner(
    activeTasks: List<GlobalSyncTask>,
    modifier: Modifier = Modifier,
    visibleOverride: Boolean? = null
) {
    val activeTask = activeTasks.lastOrNull()
    val density = LocalDensity.current
    var allowBannerVisible by remember { mutableStateOf(false) }
    LaunchedEffect(activeTask != null, activeTask?.isError, visibleOverride) {
        if (visibleOverride != null) {
            allowBannerVisible = visibleOverride
            return@LaunchedEffect
        }
        when {
            activeTask == null -> allowBannerVisible = false
            activeTask.isError -> allowBannerVisible = true
            !allowBannerVisible -> {
                delay(750L)
                allowBannerVisible = true
            }
        }
    }

    val isVisible = visibleOverride ?: (activeTask != null && (activeTask.isError || allowBannerVisible))
    // Keep last non-null task while sliding/fading out so the exit transition never blanks out mid-animation.
    var lastRenderedTask by remember { mutableStateOf(activeTask) }
    var lastTaskCount by remember { mutableStateOf(activeTasks.size) }
    if (activeTask != null) {
        lastRenderedTask = activeTask
        lastTaskCount = activeTasks.size
    }

    AnimatedVisibility(
        visible = isVisible && lastRenderedTask != null,
        enter = expandVertically(
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top
        ) + fadeIn(animationSpec = tween(durationMillis = 180)),
        exit = shrinkVertically(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top
        ) + fadeOut(animationSpec = tween(durationMillis = 160)),
        modifier = modifier
    ) {
        val task = activeTask ?: lastRenderedTask ?: return@AnimatedVisibility
        val pctSuffix = task.progress?.let { " (${(it.coerceIn(0f, 1f) * 100f).roundToInt()}%)" }.orEmpty()
        val extraCount = if (lastTaskCount > 1) " +${lastTaskCount - 1}" else ""
        val displayLine = buildString {
            append(task.label)
            if (pctSuffix.isNotEmpty() && !task.label.contains("%")) append(pctSuffix)
            if (!task.detail.isNullOrBlank() && task.detail != task.label) {
                append(" · ")
                append(task.detail)
            }
            if (extraCount.isNotEmpty()) append(extraCount)
        }

        val bgColor = if (task.isError) ErrorSyncBannerBg else WhiteSyncBannerBg
        val fgColor = if (task.isError) ErrorSyncBannerFg else WhiteSyncBannerFg

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(elevation = 4.dp)
                .background(bgColor)
                .then(
                    if (task.isError) {
                        Modifier.clickable {
                            com.omnitrack.app.data.sync.GlobalSyncStatusManager.finish(task.id)
                        }
                    } else Modifier
                )
                .windowInsetsPadding(
                    WindowInsets.statusBarsIgnoringVisibility
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top)
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                var textHeight by remember { mutableStateOf(14.dp) }
                if (!task.isError) {
                    CircularProgressIndicator(
                        modifier = Modifier.requiredSize(textHeight.coerceIn(12.dp, 18.dp)),
                        color = fgColor,
                        strokeWidth = (textHeight / 8f).coerceAtLeast(1.8.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = if (task.isError) "$displayLine · Tap to dismiss" else displayLine,
                    color = fgColor,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .basicMarquee(
                            iterations = Int.MAX_VALUE,
                            repeatDelayMillis = 1200,
                            velocity = 36.dp
                        ),
                    onTextLayout = {
                        with(density) {
                            textHeight = it.size.height.toDp()
                        }
                    }
                )
            }
            val progressVal = task.progress
            if (progressVal != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .background(WhiteSyncBannerTrack)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressVal.coerceIn(0f, 1f))
                            .height(2.dp)
                            .background(WhiteSyncBannerFg)
                    )
                }
            }
        }
    }
}
