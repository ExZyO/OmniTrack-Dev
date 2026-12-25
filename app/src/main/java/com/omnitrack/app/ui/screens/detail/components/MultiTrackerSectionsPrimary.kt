package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import com.omnitrack.app.data.sync.RemoteTrackerEntrySnapshot
import com.omnitrack.app.data.sync.TrackerMetadataCodec
import com.omnitrack.app.data.sync.TrackerOverrideConfig
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun MultiTrackerSwitcherStrip(
    localItem: MediaItemEntity,
    trackers: List<TrackerDef>,
    activeTracker: TrackerDef,
    matchedSnapshots: Map<String, RemoteTrackerEntrySnapshot>,
    isUniversalMode: Boolean,
    universalTargetKeys: Set<String>,
    showAllTrackers: Boolean,
    onSelectTracker: (String) -> Unit,
    onToggleShowAll: () -> Unit
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "UNIVERSAL_TILE") {
            val readyCount = universalTargetKeys.size
            Column(
                modifier = Modifier
                    .width(66.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isUniversalMode) AccentGold.copy(alpha = 0.16f)
                        else Color.White.copy(alpha = 0.05f)
                    )
                    .clickable { onSelectTracker("UNIVERSAL") }
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val uThumb = ArtworkModelResolver.toCoilModel(
                    localItem.customCoverPath?.takeIf { it.isNotBlank() }
                        ?: localItem.coverUrl.takeIf { it.isNotBlank() }
                )
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (uThumb != null) DarkSurfaceCard else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    if (uThumb != null) {
                        AsyncImage(
                            model = uThumb,
                            contentDescription = "Universal",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(AmoledBlack.copy(alpha = 0.45f))
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Sync,
                        contentDescription = "Universal Sync",
                        tint = AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "Universal",
                    fontSize = 10.5.sp,
                    fontWeight = if (isUniversalMode) FontWeight.Bold else FontWeight.Medium,
                    color = if (isUniversalMode) AccentGold else TextPrimary,
                    maxLines = 1
                )
                Text(
                    text = if (readyCount > 0) "$readyCount Ready" else "Setup",
                    fontSize = 9.sp,
                    color = if (readyCount > 0) AccentGold else TextSecondary,
                    maxLines = 1
                )
            }
        }

        itemsIndexed(trackers, key = { _, t -> t.key }) { _, trk ->
            val selected = !isUniversalMode && trk.key == activeTracker.key
            val snap = matchedSnapshots[trk.key]
            val rawThumb = if (trk.boundId != null) {
                localItem.customCoverPath?.takeIf { it.isNotBlank() }
                    ?: snap?.coverUrl?.takeIf { it.isNotBlank() }
                    ?: localItem.coverUrl.takeIf { it.isNotBlank() }
            } else {
                snap?.coverUrl?.takeIf { it.isNotBlank() }
            }
            val thumbModel = ArtworkModelResolver.toCoilModel(rawThumb)
            val statusDotColor = when {
                trk.boundId == null -> Color.White.copy(alpha = 0.25f)
                !trk.isSignedIn && trk.supportsPush -> Color(0xFFEF4444)
                snap?.remoteProgress != null && snap.remoteProgress.toInt() != localItem.currentProgress.toInt() -> Color(0xFFF59E0B)
                else -> AccentGold
            }
            val statusWord = when {
                trk.boundId == null -> "Unlinked"
                !trk.isSignedIn && trk.supportsPush -> "Signed Out"
                snap?.remoteProgress != null && snap.remoteProgress.toInt() != localItem.currentProgress.toInt() -> "Diff"
                else -> "Linked"
            }

            Column(
                modifier = Modifier
                    .width(66.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (selected) AccentGold.copy(alpha = 0.16f)
                        else Color.White.copy(alpha = 0.05f)
                    )
                    .clickable { onSelectTracker(trk.key) }
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (thumbModel != null) DarkSurfaceCard else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    if (thumbModel != null) {
                        AsyncImage(
                            model = thumbModel,
                            contentDescription = trk.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        com.omnitrack.app.ui.components.TrackerBrandLogo(
                            serviceKey = trk.key,
                            size = 16.dp,
                            cornerRadius = 4.dp,
                            innerPadding = 2.dp,
                            showContainer = true,
                            containerColor = AmoledBlack.copy(alpha = 0.85f),
                            borderColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(3.dp)
                        )
                    } else {
                        com.omnitrack.app.ui.components.TrackerBrandLogo(
                            serviceKey = trk.key,
                            size = 28.dp,
                            cornerRadius = 6.dp,
                            alpha = 0.85f
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusDotColor)
                    )
                }
                Text(
                    text = trk.name,
                    fontSize = 10.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) AccentGold else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = statusWord,
                    fontSize = 9.sp,
                    color = statusDotColor,
                    maxLines = 1
                )
            }
        }

        // Trailing "+ All" cross-category expander tile
        item(key = "all_trackers_toggle") {
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (showAllTrackers) AccentGold.copy(alpha = 0.18f)
                        else Color.White.copy(alpha = 0.05f)
                    )
                    .clickable { onToggleShowAll() }
                    .padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(46.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color.White.copy(alpha = 0.06f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (showAllTrackers) Icons.Default.Close else Icons.Default.Add,
                        contentDescription = "All Trackers",
                        tint = AccentGold,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = if (showAllTrackers) "Relevant" else "+ All",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentGold
                )
                Text(
                    text = "11 Apps",
                    fontSize = 9.sp,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
internal fun MultiTrackerStatusAndProgressSection(
    localItem: MediaItemEntity,
    activeTracker: TrackerDef,
    isUniversalMode: Boolean,
    overridesMap: Map<String, TrackerOverrideConfig>,
    commitLocalUpdate: (MediaItemEntity) -> Unit,
    onOpenExactProgressDialog: () -> Unit
) {
    // 3c. Status + Lock Status
    val (isLockedForTracker, lockedStatusForTracker) = if (isUniversalMode) {
        false to null
    } else when (activeTracker.key) {
        "ANILIST" -> localItem.isAnilistStatusLocked to localItem.anilistStatus
        "MAL" -> localItem.isMalStatusLocked to localItem.malStatus
        "BANGUMI" -> localItem.isBangumiStatusLocked to localItem.bangumiStatus
        "TRAKT" -> localItem.isTraktStatusLocked to localItem.traktStatus
        "SIMKL" -> localItem.isSimklStatusLocked to localItem.simklStatus
        "COMICK" -> localItem.isComickStatusLocked to localItem.comickStatus
        else -> false to null
    }
    val activeEffectiveStatus = if (isLockedForTracker && lockedStatusForTracker != null) {
        lockedStatusForTracker
    } else {
        localItem.status
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "STATUS",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                letterSpacing = 0.8.sp
            )
            if (!isUniversalMode && activeTracker.supportsStatusLock) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isLockedForTracker) AccentGold.copy(alpha = 0.16f)
                            else Color.White.copy(alpha = 0.06f)
                        )
                        .clickable {
                            val nextLocked = !isLockedForTracker
                            val updated = when (activeTracker.key) {
                                "ANILIST" -> localItem.copy(isAnilistStatusLocked = nextLocked, anilistStatus = if (nextLocked) localItem.status else null)
                                "MAL" -> localItem.copy(isMalStatusLocked = nextLocked, malStatus = if (nextLocked) localItem.status else null)
                                "BANGUMI" -> localItem.copy(isBangumiStatusLocked = nextLocked, bangumiStatus = if (nextLocked) localItem.status else null)
                                "TRAKT" -> localItem.copy(isTraktStatusLocked = nextLocked, traktStatus = if (nextLocked) localItem.status else null)
                                "SIMKL" -> localItem.copy(isSimklStatusLocked = nextLocked, simklStatus = if (nextLocked) localItem.status else null)
                                "COMICK" -> localItem.copy(isComickStatusLocked = nextLocked, comickStatus = if (nextLocked) localItem.status else null)
                                else -> localItem
                            }
                            commitLocalUpdate(updated)
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (isLockedForTracker) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = "Lock Status",
                        tint = if (isLockedForTracker) AccentGold else TextSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = if (isLockedForTracker) "Status Locked to ${activeTracker.name}" else "Sync Status Globally",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isLockedForTracker) AccentGold else TextSecondary
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                TrackingStatus.IN_PROGRESS,
                TrackingStatus.PLAN_TO_TRACK,
                TrackingStatus.COMPLETED,
                TrackingStatus.ON_HOLD,
                TrackingStatus.DROPPED
            ).forEach { st ->
                val selected = activeEffectiveStatus == st
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) AccentGold else Color.White.copy(alpha = 0.08f))
                        .clickable {
                            val updated = if (isLockedForTracker) {
                                when (activeTracker.key) {
                                    "ANILIST" -> localItem.copy(anilistStatus = st)
                                    "MAL" -> localItem.copy(malStatus = st)
                                    "BANGUMI" -> localItem.copy(bangumiStatus = st)
                                    "TRAKT" -> localItem.copy(traktStatus = st)
                                    "SIMKL" -> localItem.copy(simklStatus = st)
                                    "COMICK" -> localItem.copy(comickStatus = st)
                                    else -> localItem.copy(status = st)
                                }
                            } else {
                                val now = System.currentTimeMillis()
                                localItem.copy(
                                    status = st,
                                    startedAtMs = localItem.startedAtMs ?: if (st == TrackingStatus.IN_PROGRESS) now else null,
                                    finishedAtMs = localItem.finishedAtMs ?: if (st == TrackingStatus.COMPLETED) now else null
                                )
                            }
                            commitLocalUpdate(updated)
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = st.labelFor(localItem.mediaType),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) AmoledBlack else TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)

    // 3d. Progress + Volumes + Split-Cour Season Offset
    val curOverride = overridesMap[activeTracker.key] ?: TrackerOverrideConfig()
    val isDecimalHours = localItem.mediaType == MediaType.VISUAL_NOVEL || localItem.mediaType == MediaType.GAME
    val currentProgressDisplayVal = if (isDecimalHours) {
        maxOf(localItem.playtimeHours, localItem.currentProgress)
    } else {
        localItem.currentProgress
    }
    fun applyProgressValue(rawVal: Double) {
        val clampedMin = rawVal.coerceAtLeast(0.0)
        val maxT = localItem.totalProgress
        val clamped = if (maxT != null && maxT > 0.0) clampedMin.coerceAtMost(maxT) else clampedMin
        val finalVal = if (isDecimalHours) (clamped * 10.0).roundToInt() / 10.0 else clamped
        commitLocalUpdate(
            if (isDecimalHours) {
                localItem.copy(currentProgress = finalVal, playtimeHours = finalVal)
            } else {
                localItem.copy(currentProgress = finalVal)
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = if (isDecimalHours) "PLAYTIME & PROGRESS (HOLD −/+ TO REPEAT · TAP NUMBER)" else "PROGRESS & SPLIT-COUR OFFSET (HOLD −/+ TO REPEAT)",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = TextSecondary,
            letterSpacing = 0.8.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onOpenExactProgressDialog() }
                    .padding(vertical = 2.dp, horizontal = 2.dp)
            ) {
                val totStr = localItem.totalProgress?.takeIf { it > 0.0 }?.let { t ->
                    if (isDecimalHours) " / ${String.format(Locale.US, "%.1f", t)}" else " / ${t.toInt()}"
                }.orEmpty()
                val valStr = if (isDecimalHours) {
                    String.format(Locale.US, "%.1f", currentProgressDisplayVal)
                } else {
                    currentProgressDisplayVal.toInt().toString()
                }
                Text(
                    text = "${localItem.mediaType.unitLabel}: $valStr$totStr",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                if (curOverride.episodeOffset != 0) {
                    val pushed = (localItem.currentProgress.toInt() + curOverride.episodeOffset).coerceAtLeast(0)
                    Text(
                        text = "${activeTracker.name} pushes: $pushed (offset ${if (curOverride.episodeOffset > 0) "+" else ""}${curOverride.episodeOffset})",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentGold
                    )
                } else {
                    Text(
                        text = "Tap number to enter exact value",
                        fontSize = 10.5.sp,
                        color = TextSecondary.copy(alpha = 0.72f)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallStepCircle(Icons.Default.Remove) {
                    val step = if (isDecimalHours) 0.5 else 1.0
                    applyProgressValue(currentProgressDisplayVal - step)
                }
                SmallStepCircle(Icons.Default.Add, accent = true) {
                    val step = if (isDecimalHours) 0.5 else 1.0
                    applyProgressValue(currentProgressDisplayVal + step)
                }
            }
        }

        // Volumes stepper for Manga / Novels / Comics
        if (localItem.mediaType == MediaType.MANGA || localItem.mediaType == MediaType.NOVEL || localItem.mediaType == MediaType.COMIC || activeTracker.key in listOf("ANILIST", "MAL", "BANGUMI")) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Volumes Read: ${localItem.volumesProgress}",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallStepCircle(Icons.Default.Remove) {
                        commitLocalUpdate(localItem.copy(volumesProgress = (localItem.volumesProgress - 1).coerceAtLeast(0)))
                    }
                    SmallStepCircle(Icons.Default.Add, accent = true) {
                        commitLocalUpdate(localItem.copy(volumesProgress = localItem.volumesProgress + 1))
                    }
                }
            }
        }

        // Steam Playtime & Achievements read/edit row
        if (activeTracker.key == "STEAM" || localItem.mediaType == MediaType.GAME) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Playtime: ${String.format(Locale.US, "%.1f", localItem.playtimeHours)}h" +
                        (localItem.steamAchievementsUnlocked?.let { u ->
                            val t = localItem.steamAchievementsTotal ?: 0
                            " · $u/$t Achievements"
                        }.orEmpty()),
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }
        }

        // Split-cour offset controls for episode-indexed trackers (only shown per-tracker)
        if (!isUniversalMode && activeTracker.key in listOf("ANILIST", "MAL", "BANGUMI", "SIMKL", "TRAKT")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Offset:", fontSize = 11.5.sp, color = TextSecondary)
                listOf(-12, -1, 0, 1, 12).forEach { delta ->
                    val label = if (delta == 0) "Reset (0)" else if (delta > 0) "+$delta" else "$delta"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable {
                                val nextOffset = if (delta == 0) 0 else curOverride.episodeOffset + delta
                                val nextMap = overridesMap.toMutableMap()
                                nextMap[activeTracker.key] = curOverride.copy(episodeOffset = nextOffset)
                                commitLocalUpdate(
                                    localItem.copy(
                                        trackerOverridesJson = TrackerMetadataCodec.encodeOverrides(nextMap)
                                    )
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (delta == 0) AccentGold else TextPrimary)
                    }
                }
            }
        }
    }
}
