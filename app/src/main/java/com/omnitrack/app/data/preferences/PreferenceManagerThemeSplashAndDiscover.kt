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

internal fun PreferenceManager.buildPresentationSettingsFlow(): Flow<PresentationSettings> = context.dataStore.data
    .catch { exception ->
        if (exception is IOException || exception is ClassCastException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }
    .map { prefs ->
        val resolved = PresentationSettings(
            detailsPagePresentation = prefs[PreferencesKeys.DETAILS_PAGE_PRESENTATION]?.let {
                DetailsPagePresentation.fromName(it)
            } ?: DetailsPagePresentation.HERO,
            autoCenterCoverWhenNoBanner = prefs[PreferencesKeys.AUTO_CENTER_COVER_WHEN_NO_BANNER] ?: true,
            // Cinema Showcase was retired; always coerce to Full-Bleed Hero cleanly.
            bannerSizing = BannerSizing.FULL_BLEED,
            fallbackBackgroundStyle = prefs[PreferencesKeys.FALLBACK_BACKGROUND_STYLE]?.let {
                runCatching { FallbackBackgroundStyle.valueOf(it) }.getOrNull()
            } ?: FallbackBackgroundStyle.CINEMATIC_BLUR,
            universalBannerBlur = HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]),
            categoryBannerBlurOverrides = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES])
        )
        PreferenceManager.cachedPresentationSettings = resolved
        resolved
    }
    .distinctUntilChanged()

internal fun PreferenceManager.buildThemeSettingsFlow(): Flow<OmniThemeSettings> = context.dataStore.data
    .catch { exception ->
        if (exception is IOException || exception is ClassCastException) emit(emptyPreferences()) else throw exception
    }
    .map { prefs ->
        val savedThemeName = prefs[PreferencesKeys.APP_THEME]
        val resolvedTheme = if (savedThemeName != null) {
            OmniAppTheme.fromName(savedThemeName)
        } else {
            val isExistingInstall = prefs[PreferencesKeys.HAS_COMPLETED_ONBOARDING] == true ||
                prefs.asMap().isNotEmpty()
            if (isExistingInstall) OmniAppTheme.GOLD else OmniAppTheme.WHITE
        }
        val resolved = OmniThemeSettings(
            theme = resolvedTheme,
            amoledBlack = prefs[PreferencesKeys.APP_AMOLED_BLACK] ?: true,
            customFirstHex = prefs[PreferencesKeys.APP_CUSTOM_FIRST_HEX] ?: "#E8C26A",
            customSecondHex = prefs[PreferencesKeys.APP_CUSTOM_SECOND_HEX] ?: "#35D6E8",
            splashAccentHex = prefs[PreferencesKeys.APP_SPLASH_ACCENT_HEX] ?: ""
        )
        PreferenceManager.cachedThemeSettings = resolved
        resolved
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.ensureDefaultThemeInitializedImpl(isExistingInstall: Boolean) {
    context.dataStore.edit { prefs ->
        if (prefs[PreferencesKeys.APP_THEME] == null) {
            val existing = isExistingInstall ||
                prefs[PreferencesKeys.HAS_COMPLETED_ONBOARDING] == true ||
                prefs.asMap().isNotEmpty()
            prefs[PreferencesKeys.APP_THEME] = if (existing) {
                OmniAppTheme.GOLD.name
            } else {
                OmniAppTheme.WHITE.name
            }
        }
    }
}

internal suspend fun PreferenceManager.updateAppThemeImpl(theme: OmniAppTheme) {
    context.dataStore.edit { it[PreferencesKeys.APP_THEME] = theme.name }
}

internal suspend fun PreferenceManager.updateAmoledBlackImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.APP_AMOLED_BLACK] = enabled }
}

internal suspend fun PreferenceManager.updateCustomThemeFirstHexImpl(hex: String) {
    context.dataStore.edit { it[PreferencesKeys.APP_CUSTOM_FIRST_HEX] = hex.trim().uppercase() }
}

internal suspend fun PreferenceManager.updateCustomThemeSecondHexImpl(hex: String) {
    context.dataStore.edit { it[PreferencesKeys.APP_CUSTOM_SECOND_HEX] = hex.trim().uppercase() }
}

internal suspend fun PreferenceManager.updateSplashAccentHexImpl(hex: String) {
    context.dataStore.edit { it[PreferencesKeys.APP_SPLASH_ACCENT_HEX] = hex.trim().uppercase() }
}

internal fun PreferenceManager.buildDiscoverLayoutStyleFlow(): Flow<DiscoverLayoutStyle> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs -> DiscoverLayoutStyle.fromName(prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE]) }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateDiscoverLayoutStyleImpl(style: DiscoverLayoutStyle) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE] = style.name
    }
}

internal fun PreferenceManager.buildDiscoverCustomizationSettingsFlow(): Flow<DiscoverCustomizationSettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        DiscoverCustomizationSettings(
            layoutStyle = DiscoverLayoutStyle.fromName(prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE]),
            showSpotlightBanner = prefs[PreferencesKeys.DISCOVER_SHOW_SPOTLIGHT] ?: true,
            dimHeroBanner = prefs[PreferencesKeys.DISCOVER_DIM_HERO_BANNER] ?: true,
            showQuickSearchChips = prefs[PreferencesKeys.DISCOVER_SHOW_QUICK_CHIPS] ?: true,
            showSubFilters = prefs[PreferencesKeys.DISCOVER_SHOW_SUB_FILTERS] ?: true,
            showInYourLibraryShelf = prefs[PreferencesKeys.DISCOVER_SHOW_IN_LIBRARY] ?: true,
            showCustomEntryCard = prefs[PreferencesKeys.DISCOVER_SHOW_CUSTOM_ENTRY] ?: true,
            showAiToggle = prefs[PreferencesKeys.DISCOVER_SHOW_AI_TOGGLE] ?: true,
            showStreamingServices = prefs[PreferencesKeys.DISCOVER_SHOW_STREAMING_SERVICES] ?: true,
            showTop10Today = prefs[PreferencesKeys.DISCOVER_SHOW_TOP10] ?: true,
            showDailyCriticsPick = prefs[PreferencesKeys.DISCOVER_SHOW_CRITICS_PICK] ?: true,
            showTasteMatched = prefs[PreferencesKeys.DISCOVER_SHOW_TASTE_MATCHED] ?: true,
            showCuratedRows = prefs[PreferencesKeys.DISCOVER_SHOW_CURATED_ROWS] ?: true,
            showSwipeQueueButton = prefs[PreferencesKeys.DISCOVER_SHOW_SWIPE_QUEUE] ?: true,
            disabledCategories = prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] ?: emptySet(),
            disabledShelves = prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet(),
            shelfOrders = prefs[PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON]
                ?.takeIf { it.isNotBlank() }
                ?.let { raw ->
                    runCatching {
                        kotlinx.serialization.json.Json.decodeFromString<Map<String, List<String>>>(raw)
                    }.getOrDefault(emptyMap())
                } ?: emptyMap(),
            universalBannerBlur = HeroBannerBlurLevel.fromName(prefs[PreferencesKeys.UNIVERSAL_HERO_BANNER_BLUR]),
            categoryBannerBlurOverrides = HeroBannerBlurLevel.parseOverrides(prefs[PreferencesKeys.CATEGORY_HERO_BANNER_BLUR_OVERRIDES])
        )
    }
    .distinctUntilChanged()
    .onEach { PreferenceManager.cachedDiscoverCustomizationSettings = it }

internal suspend fun PreferenceManager.setDiscoverShowSpotlightImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_SPOTLIGHT] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverDimHeroBannerImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_DIM_HERO_BANNER] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowQuickChipsImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_QUICK_CHIPS] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowSubFiltersImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_SUB_FILTERS] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowInLibraryImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_IN_LIBRARY] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowCustomEntryImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_CUSTOM_ENTRY] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowAiToggleImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_AI_TOGGLE] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowStreamingServicesImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_STREAMING_SERVICES] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowTop10TodayImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_TOP10] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowDailyCriticsPickImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_CRITICS_PICK] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowTasteMatchedImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_TASTE_MATCHED] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowCuratedRowsImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_CURATED_ROWS] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverShowSwipeQueueButtonImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.DISCOVER_SHOW_SWIPE_QUEUE] = enabled }
}

internal suspend fun PreferenceManager.setDiscoverCategoryEnabledImpl(category: MediaType, enabled: Boolean) {
    context.dataStore.edit { prefs ->
        val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] ?: emptySet()).toMutableSet()
        if (enabled) current.remove(category.name) else current.add(category.name)
        prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] = current
    }
}

internal suspend fun PreferenceManager.setDiscoverAllCategoriesEnabledImpl() {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] = emptySet()
    }
}

internal suspend fun PreferenceManager.setDiscoverShelfEnabledImpl(shelfId: String, enabled: Boolean) {
    context.dataStore.edit { prefs ->
        val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet()).toMutableSet()
        if (enabled) current.remove(shelfId) else current.add(shelfId)
        prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = current
    }
}

internal suspend fun PreferenceManager.setDiscoverVerticalShelvesEnabledImpl(category: MediaType, enabled: Boolean) {
    val ids = DiscoverShelfCatalog.shelvesForCategory(category).map { it.id }
    context.dataStore.edit { prefs ->
        val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet()).toMutableSet()
        if (enabled) current.removeAll(ids.toSet()) else current.addAll(ids)
        prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = current
    }
}

internal suspend fun PreferenceManager.setDiscoverShelvesEnabledImpl(shelfIds: List<String>, enabled: Boolean) {
    if (shelfIds.isEmpty()) return
    context.dataStore.edit { prefs ->
        val current = (prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] ?: emptySet()).toMutableSet()
        if (enabled) current.removeAll(shelfIds.toSet()) else current.addAll(shelfIds)
        prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = current
    }
}

internal suspend fun PreferenceManager.setDiscoverShelfOrderImpl(category: MediaType, orderedIds: List<String>) {
    context.dataStore.edit { prefs ->
        val currentMap = prefs[PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON]
            ?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                runCatching {
                    kotlinx.serialization.json.Json.decodeFromString<Map<String, List<String>>>(raw)
                }.getOrDefault(emptyMap())
            }?.toMutableMap() ?: mutableMapOf()
        currentMap[category.name] = orderedIds.distinct()
        prefs[PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON] =
            kotlinx.serialization.json.Json.encodeToString(currentMap)
    }
}

internal suspend fun PreferenceManager.resetDiscoverDefaultsImpl() {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.DISCOVER_LAYOUT_STYLE] = DiscoverLayoutStyle.EDITORIAL_SPOTLIGHT.name
        prefs[PreferencesKeys.DISCOVER_SHOW_SPOTLIGHT] = true
        prefs[PreferencesKeys.DISCOVER_DIM_HERO_BANNER] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_QUICK_CHIPS] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_SUB_FILTERS] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_IN_LIBRARY] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_CUSTOM_ENTRY] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_AI_TOGGLE] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_STREAMING_SERVICES] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_TOP10] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_CRITICS_PICK] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_TASTE_MATCHED] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_CURATED_ROWS] = true
        prefs[PreferencesKeys.DISCOVER_SHOW_SWIPE_QUEUE] = true
        prefs[PreferencesKeys.DISCOVER_DISABLED_CATEGORIES] = emptySet()
        prefs[PreferencesKeys.DISCOVER_DISABLED_SHELVES] = emptySet()
        prefs.remove(PreferencesKeys.DISCOVER_SHELF_ORDERS_JSON)
    }
}

internal suspend fun PreferenceManager.updateDetailsPagePresentationImpl(presentation: DetailsPagePresentation) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.DETAILS_PAGE_PRESENTATION] = presentation.name
    }
}

internal suspend fun PreferenceManager.updateAutoCenterCoverWhenNoBannerImpl(enabled: Boolean) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.AUTO_CENTER_COVER_WHEN_NO_BANNER] = enabled
    }
}

internal suspend fun PreferenceManager.updateBannerSizingImpl(sizing: BannerSizing) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.BANNER_SIZING] = sizing.name
    }
}

internal suspend fun PreferenceManager.updateFallbackBackgroundStyleImpl(style: FallbackBackgroundStyle) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.FALLBACK_BACKGROUND_STYLE] = style.name
    }
}

internal fun PreferenceManager.buildGeminiApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.GEMINI_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateGeminiApiKeyImpl(key: String) {
    context.dataStore.edit { it[PreferencesKeys.GEMINI_API_KEY] = key }
}

internal fun PreferenceManager.buildGeminiModelFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.GEMINI_MODEL] ?: "gemini-4-hydrogen" }

internal suspend fun PreferenceManager.updateGeminiModelImpl(model: String) {
    context.dataStore.edit { it[PreferencesKeys.GEMINI_MODEL] = model }
}

internal suspend fun PreferenceManager.selectPresetGeminiModelImpl(model: String) {
    context.dataStore.edit {
        it[PreferencesKeys.USE_CUSTOM_GEMINI_MODEL] = false
        it[PreferencesKeys.GEMINI_MODEL] = model
    }
}

internal fun PreferenceManager.buildCustomGeminiModelFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.CUSTOM_GEMINI_MODEL] ?: "" }

internal suspend fun PreferenceManager.updateCustomGeminiModelImpl(customModel: String) {
    context.dataStore.edit { it[PreferencesKeys.CUSTOM_GEMINI_MODEL] = customModel }
}

internal fun PreferenceManager.buildUseCustomGeminiModelFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.USE_CUSTOM_GEMINI_MODEL] ?: false }

internal suspend fun PreferenceManager.updateUseCustomGeminiModelImpl(useCustom: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.USE_CUSTOM_GEMINI_MODEL] = useCustom }
}

internal fun PreferenceManager.buildActiveGeminiModelFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val useCustom = prefs[PreferencesKeys.USE_CUSTOM_GEMINI_MODEL] ?: false
        val custom = prefs[PreferencesKeys.CUSTOM_GEMINI_MODEL] ?: ""
        val preset = prefs[PreferencesKeys.GEMINI_MODEL] ?: "gemini-4-hydrogen"
        if (useCustom && custom.isNotBlank()) custom.trim() else preset
    }

internal fun PreferenceManager.buildOpenRouterApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.OPENROUTER_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateOpenRouterApiKeyImpl(key: String) {
    context.dataStore.edit { it[PreferencesKeys.OPENROUTER_API_KEY] = key }
}

internal fun PreferenceManager.buildTmdbApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.TMDB_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateTmdbApiKeyImpl(key: String) {
    PreferenceManager.cachedTmdbApiKey = key
    context.dataStore.edit { it[PreferencesKeys.TMDB_API_KEY] = key }
}

internal fun PreferenceManager.buildFanartApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.FANART_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateFanartApiKeyImpl(key: String) {
    context.dataStore.edit { it[PreferencesKeys.FANART_API_KEY] = key }
}

internal fun PreferenceManager.buildSteamGridDbApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.STEAMGRIDDB_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateSteamGridDbApiKeyImpl(key: String) {
    PreferenceManager.cachedSteamGridDbApiKey = key
    context.dataStore.edit { it[PreferencesKeys.STEAMGRIDDB_API_KEY] = key }
}

internal fun PreferenceManager.buildIgdbClientIdFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.IGDB_CLIENT_ID] ?: "" }

internal fun PreferenceManager.buildIgdbClientSecretFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.IGDB_CLIENT_SECRET] ?: "" }

internal fun PreferenceManager.buildComicVineApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.COMIC_VINE_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateComicVineApiKeyImpl(key: String) {
    PreferenceManager.cachedComicVineApiKey = key
    context.dataStore.edit { it[PreferencesKeys.COMIC_VINE_API_KEY] = key }
}

internal fun PreferenceManager.buildMetronUsernameFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.METRON_USERNAME] ?: "" }

internal fun PreferenceManager.buildMetronPasswordFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.METRON_PASSWORD] ?: "" }

internal suspend fun PreferenceManager.updateMetronCredentialsImpl(username: String, password: String) {
    PreferenceManager.cachedMetronUsername = username
    PreferenceManager.cachedMetronPassword = password
    context.dataStore.edit {
        it[PreferencesKeys.METRON_USERNAME] = username
        it[PreferencesKeys.METRON_PASSWORD] = password
    }
}

internal suspend fun PreferenceManager.updateIgdbCredentialsImpl(clientId: String, clientSecret: String) {
    PreferenceManager.cachedIgdbClientId = clientId
    PreferenceManager.cachedIgdbClientSecret = clientSecret
    context.dataStore.edit {
        it[PreferencesKeys.IGDB_CLIENT_ID] = clientId
        it[PreferencesKeys.IGDB_CLIENT_SECRET] = clientSecret
    }
}

internal fun PreferenceManager.buildMdblistApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.MDBLIST_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateMdblistApiKeyImpl(key: String) {
    PreferenceManager.cachedMdblistApiKey = key
    context.dataStore.edit { it[PreferencesKeys.MDBLIST_API_KEY] = key }
}

internal fun PreferenceManager.buildOmdbApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.OMDB_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateOmdbApiKeyImpl(key: String) {
    PreferenceManager.cachedOmdbApiKey = key
    context.dataStore.edit { it[PreferencesKeys.OMDB_API_KEY] = key }
}

internal fun PreferenceManager.buildKlipyApiKeyFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.KLIPY_API_KEY] ?: "" }

internal suspend fun PreferenceManager.updateKlipyApiKeyImpl(key: String) {
    PreferenceManager.cachedKlipyApiKey = key
    context.dataStore.edit { it[PreferencesKeys.KLIPY_API_KEY] = key }
}

internal fun PreferenceManager.buildAiSemanticSearchEnabledFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.AI_SEMANTIC_SEARCH_ENABLED] ?: false }

internal suspend fun PreferenceManager.updateAiSemanticSearchEnabledImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.AI_SEMANTIC_SEARCH_ENABLED] = enabled }
}

internal fun PreferenceManager.buildPreferredTitleLanguageFlow(): Flow<PreferredTitleLanguage> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.PREFERRED_TITLE_LANGUAGE]
        val resolved = try {
            if (raw != null) PreferredTitleLanguage.valueOf(raw) else PreferredTitleLanguage.ROMAJI
        } catch (_: Exception) {
            PreferredTitleLanguage.ROMAJI
        }
        PreferenceManager.cachedPreferredTitleLanguage = resolved
        resolved
    }

internal suspend fun PreferenceManager.updatePreferredTitleLanguageImpl(language: PreferredTitleLanguage) {
    PreferenceManager.cachedPreferredTitleLanguage = language
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.PREFERRED_TITLE_LANGUAGE] = language.name
    }
}

internal fun PreferenceManager.buildAnilistEnglishSynonymFallbackFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val enabled = prefs[PreferencesKeys.ANILIST_ENGLISH_SYNONYM_FALLBACK] ?: true
        PreferenceManager.cachedAniListEnglishSynonymFallback = enabled
        enabled
    }

internal suspend fun PreferenceManager.updateAniListEnglishSynonymFallbackImpl(enabled: Boolean) {
    PreferenceManager.cachedAniListEnglishSynonymFallback = enabled
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.ANILIST_ENGLISH_SYNONYM_FALLBACK] = enabled
    }
}

internal fun PreferenceManager.buildImageDiskCacheLimitMbFlow(): Flow<Int> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        (prefs[PreferencesKeys.IMAGE_DISK_CACHE_LIMIT_MB] ?: PreferenceManager.DEFAULT_IMAGE_DISK_CACHE_MB)
            .coerceIn(PreferenceManager.MIN_IMAGE_DISK_CACHE_MB, PreferenceManager.MAX_IMAGE_DISK_CACHE_MB)
    }

internal suspend fun PreferenceManager.updateImageDiskCacheLimitMbImpl(limitMb: Int) {
    val clamped = limitMb.coerceIn(PreferenceManager.MIN_IMAGE_DISK_CACHE_MB, PreferenceManager.MAX_IMAGE_DISK_CACHE_MB)
    runCatching {
        context.getSharedPreferences(PreferenceManager.COIL_CACHE_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(PreferenceManager.COIL_CACHE_LIMIT_MB_KEY, clamped)
            .apply()
    }
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.IMAGE_DISK_CACHE_LIMIT_MB] = clamped
    }
}

internal fun PreferenceManager.buildCustomTraktClientIdFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_ID] ?: "" }

internal fun PreferenceManager.buildCustomTraktClientSecretFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_SECRET] ?: "" }

internal fun PreferenceManager.buildCustomMalClientIdFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { 
        val id = it[PreferencesKeys.CUSTOM_MAL_CLIENT_ID] ?: ""
        if (id == "2db7880d919b9231be3031ec80e77f15") "" else id
    }

internal fun PreferenceManager.buildCustomSimklClientIdFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_ID] ?: "" }

internal fun PreferenceManager.buildCustomSimklClientSecretFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_SECRET] ?: "" }

internal suspend fun PreferenceManager.updateCustomTrackerCredentialsImpl(
    traktClientId: String,
    traktClientSecret: String,
    malClientId: String,
    simklClientId: String,
    simklClientSecret: String
) {
    context.dataStore.edit {
        it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_ID] = traktClientId.trim()
        it[PreferencesKeys.CUSTOM_TRAKT_CLIENT_SECRET] = traktClientSecret.trim()
        it[PreferencesKeys.CUSTOM_MAL_CLIENT_ID] = malClientId.trim()
        it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_ID] = simklClientId.trim()
        it[PreferencesKeys.CUSTOM_SIMKL_CLIENT_SECRET] = simklClientSecret.trim()
    }
}

internal fun PreferenceManager.buildPosterCardStyleFlow(): Flow<PosterCardStyle> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        try {
            PosterCardStyle(
                widthDp = prefs[PreferencesKeys.POSTER_WIDTH_DP] ?: 126,
                cornerRadiusDp = prefs[PreferencesKeys.POSTER_CORNER_RADIUS_DP] ?: 12,
                isLandscape = prefs[PreferencesKeys.POSTER_LANDSCAPE] ?: false,
                hideLabels = prefs[PreferencesKeys.POSTER_HIDE_LABELS] ?: false,
                alwaysShowLandscapeClearlogo = prefs[PreferencesKeys.POSTER_ALWAYS_LANDSCAPE_CLEARLOGO] ?: true,
                cardDepthEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_ENABLED] ?: true,
                cardDepthEdgeStrength = prefs[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_STRENGTH] ?: 50,
                cardDepthSheenStrength = prefs[PreferencesKeys.POSTER_CARD_DEPTH_SHEEN_STRENGTH] ?: 35,
                cardDepthEdgeCoverage = prefs[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_COVERAGE] ?: 100,
                cardDepthPostersEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_POSTERS] ?: true,
                cardDepthContinueWatchingEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_CONTINUE_WATCHING] ?: true,
                cardDepthEpisodesEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_EPISODES] ?: true,
                cardDepthCastEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_CAST] ?: true,
                cardDepthTrailersEnabled = prefs[PreferencesKeys.POSTER_CARD_DEPTH_TRAILERS] ?: true,
                showQuickProgressOnCards = prefs[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS]
                    ?: prefs[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE]
                    ?: false
            )
        } catch (_: Exception) {
            PosterCardStyle()
        }
    }
    .onEach { PreferenceManager.cachedPosterCardStyle = it }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updatePosterShowQuickProgressImpl(enabled: Boolean) {
    context.dataStore.edit {
        it[PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS] = enabled
        it[PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE] = enabled
    }
}

internal suspend fun PreferenceManager.updatePosterWidthDpImpl(width: Int) {
    context.dataStore.edit {
        it[PreferencesKeys.POSTER_WIDTH_DP] = width
        // Switch Library portrait columns to Auto (0) so Poster Card Width visibly resizes the Library grid.
        it[PreferencesKeys.CHIMANEW_LIB_PORTRAIT_COLS] = 0
    }
}

internal suspend fun PreferenceManager.updatePosterCornerRadiusDpImpl(radius: Int) {
    context.dataStore.edit { it[PreferencesKeys.POSTER_CORNER_RADIUS_DP] = radius }
}

internal suspend fun PreferenceManager.updatePosterLandscapeImpl(landscape: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.POSTER_LANDSCAPE] = landscape }
}

internal suspend fun PreferenceManager.updatePosterHideLabelsImpl(hide: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.POSTER_HIDE_LABELS] = hide }
}

internal suspend fun PreferenceManager.updateAlwaysShowLandscapeClearlogoImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.POSTER_ALWAYS_LANDSCAPE_CLEARLOGO] = enabled }
}

internal suspend fun PreferenceManager.updateCardDepthEnabledImpl(enabled: Boolean) {
    context.dataStore.edit { it[PreferencesKeys.POSTER_CARD_DEPTH_ENABLED] = enabled }
}

internal suspend fun PreferenceManager.updateCardDepthSettingsImpl(edgeStrength: Int, sheenStrength: Int) {
    context.dataStore.edit {
        it[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_STRENGTH] = edgeStrength
        it[PreferencesKeys.POSTER_CARD_DEPTH_SHEEN_STRENGTH] = sheenStrength
    }
}

internal suspend fun PreferenceManager.updateCardDepthCoverageImpl(coverage: Int) {
    context.dataStore.edit {
        it[PreferencesKeys.POSTER_CARD_DEPTH_EDGE_COVERAGE] = coverage
    }
}

internal suspend fun PreferenceManager.updateCardDepthSurfaceImpl(surface: String, enabled: Boolean) {
    context.dataStore.edit {
        when (surface.lowercase()) {
            "posters" -> it[PreferencesKeys.POSTER_CARD_DEPTH_POSTERS] = enabled
            "continue_watching", "continuewatching" -> it[PreferencesKeys.POSTER_CARD_DEPTH_CONTINUE_WATCHING] = enabled
            "episodes" -> it[PreferencesKeys.POSTER_CARD_DEPTH_EPISODES] = enabled
            "cast" -> it[PreferencesKeys.POSTER_CARD_DEPTH_CAST] = enabled
            "trailers" -> it[PreferencesKeys.POSTER_CARD_DEPTH_TRAILERS] = enabled
        }
    }
}

internal suspend fun PreferenceManager.resetPosterStyleImpl() {
    context.dataStore.edit {
        it.remove(PreferencesKeys.POSTER_WIDTH_DP)
        it.remove(PreferencesKeys.POSTER_CORNER_RADIUS_DP)
        it.remove(PreferencesKeys.POSTER_LANDSCAPE)
        it.remove(PreferencesKeys.POSTER_HIDE_LABELS)
        it.remove(PreferencesKeys.POSTER_ALWAYS_LANDSCAPE_CLEARLOGO)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_ENABLED)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_EDGE_STRENGTH)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_SHEEN_STRENGTH)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_EDGE_COVERAGE)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_POSTERS)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_CONTINUE_WATCHING)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_EPISODES)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_CAST)
        it.remove(PreferencesKeys.POSTER_CARD_DEPTH_TRAILERS)
        it.remove(PreferencesKeys.POSTER_SHOW_QUICK_PROGRESS)
        it.remove(PreferencesKeys.CHIMANEW_LIB_SHOW_QUICK_CONTINUE)
    }
}

internal fun PreferenceManager.buildEpisodeLayoutModeFlow(): Flow<EpisodeLayoutMode> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        EpisodeLayoutMode.fromName(prefs[PreferencesKeys.EPISODE_LAYOUT_MODE])
    }

internal fun PreferenceManager.buildEpisodeLayoutScaleFlow(): Flow<Float> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        try {
            prefs[PreferencesKeys.EPISODE_LAYOUT_SCALE] ?: 1.0f
        } catch (_: Exception) {
            1.0f
        }
    }

internal fun PreferenceManager.buildSeasonViewModeFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        prefs[PreferencesKeys.SEASON_VIEW_MODE] ?: "Posters"
    }
