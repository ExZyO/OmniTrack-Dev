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

internal suspend fun PreferenceManager.setHomeShelfItemLimitImpl(limit: Int) {
    val safe = if (limit in listOf(0, 8, 12, 20)) limit else 0
    context.dataStore.edit { it[PreferencesKeys.HOME_SHELF_ITEM_LIMIT] = safe }
}

internal suspend fun PreferenceManager.setHomeDefaultCategoryImpl(category: MediaType) {
    context.dataStore.edit { it[PreferencesKeys.HOME_DEFAULT_CATEGORY] = category.name }
}

internal suspend fun PreferenceManager.resetHomeAndHeroDefaultsImpl() {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.HOME_ROW_ORDER] = Json.encodeToString(HomeLayoutDefaults.defaultRows)
        prefs[PreferencesKeys.HOME_HERO_SOURCE] = HomeHeroSource.CONTINUE.name
        prefs[PreferencesKeys.HOME_HERO_SOURCES] = setOf("CONTINUE", "FAVORITES", "TRENDING")
        prefs[PreferencesKeys.HOME_HERO_CATEGORY_MODE] = "ALL"
        prefs[PreferencesKeys.HOME_HERO_CATEGORIES] = emptySet()
        prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] = emptySet()
        prefs[PreferencesKeys.HOME_HERO_SLIDE_COUNT] = 8
        prefs[PreferencesKeys.HOME_HERO_SLIDE_ORDER] = "RECENT"
        prefs[PreferencesKeys.HOME_HERO_ROTATE_SECONDS] = 6
        prefs[PreferencesKeys.HOME_HERO_HEIGHT_PRESET] = "STANDARD"
        prefs[PreferencesKeys.HOME_HERO_ENABLED] = true
        prefs[PreferencesKeys.HOME_HERO_AUTO_ROTATE] = true
        prefs[PreferencesKeys.HOME_HERO_DIM_BANNER] = true
        prefs[PreferencesKeys.HOME_HERO_ALLOW_CROPPED_FALLBACK] = false
        prefs[PreferencesKeys.HOME_HERO_STRICT_MODE] = false
        prefs[PreferencesKeys.HOME_HERO_STRICT_REQS] = setOf("banner", "cover")
        prefs[PreferencesKeys.HOME_HERO_METADATA_LAYOUT] = 0
        prefs[PreferencesKeys.HOME_HERO_SHOW_RATINGS] = true
        prefs[PreferencesKeys.HOME_HERO_RATING_FORMAT] = 0
        prefs[PreferencesKeys.HOME_HERO_SHOW_UNREAD_BADGE] = true
        prefs[PreferencesKeys.HOME_HERO_STATUS_FILTERS] = emptySet()
        prefs[PreferencesKeys.HOME_CONTINUE_STYLE] = ContinueTrackingStyle.CARD.name
        prefs[PreferencesKeys.HOME_DASHBOARD_STYLE] = "EDITORIAL"
        prefs[PreferencesKeys.HOME_CONTINUE_QUICK_PLUS] = true
        prefs[PreferencesKeys.HOME_SHELF_POSTER_SIZE] = HomeShelfPosterSize.STANDARD.name
        prefs[PreferencesKeys.HOME_SHELF_POSTER_WIDTH_DP] = 114
        prefs[PreferencesKeys.HOME_SHELF_ITEM_LIMIT] = 0
        prefs[PreferencesKeys.HOME_DEFAULT_CATEGORY] = MediaType.ALL.name
        prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR] = HeroBannerBlurLevel.OFF.name
        prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES] = ""
        prefs[PreferencesKeys.HIDE_UNRATED_POSTER_RATINGS] = false
        prefs[PreferencesKeys.HIDE_USER_POSTER_RATINGS] = false
        PreferenceManager.cachedHideUnratedPosterRatings = false
        PreferenceManager.cachedHideUserPosterRatings = false
    }
}

internal fun PreferenceManager.buildLibraryViewModeFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.LIBRARY_VIEW_MODE] ?: "GRID_3" }

internal suspend fun PreferenceManager.setLibraryViewModeImpl(mode: String) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.LIBRARY_VIEW_MODE] = mode
    }
}

internal fun PreferenceManager.buildLibrarySortModeFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.LIBRARY_SORT_MODE] ?: "RECENT" }

internal suspend fun PreferenceManager.setLibrarySortModeImpl(mode: String) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.LIBRARY_SORT_MODE] = mode
    }
}

internal fun PreferenceManager.parseCategoryAssignments(raw: String?): Map<Long, Set<Long>> {
    if (raw.isNullOrBlank()) return emptyMap()
    return try {
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<Map<String, List<Long>>>(raw)
        decoded.mapNotNull { (k, v) ->
            val mid = k.toLongOrNull() ?: return@mapNotNull null
            val set = v.toSet()
            if (set.isEmpty()) null else mid to set
        }.toMap()
    } catch (_: Exception) {
        emptyMap()
    }
}

internal fun PreferenceManager.encodeCategoryAssignments(map: Map<Long, Set<Long>>): String {
    val serializable = map.entries
        .filter { it.value.isNotEmpty() }
        .associate { it.key.toString() to it.value.sorted() }
    return Json.encodeToString(serializable)
}

internal fun PreferenceManager.buildChimanewLibrarySettingsFlow(): Flow<ChimanewLibrarySettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val rawDefCat = prefs[PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID]
        ChimanewLibrarySettings(
            displayMode = LibraryDisplayMode.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_DISPLAY_MODE]),
            portraitColumns = (prefs[PreferencesKeys.CHIMANEW_LIB_PORTRAIT_COLS] ?: 4).let {
                if (it == 0 || it in 2..6) it else 4
            },
            landscapeColumns = (prefs[PreferencesKeys.CHIMANEW_LIB_LANDSCAPE_COLS] ?: 6).coerceIn(4, 8),
            groupMode = LibraryGroupMode.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_GROUP_MODE]),
            sortOption = LibrarySortOption.fromName(
                prefs[PreferencesKeys.CHIMANEW_LIB_SORT_OPTION] ?: prefs[PreferencesKeys.LIBRARY_SORT_MODE]
            ),
            sortAscending = prefs[PreferencesKeys.CHIMANEW_LIB_SORT_ASC] ?: false,
            filterStarted = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_STARTED]),
            filterCompleted = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_COMPLETED]),
            filterUnread = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_UNREAD]),
            filterRated = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_RATED]),
            filterFavorite = TriStateFilter.fromName(prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_FAVORITE]),
            filterMediaTypes = prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_MEDIA_TYPES] ?: emptySet(),
            filterTrackers = prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_TRACKERS] ?: emptySet(),
            filterIncludeCategoryIds = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] ?: emptySet())
                .mapNotNull { it.toLongOrNull() }.toSet(),
            filterExcludeCategoryIds = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] ?: emptySet())
                .mapNotNull { it.toLongOrNull() }.toSet(),
            showRemainingBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_REMAINING_BADGE] ?: true,
            showProgressBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_PROGRESS_BADGE] ?: true,
            showTypeBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TYPE_BADGE] ?: false,
            showScoreBadge = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_SCORE_BADGE] ?: false,
            showQuickContinue = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE]
                ?: prefs[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS]
                ?: false,
            showCategoryTabs = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_CATEGORY_TABS] ?: true,
            showTabItemCounts = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TAB_COUNTS] ?: true,
            showHiddenCategories = prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_HIDDEN_CATS] ?: false,
            groupAnimeSeasonsInLibrary = prefs[PreferencesKeys.CHIMANEW_LIB_GROUP_ANIME_SEASONS] ?: false,
            defaultCategoryId = rawDefCat?.takeIf { it > 0L },
            filterGroupsOnly = prefs[PreferencesKeys.LIB_FILTER_GROUPS_ONLY] ?: false,
            filterLocalEpubsOnly = prefs[PreferencesKeys.LIB_FILTER_LOCAL_EPUBS_ONLY] ?: false,
            groupCardStyle = LibraryGroupCardStyle.fromName(prefs[PreferencesKeys.LIB_GROUP_CARD_STYLE]),
            showGroupMediumLabels = prefs[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] ?: false,
            openedGroupGridView = prefs[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] ?: false
        ).also { PreferenceManager.cachedChimanewLibrarySettings = it }
    }
    .distinctUntilChanged()

internal fun PreferenceManager.buildCategoryAssignmentsFlow(): Flow<Map<Long, Set<Long>>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS])
            .also { PreferenceManager.cachedCategoryAssignments = it }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setChimanewDisplayModeImpl(mode: LibraryDisplayMode) {
    context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_DISPLAY_MODE] = mode.name }
}

internal suspend fun PreferenceManager.setChimanewPortraitColumnsImpl(cols: Int) {
    val safe = if (cols == 0) 0 else cols.coerceIn(2, 6)
    context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_PORTRAIT_COLS] = safe }
}

internal suspend fun PreferenceManager.setChimanewLandscapeColumnsImpl(cols: Int) {
    context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_LANDSCAPE_COLS] = cols.coerceIn(4, 8) }
}

internal suspend fun PreferenceManager.setChimanewGroupModeImpl(mode: LibraryGroupMode) {
    context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_GROUP_MODE] = mode.name }
}

internal suspend fun PreferenceManager.setChimanewSortImpl(option: LibrarySortOption, ascending: Boolean) {
    context.dataStore.edit {
        it[PreferencesKeys.CHIMANEW_LIB_SORT_OPTION] = option.name
        it[PreferencesKeys.CHIMANEW_LIB_SORT_ASC] = ascending
    }
}

internal suspend fun PreferenceManager.setChimanewTriStateFilterImpl(key: String, state: TriStateFilter) {
    context.dataStore.edit { prefs ->
        val prefKey = when (key.uppercase()) {
            "STARTED" -> PreferencesKeys.CHIMANEW_LIB_FILTER_STARTED
            "COMPLETED" -> PreferencesKeys.CHIMANEW_LIB_FILTER_COMPLETED
            "UNREAD" -> PreferencesKeys.CHIMANEW_LIB_FILTER_UNREAD
            "RATED" -> PreferencesKeys.CHIMANEW_LIB_FILTER_RATED
            "FAVORITE" -> PreferencesKeys.CHIMANEW_LIB_FILTER_FAVORITE
            else -> return@edit
        }
        prefs[prefKey] = state.name
    }
}

internal suspend fun PreferenceManager.setChimanewFilterMediaTypesImpl(types: Set<String>) {
    context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_FILTER_MEDIA_TYPES] = types }
}

internal suspend fun PreferenceManager.setChimanewFilterTrackersImpl(trackers: Set<String>) {
    context.dataStore.edit { it[PreferencesKeys.CHIMANEW_LIB_FILTER_TRACKERS] = trackers }
}

internal suspend fun PreferenceManager.setChimanewFilterCategorySetsImpl(includeIds: Set<Long>, excludeIds: Set<Long>) {
    context.dataStore.edit {
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] = includeIds.map { id -> id.toString() }.toSet()
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] = excludeIds.map { id -> id.toString() }.toSet()
    }
}

internal suspend fun PreferenceManager.setChimanewOverlayToggleImpl(key: String, enabled: Boolean) {
    context.dataStore.edit { prefs ->
        when (key.uppercase()) {
            "REMAINING" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_REMAINING_BADGE] = enabled
            "PROGRESS" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_PROGRESS_BADGE] = enabled
            "TYPE" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TYPE_BADGE] = enabled
            "SCORE" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_SCORE_BADGE] = enabled
            "CONTINUE" -> {
                prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE] = enabled
                prefs[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS] = enabled
            }
            "TABS" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_CATEGORY_TABS] = enabled
            "COUNTS" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_TAB_COUNTS] = enabled
            "HIDDEN" -> prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_HIDDEN_CATS] = enabled
            "GROUP_ANIME_SEASONS" -> prefs[PreferencesKeys.CHIMANEW_LIB_GROUP_ANIME_SEASONS] = enabled
        }
    }
}

internal suspend fun PreferenceManager.setDefaultLibraryCategoryIdImpl(categoryId: Long?) {
    context.dataStore.edit { prefs ->
        if (categoryId == null || categoryId <= 0L) {
            prefs.remove(PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID)
        } else {
            prefs[PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID] = categoryId
        }
    }
}

internal suspend fun PreferenceManager.resetChimanewLibraryFiltersImpl() {
    context.dataStore.edit {
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_STARTED] = TriStateFilter.OFF.name
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_COMPLETED] = TriStateFilter.OFF.name
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_UNREAD] = TriStateFilter.OFF.name
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_RATED] = TriStateFilter.OFF.name
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_FAVORITE] = TriStateFilter.OFF.name
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_MEDIA_TYPES] = emptySet()
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_TRACKERS] = emptySet()
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] = emptySet()
        it[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] = emptySet()
        it[PreferencesKeys.LIB_FILTER_GROUPS_ONLY] = false
        it[PreferencesKeys.LIB_FILTER_LOCAL_EPUBS_ONLY] = false
    }
}

internal suspend fun PreferenceManager.setFilterGroupsOnlyImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.LIB_FILTER_GROUPS_ONLY] = enabled }
}

internal suspend fun PreferenceManager.setFilterLocalEpubsOnlyImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.LIB_FILTER_LOCAL_EPUBS_ONLY] = enabled }
}

internal fun PreferenceManager.buildLocalBooksSettingsFlow(): Flow<LocalBooksSettings> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.LOCAL_BOOKS_SETTINGS_JSON].orEmpty()
        val resolved = if (raw.isBlank()) LocalBooksSettings()
        else runCatching {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                .decodeFromString<LocalBooksSettings>(raw)
        }.getOrDefault(LocalBooksSettings())
        PreferenceManager.cachedLocalBooksSettings = resolved
        resolved
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateLocalBooksSettingsImpl(transform: (LocalBooksSettings) -> LocalBooksSettings) {
    val codec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
    context.dataStore.edit { prefs ->
        val raw = prefs[PreferencesKeys.LOCAL_BOOKS_SETTINGS_JSON].orEmpty()
        val current = if (raw.isBlank()) LocalBooksSettings()
        else runCatching { codec.decodeFromString<LocalBooksSettings>(raw) }.getOrDefault(LocalBooksSettings())
        val next = transform(current)
        PreferenceManager.cachedLocalBooksSettings = next
        prefs[PreferencesKeys.LOCAL_BOOKS_SETTINGS_JSON] = codec.encodeToString(LocalBooksSettings.serializer(), next)
    }
}

internal fun PreferenceManager.buildChimanewBridgeSettingsFlow(): Flow<ChimanewBridgeSettings> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.CHIMANEW_BRIDGE_SETTINGS_JSON].orEmpty()
        if (raw.isBlank()) ChimanewBridgeSettings()
        else runCatching {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                .decodeFromString<ChimanewBridgeSettings>(raw)
        }.getOrDefault(ChimanewBridgeSettings())
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateChimanewBridgeSettingsImpl(transform: (ChimanewBridgeSettings) -> ChimanewBridgeSettings) {
    val codec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
    context.dataStore.edit { prefs ->
        val raw = prefs[PreferencesKeys.CHIMANEW_BRIDGE_SETTINGS_JSON].orEmpty()
        val current = if (raw.isBlank()) ChimanewBridgeSettings()
        else runCatching { codec.decodeFromString<ChimanewBridgeSettings>(raw) }.getOrDefault(ChimanewBridgeSettings())
        val next = transform(current)
        prefs[PreferencesKeys.CHIMANEW_BRIDGE_SETTINGS_JSON] = codec.encodeToString(ChimanewBridgeSettings.serializer(), next)
    }
}

internal fun PreferenceManager.buildCatalogAddonsSettingsFlow(): Flow<CatalogAddonsSettings> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.CATALOG_ADDONS_SETTINGS_JSON].orEmpty()
        if (raw.isBlank()) CatalogAddonsSettings()
        else runCatching {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
                .decodeFromString<CatalogAddonsSettings>(raw)
        }.getOrDefault(CatalogAddonsSettings())
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateCatalogAddonsSettingsImpl(transform: (CatalogAddonsSettings) -> CatalogAddonsSettings) {
    val codec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }
    context.dataStore.edit { prefs ->
        val raw = prefs[PreferencesKeys.CATALOG_ADDONS_SETTINGS_JSON].orEmpty()
        val current = if (raw.isBlank()) CatalogAddonsSettings()
        else runCatching { codec.decodeFromString<CatalogAddonsSettings>(raw) }.getOrDefault(CatalogAddonsSettings())
        val next = transform(current)
        prefs[PreferencesKeys.CATALOG_ADDONS_SETTINGS_JSON] = codec.encodeToString(CatalogAddonsSettings.serializer(), next)
    }
}

internal suspend fun PreferenceManager.setHomeAddonRailEnabledImpl(railId: String, enabled: Boolean) {
    updateCatalogAddonsSettings { current ->
        val nextDisabled = if (enabled) {
            current.disabledHomeAddonRailIds - railId
        } else {
            current.disabledHomeAddonRailIds + railId
        }
        current.copy(disabledHomeAddonRailIds = nextDisabled)
    }
}

internal suspend fun PreferenceManager.setLibraryGroupCardStyleImpl(style: LibraryGroupCardStyle) {
    context.dataStore.edit { it[PreferencesKeys.LIB_GROUP_CARD_STYLE] = style.name }
}

internal suspend fun PreferenceManager.setShowGroupMediumLabelsImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] = enabled }
}

internal suspend fun PreferenceManager.setOpenedGroupGridViewImpl(isGrid: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] = isGrid }
}

internal fun PreferenceManager.buildGroupGlobalDefaultsFlow(): Flow<GroupViewSettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.GROUP_GLOBAL_DEFAULTS]
        val parsed = if (raw.isNullOrBlank()) {
            GroupViewSettings(
                displayMode = if (prefs[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] == true) {
                    LibraryDisplayMode.COMFORTABLE_GRID.name
                } else {
                    LibraryDisplayMode.LIST.name
                },
                showTypeBadge = prefs[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] ?: false
            )
        } else {
            runCatching { groupViewJson.decodeFromString<GroupViewSettings>(raw) }
                .getOrDefault(GroupViewSettings())
        }
        parsed.also { PreferenceManager.cachedGroupGlobalDefaults = it }
    }
    .distinctUntilChanged()

internal fun PreferenceManager.buildPerGroupViewSettingsFlow(): Flow<Map<Long, GroupViewSettings>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS]
        val decoded = if (raw.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching {
                groupViewJson.decodeFromString<Map<String, GroupViewSettings>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }
        decoded.also { PreferenceManager.cachedPerGroupViewSettings = it }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateGroupGlobalDefaultsImpl(transform: (GroupViewSettings) -> GroupViewSettings) {
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.GROUP_GLOBAL_DEFAULTS]?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { groupViewJson.decodeFromString<GroupViewSettings>(raw) }.getOrNull()
        } ?: PreferenceManager.cachedGroupGlobalDefaults
        val updated = transform(current)
        PreferenceManager.cachedGroupGlobalDefaults = updated
        prefs[PreferencesKeys.GROUP_GLOBAL_DEFAULTS] = groupViewJson.encodeToString(updated)
        prefs[PreferencesKeys.LIB_SHOW_GROUP_MEDIUM_LABELS] = updated.showTypeBadge
        prefs[PreferencesKeys.LIB_OPENED_GROUP_GRID_VIEW] = updated.displayMode != LibraryDisplayMode.LIST.name
    }
}

internal suspend fun PreferenceManager.applyGroupSettingsAsGlobalDefaultImpl(settings: GroupViewSettings) {
    val cleanDefault = settings.copy(
        selectedStatus = "ALL",
        filterStarted = TriStateFilter.OFF.name,
        filterCompleted = TriStateFilter.OFF.name,
        filterUnread = TriStateFilter.OFF.name,
        filterRated = TriStateFilter.OFF.name,
        filterFavorite = TriStateFilter.OFF.name,
        filterMediaTypes = emptySet(),
        filterTrackers = emptySet()
    )
    updateGroupGlobalDefaults { cleanDefault }
}

internal suspend fun PreferenceManager.updatePerGroupSettingsImpl(groupId: Long, transform: (GroupViewSettings) -> GroupViewSettings) {
    context.dataStore.edit { prefs ->
        val map = prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS]?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { groupViewJson.decodeFromString<Map<String, GroupViewSettings>>(raw) }.getOrNull()
        }?.toMutableMap() ?: mutableMapOf()
        val key = groupId.toString()
        val existed = map.containsKey(key)
        val rawStored = map[key] ?: PreferenceManager.cachedPerGroupViewSettings[groupId]
        val global = PreferenceManager.cachedGroupGlobalDefaults
        val base = rawStored?.resolveWithGlobalDefaults(global) ?: global
        val updated = transform(base)
        val layoutChanged = updated.displayMode != base.displayMode ||
            updated.portraitColumns != base.portraitColumns ||
            updated.landscapeColumns != base.landscapeColumns ||
            updated.sortOption != base.sortOption ||
            updated.sortAscending != base.sortAscending ||
            updated.showTypeBadge != base.showTypeBadge ||
            updated.showScoreBadge != base.showScoreBadge ||
            updated.showRemainingBadge != base.showRemainingBadge ||
            updated.showQuickContinue != base.showQuickContinue
        val finalSettings = updated.copy(
            overridesDisplayLayout = if (existed) ((rawStored?.overridesDisplayLayout ?: true) || layoutChanged) else layoutChanged
        )
        map[key] = finalSettings
        prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS] = groupViewJson.encodeToString(map)
    }
}

internal suspend fun PreferenceManager.resetPerGroupSettingsImpl(groupId: Long) {
    context.dataStore.edit { prefs ->
        val map = prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS]?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { groupViewJson.decodeFromString<Map<String, GroupViewSettings>>(raw) }.getOrNull()
        }?.toMutableMap() ?: return@edit
        if (map.remove(groupId.toString()) != null) {
            prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS] = groupViewJson.encodeToString(map)
        }
    }
}

internal suspend fun PreferenceManager.cleanupDeletedGroupsImpl(groupIds: Collection<Long>) {
    if (groupIds.isEmpty()) return
    val idStrings = groupIds.filter { it > 0L }.mapTo(HashSet()) { it.toString() }
    if (idStrings.isEmpty()) return
    context.dataStore.edit { prefs ->
        val rawViewMap = prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS]
        if (!rawViewMap.isNullOrBlank()) {
            val map = runCatching { groupViewJson.decodeFromString<Map<String, GroupViewSettings>>(rawViewMap) }
                .getOrNull()?.toMutableMap()
            if (map != null && map.keys.removeAll(idStrings)) {
                prefs[PreferencesKeys.PER_GROUP_VIEW_SETTINGS] = groupViewJson.encodeToString(map)
            }
        }
        val pinned = prefs[PreferencesKeys.PINNED_GROUP_IDS]
        if (!pinned.isNullOrEmpty()) {
            val nextPinned = pinned - idStrings
            if (nextPinned.size != pinned.size) {
                prefs[PreferencesKeys.PINNED_GROUP_IDS] = nextPinned
            }
        }
    }
}

internal fun PreferenceManager.buildPromptCategoriesOnAddFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { (it[PreferencesKeys.PROMPT_CATEGORIES_ON_ADD] ?: true).also { v -> PreferenceManager.cachedPromptCategoriesOnAdd = v } }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setPromptCategoriesOnAddImpl(enabled: Boolean) {
    PreferenceManager.cachedPromptCategoriesOnAdd = enabled
    context.dataStore.edit { it[PreferencesKeys.PROMPT_CATEGORIES_ON_ADD] = enabled }
}

internal fun PreferenceManager.buildPromptGroupOnAddFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { (it[PreferencesKeys.PROMPT_GROUP_ON_ADD] ?: true).also { v -> PreferenceManager.cachedPromptGroupOnAdd = v } }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setPromptGroupOnAddImpl(enabled: Boolean) {
    PreferenceManager.cachedPromptGroupOnAdd = enabled
    context.dataStore.edit { it[PreferencesKeys.PROMPT_GROUP_ON_ADD] = enabled }
}

internal fun PreferenceManager.buildPromptCategoriesInQueueFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { (it[PreferencesKeys.PROMPT_CATEGORIES_IN_QUEUE] ?: true).also { v -> PreferenceManager.cachedPromptCategoriesInQueue = v } }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setPromptCategoriesInQueueImpl(enabled: Boolean) {
    PreferenceManager.cachedPromptCategoriesInQueue = enabled
    context.dataStore.edit { it[PreferencesKeys.PROMPT_CATEGORIES_IN_QUEUE] = enabled }
}

internal fun PreferenceManager.buildPromptGroupInQueueFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { (it[PreferencesKeys.PROMPT_GROUP_IN_QUEUE] ?: true).also { v -> PreferenceManager.cachedPromptGroupInQueue = v } }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setPromptGroupInQueueImpl(enabled: Boolean) {
    PreferenceManager.cachedPromptGroupInQueue = enabled
    context.dataStore.edit { it[PreferencesKeys.PROMPT_GROUP_IN_QUEUE] = enabled }
}

internal fun PreferenceManager.buildShowHeroTitleLogosFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { (it[PreferencesKeys.SHOW_HERO_TITLE_LOGOS] ?: true).also { v -> PreferenceManager.cachedShowHeroTitleLogos = v } }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setShowHeroTitleLogosImpl(enabled: Boolean) {
    PreferenceManager.cachedShowHeroTitleLogos = enabled
    context.dataStore.edit { it[PreferencesKeys.SHOW_HERO_TITLE_LOGOS] = enabled }
}

internal fun PreferenceManager.buildHasCompletedOnboardingFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { (it[PreferencesKeys.HAS_COMPLETED_ONBOARDING] ?: false).also { v -> PreferenceManager.cachedHasCompletedOnboarding = v } }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setHasCompletedOnboardingImpl(completed: Boolean) {
    PreferenceManager.cachedHasCompletedOnboarding = completed
    context.dataStore.edit { it[PreferencesKeys.HAS_COMPLETED_ONBOARDING] = completed }
}

internal fun PreferenceManager.buildHasAcceptedDantotsuRulesFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { (it[PreferencesKeys.HAS_ACCEPTED_DANTOTSU_RULES] ?: false).also { v -> PreferenceManager.cachedHasAcceptedDantotsuRules = v } }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setHasAcceptedDantotsuRulesImpl(accepted: Boolean) {
    PreferenceManager.cachedHasAcceptedDantotsuRules = accepted
    context.dataStore.edit { it[PreferencesKeys.HAS_ACCEPTED_DANTOTSU_RULES] = accepted }
}

internal fun PreferenceManager.buildHasSeenDiscordInvitePromptFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.HAS_SEEN_DISCORD_INVITE_PROMPT] ?: false }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setHasSeenDiscordInvitePromptImpl(seen: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.HAS_SEEN_DISCORD_INVITE_PROMPT] = seen }
}

internal fun PreferenceManager.buildCheckUpdatesOnStartupFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.CHECK_UPDATES_ON_STARTUP] ?: true }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setCheckUpdatesOnStartupImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.CHECK_UPDATES_ON_STARTUP] = enabled }
}

internal fun PreferenceManager.parseEditionOrders(raw: String?): Map<String, List<Long>> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        Json { ignoreUnknownKeys = true }.decodeFromString<Map<String, List<Long>>>(raw)
    }.getOrDefault(emptyMap())
}

internal fun PreferenceManager.buildCrossMediumEditionOrdersFlow(): Flow<Map<String, List<Long>>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { parseEditionOrders(it[PreferencesKeys.CROSS_MEDIUM_EDITION_ORDERS]) }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateCrossMediumEditionOrderImpl(groupId: String, orderedMediaIds: List<Long>) {
    if (groupId.isBlank()) return
    context.dataStore.edit { prefs ->
        val current = parseEditionOrders(prefs[PreferencesKeys.CROSS_MEDIUM_EDITION_ORDERS]).toMutableMap()
        if (orderedMediaIds.isEmpty()) current.remove(groupId) else current[groupId] = orderedMediaIds.distinct()
        prefs[PreferencesKeys.CROSS_MEDIUM_EDITION_ORDERS] = Json.encodeToString(current)
    }
}

internal suspend fun PreferenceManager.setMediaCategoriesImpl(mediaId: Long, categoryIds: Set<Long>) {
    if (mediaId <= 0L) return
    context.dataStore.edit { prefs ->
        val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS]).toMutableMap()
        if (categoryIds.isEmpty()) current.remove(mediaId) else current[mediaId] = categoryIds
        prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
    }
}

internal suspend fun PreferenceManager.setCategoriesForMediaBatchImpl(mediaIds: Collection<Long>, categoryIds: Set<Long>) {
    if (mediaIds.isEmpty()) return
    context.dataStore.edit { prefs ->
        val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS]).toMutableMap()
        for (mediaId in mediaIds) {
            if (mediaId <= 0L) continue
            if (categoryIds.isEmpty()) current.remove(mediaId) else current[mediaId] = categoryIds
        }
        prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
    }
}

internal suspend fun PreferenceManager.assignCategoriesToMediaBatchImpl(
    mediaIds: Collection<Long>,
    addIds: Set<Long>,
    removeIds: Set<Long>
) {
    if (mediaIds.isEmpty() || (addIds.isEmpty() && removeIds.isEmpty())) return
    context.dataStore.edit { prefs ->
        val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS]).toMutableMap()
        for (mediaId in mediaIds) {
            if (mediaId <= 0L) continue
            val next = ((current[mediaId].orEmpty() - removeIds) + addIds)
            if (next.isEmpty()) current.remove(mediaId) else current[mediaId] = next
        }
        prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
    }
}

internal suspend fun PreferenceManager.removeCategoryFromAllMediaImpl(categoryId: Long) {
    context.dataStore.edit { prefs ->
        val current = parseCategoryAssignments(prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS])
            .mapValues { (_, cats) -> cats - categoryId }
            .filterValues { it.isNotEmpty() }
        prefs[PreferencesKeys.CHIMANEW_CATEGORY_ASSIGNMENTS] = encodeCategoryAssignments(current)
        val inc = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] ?: emptySet()) - categoryId.toString()
        val exc = (prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] ?: emptySet()) - categoryId.toString()
        val heroCats = (prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] ?: emptySet()) - categoryId.toString()
        prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_INC] = inc
        prefs[PreferencesKeys.CHIMANEW_LIB_FILTER_CAT_EXC] = exc
        prefs[PreferencesKeys.HOME_HERO_CUSTOM_CATEGORY_IDS] = heroCats
        val rawPerTab = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]
        if (!rawPerTab.isNullOrBlank()) {
            val perTabJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }
            val perTabMap = runCatching {
                perTabJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(rawPerTab)
            }.getOrNull()
            if (perTabMap != null) {
                var changed = false
                val cleaned = perTabMap.mapValues { (_, st) ->
                    val nextInc = st.filterIncludeCategoryIds - categoryId
                    val nextExc = st.filterExcludeCategoryIds - categoryId
                    if (nextInc.size != st.filterIncludeCategoryIds.size || nextExc.size != st.filterExcludeCategoryIds.size) {
                        changed = true
                        st.copy(filterIncludeCategoryIds = nextInc, filterExcludeCategoryIds = nextExc)
                    } else st
                }
                if (changed) {
                    prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON] = perTabJson.encodeToString(cleaned)
                }
            }
        }
        if (prefs[PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID] == categoryId) {
            prefs.remove(PreferencesKeys.CHIMANEW_LIB_DEFAULT_CATEGORY_ID)
        }
    }
}

internal fun PreferenceManager.buildVnSpoilerLevelFlow(): Flow<VnSpoilerLevel> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        VnSpoilerLevel.fromLevel(prefs[PreferencesKeys.VN_SPOILER_LEVEL])
    }

internal suspend fun PreferenceManager.updateVnSpoilerLevelImpl(level: VnSpoilerLevel) {
    PreferenceManager.cachedVnSpoilerLevel = level
    context.dataStore.edit { it[PreferencesKeys.VN_SPOILER_LEVEL] = level.level }
}

internal fun PreferenceManager.buildVnNsfwFilterModeFlow(): Flow<VnNsfwFilterMode> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        VnNsfwFilterMode.fromName(prefs[PreferencesKeys.VN_NSFW_FILTER_MODE])
    }

internal suspend fun PreferenceManager.updateVnNsfwFilterModeImpl(mode: VnNsfwFilterMode) {
    PreferenceManager.cachedVnNsfwFilterMode = mode
    context.dataStore.edit { it[PreferencesKeys.VN_NSFW_FILTER_MODE] = mode.name }
}

internal fun PreferenceManager.buildFanfictionEnabledFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.FANFICTION_ENABLED] ?: true }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateFanfictionEnabledImpl(enabled: Boolean) {
    setMediaTabHidden(MediaTabKey.FANFICTION, !enabled)
}

internal fun PreferenceManager.buildFanficNsfwFilterModeFlow(): Flow<VnNsfwFilterMode> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        VnNsfwFilterMode.fromName(prefs[PreferencesKeys.FANFIC_NSFW_FILTER_MODE])
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateFanficNsfwFilterModeImpl(mode: VnNsfwFilterMode) {
    PreferenceManager.cachedFanficNsfwFilterMode = mode
    context.dataStore.edit { it[PreferencesKeys.FANFIC_NSFW_FILTER_MODE] = mode.name }
}

internal fun PreferenceManager.buildUniversalHeroBannerBlurFlow(): Flow<HeroBannerBlurLevel> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]) }
    .distinctUntilChanged()

internal fun PreferenceManager.buildCategoryHeroBannerBlurOverridesFlow(): Flow<Map<String, HeroBannerBlurLevel>> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES]) }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateUniversalHeroBannerBlurImpl(level: HeroBannerBlurLevel) {
    context.dataStore.edit { it[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR] = level.name }
}

internal suspend fun PreferenceManager.updateCategoryHeroBannerBlurOverrideImpl(type: MediaType, level: HeroBannerBlurLevel?) {
    context.dataStore.edit { prefs ->
        val current = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES]).toMutableMap()
        if (level == null) {
            current.remove(type.name)
        } else {
            current[type.name] = level
        }
        prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES] = HeroBannerBlurLevel.encodeOverrides(current)
    }
}

internal suspend fun PreferenceManager.clearAllCategoryHeroBannerBlurOverridesImpl() {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES] = ""
    }
}
