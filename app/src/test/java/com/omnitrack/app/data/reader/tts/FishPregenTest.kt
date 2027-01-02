package com.omnitrack.app.data.reader.tts

import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FishPregenTest {

    private fun fakeOgg(tag: String): ByteArray = "OggS_pregen_$tag".toByteArray(Charsets.UTF_8)

    private fun sampleParams(modelId: String = "s3-pro-free", referenceId: String = ""): FishRequestParams {
        val model = FishApiModelOption.fromIdOrNull(modelId)
            ?: error("Expected model $modelId in FishApiModelOption")
        return FishRequestParams(
            model = model,
            referenceId = referenceId,
            format = "opus",
            opusBitrate = 32_000,
            mp3Bitrate = 128,
            temperature = 0.7f,
            topP = 0.7f,
            chunkLength = 200,
            normalize = true,
            language = "auto",
            latency = "normal",
            maxNewTokens = 1024,
            repetitionPenalty = 1.2f,
            minChunkLength = 50,
            conditionOnPreviousChunks = true,
            earlyStopThreshold = 0.5f
        )
    }

    private fun samplePlannedChapters(
        chapterCount: Int = 1,
        chunksPerChapter: Int = 3,
        prefix: String = "Chapter"
    ): List<FishPregenPlannedChapterInput> = (0 until chapterCount).map { chIdx ->
        val chunks = (0 until chunksPerChapter).map { pIdx ->
            FishPlannedChunk(
                planIndex = pIdx,
                text = "$prefix ${chIdx + 1} paragraph ${pIdx + 1} has enough readable text for synthesis.",
                segmentIndices = listOf(pIdx),
                segmentCharWeights = listOf(72)
            )
        }
        FishPregenPlannedChapterInput(
            chapterIndex = chIdx,
            chapterId = "idx:$chIdx:ch${chIdx + 1}.xhtml",
            chapterTitle = "$prefix ${chIdx + 1}",
            chunks = chunks
        )
    }

    private fun healthyDeviceState(
        isOnline: Boolean = true,
        isUnmetered: Boolean = true,
        isCharging: Boolean = true
    ): FishPregenDeviceState = FishPregenDeviceState(
        isOnline = isOnline,
        isUnmetered = isUnmetered,
        isCharging = isCharging,
        isLowBattery = false,
        isPowerSaveMode = false,
        availableStorageBytes = 500L * 1024L * 1024L
    )

    private class FakeServiceBridge(
        var allowBackgroundStart: Boolean = true
    ) : FishPregenServiceBridge {
        val starts = AtomicInteger(0)
        val completed = CopyOnWriteArrayList<FishPregenJobRecord>()
        val failedOrPaused = CopyOnWriteArrayList<Pair<FishPregenJobRecord, String>>()
        val clearedNotifications = CopyOnWriteArrayList<String>()
        val idleCalls = AtomicInteger(0)
        @Volatile
        private var _constraintMonitoringActive = false
        val constraintMonitoringActive: Boolean
            get() = _constraintMonitoringActive

        override fun requestStartOrSync(): Boolean {
            starts.incrementAndGet()
            return allowBackgroundStart
        }
        override fun onOngoingProgressChanged(job: FishPregenJobRecord, queuedCount: Int) {}
        override fun onJobCompleted(job: FishPregenJobRecord) { completed.add(job) }
        override fun onJobPausedOrFailed(job: FishPregenJobRecord, title: String, message: String, allowResumeAction: Boolean) {
            failedOrPaused.add(job to message)
        }
        override fun clearJobNotification(jobId: String) { clearedNotifications.add(jobId) }
        override fun setConstraintMonitoringActive(active: Boolean) { _constraintMonitoringActive = active }
        override fun onQueueIdle() { idleCalls.incrementAndGet() }
    }

    private suspend fun waitUntil(
        timeoutMs: Long = 30_000L,
        describe: () -> String = { "" },
        predicate: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(15L)
        }
        val extra = describe()
        assertTrue(if (extra.isBlank()) "Timed out waiting for condition" else "Timed out waiting for condition ($extra)", predicate())
    }

    @Test
    fun exhaustivePricingMatchesAllModelsAndSanitizesVoiceId() {
        val rawHexId = "7f92f8afb8ec43bf81429cc1c9199cb1"
        assertEquals("Custom Voice", FishPregenEstimator.sanitizeVoiceDisplay(rawHexId, rawHexId))
        assertEquals("Custom Voice", FishPregenEstimator.sanitizeVoiceDisplay("", rawHexId))
        assertEquals("Default Voice", FishPregenEstimator.sanitizeVoiceDisplay("", ""))
        assertEquals("Narrator Alpha", FishPregenEstimator.sanitizeVoiceDisplay("Narrator Alpha", rawHexId))

        val tenThousandBytes = "a".repeat(10_000) // 0.01M UTF-8 bytes
        val singleChapter = listOf(
            FishPregenPlannedChapterInput(
                chapterIndex = 0,
                chapterId = "idx:0:ch1.xhtml",
                chapterTitle = "Chapter 1",
                chunks = listOf(FishPlannedChunk(0, tenThousandBytes, listOf(0), listOf(10_000)))
            )
        )

        val expectedByModelId = mapOf(
            "s3-pro-free" to (0.0 to 0.0),
            "s3-pro" to (15.0 to 0.15),
            "s2.1-pro" to (15.0 to 0.15),
            "s2-pro" to (15.0 to 0.15),
            "drama-3" to (50.0 to 0.50)
        )

        for ((modelId, pair) in expectedByModelId) {
            val (expectedRate, expectedCost) = pair
            val params = sampleParams(modelId = modelId, referenceId = rawHexId)
            assertEquals("Rate mismatch for $modelId", expectedRate, FishPregenEstimator.usdPerMillionUtf8Bytes(params.model), 0.0001)
            val plan = FishPregenEstimator.prepareAndEstimate(
                "media:1", "Book", "content://1", 1L, "Ch. 1", rawHexId, params, singleChapter
            ) { _, _ -> false }
            assertEquals("Custom Voice", plan.voiceDisplay)
            assertEquals("Cost mismatch for $modelId", expectedCost, plan.estimate.estimatedCostUsd, 0.0001)
        }
    }

    @Test
    fun duplicateIdenticalChunksAreNotDoubleCountedAndReach100PercentCompletion() = runBlocking {
        val cacheRoot = Files.createTempDirectory("fish_pregen_dup_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("fish_pregen_dup_pinned").toFile()
        try {
            val cacheMgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val params = sampleParams(modelId = "drama-3")
            val repeatedText = "a".repeat(2_000) // 2,000 UTF-8 bytes
            val uniqueText = "b".repeat(2_000)   // 2,000 UTF-8 bytes
            val chapters = listOf(
                FishPregenPlannedChapterInput(
                    chapterIndex = 0,
                    chapterId = "idx:0:ch1.xhtml",
                    chapterTitle = "Chapter 1",
                    chunks = listOf(
                        FishPlannedChunk(0, repeatedText, listOf(0), listOf(2_000)),
                        FishPlannedChunk(1, repeatedText, listOf(1), listOf(2_000))
                    )
                ),
                FishPregenPlannedChapterInput(
                    chapterIndex = 1,
                    chapterId = "idx:1:ch2.xhtml",
                    chapterTitle = "Chapter 2",
                    chunks = listOf(
                        FishPlannedChunk(0, repeatedText, listOf(0), listOf(2_000)),
                        FishPlannedChunk(1, uniqueText, listOf(1), listOf(2_000))
                    )
                )
            )

            val plan = FishPregenEstimator.prepareAndEstimate(
                "media:dup", "Duplicate Book", "content://dup", 10L, "Ch. 1–2", "Voice", params, chapters
            ) { _, _ -> false }

            // 2 unique chunks (4,000 UTF-8 bytes -> $0.20 on drama-3 @ $50/M), NOT 4 ($0.40)
            assertEquals(2, plan.estimate.totalChunks)
            assertEquals(2, plan.estimate.uncachedChunks)
            assertEquals(4_000L, plan.estimate.uncachedUtf8Bytes)
            assertEquals(0.20, plan.estimate.estimatedCostUsd, 0.0001)

            val synthCount = AtomicInteger(0)
            val fetcher = FishApiChunkFetcher(
                cacheManager = cacheMgr,
                gate = FishAdaptiveConcurrencyGate(initialLimit = 2, hardCap = 2, delayFn = {}),
                synthesizeFn = { _, text, _ ->
                    synthCount.incrementAndGet()
                    FishSynthesisResponse(fakeOgg(text.take(8)), 5, 1)
                },
                decodeDurationMsFn = { _, _ -> 2_000L }
            )
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedRoot, fsyncEnabled = false),
                cacheManager = cacheMgr,
                chunkFetcher = fetcher,
                apiKeyProvider = { "valid_test_api_key_1234567890" },
                deviceStateProvider = { healthyDeviceState() },
                notificationsEnabledProvider = { true },
                serviceBridge = FakeServiceBridge(),
                ioDispatcher = Dispatchers.IO
            )

            val job = coordinator.enqueueJob(plan, FishPregenOptions(pinCompletedAudio = true), confirmedUncachedChunks = 2).getOrThrow()
            waitUntil(describe = {
                val cur = coordinator.uiState.value.jobs.firstOrNull()
                "status=${cur?.status}, completed=${cur?.completedChunks}/${cur?.totalChunks}, detail=${cur?.statusDetail}, err=${cur?.errorMessage}"
            }) { coordinator.uiState.value.jobs.first().status == FishPregenJobStatus.COMPLETED }

            val done = coordinator.uiState.value.jobs.first { it.jobId == job.jobId }
            assertEquals(100, done.progressPercent)
            assertEquals(done.totalChunks, done.completedChunks)
            assertEquals("Each unique chunk must be synthesized strictly once", 2, synthCount.get())
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
        }
    }

    @Test
    fun queueStoreRestoresFromBackupWithoutOverwritingBakPausesQueuedAndRollsBackOnPersistFailure() {
        val dir = Files.createTempDirectory("fish_pregen_store").toFile()
        try {
            val store1 = FishPregenQueueStore(dir)
            val params = sampleParams()
            val plan = FishPregenEstimator.prepareAndEstimate(
                "media:2", "Persistence Test", "content://book/2", 2L, "Ch. 1", "Voice One",
                params, samplePlannedChapters(1, 2)
            ) { _, _ -> false }
            val job1 = FishPregenJobRecord(
                jobId = "job_running",
                bookId = plan.bookId,
                bookTitle = plan.bookTitle,
                epubUri = plan.epubUri,
                mediaId = 2L,
                scopeLabel = plan.scopeLabel,
                voiceDisplay = plan.voiceDisplay,
                modelId = params.model.id,
                modelLabel = params.model.label,
                isFreeTier = true,
                settingsSummary = "OPUS 32k",
                paramsSnapshot = FishPregenParamsSnapshot.fromParams(params),
                status = FishPregenJobStatus.RUNNING,
                totalChunks = 2,
                completedChunks = 1,
                confirmedUncachedChunks = 2
            )
            val job2 = job1.copy(jobId = "job_queued", status = FishPregenJobStatus.QUEUED, completedChunks = 0)
            assertTrue(store1.saveJobWithPayload(job1, FishPregenJobPayload("job_running", plan.payloadChunks)))
            assertTrue(store1.saveJobWithPayload(job2, FishPregenJobPayload("job_queued", plan.payloadChunks)))
            // Another write ensures .bak contains both jobs
            assertNotNull(store1.updateJob("job_running") { it.copy(completedChunks = 2) })

            // Corrupt primary file; fresh store must restore from .bak WITHOUT overwriting .bak with corrupt data
            val primaryFile = File(dir, FishPregenQueueStore.QUEUE_FILE_NAME)
            val bakFile = File(dir, "${FishPregenQueueStore.QUEUE_FILE_NAME}.bak")
            val bakBefore = bakFile.readText(Charsets.UTF_8)
            primaryFile.writeText("{corrupted-half-write")

            val store2 = FishPregenQueueStore(dir)
            val recovered = store2.recoverAfterProcessRestart(nowMs = 99_000L)
            assertEquals(2, recovered.jobs.size)
            assertTrue("Both RUNNING and QUEUED jobs must recover as PAUSED", recovered.jobs.all { it.status == FishPregenJobStatus.PAUSED })
            assertTrue("Backup file must remain valid JSON", bakFile.readText(Charsets.UTF_8).contains("job_running"))
            assertFalse("Backup file must not be overwritten with corrupt primary", bakFile.readText(Charsets.UTF_8).contains("corrupted-half-write"))
            assertTrue(bakBefore.isNotEmpty())

            // Simulate persist failure by placing a directory at queueTmpFile -> rollback & keep payload!
            val tmpBlocker = File(dir, "${FishPregenQueueStore.QUEUE_FILE_NAME}.tmp")
            assertTrue(tmpBlocker.mkdir())
            val failedTerminal = store2.updateJob("job_running") { it.copy(status = FishPregenJobStatus.COMPLETED) }
            assertNull("Update must return null when persist fails", failedTerminal)
            assertEquals(FishPregenJobStatus.PAUSED, store2.loadSnapshot().jobs.first { it.jobId == "job_running" }.status)
            assertNotNull("Payload must NOT be deleted when terminal persist failed", store2.loadPayload("job_running"))

            // Remove blocker -> terminal persist succeeds and deletes payload
            assertTrue(tmpBlocker.delete())
            assertNotNull(store2.updateJob("job_running") { it.copy(status = FishPregenJobStatus.COMPLETED) })
            assertNull("Payload must be deleted after successful COMPLETED persist", store2.loadPayload("job_running"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun manualPauseAndFgsTimeoutHaltQueueAndDoNotStartNextQueuedJob() = runBlocking {
        val cacheRoot = Files.createTempDirectory("fish_pregen_halt_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("fish_pregen_halt_pinned").toFile()
        try {
            val cacheMgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val params = sampleParams()
            val job1Entered = CompletableDeferred<Unit>()
            val releaseJob1 = CompletableDeferred<Unit>()
            val job2Started = AtomicInteger(0)

            val fetcher = FishApiChunkFetcher(
                cacheManager = cacheMgr,
                gate = FishAdaptiveConcurrencyGate(initialLimit = 1, hardCap = 1, delayFn = {}),
                synthesizeFn = { _, text, _ ->
                    if (text.startsWith("BookOne")) {
                        job1Entered.complete(Unit)
                        releaseJob1.await()
                    }
                    if (text.startsWith("BookTwo")) {
                        job2Started.incrementAndGet()
                    }
                    FishSynthesisResponse(fakeOgg(text.take(10)), 5, 1)
                },
                decodeDurationMsFn = { _, _ -> 1_500L }
            )
            val bridge = FakeServiceBridge()
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedRoot, fsyncEnabled = false),
                cacheManager = cacheMgr,
                chunkFetcher = fetcher,
                apiKeyProvider = { "valid_test_api_key_1234567890" },
                deviceStateProvider = { healthyDeviceState() },
                notificationsEnabledProvider = { true },
                serviceBridge = bridge,
                ioDispatcher = Dispatchers.IO
            )

            val plan1 = FishPregenEstimator.prepareAndEstimate(
                "media:1", "Book 1", "content://1", 1L, "Ch. 1", "V", params,
                samplePlannedChapters(1, 2, prefix = "BookOne")
            ) { _, _ -> false }
            val plan2 = FishPregenEstimator.prepareAndEstimate(
                "media:2", "Book 2", "content://2", 2L, "Ch. 1", "V", params,
                samplePlannedChapters(1, 2, prefix = "BookTwo")
            ) { _, _ -> false }

            val j1 = coordinator.enqueueJob(plan1, FishPregenOptions(), confirmedUncachedChunks = 2).getOrThrow()
            val j2 = coordinator.enqueueJob(plan2, FishPregenOptions(), confirmedUncachedChunks = 2).getOrThrow()
            job1Entered.await()

            // Manual pause on active j1 must halt the queue -> j2 MUST NOT start, FGS must stop
            coordinator.pauseJob(j1.jobId)
            releaseJob1.complete(Unit)
            waitUntil { coordinator.uiState.value.jobs.first { it.jobId == j1.jobId }.status == FishPregenJobStatus.PAUSED }
            delay(80L)

            assertEquals("Queued j2 must NOT start after manual pause", 0, job2Started.get())
            assertTrue(coordinator.uiState.value.queueHalted)
            assertFalse("Halted queue must stop FGS", coordinator.uiState.value.needsForegroundService)

            // Also verify handleServiceTimeout() pauses both active and QUEUED jobs
            coordinator.handleServiceTimeout()
            assertEquals(FishPregenJobStatus.PAUSED, coordinator.uiState.value.jobs.first { it.jobId == j2.jobId }.status)
            assertFalse(coordinator.uiState.value.needsForegroundService)
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
        }
    }

    @Test
    fun allCachedJobPinsAndCompletesOfflineWithoutValidApiKey() = runBlocking {
        val cacheRoot = Files.createTempDirectory("fish_pregen_offline_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("fish_pregen_offline_pinned").toFile()
        try {
            val cacheMgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val params = sampleParams(modelId = "s3-pro")
            val chapters = samplePlannedChapters(1, 2)
            for (ch in chapters[0].chunks) {
                val key = TtsFishApiDiskCache.buildChunkCacheKey(params, listOf(ch.text))
                cacheMgr.fishApiCache.put(key, FishCachedChunk("opus", 1_800L, fakeOgg(key.take(6))), pinned = false)
                cacheMgr.index.recordWrite(
                    TtsCacheProvider.FISH_API, key, null, "Voice", params.model.id, "fp", "OPUS 32k",
                    100L, 1_800L, ch.planIndex, 2
                )
            }

            val synthCalls = AtomicInteger(0)
            val fetcher = FishApiChunkFetcher(
                cacheManager = cacheMgr,
                synthesizeFn = { _, _, _ ->
                    synthCalls.incrementAndGet()
                    error("Network must never be called for all-cached job")
                },
                decodeDurationMsFn = { _, _ -> 1_800L }
            )
            val bridge = FakeServiceBridge()
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedRoot, fsyncEnabled = false),
                cacheManager = cacheMgr,
                chunkFetcher = fetcher,
                apiKeyProvider = { "" },
                deviceStateProvider = { healthyDeviceState(isOnline = false, isUnmetered = false, isCharging = false) },
                notificationsEnabledProvider = { true },
                serviceBridge = bridge,
                ioDispatcher = Dispatchers.IO
            )

            val plan = FishPregenEstimator.prepareAndEstimate(
                "media:off", "Offline Book", "content://off", 5L, "Ch. 1", "Voice", params, chapters
            ) { k, fmt -> fetcher.peekDiskMeta(k, fmt) != null }
            assertTrue(plan.estimate.allAlreadyCached)
            assertEquals(0, plan.estimate.uncachedChunks)

            coordinator.enqueueJob(plan, FishPregenOptions(wifiOnly = true, chargingOnly = true, pinCompletedAudio = true), confirmedUncachedChunks = 0).getOrThrow()
            waitUntil { coordinator.uiState.value.jobs.first().status == FishPregenJobStatus.COMPLETED }

            assertEquals(0, synthCalls.get())
            for (c in plan.payloadChunks) {
                assertTrue(cacheMgr.fishApiCache.isStoredInPinnedDir(c.cacheKey))
            }
            assertTrue(bridge.idleCalls.get() >= 1)
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
        }
    }

    @Test
    fun waitingWifiStopsFgsAndAutoResumesWhenWifiReturns() = runBlocking {
        val cacheRoot = Files.createTempDirectory("fish_pregen_fgs_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("fish_pregen_fgs_pinned").toFile()
        try {
            val cacheMgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val params = sampleParams()
            val chapters = samplePlannedChapters(1, 2)
            val deviceState = AtomicReference(healthyDeviceState(isOnline = true, isUnmetered = false))
            val bridge = FakeServiceBridge()
            val fetcher = FishApiChunkFetcher(
                cacheManager = cacheMgr,
                synthesizeFn = { _, text, _ -> FishSynthesisResponse(fakeOgg(text.take(6)), 5, 1) },
                decodeDurationMsFn = { _, _ -> 1_500L }
            )
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedRoot, fsyncEnabled = false),
                cacheManager = cacheMgr,
                chunkFetcher = fetcher,
                apiKeyProvider = { "valid_test_api_key_1234567890" },
                deviceStateProvider = { deviceState.get() },
                notificationsEnabledProvider = { true },
                serviceBridge = bridge,
                ioDispatcher = Dispatchers.IO
            )
            val plan = FishPregenEstimator.prepareAndEstimate(
                "media:wifi", "WiFi Book", "content://wifi", 6L, "Ch. 1", "Voice", params, chapters
            ) { _, _ -> false }

            coordinator.enqueueJob(plan, FishPregenOptions(wifiOnly = true), confirmedUncachedChunks = 2).getOrThrow()
            waitUntil {
                coordinator.uiState.value.jobs.first().status == FishPregenJobStatus.WAITING_WIFI &&
                    bridge.idleCalls.get() >= 1
            }

            assertFalse(coordinator.uiState.value.needsForegroundService)
            assertTrue(bridge.constraintMonitoringActive)
            assertTrue(bridge.idleCalls.get() >= 1)

            deviceState.set(healthyDeviceState(isOnline = true, isUnmetered = true))
            coordinator.onDeviceConstraintsChanged()
            waitUntil { coordinator.uiState.value.jobs.first().status == FishPregenJobStatus.COMPLETED }
            assertFalse(bridge.constraintMonitoringActive)
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
        }
    }

    @Test
    fun resumeAfterProcessDeathSkipsAlreadyCachedChunksWithoutRePaying() = runBlocking {
        val cacheRoot = Files.createTempDirectory("fish_pregen_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("fish_pregen_pinned").toFile()
        try {
            val cacheMgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val params = sampleParams(modelId = "s3-pro")
            val chapters = samplePlannedChapters(1, 3)
            val key0 = TtsFishApiDiskCache.buildChunkCacheKey(params, listOf(chapters[0].chunks[0].text))

            cacheMgr.fishApiCache.put(key0, FishCachedChunk("opus", 2_000L, fakeOgg("0")), pinned = false)
            cacheMgr.index.recordWrite(
                TtsCacheProvider.FISH_API, key0, null, "Voice A", params.model.id, "fp", "OPUS 32k",
                100L, 2_000L, 0, 3
            )

            val synthCalls = CopyOnWriteArrayList<String>()
            val failOnceOnChunk2 = AtomicInteger(0)
            val fetcher = FishApiChunkFetcher(
                cacheManager = cacheMgr,
                gate = FishAdaptiveConcurrencyGate(initialLimit = 1, hardCap = 1, delayFn = {}),
                synthesizeFn = { _, text, _ ->
                    synthCalls.add(text)
                    if (text.contains("paragraph 3") && failOnceOnChunk2.getAndIncrement() == 0) {
                        throw FishApiException("Server 500 error", httpCode = 500)
                    }
                    FishSynthesisResponse(fakeOgg(text.hashCode().toString()), 5, 1)
                },
                decodeDurationMsFn = { _, _ -> 2_500L }
            )
            val bridge = FakeServiceBridge()
            val coordinator = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedRoot, fsyncEnabled = false),
                cacheManager = cacheMgr,
                chunkFetcher = fetcher,
                apiKeyProvider = { "valid_test_api_key_1234567890" },
                deviceStateProvider = { healthyDeviceState() },
                notificationsEnabledProvider = { true },
                serviceBridge = bridge,
                ioDispatcher = Dispatchers.IO
            )

            val plan = FishPregenEstimator.prepareAndEstimate(
                "media:3", "Resume Test", "content://book/3", 3L, "Ch. 1", "Voice A", params, chapters
            ) { k, fmt -> fetcher.peekDiskMeta(k, fmt) != null }
            assertEquals(1, plan.estimate.cachedChunks)
            assertEquals(2, plan.estimate.uncachedChunks)
            assertTrue(coordinator.enqueueJob(plan, FishPregenOptions(pinCompletedAudio = true), confirmedUncachedChunks = 1).isFailure)

            val job = coordinator.enqueueJob(plan, FishPregenOptions(pinCompletedAudio = true), confirmedUncachedChunks = 2).getOrThrow()
            waitUntil { coordinator.uiState.value.jobs.first().status == FishPregenJobStatus.FAILED }
            assertEquals(2, synthCalls.size)

            val coordinator2 = FishPregenCoordinator(
                queueStore = FishPregenQueueStore(pinnedRoot, fsyncEnabled = false),
                cacheManager = cacheMgr,
                chunkFetcher = fetcher,
                apiKeyProvider = { "valid_test_api_key_1234567890" },
                deviceStateProvider = { healthyDeviceState() },
                notificationsEnabledProvider = { true },
                serviceBridge = bridge,
                ioDispatcher = Dispatchers.IO
            )
            coordinator2.resumeJob(job.jobId)
            waitUntil { coordinator2.uiState.value.jobs.first().status == FishPregenJobStatus.COMPLETED }

            assertEquals(3, synthCalls.size)
            for (c in plan.payloadChunks) {
                assertTrue(cacheMgr.fishApiCache.isStoredInPinnedDir(c.cacheKey))
            }
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
        }
    }

    @Test
    fun livePlayheadArrivingBeforePregenReachesGateStillElevatesPriorityAndSurvivesCancel() = runBlocking {
        val cacheRoot = Files.createTempDirectory("fish_pregen_prio_cache").toFile()
        val pinnedRoot = Files.createTempDirectory("fish_pregen_prio_pinned").toFile()
        try {
            val cacheMgr = TtsCacheManager(cacheRootDir = cacheRoot, pinnedRootDir = pinnedRoot)
            val gate = FishAdaptiveConcurrencyGate(initialLimit = 1, hardCap = 1, delayFn = {})
            val params = sampleParams()
            val keyHolder = TtsFishApiDiskCache.buildChunkCacheKey(params, listOf("holder"))
            val keyOtherPregen = TtsFishApiDiskCache.buildChunkCacheKey(params, listOf("other_pregen"))
            val keyTarget = TtsFishApiDiskCache.buildChunkCacheKey(params, listOf("target_chunk"))

            val order = CopyOnWriteArrayList<String>()
            val holderEntered = CompletableDeferred<Unit>()
            val releaseHolder = CompletableDeferred<Unit>()
            val targetPausedBeforeGate = CompletableDeferred<Unit>()
            val releaseTargetToGate = CompletableDeferred<Unit>()
            val sharedTargetEntered = CompletableDeferred<Unit>()
            val releaseSharedTarget = CompletableDeferred<Unit>()
            val synthCountForTarget = AtomicInteger(0)

            val fetcher = FishApiChunkFetcher(
                cacheManager = cacheMgr,
                gate = gate,
                synthesizeFn = { _, text, _ ->
                    order.add(text)
                    when (text) {
                        "holder" -> {
                            holderEntered.complete(Unit)
                            releaseHolder.await()
                        }
                        "target_chunk" -> {
                            synthCountForTarget.incrementAndGet()
                            sharedTargetEntered.complete(Unit)
                            releaseSharedTarget.await()
                        }
                    }
                    FishSynthesisResponse(fakeOgg(text), 5, 1)
                },
                decodeDurationMsFn = { _, _ -> 1_500L },
                beforeGateAcquireHook = { key ->
                    if (key == keyTarget) {
                        targetPausedBeforeGate.complete(Unit)
                        releaseTargetToGate.await()
                    }
                }
            )

            val holderJob = launch(Dispatchers.Default) {
                fetcher.fetchOrLoadChunk(keyHolder, "holder", "valid_key_1234567890", params, null, "V", 0, 3, FishFetchPriority.PREGEN)
            }
            holderEntered.await()

            val otherPregenJob = launch(Dispatchers.Default) {
                fetcher.fetchOrLoadChunk(keyOtherPregen, "other_pregen", "valid_key_1234567890", params, null, "V", 1, 3, FishFetchPriority.PREGEN)
            }
            delay(25L)

            val pregenTargetJob = launch(Dispatchers.Default) {
                try {
                    fetcher.fetchOrLoadChunk(keyTarget, "target_chunk", "valid_key_1234567890", params, null, "V", 2, 3, FishFetchPriority.PREGEN)
                } catch (_: CancellationException) {
                }
            }
            targetPausedBeforeGate.await()

            val livePlayheadJob = async(Dispatchers.Default) {
                fetcher.fetchOrLoadChunk(keyTarget, "target_chunk", "valid_key_1234567890", params, null, "V", 2, 3, FishFetchPriority.LIVE_PLAYHEAD)
            }
            delay(25L)

            releaseTargetToGate.complete(Unit)
            delay(25L)

            releaseHolder.complete(Unit)
            sharedTargetEntered.await()

            pregenTargetJob.cancel()
            delay(25L)
            releaseSharedTarget.complete(Unit)

            assertNotNull(livePlayheadJob.await())
            holderJob.join()
            otherPregenJob.join()

            assertEquals("target_chunk must be synthesized strictly once", 1, synthCountForTarget.get())
            assertEquals(listOf("holder", "target_chunk", "other_pregen"), order)
        } finally {
            cacheRoot.deleteRecursively()
            pinnedRoot.deleteRecursively()
        }
    }
}
