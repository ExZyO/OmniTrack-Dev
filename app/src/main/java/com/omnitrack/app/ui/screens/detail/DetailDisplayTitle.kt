package com.omnitrack.app.ui.screens.detail

import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.preferences.PreferredTitleLanguage

/**
 * Resolves the (title, nativeTitle) pair the detail header displays.
 *
 * Manual Protection reuses [MediaItemEntity.isCustomEntry] and the editor
 * auto-enables it on any metadata edit, so a protected entry's stored title
 * is the user's locked title and must win over the preferred-language aux
 * titles (english/romaji from AniList etc.). Without this, editing the title
 * saved correctly (library showed the new title) but detail kept showing
 * the aux english/romaji title, because the header renders the uiState
 * item whose title was replaced here. The aux titles still surface in the
 * Names / alternate-titles section; only the main header title is locked.
 *
 * Unprotected entries keep the exact previous preferred-language
 * resolution, including the native-subtitle swap when the resolved title
 * is the native title.
 */
internal fun resolveDetailDisplayTitles(
    item: MediaItemEntity,
    englishTitle: String?,
    romajiTitle: String?,
    pref: PreferredTitleLanguage
): Pair<String, String?> {
    if (item.isCustomEntry) {
        return item.title to item.nativeTitle
    }
    val resolvedTitle = when (pref) {
        PreferredTitleLanguage.ENGLISH -> englishTitle ?: item.title
        PreferredTitleLanguage.ROMAJI -> romajiTitle ?: item.title
        PreferredTitleLanguage.NATIVE -> item.nativeTitle ?: romajiTitle ?: item.title
    }
    val resolvedNative = if (resolvedTitle == item.nativeTitle) {
        englishTitle ?: romajiTitle ?: item.title
    } else {
        item.nativeTitle
    }
    return resolvedTitle to resolvedNative
}
