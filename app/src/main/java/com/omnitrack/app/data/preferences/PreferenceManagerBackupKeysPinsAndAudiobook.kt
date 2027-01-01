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

internal fun PreferenceManager.buildImportedBackupBookKeysFlow(): Flow<Set<String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_KEYS_JSON]
        if (raw.isNullOrBlank()) emptySet()
        else runCatching { prefJson.decodeFromString<List<String>>(raw).toSet() }.getOrDefault(emptySet())
    }

internal suspend fun PreferenceManager.setImportedBackupBookKeysImpl(keys: Set<String>) {
    context.dataStore.edit { prefs ->
        if (keys.isEmpty()) prefs.remove(PreferencesKeys.IMPORTED_BACKUP_BOOK_KEYS_JSON)
        else prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_KEYS_JSON] = prefJson.encodeToString(keys.toList())
    }
}

internal fun PreferenceManager.buildNoCoverEpubSentinelsFlow(): Flow<Set<String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.NO_COVER_EPUB_SENTINELS].orEmpty() }

internal suspend fun PreferenceManager.addNoCoverEpubSentinelImpl(entry: String) {
    if (entry.isBlank()) return
    context.dataStore.edit { prefs ->
        val current = prefs[PreferencesKeys.NO_COVER_EPUB_SENTINELS].orEmpty()
        if (entry !in current) {
            prefs[PreferencesKeys.NO_COVER_EPUB_SENTINELS] = current + entry
        }
    }
}

internal fun PreferenceManager.buildPinnedMediaIdsFlow(): Flow<Set<Long>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        prefs[PreferencesKeys.PINNED_MEDIA_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }
    .onEach { PreferenceManager.cachedPinnedMediaIds = it }

internal fun PreferenceManager.buildPinnedGroupIdsFlow(): Flow<Set<Long>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        prefs[PreferencesKeys.PINNED_GROUP_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }
    .onEach { PreferenceManager.cachedPinnedGroupIds = it }

internal fun PreferenceManager.buildManualTotalProgressIdsFlow(): Flow<Set<Long>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        prefs[PreferencesKeys.MANUAL_TOTAL_PROGRESS_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }
    .onEach { PreferenceManager.cachedManualTotalProgressIds = it }

internal suspend fun PreferenceManager.setManualTotalProgressLockedImpl(mediaId: Long, locked: Boolean) {
    if (mediaId <= 0L) return
    val currentCache = PreferenceManager.cachedManualTotalProgressIds
    PreferenceManager.cachedManualTotalProgressIds = if (locked) currentCache + mediaId else currentCache - mediaId
    context.dataStore.edit { prefs ->
        val cur = prefs[PreferencesKeys.MANUAL_TOTAL_PROGRESS_IDS].orEmpty()
        val next = if (locked) cur + mediaId.toString() else cur - mediaId.toString()
        if (next.isEmpty()) prefs.remove(PreferencesKeys.MANUAL_TOTAL_PROGRESS_IDS)
        else prefs[PreferencesKeys.MANUAL_TOTAL_PROGRESS_IDS] = next
    }
}

internal fun PreferenceManager.buildDismissedChimanewMangaIdsFlow(): Flow<Set<Long>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        prefs[PreferencesKeys.DISMISSED_CHIMANEW_MANGA_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

internal suspend fun PreferenceManager.addDismissedChimanewMangaIdImpl(chimanewMangaId: Long) {
    if (chimanewMangaId <= 0L) return
    context.dataStore.edit { prefs ->
        val cur = prefs[PreferencesKeys.DISMISSED_CHIMANEW_MANGA_IDS].orEmpty()
        prefs[PreferencesKeys.DISMISSED_CHIMANEW_MANGA_IDS] = cur + chimanewMangaId.toString()
    }
}

internal suspend fun PreferenceManager.clearDismissedChimanewMangaIdsImpl() {
    context.dataStore.edit { prefs ->
        prefs.remove(PreferencesKeys.DISMISSED_CHIMANEW_MANGA_IDS)
    }
}

internal fun PreferenceManager.buildDeletedReaderAnnotationKeysFlow(): Flow<Set<String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs -> prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS].orEmpty() }
    .onEach { PreferenceManager.cachedDeletedReaderAnnotationKeys = it }

internal fun PreferenceManager.buildAudiobookSettingsFlow(): Flow<com.omnitrack.app.data.audiobook.AudiobookSettings> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.AUDIOBOOK_SETTINGS_JSON]
        if (raw.isNullOrBlank()) {
            com.omnitrack.app.data.audiobook.AudiobookSettings()
        } else {
            runCatching {
                audiobookJson.decodeFromString(com.omnitrack.app.data.audiobook.AudiobookSettings.serializer(), raw)
            }.getOrDefault(com.omnitrack.app.data.audiobook.AudiobookSettings())
        }
    }
    .onEach { PreferenceManager.cachedAudiobookSettings = it }

internal suspend fun PreferenceManager.setAudiobookSettingsImpl(settings: com.omnitrack.app.data.audiobook.AudiobookSettings) {
    PreferenceManager.cachedAudiobookSettings = settings
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.AUDIOBOOK_SETTINGS_JSON] =
            audiobookJson.encodeToString(com.omnitrack.app.data.audiobook.AudiobookSettings.serializer(), settings)
    }
}

internal suspend fun PreferenceManager.updateAudiobookSettingsImpl(
    transform: (com.omnitrack.app.data.audiobook.AudiobookSettings) -> com.omnitrack.app.data.audiobook.AudiobookSettings
) {
    val next = transform(PreferenceManager.cachedAudiobookSettings)
    setAudiobookSettings(next)
}

internal suspend fun PreferenceManager.addDeletedReaderAnnotationKeysImpl(keys: Collection<String>) {
    val clean = keys.map { it.trim() }.filter { it.isNotBlank() }
    if (clean.isEmpty()) return
    context.dataStore.edit { prefs ->
        val merged = (prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS].orEmpty() + clean)
        val capped = if (merged.size > 2000) merged.drop(merged.size - 2000).toSet() else merged
        PreferenceManager.cachedDeletedReaderAnnotationKeys = capped
        prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS] = capped
    }
}

internal suspend fun PreferenceManager.removeDeletedReaderAnnotationKeysImpl(keys: Collection<String>) {
    val clean = keys.map { it.trim() }.filter { it.isNotBlank() }.toSet()
    if (clean.isEmpty()) return
    context.dataStore.edit { prefs ->
        val cur = prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS].orEmpty()
        val next = cur - clean
        if (next.size != cur.size) {
            PreferenceManager.cachedDeletedReaderAnnotationKeys = next
            if (next.isEmpty()) prefs.remove(PreferencesKeys.DELETED_READER_ANNOTATION_KEYS)
            else prefs[PreferencesKeys.DELETED_READER_ANNOTATION_KEYS] = next
        }
    }
}

internal suspend fun PreferenceManager.togglePinSelectionImpl(mediaIds: Set<Long>, groupIds: Set<Long>): Boolean {
    if (mediaIds.isEmpty() && groupIds.isEmpty()) return false
    var nowPinned = true
    context.dataStore.edit { prefs ->
        val curMedia = prefs[PreferencesKeys.PINNED_MEDIA_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        val curGroups = prefs[PreferencesKeys.PINNED_GROUP_IDS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        val allAlreadyPinned = mediaIds.all { it in curMedia } && groupIds.all { it in curGroups }
        nowPinned = !allAlreadyPinned
        val nextMedia = if (nowPinned) curMedia + mediaIds else curMedia - mediaIds
        val nextGroups = if (nowPinned) curGroups + groupIds else curGroups - groupIds
        PreferenceManager.cachedPinnedMediaIds = nextMedia
        PreferenceManager.cachedPinnedGroupIds = nextGroups
        if (nextMedia.isEmpty()) prefs.remove(PreferencesKeys.PINNED_MEDIA_IDS)
        else prefs[PreferencesKeys.PINNED_MEDIA_IDS] = nextMedia.map { it.toString() }.toSet()
        if (nextGroups.isEmpty()) prefs.remove(PreferencesKeys.PINNED_GROUP_IDS)
        else prefs[PreferencesKeys.PINNED_GROUP_IDS] = nextGroups.map { it.toString() }.toSet()
    }
    return nowPinned
}

internal fun PreferenceManager.buildImportedBackupBookTitlesFlow(): Flow<Map<String, String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON]
        if (raw.isNullOrBlank()) emptyMap()
        else runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

internal suspend fun PreferenceManager.setImportedBackupBookTitlesImpl(titles: Map<String, String>, merge: Boolean = true) {
    if (titles.isEmpty() && merge) return
    context.dataStore.edit { prefs ->
        val existing = if (merge) {
            prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
            }.orEmpty()
        } else emptyMap()
        val merged = LinkedHashMap<String, String>(existing.size + titles.size)
        merged.putAll(existing)
        titles.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
        }
        if (merged.isEmpty()) prefs.remove(PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON)
        else prefs[PreferencesKeys.IMPORTED_BACKUP_BOOK_TITLES_JSON] = prefJson.encodeToString(merged)
    }
}

internal fun PreferenceManager.buildImportedMoonGroupOrderFlow(): Flow<Map<String, List<String>>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON]
        if (raw.isNullOrBlank()) emptyMap()
        else runCatching { prefJson.decodeFromString<Map<String, List<String>>>(raw) }.getOrDefault(emptyMap())
    }

internal suspend fun PreferenceManager.setImportedMoonGroupOrderImpl(orderMap: Map<String, List<String>>, merge: Boolean = true) {
    if (orderMap.isEmpty() && merge) return
    context.dataStore.edit { prefs ->
        val existing = if (merge) {
            prefs[PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON]?.let { raw ->
                runCatching { prefJson.decodeFromString<Map<String, List<String>>>(raw) }.getOrNull()
            }.orEmpty()
        } else emptyMap()
        val merged = LinkedHashMap<String, List<String>>(existing.size + orderMap.size)
        merged.putAll(existing)
        orderMap.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotEmpty()) merged[k] = v
        }
        if (merged.isEmpty()) prefs.remove(PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON)
        else prefs[PreferencesKeys.IMPORTED_MOON_GROUP_ORDER_JSON] = prefJson.encodeToString(merged)
    }
}

internal fun PreferenceManager.buildPerEntryProgressUnitsFlow(): Flow<Map<Long, String>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.PER_ENTRY_PROGRESS_UNIT_JSON]
        val parsed = if (raw.isNullOrBlank()) emptyMap()
        else runCatching {
            prefJson.decodeFromString<Map<String, String>>(raw)
                .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v } }
                .toMap()
        }.getOrDefault(emptyMap())
        PreferenceManager.cachedPerEntryProgressUnits = parsed
        parsed
    }

internal suspend fun PreferenceManager.setEntryProgressUnitImpl(mediaId: Long, unit: String) {
    if (mediaId <= 0L) return
    val norm = unit.uppercase()
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.PER_ENTRY_PROGRESS_UNIT_JSON]?.let { raw ->
            runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
        }.orEmpty().toMutableMap()
        existing[mediaId.toString()] = norm
        prefs[PreferencesKeys.PER_ENTRY_PROGRESS_UNIT_JSON] = prefJson.encodeToString(existing)
        PreferenceManager.cachedPerEntryProgressUnits =
            PreferenceManager.cachedPerEntryProgressUnits + (mediaId to norm)
    }
}

internal fun PreferenceManager.buildCategoryEpisodeLayoutModesFlow(): Flow<Map<String, EpisodeLayoutMode>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON]
        if (raw.isNullOrBlank()) emptyMap()
        else runCatching {
            prefJson.decodeFromString<Map<String, String>>(raw)
                .mapValues { (_, v) -> EpisodeLayoutMode.fromName(v) }
        }.getOrDefault(emptyMap())
    }

internal fun PreferenceManager.buildPerEntryEpisodeLayoutModesFlow(): Flow<Map<Long, EpisodeLayoutMode>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON]
        if (raw.isNullOrBlank()) emptyMap()
        else runCatching {
            prefJson.decodeFromString<Map<String, String>>(raw)
                .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to EpisodeLayoutMode.fromName(v) } }
                .toMap()
        }.getOrDefault(emptyMap())
    }

internal suspend fun PreferenceManager.setCategoryEpisodeLayoutModeImpl(mediaTypeKey: String, mode: EpisodeLayoutMode?) {
    val key = mediaTypeKey.uppercase().trim()
    if (key.isBlank()) return
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON]?.let { raw ->
            runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
        }.orEmpty().toMutableMap()
        if (mode == null) existing.remove(key) else existing[key] = mode.name
        if (existing.isEmpty()) prefs.remove(PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON)
        else prefs[PreferencesKeys.CATEGORY_EPISODE_LAYOUT_MODES_JSON] = prefJson.encodeToString(existing)
    }
}

internal suspend fun PreferenceManager.setEntryEpisodeLayoutModeImpl(mediaId: Long, mode: EpisodeLayoutMode?) {
    if (mediaId <= 0L) return
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON]?.let { raw ->
            runCatching { prefJson.decodeFromString<Map<String, String>>(raw) }.getOrNull()
        }.orEmpty().toMutableMap()
        if (mode == null) existing.remove(mediaId.toString()) else existing[mediaId.toString()] = mode.name
        if (existing.isEmpty()) prefs.remove(PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON)
        else prefs[PreferencesKeys.PER_ENTRY_EPISODE_LAYOUT_MODES_JSON] = prefJson.encodeToString(existing)
    }
}

internal fun PreferenceManager.buildPinnedSubfolderGroupsFlow(): Flow<Map<Long, Set<String>>> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val raw = prefs[PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON]
        val parsed: Map<Long, Set<String>> = if (raw.isNullOrBlank()) {
            emptyMap()
        } else {
            runCatching {
                prefJson.decodeFromString<Map<String, List<String>>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.toSet() } }
                    .toMap()
            }.getOrDefault(emptyMap())
        }
        PreferenceManager.cachedPinnedSubfolderGroups = parsed
        parsed
    }

internal suspend fun PreferenceManager.togglePinnedSubfolderGroupImpl(mediaId: Long, groupName: String) {
    if (mediaId <= 0L || groupName.isBlank()) return
    val key = groupName.trim()
    val mem = PreferenceManager.cachedPinnedSubfolderGroups.toMutableMap()
    val curMem = mem[mediaId].orEmpty()
    val nextMem = if (key in curMem) curMem - key else curMem + key
    if (nextMem.isEmpty()) mem.remove(mediaId) else mem[mediaId] = nextMem
    PreferenceManager.cachedPinnedSubfolderGroups = mem.toMap()
    context.dataStore.edit { prefs ->
        val existing = prefs[PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON]?.let { raw ->
            runCatching {
                prefJson.decodeFromString<Map<String, List<String>>>(raw)
                    .mapNotNull { (k, v) -> k.toLongOrNull()?.let { id -> id to v.toSet() } }
                    .toMap()
            }.getOrNull()
        }.orEmpty().toMutableMap()
        val cur = existing[mediaId].orEmpty()
        val next = if (key in cur) cur - key else cur + key
        if (next.isEmpty()) existing.remove(mediaId) else existing[mediaId] = next
        PreferenceManager.cachedPinnedSubfolderGroups = existing.toMap()
        if (existing.isEmpty()) {
            prefs.remove(PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON)
        } else {
            val encoded = existing.mapKeys { it.key.toString() }.mapValues { it.value.toList() }
            prefs[PreferencesKeys.PINNED_SUBFOLDER_GROUPS_JSON] = prefJson.encodeToString(encoded)
        }
    }
}

internal fun PreferenceManager.buildTrackerAutoBindEnabledFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val v = prefs[PreferencesKeys.TRACKER_AUTO_BIND_ENABLED] ?: true
        PreferenceManager.cachedTrackerAutoBindEnabled = v
        v
    }

internal suspend fun PreferenceManager.setTrackerAutoBindEnabledImpl(enabled: Boolean) {
    PreferenceManager.cachedTrackerAutoBindEnabled = enabled
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.TRACKER_AUTO_BIND_ENABLED] = enabled
    }
}

internal fun PreferenceManager.buildTrackerAutoPullEnabledFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val v = prefs[PreferencesKeys.TRACKER_AUTO_PULL_ENABLED] ?: true
        PreferenceManager.cachedTrackerAutoPullEnabled = v
        v
    }

internal suspend fun PreferenceManager.setTrackerAutoPullEnabledImpl(enabled: Boolean) {
    PreferenceManager.cachedTrackerAutoPullEnabled = enabled
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.TRACKER_AUTO_PULL_ENABLED] = enabled
    }
}

internal fun PreferenceManager.buildTrackerAutoPushEnabledFlow(): Flow<Boolean> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val v = prefs[PreferencesKeys.TRACKER_AUTO_PUSH_ENABLED] ?: true
        PreferenceManager.cachedTrackerAutoPushEnabled = v
        v
    }

internal suspend fun PreferenceManager.setTrackerAutoPushEnabledImpl(enabled: Boolean) {
    PreferenceManager.cachedTrackerAutoPushEnabled = enabled
    context.dataStore.edit { prefs ->
        prefs[PreferencesKeys.TRACKER_AUTO_PUSH_ENABLED] = enabled
    }
}

internal fun PreferenceManager.buildCustomMdblistClientIdFlow(): Flow<String> = context.dataStore.data
    .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
    .map { prefs ->
        val v = prefs[PreferencesKeys.CUSTOM_MDBLIST_CLIENT_ID].orEmpty()
        PreferenceManager.cachedCustomMdblistClientId = v
        v
    }

internal suspend fun PreferenceManager.updateCustomMdblistClientIdImpl(clientId: String) {
    val clean = clientId.trim()
    PreferenceManager.cachedCustomMdblistClientId = clean
    context.dataStore.edit { prefs ->
        if (clean.isBlank()) prefs.remove(PreferencesKeys.CUSTOM_MDBLIST_CLIENT_ID)
        else prefs[PreferencesKeys.CUSTOM_MDBLIST_CLIENT_ID] = clean
    }
}

internal suspend fun PreferenceManager.loadLastHeroSnapshotImpl(): Pair<String, String> {
    val prefs = context.dataStore.data
        .catch { if (it is IOException || it is ClassCastException) emit(emptyPreferences()) else throw it }
        .first()
    val banner = prefs[PreferencesKeys.LAST_HERO_BANNER_URL].orEmpty().trim()
    val logo = if (banner.isNotBlank()) prefs[PreferencesKeys.LAST_HERO_LOGO_URL].orEmpty().trim() else ""
    PreferenceManager.cachedLastHeroBannerUrl = banner
    PreferenceManager.cachedLastHeroLogoUrl = logo
    return banner to logo
}

internal suspend fun PreferenceManager.recordNotifiedReleaseKeysImpl(newKeys: Set<String>) {
    if (newKeys.isEmpty()) return
    context.dataStore.edit { prefs ->
        val current = (prefs[PreferencesKeys.ALERT_NOTIFIED_KEYS] ?: emptySet()).toMutableList()
        newKeys.forEach { k -> if (k !in current) current.add(k) }
        val trimmed = if (current.size > 200) current.takeLast(200).toSet() else current.toSet()
        prefs[PreferencesKeys.ALERT_NOTIFIED_KEYS] = trimmed
    }
}
