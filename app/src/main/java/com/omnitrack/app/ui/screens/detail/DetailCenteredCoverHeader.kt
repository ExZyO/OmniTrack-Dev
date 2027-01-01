package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.ComicDetailMeta
import com.omnitrack.app.data.model.ComicFormat
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.ui.components.CoverArtworkCacheKeys
import com.omnitrack.app.ui.components.EditorialTypographicCover
import com.omnitrack.app.ui.components.FanficTypographicCover
import com.omnitrack.app.ui.components.resolveEditorialCoverBadge
import com.omnitrack.app.ui.components.shouldUseEditorialCoverFallback
import com.omnitrack.app.data.artwork.ArtworkModelResolver
import com.omnitrack.app.ui.screens.detail.components.NuvioRatingsRow
import com.omnitrack.app.ui.screens.detail.components.RatingBadgeData
import com.omnitrack.app.data.model.BookDetailMeta
import com.omnitrack.app.data.model.GameDetailMeta
import com.omnitrack.app.data.model.VnDetailMeta
import com.omnitrack.app.ui.theme.AccentGold
import com.omnitrack.app.ui.theme.TextPrimary
import com.omnitrack.app.ui.theme.TextSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailCenteredCoverHeroSection(
    item: com.omnitrack.app.data.db.entity.MediaItemEntity,
    coverImageModel: Any?,
    novelDetailMeta: NovelDetailMeta = NovelDetailMeta(),
    vnDetailMeta: VnDetailMeta = VnDetailMeta(),
    gameDetailMeta: GameDetailMeta = GameDetailMeta(),
    bookDetailMeta: BookDetailMeta = BookDetailMeta(),
    comicDetailMeta: ComicDetailMeta = ComicDetailMeta(),
    hiddenRatingSources: Set<String> = emptySet(),
    onLongPressRatingBadge: ((RatingBadgeData) -> Unit)? = null,
    showInlineOptionsButton: Boolean = false,
    onCoverClick: () -> Unit,
    onCoverLongClick: (() -> Unit)? = null,
    onToggleTitle: (() -> Unit)? = null,
    onSearchInDiscover: (String) -> Unit = {},
    onAuthorClick: ((String) -> Unit)? = null,
    onAuthorLongClick: ((String) -> Unit)? = null,
    onOptionsClick: () -> Unit,
    onEditProgress: () -> Unit,
    onEditStatus: () -> Unit,
    onEditScore: () -> Unit,
    onOpenTrackers: () -> Unit,
    isPreviewMode: Boolean = false,
    onAddToLibrary: () -> Unit = {}
) {
    val context = LocalContext.current
    // Same source as UnboxedStatsRow (0/8 VOLUMES) so subtitle unit cannot disagree.
    val headerPrefManager = remember(context) {
        (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.preferenceManager
    }
    val perEntryProgressUnits by remember(headerPrefManager) {
        headerPrefManager?.perEntryProgressUnits ?: kotlinx.coroutines.flow.flowOf(emptyMap())
    }.collectAsState(
        initial = com.omnitrack.app.data.preferences.PreferenceManager.cachedPerEntryProgressUnits
    )
    val entryProgressUnit = remember(item.id, perEntryProgressUnits) {
        item.id.takeIf { it > 0L }?.let { perEntryProgressUnits[it] }
    }
    val isEditorialBookLike = item.mediaType in setOf(MediaType.BOOK, MediaType.COMIC, MediaType.FANFICTION)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(44.dp))

        // Centered 2:3 Cover Art with Subtle Radial Ambient Glow
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(220.dp, 260.dp)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                AccentGold.copy(alpha = 0.14f),
                                Color.Transparent
                            )
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .width(158.dp)
                    .height(238.dp)
                    .shadow(24.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .combinedClickable(
                        onClick = { onCoverClick() },
                        onLongClick = { onCoverLongClick?.invoke() }
                    )
            ) {
                val hasJacketImg = coverImageModel != null && (coverImageModel !is String || coverImageModel.isNotBlank())
                if (item.mediaType == MediaType.FANFICTION && !hasJacketImg) {
                    FanficTypographicCover(
                        title = item.title,
                        author = item.bookAuthor,
                        primaryFandom = item.fanficPrimaryFandom,
                        sourceSite = item.fanficSourceSite,
                        ratingCode = item.fanficRating,
                        wordCount = item.fanficWordCount,
                        isCrossover = item.fanficIsCrossover,
                        compact = false,
                        isBlurred = false
                    )
                } else {
                    val healedCover = com.omnitrack.app.data.artwork.CoverAutoHealManager.rememberHealedCoverUrl(
                        url1 = item.customCoverPath,
                        url2 = item.coverUrl,
                        itemKey = com.omnitrack.app.data.artwork.CoverAutoHealManager.itemKeyForEntity(item)
                    )
                    val coverCandidates = remember(healedCover, coverImageModel, item.coverUrl) {
                        buildList {
                            healedCover?.takeIf { it.isNotBlank() }?.let { healed ->
                                (ArtworkModelResolver.toCoilModel(healed) ?: healed).let { m ->
                                    if (!contains(m)) add(m)
                                }
                            }
                            if (coverImageModel != null && (coverImageModel !is String || coverImageModel.isNotBlank())) {
                                if (!contains(coverImageModel)) add(coverImageModel)
                            }
                            ArtworkModelResolver.toCoilModel(item.coverUrl)?.let { m ->
                                if (!contains(m)) add(m)
                            }
                            item.coverUrl.trim().takeIf { it.isNotBlank() }?.let { raw ->
                                if (!contains(raw)) add(raw)
                            }
                        }
                    }
                    var coverAttempt by remember(coverCandidates) { mutableIntStateOf(0) }
                    val activeCoverModel = coverCandidates.getOrNull(coverAttempt) ?: coverImageModel
                    var centeredCoverFailed by remember(activeCoverModel) { mutableStateOf(false) }
                    val hasCenteredRenderableCover = activeCoverModel != null &&
                        (activeCoverModel !is String || activeCoverModel.isNotBlank()) &&
                        !centeredCoverFailed
                    LaunchedEffect(activeCoverModel, healedCover, item.id, item.mediaType) {
                        val isBlankCover = activeCoverModel == null || (activeCoverModel is String && activeCoverModel.isBlank())
                        if (isBlankCover && healedCover == null && item.mediaType != MediaType.FANFICTION) {
                            if (item.id > 0L) {
                                com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealLibraryCover(
                                    context = context,
                                    mediaId = item.id,
                                    failedUrl = item.customCoverPath ?: item.coverUrl
                                )
                            } else {
                                com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealExternalCover(
                                    context = context,
                                    request = with(com.omnitrack.app.data.artwork.CoverAutoHealManager) {
                                        com.omnitrack.app.data.artwork.ExternalCoverHealRequest(
                                            title = item.title,
                                            mediaType = item.mediaType,
                                            nativeTitle = item.nativeTitle,
                                            originCountry = item.originCountry,
                                            anilistId = item.anilistId,
                                            malId = item.malId,
                                            tmdbId = item.tmdbId,
                                            mangadexId = item.mangadexId,
                                            vndbId = item.vndbId,
                                            steamAppId = item.steamAppId,
                                            openLibraryId = item.openLibraryId,
                                            bookAuthor = item.bookAuthor,
                                            comicVineId = item.comicVineId,
                                            failedUrl = item.coverUrl
                                        )
                                    }
                                )
                            }
                        }
                    }
                    if (!hasCenteredRenderableCover && shouldUseEditorialCoverFallback(
                            mediaType = item.mediaType,
                            isCustomEntry = item.isCustomEntry,
                            localEpubUri = item.localEpubUri,
                            localEpubFolderId = item.localEpubFolderId,
                            platform = item.platform
                        )
                    ) {
                        EditorialTypographicCover(
                            title = item.title,
                            author = item.bookAuthor,
                            badgeLabel = resolveEditorialCoverBadge(
                                mediaType = item.mediaType,
                                isCustomEntry = item.isCustomEntry,
                                localEpubUri = item.localEpubUri,
                                platform = item.platform
                            ),
                            footerLabel = item.mediaType.displayName,
                            compact = false
                        )
                    } else {
                        val centeredSlotKey = remember(activeCoverModel, item.customCoverPath, item.coverUrl) {
                            CoverArtworkCacheKeys.getSlotKey(item.customCoverPath)
                                ?: CoverArtworkCacheKeys.getSlotKey(item.coverUrl)
                                ?: CoverArtworkCacheKeys.getSlotKey(activeCoverModel as? String)
                        }
                        val centeredCoverReq = remember(activeCoverModel, context, centeredSlotKey) {
                            ImageRequest.Builder(context)
                                .data(activeCoverModel)
                                .size(2048, 2048)
                                .scale(coil3.size.Scale.FIT)
                                .precision(coil3.size.Precision.INEXACT)
                                .placeholderMemoryCacheKey(centeredSlotKey)
                                .crossfade(false)
                                .build()
                        }
                        key(activeCoverModel) {
                        AsyncImage(
                            model = centeredCoverReq,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            onSuccess = { state ->
                                CoverArtworkCacheKeys.recordSlotKey(
                                    item.customCoverPath?.takeIf { it.isNotBlank() && it != "NONE" } ?: item.coverUrl,
                                    state.result.memoryCacheKey
                                )
                            },
                            onError = {
                                (activeCoverModel as? String)?.takeIf { it.startsWith("http", ignoreCase = true) }?.let { badUrl ->
                                    (context.applicationContext as? com.omnitrack.app.OmniTrackApplication)?.coverCache?.deleteCover(badUrl)
                                }
                                if (coverAttempt + 1 < coverCandidates.size) {
                                    coverAttempt += 1
                                } else {
                                    centeredCoverFailed = true
                                    if (item.id > 0L) {
                                        com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealLibraryCover(
                                            context = context,
                                            mediaId = item.id,
                                            failedUrl = (activeCoverModel as? String) ?: item.customCoverPath ?: item.coverUrl
                                        )
                                    } else if (item.mediaType != MediaType.FANFICTION) {
                                        com.omnitrack.app.data.artwork.CoverAutoHealManager.requestHealExternalCover(
                                            context = context,
                                            request = com.omnitrack.app.data.artwork.ExternalCoverHealRequest(
                                                title = item.title,
                                                mediaType = item.mediaType,
                                                nativeTitle = item.nativeTitle,
                                                originCountry = item.originCountry,
                                                anilistId = item.anilistId,
                                                malId = item.malId,
                                                tmdbId = item.tmdbId,
                                                mangadexId = item.mangadexId,
                                                vndbId = item.vndbId,
                                                steamAppId = item.steamAppId,
                                                openLibraryId = item.openLibraryId,
                                                bookAuthor = item.bookAuthor,
                                                comicVineId = item.comicVineId,
                                                failedUrl = (activeCoverModel as? String) ?: item.coverUrl
                                            )
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        }
                    }
                }
                if (isEditorialBookLike) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Color.White.copy(alpha = 0.24f),
                                    0.04f to Color.White.copy(alpha = 0.06f),
                                    0.10f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = 0.10f)
                                )
                            )
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                )
            }
        }

        // Centered Title, Native Title, Author/Studio, Metadata & Ratings
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (showInlineOptionsButton) Modifier.padding(horizontal = 40.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = item.title,
                    color = TextPrimary,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 28.sp,
                    maxLines = 3,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { onSearchInDiscover(item.title) },
                            onLongClick = { onToggleTitle?.invoke() }
                        )
                )
                if (!item.nativeTitle.isNullOrBlank()) {
                    Text(
                        text = item.nativeTitle,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                val creditSub = when (item.mediaType) {
                    MediaType.COMIC -> comicDetailMeta.publisher ?: item.comicPublisher ?: item.bookAuthor
                    MediaType.FANFICTION -> item.bookAuthor?.let { "by $it" } ?: item.fanficPrimaryFandom
                    MediaType.BOOK -> (bookDetailMeta.authorName ?: item.bookAuthor)?.let { "by $it" }
                    else -> item.bookAuthor?.let { "by $it" } ?: item.studioOrNetwork
                }
                if (!creditSub.isNullOrBlank()) {
                    val cleanCreator = creditSub.removePrefix("by ").trim()
                    val isClickableCredit = creditSub.startsWith("by ") ||
                        (item.mediaType in setOf(MediaType.BOOK, MediaType.FANFICTION) && !item.bookAuthor.isNullOrBlank())
                    Text(
                        text = creditSub,
                        color = AccentGold,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        modifier = if (isClickableCredit) {
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .combinedClickable(
                                    onClick = { onAuthorClick?.invoke(cleanCreator) },
                                    onLongClick = { onAuthorLongClick?.invoke(cleanCreator) }
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        } else Modifier
                    )
                }
                val centeredTypeBadge = when (item.mediaType) {
                    MediaType.MANGA -> com.omnitrack.app.ui.screens.home.inferMangaSubtype(item.originCountry, item.nativeTitle).uppercase()
                    MediaType.NOVEL -> {
                        val sub = com.omnitrack.app.ui.screens.home.inferNovelSubtype(
                            item.platform, item.originCountry, item.anilistId, item.malId, item.totalProgress, item.title
                        )
                        if (sub == "LIGHT_NOVEL") "LIGHT NOVEL" else "WEB NOVEL"
                    }
                    MediaType.COMIC -> item.comicFormat?.let { ComicFormat.fromName(it).label.uppercase() } ?: "COMICS"
                    MediaType.FANFICTION -> com.omnitrack.app.data.model.FanficSite.fromCode(item.fanficSourceSite).displayName.uppercase()
                    MediaType.BOOK -> bookDetailMeta.literaryForm?.label?.uppercase() ?: "BOOK"
                    else -> item.mediaType.displayName.uppercase()
                }
                val metaParts = when (item.mediaType) {
                    MediaType.COMIC -> listOfNotNull(
                        centeredTypeBadge,
                        comicDetailMeta.startYear ?: item.releaseYear?.takeIf { it.isNotBlank() },
                        (item.totalProgress?.toInt() ?: comicDetailMeta.issueCount)?.takeIf { it > 0 }?.let { "$it ISSUES" }
                    )
                    MediaType.FANFICTION -> listOfNotNull(
                        centeredTypeBadge,
                        item.fanficPrimaryFandom?.uppercase(),
                        com.omnitrack.app.data.model.formatWordCountShort(item.fanficWordCount).takeIf { it.isNotBlank() }?.uppercase(),
                        item.totalProgress?.toInt()?.takeIf { it > 0 }?.let { "$it CH" }
                    )
                    MediaType.BOOK -> listOfNotNull(
                        centeredTypeBadge,
                        item.releaseYear?.takeIf { it.isNotBlank() },
                        // totalProgress is in the chosen progress unit (e.g. 8 VOLUMES);
                        // pageCount/lineCount fallbacks are real metadata, always pages/lines.
                        item.totalProgress?.toInt()?.takeIf { it > 0 }?.let {
                            "$it ${com.omnitrack.app.data.model.normalizeProgressUnit(entryProgressUnit)}"
                        }
                            ?: bookDetailMeta.pageCount?.takeIf { it > 0 }?.let { "$it PAGES" }
                            ?: bookDetailMeta.lineCount?.takeIf { it > 0 }?.let { "$it LINES" }
                    )
                    MediaType.NOVEL -> listOfNotNull(
                        centeredTypeBadge,
                        item.originCountry?.uppercase(),
                        item.releaseYear?.takeIf { it.isNotBlank() },
                        item.totalProgress?.toInt()?.takeIf { it > 0 }?.let {
                            val novelUnit = com.omnitrack.app.data.model.normalizeProgressUnit(
                                entryProgressUnit,
                                defaultUnit = if (centeredTypeBadge == "LIGHT NOVEL") "VOLUMES" else "CHAPTERS"
                            )
                            when (novelUnit) {
                                "VOLUMES" -> "$it VOL"
                                "PAGES" -> "$it PAGES"
                                else -> "$it CH"
                            }
                        }
                    )
                    else -> listOfNotNull(
                        centeredTypeBadge,
                        formatReadablePlatformBadge(item.platform)?.uppercase()
                    )
                }.joinToString(" · ")
                Text(
                    text = metaParts,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    textAlign = TextAlign.Center
                )
            }

            if (showInlineOptionsButton) {
                IconButton(
                    onClick = onOptionsClick,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Options",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        if (!isEditorialBookLike) {
            DetailNuvioMetaRow(item = item, centered = true)
        }
        NuvioRatingsRow(
            item = item,
            anilistScore = novelDetailMeta.anilistScore,
            malScore = novelDetailMeta.malScore,
            kitsuScore = novelDetailMeta.kitsuScore,
            mangaUpdatesScore = novelDetailMeta.mangaUpdatesScore,
            bangumiScore = novelDetailMeta.bangumiScore,
            vnDetailMeta = vnDetailMeta,
            gameDetailMeta = gameDetailMeta,
            bookDetailMeta = bookDetailMeta,
            comicDetailMeta = comicDetailMeta,
            hiddenSources = hiddenRatingSources,
            onLongPressBadge = onLongPressRatingBadge,
            centered = true
        )
        if (isPreviewMode) {
            DetailPreviewAddToLibraryBar(
                onAddToLibrary = onAddToLibrary,
                modifier = Modifier.padding(vertical = 10.dp)
            )
        } else {
            UnboxedStatsRow(
                item = item,
                onEditProgress = onEditProgress,
                onEditStatus = onEditStatus,
                onEditScore = onEditScore,
                onOpenTrackers = onOpenTrackers
            )
        }
    }
}

