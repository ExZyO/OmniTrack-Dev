package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.PresentationSettings
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.omnitrack.app.ui.components.FanficWebViewSheet
import com.omnitrack.app.ui.screens.detail.components.ChimanewStatusBottomSheet
import com.omnitrack.app.ui.screens.detail.components.DetailSeriesDialogs
import com.omnitrack.app.ui.screens.detail.components.MultiTrackerSheet
import com.omnitrack.app.ui.screens.detail.components.ScoreRatingSheet
import android.widget.Toast
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailSecondaryModalsHost(
    item: MediaItemEntity,
    uiState: DetailUiState,
    fanficAuxState: FanficDetailAuxState,
    presentationSettings: PresentationSettings,
    effectiveBanner: String?,
    backdropBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    visibleSeasons: List<com.omnitrack.app.data.model.MediaSeason>,
    isReadingType: Boolean,
    isLightNovelVolumeMode: Boolean,
    canCustomizeSeasons: Boolean,
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localEpubByVolumeNumber: Map<Int, com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    mergedEpisodeMeta: Map<Pair<Int, Int>, com.omnitrack.app.data.db.entity.EpisodeProgressEntity>,
    seasonMetaMap: Map<Int, com.omnitrack.app.data.db.entity.SeasonMetaEntity>,
    siblingSeasonEntities: Map<Int, MediaItemEntity>,
    seriesUiState: com.omnitrack.app.ui.screens.detail.components.DetailSeriesUiState,
    modalState: DetailModalState,
    viewModel: DetailViewModel,
    onLaunchVolumeEpubPicker: () -> Unit,
    onSearchInLibrary: (String) -> Unit,
    onSearchInDiscover: (String) -> Unit,
    onPushLibraryEntry: (MediaItemEntity) -> Unit
) {
    val context = LocalContext.current

    if (modalState.showVnPlaytimeDialog) {
        var hoursText by remember(item.id, item.playtimeHours) {
            mutableStateOf(String.format(java.util.Locale.US, "%.1f", item.playtimeHours))
        }
        AlertDialog(
            onDismissRequest = { modalState.showVnPlaytimeDialog = false },
            containerColor = AmoledBlack,
            title = { Text("Playtime (Hours)", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { next ->
                        if (next.length <= 7 && next.all { it.isDigit() || it == '.' }) {
                            hoursText = next
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = hoursText.toDoubleOrNull()
                    if (parsed != null) {
                        if (item.mediaType == MediaType.GAME) {
                            viewModel.setGamePlaytimeExact(parsed)
                        } else {
                            viewModel.setVnPlaytimeExact(parsed)
                        }
                    }
                    modalState.showVnPlaytimeDialog = false
                }) {
                    Text("Save", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { modalState.showVnPlaytimeDialog = false }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }

    if (modalState.showStatusPickerSheet) {
        ChimanewStatusBottomSheet(
            currentStatus = item.status,
            onStatusSelected = { newStatus ->
                viewModel.updateStatus(newStatus) { outcomes ->
                    val failed = outcomes.filter { !it.success }
                    if (failed.isNotEmpty()) {
                        val first = failed.first()
                        Toast.makeText(context, "Saved locally; ${first.trackerKey} sync: ${first.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = { modalState.showStatusPickerSheet = false },
            mediaType = item.mediaType,
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner
        )
    }

    if (modalState.showScoreRatingSheet) {
        ScoreRatingSheet(
            initialScore = item.userRating,
            onDismiss = { modalState.showScoreRatingSheet = false },
            onScoreConfirmed = { viewModel.updateRating(it) },
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner
        )
    }

    val promptWebView = fanficAuxState.webViewPrompt
    val activeWv = modalState.activeFanficWebView
    if (activeWv != null) {
        val (wvUrl, wvSite, wvChapter) = activeWv
        FanficWebViewSheet(
            initialUrl = wvUrl,
            initialSite = wvSite,
            showImportButton = true,
            chapterReadLabel = wvChapter?.let { "Mark Ch.${it.chapterNumber} Read" },
            onMarkChapterRead = wvChapter?.let { ch -> { viewModel.toggleFanficChapterRead(ch) } },
            onPageImported = { work ->
                viewModel.applyWebViewParsedFanfic(work)
                modalState.activeFanficWebView = null
            },
            onDismiss = { modalState.activeFanficWebView = null }
        )
    } else if (promptWebView != null) {
        FanficWebViewSheet(
            initialUrl = promptWebView.second,
            initialSite = promptWebView.first,
            helperBanner = "Complete browser sign-in or site verification, then tap Import Page",
            showImportButton = true,
            onPageImported = { work -> viewModel.applyWebViewParsedFanfic(work) },
            onDismiss = { viewModel.dismissFanficWebViewPrompt() }
        )
    }

    if (modalState.chimanewDuplicateCopies.isNotEmpty()) {
        com.omnitrack.app.ui.screens.detail.components.ChimanewSourcePickerSheet(
            mangaTitle = item.title,
            copies = modalState.chimanewDuplicateCopies,
            currentRememberedMangaId = item.chimanewMangaId,
            onPickCopy = { copy, rememberChoice ->
                modalState.chimanewDuplicateCopies = emptyList()
                if (rememberChoice && copy.chimanewMangaId > 0L) {
                    viewModel.rememberChimanewMangaId(copy.chimanewMangaId)
                } else if (!rememberChoice && item.chimanewMangaId != null) {
                    viewModel.clearRememberedChimanewMangaId()
                }
                val ok = ExternalAppLauncher.launchChimanewMangaId(
                    context = context,
                    mangaId = copy.chimanewMangaId,
                    fallbackTitle = copy.title.ifBlank { item.title },
                    mediaId = item.id
                )
                if (!ok) {
                    Toast.makeText(context, "Could not open Chimanew", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { modalState.chimanewDuplicateCopies = emptyList() }
        )
    }

    modalState.linkEpubTargetVolume?.let { targetVol ->
        val currentlyLinked = localEpubByVolumeNumber[targetVol]
        ModalBottomSheet(
            modifier = Modifier.safeSheetInsets(),
            onDismissRequest = { modalState.linkEpubTargetVolume = null },
            containerColor = AmoledBlack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Link EPUB to Volume $targetVol",
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                if (localEpubFiles.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        localEpubFiles.forEach { epub ->
                            val isAssignedHere = currentlyLinked?.uri == epub.uri
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isAssignedHere) AccentGold.copy(alpha = 0.16f) else DarkSurfaceElevated)
                                    .border(
                                        width = if (isAssignedHere) 1.dp else 0.5.dp,
                                        color = if (isAssignedHere) AccentGold else GlassBorder,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        viewModel.assignLocalEpubToVolume(epub.uri, targetVol)
                                        modalState.linkEpubTargetVolume = null
                                        Toast.makeText(context, "Linked to Volume $targetVol", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = epub.volumeLabel?.takeIf { it.isNotBlank() } ?: epub.displayTitle,
                                        color = if (isAssignedHere) AccentGold else TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = epub.fileName,
                                        color = TextMuted,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isAssignedHere) {
                                    Icon(imageVector = Icons.Default.Check, contentDescription = "Linked", tint = AccentGold, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = "No local EPUB files attached to this entry yet.",
                        color = TextMuted,
                        fontSize = 12.5.sp
                    )
                }
                if (currentlyLinked != null && currentlyLinked.volumeNumber == targetVol) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = {
                            viewModel.assignLocalEpubToVolume(currentlyLinked.uri, null)
                            modalState.linkEpubTargetVolume = null
                            Toast.makeText(context, "Unlinked EPUB from Volume $targetVol", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Unlink from Volume $targetVol", color = TextPrimary, fontSize = 13.sp)
                    }
                }
                Button(
                    onClick = onLaunchVolumeEpubPicker,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = AmoledBlack),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("+ Pick EPUB File from Device", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                }
            }
        }
    }

    if (modalState.showLinkOnlineMetadataSheet) {
        val hasOnlineMeta = hasAnyOnlineMetadataId(item)
        val useCustomMatchMode = modalState.isCustomEntryMatchMode || item.isCustomEntry
        val initialScope = if (useCustomMatchMode) defaultOnlineMatchScopeFor(item.mediaType) else "ALL"
        val scopeTabs = if (useCustomMatchMode) buildOnlineMatchScopeTabsFor(item.mediaType) else listOf(
            "ALL" to "All",
            "LN" to "Light Novel",
            "WN" to "Web Novel",
            "BOOK" to "Book"
        )
        com.omnitrack.app.ui.screens.detail.components.LinkOnlineMetadataSheet(
            initialQuery = item.title,
            sheetTitle = if (useCustomMatchMode) "Match & Enrich Online" else "Link Online Metadata",
            initialScope = initialScope,
            scopeTabs = scopeTabs,
            hasOnlineMetadata = hasOnlineMeta,
            onUnlinkOnlineMetadata = if (hasOnlineMeta) {
                {
                    modalState.showLinkOnlineMetadataSheet = false
                    modalState.isCustomEntryMatchMode = false
                    viewModel.unlinkOnlineMetadataFromLocalEpub {
                        Toast.makeText(context, "Unlinked online metadata", Toast.LENGTH_SHORT).show()
                    }
                }
            } else null,
            onSearch = { q, sc, onPartial -> viewModel.searchOnlineMetadataForLocalEpub(q, sc, onPartial) },
            onSelect = { selected ->
                modalState.showLinkOnlineMetadataSheet = false
                if (item.isCustomEntry) {
                    modalState.pendingOnlineMatchResult = selected
                } else {
                    modalState.isCustomEntryMatchMode = false
                    viewModel.applyOnlineMetadataToLocalEntry(selected) {
                        Toast.makeText(context, "Linked metadata: ${selected.title}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDismiss = {
                modalState.showLinkOnlineMetadataSheet = false
                modalState.isCustomEntryMatchMode = false
            }
        )
    }

    modalState.pendingOnlineMatchResult?.let { matched ->
        val matchDetailLine = listOfNotNull(
            if (matched.isOneShot) "One-shot" else matched.mediaType.displayName,
            matched.sourceProvider.takeIf { it.isNotBlank() },
            matched.releaseYear?.takeIf { it.isNotBlank() },
            matched.totalProgress?.toInt()?.takeIf { it > 0 }?.let { total ->
                when (matched.mediaType) {
                    com.omnitrack.app.data.model.MediaType.MANGA -> "$total ch"
                    com.omnitrack.app.data.model.MediaType.ANIME,
                    com.omnitrack.app.data.model.MediaType.SHOW -> "$total ep"
                    com.omnitrack.app.data.model.MediaType.BOOK -> "$total pg"
                    else -> "$total"
                }
            }
        ).joinToString(" \u00B7 ")
        AlertDialog(
            onDismissRequest = {
                modalState.pendingOnlineMatchResult = null
                modalState.isCustomEntryMatchMode = false
            },
            containerColor = Color(0xFF141414),
            shape = RoundedCornerShape(8.dp),
            title = {
                Text(
                    text = "Keep Your Custom Details?",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Matched: ${matched.title}" +
                        (if (matchDetailLine.isNotBlank()) " ($matchDetailLine)" else "") +
                        "\n\nChoose whether to keep the details you entered (title, total chapters/episodes, synopsis, cover) or replace them with the online source. Online extras (reviews, characters, trailers, related titles) will stay loaded even after reopening the app.",
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        modalState.pendingOnlineMatchResult = null
                        modalState.isCustomEntryMatchMode = false
                        viewModel.applyOnlineMatchToCustomEntry(
                            result = matched,
                            keepCustomDetails = true
                        ) {
                            Toast.makeText(context, "Matched (kept your details): ${matched.title}", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Keep My Details", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            modalState.pendingOnlineMatchResult = null
                            modalState.isCustomEntryMatchMode = false
                        }
                    ) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.6f))
                    }
                    TextButton(
                        onClick = {
                            modalState.pendingOnlineMatchResult = null
                            modalState.isCustomEntryMatchMode = false
                            viewModel.applyOnlineMatchToCustomEntry(
                                result = matched,
                                keepCustomDetails = false
                            ) {
                                Toast.makeText(context, "Matched (using online details): ${matched.title}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Text("Use Online", color = Color.White.copy(alpha = 0.88f), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        )
    }

    val pendingTrackerCover by viewModel.pendingTrackerCoverUrl.collectAsState()
    if (!pendingTrackerCover.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingTrackerCover() },
            containerColor = Color(0xFF141414),
            shape = RoundedCornerShape(8.dp),
            title = {
                Text(
                    text = "Update Cover Art?",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Your bound tracker has a cover image for this book. Keep your current cover or switch to the online cover?",
                    color = Color.White.copy(alpha = 0.82f),
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.acceptPendingTrackerCover() }) {
                    Text("Use Online Cover", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPendingTrackerCover() }) {
                    Text("Keep Current", color = Color.White.copy(alpha = 0.7f))
                }
            }
        )
    }

    if (modalState.showMultiTrackerSheet) {
        MultiTrackerSheet(
            item = item,
            onDismiss = { modalState.showMultiTrackerSheet = false },
            onUpdateItem = { updatedItem -> viewModel.onManualTrackerBound(updatedItem) },
            onDeleteLocalEntry = {
                modalState.showMultiTrackerSheet = false
                viewModel.removeFromLibraryKeepingPreview()
            },
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner,
            onPullFromTracker = { trackerKey, overrideItem, cb -> viewModel.pullFromTracker(trackerKey, overrideItem, cb) },
            onPushToTracker = { overrideItem, trackerKey, selectedKeys, cb -> viewModel.pushToTracker(overrideItem, trackerKey, selectedKeys, cb) },
            onDeleteFromRemote = { trackerKey, alsoDeleteLocal, unlinkedItem, cb ->
                viewModel.deleteFromRemoteTracker(trackerKey, alsoDeleteLocal, unlinkedItem) { outcome, removedLocal ->
                    cb(outcome, removedLocal)
                    if (removedLocal) {
                        modalState.showMultiTrackerSheet = false
                    }
                }
            },
            onUnbindAllTrackers = {
                viewModel.unbindAllTrackers {
                    android.widget.Toast.makeText(context, "Unbound all trackers for this entry", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (modalState.showTitleActionSheet) {
        ModalBottomSheet(
            modifier = Modifier.safeSheetInsets(),
            onDismissRequest = { modalState.showTitleActionSheet = false },
            containerColor = AmoledBlack,
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 10.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.2f))
                )
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            modalState.showTitleActionSheet = false
                            onSearchInLibrary(item.title)
                        }
                        .padding(vertical = 13.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.VideoLibrary, contentDescription = null, tint = AccentGold, modifier = Modifier.size(22.dp))
                    Column {
                        Text(text = "Library Search", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = "Filter your Library for this title", color = TextSecondary, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            modalState.showTitleActionSheet = false
                            onSearchInDiscover(item.title)
                        }
                        .padding(vertical = 13.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = AccentGold, modifier = Modifier.size(22.dp))
                    Column {
                        Text(text = "Global Search", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = "Search across all Discover sources", color = TextSecondary, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.6.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Title", item.title))
                            Toast.makeText(context, "Copied title to clipboard", Toast.LENGTH_SHORT).show()
                            modalState.showTitleActionSheet = false
                        }
                        .padding(vertical = 13.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null, tint = AccentGold, modifier = Modifier.size(22.dp))
                    Column {
                        Text(text = "Copy to Clipboard", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(text = "Copy full title text", color = TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    DetailSeriesDialogs(
        seriesState = seriesUiState,
        seasons = visibleSeasons,
        episodes = uiState.realEpisodes,
        episodesBySeason = uiState.episodesBySeason,
        watchedEpisodes = uiState.watchedEpisodes,
        selectedSeasonNumber = uiState.selectedSeasonNumber,
        isFillerSkipEnabled = uiState.isFillerSkipEnabled,
        isMangaMode = isReadingType,
        isLightNovelVolumeMode = isLightNovelVolumeMode,
        maxTotalProgress = item.totalProgress?.toInt(),
        currentTotalProgress = item.currentProgress.toInt(),
        onToggleEpisodeWatched = { viewModel.toggleEpisodeWatched(it) },
        onToggleSingleEpisodeWatched = { viewModel.toggleSingleEpisodeWatched(it) },
        onMarkPreviousWatched = { viewModel.markPreviousEpisodesWatched(it) },
        onToggleSeasonWatched = { viewModel.toggleSeasonWatched(it) },
        onMarkPreviousSeasonsWatched = { seasonNum ->
            viewModel.markPreviousSeasonsWatched(seasonNum, visibleSeasons.map { it.seasonNumber })
        },
        onMarkWatchedChoice = { ep, markFillers -> viewModel.markWatchedUpToWithFillerChoice(ep, markFillers) },
        onJumpToProgress = if (isReadingType) {
            { target -> viewModel.jumpToChapterOrVolume(target) }
        } else null,
        seasonMetaMap = seasonMetaMap,
        onSaveSeasonMeta = { seasonNum, rating, note -> viewModel.saveSeasonMeta(seasonNum, rating, note) },
        siblingSeasonEntities = siblingSeasonEntities,
        currentMediaId = item.id,
        onOpenLinkedSeasonEntry = onPushLibraryEntry,
        onOpenManageSeasons = if (canCustomizeSeasons) {
            { modalState.showManageSeasonsSheet = true }
        } else null
    )
}

