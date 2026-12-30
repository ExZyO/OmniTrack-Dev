package com.omnitrack.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.cache.LibraryCoverPreCacheManager
import com.omnitrack.app.data.preferences.FloatingBarGlassStyle
import com.omnitrack.app.data.preferences.PerformanceSettings
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

val LocalPerformanceSettings = compositionLocalOf { PerformanceSettings() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerformanceSettingsSheet(
    preferenceManager: PreferenceManager,
    settings: PerformanceSettings,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AmoledBlack,
        contentColor = TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .background(AmoledBlack)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 18.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Performance & Smoothness",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp)
            ) {
                PerformanceSettingsContent(
                    preferenceManager = preferenceManager,
                    settings = settings,
                    initiallyExpanded = true
                )
            }
        }
    }
}

@Composable
fun PerformanceSettingsContent(
    preferenceManager: PreferenceManager,
    settings: PerformanceSettings,
    initiallyExpanded: Boolean = false
) {
    val scope = rememberCoroutineScope()
    var showAdvanced by remember { mutableStateOf(initiallyExpanded) }

    val reduceLiveBlur = settings.floatingBarGlassStyle == FloatingBarGlassStyle.OFF
    val activeCount = listOf(
        reduceLiveBlur,
        settings.disableCardDepthEffects,
        settings.disableCardAnimations
    ).count { it }

    Column(modifier = Modifier.fillMaxWidth()) {
        PerfSwitchRow(
            title = "Performance Mode",
            subtitle = "Turns on all 3 visual trade-offs below for higher FPS",
            checked = settings.performanceModeEnabled,
            onCheckedChange = { enabled ->
                scope.launch { preferenceManager.setPerformanceModeEnabled(enabled) }
            }
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Visual Trade-Offs",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold
                )
                Text(
                    text = "$activeCount / 3 active",
                    fontSize = 11.5.sp,
                    color = TextSecondary
                )
            }
            Icon(
                imageVector = if (showAdvanced) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = AccentGold,
                modifier = Modifier.size(20.dp)
            )
        }

        AnimatedVisibility(visible = showAdvanced) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = "Floating Bar Glass",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Auto-pauses while scrolling across all tabs",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FloatingBarGlassStyle.entries.forEach { option ->
                            val selected = settings.floatingBarGlassStyle == option
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) AccentGold else Color.White.copy(alpha = 0.06f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) AccentGold else Color.White.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        scope.launch { preferenceManager.setFloatingBarGlassStyle(option) }
                                    }
                                    .padding(vertical = 9.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = option.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) OnAccentColor else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
                PerfSwitchRow(
                    title = "Skip Card Depth & Sheen",
                    subtitle = "Removes glass borders & reflections on poster cards",
                    checked = settings.disableCardDepthEffects,
                    onCheckedChange = { scope.launch { preferenceManager.setPerformanceOption("DISABLE_CARD_DEPTH", it) } }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
                PerfSwitchRow(
                    title = "Reduce Animations",
                    checked = settings.disableCardAnimations,
                    onCheckedChange = { scope.launch { preferenceManager.setPerformanceOption("DISABLE_ANIMS", it) } }
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)

                Text(
                    text = "Reset to Balanced Defaults",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold,
                    modifier = Modifier
                        .clickable { scope.launch { preferenceManager.resetPerformanceSettings() } }
                        .padding(vertical = 10.dp)
                )
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        val localBooksSettings by preferenceManager.localBooksSettings.collectAsState(
            initial = com.omnitrack.app.data.preferences.LocalBooksSettings()
        )
        PerfSwitchRow(
            title = "Hide Sync Progress Banner",
            subtitle = "Errors still appear",
            checked = localBooksSettings.hideSyncLoadingBanner,
            onCheckedChange = { hide ->
                scope.launch {
                    preferenceManager.updateLocalBooksSettings { it.copy(hideSyncLoadingBanner = hide) }
                }
            }
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        val savedCacheMb by preferenceManager.imageDiskCacheLimitMb.collectAsState(
            initial = PreferenceManager.DEFAULT_IMAGE_DISK_CACHE_MB
        )
        var sliderCacheMb by remember(savedCacheMb) { mutableFloatStateOf(savedCacheMb.toFloat()) }
        fun snapCacheMb(raw: Float): Int {
            if (raw >= PreferenceManager.MAX_IMAGE_DISK_CACHE_MB - 64f) return PreferenceManager.MAX_IMAGE_DISK_CACHE_MB
            val snapped = if (raw < 1024f) {
                kotlin.math.round(raw / 50f).toInt() * 50
            } else {
                kotlin.math.round(raw / 128f).toInt() * 128
            }
            return snapped.coerceIn(
                PreferenceManager.MIN_IMAGE_DISK_CACHE_MB,
                PreferenceManager.MAX_IMAGE_DISK_CACHE_MB
            )
        }
        val displayMb = snapCacheMb(sliderCacheMb)
        val formattedBudget = if (displayMb >= 1024) {
            String.format(java.util.Locale.US, "%.2f GB", displayMb / 1024f)
        } else {
            "$displayMb MB"
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Image Cache Limit",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    text = formattedBudget,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold
                )
            }
            Text(
                text = "100 MB – 5.00 GB · applies after restarting the app",
                fontSize = 11.5.sp,
                color = TextMuted,
                lineHeight = 15.sp
            )
            Slider(
                value = sliderCacheMb,
                onValueChange = { sliderCacheMb = it },
                onValueChangeFinished = {
                    val snapped = snapCacheMb(sliderCacheMb)
                    sliderCacheMb = snapped.toFloat()
                    scope.launch { preferenceManager.updateImageDiskCacheLimitMb(snapped) }
                },
                valueRange = PreferenceManager.MIN_IMAGE_DISK_CACHE_MB.toFloat()..PreferenceManager.MAX_IMAGE_DISK_CACHE_MB.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = AccentGold,
                    activeTrackColor = AccentGold,
                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                )
            )
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
        LibraryCoverPreCacheSection(
            preferenceManager = preferenceManager,
            settings = settings
        )
    }
}

@Composable
private fun LibraryCoverPreCacheSection(
    preferenceManager: PreferenceManager,
    settings: PerformanceSettings
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as OmniTrackApplication }
    val scope = rememberCoroutineScope()
    val preCacheState by LibraryCoverPreCacheManager.state.collectAsState()
    var showFailedList by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PerfSwitchRow(
            title = "Auto-Cache Library Covers",
            subtitle = "Caches missing covers in the background (pauses while reading or offline)",
            checked = settings.autoPreCacheLibraryCovers,
            onCheckedChange = { enabled ->
                scope.launch { preferenceManager.setPerformanceOption("AUTO_PRECACHE_COVERS", enabled) }
                if (!enabled) {
                    LibraryCoverPreCacheManager.stop()
                } else {
                    LibraryCoverPreCacheManager.startPreCache(app, retryFailedOnly = false, showCompletionToast = false)
                }
            }
        )

        val statusSummary = when {
            preCacheState.pausedReason != null -> preCacheState.pausedReason.orEmpty()
            preCacheState.isRunning -> buildString {
                append("Caching covers · ${preCacheState.cachedTotal} / ${preCacheState.totalLibraryCovers}")
                if (preCacheState.failedCount > 0) append(" · ${preCacheState.failedCount} failed")
            }
            preCacheState.totalLibraryCovers > 0 -> buildString {
                append("${preCacheState.cachedTotal} / ${preCacheState.totalLibraryCovers} cached offline")
                if (preCacheState.failedCount > 0) append(" · ${preCacheState.failedCount} failed")
            }
            else -> "Tap below to scan & cache any uncached covers in your library"
        }

        Text(
            text = statusSummary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (preCacheState.failedCount > 0 && !preCacheState.isRunning) AccentGold else TextSecondary
        )

        if (preCacheState.isRunning && preCacheState.totalLibraryCovers > 0) {
            LinearProgressIndicator(
                progress = { preCacheState.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = AccentGold,
                trackColor = Color.White.copy(alpha = 0.14f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (preCacheState.isRunning) Color.White.copy(alpha = 0.08f) else AccentGold)
                    .clickable {
                        if (preCacheState.isRunning) {
                            LibraryCoverPreCacheManager.stop()
                        } else {
                            LibraryCoverPreCacheManager.startPreCache(
                                app = app,
                                retryFailedOnly = false,
                                showCompletionToast = true
                            )
                        }
                    }
                    .padding(vertical = 10.dp, horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (preCacheState.isRunning) "Stop Caching" else "Cache Missing Covers",
                    color = if (preCacheState.isRunning) TextPrimary else OnAccentColor,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (preCacheState.failedCount > 0 && !preCacheState.isRunning) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .clickable {
                            LibraryCoverPreCacheManager.startPreCache(
                                app = app,
                                retryFailedOnly = true,
                                showCompletionToast = true
                            )
                        }
                        .padding(vertical = 10.dp, horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Retry Failed (${preCacheState.failedCount})",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (preCacheState.failedCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showFailedList = !showFailedList }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showFailedList) "Hide failed covers" else "View ${preCacheState.failedCount} failed cover(s)",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
                Icon(
                    imageVector = if (showFailedList) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = showFailedList) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    preCacheState.failedEntries.take(25).forEach { failed ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = failed.title,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Text(
                                text = failed.reason,
                                color = Color(0xFFFCA5A5),
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                    if (preCacheState.failedEntries.size > 25) {
                        Text(
                            text = "+${preCacheState.failedEntries.size - 25} more",
                            color = TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        ArtworkStorageBreakdownSection(
            app = app,
            refreshKey = preCacheState.lastFinishedAtMs to preCacheState.newlyCached
        )
    }
}

@Composable
private fun PerfSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = TextMuted,
                    lineHeight = 15.sp
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccentColor,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
            )
        )
    }
}
