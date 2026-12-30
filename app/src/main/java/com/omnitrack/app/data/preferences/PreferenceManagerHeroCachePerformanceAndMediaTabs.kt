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

internal fun PreferenceManager.buildHeroMultiRatingsCacheFlow(): Flow<Map<String, CachedMultiRatings>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE]
        if (raw.isNullOrBlank()) emptyMap()
        else try {
            heroRatingsJson.decodeFromString<Map<String, CachedMultiRatings>>(raw)
        } catch (_: Exception) {
            emptyMap()
        }
    }
    .distinctUntilChanged()

internal fun PreferenceManager.buildHeroClearLogoCacheFlow(): Flow<Map<String, String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE]
        val parsed = if (raw.isNullOrBlank()) emptyMap()
        else try {
            heroRatingsJson.decodeFromString<Map<String, String>>(raw)
        } catch (_: Exception) {
            emptyMap()
        }
        PreferenceManager.cachedHeroClearLogos = parsed
        parsed
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.putHeroClearLogoImpl(key: String, url: String) {
    if (key.isBlank() || url.isBlank()) return
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE]
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { heroRatingsJson.decodeFromString<Map<String, String>>(it) }.getOrNull() }
            ?.toMutableMap()
            ?: mutableMapOf()
        if (current[key] == url) return@edit
        current[key] = url
        val trimmed = if (current.size > 200) {
            current.entries.drop(current.size - 200).associate { it.key to it.value }
        } else current
        PreferenceManager.cachedHeroClearLogos = trimmed
        prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE] = heroRatingsJson.encodeToString(trimmed)
    }
}

internal suspend fun PreferenceManager.mergeCachedMultiRatingsImpl(key: String, incoming: CachedMultiRatings) {
    if (key.isBlank() || !incoming.hasAnyScore()) return
    val stamped = if (incoming.updatedAtMs > 0L) incoming else incoming.copy(updatedAtMs = System.currentTimeMillis())
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE]
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { heroRatingsJson.decodeFromString<Map<String, CachedMultiRatings>>(it) }.getOrNull() }
            ?.toMutableMap()
            ?: mutableMapOf()
        val merged = current[key]?.mergeWith(stamped) ?: stamped
        current[key] = merged
        val trimmed = if (current.size > 250) {
            current.entries
                .sortedByDescending { it.value.updatedAtMs }
                .take(250)
                .associate { it.key to it.value }
        } else {
            current
        }
        prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE] = heroRatingsJson.encodeToString(trimmed)
    }
}

internal fun PreferenceManager.buildPerformanceSettingsFlow(): Flow<PerformanceSettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        // Zero-downside optimizations are always active automatically:
        // autoPauseBlurOnScroll = true, downsampleGridCovers = true,
        // prefetchAdjacentTabs = false (limit offscreen tabs), hardwareBitmaps = true.
        val perfMode = prefs[PreferencesKeys.PERF_MODE_ENABLED] ?: false
        val savedLiveBlur = prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] ?: true
        val savedGlassStyle = FloatingBarGlassStyle.fromKey(
            raw = prefs[PreferencesKeys.PERF_FLOATING_BAR_GLASS_STYLE],
            fallbackLiveBlur = savedLiveBlur
        )
        val effectiveGlassStyle = if (perfMode) FloatingBarGlassStyle.OFF else savedGlassStyle
        val resolved = PerformanceSettings(
            performanceModeEnabled = perfMode,
            floatingBarGlassStyle = effectiveGlassStyle,
            liveNavBarBlur = effectiveGlassStyle != FloatingBarGlassStyle.OFF,
            autoPauseBlurOnScroll = true,
            downsampleGridCovers = true,
            disableCardDepthEffects = if (perfMode) true else (prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] ?: false),
            disableCardAnimations = if (perfMode) true else (prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] ?: false),
            prefetchAdjacentTabs = false,
            hardwareBitmaps = true,
            autoPreCacheLibraryCovers = prefs[PreferencesKeys.PERF_AUTO_PRECACHE_LIBRARY_COVERS] ?: true
        )
        PreferenceManager.cachedPerformanceSettings = resolved
        resolved
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setPerformanceModeEnabledImpl(enabled: Boolean) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.PERF_MODE_ENABLED] = enabled
        if (enabled) {
            prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] = false
            prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] = true
            prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] = true
        } else {
            val savedStyle = FloatingBarGlassStyle.fromKey(
                raw = prefs[PreferencesKeys.PERF_FLOATING_BAR_GLASS_STYLE],
                fallbackLiveBlur = true
            )
            val restoredStyle = if (savedStyle == FloatingBarGlassStyle.OFF) {
                FloatingBarGlassStyle.FROSTED_BLUR
            } else {
                savedStyle
            }
            prefs[PreferencesKeys.PERF_FLOATING_BAR_GLASS_STYLE] = restoredStyle.key
            prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] = true
            prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] = false
            prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] = false
        }
    }
}

internal suspend fun PreferenceManager.setFloatingBarGlassStyleImpl(style: FloatingBarGlassStyle) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.PERF_FLOATING_BAR_GLASS_STYLE] = style.key
        prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] = style != FloatingBarGlassStyle.OFF
        val noDepth = prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] ?: false
        val noAnims = prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] ?: false
        prefs[PreferencesKeys.PERF_MODE_ENABLED] =
            (style == FloatingBarGlassStyle.OFF) && noDepth && noAnims
    }
}

internal suspend fun PreferenceManager.setPerformanceOptionImpl(key: String, enabled: Boolean) {
    context.dataStore.edit { prefs ->
        when (key.uppercase()) {
            "LIVE_BLUR" -> {
                prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] = enabled
                prefs[PreferencesKeys.PERF_FLOATING_BAR_GLASS_STYLE] =
                    if (enabled) FloatingBarGlassStyle.FROSTED_BLUR.key else FloatingBarGlassStyle.OFF.key
            }
            "DISABLE_CARD_DEPTH" -> prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] = enabled
            "DISABLE_ANIMS" -> prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] = enabled
            "AUTO_PRECACHE_COVERS" -> prefs[PreferencesKeys.PERF_AUTO_PRECACHE_LIBRARY_COVERS] = enabled
        }
        val liveBlur = prefs[PreferencesKeys.PERF_LIVE_NAV_BLUR] ?: true
        val noDepth = prefs[PreferencesKeys.PERF_DISABLE_CARD_DEPTH] ?: false
        val noAnims = prefs[PreferencesKeys.PERF_DISABLE_CARD_ANIMS] ?: false
        prefs[PreferencesKeys.PERF_MODE_ENABLED] = !liveBlur && noDepth && noAnims
    }
}

internal suspend fun PreferenceManager.resetPerformanceSettingsImpl() {
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.PERF_MODE_ENABLED)
        prefs.remove(PreferencesKeys.PERF_FLOATING_BAR_GLASS_STYLE)
        prefs.remove(PreferencesKeys.PERF_LIVE_NAV_BLUR)
        prefs.remove(PreferencesKeys.PERF_AUTO_PAUSE_BLUR_SCROLL)
        prefs.remove(PreferencesKeys.PERF_DOWNSAMPLE_GRID_COVERS)
        prefs.remove(PreferencesKeys.PERF_DISABLE_CARD_DEPTH)
        prefs.remove(PreferencesKeys.PERF_DISABLE_CARD_ANIMS)
        prefs.remove(PreferencesKeys.PERF_PREFETCH_ADJACENT_TABS)
        prefs.remove(PreferencesKeys.PERF_HARDWARE_BITMAPS)
        prefs.remove(PreferencesKeys.PERF_AUTO_PRECACHE_LIBRARY_COVERS)
    }
}

internal fun decodeMediaTabTokens(tokens: Iterable<String>): List<MediaTabKey> =
    tokens.flatMap { raw ->
        when (raw.trim().uppercase()) {
            "", "ALL" -> emptyList()
            "NOVEL" -> listOf(MediaTabKey.LIGHT_NOVEL, MediaTabKey.WEB_NOVEL)
            else -> listOfNotNull(runCatching { MediaTabKey.valueOf(raw.trim().uppercase()) }.getOrNull())
        }
    }

internal fun PreferenceManager.buildMediaCategoryPrefsFlow(): Flow<MediaCategoryPrefs> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val savedOrder = prefs[PreferencesKeys.MEDIA_TYPE_ORDER]
            ?.split(",")
            ?.let(::decodeMediaTabTokens)
            ?.distinct()
            .orEmpty()
        val fullOrder = buildList {
            addAll(savedOrder)
            DEFAULT_MEDIA_TAB_ORDER.forEach { tab -> if (tab !in this) add(tab) }
        }
        val savedHidden = prefs[PreferencesKeys.HIDDEN_MEDIA_TYPES]
            ?.let(::decodeMediaTabTokens)
            ?.toMutableSet()
            ?: mutableSetOf()
        if (prefs[PreferencesKeys.FANFICTION_ENABLED] == false) {
            savedHidden.add(MediaTabKey.FANFICTION)
        }
        // Never allow all categories to be hidden at once
        if (savedHidden.size >= fullOrder.size) {
            savedHidden.remove(fullOrder.first())
        }
        MediaCategoryPrefs(orderedTabs = fullOrder, hiddenTabs = savedHidden)
            .also { PreferenceManager.cachedMediaCategoryPrefs = it }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateMediaTabOrderImpl(order: List<MediaTabKey>) {
    val clean = buildList {
        order.distinct().forEach { add(it) }
        DEFAULT_MEDIA_TAB_ORDER.forEach { if (it !in this) add(it) }
    }
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.MEDIA_TYPE_ORDER] = clean.joinToString(",") { it.name }
    }
}

internal suspend fun PreferenceManager.setMediaTabHiddenImpl(tab: MediaTabKey, hidden: Boolean) {
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.HIDDEN_MEDIA_TYPES]
            ?.let(::decodeMediaTabTokens)
            ?.toMutableSet()
            ?: mutableSetOf()
        if (prefs[PreferencesKeys.FANFICTION_ENABLED] == false) {
            current.add(MediaTabKey.FANFICTION)
        }
        if (hidden) {
            // Keep at least 1 category visible
            if (current.size < DEFAULT_MEDIA_TAB_ORDER.size - 1) {
                current.add(tab)
            }
        } else {
            current.remove(tab)
        }
        prefs[PreferencesKeys.HIDDEN_MEDIA_TYPES] = current.map { it.name }.toSet()
        if (tab == MediaTabKey.FANFICTION) {
            prefs[PreferencesKeys.FANFICTION_ENABLED] = !hidden
        }
    }
}

internal suspend fun PreferenceManager.updateMediaTypeOrderImpl(order: List<MediaType>) {
    val tabs = order.filter { it != MediaType.ALL }.distinct().flatMap { mt ->
        if (mt == MediaType.NOVEL) listOf(MediaTabKey.LIGHT_NOVEL, MediaTabKey.WEB_NOVEL)
        else listOfNotNull(MediaTabKey.entries.firstOrNull { it.mediaType == mt })
    }
    updateMediaTabOrder(tabs)
}

internal suspend fun PreferenceManager.setMediaTypeHiddenImpl(type: MediaType, hidden: Boolean) {
    if (type == MediaType.ALL) return
    MediaTabKey.entries.filter { it.mediaType == type }.forEach { tab ->
        setMediaTabHidden(tab, hidden)
    }
}

internal suspend fun PreferenceManager.resetMediaCategoryPrefsImpl() {
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.MEDIA_TYPE_ORDER)
        prefs.remove(PreferencesKeys.HIDDEN_MEDIA_TYPES)
        prefs[PreferencesKeys.FANFICTION_ENABLED] = true
    }
}

internal fun PreferenceManager.buildWatchProviderRegionFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        (prefs[PreferencesKeys.WATCH_PROVIDER_REGION]?.trim()?.uppercase()?.ifBlank { "AUTO" } ?: "AUTO")
            .also { PreferenceManager.cachedWatchProviderRegion = it }
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setWatchProviderRegionImpl(regionCode: String) {
    val clean = regionCode.trim().uppercase().ifBlank { "AUTO" }
    PreferenceManager.cachedWatchProviderRegion = clean
    context.dataStore.edit { it[PreferencesKeys.WATCH_PROVIDER_REGION] = clean }
}

internal fun PreferenceManager.buildReleaseAlertSettingsFlow(): Flow<ReleaseAlertSettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        ReleaseAlertSettings(
            enabled = prefs[PreferencesKeys.ALERT_ENABLED] ?: false,
            discordWebhookUrl = prefs[PreferencesKeys.ALERT_DISCORD_WEBHOOK].orEmpty(),
            telegramBotToken = prefs[PreferencesKeys.ALERT_TELEGRAM_BOT].orEmpty(),
            telegramChatId = prefs[PreferencesKeys.ALERT_TELEGRAM_CHAT_ID].orEmpty(),
            currentlyTrackingOnly = prefs[PreferencesKeys.ALERT_TRACKING_ONLY] ?: true,
            includeArtwork = prefs[PreferencesKeys.ALERT_INCLUDE_ART] ?: true,
            notifiedKeys = prefs[PreferencesKeys.ALERT_NOTIFIED_KEYS] ?: emptySet(),
            enabledMediaTypes = prefs[PreferencesKeys.ALERT_ENABLED_MEDIA_TYPES] ?: DEFAULT_ALERT_MEDIA_TYPES
        )
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.updateReleaseAlertSettingsImpl(
    enabled: Boolean? = null,
    discordWebhookUrl: String? = null,
    telegramBotToken: String? = null,
    telegramChatId: String? = null,
    currentlyTrackingOnly: Boolean? = null,
    includeArtwork: Boolean? = null,
    enabledMediaTypes: Set<String>? = null
) {
    context.dataStore.edit { prefs ->
        enabled?.let { prefs[PreferencesKeys.ALERT_ENABLED] = it }
        discordWebhookUrl?.let { prefs[PreferencesKeys.ALERT_DISCORD_WEBHOOK] = it.trim() }
        telegramBotToken?.let { prefs[PreferencesKeys.ALERT_TELEGRAM_BOT] = it.trim() }
        telegramChatId?.let { prefs[PreferencesKeys.ALERT_TELEGRAM_CHAT_ID] = it.trim() }
        currentlyTrackingOnly?.let { prefs[PreferencesKeys.ALERT_TRACKING_ONLY] = it }
        includeArtwork?.let { prefs[PreferencesKeys.ALERT_INCLUDE_ART] = it }
        enabledMediaTypes?.let { prefs[PreferencesKeys.ALERT_ENABLED_MEDIA_TYPES] = it }
    }
}

internal fun PreferenceManager.buildCalendarHideDroppedAndOnHoldFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.CALENDAR_HIDE_DROPPED_ON_HOLD] ?: false }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setCalendarHideDroppedAndOnHoldImpl(hide: Boolean) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.CALENDAR_HIDE_DROPPED_ON_HOLD] = hide
    }
}

internal fun PreferenceManager.buildMdblistTrackerEnabledFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val enabled = prefs[PreferencesKeys.MDBLIST_TRACKER_ENABLED] ?: false
        PreferenceManager.cachedMdblistTrackerEnabled = enabled
        enabled
    }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setMdblistTrackerEnabledImpl(enabled: Boolean) {
    PreferenceManager.cachedMdblistTrackerEnabled = enabled
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.MDBLIST_TRACKER_ENABLED] = enabled
    }
}

internal fun PreferenceManager.buildLocalEpubFilterByMoonShelfFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.LOCAL_EPUB_FILTER_BY_MOON_SHELF] ?: false }
    .distinctUntilChanged()

internal suspend fun PreferenceManager.setLocalEpubFilterByMoonShelfImpl(enabled: Boolean) {
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.LOCAL_EPUB_FILTER_BY_MOON_SHELF] = enabled
    }
}

internal suspend fun PreferenceManager.saveLastHeroSnapshotImpl(bannerUrl: String?, logoUrl: String?) {
    val cleanBanner = bannerUrl?.trim().orEmpty()
    val cleanLogo = if (cleanBanner.isNotBlank()) logoUrl?.trim().orEmpty() else ""
    if (cleanBanner == PreferenceManager.cachedLastHeroBannerUrl && cleanLogo == PreferenceManager.cachedLastHeroLogoUrl) return
    PreferenceManager.cachedLastHeroBannerUrl = cleanBanner
    PreferenceManager.cachedLastHeroLogoUrl = cleanLogo
    context.dataStore.edit { prefs ->
        if (cleanBanner.isNotBlank()) {
            prefs[PreferencesKeys.LAST_HERO_BANNER_URL] = cleanBanner
        } else {
            prefs.remove(PreferencesKeys.LAST_HERO_BANNER_URL)
        }
        if (cleanLogo.isNotBlank()) {
            prefs[PreferencesKeys.LAST_HERO_LOGO_URL] = cleanLogo
        } else {
            // Always clear any stale logo from a previous slide when the current slide has none.
            prefs.remove(PreferencesKeys.LAST_HERO_LOGO_URL)
        }
    }
}

internal suspend fun PreferenceManager.clearHeroClearLogosImpl() {
    PreferenceManager.cachedHeroClearLogos = emptyMap()
    PreferenceManager.cachedLastHeroLogoUrl = ""
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.HERO_CLEAR_LOGO_CACHE)
        prefs.remove(PreferencesKeys.LAST_HERO_LOGO_URL)
    }
}

internal suspend fun PreferenceManager.removeHeroClearLogoKeysImpl(keys: Collection<String>) {
    if (keys.isEmpty()) return
    val keySet = keys.toSet()
    PreferenceManager.cachedHeroClearLogos = PreferenceManager.cachedHeroClearLogos - keySet
    context.dataStore.edit { prefs ->
        val raw = prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE] ?: return@edit
        val decoded = runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull() ?: return@edit
        val updated = decoded - keySet
        PreferenceManager.cachedHeroClearLogos = updated
        if (updated.isEmpty()) prefs.remove(PreferencesKeys.HERO_CLEAR_LOGO_CACHE)
        else prefs[PreferencesKeys.HERO_CLEAR_LOGO_CACHE] = prefJson.encodeToString(updated)
    }
}

internal suspend fun PreferenceManager.removeHeroMultiRatingKeysImpl(keys: Collection<String>) {
    if (keys.isEmpty()) return
    val keySet = keys.toSet()
    context.dataStore.edit { prefs ->
        val raw = prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE] ?: return@edit
        val decoded = runCatching { heroRatingsJson.decodeFromString<Map<String, CachedMultiRatings>>(raw) }.getOrNull() ?: return@edit
        val updated = decoded - keySet
        if (updated.isEmpty()) prefs.remove(PreferencesKeys.HERO_MULTI_RATINGS_CACHE)
        else prefs[PreferencesKeys.HERO_MULTI_RATINGS_CACHE] = heroRatingsJson.encodeToString(updated)
    }
}

internal fun PreferenceManager.buildHomeUnifiedShelfOrderFlow(): Flow<List<String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.HOME_UNIFIED_SHELF_ORDER]
        val parsed = if (raw.isNullOrBlank()) emptyList()
        else runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
        PreferenceManager.cachedHomeUnifiedShelfOrder = parsed
        parsed
    }

internal suspend fun PreferenceManager.setHomeUnifiedShelfOrderImpl(ids: List<String>) {
    val clean = ids.distinct()
    PreferenceManager.cachedHomeUnifiedShelfOrder = clean
    context.dataStore.edit { prefs ->
        if (clean.isEmpty()) prefs.remove(PreferencesKeys.HOME_UNIFIED_SHELF_ORDER)
        else prefs[PreferencesKeys.HOME_UNIFIED_SHELF_ORDER] = prefJson.encodeToString(clean)
    }
}

internal fun PreferenceManager.buildPerTabLibraryFiltersFlow(): Flow<Map<String, CategoryLibraryFilterState>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]
        val parsed = if (raw.isNullOrBlank()) emptyMap()
        else runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(raw) }.getOrDefault(emptyMap())
        PreferenceManager.cachedPerTabLibraryFilters = parsed
        parsed
    }

internal suspend fun PreferenceManager.updateTabLibraryFilterImpl(
    tabKey: String,
    transform: (CategoryLibraryFilterState) -> CategoryLibraryFilterState
) {
    val curMap = PreferenceManager.cachedPerTabLibraryFilters.toMutableMap()
    val nextState = transform(curMap[tabKey] ?: CategoryLibraryFilterState())
    curMap[tabKey] = nextState
    PreferenceManager.cachedPerTabLibraryFilters = curMap.toMap()
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]?.let {
            runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(it) }.getOrNull()
        }.orEmpty().toMutableMap()
        existing[tabKey] = transform(existing[tabKey] ?: CategoryLibraryFilterState())
        PreferenceManager.cachedPerTabLibraryFilters = existing.toMap()
        prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON] = prefJson.encodeToString(existing)
    }
}

internal suspend fun PreferenceManager.resetTabLibraryFilterImpl(tabKey: String) {
    val curMap = PreferenceManager.cachedPerTabLibraryFilters.toMutableMap()
    curMap.remove(tabKey)
    PreferenceManager.cachedPerTabLibraryFilters = curMap.toMap()
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]?.let {
            runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(it) }.getOrNull()
        }.orEmpty().toMutableMap()
        existing.remove(tabKey)
        PreferenceManager.cachedPerTabLibraryFilters = existing.toMap()
        if (existing.isEmpty()) prefs.remove(PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON)
        else prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON] = prefJson.encodeToString(existing)
    }
}

internal suspend fun PreferenceManager.updateAllTabsLibraryFilterImpl(
    tabKeys: Collection<String>,
    transform: (CategoryLibraryFilterState) -> CategoryLibraryFilterState
) {
    if (tabKeys.isEmpty()) return
    val curMap = PreferenceManager.cachedPerTabLibraryFilters.toMutableMap()
    tabKeys.forEach { k -> curMap[k] = transform(curMap[k] ?: CategoryLibraryFilterState()) }
    PreferenceManager.cachedPerTabLibraryFilters = curMap.toMap()
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON]?.let {
            runCatching { prefJson.decodeFromString<Map<String, CategoryLibraryFilterState>>(it) }.getOrNull()
        }.orEmpty().toMutableMap()
        tabKeys.forEach { k -> existing[k] = transform(existing[k] ?: CategoryLibraryFilterState()) }
        PreferenceManager.cachedPerTabLibraryFilters = existing.toMap()
        prefs[PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON] = prefJson.encodeToString(existing)
    }
}

internal suspend fun PreferenceManager.resetAllTabsLibraryFiltersImpl() {
    PreferenceManager.cachedPerTabLibraryFilters = emptyMap()
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.PER_TAB_LIBRARY_FILTERS_JSON)
    }
}

internal fun PreferenceManager.buildHideUnratedPosterRatingsFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val v = prefs[PreferencesKeys.HIDE_UNRATED_POSTER_RATINGS] ?: false
        PreferenceManager.cachedHideUnratedPosterRatings = v
        v
    }

internal suspend fun PreferenceManager.setHideUnratedPosterRatingsImpl(hide: Boolean) {
    PreferenceManager.cachedHideUnratedPosterRatings = hide
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.HIDE_UNRATED_POSTER_RATINGS] = hide
    }
}

internal fun PreferenceManager.buildHideUserPosterRatingsFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val v = prefs[PreferencesKeys.HIDE_USER_POSTER_RATINGS] ?: false
        PreferenceManager.cachedHideUserPosterRatings = v
        v
    }

internal suspend fun PreferenceManager.setHideUserPosterRatingsImpl(hide: Boolean) {
    PreferenceManager.cachedHideUserPosterRatings = hide
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.HIDE_USER_POSTER_RATINGS] = hide
    }
}

internal fun PreferenceManager.buildUnboundTrackerKeysFlow(): Flow<Map<Long, Set<String>>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON]
        val parsed: Map<Long, Set<String>> = if (raw.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching {
                prefJson.decodeFromString<Map<String, List<String>>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.map { it.uppercase() }.toSet() } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }
        PreferenceManager.cachedUnboundTrackerKeys = parsed
        parsed
    }

internal suspend fun PreferenceManager.mutateUnboundTrackerKeys(transform: (MutableMap<Long, Set<String>>) -> Unit) {
    val mem = PreferenceManager.cachedUnboundTrackerKeys.toMutableMap()
    transform(mem)
    PreferenceManager.cachedUnboundTrackerKeys = mem.toMap()
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON]?.let { raw ->
            runCatching {
                prefJson.decodeFromString<Map<String, List<String>>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.map { it.uppercase() }.toSet() } }
                    .toMap()
            }.getOrNull()
        }.orEmpty().toMutableMap()
        transform(existing)
        PreferenceManager.cachedUnboundTrackerKeys = existing.toMap()
        if (existing.isEmpty()) {
            prefs.remove(PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON)
        } else {
            val encoded = existing.mapKeys { it.key.toString() }.mapValues { it.value.toList() }
            prefs[PreferencesKeys.UNBOUND_TRACKER_KEYS_JSON] = prefJson.encodeToString(encoded)
        }
    }
}

internal suspend fun PreferenceManager.markAllTrackersUnboundImpl(mediaId: Long) {
    if (mediaId <= 0L) return
    mutateUnboundTrackerKeys { map -> map[mediaId] = setOf("*") }
}

internal suspend fun PreferenceManager.markAllLibraryTrackersUnboundImpl(mediaIds: Collection<Long>) {
    val valid = mediaIds.filter { it > 0L }
    if (valid.isEmpty()) return
    mutateUnboundTrackerKeys { map -> valid.forEach { id -> map[id] = setOf("*") } }
}

internal suspend fun PreferenceManager.markTrackerUnboundImpl(mediaId: Long, trackerKey: String) {
    if (mediaId <= 0L) return
    val key = trackerKey.trim().uppercase()
    if (key.isBlank()) return
    mutateUnboundTrackerKeys { map ->
        val cur = map[mediaId].orEmpty()
        if ("*" !in cur) map[mediaId] = cur + key
    }
}

internal suspend fun PreferenceManager.markTrackerManuallyBoundImpl(mediaId: Long, trackerKey: String) {
    if (mediaId <= 0L) return
    val key = trackerKey.trim().uppercase()
    if (key.isBlank()) return
    mutateUnboundTrackerKeys { map ->
        val cur = map[mediaId] ?: return@mutateUnboundTrackerKeys
        val next = if ("*" in cur) {
            PreferenceManager.ALL_TRACKER_SYNC_KEYS - key
        } else {
            cur - key
        }
        if (next.isEmpty()) map.remove(mediaId) else map[mediaId] = next
    }
}

internal fun PreferenceManager.buildReaderThemeSettingsFlow(): Flow<ReaderThemeSettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.READER_THEME_SETTINGS_JSON]
        val rawParsed = if (raw.isNullOrBlank()) {
            ReaderThemeSettings(typographyPublisherMigratedV1 = true)
        } else {
            runCatching { prefJson.decodeFromString<ReaderThemeSettings>(raw) }
                .getOrDefault(ReaderThemeSettings(typographyPublisherMigratedV1 = true))
        }
        val voiceMigrated = if (!rawParsed.ttsVoiceMigratedV2 &&
            rawParsed.ttsEdgeVoiceName == "en-US-AndrewMultilingualNeural"
        ) {
            rawParsed.copy(
                ttsEdgeVoiceName = "en-US-AndrewNeural",
                ttsEdgeVoiceDisplay = "Andrew (US)",
                ttsFavoriteVoices = listOf(
                    "en-US-AndrewNeural",
                    "en-US-AndrewMultilingualNeural",
                    "en-US-AvaNeural",
                    "en-US-GuyNeural"
                ),
                ttsVoiceMigratedV2 = true
            )
        } else {
            rawParsed
        }
        val parsed = com.omnitrack.app.data.reader.ReaderTypographyPolicy.migrateTypographySettings(voiceMigrated)
        PreferenceManager.cachedReaderThemeSettings = parsed
        parsed
    }

internal suspend fun PreferenceManager.updateReaderThemeSettingsImpl(transform: (ReaderThemeSettings) -> ReaderThemeSettings) {
    val nextMem = transform(PreferenceManager.cachedReaderThemeSettings).copy(typographyPublisherMigratedV1 = true)
    PreferenceManager.cachedReaderThemeSettings = nextMem
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.READER_THEME_SETTINGS_JSON]?.let { raw ->
            runCatching { prefJson.decodeFromString<ReaderThemeSettings>(raw) }.getOrNull()
        }?.let { com.omnitrack.app.data.reader.ReaderTypographyPolicy.migrateTypographySettings(it) }
            ?: ReaderThemeSettings(typographyPublisherMigratedV1 = true)
        val updated = transform(current).copy(typographyPublisherMigratedV1 = true)
        PreferenceManager.cachedReaderThemeSettings = updated
        prefs[PreferencesKeys.READER_THEME_SETTINGS_JSON] = prefJson.encodeToString(updated)
    }
}

internal suspend fun PreferenceManager.setReaderThemeSettingsImpl(next: ReaderThemeSettings) {
    updateReaderThemeSettings { next.copy(ttsVoiceMigratedV2 = true, typographyPublisherMigratedV1 = true) }
}

internal fun PreferenceManager.buildCombineBooksAndNovelsFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.COMBINE_BOOKS_AND_NOVELS] ?: false }
    .onEach { PreferenceManager.cachedCombineBooksAndNovels = it }

internal suspend fun PreferenceManager.setCombineBooksAndNovelsImpl(enabled: Boolean) {
    PreferenceManager.cachedCombineBooksAndNovels = enabled
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.COMBINE_BOOKS_AND_NOVELS] = enabled
    }
}

internal fun PreferenceManager.buildReaderSearchHistoryFlow(): Flow<List<String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON]
        if (raw.isNullOrBlank()) emptyList()
        else runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

internal suspend fun PreferenceManager.addReaderSearchQueryImpl(query: String) {
    val clean = query.trim()
    if (clean.isBlank()) return
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON]?.let { raw ->
            runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrNull()
        }.orEmpty()
        val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) }).take(50)
        prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON] = prefJson.encodeToString(updated)
    }
}

internal suspend fun PreferenceManager.removeReaderSearchQueryImpl(query: String) {
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON]?.let { raw ->
            runCatching { prefJson.decodeFromString<List<String>>(raw) }.getOrNull()
        }.orEmpty()
        val updated = current.filterNot { it == query }
        if (updated.isEmpty()) prefs.remove(PreferencesKeys.READER_SEARCH_HISTORY_JSON)
        else prefs[PreferencesKeys.READER_SEARCH_HISTORY_JSON] = prefJson.encodeToString(updated)
    }
}

internal suspend fun PreferenceManager.clearReaderSearchHistoryImpl() {
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.READER_SEARCH_HISTORY_JSON)
    }
}
