package com.omnitrack.app.data.localbooks

import com.omnitrack.app.data.backup.OmniBackupManager
import com.omnitrack.app.data.db.entity.LocalEpubFileEntity
import com.omnitrack.app.data.db.entity.MediaItemEntity
import com.omnitrack.app.data.model.MediaType
import com.omnitrack.app.data.model.TrackingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalEpubAttachAndBackupMergeTest {

    @Test
    fun sameTitleFilesInOneScan_attachAtMostOneAndCreateSeparateEntriesForRest() {
        val library = listOf(
            LocalEpubAttachPlanner.LibraryEntryCandidate(
                id = 10L,
                isBookLike = true,
                matchKeys = setOf(LocalEpubScanner.normalizeMatchKey("Lord of Mysteries")),
                hasExistingEpub = false
            )
        )
        val files = listOf(
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/side_stories.epub",
                fileName = "Lord of Mysteries Side Stories.epub",
                displayTitle = "Lord of Mysteries"
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/main.epub",
                fileName = "Lord of Mysteries.epub",
                displayTitle = "Lord of Mysteries"
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/taiwan.epub",
                fileName = "Lord of Mysteries (TW).epub",
                displayTitle = "Lord of Mysteries"
            )
        )

        val decisions = LocalEpubAttachPlanner.planFolderMatches(
            files = files,
            pendingRelinks = emptyList(),
            libraryEntries = library
        ).associateBy { it.uri }

        // Exact filename stem claims the single unlinked library entry; the other two create separate entries.
        assertEquals(10L, decisions["content://books/main.epub"]?.matchedMediaId)
        assertNull(decisions["content://books/side_stories.epub"]?.matchedMediaId)
        assertNull(decisions["content://books/taiwan.epub"]?.matchedMediaId)
    }

    @Test
    fun pendingRelink_claimedAtMostOnceAndTitleOnlyCollisionBlocked() {
        val library = listOf(
            LocalEpubAttachPlanner.LibraryEntryCandidate(
                id = 42L,
                isBookLike = true,
                matchKeys = setOf(LocalEpubScanner.normalizeMatchKey("Lord of Mysteries")),
                hasExistingEpub = false
            )
        )
        val relinks = listOf(
            LocalEpubAttachPlanner.PendingRelinkCandidate(
                mediaId = 42L,
                fileName = "Lord of Mysteries.epub",
                displayTitle = "Lord of Mysteries",
                readablePath = "Books/Lord of Mysteries.epub"
            )
        )
        val files = listOf(
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/side.epub",
                fileName = "LOTM Side Stories.epub",
                displayTitle = "Lord of Mysteries",
                readablePath = "Books/LOTM Side Stories.epub"
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/main.epub",
                fileName = "Lord of Mysteries.epub",
                displayTitle = "Lord of Mysteries",
                readablePath = "Books/Lord of Mysteries.epub"
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/merged.epub",
                fileName = "LOTM Merged.epub",
                displayTitle = "Lord of Mysteries",
                readablePath = "Books/LOTM Merged.epub"
            )
        )

        val decisions = LocalEpubAttachPlanner.planFolderMatches(
            files = files,
            pendingRelinks = relinks,
            libraryEntries = library
        ).associateBy { it.uri }

        assertEquals(42L, decisions["content://books/main.epub"]?.matchedMediaId)
        assertEquals(42L, decisions["content://books/main.epub"]?.matchedRelink?.mediaId)
        assertNull(decisions["content://books/side.epub"]?.matchedMediaId)
        assertNull(decisions["content://books/merged.epub"]?.matchedMediaId)
    }

    @Test
    fun pendingRelink_rejectedWhenMediaAlreadyOwnsEpubOrDuplicateFileNameAmbiguous() {
        val library = listOf(
            LocalEpubAttachPlanner.LibraryEntryCandidate(
                id = 50L,
                isBookLike = true,
                matchKeys = setOf("my book"),
                hasExistingEpub = true
            ),
            LocalEpubAttachPlanner.LibraryEntryCandidate(
                id = 51L,
                isBookLike = true,
                matchKeys = setOf("dup"),
                hasExistingEpub = false
            )
        )
        val relinks = listOf(
            LocalEpubAttachPlanner.PendingRelinkCandidate(
                mediaId = 50L,
                fileName = "my_book.epub",
                displayTitle = "My Book"
            ),
            LocalEpubAttachPlanner.PendingRelinkCandidate(
                mediaId = 51L,
                fileName = "dup.epub",
                displayTitle = "Dup"
            )
        )
        val files = listOf(
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/my_book_copy.epub",
                fileName = "my_book.epub",
                displayTitle = "My Book"
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/a/dup.epub",
                fileName = "dup.epub",
                displayTitle = "Dup A",
                readablePath = "a/dup.epub"
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/b/dup.epub",
                fileName = "dup.epub",
                displayTitle = "Dup B",
                readablePath = "b/dup.epub"
            )
        )

        val decisions = LocalEpubAttachPlanner.planFolderMatches(
            files = files,
            pendingRelinks = relinks,
            libraryEntries = library
        ).associateBy { it.uri }

        // Entry 50 already has an EPUB, so relink + title match must not attach a second file.
        assertNull(decisions["content://books/my_book_copy.epub"]?.matchedMediaId)
        // Duplicate filename across two scanned folders blocks ambiguous filename relink.
        assertNull(decisions["content://books/a/dup.epub"]?.matchedRelink)
        assertNull(decisions["content://books/b/dup.epub"]?.matchedRelink)
    }

    @Test
    fun manualOmnibusLinks_preservedAcrossScan() {
        val library = listOf(
            LocalEpubAttachPlanner.LibraryEntryCandidate(
                id = 77L,
                isBookLike = true,
                matchKeys = setOf("omnibus"),
                hasExistingEpub = true
            )
        )
        val files = listOf(
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/v1.epub",
                fileName = "Vol 1.epub",
                displayTitle = "Omnibus",
                prevMediaId = 77L,
                isManuallyLinked = true
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/v2.epub",
                fileName = "Vol 2.epub",
                displayTitle = "Omnibus",
                prevMediaId = 77L,
                isManuallyLinked = true
            ),
            LocalEpubAttachPlanner.ScanFileCandidate(
                uri = "content://books/unlinked.epub",
                fileName = "Unlinked.epub",
                displayTitle = "Omnibus",
                prevMediaId = null
            )
        )

        val decisions = LocalEpubAttachPlanner.planFolderMatches(
            files = files,
            pendingRelinks = emptyList(),
            libraryEntries = library
        ).associateBy { it.uri }

        assertEquals(77L, decisions["content://books/v1.epub"]?.matchedMediaId)
        assertEquals(77L, decisions["content://books/v2.epub"]?.matchedMediaId)
        assertNull(decisions["content://books/unlinked.epub"]?.matchedMediaId)
    }

    @Test
    fun mergeRestore_sameTitleAuthorEntriesStayDistinctOneToOne() {
        val existingTarget = MediaItemEntity(
            id = 100L,
            title = "Lord of Mysteries",
            coverUrl = "",
            mediaType = MediaType.BOOK,
            status = TrackingStatus.IN_PROGRESS,
            bookAuthor = "Cuttlefish",
            localEpubUri = null
        )
        val backupEntry1 = MediaItemEntity(
            id = 1L,
            title = "Lord of Mysteries",
            coverUrl = "",
            mediaType = MediaType.BOOK,
            status = TrackingStatus.IN_PROGRESS,
            bookAuthor = "Cuttlefish",
            localEpubUri = "content://old/lotm_main.epub"
        )
        val backupEntry2 = MediaItemEntity(
            id = 2L,
            title = "Lord of Mysteries",
            coverUrl = "",
            mediaType = MediaType.BOOK,
            status = TrackingStatus.PLAN_TO_TRACK,
            bookAuthor = "Cuttlefish",
            localEpubUri = "content://old/lotm_side.epub"
        )

        val claimed = HashSet<Long>()
        val targetList = mutableListOf(existingTarget)

        val match1 = OmniBackupManager.findMergeTargetMedia(
            source = backupEntry1,
            isLocalBook = true,
            mappedEpubUri = null,
            targetMediaForLookup = targetList,
            targetByLocalUri = emptyMap(),
            claimedTargetIds = claimed
        )
        assertEquals(100L, match1?.id)
        claimed.add(match1!!.id)

        val match2 = OmniBackupManager.findMergeTargetMedia(
            source = backupEntry2,
            isLocalBook = true,
            mappedEpubUri = null,
            targetMediaForLookup = targetList,
            targetByLocalUri = emptyMap(),
            claimedTargetIds = claimed
        )
        // Target 100 was already claimed by backupEntry1; backupEntry2 must stay distinct.
        assertNull(match2)
    }

    @Test
    fun mergeRestore_detachesStaleUnpinnedVolumesWhileKeepingManualOmnibusLinks() {
        val existingRows = listOf(
            LocalEpubFileEntity(
                uri = "content://books/real.epub",
                folderId = "f1",
                mediaId = 100L,
                fileName = "real.epub",
                displayTitle = "Real",
                seriesTitle = "Series"
            ),
            LocalEpubFileEntity(
                uri = "content://books/wrong_extra.epub",
                folderId = "f1",
                mediaId = 100L,
                fileName = "wrong_extra.epub",
                displayTitle = "Wrong Extra",
                seriesTitle = "Series"
            ),
            LocalEpubFileEntity(
                uri = "content://books/manual_pinned.epub",
                folderId = "f1",
                mediaId = 100L,
                fileName = "manual_pinned.epub",
                displayTitle = "Manual Vol 2",
                seriesTitle = "Series"
            ).copy(isPinned = true)
        )

        val detached = OmniBackupManager.findEpubRowsToDetachOnMerge(
            existingTargetEpubs = existingRows,
            restoredMappedUrisByTargetMediaId = mapOf(100L to setOf("content://books/real.epub")),
            allRestoredMappedUris = setOf("content://books/real.epub")
        )

        assertEquals(1, detached.size)
        assertEquals("content://books/wrong_extra.epub", detached.single().uri)
        assertNull(detached.single().mediaId)
        assertTrue(detached.none { it.uri == "content://books/manual_pinned.epub" })
    }
}

