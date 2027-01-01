package com.omnitrack.app.data.reader.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.omnitrack.app.MainActivity

/**
 * Builds and posts ongoing progress, completion, paused, and failure notifications for Fish pre-generation.
 *
 * - Never displays raw Fish voice IDs (uses sanitized `job.voiceDisplay` only).
 * - Uses `PendingIntent.getForegroundService` on API 26+ so tapping Resume/Retry/Cancel works
 *   even after `FishPregenService` has stopped to preserve Android 15's 6h `dataSync` quota.
 * - Handles `POST_NOTIFICATIONS` denial safely without SecurityException.
 */
internal object FishPregenNotifications {

    const val CHANNEL_PROGRESS = "omnitrack_fish_pregen_progress"
    const val CHANNEL_EVENTS = "omnitrack_fish_pregen_events"

    const val NOTIFICATION_ID_PROGRESS = 4401
    private const val NOTIFICATION_ID_RESULT_BASE = 4420

    const val EXTRA_OPEN_TTS_CACHE_MANAGER = "omnitrack_open_tts_cache_manager"
    const val EXTRA_PREGEN_BOOK_URI = "omnitrack_pregen_book_uri"
    const val EXTRA_PREGEN_MEDIA_ID = "omnitrack_pregen_media_id"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_PROGRESS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_PROGRESS,
                    "Read Aloud Pre-generation",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Ongoing progress while generating Read Aloud audio in the background."
                    setShowBadge(false)
                }
            )
        }
        if (nm.getNotificationChannel(CHANNEL_EVENTS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_EVENTS,
                    "Read Aloud Pre-generation Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Completion, pause, and error alerts for background Read Aloud generation."
                }
            )
        }
    }

    fun buildOngoingNotification(
        context: Context,
        job: FishPregenJobRecord?,
        queuedCount: Int
    ): Notification {
        ensureChannels(context)
        val openIntent = buildOpenAppPendingIntent(context, job)
        val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(job?.status?.isActiveExecution == true || job?.status == FishPregenJobStatus.QUEUED)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)

        if (job == null) {
            return builder
                .setContentTitle("Preparing Read Aloud generation\u2026")
                .setProgress(0, 0, true)
                .build()
        }

        val safeVoice = FishPregenEstimator.sanitizeVoiceDisplay(job.voiceDisplay, job.paramsSnapshot.referenceId)
        val chapterLabel = job.currentChapterTitle.ifBlank { job.scopeLabel }
        val pct = job.progressPercent
        val queueSuffix = if (queuedCount > 1) " · +${queuedCount - 1} queued" else ""
        val titlePrefix = if (job.status == FishPregenJobStatus.PAUSING) "Pausing" else "Generating"
        val subtitle = "$chapterLabel · $safeVoice · ${job.completedChunks}/${job.totalChunks} ${job.unitLabel} ($pct%)$queueSuffix"

        builder
            .setContentTitle("$titlePrefix · ${job.bookTitle}")
            .setContentText(subtitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(subtitle))
            .setProgress(
                job.totalChunks.coerceAtLeast(1),
                job.completedChunks.coerceIn(0, job.totalChunks.coerceAtLeast(1)),
                job.totalChunks <= 0
            )

        if (job.status == FishPregenJobStatus.RUNNING || job.status == FishPregenJobStatus.QUEUED) {
            builder.addAction(
                android.R.drawable.ic_media_pause,
                "Pause",
                serviceActionIntent(context, FishPregenService.ACTION_PAUSE, job.jobId, 1)
            )
        }
        builder.addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Cancel",
            serviceActionIntent(context, FishPregenService.ACTION_CANCEL, job.jobId, 3)
        )
        return builder.build()
    }

    fun postCompletionNotification(context: Context, job: FishPregenJobRecord) {
        if (!FishPregenBatteryHelper.areNotificationsAllowed(context)) return
        ensureChannels(context)
        val safeVoice = FishPregenEstimator.sanitizeVoiceDisplay(job.voiceDisplay, job.paramsSnapshot.referenceId)
        val pinnedLabel = if (job.options.pinCompletedAudio) "Pinned for offline playback" else "Cached for playback"
        val text = "${job.scopeLabel} · $safeVoice · ${job.totalChunks} ${job.unitLabel} · $pinnedLabel"
        val notif = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("${job.engineLabel} ready · ${job.bookTitle}")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(buildOpenAppPendingIntent(context, job))
            .build()
        notifySafely(context, resultNotificationId(job.jobId), notif)
    }

    fun postFailureOrPauseNotification(
        context: Context,
        job: FishPregenJobRecord,
        title: String,
        message: String,
        allowResumeAction: Boolean
    ) {
        if (!FishPregenBatteryHelper.areNotificationsAllowed(context)) return
        ensureChannels(context)
        val safeVoice = FishPregenEstimator.sanitizeVoiceDisplay(job.voiceDisplay, job.paramsSnapshot.referenceId)
        val pct = job.progressPercent
        val body = "$safeVoice · ${job.completedChunks}/${job.totalChunks} ($pct%) · $message"
        val icon = if (job.status == FishPregenJobStatus.FAILED) {
            android.R.drawable.stat_notify_error
        } else {
            android.R.drawable.ic_media_pause
        }
        val channel = if (job.status == FishPregenJobStatus.FAILED) CHANNEL_EVENTS else CHANNEL_PROGRESS
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setContentIntent(buildOpenAppPendingIntent(context, job))

        if (allowResumeAction) {
            builder.addAction(
                android.R.drawable.ic_media_play,
                if (job.status == FishPregenJobStatus.FAILED) "Retry" else "Resume",
                serviceActionIntent(context, FishPregenService.ACTION_RESUME, job.jobId, 2)
            )
        }
        builder.addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Cancel",
            serviceActionIntent(context, FishPregenService.ACTION_CANCEL, job.jobId, 3)
        )
        notifySafely(context, resultNotificationId(job.jobId), builder.build())
    }

    fun cancelResultNotification(context: Context, jobId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(resultNotificationId(jobId))
        }
    }

    fun updateOngoingIfAllowed(context: Context, job: FishPregenJobRecord, queuedCount: Int) {
        if (!FishPregenBatteryHelper.areNotificationsAllowed(context)) return
        notifySafely(context, NOTIFICATION_ID_PROGRESS, buildOngoingNotification(context, job, queuedCount))
    }

    private fun notifySafely(context: Context, id: Int, notification: Notification) {
        runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }
    }

    private fun resultNotificationId(jobId: String): Int =
        NOTIFICATION_ID_RESULT_BASE + (jobId.hashCode() and 0x7FFFFFFF) % 500

    private fun buildOpenAppPendingIntent(context: Context, job: FishPregenJobRecord?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TTS_CACHE_MANAGER, true)
            if (job != null) {
                putExtra(EXTRA_PREGEN_BOOK_URI, job.epubUri)
                putExtra(EXTRA_PREGEN_MEDIA_ID, job.mediaId)
            }
        }
        return PendingIntent.getActivity(
            context,
            (job?.jobId?.hashCode() ?: 0) and 0x7FFFFFFF,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun serviceActionIntent(
        context: Context,
        action: String,
        jobId: String,
        requestCodeOffset: Int
    ): PendingIntent {
        val intent = Intent(context, FishPregenService::class.java).apply {
            this.action = action
            putExtra(FishPregenService.EXTRA_JOB_ID, jobId)
        }
        val reqCode = (((jobId.hashCode() and 0xFFFF) shl 4) or requestCodeOffset)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, reqCode, intent, flags)
        } else {
            PendingIntent.getService(context, reqCode, intent, flags)
        }
    }
}
