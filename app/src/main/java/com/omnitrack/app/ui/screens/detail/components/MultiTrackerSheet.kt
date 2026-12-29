package com.omnitrack.app.ui.screens.detail.components

import com.omnitrack.app.ui.components.safeSheetInsets

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.data.sync.TrackerMetadataCodec
import com.omnitrack.app.data.sync.TrackerSyncOutcome
import com.omnitrack.app.data.sync.TrackerTokens
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

data class TrackerDef(
    val key: String,
    val name: String,
    val boundId: String?,
    val scoreFormat: String,
    val noteCap: Int,
    val supportsStatusLock: Boolean,
    val supportsPush: Boolean,
    val isSignedIn: Boolean,
    val browserUrlTemplate: ((String) -> String)? = null,
    val onUpdateBoundId: (String?) -> MediaItemEntity
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiTrackerSheet(
    item: MediaItemEntity,
    onDismiss: () -> Unit,
    onUpdateItem: (MediaItemEntity) -> Unit,
    onDeleteLocalEntry: () -> Unit = {},
    presentationSettings: PresentationSettings? = null,
    backdropBitmap: ImageBitmap? = null,
    backdropTargetUrl: String? = null,
    onPullFromTracker: ((String, MediaItemEntity, (MediaItemEntity?, TrackerSyncOutcome) -> Unit) -> Unit)? = null,
    onPushToTracker: ((MediaItemEntity, String?, Set<String>?, (List<TrackerSyncOutcome>) -> Unit) -> Unit)? = null,
    onDeleteFromRemote: ((String, Boolean, MediaItemEntity, (TrackerSyncOutcome, Boolean) -> Unit) -> Unit)? = null,
    onUnbindAllTrackers: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val app = context.applicationContext as OmniTrackApplication
    val tokenManager = app.trackerTokenManager
    val syncEngine = app.trackerSyncEngine
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val tokens by tokenManager.tokens.collectAsState(initial = TrackerTokens())
    val mdblistApiKey by app.preferenceManager.mdblistApiKey.collectAsState(initial = "")
    val mdblistTrackerEnabled by app.preferenceManager.mdblistTrackerEnabled.collectAsState(initial = false)
    val unboundMap by app.preferenceManager.unboundTrackerKeys.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedUnboundTrackerKeys
    )
    var localItem by remember(item.id, item.lastUpdated, item.matchedTrackerMetaJson) { mutableStateOf(item) }
    LaunchedEffect(item) { localItem = item }

    var showAllTrackers by remember { mutableStateOf(false) }
    var isSyncingAll by remember { mutableStateOf(false) }
    var isRefreshingMeta by remember { mutableStateOf(false) }
    var syncStatusBanner by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var rebindTargetTracker by remember { mutableStateOf<TrackerDef?>(null) }
    var deleteDialogTracker by remember { mutableStateOf<TrackerDef?>(null) }
    var pullPromptAfterBind by remember { mutableStateOf<String?>(null) }
    var datePickTarget by remember { mutableStateOf<String?>(null) }
    var showExactProgressDialog by remember { mutableStateOf(false) }
    var showUnbindAllConfirm by remember { mutableStateOf(false) }

    val matchedSnapshots = remember(localItem.matchedTrackerMetaJson) {
        TrackerMetadataCodec.decodeMatchedSnapshots(localItem.matchedTrackerMetaJson)
    }
    val overridesMap = remember(localItem.trackerOverridesJson) {
        TrackerMetadataCodec.decodeOverrides(localItem.trackerOverridesJson)
    }

    val primaryKeys = remember(localItem.mediaType, localItem.anilistId, localItem.malId) {
        val isAnimeMovie = localItem.mediaType == MediaType.MOVIE &&
            (localItem.anilistId != null || localItem.malId != null || localItem.synopsis?.contains("anime", true) == true)
        when {
            isAnimeMovie -> listOf("ANILIST", "MAL", "SIMKL", "BANGUMI", "TRAKT", "MDBLIST", "TMDB")
            localItem.mediaType == MediaType.ANIME -> listOf("ANILIST", "MAL", "BANGUMI", "SIMKL", "TRAKT", "MDBLIST", "TMDB")
            localItem.mediaType == MediaType.MANGA -> listOf("ANILIST", "MAL", "BANGUMI", "COMICK")
            localItem.mediaType == MediaType.NOVEL -> listOf("ANILIST", "MAL", "BANGUMI", "HARDCOVER", "COMICK")
            localItem.mediaType == MediaType.BOOK -> listOf("HARDCOVER")
            localItem.mediaType == MediaType.COMIC -> listOf("HARDCOVER")
            localItem.mediaType == MediaType.SHOW || localItem.mediaType == MediaType.MOVIE -> listOf("TRAKT", "SIMKL", "MDBLIST", "TMDB")
            localItem.mediaType == MediaType.GAME -> listOf("STEAM", "IGDB")
            localItem.mediaType == MediaType.VISUAL_NOVEL -> listOf("VNDB", "BANGUMI")
            else -> listOf("ANILIST", "MAL", "SIMKL", "TRAKT", "MDBLIST", "TMDB")
        }
    }

    val allOrderedKeys = remember(primaryKeys) {
        val everything = listOf("ANILIST", "MAL", "BANGUMI", "SIMKL", "TRAKT", "MDBLIST", "TMDB", "HARDCOVER", "VNDB", "COMICK", "STEAM", "IGDB")
        (primaryKeys + everything).distinct()
    }

    fun buildTrackerDef(key: String, src: MediaItemEntity): TrackerDef = when (key) {
        "ANILIST" -> TrackerDef(
            key = "ANILIST",
            name = "AniList",
            boundId = src.anilistId?.toString(),
            scoreFormat = "100-Point",
            noteCap = 2000,
            supportsStatusLock = true,
            supportsPush = true,
            isSignedIn = !tokens.anilistToken.isNullOrBlank(),
            browserUrlTemplate = { id ->
                val seg = if (src.mediaType == MediaType.MANGA || src.mediaType == MediaType.NOVEL || src.mediaType == MediaType.COMIC) "manga" else "anime"
                "https://anilist.co/$seg/$id"
            },
            onUpdateBoundId = { id -> src.copy(anilistId = id?.toLongOrNull()) }
        )
        "MAL" -> TrackerDef(
            key = "MAL",
            name = "MyAnimeList",
            boundId = src.malId?.toString(),
            scoreFormat = "10-Point Int",
            noteCap = 1000,
            supportsStatusLock = true,
            supportsPush = true,
            isSignedIn = !tokens.malToken.isNullOrBlank(),
            browserUrlTemplate = { id ->
                val seg = if (src.mediaType == MediaType.MANGA || src.mediaType == MediaType.NOVEL) "manga" else "anime"
                "https://myanimelist.net/$seg/$id"
            },
            onUpdateBoundId = { id -> src.copy(malId = id?.toLongOrNull()) }
        )
        "BANGUMI" -> TrackerDef(
            key = "BANGUMI",
            name = "Bangumi",
            boundId = src.bangumiId?.toString(),
            scoreFormat = "10-Point Int",
            noteCap = 380,
            supportsStatusLock = true,
            supportsPush = true,
            isSignedIn = !tokens.bangumiToken.isNullOrBlank(),
            browserUrlTemplate = { id -> "https://bgm.tv/subject/$id" },
            onUpdateBoundId = { id -> src.copy(bangumiId = id?.toLongOrNull()) }
        )
        "SIMKL" -> TrackerDef(
            key = "SIMKL",
            name = "SIMKL",
            boundId = src.simklId?.toString(),
            scoreFormat = "10-Point Int",
            noteCap = 140,
            supportsStatusLock = true,
            supportsPush = true,
            isSignedIn = !tokens.simklToken.isNullOrBlank(),
            browserUrlTemplate = { id ->
                val seg = when (src.mediaType) {
                    MediaType.MOVIE -> "movies"
                    MediaType.ANIME -> "anime"
                    else -> "tv"
                }
                "https://simkl.com/$seg/$id"
            },
            onUpdateBoundId = { id -> src.copy(simklId = id?.toLongOrNull()) }
        )
        "TRAKT" -> TrackerDef(
            key = "TRAKT",
            name = "Trakt",
            boundId = src.traktId?.toString(),
            scoreFormat = "10-Point Int",
            noteCap = 0,
            supportsStatusLock = true,
            supportsPush = true,
            isSignedIn = !tokens.traktToken.isNullOrBlank(),
            browserUrlTemplate = { id ->
                val t = if (src.mediaType == MediaType.MOVIE) "movie" else "show"
                "https://trakt.tv/search/trakt/$id?id_type=$t"
            },
            onUpdateBoundId = { id -> src.copy(traktId = id?.toLongOrNull()) }
        )
        "MDBLIST" -> TrackerDef(
            key = "MDBLIST",
            name = "MDBList",
            boundId = src.imdbId?.takeIf { it.isNotBlank() } ?: src.tmdbId?.toString(),
            scoreFormat = "10-Point Int",
            noteCap = 0,
            supportsStatusLock = false,
            supportsPush = true,
            isSignedIn = !tokens.mdblistToken.isNullOrBlank() || (mdblistTrackerEnabled && mdblistApiKey.isNotBlank()),
            browserUrlTemplate = { id ->
                val seg = if (src.mediaType == MediaType.MOVIE) "movie" else "show"
                "https://mdblist.com/$seg/$id"
            },
            onUpdateBoundId = { id ->
                val clean = id?.trim()
                when {
                    clean.isNullOrBlank() -> src
                    clean.startsWith("tt", ignoreCase = true) -> src.copy(imdbId = clean)
                    else -> src.copy(tmdbId = clean.toLongOrNull() ?: src.tmdbId)
                }
            }
        )
        "TMDB" -> TrackerDef(
            key = "TMDB",
            name = "TMDb",
            boundId = src.tmdbId?.toString(),
            scoreFormat = "Half-Star (0.5..10)",
            noteCap = 0,
            supportsStatusLock = false,
            supportsPush = true,
            isSignedIn = !tokens.tmdbToken.isNullOrBlank(),
            browserUrlTemplate = { id ->
                val seg = if (src.mediaType == MediaType.MOVIE) "movie" else "tv"
                "https://www.themoviedb.org/$seg/$id"
            },
            onUpdateBoundId = { id ->
                val clean = id?.trim()
                if (clean.isNullOrBlank()) src else src.copy(tmdbId = clean.toLongOrNull() ?: src.tmdbId)
            }
        )
        "HARDCOVER" -> TrackerDef(
            key = "HARDCOVER",
            name = "Hardcover",
            boundId = src.hardcoverId,
            scoreFormat = "5-Star (0.5 Step)",
            noteCap = 0,
            supportsStatusLock = false,
            supportsPush = true,
            isSignedIn = !tokens.hardcoverToken.isNullOrBlank(),
            browserUrlTemplate = { id ->
                if (id.trim().toIntOrNull() == null) "https://hardcover.app/books/${id.trim()}"
                else "https://hardcover.app/search?q=${Uri.encode(src.title)}"
            },
            onUpdateBoundId = { id -> src.copy(hardcoverId = id) }
        )
        "VNDB" -> TrackerDef(
            key = "VNDB",
            name = "VNDB",
            boundId = src.vndbId,
            scoreFormat = "100-Point (1.0..10)",
            noteCap = 2000,
            supportsStatusLock = false,
            supportsPush = true,
            isSignedIn = !tokens.vndbToken.isNullOrBlank(),
            browserUrlTemplate = { id -> "https://vndb.org/$id" },
            onUpdateBoundId = { id -> src.copy(vndbId = id) }
        )
        "COMICK" -> TrackerDef(
            key = "COMICK",
            name = "Comick",
            boundId = src.comickId,
            scoreFormat = "Chapters",
            noteCap = 0,
            supportsStatusLock = true,
            supportsPush = false,
            isSignedIn = !tokens.comickToken.isNullOrBlank(),
            browserUrlTemplate = { id -> "https://comick.io/comic/$id" },
            onUpdateBoundId = { id -> src.copy(comickId = id) }
        )
        "STEAM" -> TrackerDef(
            key = "STEAM",
            name = "Steam",
            boundId = src.steamAppId?.toString(),
            scoreFormat = "Playtime & Achievements",
            noteCap = 0,
            supportsStatusLock = false,
            supportsPush = false,
            isSignedIn = !tokens.steamApiKey.isNullOrBlank() && !tokens.steamId64.isNullOrBlank(),
            browserUrlTemplate = { id -> "https://store.steampowered.com/app/$id" },
            onUpdateBoundId = { id ->
                src.copy(
                    steamAppId = id?.toLongOrNull(),
                    platform = src.platform ?: if (id != null) "PC" else null
                )
            }
        )
        else -> TrackerDef(
            key = "IGDB",
            name = "IGDB",
            boundId = src.igdbId?.toString(),
            scoreFormat = "100-Point",
            noteCap = 0,
            supportsStatusLock = false,
            supportsPush = false,
            isSignedIn = com.omnitrack.app.data.preferences.PreferenceManager.cachedIgdbClientId.isNotBlank(),
            browserUrlTemplate = { _ -> "https://www.igdb.com/search?q=${Uri.encode(src.title)}" },
            onUpdateBoundId = { id -> src.copy(igdbId = id?.toLongOrNull()) }
        )
    }.let { def ->
        val suppressed = src.id > 0L && unboundMap[src.id]?.let { "*" in it || key.uppercase() in it } == true
        if (suppressed) def.copy(boundId = null) else def
    }

    val displayedKeys = remember(primaryKeys, allOrderedKeys, showAllTrackers, localItem, unboundMap) {
        if (showAllTrackers) {
            allOrderedKeys
        } else {
            val alsoBoundCross = allOrderedKeys.filter { key ->
                key !in primaryKeys && buildTrackerDef(key, localItem).boundId != null
            }
            (primaryKeys + alsoBoundCross).distinct()
        }
    }

    val trackers = remember(displayedKeys, localItem, tokens, unboundMap) {
        displayedKeys.map { buildTrackerDef(it, localItem) }
    }

    val allEligibleUniversalKeys = remember(localItem, tokens, unboundMap) {
        allOrderedKeys.map { buildTrackerDef(it, localItem) }
            .filter { it.boundId != null && it.isSignedIn && it.supportsPush }
            .map { it.key }
    }
    var universalTargetKeys by remember(item.id, allEligibleUniversalKeys) {
        mutableStateOf(allEligibleUniversalKeys.toSet())
    }
    var selectedTrackerKey by remember(item.id) { mutableStateOf("UNIVERSAL") }
    val isUniversalMode = selectedTrackerKey == "UNIVERSAL"
    val activeTracker = trackers.firstOrNull { it.key == selectedTrackerKey }
        ?: trackers.firstOrNull()
        ?: buildTrackerDef("ANILIST", localItem)

    // Live-refresh matched remote posters & diff snapshots for bound trackers
    LaunchedEffect(localItem.id, displayedKeys, localItem.anilistId, localItem.malId, localItem.hardcoverId, localItem.tmdbId, localItem.traktId, localItem.simklId, localItem.bangumiId, localItem.vndbId) {
        if (!com.omnitrack.app.data.preferences.PreferenceManager.cachedTrackerAutoPullEnabled) return@LaunchedEffect
        val boundKeys = displayedKeys.filter { buildTrackerDef(it, localItem).boundId != null }
        if (boundKeys.isEmpty()) return@LaunchedEffect
        val missingOrStale = boundKeys.filter { key ->
            val snap = matchedSnapshots[key]
            snap == null || (System.currentTimeMillis() - snap.lastSyncedMs) > 120_000L
        }
        if (missingOrStale.isNotEmpty() && !isRefreshingMeta) {
            isRefreshingMeta = true
            try {
                val fetchedPairs = coroutineScope {
                    missingOrStale.map { k ->
                        async {
                            runCatching { syncEngine.fetchMatchedTrackerSnapshot(k, localItem) }
                                .getOrNull()
                                ?.let { k to it }
                        }
                    }.awaitAll().filterNotNull()
                }
                if (fetchedPairs.isNotEmpty()) {
                    val updatedMap = matchedSnapshots.toMutableMap()
                    fetchedPairs.forEach { (k, snap) -> updatedMap[k] = snap }
                    val nextJson = TrackerMetadataCodec.encodeMatchedSnapshots(updatedMap)
                    val next = localItem.copy(matchedTrackerMetaJson = nextJson)
                    localItem = next
                    onUpdateItem(next)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            } finally {
                isRefreshingMeta = false
            }
        }
    }

    fun commitLocalUpdate(next: MediaItemEntity) {
        localItem = next
        onUpdateItem(next)
    }

    fun triggerPush(
        targetKey: String?,
        itemToPush: MediaItemEntity = localItem,
        selectedKeys: Set<String>? = if (targetKey == null) universalTargetKeys else null
    ) {
        if (isSyncingAll) return
        isSyncingAll = true
        val runner: (MediaItemEntity, String?, Set<String>?, (List<TrackerSyncOutcome>) -> Unit) -> Unit =
            onPushToTracker ?: { itm, k, filterKeys, cb ->
                scope.launch {
                    val res = syncEngine.pushItemToTrackers(itm, k, filterKeys)
                    cb(res)
                }
            }
        runner(itemToPush, targetKey, selectedKeys) { outcomes ->
            isSyncingAll = false
            val failed = outcomes.filter { !it.success }
            val ok = outcomes.filter { it.success }
            syncStatusBanner = if (failed.isEmpty()) {
                true to if (ok.size == 1) ok.first().message else "Synced ${ok.size} tracker(s): ${ok.joinToString(", ") { it.trackerKey }}"
            } else {
                false to failed.joinToString(" · ") { it.message }
            }
        }
    }

    fun triggerPull(targetKey: String) {
        if (isSyncingAll) return
        isSyncingAll = true
        val runner: (String, MediaItemEntity, (MediaItemEntity?, TrackerSyncOutcome) -> Unit) -> Unit =
            onPullFromTracker ?: { k, itm, cb ->
                scope.launch {
                    val (updated, out) = syncEngine.pullFromTracker(k, itm)
                    cb(updated, out)
                }
            }
        runner(targetKey, localItem) { updated, outcome ->
            isSyncingAll = false
            if (updated != null) localItem = updated
            syncStatusBanner = outcome.success to outcome.message
        }
    }

    val linkedCount = remember(trackers) { trackers.count { it.boundId != null } }

    ModalBottomSheet(

        modifier = Modifier.safeSheetInsets(),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false)
    ) {
        BackHandler {
            when {
                rebindTargetTracker != null -> rebindTargetTracker = null
                deleteDialogTracker != null -> deleteDialogTracker = null
                else -> onDismiss()
            }
        }

        DetailSheetBackdrop(
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = backdropTargetUrl,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                // Drag Pill
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f))
                    )
                }

                // 1. Borderless Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = localItem.title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$linkedCount Linked · ${if (localItem.autoStatusEnabled) "Auto-Sync On" else "Manual Sync"}",
                            fontSize = 11.5.sp,
                            color = AccentGold
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AccentGold)
                            .clickable(enabled = !isSyncingAll) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                triggerPush(null)
                            }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isSyncingAll) {
                            CircularProgressIndicator(
                                color = AmoledBlack,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(13.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Sync,
                                contentDescription = null,
                                tint = AmoledBlack,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (isSyncingAll) "Syncing" else "Sync All",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AmoledBlack
                        )
                    }
                }

                // Live Sync Outcome Banner
                AnimatedVisibility(visible = syncStatusBanner != null) {
                    syncStatusBanner?.let { (ok, msg) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (ok) AccentGold.copy(alpha = 0.14f)
                                    else Color(0xFFEF4444).copy(alpha = 0.18f)
                                )
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = msg,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ok) AccentGold else Color(0xFFFCA5A5),
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = TextSecondary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { syncStatusBanner = null }
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = pullPromptAfterBind != null) {
                    pullPromptAfterBind?.let { boundKey ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AccentGold.copy(alpha = 0.12f))
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Bound $boundKey! Pull remote progress & rating?",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentGold,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Skip",
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    modifier = Modifier.clickable { pullPromptAfterBind = null }
                                )
                                Text(
                                    text = "Pull Now",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentGold,
                                    modifier = Modifier.clickable {
                                        pullPromptAfterBind = null
                                        triggerPull(boundKey)
                                    }
                                )
                            }
                        }
                    }
                }

                // 2. Horizontal Matched-Artwork Switcher Strip (Universal first!)
                MultiTrackerSwitcherStrip(
                    localItem = localItem,
                    trackers = trackers,
                    activeTracker = activeTracker,
                    matchedSnapshots = matchedSnapshots,
                    isUniversalMode = isUniversalMode,
                    universalTargetKeys = universalTargetKeys,
                    showAllTrackers = showAllTrackers,
                    onSelectTracker = { selectedTrackerKey = it },
                    onToggleShowAll = { showAllTrackers = !showAllTrackers }
                )

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)

                // 3. Focused Borderless Tracker Studio
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(480.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val activeSnap = matchedSnapshots[activeTracker.key]

                    if (isUniversalMode) {
                        val readyTrackers = trackers.filter { it.boundId != null && it.isSignedIn && it.supportsPush }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "UNIVERSAL SYNC TARGETS (ADAPTS & PUSHES ALL AT ONCE)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextSecondary,
                                letterSpacing = 0.8.sp
                            )
                            if (readyTrackers.isEmpty()) {
                                val boundButSignedOut = trackers.filter { it.boundId != null && !it.isSignedIn && it.supportsPush }
                                Text(
                                    text = if (boundButSignedOut.isNotEmpty()) {
                                        "Sign in to ${boundButSignedOut.joinToString(", ") { it.name }} in Settings → Tracker Accounts to push, or tap any service tile above to link accounts."
                                    } else {
                                        "No connected trackers linked yet. Tap any tracker tile above (AniList, MAL, Trakt, Simkl, etc.) to bind it, then push everything together here."
                                    },
                                    fontSize = 12.5.sp,
                                    color = TextSecondary,
                                    lineHeight = 18.sp
                                )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    readyTrackers.forEach { trk ->
                                        val enabled = trk.key in universalTargetKeys
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (enabled) AccentGold.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f))
                                                .clickable {
                                                    universalTargetKeys = if (enabled) universalTargetKeys - trk.key else universalTargetKeys + trk.key
                                                }
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            com.omnitrack.app.ui.components.TrackerBrandLogo(
                                                serviceKey = trk.key,
                                                size = 16.dp,
                                                cornerRadius = 3.dp
                                            )
                                            Text(
                                                text = trk.name,
                                                fontSize = 12.sp,
                                                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium,
                                                color = if (enabled) AccentGold else TextSecondary
                                            )
                                            if (enabled) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Selected",
                                                    tint = AccentGold,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // 3a. Matched Remote Entry Showcase (with bigger 2:3 art & diff)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val rawHeroCover = if (activeTracker.boundId != null) {
                                localItem.customCoverPath?.takeIf { it.isNotBlank() }
                                    ?: activeSnap?.coverUrl?.takeIf { it.isNotBlank() }
                                    ?: localItem.coverUrl.takeIf { it.isNotBlank() }
                            } else {
                                activeSnap?.coverUrl?.takeIf { it.isNotBlank() }
                            }
                            val heroCoverModel = ArtworkModelResolver.toCoilModel(rawHeroCover)
                            Box(
                                modifier = Modifier
                                    .width(64.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (heroCoverModel != null) DarkSurfaceCard else Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) {
                                if (heroCoverModel != null) {
                                    AsyncImage(
                                        model = heroCoverModel,
                                        contentDescription = activeTracker.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    com.omnitrack.app.ui.components.TrackerBrandLogo(
                                        serviceKey = activeTracker.key,
                                        size = 20.dp,
                                        cornerRadius = 5.dp,
                                        innerPadding = 3.dp,
                                        showContainer = true,
                                        containerColor = AmoledBlack.copy(alpha = 0.85f),
                                        borderColor = Color.White.copy(alpha = 0.16f),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(4.dp)
                                    )
                                } else {
                                    com.omnitrack.app.ui.components.TrackerBrandLogo(
                                        serviceKey = activeTracker.key,
                                        size = 36.dp,
                                        cornerRadius = 7.dp
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = activeSnap?.title ?: if (activeTracker.boundId != null) localItem.title else "Not bound on ${activeTracker.name}",
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val metaLine = listOfNotNull(
                                    activeTracker.boundId?.let { "ID #$it" },
                                    activeSnap?.format,
                                    activeSnap?.year,
                                    if (!activeTracker.isSignedIn && activeTracker.supportsPush) "Signed Out" else null
                                ).joinToString(" · ")
                                if (metaLine.isNotBlank()) {
                                    Text(
                                        text = metaLine,
                                        fontSize = 11.5.sp,
                                        color = if (!activeTracker.isSignedIn && activeTracker.supportsPush) Color(0xFFFCA5A5) else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (activeSnap?.remoteProgress != null || activeSnap?.remoteStatus != null) {
                                    val rProg = activeSnap.remoteProgress?.toInt()?.toString() ?: "0"
                                    val rTot = activeSnap.remoteTotal?.toInt()?.let { "/$it" }.orEmpty()
                                    val rSt = activeSnap.remoteStatus?.labelFor(localItem.mediaType) ?: "Remote"
                                    Text(
                                        text = "Remote: $rSt · $rProg$rTot (Local ${localItem.currentProgress.toInt()})",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = AccentGold
                                    )
                                }
                            }
                        }

                        // 3b. Action Strip: Rebind · Pull · Push · Open in Browser (+ LOCG for Comics)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StudioActionPill(
                                icon = Icons.Default.Search,
                                label = if (activeTracker.boundId == null) "Search & Bind" else "Rebind",
                                accent = activeTracker.boundId == null,
                                onClick = { rebindTargetTracker = activeTracker }
                            )
                            if (activeTracker.boundId != null) {
                                StudioActionPill(
                                    icon = Icons.Default.CloudDownload,
                                    label = "Pull",
                                    onClick = { triggerPull(activeTracker.key) }
                                )
                                if (activeTracker.supportsPush) {
                                    StudioActionPill(
                                        icon = Icons.Default.CloudUpload,
                                        label = "Push",
                                        accent = true,
                                        onClick = { triggerPush(activeTracker.key) }
                                    )
                                }
                                activeTracker.browserUrlTemplate?.let { urlGen ->
                                    val boundId = activeTracker.boundId
                                    val trkKey = activeTracker.key
                                    StudioActionPill(
                                        icon = Icons.Default.OpenInBrowser,
                                        label = "Open ↗",
                                        onClick = {
                                            if (trkKey == "HARDCOVER" && boundId.trim().toIntOrNull() != null) {
                                                scope.launch {
                                                    val slug = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                        com.omnitrack.app.data.enrichment.HardcoverApiClient()
                                                            .fetchBookSlug(tokens.hardcoverToken.orEmpty(), boundId)
                                                    }
                                                    val targetUrl = if (!slug.isNullOrBlank()) {
                                                        "https://hardcover.app/books/$slug"
                                                    } else {
                                                        "https://hardcover.app/search?q=${Uri.encode(localItem.title)}"
                                                    }
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
                                                    }
                                                }
                                            } else {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlGen(boundId))))
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                            if (localItem.mediaType == MediaType.COMIC) {
                                StudioActionPill(
                                    icon = Icons.Default.OpenInBrowser,
                                    label = "League of Comic Geeks ↗",
                                    onClick = {
                                        val url = "https://leagueofcomicgeeks.com/search?keyword=${Uri.encode(localItem.title)}"
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)

                    // 3c & 3d. Status + Lock Status + Progress + Volumes + Split-Cour Offset
                    MultiTrackerStatusAndProgressSection(
                        localItem = localItem,
                        activeTracker = activeTracker,
                        isUniversalMode = isUniversalMode,
                        overridesMap = overridesMap,
                        commitLocalUpdate = { commitLocalUpdate(it) },
                        onOpenExactProgressDialog = { showExactProgressDialog = true }
                    )

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 1.dp)

                    // 3e, 3f & 3g. Rating + Dates & Rewatches + Personal Note
                    MultiTrackerRatingDatesNotesSection(
                        localItem = localItem,
                        activeTracker = activeTracker,
                        selectedTrackerKey = selectedTrackerKey,
                        isUniversalMode = isUniversalMode,
                        universalTargetKeys = universalTargetKeys,
                        overridesMap = overridesMap,
                        commitLocalUpdate = { commitLocalUpdate(it) },
                        onOpenDatePicker = { datePickTarget = it }
                    )

                    if (isUniversalMode) {
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                triggerPush(targetKey = null, itemToPush = localItem, selectedKeys = universalTargetKeys)
                            },
                            enabled = !isSyncingAll && universalTargetKeys.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentGold,
                                contentColor = AmoledBlack,
                                disabledContainerColor = Color.White.copy(alpha = 0.08f),
                                disabledContentColor = TextSecondary
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (universalTargetKeys.isEmpty()) "No Linked & Signed-In Trackers Selected"
                                else "Save & Sync All Connected (${universalTargetKeys.size})",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                        if (onUnbindAllTrackers != null) {
                            OutlinedButton(
                                onClick = { showUnbindAllConfirm = true },
                                border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Unbind All Trackers",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    // 3h & 3i. Native Tracker Extras & Danger Footer
                    MultiTrackerExtrasAndDangerSection(
                        localItem = localItem,
                        activeTracker = activeTracker,
                        isUniversalMode = isUniversalMode,
                        matchedSnapshots = matchedSnapshots,
                        commitLocalUpdate = { commitLocalUpdate(it) },
                        onMarkTrackerUnbound = { key ->
                            scope.launch {
                                app.preferenceManager.markTrackerUnbound(localItem.id, key)
                                runCatching { app.repository.deletePendingSyncTasksFor(localItem.id, key) }
                            }
                        },
                        onSyncStatusBanner = { syncStatusBanner = it },
                        onRequestDeleteDialog = { deleteDialogTracker = it }
                    )
                }
            }
        }
    }

    // Native Per-Tracker Rebind Sheet
    if (showUnbindAllConfirm && onUnbindAllTrackers != null) {
        AlertDialog(
            onDismissRequest = { showUnbindAllConfirm = false },
            containerColor = DarkSurfaceElevated,
            title = { Text("Unbind All Trackers?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Remove all linked tracker IDs from this entry? Your local progress, rating, notes, and files will stay untouched.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showUnbindAllConfirm = false
                    onUnbindAllTrackers()
                    syncStatusBanner = true to "Unbound all trackers for this entry"
                }) {
                    Text("Unbind All", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnbindAllConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    rebindTargetTracker?.let { trk ->
        SearchAndRebindBottomSheet(
            tracker = trk,
            initialQuery = localItem.title,
            mediaType = localItem.mediaType,
            syncEngine = syncEngine,
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = backdropTargetUrl,
            onBound = { snap ->
                val withId = trk.onUpdateBoundId(snap.remoteId)
                val nextSnaps = TrackerMetadataCodec.decodeMatchedSnapshots(withId.matchedTrackerMetaJson).toMutableMap()
                nextSnaps[trk.key] = snap
                val updated = withId.copy(matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(nextSnaps))
                scope.launch { app.preferenceManager.markTrackerManuallyBound(localItem.id, trk.key) }
                commitLocalUpdate(updated)
                rebindTargetTracker = null
                pullPromptAfterBind = trk.key
            },
            onDismiss = { rebindTargetTracker = null }
        )
    }

    // 1-Tap Confirmation Dialog: Remove from <Tracker> Only OR Remove & Delete Local Entry
    deleteDialogTracker?.let { trk ->
        AlertDialog(
            onDismissRequest = { deleteDialogTracker = null },
            containerColor = AmoledBlack,
            title = {
                Text("Delete from ${trk.name}?", color = TextPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    text = "Choose whether to remove this entry only from your ${trk.name} account, or delete both the remote entry and your local OmniTrack entry.",
                    color = TextSecondary,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            deleteDialogTracker = null
                            scope.launch {
                                app.preferenceManager.markTrackerUnbound(localItem.id, trk.key)
                                runCatching { app.repository.deletePendingSyncTasksFor(localItem.id, trk.key) }
                            }
                            val unlinked = trk.onUpdateBoundId(null)
                            val nextSnaps = matchedSnapshots.toMutableMap().apply { remove(trk.key) }
                            val cleaned = unlinked.copy(matchedTrackerMetaJson = TrackerMetadataCodec.encodeMatchedSnapshots(nextSnaps))
                            val runner: (String, Boolean, MediaItemEntity, (TrackerSyncOutcome, Boolean) -> Unit) -> Unit =
                                onDeleteFromRemote ?: { k, alsoLocal, u, cb ->
                                    scope.launch {
                                        val out = syncEngine.deleteRemoteEntry(k, localItem)
                                        if (!alsoLocal) commitLocalUpdate(u)
                                        cb(out, alsoLocal && out.success)
                                    }
                                }
                            runner(trk.key, false, cleaned) { out, _ ->
                                if (out.success) localItem = cleaned
                                syncStatusBanner = out.success to out.message
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444).copy(alpha = 0.22f), contentColor = Color(0xFFFCA5A5)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                    ) {
                        Text(
                            text = "Remove from ${trk.name} Only",
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                    Button(
                        onClick = {
                            deleteDialogTracker = null
                            scope.launch {
                                app.preferenceManager.markTrackerUnbound(localItem.id, trk.key)
                                runCatching { app.repository.deletePendingSyncTasksFor(localItem.id, trk.key) }
                            }
                            val unlinked = trk.onUpdateBoundId(null)
                            val runner: (String, Boolean, MediaItemEntity, (TrackerSyncOutcome, Boolean) -> Unit) -> Unit =
                                onDeleteFromRemote ?: { k, alsoLocal, u, cb ->
                                    scope.launch {
                                        val out = syncEngine.deleteRemoteEntry(k, localItem)
                                        cb(out, alsoLocal && out.success)
                                    }
                                }
                            runner(trk.key, true, unlinked) { out, deletedLocal ->
                                if (deletedLocal) {
                                    onDeleteLocalEntry()
                                    onDismiss()
                                } else {
                                    syncStatusBanner = out.success to out.message
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                    ) {
                        Text(
                            text = "Remove from ${trk.name} & Library",
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                    Button(
                        onClick = { deleteDialogTracker = null },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.08f), contentColor = TextSecondary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                    ) {
                        Text(
                            text = "Cancel",
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            },
            dismissButton = null
        )
    }

    // Start / Finish Date Picker
    datePickTarget?.let { target ->
        val initMs = if (target == "START") localItem.startedAtMs else localItem.finishedAtMs
        val state = rememberDatePickerState(initialSelectedDateMillis = initMs ?: System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { datePickTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = state.selectedDateMillis
                    commitLocalUpdate(
                        if (target == "START") localItem.copy(startedAtMs = chosen) else localItem.copy(finishedAtMs = chosen)
                    )
                    datePickTarget = null
                }) {
                    Text("Set Date", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    commitLocalUpdate(
                        if (target == "START") localItem.copy(startedAtMs = null) else localItem.copy(finishedAtMs = null)
                    )
                    datePickTarget = null
                }) {
                    Text("Clear", color = TextSecondary)
                }
            }
        ) {
            DatePicker(state = state)
        }
    }

    if (showExactProgressDialog) {
        val isDecimalHours = localItem.mediaType == MediaType.VISUAL_NOVEL || localItem.mediaType == MediaType.GAME
        val initialNum = if (isDecimalHours) maxOf(localItem.playtimeHours, localItem.currentProgress) else localItem.currentProgress
        var exactInput by remember(showExactProgressDialog) {
            mutableStateOf(
                if (isDecimalHours) String.format(Locale.US, "%.1f", initialNum)
                else initialNum.toInt().toString()
            )
        }
        AlertDialog(
            onDismissRequest = { showExactProgressDialog = false },
            containerColor = AmoledBlack,
            title = {
                Text(
                    text = "Set ${localItem.mediaType.unitLabel}",
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                OutlinedTextField(
                    value = exactInput,
                    onValueChange = { exactInput = it },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (isDecimalHours) KeyboardType.Decimal else KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    label = { Text(localItem.mediaType.unitLabel, fontSize = 12.sp) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentGold,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentGold
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = exactInput.trim().toDoubleOrNull()
                        if (parsed != null) {
                            val clampedMin = parsed.coerceAtLeast(0.0)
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
                        showExactProgressDialog = false
                    }
                ) {
                    Text("Apply", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExactProgressDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}
