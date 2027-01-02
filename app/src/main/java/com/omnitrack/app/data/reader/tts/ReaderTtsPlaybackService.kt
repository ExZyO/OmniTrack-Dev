package com.omnitrack.app.data.reader.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.omnitrack.app.MainActivity
import com.omnitrack.app.R
import com.omnitrack.app.data.preferences.ReaderThemeSettings
import com.omnitrack.app.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lightweight foreground service (`mediaPlayback`) that keeps live Read Aloud generation and
 * playback (Fish API, Modal, Edge-TTS, System TTS) alive when the user leaves OmniTrack or
 * locks the screen, and displays a live status notification with Pause/Resume and Stop controls.
 *
 * Never displays raw Fish voice IDs or secrets in notifications.
 */
class ReaderTtsPlaybackService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                activeController?.stop()
                stopForegroundSafely()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PLAY_PAUSE -> {
                activeController?.playOrPause()
                return START_NOT_STICKY
            }
            ACTION_DISMISS_SERVICE -> {
                stopForegroundSafely()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Read Aloud" }
                val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty().ifBlank { "Playing" }
                val isPlayingOrGenerating = intent?.getBooleanExtra(EXTRA_IS_ACTIVE_WORK, true) ?: true
                promoteForeground(title, subtitle, isPlayingOrGenerating)
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        stopForegroundSafely()
        super.onDestroy()
    }

    private fun promoteForeground(title: String, subtitle: String, isPlayingOrGenerating: Boolean) {
        ensureChannel(this)
        val notification = buildNotification(title, subtitle, isPlayingOrGenerating)
        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } catch (e: Throwable) {
            AppLogger.w(TAG, "startForeground failed: ${e.javaClass.simpleName}")
        }
    }

    private fun stopForegroundSafely() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        runCatching {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        }
    }

    private fun buildNotification(title: String, subtitle: String, isPlayingOrGenerating: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = Intent(this, ReaderTtsPlaybackService::class.java).apply {
            action = ACTION_TOGGLE_PLAY_PAUSE
        }
        val togglePi = PendingIntent.getService(
            this,
            1,
            toggleIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ReaderTtsPlaybackService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this,
            2,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleLabel = if (isPlayingOrGenerating) "Pause" else "Resume"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
            .setOngoing(isPlayingOrGenerating)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPi)
            .addAction(0, toggleLabel, togglePi)
            .addAction(0, "Stop", stopPi)
            .build()
    }

    companion object {
        private const val TAG = "ReaderTtsService"
        private const val CHANNEL_ID = "omnitrack_read_aloud_live"
        private const val NOTIFICATION_ID = 42081

        private const val ACTION_SYNC = "com.omnitrack.app.tts.LIVE_SYNC"
        private const val ACTION_TOGGLE_PLAY_PAUSE = "com.omnitrack.app.tts.LIVE_TOGGLE"
        private const val ACTION_STOP = "com.omnitrack.app.tts.LIVE_STOP"
        private const val ACTION_DISMISS_SERVICE = "com.omnitrack.app.tts.LIVE_DISMISS"

        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_SUBTITLE = "extra_subtitle"
        private const val EXTRA_IS_ACTIVE_WORK = "extra_is_active_work"

        @Volatile
        private var activeController: ReaderTtsController? = null
        @Volatile
        private var isRunning: Boolean = false

        fun bindController(controller: ReaderTtsController) {
            activeController = controller
        }

        fun unbindController(controller: ReaderTtsController) {
            if (activeController === controller) {
                activeController = null
            }
        }

        fun observeControllerState(
            scope: CoroutineScope,
            appContext: Context,
            uiState: StateFlow<ReaderTtsUiState>,
            playbackContextProvider: () -> TtsPlaybackContext?,
            settingsProvider: () -> ReaderThemeSettings
        ) {
            scope.launch {
                var lastKey = ""
                uiState.collect { st ->
                    if (!st.isActive) {
                        if (lastKey.isNotEmpty()) {
                            lastKey = ""
                            stopService(appContext)
                        }
                        return@collect
                    }
                    val ctx = playbackContextProvider()
                    val engine = settingsProvider().ttsEngine
                    val book = ctx?.bookTitle?.takeIf { it.isNotBlank() } ?: "Read Aloud"
                    val chap = ctx?.chapterTitle?.takeIf { it.isNotBlank() }
                    val engName = when (engine) {
                        "MODAL" -> "Modal"
                        "FISH_API" -> "Fish API"
                        "SYSTEM" -> "System TTS"
                        else -> "Edge-TTS"
                    }
                    val statusLabel = when {
                        !st.bufferingNote.isNullOrBlank() -> st.bufferingNote
                        st.isBuffering && engine == "FISH_API" -> "Generating with Fish API…"
                        st.isBuffering && engine == "MODAL" -> "Waking Modal GPU…"
                        st.isBuffering -> "Buffering ($engName)…"
                        !st.statusNote.isNullOrBlank() -> st.statusNote
                        st.isPlaying -> "Playing ($engName)"
                        else -> "Paused ($engName)"
                    }
                    val subtitle = if (chap != null) "$statusLabel · $chap" else statusLabel
                    val activeWork = st.isPlaying || st.isBuffering
                    val key = "$book|$subtitle|$activeWork"
                    if (key != lastKey) {
                        lastKey = key
                        syncNotification(appContext, "Read Aloud · $book", subtitle, activeWork)
                    }
                }
            }
        }

        fun evictCachedKeysAndRestart(
            scope: CoroutineScope,
            cacheManager: TtsCacheManager,
            engine: String,
            cacheKeys: List<String>,
            scopeTag: String,
            onReadyToRestart: () -> Unit
        ) {
            val provider = when (engine) {
                "FISH_API" -> TtsCacheProvider.FISH_API
                "MODAL" -> TtsCacheProvider.MODAL
                "EDGE" -> TtsCacheProvider.EDGE
                else -> null
            }
            scope.launch(Dispatchers.IO) {
                if (provider != null && cacheKeys.isNotEmpty()) {
                    val entryIds = cacheKeys.distinct().map { TtsCacheMetadataIndex.entryId(provider.key, it) }
                    runCatching { cacheManager.setPinned(entryIds, false) }
                    runCatching { cacheManager.deleteEntries(entryIds, respectPinned = false) }
                    when (provider) {
                        TtsCacheProvider.FISH_API -> runCatching { cacheManager.fishApiCache.deleteKeys(cacheKeys) }
                        TtsCacheProvider.MODAL -> runCatching { cacheManager.modalCache.deleteKeys(cacheKeys) }
                        TtsCacheProvider.EDGE -> runCatching { cacheManager.edgeCache.deleteKeys(cacheKeys) }
                    }
                    AppLogger.i("ReaderTTS", "[OBS] regenerate_$scopeTag evicted=${cacheKeys.size} engine=$engine")
                }
                withContext(Dispatchers.Main.immediate) { onReadyToRestart() }
            }
        }

        fun syncNotification(
            context: Context,
            title: String,
            subtitle: String,
            isPlayingOrGenerating: Boolean
        ) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, ReaderTtsPlaybackService::class.java).apply {
                action = ACTION_SYNC
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
                putExtra(EXTRA_IS_ACTIVE_WORK, isPlayingOrGenerating)
            }
            try {
                if (isRunning) {
                    appCtx.startService(intent)
                } else {
                    ContextCompat.startForegroundService(appCtx, intent)
                    isRunning = true
                }
            } catch (e: Throwable) {
                AppLogger.w(TAG, "syncNotification failed: ${e.javaClass.simpleName}")
            }
        }

        fun stopService(context: Context) {
            if (!isRunning) return
            isRunning = false
            val appCtx = context.applicationContext
            runCatching {
                val intent = Intent(appCtx, ReaderTtsPlaybackService::class.java).apply {
                    action = ACTION_DISMISS_SERVICE
                }
                appCtx.stopService(intent)
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Read Aloud Playback & Generation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps live Read Aloud audio generation and playback active in the background."
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }
}
