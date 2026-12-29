package com.omnitrack.app.ui.screens.detail.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.ImageBitmap
import com.omnitrack.app.data.preferences.FallbackBackgroundStyle
import com.omnitrack.app.data.preferences.PresentationSettings
import com.omnitrack.app.ui.components.ArtworkBackdrop
import com.omnitrack.app.ui.components.CoverGlowBox
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.enrichment.EnrichmentRepository
import com.omnitrack.app.data.model.AnimeCharacterDetail
import com.omnitrack.app.data.model.AnimeCharacterItem
import com.omnitrack.app.data.model.AnimeCharacterVoiceActor
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.AnimeVoiceActorDetail
import com.omnitrack.app.data.model.VnCharacterProfile
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.model.parseVndbBbCodeSegments
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.components.AniListLink
import com.omnitrack.app.ui.components.AniListLinkType
import com.omnitrack.app.ui.components.AniListMarkdownText
import java.util.concurrent.ConcurrentHashMap
import com.omnitrack.app.ui.theme.AccentArctic
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.AmoledBlack
import com.omnitrack.app.ui.theme.GlassBorder
import com.omnitrack.app.ui.theme.SurfaceCard
import com.omnitrack.app.ui.theme.TextMuted
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

// Process-wide caches: back/reopen restores instantly, no spinner flash on restore.
private val characterDetailCache = ConcurrentHashMap<Long, AnimeCharacterDetail>()
private val staffDetailCache = ConcurrentHashMap<Long, AnimeVoiceActorDetail>()

private fun formatCompactNumber(num: Int?): String? {
    if (num == null || num <= 0) return null
    return if (num >= 1000) String.format("%.1fk", num / 1000f) else num.toString()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AnimeCharacterSheet(
    character: AnimeCharacterItem?,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    presentationSettings: PresentationSettings? = null,
    backdropBitmap: ImageBitmap? = null,
    backdropTargetUrl: String? = null,
    vnProfile: VnCharacterProfile? = null,
    vnSpoilerLevel: VnSpoilerLevel = VnSpoilerLevel.MINOR,
    onDismissRequest: () -> Unit,
    onOpenMediaPreview: ((RecommendationItem) -> Unit)? = null,
    onOpenStaff: ((AnimeStaffItem) -> Unit)? = null
) {
    if (character == null) return
    val context = LocalContext.current
    val enrichmentRepo = remember { EnrichmentRepository() }
    // Related-character navigation stack (inline bio links); back unwinds one level.
    var characterStack by remember(character.characterId) { mutableStateOf(listOf(character)) }
    val currentCharacter = characterStack.last()
    var photoViewer by remember { mutableStateOf<Pair<String, String>?>(null) }
    val savedScroll = remember { mutableMapOf<Long, Int>() }
    val savedExpanded = remember { mutableMapOf<Long, Boolean>() }
    val savedSpoilers = remember { mutableMapOf<Long, Boolean>() }

    var showingVoiceActor by remember { mutableStateOf(false) }
    var selectedStaffId by remember { mutableStateOf<Long?>(null) }
    var selectedStaffFallbackName by remember { mutableStateOf<String?>(null) }
    var selectedStaffFallbackImage by remember { mutableStateOf<String?>(null) }
    val charScrollState = rememberScrollState()
    val staffScrollState = rememberScrollState()

    var isLoading by remember { mutableStateOf(vnProfile == null && characterDetailCache[character.characterId] == null) }
    var detail by remember { mutableStateOf(characterDetailCache[character.characterId]) }
    var revealedBioSpoilers by remember(vnProfile?.vndbCharId, currentCharacter.characterId) { mutableStateOf<Set<Int>>(emptySet()) }
    var revealedTraitIds by remember(vnProfile?.vndbCharId, currentCharacter.characterId) { mutableStateOf<Set<String>>(emptySet()) }
    var revealAllTraits by remember(vnProfile?.vndbCharId, currentCharacter.characterId) { mutableStateOf(false) }

    LaunchedEffect(currentCharacter.characterId, vnProfile?.vndbCharId) {
        showingVoiceActor = false
        if (vnProfile != null) {
            isLoading = false
            detail = null
        } else {
            val cached = characterDetailCache[currentCharacter.characterId]
            if (cached != null) {
                detail = cached
                isLoading = false
            } else {
                isLoading = true
                detail = null
                val fetched = enrichmentRepo.fetchAnimeCharacterDetail(currentCharacter.characterId)
                if (fetched != null) characterDetailCache[currentCharacter.characterId] = fetched
                detail = fetched
                isLoading = false
            }
        }
        charScrollState.scrollTo(savedScroll[currentCharacter.characterId] ?: 0)
    }
    LaunchedEffect(charScrollState, currentCharacter.characterId) {
        androidx.compose.runtime.snapshotFlow { charScrollState.value }
            .collect { savedScroll[currentCharacter.characterId] = it }
    }
    fun openAniListLink(link: AniListLink): Boolean = when (link.type) {
        AniListLinkType.CHARACTER -> {
            if (link.id != currentCharacter.characterId) {
                characterStack = characterStack + AnimeCharacterItem(
                    characterId = link.id,
                    characterName = link.label.ifBlank { "Character" },
                    characterRole = "SUPPORT",
                    characterImageUrl = null
                )
            }
            true
        }
        AniListLinkType.STAFF -> {
            if (onOpenStaff != null) {
                onOpenStaff(AnimeStaffItem(staffId = link.id, name = link.label.ifBlank { "Staff" }, role = "Staff"))
            } else {
                selectedStaffId = link.id
                selectedStaffFallbackName = link.label.ifBlank { "Staff" }
                selectedStaffFallbackImage = null
                showingVoiceActor = true
            }
            true
        }
        AniListLinkType.ANIME, AniListLinkType.MANGA -> {
            if (onOpenMediaPreview == null) false else {
                onOpenMediaPreview(
                    RecommendationItem(
                        title = link.label.ifBlank { "Title" },
                        coverUrl = "",
                        mediaType = if (link.type == AniListLinkType.ANIME) MediaType.ANIME else MediaType.MANGA,
                        anilistId = link.id
                    )
                )
                true
            }
        }
    }

    photoViewer?.let { (url, name) ->
        ProfilePhotoViewer(imageUrl = url, title = name, onDismiss = { photoViewer = null })
    }
    InWindowBottomSheet(
        onDismiss = {
            when {
                photoViewer != null -> photoViewer = null
                showingVoiceActor -> showingVoiceActor = false
                characterStack.size > 1 -> characterStack = characterStack.dropLast(1)
                else -> onDismissRequest()
            }
        },
        isAtTop = { if (showingVoiceActor) staffScrollState.value == 0 else charScrollState.value == 0 },
        wrapHeightMax = 680.dp,
        showDragHandle = false
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .heightIn(max = 680.dp)
        ) {
            // Background presentation matching detail page
            when (presentationSettings?.fallbackBackgroundStyle) {
                FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                    ArtworkBackdrop(
                        image = backdropBitmap,
                        modifier = Modifier.matchParentSize()
                    )
                    Box(modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                FallbackBackgroundStyle.DOMINANT_COLOR -> {
                    CoverGlowBox(
                        imageUrl = backdropTargetUrl,
                        modifier = Modifier.matchParentSize()
                    ) {}
                    Box(modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                else -> {
                    Box(modifier = Modifier.matchParentSize().background(AmoledBlack))
                }
            }

            Box(modifier = Modifier.fillMaxWidth().wrapContentHeight()) {
                if (showingVoiceActor && (selectedStaffId != null || currentCharacter.voiceActorId != null)) {
                    StaffDetailContent(
                        staffId = selectedStaffId ?: currentCharacter.voiceActorId ?: 0L,
                        fallbackName = selectedStaffFallbackName ?: currentCharacter.voiceActorName ?: "Voice Actor",
                        fallbackImageUrl = selectedStaffFallbackImage ?: currentCharacter.voiceActorImageUrl,
                        scrollState = staffScrollState,
                        onBack = { showingVoiceActor = false },
                        onOpenMedia = { item -> onOpenMediaPreview?.invoke(item) },
                        onOpenPhoto = { url, name -> photoViewer = url to name },
                        onAniListLinkClick = { link -> openAniListLink(link) }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(charScrollState)
                            .padding(vertical = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                // Character Header (100% Unboxed)
                val headerImageUrl = vnProfile?.imageUrl ?: detail?.imageUrl ?: currentCharacter.characterImageUrl
                val headerName = vnProfile?.name ?: detail?.name ?: currentCharacter.characterName
                val headerNativeName = vnProfile?.nativeName ?: detail?.nativeName
                val headerRoleLabel = if (vnProfile != null) {
                    when (vnProfile.role.lowercase()) {
                        "main" -> "PROTAGONIST"
                        "primary" -> "MAIN HEROINE"
                        "side" -> "SIDE CHARACTER"
                        else -> "SUPPORTING CHARACTER"
                    }
                } else {
                    if (currentCharacter.characterRole == "MAIN") "MAIN CHARACTER" else "SUPPORTING CHARACTER"
                }
                val isLeadRole = if (vnProfile != null) {
                    vnProfile.role.lowercase() in listOf("main", "primary")
                } else {
                    currentCharacter.characterRole == "MAIN"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(headerImageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = headerName,
                        modifier = Modifier
                            .width(84.dp)
                            .height(112.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                            .clickable(enabled = !headerImageUrl.isNullOrBlank()) {
                                headerImageUrl?.let { photoViewer = it to headerName }
                            },
                        contentScale = ContentScale.Crop
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = headerName,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!headerNativeName.isNullOrBlank()) {
                            Text(
                                text = headerNativeName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Normal,
                                color = TextSecondary
                            )
                        }

                        // Unboxed Role Label
                        Text(
                            text = headerRoleLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isLeadRole) AccentArctic else TextMuted,
                            letterSpacing = 0.4.sp
                        )
                    }
                }

                // 100% Unboxed Vitals (NO BOXES / NO CHIPS)
                val vitalsList = if (vnProfile != null) {
                    buildList {
                        vnProfile.heightCm?.takeIf { it > 0 }?.let { add("$it cm") }
                        vnProfile.weightKg?.takeIf { it > 0 }?.let { add("$it kg") }
                        vnProfile.birthday?.takeIf { it.isNotBlank() }?.let { add(it) }
                        vnProfile.bloodType?.takeIf { it.isNotBlank() }?.let { add("Type ${it.uppercase()}") }
                        vnProfile.age?.takeIf { it > 0 }?.let { add("$it yrs") }
                        vnProfile.sex?.takeIf { it.isNotBlank() }?.lowercase()?.let { sx ->
                            when (sx) {
                                "f" -> add("Female")
                                "m" -> add("Male")
                                "b" -> add("Both")
                            }
                        }
                    }
                } else {
                    buildList {
                        detail?.age?.takeIf { it.isNotBlank() }?.let { add("$it yrs") }
                        detail?.gender?.takeIf { it.isNotBlank() }?.let { add(it) }
                        detail?.dateOfBirth?.takeIf { it.isNotBlank() }?.let { add(it) }
                        detail?.bloodType?.takeIf { it.isNotBlank() }?.let { add("Blood $it") }
                        formatCompactNumber(detail?.favourites)?.let { add("$it favorites") }
                    }
                }
                if (vitalsList.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = vitalsList.joinToString("  •  "),
                            fontSize = 12.sp,
                            color = TextSecondary,
                            lineHeight = 16.sp
                        )
                        val altNames = detail?.alternativeNames.orEmpty()
                        if (altNames.isNotEmpty()) {
                            Text(
                                text = "AKA: ${altNames.take(4).joinToString(", ")}",
                                fontSize = 11.sp,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Voice Actors Section (Supports multiple languages or fallback VA)
                val voiceActors = detail?.voiceActors.orEmpty()
                val hasVa = voiceActors.isNotEmpty() || !currentCharacter.voiceActorName.isNullOrBlank()

                if (voiceActors.size > 1) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Voice Actors",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )

                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(voiceActors, key = { it.staffId }) { va ->
                                Row(
                                    modifier = Modifier
                                        .clickable {
                                            if (onOpenStaff != null) {
                                                onOpenStaff(
                                                    AnimeStaffItem(
                                                        staffId = va.staffId,
                                                        name = va.name,
                                                        role = "Voice Actor (${va.language})",
                                                        imageUrl = va.imageUrl
                                                    )
                                                )
                                            } else {
                                                selectedStaffId = va.staffId
                                                selectedStaffFallbackName = va.name
                                                selectedStaffFallbackImage = va.imageUrl
                                                showingVoiceActor = true
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(va.imageUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = va.name,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .border(1.dp, GlassBorder, CircleShape)
                                            .clickable(enabled = !va.imageUrl.isNullOrBlank()) {
                                                va.imageUrl?.let { photoViewer = it to va.name }
                                            },
                                        contentScale = ContentScale.Crop
                                    )

                                    Column {
                                        Text(
                                            text = va.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = va.language,
                                            fontSize = 11.5.sp,
                                            color = AccentArctic,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (hasVa) {
                    val singleVa = voiceActors.firstOrNull()
                    val vaName = singleVa?.name ?: currentCharacter.voiceActorName!!
                    val vaImage = singleVa?.imageUrl ?: currentCharacter.voiceActorImageUrl
                    val vaLang = singleVa?.language ?: currentCharacter.voiceActorLanguage
                    val vaId = singleVa?.staffId ?: currentCharacter.voiceActorId

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = vaId != null && vnProfile == null) {
                                if (onOpenStaff != null && vaId != null) {
                                    onOpenStaff(
                                        AnimeStaffItem(
                                            staffId = vaId,
                                            name = vaName,
                                            role = vaLang?.let { "Voice Actor ($it)" } ?: "Voice Actor",
                                            imageUrl = vaImage
                                        )
                                    )
                                } else {
                                    selectedStaffId = vaId
                                    selectedStaffFallbackName = vaName
                                    selectedStaffFallbackImage = vaImage
                                    showingVoiceActor = true
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(vaImage)
                                .crossfade(true)
                                .build(),
                            contentDescription = vaName,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .border(1.dp, GlassBorder, CircleShape)
                                .clickable(enabled = !vaImage.isNullOrBlank()) {
                                    vaImage?.let { photoViewer = it to vaName }
                                },
                            contentScale = ContentScale.Crop
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = vaName,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Voice Actor • $vaLang",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary
                            )
                        }

                        if (vaId != null && vnProfile == null) {
                            Text(
                                text = "›",
                                fontSize = 22.sp,
                                color = TextMuted,
                                fontWeight = FontWeight.Light
                            )
                        }
                    }
                }

                // Loading Spinner while detail is loading
                if (isLoading && detail == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = AccentArctic,
                            strokeWidth = 2.dp
                        )
                    }
                }

                // Biography Section with Clickable Markdown / Spoilers
                val vnBio = vnProfile?.description?.takeIf { it.isNotBlank() }
                val biography = vnBio ?: detail?.biography
                if (!biography.isNullOrBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "About",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )

                        if (vnProfile != null) {
                            val segments = remember(biography) { parseVndbBbCodeSegments(biography) }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                segments.forEachIndexed { idx, (segText, isSpoilerSeg) ->
                                    if (isSpoilerSeg && vnSpoilerLevel != VnSpoilerLevel.ALL && idx !in revealedBioSpoilers) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.White.copy(alpha = 0.06f))
                                                .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(6.dp))
                                                .clickable { revealedBioSpoilers = revealedBioSpoilers + idx }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text(
                                                text = "Spoiler — tap to reveal",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = TextSecondary
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = segText.trim(),
                                            fontSize = 13.5.sp,
                                            lineHeight = 20.sp,
                                            color = TextPrimary.copy(alpha = 0.90f)
                                        )
                                    }
                                }
                            }
                        } else {
                            AniListMarkdownText(
                                text = biography,
                                collapsedMaxLines = 4,
                                onAniListLinkClick = { link -> openAniListLink(link) },
                                expandedState = savedExpanded[currentCharacter.characterId] ?: false,
                                onExpandedChange = { savedExpanded[currentCharacter.characterId] = it },
                                revealSpoilersState = savedSpoilers[currentCharacter.characterId] ?: false,
                                onRevealSpoilersChange = { savedSpoilers[currentCharacter.characterId] = it }
                            )
                        }
                    }
                }

                // VNDB Character Traits (Flat Tokens, Zero Pills)
                val vnTraits = vnProfile?.traits.orEmpty()
                if (vnTraits.isNotEmpty()) {
                    val hasHiddenTraits = vnTraits.any { it.spoilerLevel > vnSpoilerLevel.level }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Traits",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            if (hasHiddenTraits) {
                                Text(
                                    text = if (revealAllTraits) "Hide Spoilers" else "Reveal Spoilers",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.70f),
                                    modifier = Modifier.clickable { revealAllTraits = !revealAllTraits }
                                )
                            }
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            vnTraits.forEach { trait ->
                                val isMasked = trait.spoilerLevel > vnSpoilerLevel.level &&
                                    !revealAllTraits &&
                                    trait.id !in revealedTraitIds
                                val traitLabel = buildString {
                                    trait.groupName?.takeIf { it.isNotBlank() }?.let { grp ->
                                        append(grp)
                                        append(": ")
                                    }
                                    append(trait.name)
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                                        .clickable(enabled = isMasked) {
                                            revealedTraitIds = revealedTraitIds + trait.id
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = traitLabel,
                                        fontSize = 12.sp,
                                        color = if (isMasked) Color.White.copy(alpha = 0.65f) else TextPrimary,
                                        modifier = if (isMasked) Modifier.blur(6.dp) else Modifier
                                    )
                                }
                            }
                        }
                    }
                }

                // Appearances Rail (100% Unboxed Poster Art)
                val appearances = detail?.appearances.orEmpty()
                if (appearances.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Appearances",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )

                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(appearances, key = { index, it -> "${it.id}_${it.title}_$index" }) { _, appItem ->
                                Column(
                                    modifier = Modifier
                                        .width(96.dp)
                                        .clickable {
                                            onOpenMediaPreview?.invoke(
                                                RecommendationItem(
                                                    title = appItem.title,
                                                    coverUrl = appItem.coverUrl,
                                                    bannerUrl = appItem.bannerUrl,
                                                    mediaType = appItem.mediaType,
                                                    rating = appItem.score,
                                                    tmdbId = null,
                                                    anilistId = appItem.id,
                                                    malId = appItem.malId,
                                                    releaseYear = if (!appItem.releaseYear.isNullOrBlank()) "${appItem.releaseYear} • ${appItem.characterRole}" else appItem.characterRole
                                                )
                                            )
                                        },
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(2f / 3f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(appItem.coverUrl)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = appItem.title,
                                            modifier = Modifier.matchParentSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }

                                    Text(
                                        text = appItem.title,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    val yearRole = if (!appItem.releaseYear.isNullOrBlank()) "${appItem.releaseYear} • ${appItem.format}" else appItem.format
                                    Text(
                                        text = yearRole,
                                        fontSize = 10.sp,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}
}

/**
 * Standalone BottomSheet for viewing any Staff member (Director, Music, Creator, Voice Actor).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeStaffSheet(
    staff: AnimeStaffItem?,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    presentationSettings: PresentationSettings? = null,
    backdropBitmap: ImageBitmap? = null,
    backdropTargetUrl: String? = null,
    onDismissRequest: () -> Unit,
    onOpenMediaPreview: ((RecommendationItem) -> Unit)? = null
) {
    if (staff == null) return
    val staffScrollState = rememberScrollState()
    var staffPhotoViewer by remember { mutableStateOf<Pair<String, String>?>(null) }
    staffPhotoViewer?.let { (url, name) ->
        ProfilePhotoViewer(imageUrl = url, title = name, onDismiss = { staffPhotoViewer = null })
    }

    InWindowBottomSheet(
        onDismiss = onDismissRequest,
        isAtTop = { staffScrollState.value == 0 },
        wrapHeightMax = 680.dp,
        showDragHandle = false
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .heightIn(max = 680.dp)
        ) {
            // Background presentation matching detail page
            when (presentationSettings?.fallbackBackgroundStyle) {
                FallbackBackgroundStyle.CINEMATIC_BLUR -> {
                    ArtworkBackdrop(
                        image = backdropBitmap,
                        modifier = Modifier.matchParentSize()
                    )
                    Box(modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                FallbackBackgroundStyle.DOMINANT_COLOR -> {
                    CoverGlowBox(
                        imageUrl = backdropTargetUrl,
                        modifier = Modifier.matchParentSize()
                    ) {}
                    Box(modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
                }
                else -> {
                    Box(modifier = Modifier.matchParentSize().background(AmoledBlack))
                }
            }

            Box(modifier = Modifier.fillMaxWidth().wrapContentHeight()) {
                StaffDetailContent(
                    staffId = staff.staffId,
                    fallbackName = staff.name,
                    fallbackImageUrl = staff.imageUrl,
                    scrollState = staffScrollState,
                    onBack = null,
                    onOpenMedia = { item -> onOpenMediaPreview?.invoke(item) },
                    onOpenPhoto = { url, name -> staffPhotoViewer = url to name },
                    onAniListLinkClick = { link ->
                        when (link.type) {
                            AniListLinkType.ANIME, AniListLinkType.MANGA -> {
                                if (onOpenMediaPreview == null) false else {
                                    onOpenMediaPreview(
                                        RecommendationItem(
                                            title = link.label.ifBlank { "Title" },
                                            coverUrl = "",
                                            mediaType = if (link.type == AniListLinkType.ANIME) MediaType.ANIME else MediaType.MANGA,
                                            anilistId = link.id
                                        )
                                    )
                                    true
                                }
                            }
                            else -> false
                        }
                    }
                )
            }
        }
    }
}

/**
 * 100% Unboxed AMOLED Staff Profile Content (both standalone & in-character transition).
 */
@Composable
private fun StaffDetailContent(
    staffId: Long,
    fallbackName: String,
    fallbackImageUrl: String?,
    scrollState: androidx.compose.foundation.ScrollState = rememberScrollState(),
    onBack: (() -> Unit)? = null,
    onOpenMedia: (RecommendationItem) -> Unit,
    onOpenPhoto: ((String, String) -> Unit)? = null,
    onAniListLinkClick: ((AniListLink) -> Boolean)? = null
) {
    val context = LocalContext.current
    val enrichmentRepo = remember { EnrichmentRepository() }
    var isLoading by remember(staffId) { mutableStateOf(staffDetailCache[staffId] == null) }
    var detail by remember(staffId) { mutableStateOf(staffDetailCache[staffId]) }

    LaunchedEffect(staffId) {
        val cached = staffDetailCache[staffId]
        if (cached != null) {
            detail = cached
            isLoading = false
        } else {
            isLoading = true
            val fetched = enrichmentRepo.fetchVoiceActorDetails(staffId)
            if (fetched != null) staffDetailCache[staffId] = fetched
            detail = fetched
            isLoading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Back Navigation Button (if transitioning from character)
        if (onBack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onBack() }
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "‹",
                    fontSize = 22.sp,
                    color = AccentArctic,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Back to Character",
                    fontSize = 14.sp,
                    color = AccentArctic,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Staff Profile Header (100% Unboxed)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(detail?.imageUrl ?: fallbackImageUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = detail?.name ?: fallbackName,
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, GlassBorder, CircleShape)
                    .clickable(enabled = !(detail?.imageUrl ?: fallbackImageUrl).isNullOrBlank()) {
                        (detail?.imageUrl ?: fallbackImageUrl)?.let {
                            onOpenPhoto?.invoke(it, detail?.name ?: fallbackName)
                        }
                    },
                contentScale = ContentScale.Crop
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = detail?.name ?: fallbackName,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val nativeName = detail?.nativeName
                if (!nativeName.isNullOrBlank()) {
                    Text(
                        text = nativeName,
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }

                val primaryOcc = detail?.primaryOccupations.orEmpty()
                if (primaryOcc.isNotEmpty()) {
                    Text(
                        text = primaryOcc.joinToString(" • "),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentArctic
                    )
                }
            }
        }

        // 100% Unboxed Vitals (NO BOXES / NO CHIPS)
        val vitalsList = buildList {
            detail?.age?.let { add("$it yrs") }
            detail?.gender?.takeIf { it.isNotBlank() }?.let { add(it) }
            detail?.dateOfBirth?.takeIf { it.isNotBlank() }?.let { add("Born $it") }
            detail?.dateOfDeath?.takeIf { it.isNotBlank() }?.let { add("Died $it") }
            detail?.homeTown?.takeIf { it.isNotBlank() }?.let { add(it) }
            detail?.yearsActive?.takeIf { it.isNotBlank() }?.let { add("Active $it") }
            detail?.bloodType?.takeIf { it.isNotBlank() }?.let { add("Blood $it") }
            detail?.language?.takeIf { it.isNotBlank() }?.let { add(it) }
            formatCompactNumber(detail?.favourites)?.let { add("$it favorites") }
        }
        if (vitalsList.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = vitalsList.joinToString("  •  "),
                    fontSize = 12.sp,
                    color = TextSecondary,
                    lineHeight = 16.sp
                )
                val altNames = detail?.alternativeNames.orEmpty()
                if (altNames.isNotEmpty()) {
                    Text(
                        text = "AKA: ${altNames.take(4).joinToString(", ")}",
                        fontSize = 11.sp,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Loading spinner while details load
        if (isLoading && detail == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = AccentArctic,
                    strokeWidth = 2.dp
                )
            }
        }

        // Biography with Clickable Links
        val bioText = detail?.biography
        if (!bioText.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Biography",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )

                AniListMarkdownText(
                    text = bioText,
                    collapsedMaxLines = 4,
                    onAniListLinkClick = onAniListLinkClick
                )
            }
        }

        // Production Credits Rail (Director, Music, Creator, etc.)
        val productions = detail?.productionCredits.orEmpty()
        if (productions.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Production Credits",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(productions, key = { index, it -> "${it.mediaId}_${it.staffRole}_$index" }) { _, prodItem ->
                        Column(
                            modifier = Modifier
                                .width(96.dp)
                                .clickable {
                                    val rec = RecommendationItem(
                                        title = prodItem.mediaTitle,
                                        coverUrl = prodItem.mediaCoverUrl ?: "",
                                        bannerUrl = prodItem.mediaCoverUrl,
                                        mediaType = prodItem.mediaType,
                                        rating = null,
                                        tmdbId = null,
                                        anilistId = prodItem.mediaId,
                                        malId = null,
                                        releaseYear = prodItem.mediaYear?.toString()
                                    )
                                    onOpenMedia(rec)
                                },
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                            ) {
                                if (!prodItem.mediaCoverUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(prodItem.mediaCoverUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = prodItem.mediaTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize()
                                    )
                                }
                            }

                            Text(
                                text = prodItem.mediaTitle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = prodItem.staffRole,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentArctic,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            val metaStr = buildList {
                                prodItem.mediaFormat?.let { add(it) }
                                prodItem.mediaYear?.let { add(it.toString()) }
                            }.joinToString(" • ")

                            if (metaStr.isNotBlank()) {
                                Text(
                                    text = metaStr,
                                    fontSize = 10.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Voiced Characters Rail (Unboxed with Paired Art)
        val roles = detail?.roles.orEmpty()
        if (roles.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Voiced Characters",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(roles, key = { index, it -> "${it.mediaId}_${it.characterId}_$index" }) { _, roleItem ->
                        Column(
                            modifier = Modifier
                                .width(96.dp)
                                .clickable {
                                    val rec = RecommendationItem(
                                        title = roleItem.mediaTitle,
                                        coverUrl = roleItem.mediaCoverUrl ?: "",
                                        bannerUrl = roleItem.mediaCoverUrl,
                                        mediaType = roleItem.mediaType,
                                        rating = null,
                                        tmdbId = null,
                                        anilistId = roleItem.mediaId,
                                        malId = null,
                                        releaseYear = roleItem.mediaYear?.toString()
                                    )
                                    onOpenMedia(rec)
                                },
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(96.dp)
                                    .height(138.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(SurfaceCard)
                                        .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                                ) {
                                    if (!roleItem.mediaCoverUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(roleItem.mediaCoverUrl)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = roleItem.mediaTitle,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize()
                                        )
                                    }
                                }

                                if (!roleItem.characterImageUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(roleItem.characterImageUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = roleItem.characterName,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .align(Alignment.BottomEnd)
                                            .padding(2.dp)
                                            .clip(CircleShape)
                                            .border(1.5.dp, Color(0xFF000000), CircleShape)
                                            .clickable {
                                                roleItem.characterImageUrl?.let {
                                                    onOpenPhoto?.invoke(it, roleItem.characterName)
                                                }
                                            },
                                        contentScale = ContentScale.Crop
                                    )
                                }
                            }

                            Text(
                                text = roleItem.characterName,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Text(
                                text = roleItem.mediaTitle,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Normal,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
