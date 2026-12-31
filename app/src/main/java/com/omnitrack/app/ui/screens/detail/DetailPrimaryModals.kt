package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.ui.components.safeSheetInsets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.artwork.LosslessCoverMapper
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DetailsPagePresentation
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PresentationSettings
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.omnitrack.app.ui.components.AddToLibraryOrganizeSheet
import com.omnitrack.app.ui.components.ArtworkPickerBottomSheet
import com.omnitrack.app.ui.screens.detail.components.AuthorActionBottomSheet
import com.omnitrack.app.ui.components.CustomEntryEditorSheet
import com.omnitrack.app.ui.screens.detail.components.ChimanewProgressBottomSheet
import com.omnitrack.app.ui.screens.detail.components.collectRatingBadgesForEntry
import com.omnitrack.app.ui.screens.detail.components.ratingSourceDisplayName
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.DarkSurface
import com.omnitrack.app.ui.theme.DarkSurfaceCard
import com.omnitrack.app.ui.theme.DarkSurfaceElevated
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailPrimaryModalsHost(
    item: MediaItemEntity,
    uiState: DetailUiState,
    presentationSettings: PresentationSettings,
    effectiveBanner: String?,
    losslessCover: String,
    backdropBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    entryRatingKey: String,
    hiddenRatingSources: Set<String>,
    allCategories: List<CategoryEntity>,
    allLibrarySummaries: List<com.omnitrack.app.data.db.dto.MediaCardSummary>,
    categoryAssignments: Map<Long, Set<Long>>,
    allLibraryGroups: List<com.omnitrack.app.data.db.entity.LibraryGroupEntity>,
    allLibraryGroupMemberships: List<com.omnitrack.app.data.db.entity.LibraryGroupItemEntity>,
    promptCategoriesOnAdd: Boolean,
    promptGroupOnAdd: Boolean,
    canCustomizeSeasons: Boolean,
    modalState: DetailModalState,
    app: com.omnitrack.app.OmniTrackApplication,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    onSearchInLibrary: (String) -> Unit,
    onSearchInDiscover: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    if (modalState.showOptionsMenu) {
        DetailOptionsMenuBottomSheet(
            presentationSettings = presentationSettings,
            isCustomEntry = item.isCustomEntry,
            canLinkEditions = !uiState.isPreviewMode && item.id > 0L,
            canMoveToGroup = !uiState.isPreviewMode && item.id > 0L,
            canManageSeasons = canCustomizeSeasons,
            canRemoveFromLibrary = !uiState.isPreviewMode && item.id > 0L,
            onDismiss = { modalState.showOptionsMenu = false },
            onManageSeasons = {
                modalState.showOptionsMenu = false
                modalState.showManageSeasonsSheet = true
            },
            onClearEntryCache = {
                modalState.showOptionsMenu = false
                viewModel.clearEntryCache(context) {
                    android.widget.Toast.makeText(
                        context,
                        "Entry cache cleared — reloading fresh art & metadata",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onLinkEditions = {
                modalState.showOptionsMenu = false
                modalState.showLinkEditionSheet = true
            },
            onMoveToGroup = {
                modalState.showOptionsMenu = false
                modalState.showMoveToGroupSheet = true
            },
            onToggleTitleLanguage = {
                modalState.showOptionsMenu = false
                viewModel.togglePreferredTitle()
            },
            onEditDetails = {
                modalState.showOptionsMenu = false
                modalState.showEditEntrySheet = true
            },
            onMatchAndEnrich = {
                modalState.showOptionsMenu = false
                modalState.isCustomEntryMatchMode = true
                modalState.showLinkOnlineMetadataSheet = true
            },
            onChangeArtwork = {
                modalState.showOptionsMenu = false
                modalState.showArtworkPicker = true
            },
            onToggleLayout = {
                val newMode = when (presentationSettings.detailsPagePresentation) {
                    DetailsPagePresentation.HERO -> DetailsPagePresentation.CENTERED_COVER
                    DetailsPagePresentation.CENTERED_COVER -> DetailsPagePresentation.CLASSIC
                    DetailsPagePresentation.CLASSIC -> DetailsPagePresentation.HERO
                }
                coroutineScope.launch { prefManager.updateDetailsPagePresentation(newMode) }
                modalState.showOptionsMenu = false
            },
            onManageRatings = {
                modalState.showOptionsMenu = false
                modalState.showManageRatingsSheet = true
            },
            onRemoveFromLibrary = {
                modalState.showOptionsMenu = false
                viewModel.removeFromLibraryKeepingPreview()
            }
        )
    }

    modalState.pendingHideRatingBadge?.let { badge ->
        AlertDialog(
            onDismissRequest = { modalState.pendingHideRatingBadge = null },
            containerColor = DarkSurface,
            title = {
                Text(
                    text = "Hide ${badge.displayName} Rating?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Hide ${badge.displayName} from this entry's details and Home showcase banner. You can turn it back on anytime in Options → Manage Ratings.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val src = badge.source
                        modalState.pendingHideRatingBadge = null
                        if (entryRatingKey.isNotBlank()) {
                            coroutineScope.launch { prefManager.hideRatingSourceForEntry(entryRatingKey, src) }
                        }
                    }
                ) {
                    Text("Hide Rating", color = AccentGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { modalState.pendingHideRatingBadge = null }) {
                    Text("Keep", color = TextSecondary)
                }
            }
        )
    }

    if (modalState.showMoveToGroupSheet && item.id > 0L) {
        AddToLibraryOrganizeSheet(
            entryTitle = item.title,
            showCategoriesSection = false,
            showGroupSection = true,
            categories = emptyList(),
            initialCategoryIds = emptySet(),
            groups = allLibraryGroups,
            initialGroupIds = allLibraryGroupMemberships.filter { it.mediaId == item.id }.map { it.groupId }.toSet(),
            dismissLabel = "Cancel",
            onCreateCategory = { _, _ -> },
            onCreateGroup = { name, cb -> viewModel.createLibraryGroup(name, cb) },
            onConfirm = { _, chosenGroupIds ->
                viewModel.setMediaGroups(item.id, chosenGroupIds)
                modalState.showMoveToGroupSheet = false
            },
            onDismiss = { modalState.showMoveToGroupSheet = false }
        )
    }

    modalState.pendingOrganizeAdded?.let { (addedMediaId, addedTitle) ->
        AddToLibraryOrganizeSheet(
            entryTitle = addedTitle,
            showCategoriesSection = promptCategoriesOnAdd,
            showGroupSection = promptGroupOnAdd,
            categories = allCategories,
            initialCategoryIds = categoryAssignments[addedMediaId].orEmpty(),
            groups = allLibraryGroups,
            initialGroupIds = allLibraryGroupMemberships.filter { it.mediaId == addedMediaId }.map { it.groupId }.toSet(),
            dismissLabel = "Skip",
            onCreateCategory = { name, cb -> viewModel.createCategory(name, cb) },
            onCreateGroup = { name, cb -> viewModel.createLibraryGroup(name, cb) },
            onConfirm = { chosenCats, chosenGroupIds ->
                if (promptCategoriesOnAdd) {
                    coroutineScope.launch { prefManager.setMediaCategories(addedMediaId, chosenCats) }
                }
                if (promptGroupOnAdd) {
                    viewModel.setMediaGroups(addedMediaId, chosenGroupIds)
                }
                modalState.pendingOrganizeAdded = null
            },
            onDismiss = { modalState.pendingOrganizeAdded = null }
        )
    }

    modalState.authorActionTarget?.let { (creatorName, creatorRole, openProfileFn) ->
        AuthorActionBottomSheet(
            creatorName = creatorName,
            subtitle = creatorRole,
            onOpenProfile = openProfileFn,
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Creator", creatorName))
                Toast.makeText(context, "Copied \"$creatorName\"", Toast.LENGTH_SHORT).show()
            },
            onSearchInLibrary = { onSearchInLibrary(creatorName) },
            onSearchInDiscover = { onSearchInDiscover(creatorName) },
            onDismiss = { modalState.authorActionTarget = null }
        )
    }

    if (modalState.showManageRatingsSheet) {
        val availableBadges = remember(
            item, uiState.novelDetailMeta, uiState.vnDetailMeta,
            uiState.gameDetailMeta, uiState.bookDetailMeta, uiState.comicDetailMeta
        ) {
            collectRatingBadgesForEntry(
                item = item,
                anilistScore = uiState.novelDetailMeta.anilistScore,
                malScore = uiState.novelDetailMeta.malScore,
                kitsuScore = uiState.novelDetailMeta.kitsuScore,
                mangaUpdatesScore = uiState.novelDetailMeta.mangaUpdatesScore,
                bangumiScore = uiState.novelDetailMeta.bangumiScore,
                vnDetailMeta = uiState.vnDetailMeta,
                gameDetailMeta = uiState.gameDetailMeta,
                bookDetailMeta = uiState.bookDetailMeta,
                comicDetailMeta = uiState.comicDetailMeta
            )
        }
        val badgeBySource = remember(availableBadges) { availableBadges.associateBy { it.source.lowercase() } }
        val managedSources = remember(availableBadges, hiddenRatingSources) {
            (availableBadges.map { it.source.lowercase() } + hiddenRatingSources.map { it.lowercase() }).distinct()
        }
        ModalBottomSheet(
            modifier = Modifier.safeSheetInsets(),
            onDismissRequest = { modalState.showManageRatingsSheet = false },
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
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manage Entry Ratings",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Applies to both this Details page and the Home showcase banner",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    if (hiddenRatingSources.isNotEmpty() && entryRatingKey.isNotBlank()) {
                        TextButton(
                            onClick = {
                                coroutineScope.launch { prefManager.resetHiddenRatingSourcesForEntry(entryRatingKey) }
                            }
                        ) {
                            Text("Restore All", color = AccentGold, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (managedSources.isEmpty()) {
                    Text(
                        text = "No external community ratings are currently linked for this entry.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    managedSources.forEach { srcKey ->
                        val badge = badgeBySource[srcKey]
                        val isShown = srcKey !in hiddenRatingSources
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(DarkSurfaceCard)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (badge != null) {
                                    androidx.compose.foundation.Image(
                                        painter = androidx.compose.ui.res.painterResource(badge.iconRes),
                                        contentDescription = badge.displayName,
                                        modifier = Modifier.size(width = badge.iconWidth, height = badge.iconHeight)
                                    )
                                }
                                Column {
                                    Text(
                                        text = badge?.displayName ?: ratingSourceDisplayName(srcKey),
                                        color = TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    badge?.let {
                                        Text(
                                            text = it.valueText,
                                            color = it.valueColor,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Switch(
                                checked = isShown,
                                onCheckedChange = { show ->
                                    if (entryRatingKey.isNotBlank()) {
                                        coroutineScope.launch {
                                            if (show) {
                                                prefManager.unhideRatingSourceForEntry(entryRatingKey, srcKey)
                                            } else {
                                                prefManager.hideRatingSourceForEntry(entryRatingKey, srcKey)
                                            }
                                        }
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = AmoledBlack,
                                    checkedTrackColor = AccentGold,
                                    uncheckedThumbColor = TextSecondary,
                                    uncheckedTrackColor = DarkSurfaceElevated
                                )
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    if (modalState.showEditEntrySheet) {
        val perEntryProgressUnits by prefManager.perEntryProgressUnits.collectAsState(initial = emptyMap())
        val currentUnitForEditor = if (item.id > 0L) perEntryProgressUnits[item.id] else null
        CustomEntryEditorSheet(
            existingItem = item,
            availableCategories = allCategories,
            linkableSeries = allLibrarySummaries,
            initialCategoryIds = categoryAssignments[item.id].orEmpty(),
            initialVnRoutes = uiState.vnRoutes,
            vnMeta = uiState.vnDetailMeta,
            initialProgressUnit = currentUnitForEditor,
            onProgressUnitSelected = { unit ->
                if (item.id > 0L) {
                    coroutineScope.launch { prefManager.setEntryProgressUnit(item.id, unit) }
                }
            },
            onCreateCategory = { name, onCreated ->
                val trimmed = name.trim()
                if (trimmed.isNotEmpty()) {
                    coroutineScope.launch {
                        val nextOrder = (allCategories.maxOfOrNull { it.orderIndex } ?: -1) + 1
                        val id = app.repository.insertCategory(
                            CategoryEntity(name = trimmed, orderIndex = nextOrder, isVisible = true)
                        )
                        if (id > 0L) onCreated(id)
                    }
                }
            },
            onSaveFull = { updated, selectedCatIds, vnDrafts ->
                modalState.showEditEntrySheet = false
                viewModel.updateCustomEntryDetails(updated)
                if (updated.mediaType == MediaType.VISUAL_NOVEL && item.id > 0L) {
                    viewModel.syncCustomVnRoutes(item.id, vnDrafts)
                }
                coroutineScope.launch { prefManager.setMediaCategories(item.id, selectedCatIds) }
            },
            onSaveWithCategories = { updated, selectedCatIds ->
                modalState.showEditEntrySheet = false
                viewModel.updateCustomEntryDetails(updated)
                coroutineScope.launch { prefManager.setMediaCategories(item.id, selectedCatIds) }
            },
            onSave = { updated ->
                modalState.showEditEntrySheet = false
                viewModel.updateCustomEntryDetails(updated)
            },
            onDismiss = { modalState.showEditEntrySheet = false }
        )
    }

    if (modalState.showArtworkPicker) {
        val effectiveGameSteamAppId = item.steamAppId ?: uiState.gameDetailMeta.steamAppId
        val initialArtCandidates = remember(item.id, item.coverUrl, item.bannerUrl, uiState.vnDetailMeta, uiState.gameDetailMeta, uiState.bookDetailMeta, effectiveGameSteamAppId) {
            buildList {
                val originalDefaultCover = item.coverUrl.takeIf { it.isNotBlank() }?.let { LosslessCoverMapper.toLosslessUrl(it) } ?: ""
                if (originalDefaultCover.isNotBlank()) {
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = originalDefaultCover, sourceName = "Default", description = "Original Cover", isBanner = false))
                }
                item.bannerUrl?.takeIf { it.isNotBlank() }?.let { b ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = b, sourceName = "Default", description = "Original Banner", isBanner = true, isScreenshot = b.contains("t.vndb.org/sf/")))
                }
                val seedSteamAppId = uiState.vnDetailMeta.steamAppId ?: effectiveGameSteamAppId
                seedSteamAppId?.let { appId ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900_2x.jpg", sourceName = "Steam", description = "Steam 600x900 Capsule", isBanner = false))
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps/$appId/library_hero.jpg", sourceName = "Steam Hero", description = "Steam Hero Banner", isBanner = true, isScreenshot = false))
                }
                uiState.vnDetailMeta.screenshots.forEachIndexed { idx, shot ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = shot.url, sourceName = "VNDB Screenshot", description = shot.releaseTitle ?: "VNDB CG ${idx + 1}", isBanner = true, isNsfw = shot.isSensitive, isScreenshot = true))
                }
                uiState.gameDetailMeta.mediaGallery.forEachIndexed { idx, asset ->
                    add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = asset.url, sourceName = if (asset.isScreenshot) "Game Screenshot" else "Game Artwork", description = asset.label ?: "Game Art ${idx + 1}", isBanner = true, isScreenshot = asset.isScreenshot))
                }
                if (item.mediaType == MediaType.BOOK) {
                    uiState.bookDetailMeta.illustrations.forEachIndexed { idx, ill ->
                        add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = ill.url, sourceName = "Wikimedia Commons", description = ill.caption ?: "Book Illustration ${idx + 1}", isBanner = ill.isWideHero, isScreenshot = !ill.isWideHero))
                    }
                    uiState.bookDetailMeta.editions.forEach { ed ->
                        ed.coverUrl?.takeIf { it.isNotBlank() }?.let { cov ->
                            add(com.omnitrack.app.data.artwork.ArtworkCandidate(url = cov, sourceName = "Open Library", description = ed.title, isBanner = false))
                        }
                    }
                }
            }.distinctBy { "${it.isBanner}:${it.url}" }
        }
        ArtworkPickerBottomSheet(
            title = if (item.mediaType == MediaType.FANFICTION) {
                item.fanficPrimaryFandom?.takeIf { it.isNotBlank() } ?: item.title
            } else item.title,
            mediaType = item.mediaType,
            currentCoverUrl = losslessCover,
            currentBannerUrl = item.bannerUrl,
            currentCustomBannerPath = item.customBannerPath,
            mediaId = item.id,
            currentRole = item.artworkRole,
            anilistId = item.anilistId,
            malId = item.malId,
            mangadexId = item.mangadexId,
            nativeTitle = item.nativeTitle,
            romajiTitle = uiState.romajiTitle,
            originCountry = item.originCountry ?: uiState.countryOfOrigin,
            defaultCoverUrl = item.coverUrl,
            vndbId = item.vndbId,
            englishTitle = uiState.englishTitle,
            steamAppId = effectiveGameSteamAppId,
            openLibraryId = item.openLibraryId,
            hardcoverId = item.hardcoverId,
            bookAuthor = item.bookAuthor ?: uiState.bookDetailMeta.authorName,
            initialCandidates = initialArtCandidates,
            initialExcludedSources = remember(item.excludedArtSources) {
                item.excludedArtSources?.split(",")?.map { it.trim().uppercase() }?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
            },
            onExcludedSourcesChanged = { excluded -> viewModel.updateExcludedArtSources(excluded) },
            currentBannerFocalX = item.bannerFocalX,
            currentBannerFocalY = item.bannerFocalY,
            currentBannerZoom = item.bannerZoom,
            onBannerFramingChanged = { fx, fy, z -> viewModel.updateBannerFraming(fx, fy, z) },
            onDismiss = { modalState.showArtworkPicker = false },
            onCoverSelected = { newUrl ->
                if (uiState.isPreviewMode || item.id <= 0L) {
                    Toast.makeText(context, "Add to Library to save custom artwork", Toast.LENGTH_SHORT).show()
                }
                if (newUrl.startsWith("/") || newUrl.startsWith("file:") || newUrl.startsWith("content:")) {
                    viewModel.updateCustomCoverPath(newUrl, context)
                } else {
                    viewModel.updateCover(newUrl)
                }
            },
            onBannerSelected = { newBanner ->
                if (uiState.isPreviewMode || item.id <= 0L) {
                    Toast.makeText(context, "Add to Library to save custom artwork", Toast.LENGTH_SHORT).show()
                }
                if (newBanner == "NONE") {
                    viewModel.toggleDisableBanner()
                } else if (newBanner.startsWith("/") || newBanner.startsWith("file:") || newBanner.startsWith("content:")) {
                    viewModel.updateCustomBannerPath(newBanner, context)
                } else {
                    viewModel.updateBanner(newBanner)
                }
            },
            onResetCover = { viewModel.resetCover(context) },
            onResetBanner = { viewModel.resetBanner(context) },
            onRoleSelected = { newRole ->
                if (uiState.isPreviewMode || item.id <= 0L) {
                    Toast.makeText(context, "Add to Library to save custom artwork", Toast.LENGTH_SHORT).show()
                }
                viewModel.updateArtworkRole(newRole)
            }
        )
    }

    if (modalState.showProgressEditSheet) {
        ChimanewProgressBottomSheet(
            currentProgress = item.currentProgress,
            totalProgress = item.totalProgress,
            onProgressConfirmed = { viewModel.updateProgress(it) },
            onDismiss = { modalState.showProgressEditSheet = false },
            unitLabel = item.mediaType.unitLabel,
            presentationSettings = presentationSettings,
            backdropBitmap = backdropBitmap,
            backdropTargetUrl = effectiveBanner
        )
    }
}

