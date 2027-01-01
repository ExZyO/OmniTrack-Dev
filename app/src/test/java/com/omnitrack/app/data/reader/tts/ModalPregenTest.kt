package com.omnitrack.app.data.reader.tts

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModalPregenTest {

    private fun fakeOgg(tag: String): ByteArray = "OggS_modal_$tag".toByteArray(Charsets.UTF_8)

    private fun sampleModalParams(voice: String = "ayanokoji") = ModalPregenParamsSnapshot(
        voiceName = voice,
        bitrateKbps = 32,
        temperature = 0.7f,
        topP = 0.8f,
        maxNewTokens = 1024
    )

    private fun sampleModalChapters(
        chapterCount: Int = 2,
        windowsPerChapter: Int = 2,
        chunksPerWindow: Int = 3
    ): List<ModalPregenPlannedChapterInput> = (0 until chapterCount).map { chIdx ->
        val windows = (0 until windowsPerChapter).map { winIdx ->
            val chunks = (0 until chunksPerWindow).map { cIdx ->
                ModalPlannedChunk(
                    planIndex = winIdx * chunksPerWindow + cIdx,
                    parentSegmentIndex = cIdx,
                    text = "Chapter ${chIdx + 1} window ${winIdx + 1} sentence ${cIdx + 1} for Modal Fish narration."
                )
            }
            ModalBatchWindow(
                windowIndex = winIdx,
                startPlanIndex = winIdx * chunksPerWindow,
                chunks = chunks
            )
        }
        ModalPregenPlannedChapterInput(
            chapterIndex = chIdx,
            chapterId = "idx:$chIdx:ch${chIdx + 1}.xhtml",
            chapterTitle = "Chapter ${chIdx + 1}",
            windows = windows
        )
    }

    private fun healthyDeviceState(
        isOnline: Boolean = true,
        isUnmetered: Boolean = true,
        isCharging: Boolean = true
    ) = FishPregenDeviceState(
        isOnline = isOnline,
        isUnmetered = isUnmetered,
        isCharging = isCharging,
        isLowBattery = false,
        isPowerSaveMode = false,
        availableStorageBytes = 500L * 1024L * 1024L
    )

    private class FakeBridge : FishPregenServiceBridge {
        val completed = CopyOnWriteArrayList<FishPregenJobRecord>()
        val pausedOrFailed = CopyOnWriteArrayList<Pair<FishPregenJobRecord, String>>()
        override fun requestStartOrSync(): Boolean = true
        override fun onOngoingProgressChanged(job: FishPregenJobRecord, queuedCount: Int) {}
        override fun onJobCompleted(job: FishPregenJobRecord) { completed.add(job) }
        override fun onJobPausedOrFailed(job: FishPregenJobRecord, title: String, message: String, allowResumeAction: Boolean) {
            pausedOrFailed.add(job to message)
        }
        override fun clearJobNotification(jobId: String) {}
        override fun setConstraintMonitoringActive(active: Boolean) {}
        override fun onQueueIdle() {}
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(15L)
        }
        assertTrue("Timed out waiting for Modal pregen condition", predicate())
    }

    @Test
    fun allCachedModalJob_pinsOfflineWithZeroGpuCallsAndEmptyApiKey() = runBlocking {
        val root = Files.createTempDirectory("modal_pregen_cached").toFile()
        try {
            val cacheDir = File(root, "cache")
            val pinnedDir = File(root, "pinned")
            val cacheManager = TtsCacheManager(cacheRootDir = cacheDir, pinnedRootDir = pinnedDir)
            val params = sampleModalParams()
            val ttsUrl = "https://example-modal-tts.invalid"
            val chapters = sampleModalChapters(chapterCount = 1, windowsPerChapter = 2, chunksPerWindow = 2)

            // Pre-populate ephemeral cache with both windows
            for (ch in chapters) {
                for (w in ch.windows) {
                    val texts = w.chunks.map { it.text }
                    val key = TtsModalDiskCache.buildWindowCacheKey(
                        ttsUrl = ttsUrl,
                        voice = params.voiceName,
                        bitrateKbps = params.bitrateKbps,
                        temperature = params.temperature,
                        topP = params.topP,
                        maxNewTokens = params.maxNewTokens,
                        chunkTexts = texts
                    )
                    val validated = texts.indices.map { i -> ModalValidatedChunk(i, 1200L, fakeOgg("$key-$i")) }
                    cacheManager.modalCache.put(key, validated, pinned = false)
                    cacheManager.index.recordWrite(
                        provider = TtsCacheProvider.MODAL,
                        cacheKey = key,
                        playbackContext = null,
                        voice = params.voiceName,
                        model = "s2-pro",
                        settingsFingerprint = params.settingsFingerprint(),
                        settingsSummary = params.settingsSummary(),
                        bytes = 512L,
                        durationMs = 2400L,
                        partIndex = w.windowIndex,
                        totalParts = ch.windows.size
                    )
                }
            }

            val plan = ModalPregenEstimator.prepareAndEstimate(
                bookId = "book_1",
                bookTitle = "Test Book",
                epubUri = "content://book/1",
                mediaId = 1L,
                scopeLabel = "Ch. 1",
                ttsUrl = ttsUrl,
                params = params,
                chapters = chapters,
                isCachedFn = { key, count -> cacheManager.modalCache.peekMeta(key, count) != null }
            )
            assertTrue(plan.estimate.allAlreadyCached)
            assertEquals(0, plan.estimate.uncachedWindows)
            assertEquals("No GPU wake (already cached)", plan.estimate.formattedGpuSummary())

            val gpuCalls = AtomicInteger(0)
            val bridge = FakeBridge()
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedDir),
                cacheManager = cacheManager,
                chunkFetcher = FishApiChunkFetcher(cacheManager),
                apiKeyProvider = { "" },
                deviceStateProvider = { healthyDeviceState(isOnline = false) },
                notificationsEnabledProvider = { true },
                serviceBridge = bridge,
                ioDispatcher = Dispatchers.IO,
                modalConfigProvider = { ModalTtsServerConfig(ttsUrl = ttsUrl, apiKey = "") },
                modalBatchSynthesizer = { _, _, _, _ ->
                    gpuCalls.incrementAndGet()
                    error("GPU must never be called when all windows are already cached")
                }
            )

            val enqueued = coordinator.enqueueModalJob(plan, FishPregenOptions(pinCompletedAudio = true), 0).getOrThrow()
            waitUntil {
                coordinator.uiState.value.jobs.firstOrNull { it.jobId == enqueued.jobId }?.status == FishPregenJobStatus.COMPLETED
            }
            assertEquals(0, gpuCalls.get())
            assertEquals(1, bridge.completed.size)
            assertEquals(TtsCacheProvider.MODAL, bridge.completed.first().provider)
            for (chunk in plan.payloadChunks) {
                assertTrue(cacheManager.modalCache.isStoredInPinnedDir(chunk.cacheKey))
                assertTrue(cacheManager.index.isPinned(TtsCacheProvider.MODAL, chunk.cacheKey))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun uncachedModalJob_synthesizesSequentiallyPinsAudioAndEnforcesBudgetAndPause() = runBlocking {
        val root = Files.createTempDirectory("modal_pregen_run").toFile()
        try {
            val cacheDir = File(root, "cache")
            val pinnedDir = File(root, "pinned")
            val cacheManager = TtsCacheManager(cacheRootDir = cacheDir, pinnedRootDir = pinnedDir)
            val params = sampleModalParams("kestrel")
            val ttsUrl = "https://example-modal-tts.invalid"
            val chapters = sampleModalChapters(chapterCount = 1, windowsPerChapter = 3, chunksPerWindow = 2)

            val plan = ModalPregenEstimator.prepareAndEstimate(
                bookId = "book_2",
                bookTitle = "Gardens of the Moon",
                epubUri = "content://book/2",
                mediaId = 2L,
                scopeLabel = "Ch. 1",
                ttsUrl = ttsUrl,
                params = params,
                chapters = chapters,
                isCachedFn = { key, count -> cacheManager.modalCache.peekMeta(key, count) != null }
            )
            assertFalse(plan.estimate.allAlreadyCached)
            assertEquals(3, plan.estimate.uncachedWindows)

            val firstBatchEntered = CompletableDeferred<Unit>()
            val allowFirstBatchFinish = CompletableDeferred<Unit>()
            val callCount = AtomicInteger(0)
            val bridge = FakeBridge()
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedDir),
                cacheManager = cacheManager,
                chunkFetcher = FishApiChunkFetcher(cacheManager),
                apiKeyProvider = { "" },
                deviceStateProvider = { healthyDeviceState() },
                notificationsEnabledProvider = { true },
                serviceBridge = bridge,
                ioDispatcher = Dispatchers.IO,
                modalConfigProvider = { ModalTtsServerConfig(ttsUrl = ttsUrl, apiKey = "valid_test_key_12345") },
                modalBatchSynthesizer = { _, _, _, texts ->
                    val n = callCount.incrementAndGet()
                    if (n == 1) {
                        firstBatchEntered.complete(Unit)
                        allowFirstBatchFinish.await()
                    }
                    texts.indices.map { i -> ModalValidatedChunk(i, 1500L, fakeOgg("w${n}_$i")) }
                }
            )

            // Rejects under-confirmed uncached window count
            val rejected = coordinator.enqueueModalJob(plan, FishPregenOptions(pinCompletedAudio = true), confirmedUncachedWindows = 1)
            assertTrue(rejected.isFailure)

            // Enqueue with full confirmation, then pause while batch 1 is in-flight
            val job = coordinator.enqueueModalJob(plan, FishPregenOptions(pinCompletedAudio = true), confirmedUncachedWindows = 3).getOrThrow()
            firstBatchEntered.await()
            coordinator.pauseJob(job.jobId)
            allowFirstBatchFinish.complete(Unit)

            waitUntil {
                coordinator.uiState.value.jobs.firstOrNull { it.jobId == job.jobId }?.status == FishPregenJobStatus.PAUSED
            }
            // Only batch 1 ran and was saved/pinned; batches 2 & 3 did NOT wake/spend!
            assertEquals(1, callCount.get())
            assertTrue(cacheManager.modalCache.isStoredInPinnedDir(plan.payloadChunks[0].cacheKey))
            assertFalse(cacheManager.modalCache.isStoredInPinnedDir(plan.payloadChunks[1].cacheKey))

            // Resume finishes remaining 2 batches without re-generating batch 1
            coordinator.resumeJob(job.jobId)
            waitUntil {
                coordinator.uiState.value.jobs.firstOrNull { it.jobId == job.jobId }?.status == FishPregenJobStatus.COMPLETED
            }
            assertEquals(3, callCount.get())
            for (chunk in plan.payloadChunks) {
                assertTrue(cacheManager.modalCache.isStoredInPinnedDir(chunk.cacheKey))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun processRestart_recoversQueuedModalJobAsPausedNeverAutoWakesGpu() {
        val root = Files.createTempDirectory("modal_pregen_restart").toFile()
        try {
            val pinnedDir = File(root, "pinned")
            val store1 = FishPregenQueueStore(pinnedDir)
            val modalParams = sampleModalParams("kestrel")
            val rec = FishPregenJobRecord(
                jobId = "modal_pg_restart_1",
                bookId = "book_r",
                bookTitle = "Restart Book",
                epubUri = "content://book/r",
                scopeLabel = "Ch. 1",
                voiceDisplay = "kestrel",
                modelId = "s2-pro",
                modelLabel = "Fish S2 Pro",
                isFreeTier = true,
                settingsSummary = modalParams.settingsSummary(),
                paramsSnapshot = FishPregenParamsSnapshot(modelId = "s2-pro"),
                status = FishPregenJobStatus.QUEUED,
                totalChunks = 2,
                confirmedUncachedChunks = 2,
                providerKey = TtsCacheProvider.MODAL.key,
                modalParams = modalParams
            )
            val payload = FishPregenJobPayload(
                jobId = rec.jobId,
                chunks = listOf(
                    FishPregenPayloadChunk("k1", "", 0, "ch0", "Ch 1", 0, 2, listOf("hello world")),
                    FishPregenPayloadChunk("k2", "", 0, "ch0", "Ch 1", 1, 2, listOf("second window"))
                )
            )
            assertTrue(store1.saveJobWithPayload(rec, payload))

            // Simulate fresh process start
            val store2 = FishPregenQueueStore(pinnedDir)
            val recovered = store2.recoverAfterProcessRestart(nowMs = 1_700_000_000_000L)
            val jobAfter = recovered.jobs.first { it.jobId == rec.jobId }
            assertEquals(FishPregenJobStatus.PAUSED, jobAfter.status)
            assertEquals(TtsCacheProvider.MODAL, jobAfter.provider)
            assertEquals("kestrel", jobAfter.modalParams?.voiceName)
            assertEquals(listOf("hello world"), store2.loadPayload(rec.jobId)?.chunks?.first()?.batchTexts)
        } finally {
            root.deleteRecursively()
        }
    }
}
