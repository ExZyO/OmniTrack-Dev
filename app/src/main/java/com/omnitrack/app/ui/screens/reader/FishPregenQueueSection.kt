package com.omnitrack.app.ui.screens.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnitrack.app.data.reader.tts.FishPregenBatteryHelper
import com.omnitrack.app.data.reader.tts.FishPregenCoordinator
import com.omnitrack.app.data.reader.tts.FishPregenEstimator
import com.omnitrack.app.data.reader.tts.FishPregenJobRecord
import com.omnitrack.app.data.reader.tts.FishPregenJobStatus
import com.omnitrack.app.ui.theme.AccentGold

/**
 * Borderless AMOLED queue section embedded inside [ReaderTtsCacheManagerDialog].
 * Hairline dividers only — no cards, no square outlines, and never shows raw Fish voice IDs.
 */
@Composable
fun FishPregenQueueSection(
    onJobCompletedRefreshCache: () -> Unit = {}
) {
    val context = LocalContext.current
    val coordinator = remember(context) { FishPregenCoordinator.getInstance(context) }
    val snap by coordinator.uiState.collectAsState()

    var lastCompletedIds by remember {
        mutableStateOf(
            snap.jobs.filter { it.status == FishPregenJobStatus.COMPLETED }.map { it.jobId }.toSet()
        )
    }
    LaunchedEffect(snap.jobs) {
        val currentCompleted = snap.jobs
            .filter { it.status == FishPregenJobStatus.COMPLETED }
            .map { it.jobId }
            .toSet()
        if ((currentCompleted - lastCompletedIds).isNotEmpty()) {
            onJobCompletedRefreshCache()
        }
        lastCompletedIds = currentCompleted
    }

    LaunchedEffect(Unit) {
        coordinator.refreshUiState()
    }

    if (snap.jobs.isEmpty()) return

    val showBatteryTip = FishPregenBatteryHelper.shouldShowBatteryGuidance(context, snap.batteryTipDismissed)
    val showNotifTip = !snap.notificationsEnabled && snap.hasActiveOrQueuedWork

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "BACKGROUND GENERATION",
                color = AccentGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.weight(1f)
            )
            val activeCount = snap.jobs.count { it.status.isPendingOrActive }
            if (activeCount > 0) {
                Text(
                    text = if (snap.queueHalted) "$activeCount paused" else "$activeCount active",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 11.5.sp
                )
            }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

        if (showNotifTip) {
            InlineGuidanceRow(
                message = "Notifications are disabled. Generation still runs, but enable notifications to see progress and Pause/Cancel controls outside the app.",
                primaryActionLabel = "Notification Settings",
                onPrimaryAction = {
                    runCatching {
                        context.startActivity(FishPregenBatteryHelper.createNotificationSettingsIntent(context))
                    }
                },
                secondaryActionLabel = null,
                onSecondaryAction = null
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        }

        if (showBatteryTip) {
            InlineGuidanceRow(
                message = FishPregenBatteryHelper.batteryGuidanceMessage(),
                primaryActionLabel = "Battery Settings",
                onPrimaryAction = {
                    runCatching {
                        context.startActivity(FishPregenBatteryHelper.createBatterySettingsIntent(context))
                    }
                },
                secondaryActionLabel = "Dismiss",
                onSecondaryAction = { coordinator.dismissBatteryTip() }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        }

        snap.jobs.forEach { job ->
            FishPregenJobRow(
                job = job,
                queueHalted = snap.queueHalted,
                onPause = { coordinator.pauseJob(job.jobId) },
                onResume = { coordinator.resumeJob(job.jobId, overrideBatteryGuard = true) },
                onCancel = { coordinator.cancelJob(job.jobId) },
                onDismiss = { coordinator.dismissJob(job.jobId) }
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
    }
}

@Composable
private fun InlineGuidanceRow(
    message: String,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    secondaryActionLabel: String?,
    onSecondaryAction: (() -> Unit)?
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = message,
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 12.sp,
            lineHeight = 16.5.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = primaryActionLabel,
                color = AccentGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onPrimaryAction)
                    .padding(vertical = 2.dp)
            )
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                Text(
                    text = secondaryActionLabel,
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clickable(onClick = onSecondaryAction)
                        .padding(vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun FishPregenJobRow(
    job: FishPregenJobRecord,
    queueHalted: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val safeVoice = remember(job.voiceDisplay, job.paramsSnapshot.referenceId) {
        FishPregenEstimator.sanitizeVoiceDisplay(job.voiceDisplay, job.paramsSnapshot.referenceId)
    }
    val isQueuedWhileHalted = queueHalted && job.status == FishPregenJobStatus.QUEUED
    val statusText = when {
        isQueuedWhileHalted -> "Paused (queued)"
        job.status == FishPregenJobStatus.QUEUED -> "Queued"
        job.status == FishPregenJobStatus.RUNNING -> "Generating"
        job.status == FishPregenJobStatus.PAUSING -> "Pausing…"
        job.status == FishPregenJobStatus.PAUSED -> "Paused"
        job.status == FishPregenJobStatus.WAITING_WIFI -> "Waiting for Wi-Fi"
        job.status == FishPregenJobStatus.WAITING_CHARGING -> "Waiting for charger"
        job.status == FishPregenJobStatus.WAITING_NETWORK -> "Waiting for network"
        job.status == FishPregenJobStatus.COMPLETED -> "Done"
        job.status == FishPregenJobStatus.FAILED -> "Failed"
        else -> "Cancelled"
    }
    val statusColor = when (job.status) {
        FishPregenJobStatus.RUNNING, FishPregenJobStatus.PAUSING -> AccentGold
        FishPregenJobStatus.COMPLETED -> Color(0xFF81C784)
        FishPregenJobStatus.FAILED -> Color(0xFFFF8A80)
        else -> Color.White.copy(alpha = 0.65f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = job.bookTitle,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = statusText,
                color = statusColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 10.dp)
            )
        }

        val pinSuffix = if (job.options.pinCompletedAudio) " · Pin" else ""
        Text(
            text = "${job.engineLabel} · ${job.scopeLabel} · $safeVoice · ${job.modelLabel} · ${job.settingsSummary}$pinSuffix",
            color = Color.White.copy(alpha = 0.60f),
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        val chapterPart = job.currentChapterTitle.takeIf { it.isNotBlank() }?.let { "$it · " }.orEmpty()
        Text(
            text = "$chapterPart${job.completedChunks}/${job.totalChunks} ${job.unitLabel} (${job.progressPercent}%)",
            color = Color.White.copy(alpha = 0.78f),
            fontSize = 12.sp
        )

        if (!job.status.isTerminal) {
            LinearProgressIndicator(
                progress = { job.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = if (job.status == FishPregenJobStatus.FAILED) Color(0xFFFF8A80) else AccentGold,
                trackColor = Color.White.copy(alpha = 0.14f)
            )
        }

        val detail = job.errorMessage?.takeIf { it.isNotBlank() } ?: job.statusDetail?.takeIf { it.isNotBlank() }
        if (detail != null && job.status != FishPregenJobStatus.RUNNING) {
            Text(
                text = detail,
                color = if (job.status == FishPregenJobStatus.FAILED) Color(0xFFFF8A80) else Color.White.copy(alpha = 0.56f),
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }

        Spacer(modifier = Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                isQueuedWhileHalted ||
                    job.status == FishPregenJobStatus.PAUSED ||
                    job.status == FishPregenJobStatus.WAITING_WIFI ||
                    job.status == FishPregenJobStatus.WAITING_CHARGING ||
                    job.status == FishPregenJobStatus.WAITING_NETWORK -> {
                    Text(
                        text = "Resume",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(onClick = onResume)
                            .padding(vertical = 3.dp)
                    )
                }
                job.status == FishPregenJobStatus.RUNNING || job.status == FishPregenJobStatus.QUEUED -> {
                    Text(
                        text = "Pause",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(onClick = onPause)
                            .padding(vertical = 3.dp)
                    )
                }
                job.status == FishPregenJobStatus.FAILED -> {
                    Text(
                        text = "Retry",
                        color = AccentGold,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable(onClick = onResume)
                            .padding(vertical = 3.dp)
                    )
                }
            }

            if (job.status.isTerminal) {
                Text(
                    text = "Dismiss",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 12.5.sp,
                    modifier = Modifier
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 3.dp)
                )
            } else {
                Text(
                    text = "Cancel",
                    color = Color(0xFFFF8A80),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable(onClick = onCancel)
                        .padding(vertical = 3.dp)
                )
            }
        }
    }
}
