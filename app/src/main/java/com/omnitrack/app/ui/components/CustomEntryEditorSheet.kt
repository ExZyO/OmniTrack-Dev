package com.omnitrack.app.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.cache.CoverCache
import com.omnitrack.app.data.db.dto.MediaCardSummary
import com.omnitrack.app.data.db.entity.CategoryEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.db.entity.VnRouteEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.data.preferences.DEFAULT_MEDIA_TYPE_ORDER
import com.omnitrack.app.ui.screens.detail.components.VnRoutePhotoSelection
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.OnAccentColor
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.io.File

@Immutable
data class CustomVnRouteDraft(
    val existingId: Long = 0L,
    val routeName: String,
    val routeType: String = "HEROINE",
    val imageUrl: String? = null,
    val imageFocalX: Float = 0f,
    val imageFocalY: Float = 0f,
    val imageZoom: Float = 1f,
    val playtimeHours: Double? = null,
    val isCompleted: Boolean = false,
    val isSpoiler: Boolean = false,
    val userRating: Float? = null,
    val userNote: String? = null,
    val isBookmarked: Boolean = false
)

/**
 * Option A Frameless AMOLED Manual Entry / Custom Editor Sheet:
 * - Wrapped FlowRow displaying visible media categories in user's preferred order
 * - Smart Dual Creator fields tailored per media vertical (Mangaka, Original Author, Director, Studio, Publisher, Fandom)
 * - Custom Library Categories multi-select chips with inline "+ New" quick creation
 * - Optional Visual Novel Routes & Endings builder (hours strictly optional, with route photo & crop)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomEntryEditorSheet(
    existingItem: MediaItemEntity? = null,
    initialTitle: String = "",
    initialMediaType: MediaType = MediaType.NOVEL,
    visibleMediaTypes: List<MediaType> = DEFAULT_MEDIA_TYPE_ORDER,
    availableCategories: List<CategoryEntity> = emptyList(),
    linkableSeries: List<MediaCardSummary> = emptyList(),
    initialCategoryIds: Set<Long> = emptySet(),
    initialVnRoutes: List<VnRouteEntity> = emptyList(),
    vnMeta: VnDetailMeta? = null,
    initialProgressUnit: String? = null,
    onProgressUnitSelected: ((String) -> Unit)? = null,
    onCreateCategory: ((String, (Long) -> Unit) -> Unit)? = null,
    onSaveFull: ((MediaItemEntity, Set<Long>, List<CustomVnRouteDraft>) -> Unit)? = null,
    onSaveWithCategories: ((MediaItemEntity, Set<Long>) -> Unit)? = null,
    onSave: (MediaItemEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val coverCache = remember {
        (context.applicationContext as? OmniTrackApplication)?.coverCache ?: CoverCache(context)
    }
    val existingItemId = existingItem?.id
    val artSaveKey = remember(existingItemId) {
        if (existingItemId != null && existingItemId > 0L) existingItemId else System.currentTimeMillis()
    }
    val initFields = remember(existingItemId, visibleMediaTypes, initialMediaType, initialTitle) {
        buildCustomEntryInitialFields(
            existingItem = existingItem,
            initialTitle = initialTitle,
            initialMediaType = initialMediaType,
            visibleMediaTypes = visibleMediaTypes
        )
    }

    val selectableTypes = initFields.selectableTypes

    var selectedType by remember(existingItemId, initialMediaType, selectableTypes) { mutableStateOf(initFields.selectedType) }
    var title by remember(existingItemId, initialTitle) { mutableStateOf(initFields.title) }
    var nativeTitle by remember(existingItemId) { mutableStateOf(initFields.nativeTitle) }
    var originCountryCode by remember(existingItemId) { mutableStateOf(initFields.originCountryCode) }
    var primaryCreator by remember(existingItemId) { mutableStateOf(initFields.primaryCreator) }
    var secondaryCreator by remember(existingItemId) { mutableStateOf(initFields.secondaryCreator) }
    var releaseYear by remember(existingItemId) { mutableStateOf(initFields.releaseYear) }
    var formatSubtype by remember(existingItemId) { mutableStateOf(initFields.formatSubtype) }
    var selectedStatus by remember(existingItemId) { mutableStateOf(initFields.selectedStatus) }
    var currentProgressStr by remember(existingItemId) { mutableStateOf(initFields.currentProgressStr) }
    var totalProgressStr by remember(existingItemId) { mutableStateOf(initFields.totalProgressStr) }
    var selectedProgressUnit by remember(existingItemId, initialProgressUnit, selectedType) {
        mutableStateOf(
            when (initialProgressUnit?.uppercase()) {
                "CHAPTERS" -> "CHAPTERS"
                "VOLUMES" -> "VOLUMES"
                "PAGES" -> "PAGES"
                else -> if (selectedType == MediaType.BOOK) "PAGES" else "CHAPTERS"
            }
        )
    }
    var userRatingStr by remember(existingItemId) { mutableStateOf(initFields.userRatingStr) }
    var categoryNames by remember(existingItemId) { mutableStateOf(initFields.categoryNames) }
    var selectedCustomCatIds by remember(existingItemId, initialCategoryIds) { mutableStateOf(initialCategoryIds) }
    var showNewCatInline by remember { mutableStateOf(false) }
    var newCatNameDraft by remember { mutableStateOf("") }
    var synopsis by remember(existingItemId) { mutableStateOf(initFields.synopsis) }
    val initialCoverUrl = initFields.initialCoverUrl
    var coverUrlInput by remember(existingItemId) { mutableStateOf(initFields.coverUrlInput) }
    var customCoverPath by remember(existingItemId) { mutableStateOf(initFields.customCoverPath) }
    var pickedLocalCover by remember(existingItemId) { mutableStateOf(false) }
    val initialBannerUrl = initFields.initialBannerUrl
    var bannerUrlInput by remember(existingItemId) { mutableStateOf(initFields.bannerUrlInput) }
    var customBannerPath by remember(existingItemId) { mutableStateOf(initFields.customBannerPath) }
    var pickedLocalBanner by remember(existingItemId) { mutableStateOf(false) }
    var manualProtected by remember(existingItemId) { mutableStateOf(initFields.manualProtected) }
    var protectionExplicitlyOff by remember(existingItemId) { mutableStateOf(false) }
    var linkedParentMediaId by remember(existingItemId) { mutableStateOf(initFields.linkedParentMediaId) }
    var linkedSeasonNumberStr by remember(existingItemId) { mutableStateOf(initFields.linkedSeasonNumberStr) }
    var showParentPickerDialog by remember { mutableStateOf(false) }
    var parentPickerQuery by remember { mutableStateOf("") }

    var vnRouteDrafts by remember(existingItemId, initialVnRoutes) {
        mutableStateOf(
            initialVnRoutes.map { r ->
                CustomVnRouteDraft(
                    existingId = r.id,
                    routeName = r.routeName,
                    routeType = r.routeType,
                    imageUrl = r.characterImageUrl,
                    imageFocalX = r.imageFocalX,
                    imageFocalY = r.imageFocalY,
                    imageZoom = r.imageZoom,
                    playtimeHours = r.playtimeHours,
                    isCompleted = r.isCompleted,
                    isSpoiler = r.isSpoiler,
                    userRating = r.userRating,
                    userNote = r.userNote,
                    isBookmarked = r.isBookmarked
                )
            }
        )
    }
    var showAddRouteComposer by remember { mutableStateOf(false) }
    var draftRouteName by remember { mutableStateOf("") }
    var draftRouteType by remember { mutableStateOf("HEROINE") }
    var draftRouteHours by remember { mutableStateOf("") }
    var draftRouteCompleted by remember { mutableStateOf(false) }
    var draftRouteSpoiler by remember { mutableStateOf(false) }
    var draftRoutePhoto by remember { mutableStateOf(VnRoutePhotoSelection(null)) }
    var showDraftRoutePhotoPicker by remember { mutableStateOf(false) }
    var editingDraftPhotoIndex by remember { mutableStateOf<Int?>(null) }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val saved = coverCache.saveCustomCoverUri(artSaveKey, uri)
                customCoverPath = saved ?: uri.toString()
                pickedLocalCover = true
            }
        }
    }
    val bannerPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val saved = coverCache.saveCustomBannerUri(artSaveKey, uri)
                customBannerPath = saved ?: uri.toString()
                pickedLocalBanner = true
            }
        }
    }

    val (primaryCreatorLabel, secondaryCreatorLabel) = when (selectedType) {
        MediaType.MANGA -> "Mangaka / Story Author" to "Artist / Publisher"
        MediaType.ANIME -> "Original Author / Mangaka" to "Animation Studio"
        MediaType.SHOW -> "Creator / Showrunner" to "Network / Studio"
        MediaType.MOVIE -> "Director / Writer" to "Studio / Distributor"
        MediaType.BOOK -> "Author" to "Publisher / Narrator"
        MediaType.NOVEL -> "Author / Web Novel Writer" to "Publisher / Platform"
        MediaType.FANFICTION -> "Author" to "Primary Fandom"
        MediaType.COMIC -> "Writer / Artist" to "Publisher"
        MediaType.GAME -> "Developer / Director" to "Publisher"
        MediaType.VISUAL_NOVEL -> "Scenario Writer / Dev" to "Publisher"
        else -> "Creator / Author" to "Studio / Publisher"
    }
    val formatPlaceholder = when (selectedType) {
        MediaType.NOVEL -> "e.g. Web Novel, Light Novel"
        MediaType.BOOK -> "e.g. Hardcover, eBook, Audiobook"
        MediaType.COMIC -> "e.g. Issue, TPB, Graphic Novel"
        MediaType.GAME -> "e.g. PC, PS5, Switch"
        MediaType.MANGA -> "e.g. Manga, Manhwa, Manhua"
        MediaType.FANFICTION -> "e.g. AO3, FFN, SpaceBattles"
        else -> "e.g. TV, OVA, Film"
    }

    // Editing metadata on a Discover/tracker entry auto-enables Manual
    // Protection visibly, otherwise enrichment overwrites the edit on reopen.
    // Normalized comparison: blank vs null/whitespace is not an edit.
    fun norm(v: String?): String? = v?.trim()?.takeIf { it.isNotBlank() }
    val metadataEdited = existingItem != null && (
        norm(title) != norm(initFields.title) ||
        norm(nativeTitle) != norm(initFields.nativeTitle) ||
        norm(synopsis) != norm(initFields.synopsis) ||
        norm(totalProgressStr) != norm(initFields.totalProgressStr) ||
        norm(primaryCreator) != norm(initFields.primaryCreator) ||
        norm(secondaryCreator) != norm(initFields.secondaryCreator) ||
        norm(releaseYear) != norm(initFields.releaseYear) ||
        norm(originCountryCode) != norm(initFields.originCountryCode) ||
        norm(coverUrlInput) != norm(initFields.coverUrlInput) ||
        customCoverPath != initFields.customCoverPath ||
        norm(bannerUrlInput) != norm(initFields.bannerUrlInput) ||
        customBannerPath != initFields.customBannerPath
    )
    LaunchedEffect(metadataEdited, protectionExplicitlyOff) {
        if (metadataEdited && !manualProtected && !protectionExplicitlyOff) {
            manualProtected = true
        }
    }

    val previewCoverModel: Any? = remember(customCoverPath, coverUrlInput) {
        customCoverPath?.let { if (it.startsWith("http") || it.startsWith("content:")) it else File(it) }
            ?: coverUrlInput.trim().takeIf { it.isNotBlank() }
    }
    val previewBannerModel: Any? = remember(customBannerPath, bannerUrlInput) {
        customBannerPath?.let { if (it.startsWith("http") || it.startsWith("content:")) it else File(it) }
            ?: bannerUrlInput.trim().takeIf { it.isNotBlank() }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AccentGold,
        unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedLabelColor = AccentGold,
        unfocusedLabelColor = TextSecondary,
        cursorColor = AccentGold
    )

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
                .fillMaxHeight(0.92f)
                .background(AmoledBlack)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 14.dp)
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (existingItem == null) "Create Manual Entry" else "Edit Entry Details",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = if (existingItem == null) "All categories supported \u00B7 custom creators & metadata"
                        else "Customize metadata, covers, categories & manual lock",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f), thickness = 0.6.dp)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CustomEntryMediaAndArtworkSection(
                    selectableTypes = selectableTypes,
                    selectedType = selectedType,
                    onSelectType = { selectedType = it },
                    previewCoverModel = previewCoverModel,
                    previewBannerModel = previewBannerModel,
                    coverUrlInput = coverUrlInput,
                    bannerUrlInput = bannerUrlInput,
                    title = title,
                    nativeTitle = nativeTitle,
                    originCountryCode = originCountryCode,
                    onPickCoverFile = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onPickBannerFile = { bannerPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onCoverUrlChange = {
                        coverUrlInput = it
                        pickedLocalCover = false
                        customCoverPath = null
                    },
                    onBannerUrlChange = {
                        bannerUrlInput = it
                        pickedLocalBanner = false
                        customBannerPath = null
                    },
                    onTitleChange = { title = it },
                    onNativeTitleChange = { nativeTitle = it },
                    onOriginCountryChange = { originCountryCode = it },
                    fieldColors = fieldColors
                )

                CustomEntryCreatorsAndProgressSection(
                    selectedType = selectedType,
                    primaryCreatorLabel = primaryCreatorLabel,
                    secondaryCreatorLabel = secondaryCreatorLabel,
                    formatPlaceholder = formatPlaceholder,
                    primaryCreator = primaryCreator,
                    secondaryCreator = secondaryCreator,
                    formatSubtype = formatSubtype,
                    releaseYear = releaseYear,
                    selectedStatus = selectedStatus,
                    selectedProgressUnit = selectedProgressUnit,
                    currentProgressStr = currentProgressStr,
                    totalProgressStr = totalProgressStr,
                    userRatingStr = userRatingStr,
                    onPrimaryCreatorChange = { primaryCreator = it },
                    onSecondaryCreatorChange = { secondaryCreator = it },
                    onFormatSubtypeChange = { formatSubtype = it },
                    onReleaseYearChange = { releaseYear = it },
                    onStatusChange = { selectedStatus = it },
                    onProgressUnitChange = { selectedProgressUnit = it },
                    onCurrentProgressChange = { currentProgressStr = it },
                    onTotalProgressChange = { totalProgressStr = it },
                    onUserRatingChange = { userRatingStr = it },
                    fieldColors = fieldColors
                )

                if (selectedType == MediaType.VISUAL_NOVEL) {
                    CustomEntryVnRoutesSection(
                        vnRouteDrafts = vnRouteDrafts,
                        onUpdateVnRouteDrafts = { vnRouteDrafts = it },
                        showAddRouteComposer = showAddRouteComposer,
                        onToggleShowAddRouteComposer = { showAddRouteComposer = !showAddRouteComposer },
                        draftRoutePhoto = draftRoutePhoto,
                        onPickDraftPhoto = { showDraftRoutePhotoPicker = true },
                        onEditDraftPhotoAt = { editingDraftPhotoIndex = it },
                        draftRouteName = draftRouteName,
                        onDraftRouteNameChange = { draftRouteName = it },
                        draftRouteType = draftRouteType,
                        onDraftRouteTypeChange = { draftRouteType = it },
                        draftRouteHours = draftRouteHours,
                        onDraftRouteHoursChange = { draftRouteHours = it },
                        draftRouteCompleted = draftRouteCompleted,
                        onToggleDraftCompleted = { draftRouteCompleted = !draftRouteCompleted },
                        draftRouteSpoiler = draftRouteSpoiler,
                        onToggleDraftSpoiler = { draftRouteSpoiler = !draftRouteSpoiler },
                        onResetDraftInputs = {
                            draftRouteName = ""
                            draftRouteHours = ""
                            draftRouteCompleted = false
                            draftRouteSpoiler = false
                            draftRoutePhoto = VnRoutePhotoSelection(null)
                        },
                        fieldColors = fieldColors
                    )
                }

                if (availableCategories.isNotEmpty() || onCreateCategory != null) {
                    CustomEntryCategoriesSection(
                        availableCategories = availableCategories,
                        selectedCustomCatIds = selectedCustomCatIds,
                        onToggleCategory = { catId ->
                            selectedCustomCatIds = if (catId in selectedCustomCatIds) selectedCustomCatIds - catId else selectedCustomCatIds + catId
                        },
                        onCreateCategory = onCreateCategory,
                        showNewCatInline = showNewCatInline,
                        onToggleNewCatInline = { showNewCatInline = !showNewCatInline },
                        newCatNameDraft = newCatNameDraft,
                        onNewCatNameDraftChange = { newCatNameDraft = it },
                        onCategoryCreated = { createdId ->
                            if (createdId > 0L) selectedCustomCatIds = selectedCustomCatIds + createdId
                        },
                        onResetNewCatDraft = {
                            newCatNameDraft = ""
                            showNewCatInline = false
                        }
                    )
                }

                OutlinedTextField(
                    value = categoryNames,
                    onValueChange = { categoryNames = it },
                    label = { Text("Genres / Tags (comma-separated)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = synopsis,
                    onValueChange = { synopsis = it },
                    label = { Text("Synopsis / Notes") },
                    minLines = 3,
                    maxLines = 6,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                val candidateParents = remember(linkableSeries, existingItemId) {
                    linkableSeries.filter { it.id > 0L && it.id != existingItemId }
                }
                val linkedParentSummary = remember(candidateParents, linkedParentMediaId) {
                    candidateParents.firstOrNull { it.id == linkedParentMediaId }
                }
                CustomEntrySeriesLinkAndLockSection(
                    linkedParentSummary = linkedParentSummary,
                    linkedParentMediaId = linkedParentMediaId,
                    showLinkBlock = candidateParents.isNotEmpty() || linkedParentMediaId != null,
                    linkedSeasonNumberStr = linkedSeasonNumberStr,
                    hasExistingItem = existingItem != null,
                    manualProtected = manualProtected,
                    onOpenParentPicker = { showParentPickerDialog = true },
                    onUnlinkParent = {
                        linkedParentMediaId = null
                        linkedSeasonNumberStr = ""
                    },
                    onLinkedSeasonNumberChange = { linkedSeasonNumberStr = it },
                    onManualProtectedChange = { manualProtected = it; protectionExplicitlyOff = !it },
                    fieldColors = fieldColors
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            val canSave = title.trim().isNotBlank()
            Button(
                onClick = {
                    val updated = buildUpdatedCustomEntry(
                        existingItem = existingItem,
                        selectedType = selectedType,
                        title = title,
                        nativeTitle = nativeTitle,
                        originCountryCode = originCountryCode,
                        primaryCreator = primaryCreator,
                        secondaryCreator = secondaryCreator,
                        formatSubtype = formatSubtype,
                        releaseYear = releaseYear,
                        selectedStatus = selectedStatus,
                        currentProgressStr = currentProgressStr,
                        totalProgressStr = totalProgressStr,
                        userRatingStr = userRatingStr,
                        categoryNames = categoryNames,
                        synopsis = synopsis,
                        initialCoverUrl = initialCoverUrl,
                        coverUrlInput = coverUrlInput,
                        customCoverPath = customCoverPath,
                        pickedLocalCover = pickedLocalCover,
                        initialBannerUrl = initialBannerUrl,
                        bannerUrlInput = bannerUrlInput,
                        customBannerPath = customBannerPath,
                        pickedLocalBanner = pickedLocalBanner,
                        manualProtected = manualProtected,
                        linkedParentMediaId = linkedParentMediaId,
                        linkedSeasonNumberStr = linkedSeasonNumberStr
                    )
                    val finalRoutes = if (selectedType == MediaType.VISUAL_NOVEL) {
                        val pendingName = draftRouteName.trim()
                        if (showAddRouteComposer && pendingName.isNotEmpty()) {
                            vnRouteDrafts + CustomVnRouteDraft(
                                routeName = pendingName,
                                routeType = draftRouteType,
                                imageUrl = draftRoutePhoto.imageUrl,
                                imageFocalX = draftRoutePhoto.focalX,
                                imageFocalY = draftRoutePhoto.focalY,
                                imageZoom = draftRoutePhoto.zoom,
                                playtimeHours = draftRouteHours.trim().toDoubleOrNull()?.takeIf { it > 0.0 },
                                isCompleted = draftRouteCompleted,
                                isSpoiler = draftRouteSpoiler
                            )
                        } else vnRouteDrafts
                    } else emptyList()
                    if (selectedType == MediaType.BOOK || selectedType == MediaType.NOVEL) {
                        onProgressUnitSelected?.invoke(selectedProgressUnit)
                    }
                    when {
                        onSaveFull != null -> onSaveFull(updated, selectedCustomCatIds, finalRoutes)
                        onSaveWithCategories != null -> onSaveWithCategories(updated, selectedCustomCatIds)
                        else -> onSave(updated)
                    }
                },
                enabled = canSave,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentGold,
                    contentColor = OnAccentColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = if (existingItem == null) "Save Manual Entry" else "Save Changes",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    val activeDraftEditIdx = editingDraftPhotoIndex
    if (showDraftRoutePhotoPicker || activeDraftEditIdx != null) {
        CustomEntryDraftRoutePhotoHost(
            existingItem = existingItem,
            title = title,
            selectedType = selectedType,
            coverUrlInput = coverUrlInput,
            bannerUrlInput = bannerUrlInput,
            customCoverPath = customCoverPath,
            customBannerPath = customBannerPath,
            vnMeta = vnMeta,
            vnRouteDrafts = vnRouteDrafts,
            activeDraftEditIdx = activeDraftEditIdx,
            draftRouteName = draftRouteName,
            draftRoutePhoto = draftRoutePhoto,
            onUpdateDrafts = { vnRouteDrafts = it },
            onUpdateDraftPhoto = { draftRoutePhoto = it },
            onDismiss = {
                showDraftRoutePhotoPicker = false
                editingDraftPhotoIndex = null
            }
        )
    }

    if (showParentPickerDialog) {
        CustomEntryParentPickerDialog(
            linkableSeries = linkableSeries,
            existingItemId = existingItemId,
            parentPickerQuery = parentPickerQuery,
            onQueryChange = { parentPickerQuery = it },
            linkedParentMediaId = linkedParentMediaId,
            fieldColors = fieldColors,
            onSelectParent = { id ->
                linkedParentMediaId = id
                if (linkedSeasonNumberStr.isBlank()) linkedSeasonNumberStr = "2"
                showParentPickerDialog = false
            },
            onDismiss = { showParentPickerDialog = false }
        )
    }
}
