package com.omnitrack.app.ui.screens.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.dp
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import android.content.Context
import com.omnitrack.app.ui.screens.detail.components.DetailCastSection
import com.omnitrack.app.ui.screens.detail.components.DetailComicCreatorsCharactersSection
import com.omnitrack.app.ui.screens.detail.components.RecommendationItem
import android.widget.Toast
import com.omnitrack.app.data.model.AnimeRelationItem
import com.omnitrack.app.data.model.AnimeStaffItem
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.data.preferences.DetailSectionKey
import com.omnitrack.app.ui.screens.detail.components.DetailBookAuthorSection
import com.omnitrack.app.ui.screens.detail.components.DetailBookEditionsSection
import com.omnitrack.app.ui.screens.detail.components.DetailBookGallerySection
import com.omnitrack.app.ui.screens.detail.components.DetailBookQuotesSection
import com.omnitrack.app.ui.screens.detail.components.DetailGameAchievementsSection
import com.omnitrack.app.ui.screens.detail.components.DetailGameGallerySection
import com.omnitrack.app.ui.screens.detail.components.DetailScreenshotsGallerySection
import com.omnitrack.app.ui.screens.detail.components.DetailVnReleasesSection
import com.omnitrack.app.ui.screens.detail.components.DetailAnimeCastSection
import com.omnitrack.app.ui.screens.detail.components.DetailAnimeStaffSection
import com.omnitrack.app.ui.screens.detail.components.DetailFranchiseSection

internal fun LazyListScope.detailMediaAndCreditsSectionItem(
    sectionKey: DetailSectionKey,
    sectionsReady: Boolean,
    item: MediaItemEntity,
    uiState: DetailUiState,
    vnSpoilerLevel: VnSpoilerLevel,
    vnNsfwFilterMode: VnNsfwFilterMode,
    isReadingType: Boolean,
    modalState: DetailModalState,
    viewModel: DetailViewModel,
    context: Context,
    haptic: androidx.compose.ui.hapticfeedback.HapticFeedback,
    onOpenAuthorOnTap: (String, String?) -> Unit,
    onPushSheet: (DetailSheetTarget) -> Unit,
    onPushPreview: (RecommendationItem) -> Unit,
    onPushRelationPreview: (AnimeRelationItem) -> Unit
) {
    when (sectionKey) {
        DetailSectionKey.ACHIEVEMENTS -> {
            if (sectionsReady && item.mediaType == MediaType.GAME) {
                item(key = "section_game_achievements", contentType = "game_achievements") {
                    Column {
                        DetailGameAchievementsSection(
                            item = item,
                            gameMeta = uiState.gameDetailMeta,
                            onUpdateManualAchievements = { u, t -> viewModel.updateManualAchievements(u, t) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.QUOTES -> {
            if (sectionsReady && item.mediaType == MediaType.BOOK) {
                item(key = "section_book_quotes", contentType = "book_quotes") {
                    Column {
                        DetailBookQuotesSection(
                            quotes = uiState.bookQuotes,
                            poemSampleLines = uiState.bookDetailMeta.poemSampleLines,
                            onAddQuote = { q, loc, note -> viewModel.addBookQuote(q, loc, note) },
                            onSaveQuote = { viewModel.saveBookQuote(it) },
                            onToggleFavorite = { viewModel.toggleBookQuoteFavorite(it) },
                            onDeleteQuote = { viewModel.deleteBookQuote(it) }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.SCREENSHOTS -> {
            if (sectionsReady && item.mediaType == MediaType.VISUAL_NOVEL && uiState.vnDetailMeta.screenshots.isNotEmpty()) {
                item(key = "section_vn_screenshots", contentType = "vn_screenshots") {
                    Column {
                        DetailScreenshotsGallerySection(
                            screenshots = uiState.vnDetailMeta.screenshots,
                            nsfwFilterMode = vnNsfwFilterMode,
                            onSetAsHeroBanner = { url ->
                                viewModel.setCgAsHeroBanner(url)
                                Toast.makeText(context, "Hero banner updated", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (sectionsReady && item.mediaType == MediaType.GAME && uiState.gameDetailMeta.mediaGallery.isNotEmpty()) {
                item(key = "section_game_gallery", contentType = "game_gallery") {
                    Column {
                        DetailGameGallerySection(
                            assets = uiState.gameDetailMeta.mediaGallery,
                            onSetAsHeroBanner = { url ->
                                viewModel.setCgAsHeroBanner(url)
                                Toast.makeText(context, "Hero banner updated", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            } else if (sectionsReady && item.mediaType == MediaType.BOOK && uiState.bookDetailMeta.illustrations.isNotEmpty()) {
                item(key = "section_book_gallery", contentType = "book_gallery") {
                    Column {
                        DetailBookGallerySection(
                            illustrations = uiState.bookDetailMeta.illustrations,
                            onSetAsHeroBanner = { url ->
                                viewModel.setBookIllustrationAsHeroBanner(url)
                                Toast.makeText(context, "Hero banner updated", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.RELEASES -> {
            if (sectionsReady && item.mediaType == MediaType.VISUAL_NOVEL && uiState.vnDetailMeta.releases.isNotEmpty()) {
                item(key = "section_vn_releases", contentType = "vn_releases") {
                    Column {
                        DetailVnReleasesSection(releases = uiState.vnDetailMeta.releases)
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.EDITIONS -> {
            if (sectionsReady && item.mediaType == MediaType.BOOK && uiState.bookDetailMeta.editions.isNotEmpty()) {
                item(key = "section_book_editions", contentType = "book_editions") {
                    Column {
                        DetailBookEditionsSection(
                            editions = uiState.bookDetailMeta.editions,
                            activeEditionLabel = item.bookEditionLabel,
                            activeIsbn = item.isbn,
                            onAdoptEdition = { ed ->
                                viewModel.adoptBookEdition(ed)
                                Toast.makeText(context, "Edition applied: ${ed.title}", Toast.LENGTH_SHORT).show()
                            }
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.FRANCHISE -> {
            if (sectionsReady && uiState.animeRelations.isNotEmpty()) {
                item(key = "section_franchise", contentType = "franchise") {
                    Column {
                        DetailFranchiseSection(
                            relations = uiState.animeRelations,
                            onRelationClick = onPushRelationPreview
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
        DetailSectionKey.CAST -> {
            if (sectionsReady) {
                val isAnimeLike = item.mediaType == MediaType.ANIME ||
                    item.mediaType == MediaType.MANGA ||
                    item.mediaType == MediaType.NOVEL ||
                    item.mediaType == MediaType.VISUAL_NOVEL
                val hasAnimeCast = isAnimeLike && (uiState.animeCharacters.isNotEmpty() || uiState.animeStaff.isNotEmpty())
                val hasStdCast = !isAnimeLike && item.mediaType != MediaType.BOOK && uiState.cast.isNotEmpty()
                val bookAuthorProfile = if (item.mediaType == MediaType.BOOK) uiState.bookDetailMeta.authorProfile else null
                if (hasAnimeCast || hasStdCast) {
                    item(key = "section_cast", contentType = "cast") {
                        Column {
                            if (isAnimeLike) {
                                if (uiState.animeCharacters.isNotEmpty()) {
                                    DetailAnimeCastSection(
                                        characters = uiState.animeCharacters,
                                        isMangaOrNovel = isReadingType,
                                        spoilerThreshold = if (item.mediaType == MediaType.VISUAL_NOVEL) vnSpoilerLevel.level else Int.MAX_VALUE,
                                        onCharacterClick = { character ->
                                            onPushSheet(DetailSheetTarget.AnimeCharacter(character))
                                        },
                                        onVoiceActorClick = { char ->
                                            if (item.mediaType != MediaType.VISUAL_NOVEL && char.voiceActorId != null) {
                                                onPushSheet(
                                                    DetailSheetTarget.AnimeStaff(
                                                        AnimeStaffItem(
                                                            staffId = char.voiceActorId,
                                                            name = char.voiceActorName ?: "Voice Actor",
                                                            role = "Voice Actor",
                                                            imageUrl = char.voiceActorImageUrl
                                                        )
                                                    )
                                                )
                                            }
                                        }
                                    )
                                }
                                if (uiState.animeStaff.isNotEmpty()) {
                                    if (uiState.animeCharacters.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(16.dp))
                                    }
                                    DetailAnimeStaffSection(
                                        staff = uiState.animeStaff,
                                        isMangaOrNovel = isReadingType,
                                        onStaffClick = { staff ->
                                            if (item.mediaType != MediaType.VISUAL_NOVEL) {
                                                onPushSheet(DetailSheetTarget.AnimeStaff(staff))
                                            } else {
                                                onOpenAuthorOnTap(staff.name, staff.role)
                                            }
                                        },
                                        onStaffLongClick = { staff ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val opener: (() -> Unit)? = if (item.mediaType != MediaType.VISUAL_NOVEL) {
                                                { onPushSheet(DetailSheetTarget.AnimeStaff(staff)) }
                                            } else null
                                            modalState.authorActionTarget = Triple(staff.name, staff.role, opener)
                                        }
                                    )
                                }
                                Spacer(modifier = Modifier.height(20.dp))
                            } else {
                                DetailCastSection(
                                    cast = uiState.cast,
                                    onCastMemberClick = { member ->
                                        if (member.tmdbPersonId != null) {
                                            onPushSheet(DetailSheetTarget.Person(member))
                                        }
                                    }
                                )
                                Spacer(modifier = Modifier.height(20.dp))
                            }
                        }
                    }
                } else if (bookAuthorProfile != null) {
                    item(key = "section_book_author", contentType = "book_author") {
                        Column {
                            DetailBookAuthorSection(
                                authorProfile = bookAuthorProfile,
                                onSelectWork = onPushPreview,
                                onOpenAuthorProfile = { onPushSheet(DetailSheetTarget.BookAuthor(bookAuthorProfile)) },
                                onLongClickAuthor = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    modalState.authorActionTarget = Triple(
                                        bookAuthorProfile.name,
                                        "Author",
                                        { onPushSheet(DetailSheetTarget.BookAuthor(bookAuthorProfile)) }
                                    )
                                }
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                } else if (item.mediaType == MediaType.COMIC && (
                        uiState.comicDetailMeta.creators.isNotEmpty() ||
                        uiState.comicDetailMeta.characters.isNotEmpty() ||
                        uiState.comicDetailMeta.storyArcs.isNotEmpty() ||
                        uiState.comicDetailMeta.variantCovers.size > 1
                    )
                ) {
                    item(key = "section_comic_creators", contentType = "comic_creators") {
                        Column {
                            DetailComicCreatorsCharactersSection(
                                comicDetailMeta = uiState.comicDetailMeta,
                                onCreatorClick = { name, role, avatarUrl ->
                                    onPushSheet(DetailSheetTarget.ComicCreatorOrCharacter(name = name, role = role, imageUrl = avatarUrl))
                                },
                                onCreatorLongClick = { name, role, avatarUrl ->
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    modalState.authorActionTarget = Triple(
                                        name,
                                        role,
                                        { onPushSheet(DetailSheetTarget.ComicCreatorOrCharacter(name = name, role = role, imageUrl = avatarUrl)) }
                                    )
                                },
                                onCharacterClick = { name, role, avatarUrl ->
                                    onPushSheet(DetailSheetTarget.ComicCreatorOrCharacter(name = name, role = role, imageUrl = avatarUrl))
                                },
                                onSetAsCover = { url ->
                                    viewModel.setComicCoverAsArtwork(url, asBanner = false)
                                    Toast.makeText(context, "Cover updated", Toast.LENGTH_SHORT).show()
                                },
                                onSetAsBanner = { url ->
                                    viewModel.setComicCoverAsArtwork(url, asBanner = true)
                                    Toast.makeText(context, "Banner updated", Toast.LENGTH_SHORT).show()
                                }
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

