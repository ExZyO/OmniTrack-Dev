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
            val rawModal = TtsModalDiskCache(File(root, TtsCacheProvider.MODAL.dirName))
            rawModal.put("legacy_win_1", listOf(ModalValidatedChunk(0, 4200L, fakeOggBytes("A".repeat(200)))))
            val rawFish = TtsFishApiDiskCache(File(root, TtsCacheProvider.FISH_API.dirName))
            rawFish.put("legacy_fish_1", FishCachedChunk("opus", 3100L, fakeOggBytes("B".repeat(200))))

            File(root, TtsCacheMetadataIndex.INDEX_FILE_NAME).writeText("{not-valid-json", Charsets.UTF_8)

            val mgr = TtsCacheManager(root)
            val snap = mgr.loadSnapshot()

            assertEquals(2, snap.grandTotal.entryCount)
            assertEquals(1, snap.modalSummary.entryCount)
            assertEquals(4200L, snap.modalSummary.totalDurationMs)
            assertEquals(1, snap.fishApiSummary.entryCount)
            assertEquals(3100L, snap.fishApiSummary.totalDurationMs)
            assertEquals(1, snap.books.size)
            assertTrue(snap.books[0].isLegacy)
            assertEquals(TtsCacheMetadataIndex.LEGACY_BOOK_TITLE, snap.books[0].bookTitle)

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

            // Insert winA (~430B) and pin it
            val bytesA = mgr.modalCache.put("winA", listOf(ModalValidatedChunk(0, 1500L, fakeOggBytes("A".repeat(400)))))
            mgr.index.recordWrite(
                TtsCacheProvider.MODAL, "winA", bookCtx, "ayanokoji", "s2-pro", "fp1", "32kbps",
                bytesA, 1500L, 0, 2
            )
            val idA = TtsCacheMetadataIndex.entryId("MODAL", "winA")
            assertEquals(1, mgr.setPinned(listOf(idA), true))

            // Insert winB (~430B) and winC (~430B) unpinned -> unpinned total ~860B <= 1050B, so ALL 3 survive!
            val bytesB = mgr.modalCache.put("winB", listOf(ModalValidatedChunk(0, 1600L, fakeOggBytes("B".repeat(400)))))
            mgr.index.recordWrite(
                TtsCacheProvider.MODAL, "winB", bookCtx, "ayanokoji", "s2-pro", "fp1", "32kbps",
                bytesB, 1600L, 1, 2
            )
            val bytesC = mgr.modalCache.put("winC", listOf(ModalValidatedChunk(0, 1700L, fakeOggBytes("C".repeat(400)))))
            mgr.index.recordWrite(
                TtsCacheProvider.MODAL, "winC", bookCtx.copy(chapterId = "ch2.xhtml", chapterIndex = 1, chapterTitle = "Chapter 2"),
                "ayanokoji", "s2-pro", "fp1", "32kbps", bytesC, 1700L, 0, 2
            )
            assertNotNull("Pinned winA must not evict unpinned winB", mgr.modalCache.get("winB", 1))

            // Touch winC so winB is oldest unpinned; adding winD (~430B) overflows unpinned budget (1290 > 1050) -> evicts winB
            assertNotNull(mgr.modalCache.get("winC", 1))
            val bytesD = mgr.modalCache.put("winD", listOf(ModalValidatedChunk(0, 1800L, fakeOggBytes("D".repeat(400)))))
            mgr.index.recordWrite(
                TtsCacheProvider.MODAL, "winD", bookCtx.copy(chapterId = "ch2.xhtml", chapterIndex = 1, chapterTitle = "Chapter 2"),
                "ayanokoji", "s2-pro", "fp1", "32kbps", bytesD, 1800L, 1, 2
            )

            assertNotNull("Pinned winA must survive LRU eviction", mgr.modalCache.get("winA", 1))
            assertNull("Oldest unpinned winB must be evicted", mgr.modalCache.get("winB", 1))
            assertNotNull(mgr.modalCache.get("winC", 1))
            assertNotNull(mgr.modalCache.get("winD", 1))
            assertTrue(mgr.index.snapshotRecords().none { it.cacheKey == "winB" })

            // Mark winC as actively playing -> clearAll(includePinned = false) protects winA (pinned) and winC (active), deletes winD
            val idC = TtsCacheMetadataIndex.entryId("MODAL", "winC")
            activeKeys.add(idC)

            val resProtected = mgr.clearAll(includePinned = false)
            assertEquals(1, resProtected.deletedEntries)
            assertEquals(1, resProtected.blockedActiveEntries)
            assertEquals(1, resProtected.skippedPinnedEntries)
            assertNotNull(mgr.modalCache.get("winA", 1))
            assertNotNull(mgr.modalCache.get("winC", 1))
            assertNull(mgr.modalCache.get("winD", 1))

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
    fun pinnedBytesOverBudgetDoNotEvictUnpinnedAndMoveBetweenTiersCleanly() {
        val cacheRoot = Files.createTempDirectory("tts_cache_ephemeral").toFile()
        val pinnedRoot = Files.createTempDirectory("tts_cache_pinned").toFile()
        try {
            val now = AtomicLong(3_000_000L)
            val mgr = TtsCacheManager(
                cacheRootDir = cacheRoot,
                pinnedRootDir = pinnedRoot,
                fishMaxBytes = 1000L, // fits 2 unpinned ~430B chunks, not 3
                clockMs = { now.addAndGet(1_000L) }
            )
            val ctx = TtsPlaybackContext("media:7", "Shadow Slave", "ch1", 0, "Nightmare")

            // Write 3 pinned Fish chunks (~1300B > 1000B budget)
            for (i in 0..2) {
                val key = "pin_$i"
                val sz = mgr.fishApiCache.put(key, FishCachedChunk("opus", 2000L, fakeOggBytes("P".repeat(400))), pinned = true)
                mgr.index.recordWrite(
                    TtsCacheProvider.FISH_API, key, ctx, "Messmer", "s3-pro-free", "fp", "OPUS 32k",
                    sz, 2000L, i, 3, pinned = true, storageTier = TtsCacheMetadataIndex.STORAGE_TIER_PINNED
                )
                assertTrue(File(File(pinnedRoot, TtsCacheProvider.FISH_API.dirName), "$key.fcache").exists())
                assertFalse(File(File(cacheRoot, TtsCacheProvider.FISH_API.dirName), "$key.fcache").exists())
            }

            // Now add 2 unpinned chunks (~860B <= 1000B) -> pinned bytes over budget MUST NOT evict them
            val u0Sz = mgr.fishApiCache.put("u0", FishCachedChunk("opus", 1500L, fakeOggBytes("U".repeat(400))))
            mgr.index.recordWrite(TtsCacheProvider.FISH_API, "u0", ctx, "Messmer", "s3-pro-free", "fp", "OPUS 32k", u0Sz, 1500L, 0, 3)
            val u1Sz = mgr.fishApiCache.put("u1", FishCachedChunk("opus", 1500L, fakeOggBytes("V".repeat(400))))
            mgr.index.recordWrite(TtsCacheProvider.FISH_API, "u1", ctx, "Messmer", "s3-pro-free", "fp", "OPUS 32k", u1Sz, 1500L, 1, 3)

            assertNotNull(mgr.fishApiCache.get("u0", "opus"))
            assertNotNull(mgr.fishApiCache.get("u1", "opus"))

            // Touch u0 so u1 becomes LRU, then add u2 -> evicts u1 (not u0, and never pin_0..2)
            assertNotNull(mgr.fishApiCache.get("u0", "opus"))
            val u2Sz = mgr.fishApiCache.put("u2", FishCachedChunk("opus", 1500L, fakeOggBytes("W".repeat(400))))
            mgr.index.recordWrite(TtsCacheProvider.FISH_API, "u2", ctx, "Messmer", "s3-pro-free", "fp", "OPUS 32k", u2Sz, 1500L, 2, 3)

            assertNotNull(mgr.fishApiCache.get("u0", "opus"))
            assertNull("LRU unpinned u1 must be evicted", mgr.fishApiCache.get("u1", "opus"))
            assertNotNull(mgr.fishApiCache.get("u2", "opus"))
            for (i in 0..2) assertNotNull(mgr.fishApiCache.get("pin_$i", "opus"))

            // Pin u0 -> file moves from cacheRoot to pinnedRoot
            val idU0 = TtsCacheMetadataIndex.entryId("FISH_API", "u0")
            assertEquals(1, mgr.setPinned(listOf(idU0), true))
            assertTrue(File(File(pinnedRoot, TtsCacheProvider.FISH_API.dirName), "u0.fcache").exists())
            assertFalse(File(File(cacheRoot, TtsCacheProvider.FISH_API.dirName), "u0.fcache").exists())
            assertNotNull(mgr.fishApiCache.get("u0", "opus"))
            assertEquals(
                TtsCacheMetadataIndex.STORAGE_TIER_PINNED,
                mgr.index.getRecordsByIds(listOf(idU0)).first().storageTier
            )

            // Unpin u0 -> file moves back from pinnedRoot to cacheRoot
            assertEquals(1, mgr.setPinned(listOf(idU0), false))
            assertFalse(File(File(pinnedRoot, TtsCacheProvider.FISH_API.dirName), "u0.fcache").exists())
            assertTrue(File(File(cacheRoot, TtsCacheProvider.FISH_API.dirName), "u0.fcache").exists())
            assertEquals(
                TtsCacheMetadataIndex.STORAGE_TIER_EPHEMERAL,
                mgr.index.getRecordsByIds(listOf(idU0)).first().storageTier
            )

            // Delete works in BOTH pinned and ephemeral tiers
            val idPin0 = TtsCacheMetadataIndex.entryId("FISH_API", "pin_0")
            val delRes = mgr.deleteEntries(listOf(idPin0, idU0))
            assertEquals(2, delRes.deletedEntries)
            assertFalse(File(File(pinnedRoot, TtsCacheProvider.FISH_API.dirName), "pin_0.fcache").exists())
            assertFalse(File(File(cacheRoot, TtsCacheProvider.FISH_API.dirName), "u0.fcache").exists())

            // Migration: a legacy pinned file sitting in cacheRoot moves to pinnedRoot on loadSnapshot
            val legacySz = mgr.fishApiCache.put("mig_1", FishCachedChunk("opus", 1800L, fakeOggBytes("M".repeat(200))))
            mgr.index.recordWrite(
                TtsCacheProvider.FISH_API, "mig_1", ctx, "Messmer", "s3-pro-free", "fp", "OPUS 32k",
                legacySz, 1800L, 0, 1, pinned = true, storageTier = TtsCacheMetadataIndex.STORAGE_TIER_EPHEMERAL
            )
            assertTrue(File(File(cacheRoot, TtsCacheProvider.FISH_API.dirName), "mig_1.fcache").exists())
            val reopened = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot, fishMaxBytes = 1000L)
            reopened.loadSnapshot()
            assertTrue(File(File(pinnedRoot, TtsCacheProvider.FISH_API.dirName), "mig_1.fcache").exists())
            assertFalse(File(File(cacheRoot, TtsCacheProvider.FISH_API.dirName), "mig_1.fcache").exists())
            assertNotNull(reopened.fishApiCache.get("mig_1", "opus"))
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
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

            val fishOnly = mgr.loadSnapshot(filterProvider = TtsCacheProvider.FISH_API, searchQuery = "Mysteries")
            assertEquals(1, fishOnly.books.size)
            assertEquals(1, fishOnly.books[0].chapters[0].variants.size)
            assertEquals(TtsCacheProvider.FISH_API, fishOnly.books[0].chapters[0].variants[0].provider)

            val clearedEdge = mgr.clearEngine(TtsCacheProvider.EDGE)
            assertEquals(1, clearedEdge.deletedEntries)
            val afterEdge = mgr.loadSnapshot()
            assertEquals(3, afterEdge.grandTotal.entryCount)
            assertEquals(0, afterEdge.edgeSummary.entryCount)

            val reopened = TtsCacheManager(root).loadSnapshot()
            assertEquals(3, reopened.grandTotal.entryCount)
            assertEquals(2, reopened.modalSummary.entryCount)
            assertEquals(1, reopened.fishApiSummary.entryCount)
        } finally {
            root.deleteRecursively()
        }
    }
}
