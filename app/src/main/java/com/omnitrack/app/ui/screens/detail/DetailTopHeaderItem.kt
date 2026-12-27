package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.preferences.DetailsPagePresentation
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.data.preferences.PresentationSettings
import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import com.omnitrack.app.data.launcher.ExternalAppLauncher
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
internal fun LazyListScope.detailTopHeaderItem(
    item: MediaItemEntity,
    uiState: DetailUiState,
    effectiveDetailLayout: DetailsPagePresentation,
    presentationSettings: PresentationSettings,
    coverImageModel: Any,
    backdropTargetUrl: String?,
    coverCache: com.omnitrack.app.data.cache.CoverCache?,
    dominantAccent: Color,
    vnSpoilerLevel: VnSpoilerLevel,
    hiddenRatingSources: Set<String>,
    animateHeroScroll: Boolean,
    detailScrollPx: () -> Float,
    detailStretchPx: () -> Float,
    localEpubFiles: List<com.omnitrack.app.data.db.entity.LocalEpubFileEntity>,
    localBooksSettings: com.omnitrack.app.data.preferences.LocalBooksSettings,
    promptCategoriesOnAdd: Boolean,
    promptGroupOnAdd: Boolean,
    modalState: DetailModalState,
    prefManager: PreferenceManager,
    viewModel: DetailViewModel,
    context: Context,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    onSearchInDiscover: (String) -> Unit,
    onOpenAuthorOnTap: (String, String?) -> Unit,
    onLaunchManualEpubPicker: () -> Unit,
    onOpenBuiltInReader: (String, Long) -> Unit = { _, _ -> },
    onPushSheet: (DetailSheetTarget) -> Unit,
    onResetNavHistory: () -> Unit
) {
    item(key = "detail_top_header", contentType = "top_header") {
        Column(modifier = Modifier.fillMaxWidth()) {
            when (effectiveDetailLayout) {
                DetailsPagePresentation.CENTERED_COVER -> {
                    val bookAuthorProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                    val authorProfileOpener: (String) -> (() -> Unit)? = { name ->
                        when {
                            bookAuthorProfile != null && (name.equals(bookAuthorProfile.name, ignoreCase = true) || name.equals(item.bookAuthor, ignoreCase = true)) -> {
                                { onPushSheet(DetailSheetTarget.BookAuthor(bookAuthorProfile)) }
                            }
                            item.mediaType != MediaType.VISUAL_NOVEL -> {
                                uiState.animeStaff.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { staff ->
                                    { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                }
                            }
                            else -> null
                        }
                    }
                    DetailCenteredCoverHeroSection(
                        item = item,
                        coverImageModel = coverImageModel,
                        novelDetailMeta = uiState.novelDetailMeta,
                        vnDetailMeta = uiState.vnDetailMeta,
                        gameDetailMeta = uiState.gameDetailMeta,
                        bookDetailMeta = uiState.bookDetailMeta,
                        comicDetailMeta = uiState.comicDetailMeta,
                        hiddenRatingSources = hiddenRatingSources,
                        onLongPressRatingBadge = { modalState.pendingHideRatingBadge = it },
                        showInlineOptionsButton = false,
                        onCoverClick = { modalState.showFullScreenCover = true },
                        onCoverLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showArtworkPicker = true
                        },
                        onToggleTitle = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showTitleActionSheet = true
                        },
                        onSearchInDiscover = onSearchInDiscover,
                        onAuthorClick = { authorName -> onOpenAuthorOnTap(authorName, item.mediaType.displayName) },
                        onAuthorLongClick = { authorName ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val clean = authorName.removePrefix("by ").trim()
                            modalState.authorActionTarget = Triple(clean, item.mediaType.displayName, authorProfileOpener(clean))
                        },
                        onOptionsClick = { modalState.showOptionsMenu = true },
                        onEditProgress = {
                            if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) {
                                modalState.showVnPlaytimeDialog = true
                            } else {
                                modalState.showProgressEditSheet = true
                            }
                        },
                        onEditStatus = { modalState.showStatusPickerSheet = true },
                        onEditScore = { modalState.showScoreRatingSheet = true },
                        onOpenTrackers = { modalState.showMultiTrackerSheet = true },
                        isPreviewMode = uiState.isPreviewMode,
                        onAddToLibrary = {
                            onResetNavHistory()
                            viewModel.addToLibrary(item) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = newId to item.title
                                }
                            }
                        }
                    )
                }
                DetailsPagePresentation.HERO -> {
                    DetailHeroHeaderSection(
                        item = item,
                        backdropTargetUrl = backdropTargetUrl,
                        bannerSizing = presentationSettings.bannerSizing,
                        bannerBlurDp = presentationSettings.resolveBannerBlurDp(item.mediaType),
                        englishTitle = uiState.englishTitle,
                        romajiTitle = uiState.romajiTitle,
                        heroClearLogoUrl = uiState.heroClearLogoUrl,
                        novelDetailMeta = uiState.novelDetailMeta,
                        vnDetailMeta = uiState.vnDetailMeta,
                        gameDetailMeta = uiState.gameDetailMeta,
                        bookDetailMeta = uiState.bookDetailMeta,
                        comicDetailMeta = uiState.comicDetailMeta,
                        hiddenRatingSources = hiddenRatingSources,
                        onLongPressRatingBadge = { modalState.pendingHideRatingBadge = it },
                        scrollOffsetPx = detailScrollPx,
                        stretchPx = detailStretchPx,
                        animateOnScroll = animateHeroScroll,
                        showInlineOptionsButton = false,
                        onToggleTitle = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showTitleActionSheet = true
                        },
                        onSearchInDiscover = onSearchInDiscover,
                        onAuthorClick = { authorName -> onOpenAuthorOnTap(authorName, item.mediaType.displayName) },
                        onAuthorLongClick = { authorName ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val clean = authorName.removePrefix("by ").trim()
                            val bookProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                            val opener: (() -> Unit)? = when {
                                bookProfile != null && (clean.equals(bookProfile.name, ignoreCase = true) || clean.equals(item.bookAuthor, ignoreCase = true)) -> {
                                    { onPushSheet(DetailSheetTarget.BookAuthor(bookProfile)) }
                                }
                                item.mediaType != MediaType.VISUAL_NOVEL -> {
                                    uiState.animeStaff.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { staff ->
                                        { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                    }
                                }
                                else -> null
                            }
                            modalState.authorActionTarget = Triple(clean, item.mediaType.displayName, opener)
                        },
                        onOptionsClick = { modalState.showOptionsMenu = true },
                        onEditProgress = {
                            if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) {
                                modalState.showVnPlaytimeDialog = true
                            } else {
                                modalState.showProgressEditSheet = true
                            }
                        },
                        onEditStatus = { modalState.showStatusPickerSheet = true },
                        onEditScore = { modalState.showScoreRatingSheet = true },
                        onOpenTrackers = { modalState.showMultiTrackerSheet = true },
                        isPreviewMode = uiState.isPreviewMode,
                        onAddToLibrary = {
                            onResetNavHistory()
                            viewModel.addToLibrary(item) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = newId to item.title
                                }
                            }
                        }
                    )
                }
                DetailsPagePresentation.CLASSIC -> {
                    DetailClassicHeaderSection(
                        item = item,
                        coverImageModel = coverImageModel,
                        backdropTargetUrl = backdropTargetUrl,
                        bannerBlurDp = presentationSettings.resolveBannerBlurDp(item.mediaType),
                        englishTitle = uiState.englishTitle,
                        romajiTitle = uiState.romajiTitle,
                        heroClearLogoUrl = uiState.heroClearLogoUrl,
                        novelDetailMeta = uiState.novelDetailMeta,
                        vnDetailMeta = uiState.vnDetailMeta,
                        gameDetailMeta = uiState.gameDetailMeta,
                        bookDetailMeta = uiState.bookDetailMeta,
                        comicDetailMeta = uiState.comicDetailMeta,
                        hiddenRatingSources = hiddenRatingSources,
                        onLongPressRatingBadge = { modalState.pendingHideRatingBadge = it },
                        scrollOffsetPx = detailScrollPx,
                        stretchPx = detailStretchPx,
                        animateOnScroll = animateHeroScroll,
                        onToggleTitle = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showTitleActionSheet = true
                        },
                        onSearchInDiscover = onSearchInDiscover,
                        onAuthorClick = { authorName -> onOpenAuthorOnTap(authorName, item.mediaType.displayName) },
                        onAuthorLongClick = { authorName ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val clean = authorName.removePrefix("by ").trim()
                            val bookProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                            val opener: (() -> Unit)? = when {
                                bookProfile != null && (clean.equals(bookProfile.name, ignoreCase = true) || clean.equals(item.bookAuthor, ignoreCase = true)) -> {
                                    { onPushSheet(DetailSheetTarget.BookAuthor(bookProfile)) }
                                }
                                item.mediaType != MediaType.VISUAL_NOVEL -> {
                                    uiState.animeStaff.firstOrNull { it.name.equals(clean, ignoreCase = true) }?.let { staff ->
                                        { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                    }
                                }
                                else -> null
                            }
                            modalState.authorActionTarget = Triple(clean, item.mediaType.displayName, opener)
                        },
                        onCoverClick = { modalState.showFullScreenCover = true },
                        onCoverLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            modalState.showArtworkPicker = true
                        },
                        onCoverLoaded = { url ->
                            if (coverCache != null) {
                                val diskCache = coil3.SingletonImageLoader.get(context).diskCache
                                coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    coverCache.promoteFromDiskCache(url, diskCache)
                                }
                            }
                        },
                        onOptionsClick = { modalState.showOptionsMenu = true },
                        onEditProgress = {
                            if (item.mediaType == MediaType.VISUAL_NOVEL || item.mediaType == MediaType.GAME) {
                                modalState.showVnPlaytimeDialog = true
                            } else {
                                modalState.showProgressEditSheet = true
                            }
                        },
                        onEditStatus = { modalState.showStatusPickerSheet = true },
                        onEditScore = { modalState.showScoreRatingSheet = true },
                        onOpenTrackers = { modalState.showMultiTrackerSheet = true },
                        isPreviewMode = uiState.isPreviewMode,
                        onAddToLibrary = {
                            onResetNavHistory()
                            viewModel.addToLibrary(item) { newId ->
                                if (promptCategoriesOnAdd || promptGroupOnAdd) {
                                    modalState.pendingOrganizeAdded = newId to item.title
                                }
                            }
                        }
                    )
                }
            }

            val hasProgressControls = !uiState.isPreviewMode && item.mediaType == MediaType.MOVIE
            val hasBackdrop = backdropTargetUrl != null && effectiveDetailLayout != DetailsPagePresentation.CENTERED_COVER
            if (hasProgressControls) {
                Spacer(modifier = Modifier.height(if (hasBackdrop) (-10).dp else 4.dp))
                DetailProgressSection(
                    item = item,
                    onUpdateProgress = { viewModel.updateProgress(it) },
                    onUpdatePlaytime = { viewModel.updatePlaytime(it) },
                    onTogglePlatform = { viewModel.togglePlatform(it) },
                    onUpdateStatus = { viewModel.updateStatus(it) }
                )
                Spacer(modifier = Modifier.height(4.dp))
            } else {
                Spacer(modifier = Modifier.height(if (hasBackdrop) 4.dp else 8.dp))
            }

            val showExternalLaunchButton by prefManager.showExternalLaunchButton.collectAsState(initial = false)
            val readerThemeSettings by prefManager.readerThemeSettings.collectAsState(
                initial = PreferenceManager.cachedReaderThemeSettings
            )
            val watchedVolSetForLaunch = remember(uiState.watchedEpisodes) {
                uiState.watchedEpisodes.map { it.second }.toSet()
            }
            val resolvedLaunch = remember(
                item,
                localEpubFiles,
                watchedVolSetForLaunch,
                readerThemeSettings.useBuiltInReaderByDefault,
                showExternalLaunchButton
            ) {
                ExternalAppLauncher.resolveDetailLaunchAction(
                    context = context,
                    item = item,
                    localEpubFiles = localEpubFiles,
                    watchedVolumes = watchedVolSetForLaunch,
                    useBuiltInReaderByDefault = readerThemeSettings.useBuiltInReaderByDefault,
                    showExternalLaunchButton = showExternalLaunchButton
                )
            }
            val primaryLocalEpubUri = resolvedLaunch?.primaryLocalEpubUri
            val isBuiltInEpubLaunch = resolvedLaunch?.isBuiltInEpubLaunch == true
            val launchAction = resolvedLaunch?.action
            val isBookLikeEntry = item.mediaType == MediaType.BOOK ||
                item.mediaType == MediaType.NOVEL ||
                item.mediaType == MediaType.FANFICTION
            val detailApp = remember(context) { context.applicationContext as com.omnitrack.app.OmniTrackApplication }
            val linkedAudiobooks by remember(item.id, primaryLocalEpubUri) {
                if (isBookLikeEntry && item.id > 0L) detailApp.repository.observeAudiobooksForMedia(item.id)
                else kotlinx.coroutines.flow.flowOf(emptyList())
            }.collectAsState(initial = emptyList())
            val sortedLinkedAudiobooks = remember(linkedAudiobooks) {
                com.omnitrack.app.data.audiobook.AudiobookOmnibusMatcher.sortVolumes(linkedAudiobooks)
            }
            var showDetailAudiobookPicker by remember { mutableStateOf(false) }
            val attachAudioFromDetailLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
            ) { pickedUris ->
                if (pickedUris.isEmpty()) return@rememberLauncherForActivityResult
                coroutineScope.launch {
                    var firstImported: com.omnitrack.app.data.db.entity.LocalAudiobookEntity? = null
                    var addedCount = 0
                    for (pickedUri in pickedUris) {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                pickedUri,
                                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        val imported = com.omnitrack.app.data.audiobook.LocalAudiobookScanner.importSingleAudiobookFile(
                            context = context,
                            uri = pickedUri,
                            repository = detailApp.repository,
                            mediaId = item.id.takeIf { it > 0L },
                            epubUri = primaryLocalEpubUri,
                            replaceExistingLinks = false
                        )
                        if (imported != null) {
                            if (firstImported == null) firstImported = imported
                            addedCount++
                        }
                    }
                    if (firstImported != null) {
                        detailApp.audiobookController.openAndPlay(firstImported, autoPlay = true)
                        detailApp.audiobookController.openGlobalFullPlayer()
                        if (addedCount > 1) {
                            Toast.makeText(context, "Added $addedCount audiobooks", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(context, "Could not open audio file", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            if (launchAction != null || sortedLinkedAudiobooks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 8.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (launchAction != null) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .combinedClickable(
                                onClick = {
                                    if (isBuiltInEpubLaunch && primaryLocalEpubUri != null) {
                                        onOpenBuiltInReader(primaryLocalEpubUri, item.id)
                                        return@combinedClickable
                                    }
                                    if (launchAction.kind == ExternalAppLauncher.LaunchKind.CHIMANEW) {
                                        coroutineScope.launch {
                                            if (item.chimanewMangaId == null) {
                                                val copies = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    com.omnitrack.app.data.chimanew.ChimanewBridgeManager
                                                        .getDuplicateCopiesForMedia(context, item.id)
                                                }
                                                if (copies.size > 1) {
                                                    modalState.chimanewDuplicateCopies = copies
                                                    return@launch
                                                }
                                            }
                                            val ok = ExternalAppLauncher.launchInChimanewAsync(
                                                context = context,
                                                item = item,
                                                onResolvedMangaId = { resolvedId ->
                                                    viewModel.rememberChimanewMangaId(resolvedId)
                                                }
                                            )
                                            if (!ok) {
                                                Toast.makeText(context, "Could not open ${launchAction.label}", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        return@combinedClickable
                                    }
                                    val ok = if ((launchAction.kind == ExternalAppLauncher.LaunchKind.MOON_READER ||
                                            launchAction.kind == ExternalAppLauncher.LaunchKind.EPUB_CHOOSER) &&
                                        primaryLocalEpubUri != null
                                    ) {
                                        ExternalAppLauncher.launchEpubUri(
                                            context = context,
                                            uriString = primaryLocalEpubUri,
                                            preferMoonReader = localBooksSettings.preferMoonReader,
                                            mediaId = item.id
                                        )
                                    } else {
                                        ExternalAppLauncher.launch(context, item, launchAction.kind)
                                    }
                                    if (!ok) {
                                        Toast.makeText(context, "Could not open ${launchAction.label}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onLongClick = {
                                    if (isBuiltInEpubLaunch && primaryLocalEpubUri != null) {
                                        val ok = ExternalAppLauncher.launchEpubUri(
                                            context = context,
                                            uriString = primaryLocalEpubUri,
                                            preferMoonReader = localBooksSettings.preferMoonReader,
                                            mediaId = item.id
                                        )
                                        if (!ok) {
                                            Toast.makeText(context, "Could not open external reader", Toast.LENGTH_SHORT).show()
                                        }
                                    } else if (launchAction.kind == ExternalAppLauncher.LaunchKind.CHIMANEW) {
                                        val copies = com.omnitrack.app.data.chimanew.ChimanewBridgeManager
                                            .getDuplicateCopiesForMedia(context, item.id)
                                        if (copies.isNotEmpty()) {
                                            modalState.chimanewDuplicateCopies = copies
                                        } else if (item.chimanewMangaId != null) {
                                            viewModel.clearRememberedChimanewMangaId()
                                            Toast.makeText(context, "Cleared remembered Chimanew source", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            )
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            imageVector = when (launchAction.kind) {
                                ExternalAppLauncher.LaunchKind.NUVIO -> Icons.Default.PlayArrow
                                else -> Icons.Default.AutoStories
                            },
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = launchAction.label,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    }
                    if (isBookLikeEntry && (sortedLinkedAudiobooks.isNotEmpty() || primaryLocalEpubUri != null)) {
                        val hasAudio = sortedLinkedAudiobooks.isNotEmpty()
                        Box(modifier = Modifier.weight(if (launchAction != null) 0.72f else 1f)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (hasAudio) com.omnitrack.app.ui.theme.AccentGold
                                        else Color.White.copy(alpha = 0.08f)
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            when {
                                                sortedLinkedAudiobooks.size == 1 -> {
                                                    detailApp.audiobookController.openAndPlay(sortedLinkedAudiobooks.first(), autoPlay = true)
                                                    detailApp.audiobookController.openGlobalFullPlayer()
                                                }
                                                sortedLinkedAudiobooks.size > 1 -> showDetailAudiobookPicker = true
                                                else -> attachAudioFromDetailLauncher.launch(arrayOf("audio/*", "*/*"))
                                            }
                                        },
                                        onLongClick = {
                                            if (hasAudio) showDetailAudiobookPicker = true
                                            else attachAudioFromDetailLauncher.launch(arrayOf("audio/*", "*/*"))
                                        }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Headphones,
                                    contentDescription = null,
                                    tint = if (hasAudio) com.omnitrack.app.ui.theme.OnAccentColor else TextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = when {
                                        sortedLinkedAudiobooks.size > 1 -> "Listen (${sortedLinkedAudiobooks.size})"
                                        hasAudio -> "Listen"
                                        else -> "Audio"
                                    },
                                    color = if (hasAudio) com.omnitrack.app.ui.theme.OnAccentColor else TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = showDetailAudiobookPicker,
                                onDismissRequest = { showDetailAudiobookPicker = false },
                                containerColor = com.omnitrack.app.ui.theme.AmoledBlack
                            ) {
                                sortedLinkedAudiobooks.forEach { vol ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = vol.displayTitle,
                                                color = TextPrimary,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        onClick = {
                                            showDetailAudiobookPicker = false
                                            detailApp.audiobookController.openAndPlay(vol, autoPlay = true)
                                            detailApp.audiobookController.openGlobalFullPlayer()
                                        }
                                    )
                                }
                                androidx.compose.material3.HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.5.dp)
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text("Add Audiobook(s)...", color = com.omnitrack.app.ui.theme.AccentGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) },
                                    onClick = {
                                        showDetailAudiobookPicker = false
                                        attachAudioFromDetailLauncher.launch(arrayOf("audio/*", "*/*"))
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (!item.synopsis.isNullOrBlank()) {
                DetailSynopsisSection(
                    synopsis = item.synopsis,
                    dominantAccent = dominantAccent,
                    isVisualNovel = item.mediaType == MediaType.VISUAL_NOVEL,
                    vnSpoilerLevel = vnSpoilerLevel
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            if (localEpubFiles.isNotEmpty() ||
                (!uiState.isPreviewMode && (item.mediaType == MediaType.NOVEL || item.mediaType == MediaType.BOOK || item.mediaType == MediaType.FANFICTION))
            ) {
                val hasOnlineMeta = item.anilistId != null ||
                    item.malId != null ||
                    !item.hardcoverId.isNullOrBlank() ||
                    !item.openLibraryId.isNullOrBlank() ||
                    !item.fanficSourceUrl.isNullOrBlank()
                val watchedVolSet = remember(uiState.watchedEpisodes) {
                    uiState.watchedEpisodes.map { it.second }.toSet()
                }
                val pinnedSubfolderGroupsMap by prefManager.pinnedSubfolderGroups.collectAsState(
                    initial = PreferenceManager.cachedPinnedSubfolderGroups
                )
                com.omnitrack.app.ui.screens.detail.components.DetailLocalEpubSection(
                    epubs = localEpubFiles,
                    hasOnlineMetadata = hasOnlineMeta,
                    showOnlineLinkButton = item.mediaType != MediaType.FANFICTION,
                    watchedVolumes = watchedVolSet,
                    onOpenEpub = { epub ->
                        viewModel.rememberLastOpenedLocalEpub(epub.uri)
                        if (readerThemeSettings.useBuiltInReaderByDefault) {
                            onOpenBuiltInReader(epub.uri, item.id)
                        } else {
                            val ok = ExternalAppLauncher.launchEpubUri(
                                context = context,
                                uriString = epub.uri,
                                preferMoonReader = localBooksSettings.preferMoonReader,
                                mediaId = item.id
                            )
                            if (!ok) {
                                Toast.makeText(context, "Could not open EPUB file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    pinnedGroups = pinnedSubfolderGroupsMap[item.id].orEmpty(),
                    onTogglePinEpub = { epub ->
                        coroutineScope.launch {
                            (context.applicationContext as com.omnitrack.app.OmniTrackApplication).repository.updateLocalEpubPinState(epub.uri, !epub.isPinned)
                        }
                    },
                    onTogglePinGroup = { groupName ->
                        coroutineScope.launch {
                            prefManager.togglePinnedSubfolderGroup(item.id, groupName)
                        }
                    },
                    onAddManualEpubs = onLaunchManualEpubPicker,
                    onRenameEpub = { epub, newLabel -> viewModel.updateLocalEpubVolumeLabel(epub.uri, newLabel) },
                    onUnlinkEpub = { epub -> viewModel.unlinkLocalEpub(epub.uri) },
                    onLinkOnlineMetadata = { modalState.showLinkOnlineMetadataSheet = true },
                    onUnlinkOnlineMetadata = {
                        viewModel.unlinkOnlineMetadataFromLocalEpub {
                            Toast.makeText(context, "Unlinked online metadata", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onToggleEpubRead = { idx, epub, markRead -> viewModel.toggleLocalEpubReadState(idx, epub, markRead) },
                    onReorderEpubs = { orderedUris -> viewModel.reorderLocalEpubs(orderedUris) },
                    onLoadMoveTargets = { viewModel.getLocalEpubMoveTargets() },
                    onMoveEpubToEntry = { epub, targetId ->
                        viewModel.moveLocalEpubToMedia(epub.uri, targetId) { targetTitle ->
                            Toast.makeText(context, "Moved to $targetTitle", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }

            val gameStoryline = uiState.gameDetailMeta.storyline?.takeIf { it.isNotBlank() }
            if (item.mediaType == MediaType.GAME && gameStoryline != null) {
                var showStoryline by remember(item.id, gameStoryline) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (showStoryline) "Hide Storyline ▴" else "Show Storyline ▾",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable { showStoryline = !showStoryline }
                            .padding(vertical = 2.dp)
                    )
                    if (showStoryline) {
                        Text(
                            text = gameStoryline,
                            color = TextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

