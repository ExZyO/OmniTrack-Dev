package com.omnitrack.app.data.reader.tts

import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsCacheManagerTest {

    private fun fakeOggBytes(payload: String = "opus-audio"): ByteArray =
        byteArrayOf(0x4F, 0x67, 0x67, 0x53) + payload.toByteArray(Charsets.UTF_8)

    private fun fakeMp3Bytes(payload: String = "mp3-audio"): ByteArray =
        byteArrayOf(0x49, 0x44, 0x33, 0x04) + payload.toByteArray(Charsets.UTF_8)

    @Test
    fun reconcileDetectsLegacyOrphansRemovesMissingFilesAndRecoversCorruptIndex() {
        val root = Files.createTempDirectory("tts_cache_mgr_reconcile").toFile()
        try {
            // Write a pre-existing legacy Modal .mcache and Fish .fcache directly without touching index
            val rawModal = TtsModalDiskCache(File(root, TtsCacheProvider.MODAL.dirName))
            rawModal.put("legacy_win_1", listOf(ModalValidatedChunk(0, 4200L, fakeOggBytes("A".repeat(200)))))
            val rawFish = TtsFishApiDiskCache(File(root, TtsCacheProvider.FISH_API.dirName))
            rawFish.put("legacy_fish_1", FishCachedChunk("opus", 3100L, fakeOggBytes("B".repeat(200))))

            // Corrupt the index file on disk before manager starts
            File(root, TtsCacheMetadataIndex.INDEX_FILE_NAME).writeText("{not-valid-json", Charsets.UTF_8)

            val mgr = TtsCacheManager(root)
            val snap = mgr.loadSnapshot()

            // Must recover cleanly into Unknown / Legacy with real sizes and peeked durations
            assertEquals(2, snap.grandTotal.entryCount)
            assertEquals(1, snap.modalSummary.entryCount)
            assertEquals(4200L, snap.modalSummary.totalDurationMs)
            assertEquals(1, snap.fishApiSummary.entryCount)
            assertEquals(3100L, snap.fishApiSummary.totalDurationMs)
            assertEquals(1, snap.books.size)
            assertTrue(snap.books[0].isLegacy)
            assertEquals(TtsCacheMetadataIndex.LEGACY_BOOK_TITLE, snap.books[0].bookTitle)

            // Deleting one backing file externally removes its row on next reconcile
            assertTrue(File(File(root, TtsCacheProvider.MODAL.dirName), "legacy_win_1.mcache").delete())
            val afterMissing = mgr.loadSnapshot()
            assertEquals(1, afterMissing.grandTotal.entryCount)
            assertEquals(0, afterMissing.modalSummary.entryCount)
            assertEquals(1, afterMissing.fishApiSummary.entryCount)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pinAndActivePlaybackProtectFromLruEvictionAndDeletion() {
        val root = Files.createTempDirectory("tts_cache_mgr_pin_active").toFile()
        try {
            val activeKeys = HashSet<String>()
            val now = AtomicLong(1_000_000L)
            val mgr = TtsCacheManager(
                cacheRootDir = root,
                activeKeyChecker = { prov, key -> TtsCacheMetadataIndex.entryId(prov.key, key) in activeKeys },
                activeIdsProvider = { activeKeys.toSet() },
                modalMaxBytes = 1050L,
                clockMs = { now.addAndGet(1_000L) }
            )
            val bookCtx = TtsPlaybackContext(
                bookId = "media:42",
                bookTitle = "Reverend Insanity",
                chapterId = "ch1.xhtml",
                chapterIndex = 0,
                chapterTitle = "Chapter 1"
            )

            // Insert winA (pinned) and winB (unpinned)
            val bytesA = mgr.modalCache.put("winA", listOf(ModalValidatedChunk(0, 1500L, fakeOggBytes("A".repeat(400)))))
            mgr.index.recordWrite(
                provider = TtsCacheProvider.MODAL,
                cacheKey = "winA",
                playbackContext = bookCtx,
                voice = "ayanokoji",
                model = "s2-pro",
                settingsFingerprint = "fp1",
                settingsSummary = "32kbps",
                bytes = bytesA,
                durationMs = 1500L,
                partIndex = 0,
                totalParts = 2
            )
            val idA = TtsCacheMetadataIndex.entryId("MODAL", "winA")
            assertEquals(1, mgr.setPinned(listOf(idA), true))

            val bytesB = mgr.modalCache.put("winB", listOf(ModalValidatedChunk(0, 1600L, fakeOggBytes("B".repeat(400)))))
            mgr.index.recordWrite(
                provider = TtsCacheProvider.MODAL,
                cacheKey = "winB",
                playbackContext = bookCtx,
                voice = "ayanokoji",
                model = "s2-pro",
                settingsFingerprint = "fp1",
                settingsSummary = "32kbps",
                bytes = bytesB,
                durationMs = 1600L,
                partIndex = 1,
                totalParts = 2
            )

            // Inserting winC overflows 1050B budget -> MUST evict unpinned winB, keeping pinned winA!
            val bytesC = mgr.modalCache.put("winC", listOf(ModalValidatedChunk(0, 1700L, fakeOggBytes("C".repeat(400)))))
            mgr.index.recordWrite(
                provider = TtsCacheProvider.MODAL,
                cacheKey = "winC",
                playbackContext = bookCtx.copy(chapterId = "ch2.xhtml", chapterIndex = 1, chapterTitle = "Chapter 2"),
                voice = "ayanokoji",
                model = "s2-pro",
                settingsFingerprint = "fp1",
                settingsSummary = "32kbps",
                bytes = bytesC,
                durationMs = 1700L,
                partIndex = 0,
                totalParts = 1
            )

            assertNotNull("Pinned winA must survive LRU eviction", mgr.modalCache.get("winA", 1))
            assertNull("Unpinned winB must be evicted", mgr.modalCache.get("winB", 1))
            assertNotNull(mgr.modalCache.get("winC", 1))
            assertTrue(mgr.index.snapshotRecords().none { it.cacheKey == "winB" })

            // Mark winC as actively playing -> clearAll(includePinned = false) MUST protect BOTH winA (pinned) and winC (active)
            val idC = TtsCacheMetadataIndex.entryId("MODAL", "winC")
            activeKeys.add(idC)

            val resProtected = mgr.clearAll(includePinned = false)
            assertEquals(0, resProtected.deletedEntries)
            assertEquals(1, resProtected.blockedActiveEntries)
            assertEquals(1, resProtected.skippedPinnedEntries)
            assertNotNull(mgr.modalCache.get("winA", 1))
            assertNotNull(mgr.modalCache.get("winC", 1))

            // Even clearAll(includePinned = true) MUST NOT delete actively playing winC, but deletes pinned winA
            val deletedNotifications = ArrayList<Set<String>>()
            mgr.registerDeletionListener { _, keys -> deletedNotifications.add(keys) }
            val resForce = mgr.clearAll(includePinned = true)
            assertEquals(1, resForce.deletedEntries)
            assertEquals(1, resForce.blockedActiveEntries)
            assertNull(mgr.modalCache.get("winA", 1))
            assertNotNull("Actively playing winC must never be deleted", mgr.modalCache.get("winC", 1))
            assertEquals(listOf(setOf("winA")), deletedNotifications)

            // Once playback stops, winC deletes cleanly
            activeKeys.clear()
            val resAfterStop = mgr.deleteEntries(listOf(idC))
            assertEquals(1, resAfterStop.deletedEntries)
            assertEquals(0, resAfterStop.blockedActiveEntries)
            assertNull(mgr.modalCache.get("winC", 1))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun groupingCompletenessSortingFilteringAndCrossEngineClearWorkTogether() {
        val root = Files.createTempDirectory("tts_cache_mgr_grouping").toFile()
        try {
            val now = AtomicLong(2_000_000L)
            val mgr = TtsCacheManager(cacheRootDir = root, clockMs = { now.addAndGet(1_000L) })
            val book1Ch1 = TtsPlaybackContext("media:1", "Lord of the Mysteries", "c1", 0, "Crimson")
            val book2Ch1 = TtsPlaybackContext("media:2", "Malazan", "m1", 0, "Prologue")

            val m0 = mgr.modalCache.put("m_k0", listOf(ModalValidatedChunk(0, 5000L, fakeOggBytes("M".repeat(300)))))
            mgr.index.recordWrite(TtsCacheProvider.MODAL, "m_k0", book1Ch1, "ayanokoji", "s2-pro", "fpM", "32kbps", m0, 5000L, 0, 2)
            val m1 = mgr.modalCache.put("m_k1", listOf(ModalValidatedChunk(0, 6000L, fakeOggBytes("M".repeat(300)))))
            mgr.index.recordWrite(TtsCacheProvider.MODAL, "m_k1", book1Ch1, "ayanokoji", "s2-pro", "fpM", "32kbps", m1, 6000L, 1, 2)

            val f0 = mgr.fishApiCache.put("f_k0", FishCachedChunk("opus", 4000L, fakeOggBytes("F".repeat(500))))
            mgr.index.recordWrite(TtsCacheProvider.FISH_API, "f_k0", book1Ch1, "Narrator", "s3-pro-free", "fpF", "opus 32k", f0, 4000L, 0, 3)

            mgr.edgeCache.put("e_k0", fakeMp3Bytes("E".repeat(120)), emptyList())
            val eLen = File(File(root, TtsCacheProvider.EDGE.dirName), "e_k0.tcache").length()
            mgr.index.recordWrite(TtsCacheProvider.EDGE, "e_k0", book2Ch1, "Andrew (US)", "edge-neural", "fpE", "1.5x", eLen, 2000L, 0, 1)

            val snap = mgr.loadSnapshot(sortMode = TtsCacheSortMode.BOOK_AZ)
            assertEquals(4, snap.grandTotal.entryCount)
            assertEquals(2, snap.books.size)
            assertEquals("Lord of the Mysteries", snap.books[0].bookTitle)
            assertEquals("Malazan", snap.books[1].bookTitle)

            val lotmVariants = snap.books[0].chapters[0].variants
            assertEquals(2, lotmVariants.size)
            val modalVar = lotmVariants.first { it.provider == TtsCacheProvider.MODAL }
            val fishVar = lotmVariants.first { it.provider == TtsCacheProvider.FISH_API }
            assertEquals("Complete (2/2 windows)", modalVar.completenessLabel)
            assertEquals("Partial (1/3 chunks)", fishVar.completenessLabel)

            // Engine filter + search
            val fishOnly = mgr.loadSnapshot(filterProvider = TtsCacheProvider.FISH_API, searchQuery = "Mysteries")
            assertEquals(1, fishOnly.books.size)
            assertEquals(1, fishOnly.books[0].chapters[0].variants.size)
            assertEquals(TtsCacheProvider.FISH_API, fishOnly.books[0].chapters[0].variants[0].provider)

            // Clear only Edge -> leaves Modal + Fish intact
            val clearedEdge = mgr.clearEngine(TtsCacheProvider.EDGE)
            assertEquals(1, clearedEdge.deletedEntries)
            val afterEdge = mgr.loadSnapshot()
            assertEquals(3, afterEdge.grandTotal.entryCount)
            assertEquals(0, afterEdge.edgeSummary.entryCount)

            // Re-open manager from scratch to verify durable persistence across process death
            val reopened = TtsCacheManager(root).loadSnapshot()
            assertEquals(3, reopened.grandTotal.entryCount)
            assertEquals(2, reopened.modalSummary.entryCount)
            assertEquals(1, reopened.fishApiSummary.entryCount)
        } finally {
            root.deleteRecursively()
        }
    }
}
