package com.omnitrack.app.data.audiobook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.omnitrack.app.MainActivity
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.R
import com.omnitrack.app.data.preferences.PreferenceManager
import com.omnitrack.app.util.AppLogger

/**
 * Foreground Media3 [MediaSessionService] providing lock-screen controls, notification playback,
 * Bluetooth metadata, and customizable earbud double/triple-tap mapping via [ForwardingPlayer].
 *
 * Immediately enters foreground mode with [ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK]
 * using the same notification ID & channel as [DefaultMediaNotificationProvider], preventing
 * `ForegroundServiceDidNotStartInTimeException` on Android 12–17 (SDK 31–37+).
 */
@OptIn(UnstableApi::class)
class AudiobookPlaybackService : MediaSessionService() {

    companion object {
        const val CHANNEL_ID = "omnitrack_audiobook_playback"
        const val NOTIFICATION_ID = 1001
    }

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(NOTIFICATION_ID)
            .setChannelId(CHANNEL_ID)
            .build()
        notificationProvider.setSmallIcon(R.mipmap.ic_launcher)
        setMediaNotificationProvider(notificationProvider)

        val app = applicationContext as OmniTrackApplication
        val controller = app.audiobookController
        val basePlayer = controller.ensurePlayer()

        val forwardingPlayer = object : ForwardingPlayer(basePlayer) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .add(COMMAND_SEEK_BACK)
                    .add(COMMAND_SEEK_FORWARD)
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    COMMAND_SEEK_BACK,
                    COMMAND_SEEK_FORWARD,
                    COMMAND_SEEK_TO_NEXT,
                    COMMAND_SEEK_TO_PREVIOUS,
                    COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun seekBack() {
                controller.skipBack()
            }

            override fun seekForward() {
                controller.skipForward()
            }

            override fun seekToNext() {
                controller.handleEarbudAction(PreferenceManager.cachedAudiobookSettings.earbudDoubleTapAction)
            }

            override fun seekToNextMediaItem() {
                controller.handleEarbudAction(PreferenceManager.cachedAudiobookSettings.earbudDoubleTapAction)
            }

            override fun seekToPrevious() {
                controller.handleEarbudAction(PreferenceManager.cachedAudiobookSettings.earbudTripleTapAction)
            }

            override fun seekToPreviousMediaItem() {
                controller.handleEarbudAction(PreferenceManager.cachedAudiobookSettings.earbudTripleTapAction)
            }

            override fun play() {
                controller.play()
            }

            override fun pause() {
                controller.pause()
            }
        }

        val openAppIntent = createOpenAppPendingIntent()
        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setId("omnitrack_audiobook_session")
            .setSessionActivity(openAppIntent)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Satisfy Android's strict foreground-service contract synchronously on every start so
        // MediaSessionService never misses the 5-second FGS timeout window before Media3 updates.
        promoteForegroundImmediately()
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun promoteForegroundImmediately() {
        runCatching {
            ensureNotificationChannel()
            val app = applicationContext as? OmniTrackApplication
            val ui = app?.audiobookController?.uiState?.value
            val title = ui?.title?.takeIf { it.isNotBlank() } ?: "Audiobook"
            val subtitle = ui?.currentChapter?.title?.takeIf { it.isNotBlank() } ?: "Playing audiobook"
            val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setContentIntent(createOpenAppPendingIntent())
                .setOngoing(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .build()
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        }.onFailure { err ->
            AppLogger.w("AudiobookService", "Foreground promotion skipped: ${err.message}")
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Audiobook Playback",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Media controls while playing audiobooks"
                    setShowBadge(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun createOpenAppPendingIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
