package com.omnitrack.app.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.VnNsfwFilterMode
import com.omnitrack.app.data.model.VnSpoilerLevel
import com.omnitrack.app.ui.theme.OmniAppTheme
import com.omnitrack.app.ui.theme.OmniThemeSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

// Split from PreferenceManager.kt (pure move, no behaviour change). See review packet.

internal suspend fun PreferenceManager.updateEpisodeLayoutModeImpl(mode: EpisodeLayoutMode) {
    context.dataStore.edit { it[PreferencesKeys.EPISODE_LAYOUT_MODE] = mode.name }
}

internal suspend fun PreferenceManager.updateEpisodeLayoutScaleImpl(scale: Float) {
    context.dataStore.edit { it[PreferencesKeys.EPISODE_LAYOUT_SCALE] = scale.coerceIn(0.75f, 1.4f) }
}

internal suspend fun PreferenceManager.updateSeasonViewModeImpl(mode: String) {
    context.dataStore.edit { it[PreferencesKeys.SEASON_VIEW_MODE] = mode }
}

internal fun PreferenceManager.buildCustomPosterUrlPatternFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.CUSTOM_POSTER_URL_PATTERN] ?: "" }

internal suspend fun PreferenceManager.updateCustomPosterUrlPatternImpl(pattern: String) {
    context.dataStore.edit { it[PreferencesKeys.CUSTOM_POSTER_URL_PATTERN] = pattern.trim() }
}

internal fun PreferenceManager.getArtSourcePriorityImpl(mediaType: MediaType): Flow<List<String>> {
    val defaultSources = PreferenceManager.getDefaultSourcesFor(mediaType)
    return context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.priorityKey(mediaType)]
            if (raw.isNullOrBlank()) {
                defaultSources
            } else {
                val saved = raw.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals("NovelUpdates", ignoreCase = true) }
                    .map { token ->
                        if (token.equals("AniList", ignoreCase = true)) "AniList GraphQL" else token
                    }
                val seen = LinkedHashMap<String, String>()
                saved.forEach { src ->
                    val key = src.lowercase()
                    if (key !in seen) seen[key] = src
                }
                defaultSources.forEach { src ->
                    val key = src.lowercase()
                    if (key !in seen) seen[key] = src
                }
                seen.values.toList()
            }
        }
}

internal suspend fun PreferenceManager.updateArtSourcePriorityImpl(mediaType: MediaType, sources: List<String>) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.priorityKey(mediaType)] = sources.joinToString(",")
    }
}

internal suspend fun PreferenceManager.resetArtSourcePriorityImpl(mediaType: MediaType) {
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.priorityKey(mediaType))
        prefs.remove(PreferencesKeys.disabledSourcesKey(mediaType))
    }
}

internal fun PreferenceManager.getDisabledArtSourcesImpl(mediaType: MediaType): Flow<Set<String>> {
    return context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.disabledSourcesKey(mediaType)]
            if (raw.isNullOrBlank()) {
                emptySet()
            } else {
                raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            }
        }
}

internal suspend fun PreferenceManager.updateDisabledArtSourcesImpl(mediaType: MediaType, disabled: Set<String>) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.disabledSourcesKey(mediaType)] = disabled.joinToString(",")
    }
}

internal fun PreferenceManager.getBannerArtSourcePriorityImpl(mediaType: MediaType): Flow<List<String>> {
    val defaultSources = PreferenceManager.getDefaultBannerSourcesFor(mediaType)
    return context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.bannerPriorityKey(mediaType)]
            if (raw.isNullOrBlank()) {
                defaultSources
            } else {
                val saved = raw.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals("NovelUpdates", ignoreCase = true) }
                    .map { token ->
                        if (token.equals("AniList", ignoreCase = true)) "AniList GraphQL" else token
                    }
                val seen = LinkedHashMap<String, String>()
                saved.forEach { src ->
                    val key = src.lowercase()
                    if (key !in seen) seen[key] = src
                }
                defaultSources.forEach { src ->
                    val key = src.lowercase()
                    if (key !in seen) seen[key] = src
                }
                seen.values.toList()
            }
        }
}

internal suspend fun PreferenceManager.updateBannerArtSourcePriorityImpl(mediaType: MediaType, sources: List<String>) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.bannerPriorityKey(mediaType)] = sources.joinToString(",")
    }
}

internal suspend fun PreferenceManager.resetBannerArtSourcePriorityImpl(mediaType: MediaType) {
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.bannerPriorityKey(mediaType))
        prefs.remove(PreferencesKeys.bannerDisabledSourcesKey(mediaType))
    }
}

internal fun PreferenceManager.getBannerDisabledArtSourcesImpl(mediaType: MediaType): Flow<Set<String>> {
    return context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val raw = prefs[PreferencesKeys.bannerDisabledSourcesKey(mediaType)]
            if (raw.isNullOrBlank()) {
                emptySet()
            } else {
                raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            }
        }
}

internal suspend fun PreferenceManager.updateBannerDisabledArtSourcesImpl(mediaType: MediaType, disabled: Set<String>) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.bannerDisabledSourcesKey(mediaType)] = disabled.joinToString(",")
    }
}

internal fun PreferenceManager.buildHiddenRatingSourcesMapFlow(): Flow<Map<String, Set<String>>> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
        if (raw.isNullOrBlank()) {
            emptyMap()
        } else {
            try {
                ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(raw)
                    .mapValues { (_, list) -> list.map { it.lowercase().trim() }.toSet() }
            } catch (_: Exception) {
                emptyMap()
            }
        }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.hideRatingSourceForEntryImpl(entryKey: String, sourceKey: String) {
    val normKey = entryKey.trim()
    val normSource = sourceKey.trim().lowercase()
    if (normKey.isBlank() || normSource.isBlank()) return
    context.dataStore.edit { prefs ->
        val current = try {
            prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
                ?.takeIf { it.isNotBlank() }
                ?.let { ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(it) }
                ?.mapValues { it.value.toMutableSet() }
                ?.toMutableMap()
                ?: mutableMapOf()
        } catch (_: Exception) {
            mutableMapOf()
        }
        val set = current.getOrPut(normKey) { mutableSetOf() }
        set.add(normSource)
        prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP] =
            ratingVisibilityJson.encodeToString(current.mapValues { it.value.toList() })
    }
}

internal suspend fun PreferenceManager.unhideRatingSourceForEntryImpl(entryKey: String, sourceKey: String) {
    val normKey = entryKey.trim()
    val normSource = sourceKey.trim().lowercase()
    if (normKey.isBlank() || normSource.isBlank()) return
    context.dataStore.edit { prefs ->
        val current = try {
            prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
                ?.takeIf { it.isNotBlank() }
                ?.let { ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(it) }
                ?.mapValues { it.value.toMutableSet() }
                ?.toMutableMap()
                ?: mutableMapOf()
        } catch (_: Exception) {
            mutableMapOf()
        }
        val set = current[normKey] ?: return@edit
        set.remove(normSource)
        if (set.isEmpty()) current.remove(normKey)
        if (current.isEmpty()) {
            prefs.remove(PreferencesKeys.HIDDEN_RATING_SOURCES_MAP)
        } else {
            prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP] =
                ratingVisibilityJson.encodeToString(current.mapValues { it.value.toList() })
        }
    }
}

internal suspend fun PreferenceManager.resetHiddenRatingSourcesForEntryImpl(entryKey: String) {
    val normKey = entryKey.trim()
    if (normKey.isBlank()) return
    context.dataStore.edit { prefs ->
        val current = try {
            prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP]
                ?.takeIf { it.isNotBlank() }
                ?.let { ratingVisibilityJson.decodeFromString<Map<String, List<String>>>(it) }
                ?.toMutableMap()
                ?: return@edit
        } catch (_: Exception) {
            return@edit
        }
        if (current.remove(normKey) != null) {
            if (current.isEmpty()) {
                prefs.remove(PreferencesKeys.HIDDEN_RATING_SOURCES_MAP)
            } else {
                prefs[PreferencesKeys.HIDDEN_RATING_SOURCES_MAP] =
                    ratingVisibilityJson.encodeToString(current)
            }
        }
    }
}

internal fun PreferenceManager.parseLegacyDetailsSectionOrder(raw: String?): List<DetailSectionItem> {
    if (raw.isNullOrBlank()) return DetailsPageLayoutDefaults.defaultSections
    return try {
        val parsed = detailsLayoutJson.decodeFromString<List<DetailSectionItem>>(raw)
        val existingKeys = parsed.map { it.key }.toSet()
        val missingTop = DetailsPageLayoutDefaults.defaultSections
            .filter {
                (it.key == DetailSectionKey.CROSS_MEDIUM_EDITIONS ||
                    it.key == DetailSectionKey.PERSONAL_NOTES) &&
                    it.key !in existingKeys
            }
        val missingTail = DetailsPageLayoutDefaults.defaultSections
            .filter {
                it.key != DetailSectionKey.CROSS_MEDIUM_EDITIONS &&
                    it.key != DetailSectionKey.PERSONAL_NOTES &&
                    it.key !in existingKeys
            }
        missingTop + parsed + missingTail
    } catch (_: Exception) {
        DetailsPageLayoutDefaults.defaultSections
    }
}

internal fun PreferenceManager.buildDetailsPageSectionOrderFlow(): Flow<List<DetailSectionItem>> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> parseLegacyDetailsSectionOrder(prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER]) }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setDetailsPageSectionOrderImpl(items: List<DetailSectionItem>) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER] = Json.encodeToString(items)
    }
}

internal fun PreferenceManager.buildDetailsPageSectionOrdersByMediaFlow(): Flow<Map<MediaType, List<DetailSectionItem>>> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val legacy = parseLegacyDetailsSectionOrder(prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER])
        val byMediaRaw = prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER_BY_MEDIA]
        val decodedMap: Map<String, List<DetailSectionItem>> = if (byMediaRaw.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching {
                detailsLayoutJson.decodeFromString<Map<String, List<DetailSectionItem>>>(byMediaRaw)
            }.getOrDefault(emptyMap())
        }
        MediaType.entries.filter { it != MediaType.ALL }.associateWith { type ->
            val savedForType = decodedMap[type.name] ?: legacy
            DetailsPageLayoutDefaults.normalizeForMedia(type, savedForType)
        }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setDetailsPageSectionOrderForMediaImpl(mediaType: MediaType, items: List<DetailSectionItem>) {
    context.dataStore.edit { prefs ->
        val existingRaw = prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER_BY_MEDIA]
        val currentMap = if (existingRaw.isNullOrBlank()) {
            mutableMapOf()
        } else {
            runCatching {
                detailsLayoutJson.decodeFromString<Map<String, List<DetailSectionItem>>>(existingRaw).toMutableMap()
            }.getOrDefault(mutableMapOf())
        }
        currentMap[mediaType.name] = DetailsPageLayoutDefaults.normalizeForMedia(mediaType, items)
        prefs[PreferencesKeys.DETAILS_PAGE_SECTION_ORDER_BY_MEDIA] = Json.encodeToString(currentMap)
    }
}

internal suspend fun PreferenceManager.resetDetailsPageSectionOrderForMediaImpl(mediaType: MediaType) {
    setDetailsPageSectionOrderForMedia(
        mediaType = mediaType,
        items = DetailsPageLayoutDefaults.defaultSectionsFor(mediaType)
    )
}

internal fun PreferenceManager.buildEditionsSwitcherStyleFlow(): Flow<EditionsSwitcherStyle> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> EditionsSwitcherStyle.fromName(prefs[PreferencesKeys.EDITIONS_SWITCHER_STYLE]) }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setEditionsSwitcherStyleImpl(style: EditionsSwitcherStyle) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.EDITIONS_SWITCHER_STYLE] = style.name
    }
}

internal fun PreferenceManager.buildShowExternalLaunchButtonFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.SHOW_EXTERNAL_LAUNCH_BUTTON] ?: false }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setShowExternalLaunchButtonImpl(enabled: Boolean) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.SHOW_EXTERNAL_LAUNCH_BUTTON] = enabled
    }
}

internal fun PreferenceManager.buildExternalLaunchButtonWidthFlow(): Flow<ExternalLaunchButtonWidth> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> ExternalLaunchButtonWidth.fromName(prefs[PreferencesKeys.EXTERNAL_LAUNCH_BUTTON_WIDTH]) }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setExternalLaunchButtonWidthImpl(width: ExternalLaunchButtonWidth) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.EXTERNAL_LAUNCH_BUTTON_WIDTH] = width.name
    }
}

internal fun PreferenceManager.buildCustomEditionLabelsFlow(): Flow<Map<Long, String>> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.CUSTOM_EDITION_LABELS_JSON]
        if (raw.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching {
                detailsLayoutJson.decodeFromString<Map<String, String>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setCustomEditionLabelImpl(mediaId: Long, label: String?) {
    if (mediaId <= 0L) return
    context.dataStore.edit { prefs ->
        val raw = prefs[PreferencesKeys.CUSTOM_EDITION_LABELS_JSON]
        val map = if (raw.isNullOrBlank()) {
            mutableMapOf()
        } else {
            runCatching {
                detailsLayoutJson.decodeFromString<Map<String, String>>(raw).toMutableMap()
            }.getOrDefault(mutableMapOf())
        }
        val cleaned = label?.trim()?.takeIf { it.isNotBlank() }
        if (cleaned == null) {
            map.remove(mediaId.toString())
        } else {
            map[mediaId.toString()] = cleaned
        }
        if (map.isEmpty()) {
            prefs.remove(PreferencesKeys.CUSTOM_EDITION_LABELS_JSON)
        } else {
            prefs[PreferencesKeys.CUSTOM_EDITION_LABELS_JSON] = Json.encodeToString(map)
        }
    }
}

internal fun PreferenceManager.buildCustomSeriesSeasonConfigsFlow(): Flow<Map<Long, CustomSeriesSeasonConfig>> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON]
        if (raw.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching {
                detailsLayoutJson.decodeFromString<Map<String, CustomSeriesSeasonConfig>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateCustomSeriesSeasonConfigImpl(
    rootMediaId: Long,
    transform: (CustomSeriesSeasonConfig) -> CustomSeriesSeasonConfig
) {
    if (rootMediaId <= 0L) return
    context.dataStore.edit { prefs ->
        val raw = prefs[PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON]
        val map = if (raw.isNullOrBlank()) {
            mutableMapOf()
        } else {
            runCatching {
                detailsLayoutJson.decodeFromString<Map<String, CustomSeriesSeasonConfig>>(raw).toMutableMap()
            }.getOrDefault(mutableMapOf())
        }
        val current = map[rootMediaId.toString()] ?: CustomSeriesSeasonConfig()
        val updated = transform(current)
        if (updated.isEmpty()) {
            map.remove(rootMediaId.toString())
        } else {
            map[rootMediaId.toString()] = updated
        }
        if (map.isEmpty()) {
            prefs.remove(PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON)
        } else {
            prefs[PreferencesKeys.CUSTOM_SERIES_SEASON_CONFIGS_JSON] = detailsLayoutJson.encodeToString(map)
        }
    }
}

internal suspend fun PreferenceManager.clearCustomSeriesSeasonConfigImpl(rootMediaId: Long) {
    if (rootMediaId <= 0L) return
    updateCustomSeriesSeasonConfig(rootMediaId) { CustomSeriesSeasonConfig() }
}

internal fun PreferenceManager.buildHomeRowOrderFlow(): Flow<List<HomeRowItem>> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.HOME_ROW_ORDER]
        val resolved = if (raw.isNullOrBlank()) {
            HomeLayoutDefaults.defaultRows
        } else {
            try {
                val arr = Json.parseToJsonElement(raw).jsonArray
                val parsed = arr.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val keyStr = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val key = runCatching { HomeRowKey.valueOf(keyStr) }.getOrNull() ?: return@mapNotNull null
                    val enabled = obj["isEnabled"]?.jsonPrimitive?.booleanOrNull ?: true
                    HomeRowItem(key = key, isEnabled = enabled)
                }.distinctBy { it.key }
                val existingKeys = parsed.map { it.key }.toSet()
                val missing = HomeLayoutDefaults.defaultRows.filter { it.key !in existingKeys }
                parsed + missing
            } catch (_: Exception) {
                HomeLayoutDefaults.defaultRows
            }
        }
        PreferenceManager.cachedHomeRows = resolved
        resolved
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setHomeRowOrderImpl(items: List<HomeRowItem>) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.HOME_ROW_ORDER] = Json.encodeToString(items)
    }
}

internal fun PreferenceManager.buildHomeHeroSourceFlow(): Flow<HomeHeroSource> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> HomeHeroSource.fromName(prefs[PreferencesKeys.HOME_HERO_SOURCE]) }

internal suspend fun PreferenceManager.setHomeHeroSourceImpl(source: HomeHeroSource) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.HOME_HERO_SOURCE] = source.name
    }
}

internal fun PreferenceManager.buildContinueTrackingStyleFlow(): Flow<ContinueTrackingStyle> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs -> ContinueTrackingStyle.fromName(prefs[PreferencesKeys.HOME_CONTINUE_STYLE]) }

internal suspend fun PreferenceManager.setContinueTrackingStyleImpl(style: ContinueTrackingStyle) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.HOME_CONTINUE_STYLE] = style.name
    }
}

internal fun PreferenceManager.buildHomeHeroSettingsFlow(): Flow<HomeHeroSettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val autoRotateBool = prefs[PreferencesKeys.HOME_HERO_AUTO_ROTATE] ?: true
        val rawRotateSecs = prefs[PreferencesKeys.HOME_HERO_ROTATE_SECONDS]
            ?: if (autoRotateBool) 6 else 0
        val resolved = HomeHeroSettings(
            showHero = prefs[PreferencesKeys.HOME_HERO_ENABLED] ?: true,
            heroSource = HomeHeroSource.fromName(prefs[PreferencesKeys.HOME_HERO_SOURCE]),
            heroSources = prefs[PreferencesKeys.HOME_HERO_SOURCES] ?: setOf("CONTINUE", "FAVORITES", "TRENDING"),
            heroCategoryMode = prefs[PreferencesKeys.HOME_HERO_CATEGORY_MODE] ?: "ALL",
            heroCategories = prefs[PreferencesKeys.HOME_HERO_CATEGORIES] ?: emptySet(),
            heroCustomCategoryIds = (prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] ?: emptySet())
                .mapNotNull { it.toLongOrNull() }
                .toSet(),
            slideCount = (prefs[PreferencesKeys.HOME_HERO_SLIDE_COUNT] ?: 10).let {
                if (it in listOf(0, 5, 8, 10, 12, 15, 20)) it else 10
            },
            slideOrder = prefs[PreferencesKeys.HOME_HERO_SLIDE_ORDER] ?: "RECENT",
            autoRotate = rawRotateSecs > 0,
            autoRotateSeconds = if (rawRotateSecs in listOf(0, 4, 6, 9, 12)) rawRotateSecs else 6,
            heroHeightPreset = prefs[PreferencesKeys.HOME_HERO_HEIGHT_PRESET] ?: "STANDARD",
            dimBanner = prefs[PreferencesKeys.HOME_HERO_DIM_BANNER] ?: true,
            allowCroppedFallback = prefs[PreferencesKeys.HOME_HERO_ALLOW_CROPPED_FALLBACK] ?: false,
            strictMode = prefs[PreferencesKeys.HOME_HERO_STRICT_MODE] ?: false,
            strictRequirements = prefs[PreferencesKeys.HOME_HERO_STRICT_REQS] ?: setOf("banner", "cover"),
            metadataLayout = prefs[PreferencesKeys.HOME_HERO_METADATA_LAYOUT] ?: 0,
            showRatings = prefs[PreferencesKeys.HOME_HERO_SHOW_RATINGS] ?: true,
            ratingFormat = prefs[PreferencesKeys.HOME_HERO_RATING_FORMAT] ?: 0,
            showUnreadBadge = prefs[PreferencesKeys.HOME_HERO_SHOW_UNREAD_BADGE] ?: true,
            statusFilters = prefs[PreferencesKeys.HOME_HERO_STATUS_FILTERS] ?: emptySet(),
            continueTrackingStyle = ContinueTrackingStyle.fromName(prefs[PreferencesKeys.HOME_CONTINUE_STYLE]),
            homeDashboardStyle = prefs[PreferencesKeys.HOME_DASHBOARD_STYLE] ?: "EDITORIAL",
            showQuickPlusOnContinue = prefs[PreferencesKeys.HOME_CONTINUE_QUICK_PLUS] ?: true,
            shelfPosterSize = HomeShelfPosterSize.fromName(prefs[PreferencesKeys.HOME_SHELF_POSTER_SIZE]),
            shelfPosterWidthDp = (prefs[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP]
                ?: HomeShelfPosterSize.fromName(prefs[PreferencesKeys.HOME_SHELF_POSTER_SIZE]).widthDp)
                .coerceIn(84, 168),
            shelfItemLimit = (prefs[PreferencesKeys.HOME_SHELF_ITEM_LIMIT] ?: 0).let {
                if (it in listOf(0, 8, 12, 20)) it else 0
            },
            defaultCategory = runCatching {
                prefs[PreferencesKeys.HOME_DEFAULT_CATEGORY]?.let { MediaType.valueOf(it) } ?: MediaType.ALL
            }.getOrDefault(MediaType.ALL),
            universalBannerBlur = HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]),
            categoryBannerBlurOverrides = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES])
        )
        PreferenceManager.cachedHomeHeroSettings = resolved
        resolved
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setHomeHeroEnabledImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_ENABLED] = enabled }
}

internal suspend fun PreferenceManager.setHomeHeroSourcesImpl(sources: Set<String>) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SOURCES] = sources }
}

internal suspend fun PreferenceManager.setHomeHeroCategoryModeImpl(mode: String) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_CATEGORY_MODE] = mode }
}

internal suspend fun PreferenceManager.setHomeHeroCategoriesImpl(categories: Set<String>) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_CATEGORIES] = categories }
}

internal suspend fun PreferenceManager.setHomeHeroCustomCategoryIdsImpl(ids: Set<Long>) {
    context.dataStore.edit {
        it[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] = ids.map { id -> id.toString() }.toSet()
    }
}

internal suspend fun PreferenceManager.setHomeHeroSlideCountImpl(count: Int) {
    val safe = if (count in listOf(0, 5, 8, 10, 12, 15, 20)) count else 10
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SLIDE_COUNT] = safe }
}

internal suspend fun PreferenceManager.setHomeHeroSlideOrderImpl(order: String) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SLIDE_ORDER] = order }
}

internal suspend fun PreferenceManager.setHomeHeroRotateSecondsImpl(seconds: Int) {
    val safe = if (seconds in listOf(0, 4, 6, 9, 12)) seconds else 6
    context.dataStore.edit {
        it[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] = safe
        it[PreferencesKeys.HOME_HERO_AUTO_ROTATE] = safe > 0
    }
}

internal suspend fun PreferenceManager.setHomeHeroHeightPresetImpl(preset: String) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_HEIGHT_PRESET] = preset }
}

internal suspend fun PreferenceManager.setHomeContinueQuickPlusImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HOME_CONTINUE_QUICK_PLUS] = enabled }
}

internal suspend fun PreferenceManager.setHomeDashboardStyleImpl(style: String) {
    context.dataStore.edit { it[PreferencesKeys.HOME_DASHBOARD_STYLE] = style.uppercase() }
}

internal suspend fun PreferenceManager.setHomeHeroAutoRotateImpl(enabled: Boolean) {
    context.dataStore.edit {
        it[PreferencesKeys.HOME_HERO_AUTO_ROTATE] = enabled
        val current = it[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] ?: 6
        it[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] = if (enabled) (if (current > 0) current else 6) else 0
    }
}

internal suspend fun PreferenceManager.setHomeHeroDimBannerImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_DIM_BANNER] = enabled }
}

internal suspend fun PreferenceManager.setHomeHeroAllowCroppedFallbackImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_ALLOW_CROPPED_FALLBACK] = enabled }
}

internal suspend fun PreferenceManager.setHomeHeroStrictModeImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_STRICT_MODE] = enabled }
}

internal suspend fun PreferenceManager.setHomeHeroStrictRequirementsImpl(reqs: Set<String>) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_STRICT_REQS] = reqs }
}

internal suspend fun PreferenceManager.setHomeHeroMetadataLayoutImpl(layout: Int) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_METADATA_LAYOUT] = layout.coerceIn(0, 3) }
}

internal suspend fun PreferenceManager.setHomeHeroShowRatingsImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SHOW_RATINGS] = enabled }
}

internal suspend fun PreferenceManager.setHomeHeroRatingFormatImpl(format: Int) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_RATING_FORMAT] = format.coerceIn(0, 3) }
}

internal suspend fun PreferenceManager.setHomeHeroShowUnreadBadgeImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_SHOW_UNREAD_BADGE] = enabled }
}

internal suspend fun PreferenceManager.setHomeHeroStatusFiltersImpl(statuses: Set<String>) {
    context.dataStore.edit { it[PreferencesKeys.HOME_HERO_STATUS_FILTERS] = statuses }
}

internal suspend fun PreferenceManager.setHomeShelfPosterSizeImpl(size: HomeShelfPosterSize) {
    context.dataStore.edit {
        it[PreferencesKeys.HOME_SHELF_POSTER_SIZE] = size.name
        it[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP] = size.widthDp
    }
}

internal suspend fun PreferenceManager.setHomeShelfPosterWidthDpImpl(widthDp: Int) {
    val safe = widthDp.coerceIn(84, 168)
    context.dataStore.edit {
        it[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP] = safe
        it[PreferencesKeys.HOME_SHELF_POSTER_SIZE] = when {
            safe <= 102 -> HomeShelfPosterSize.COMPACT.name
            safe >= 130 -> HomeShelfPosterSize.LARGE.name
            else -> HomeShelfPosterSize.STANDARD.name
        }
    }
}
