package com.omnitrack.app.data.audiobook

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.omnitrack.app.MainActivity
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.data.preferences.PreferenceManager

/**
 * Foreground Media3 [MediaSessionService] providing lock-screen controls, notification playback,
 * Bluetooth metadata, and customizable earbud double/triple-tap mapping via [ForwardingPlayer].
 */
@OptIn(UnstableApi::class)
class AudiobookPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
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

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setId("omnitrack_audiobook_session")
            .setSessionActivity(openAppIntent)
            .build()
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
}
