package com.omnitrack.app.util

import android.os.StrictMode
import coil3.EventListener
import coil3.decode.DataSource
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.omnitrack.app.BuildConfig

/**
 * Debug-only runtime health watchdog.
 *
 * Installs Android StrictMode (log-only, never crashing the UI) to flag accidental
 * main-thread disk/network reads and unclosed SQLite/Zip/stream handles, and wires
 * [DebugHealthTelemetry] into [AppLogger] and Coil's [EventListener.Factory].
 *
 * Completely no-op in Release builds (`BuildConfig.DEBUG == false`).
 */
object DebugHealthWatchdog {

    fun install() {
        if (!BuildConfig.DEBUG) return

        DebugHealthTelemetry.logCallback = { level, tag, message ->
            when (level) {
                "E" -> AppLogger.e(tag, message)
                "W" -> AppLogger.w(tag, message)
                "I" -> AppLogger.i(tag, message)
                else -> AppLogger.d(tag, message)
            }
        }
        DebugBreadcrumbLog.logCallback = { line ->
            AppLogger.d("Obs", line)
        }

        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )

        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedSqlLiteObjects()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .detectLeakedRegistrationObjects()
                .penaltyLog()
                .build()
        )

        AppLogger.i(
            "Health",
            "DebugHealthWatchdog active: StrictMode(log-only) + LeakCanary + Artwork/HTTP telemetry enabled"
        )
    }

    fun onAppBackgrounded() {
        if (!BuildConfig.DEBUG) return
        DebugHealthTelemetry.emitSummaryCheckpoint(reason = "app-background", minIntervalMs = 0L)
    }

    fun createCoilEventListenerFactory(): EventListener.Factory {
        return EventListener.Factory { _ ->
            object : EventListener() {
                private var startNs: Long = 0L

                override fun onStart(request: ImageRequest) {
                    startNs = System.nanoTime()
                }

                override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                    val elapsedMs = if (startNs > 0L) (System.nanoTime() - startNs) / 1_000_000L else 0L
                    val source = when (result.dataSource) {
                        DataSource.MEMORY_CACHE -> DebugHealthTelemetry.ArtworkSource.MEMORY_CACHE
                        DataSource.MEMORY -> DebugHealthTelemetry.ArtworkSource.MEMORY
                        DataSource.DISK -> DebugHealthTelemetry.ArtworkSource.DISK
                        DataSource.NETWORK -> DebugHealthTelemetry.ArtworkSource.NETWORK
                    }
                    DebugHealthTelemetry.recordArtworkLoad(
                        source = source,
                        url = request.data?.toString(),
                        durationMs = elapsedMs
                    )
                }

                override fun onError(request: ImageRequest, result: ErrorResult) {
                    val elapsedMs = if (startNs > 0L) (System.nanoTime() - startNs) / 1_000_000L else 0L
                    DebugHealthTelemetry.recordArtworkLoad(
                        source = DebugHealthTelemetry.ArtworkSource.ERROR,
                        url = request.data?.toString(),
                        durationMs = elapsedMs,
                        errorDetail = "${result.throwable.javaClass.simpleName}: ${result.throwable.message}"
                    )
                }
            }
        }
    }
}
