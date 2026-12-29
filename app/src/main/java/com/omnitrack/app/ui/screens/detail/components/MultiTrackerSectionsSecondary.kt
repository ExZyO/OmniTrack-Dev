package com.omnitrack.app.ui.screens.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.sync.RemoteTrackerEntrySnapshot
import com.omnitrack.app.data.sync.TrackerMetadataCodec
import com.omnitrack.app.data.sync.TrackerOverrideConfig
import com.omnitrack.app.ui.components.repeatingClickable
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun MultiTrackerRatingDatesNotesSection(
    localItem: MediaItemEntity,
    activeTracker: TrackerDef,
    selectedTrackerKey: String,
    isUniversalMode: Boolean,
    universalTargetKeys: Set<String>,
    overridesMap: Map<String, TrackerOverrideConfig>,
    commitLocalUpdate: (MediaItemEntity) -> Unit,
    onOpenDatePicker: (String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val curOverride = overridesMap[activeTracker.key] ?: TrackerOverrideConfig()

    // 3e. Rating & Native Scale Conversion
    var sliderVal by remember(localItem.id, localItem.userRating) {
        mutableFloatStateOf(
            localItem.userRating?.takeIf { it.isFinite() }?.coerceIn(0f, 10f) ?: 0f
        )
    }
    val nativePreview = remember(sliderVal, activeTracker.key, isUniversalMode, universalTargetKeys) {
        if (sliderVal < 0.5f) "Unrated"
        else if (isUniversalMode) {
            val parts = universalTargetKeys.map { k ->
                when (k) {
                    "ANILIST" -> "AL ${(sliderVal * 10f).roundToInt()}/100"
                    "MAL" -> "MAL ${sliderVal.roundToInt()}/10"
                    "BANGUMI" -> "BGM ${sliderVal.roundToInt()}/10"
                    "TRAKT" -> "Trakt ${sliderVal.roundToInt()}/10"
                    "SIMKL" -> "Simkl ${sliderVal.roundToInt()}/10"
                    "TMDB" -> "TMDb ${((sliderVal * 2f).roundToInt() / 2.0)}/10"
                    "HARDCOVER" -> "HC ${((sliderVal / 2f) * 2f).roundToInt() / 2.0}★"
                    "VNDB" -> "VNDB ${(sliderVal * 10f).roundToInt()}/100"
                    else -> k
                }
            }
            if (parts.isEmpty()) "No targets" else parts.joinToString(" · ")
        } else when (activeTracker.key) {
            "ANILIST", "VNDB", "IGDB" -> "${(sliderVal * 10f).roundToInt()}/100"
            "HARDCOVER" -> "${((sliderVal / 2f) * 2f).roundToInt() / 2.0}★ / 5"
            "TMDB" -> "${((sliderVal * 2f).roundToInt() / 2.0)}/10"
            else -> "${sliderVal.roundToInt()}/10"
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isUniversalMode) "UNIVERSAL RATING (AUTO-ADAPTED)" else "RATING · ${activeTracker.scoreFormat.uppercase()}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                letterSpacing = 0.8.sp
            )
            Text(
                text = if (sliderVal < 0.5f) "Unrated" else "${String.format(Locale.US, "%.1f", sliderVal)}/10",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = AccentGold
            )
        }
        if (sliderVal >= 0.5f) {
            Text(
                text = nativePreview,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Slider(
            value = sliderVal,
            onValueChange = { sliderVal = ((it * 10f).roundToInt()) / 10f },
            onValueChangeFinished = {
                val nextRating = if (sliderVal < 0.95f) null else sliderVal.coerceIn(1.0f, 10.0f)
                commitLocalUpdate(localItem.copy(userRating = nextRating))
            },
            valueRange = 0f..10f,
            colors = SliderDefaults.colors(
                thumbColor = AccentGold,
                activeTrackColor = AccentGold,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)

    // 3f. Dates & Rewatches 3-Column Row
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable { onOpenDatePicker("START") },
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text("STARTED", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
            Text(formatSheetDate(localItem.startedAtMs), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable { onOpenDatePicker("FINISH") },
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text("FINISHED", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
            Text(formatSheetDate(localItem.finishedAtMs), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("REWATCHES", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "-", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextSecondary,
                    modifier = Modifier.repeatingClickable {
                        val nextR = (localItem.rewatchCount - 1).coerceAtLeast(0)
                        commitLocalUpdate(localItem.copy(rewatchCount = nextR, malRewatches = nextR))
                    }.padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text("${localItem.rewatchCount}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentGold)
                Text(
                    "+", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AccentGold,
                    modifier = Modifier.repeatingClickable {
                        val nextR = localItem.rewatchCount + 1
                        commitLocalUpdate(localItem.copy(rewatchCount = nextR, malRewatches = nextR))
                    }.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)

    // 3g. Unified Personal Note + Custom Per-Tracker Override + Real Cap Counter
    val noteCap = if (isUniversalMode) 2000 else activeTracker.noteCap
    val isCustomOverride = !isUniversalMode && curOverride.useCustomNote
    val activeNoteText = if (isCustomOverride) {
        curOverride.customNote.orEmpty()
    } else {
        localItem.personalNotes ?: when (if (isUniversalMode) "ALL" else activeTracker.key) {
            "ANILIST" -> localItem.anilistNotes.orEmpty()
            "MAL" -> localItem.malComments.orEmpty()
            "BANGUMI" -> localItem.bangumiComment.orEmpty()
            "SIMKL" -> localItem.simklMemo.orEmpty()
            else -> ""
        }
    }
    var draftNote by remember(localItem.id, selectedTrackerKey, isCustomOverride) {
        mutableStateOf(activeNoteText)
    }
    var lastCommittedNote by remember(localItem.id, selectedTrackerKey, isCustomOverride) {
        mutableStateOf(activeNoteText)
    }
    fun commitDraftNoteNow(text: String) {
        if (text == lastCommittedNote) return
        lastCommittedNote = text
        val clean = text.takeIf { it.isNotEmpty() }
        if (isCustomOverride) {
            val nextMap = overridesMap.toMutableMap()
            nextMap[activeTracker.key] = curOverride.copy(useCustomNote = true, customNote = clean)
            commitLocalUpdate(localItem.copy(trackerOverridesJson = TrackerMetadataCodec.encodeOverrides(nextMap)))
        } else {
            commitLocalUpdate(
                localItem.copy(
                    personalNotes = clean,
                    anilistNotes = clean?.take(2000),
                    malComments = clean?.take(1000),
                    bangumiComment = clean?.take(380),
                    simklMemo = clean?.take(140)
                )
            )
        }
    }
    androidx.compose.runtime.LaunchedEffect(draftNote, localItem.id, selectedTrackerKey, isCustomOverride) {
        if (draftNote == lastCommittedNote) return@LaunchedEffect
        kotlinx.coroutines.delay(450L)
        commitDraftNoteNow(draftNote)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "PERSONAL NOTE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 0.8.sp
                )
                val capStr = if (noteCap > 0) "${draftNote.length}/$noteCap chars" else "${draftNote.length} chars"
                Text(
                    text = if (isUniversalMode) "Auto-adapted per service limit · $capStr"
                    else if (isCustomOverride) "Custom for ${activeTracker.name} · $capStr"
                    else "Mirrored with Details · $capStr",
                    fontSize = 10.5.sp,
                    color = if (noteCap > 0 && draftNote.length > noteCap) Color(0xFFF59E0B) else AccentGold.copy(alpha = 0.85f)
                )
            }
            if (!isUniversalMode) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isCustomOverride) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f))
                        .clickable {
                            val nextOv = curOverride.copy(
                                useCustomNote = !isCustomOverride,
                                customNote = if (!isCustomOverride && curOverride.customNote.isNullOrBlank()) draftNote else curOverride.customNote
                            )
                            val nextMap = overridesMap.toMutableMap()
                            nextMap[activeTracker.key] = nextOv
                            commitLocalUpdate(localItem.copy(trackerOverridesJson = TrackerMetadataCodec.encodeOverrides(nextMap)))
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isCustomOverride) "Custom Override" else "Global Note",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isCustomOverride) AccentGold else TextSecondary
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            BasicTextField(
                value = draftNote,
                onValueChange = { next ->
                    draftNote = next
                },
                textStyle = TextStyle(color = TextPrimary, fontSize = 13.5.sp, lineHeight = 19.sp),
                cursorBrush = SolidColor(AccentGold),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    commitDraftNoteNow(draftNote)
                    focusManager.clearFocus()
                }),
                modifier = Modifier.fillMaxWidth()
            )
            if (draftNote.isEmpty()) {
                Text(
                    text = if (isUniversalMode) "Write a unified personal note..." else "Write a note for ${activeTracker.name}...",
                    fontSize = 13.sp,
                    color = TextSecondary.copy(alpha = 0.55f)
                )
            }
        }
    }
}

@Composable
internal fun MultiTrackerExtrasAndDangerSection(
    localItem: MediaItemEntity,
    activeTracker: TrackerDef,
    isUniversalMode: Boolean,
    matchedSnapshots: Map<String, RemoteTrackerEntrySnapshot>,
    commitLocalUpdate: (MediaItemEntity) -> Unit,
    onMarkTrackerUnbound: (String) -> Unit = {},
    onSyncStatusBanner: (Pair<Boolean, String>) -> Unit,
    onRequestDeleteDialog: (TrackerDef) -> Unit
) {
    // 3h. Native Tracker Extras (per individual tracker)
    if (!isUniversalMode) when (activeTracker.key) {
        "ANILIST" -> {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ANILIST EXTRAS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 0.8.sp)
                TrackerToggleRow(
                    label = "Favorite on AniList",
                    leadingIcon = if (localItem.anilistFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    leadingIconTint = if (localItem.anilistFavorite) AccentGold else TextSecondary,
                    checked = localItem.anilistFavorite,
                    onToggle = { v ->
                        commitLocalUpdate(localItem.copy(anilistFavorite = v, isFavorite = v || localItem.isFavorite))
                    }
                )
                TrackerToggleRow(
                    label = "Private Entry",
                    checked = localItem.anilistPrivate,
                    onToggle = { v -> commitLocalUpdate(localItem.copy(anilistPrivate = v)) }
                )
                TrackerToggleRow(
                    label = "Hide from Status Lists",
                    checked = localItem.anilistHiddenFromStatus,
                    onToggle = { v -> commitLocalUpdate(localItem.copy(anilistHiddenFromStatus = v)) }
                )
            }
        }
        "MAL" -> {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MYANIMELIST EXTRAS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 0.8.sp)
                TrackerToggleRow(
                    label = "Currently Rewatching / Rereading",
                    checked = localItem.malRewatching,
                    onToggle = { v -> commitLocalUpdate(localItem.copy(malRewatching = v)) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Priority:", fontSize = 12.5.sp, color = TextSecondary)
                    listOf(0 to "Low", 1 to "Medium", 2 to "High").forEach { (pVal, pLbl) ->
                        val sel = localItem.malPriority == pVal
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) AccentGold else Color.White.copy(alpha = 0.08f))
                                .clickable { commitLocalUpdate(localItem.copy(malPriority = pVal)) }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(pLbl, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = if (sel) AmoledBlack else TextPrimary)
                        }
                    }
                }
            }
        }
        "BANGUMI" -> {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("BANGUMI EXTRAS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 0.8.sp)
                TrackerToggleRow(
                    label = "Visible to Friends Only (Private)",
                    checked = localItem.bangumiPrivate,
                    onToggle = { v -> commitLocalUpdate(localItem.copy(bangumiPrivate = v)) }
                )
            }
        }
        "SIMKL" -> {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("SIMKL EXTRAS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 0.8.sp)
                TrackerToggleRow(
                    label = "Private Memo",
                    checked = localItem.simklPrivate,
                    onToggle = { v -> commitLocalUpdate(localItem.copy(simklPrivate = v)) }
                )
            }
        }
        "HARDCOVER" -> {
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("HARDCOVER EXTRAS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextSecondary, letterSpacing = 0.8.sp)
                val hcOverrides = remember(localItem.trackerOverridesJson) {
                    TrackerMetadataCodec.decodeOverrides(localItem.trackerOverridesJson)
                }
                val hcOverride = hcOverrides["HARDCOVER"] ?: TrackerOverrideConfig()
                val hcPrivate = hcOverride.isPrivate == true
                TrackerToggleRow(
                    label = "Private Shelf Entry",
                    checked = hcPrivate,
                    onToggle = { v ->
                        val nextOv = hcOverride.copy(isPrivate = v)
                        val nextMap = hcOverrides.toMutableMap().apply { put("HARDCOVER", nextOv) }
                        commitLocalUpdate(
                            localItem.copy(trackerOverridesJson = TrackerMetadataCodec.encodeOverrides(nextMap))
                        )
                    }
                )
            }
        }
    }

    // 3i. Danger Footer: Unlink Locally | Delete from Tracker
    if (!isUniversalMode && activeTracker.boundId != null) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .clickable {
                        onMarkTrackerUnbound(activeTracker.key)
                        val unlinked = activeTracker.onUpdateBoundId(null)
                        val nextMap = matchedSnapshots.toMutableMap().apply { remove(activeTracker.key) }
                        val cleaned = unlinked.copy(matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(nextMap))
                        commitLocalUpdate(cleaned)
                        onSyncStatusBanner(true to "Unlinked ${activeTracker.name} locally")
                    }
                    .padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.LinkOff, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Unlink Locally",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (activeTracker.supportsPush) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.16f))
                        .clickable { onRequestDeleteDialog(activeTracker) }
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFFCA5A5), modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Delete Remote",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFCA5A5),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun StudioActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (accent) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = if (accent) AccentGold else TextPrimary, modifier = Modifier.size(14.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (accent) AccentGold else TextPrimary)
    }
}

@Composable
internal fun SmallStepCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (accent) AccentGold.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f))
            .repeatingClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = if (accent) AccentGold else TextPrimary, modifier = Modifier.size(16.dp))
    }
}

@Composable
internal fun TrackerToggleRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    leadingIconTint: Color = TextSecondary
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = leadingIconTint,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(label, fontSize = 13.5.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AmoledBlack,
                checkedTrackColor = AccentGold,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = Color.White.copy(alpha = 0.10f)
            )
        )
    }
}

internal fun formatSheetDate(ms: Long?): String {
    if (ms == null || ms <= 0L) return "Not set"
    return runCatching {
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
            .format(DateTimeFormatter.ofPattern("MMM d, yy", Locale.US))
    }.getOrDefault("Not set")
}
