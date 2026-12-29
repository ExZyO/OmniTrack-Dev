package com.omnitrack.app.data.localbooks

import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalEpubLinkHealerTest {

    private fun sampleEpub(uri: String, mediaId: Long?) = LocalEpubFileEntity(
        uri = uri,
        folderId = "folder_1",
        mediaId = mediaId,
        fileName = "Sample Book.epub",
        displayTitle = "Sample Book",
        seriesTitle = "Sample Book",
        readerChapterIndex = 12,
        readerProgressPercent = 42.5f
    )

    @Test
    fun `returns NONE when localEpubUri is null or blank (never resurrects unlinked book)`() {
        val actionNull = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = null,
            existingForMedia = emptyList(),
            rowByUri = null,
            liveMediaIds = setOf(10L),
            isUriReadable = { true }
        )
        val actionBlank = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = "   ",
            existingForMedia = emptyList(),
            rowByUri = null,
            liveMediaIds = setOf(10L),
            isUriReadable = { true }
        )
        assertEquals(LocalEpubHealAction.NONE, actionNull)
        assertEquals(LocalEpubHealAction.NONE, actionBlank)
    }

    @Test
    fun `returns NONE when URI is already present in existing attachments for media`() {
        val uri = "content://books/1"
        val action = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = uri,
            existingForMedia = listOf(sampleEpub(uri, 10L)),
            rowByUri = sampleEpub(uri, 10L),
            liveMediaIds = setOf(10L),
            isUriReadable = { true }
        )
        assertEquals(LocalEpubHealAction.NONE, action)
    }

    @Test
    fun `reassigns existing unlinked row preserving reading progress`() {
        val uri = "content://books/2"
        val action = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = uri,
            existingForMedia = emptyList(),
            rowByUri = sampleEpub(uri, mediaId = null),
            liveMediaIds = setOf(10L),
            isUriReadable = { false }
        )
        assertEquals(LocalEpubHealAction.REASSIGN_EXISTING_ROW, action)
    }

    @Test
    fun `reassigns row pointing to deleted mediaId`() {
        val uri = "content://books/3"
        val action = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = uri,
            existingForMedia = emptyList(),
            rowByUri = sampleEpub(uri, mediaId = 999L),
            liveMediaIds = setOf(10L, 20L),
            isUriReadable = { false }
        )
        assertEquals(LocalEpubHealAction.REASSIGN_EXISTING_ROW, action)
    }

    @Test
    fun `never steals row owned by another live media entry and falls back to read-only display`() {
        val uri = "content://books/4"
        val actionWhenEmpty = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = uri,
            existingForMedia = emptyList(),
            rowByUri = sampleEpub(uri, mediaId = 20L),
            liveMediaIds = setOf(10L, 20L),
            isUriReadable = { true }
        )
        val actionWhenOtherVolumeExists = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = uri,
            existingForMedia = listOf(sampleEpub("content://books/other", mediaId = 10L)),
            rowByUri = sampleEpub(uri, mediaId = 20L),
            liveMediaIds = setOf(10L, 20L),
            isUriReadable = { true }
        )
        assertEquals(LocalEpubHealAction.DISPLAY_SHARED_ROW_ONLY, actionWhenEmpty)
        assertEquals(LocalEpubHealAction.NONE, actionWhenOtherVolumeExists)
    }

    @Test
    fun `inserts new row only when missing from table and URI is readable`() {
        val uri = "content://books/5"
        val readable = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = uri,
            existingForMedia = emptyList(),
            rowByUri = null,
            liveMediaIds = setOf(10L),
            isUriReadable = { true }
        )
        val unreadable = planLocalEpubLinkHeal(
            mediaId = 10L,
            localEpubUri = uri,
            existingForMedia = emptyList(),
            rowByUri = null,
            liveMediaIds = setOf(10L),
            isUriReadable = { false }
        )
        assertEquals(LocalEpubHealAction.INSERT_NEW_ROW, readable)
        assertEquals(LocalEpubHealAction.NONE, unreadable)
    }
}
