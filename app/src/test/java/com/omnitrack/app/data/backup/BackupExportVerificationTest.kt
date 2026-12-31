package com.omnitrack.app.data.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupExportVerificationTest {

    private val settingsOnlyOptions = BackupModuleOptions(
        includeLibrary = false,
        includeSubEntries = false,
        includeSettings = true,
        includeCredentials = false,
        includeCustomArtwork = false,
        includeCachedCovers = false
    )

    @Test
    fun verifyExportedBackupWith_succeedsForValidFreshSettingsBackup() = runBlocking {
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = "fallback.omnibk",
            queryMeta = { ExportDocMeta("omnitrack_backup_2026-12-31_1906.omnibk", 167_600L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(
                    valid = true,
                    hasSettings = true,
                    createdAtEpochMs = now + 200L
                )
            },
            retryDelayMs = 0L
        )
        assertNull(result.errorMessage)
        assertEquals("omnitrack_backup_2026-12-31_1906.omnibk", result.displayName)
    }

    @Test
    fun verifyExportedBackupWith_retriesOnceWhenProviderBrieflyReportsZeroSize() = runBlocking {
        var queries = 0
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = null,
            queryMeta = {
                queries++
                if (queries == 1) ExportDocMeta("settings.omnibk", 0L)
                else ExportDocMeta("settings.omnibk", 164_000L)
            },
            inspectStream = { _, size ->
                assertEquals(164_000L, size)
                ExportInspectSummary(valid = true, hasSettings = true, createdAtEpochMs = now)
            },
            retryDelayMs = 0L
        )
        assertEquals(2, queries)
        assertNull(result.errorMessage)
        assertEquals("settings.omnibk", result.displayName)
    }

    @Test
    fun verifyExportedBackupWith_failsWhenStreamCannotBeReopened() = runBlocking {
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = 1_767_208_000_000L,
            fallbackName = "missing.omnibk",
            queryMeta = { null },
            inspectStream = { _, _ -> null },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("could not be reopened"))
    }

    @Test
    fun verifyExportedBackupWith_failsWhenArchiveInvalid() = runBlocking {
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = 1_767_208_000_000L,
            fallbackName = "corrupt.omnibk",
            queryMeta = { ExportDocMeta("corrupt.omnibk", 128L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(valid = false, errorMessage = "missing manifest.json")
            },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("missing manifest.json"))
    }

    @Test
    fun verifyExportedBackupWith_failsWhenDestinationHoldsStaleBackup() = runBlocking {
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = "old.omnibk",
            queryMeta = { ExportDocMeta("old.omnibk", 163_670L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(
                    valid = true,
                    hasSettings = true,
                    createdAtEpochMs = now - 60_000L
                )
            },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("older backup"))
    }

    @Test
    fun verifyExportedBackupWith_failsWhenSelectedModuleMissing() = runBlocking {
        val now = 1_767_208_000_000L
        val result = verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = now,
            fallbackName = "empty_settings.omnibk",
            queryMeta = { ExportDocMeta("empty_settings.omnibk", 4_096L) },
            inspectStream = { _, _ ->
                ExportInspectSummary(
                    valid = true,
                    hasSettings = false,
                    createdAtEpochMs = now
                )
            },
            retryDelayMs = 0L
        )
        assertNotNull(result.errorMessage)
        assertTrue(result.errorMessage!!.contains("missing selected settings"))
    }

    @Test(expected = CancellationException::class)
    fun verifyExportedBackupWith_propagatesCancellationException() = runBlocking {
        verifyExportedBackupWith(
            options = settingsOnlyOptions,
            exportStartedAtMs = 1_767_208_000_000L,
            fallbackName = "cancel.omnibk",
            queryMeta = { ExportDocMeta("cancel.omnibk", 1024L) },
            inspectStream = { _, _ -> throw CancellationException("cancelled") },
            retryDelayMs = 0L
        )
        Unit
    }
}
