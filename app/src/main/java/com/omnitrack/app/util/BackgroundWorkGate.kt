package com.omnitrack.app.util

import kotlinx.coroutines.delay

/**
 * Lightweight coordination gate that lets background EPUB scanning and cover healing
 * politely pause while the user is actively reading or running a backup/restore.
 */
object BackgroundWorkGate {
    @Volatile
    var isReaderActive: Boolean = false

    @Volatile
    var isBackupActive: Boolean = false

    fun shouldPauseBackgroundWork(): Boolean = isReaderActive || isBackupActive

    suspend fun awaitClear(pollMs: Long = 400L) {
        while (shouldPauseBackgroundWork()) {
            delay(pollMs)
        }
    }
}
