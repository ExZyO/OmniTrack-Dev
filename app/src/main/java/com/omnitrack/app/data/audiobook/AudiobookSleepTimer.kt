package com.omnitrack.app.data.audiobook

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.util.Calendar
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Sleep timer with smooth 15-second volume fade-out, End-of-Chapter mode, zero-idle-drain
 * accelerometer Shake-to-Extend, and Auto-Night schedule.
 */
class AudiobookSleepTimer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onSetVolume: (Float) -> Unit,
    private val onTimerExpired: () -> Unit
) {
    private val _state = MutableStateFlow(AudiobookSleepUiState())
    val state: StateFlow<AudiobookSleepUiState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var fadeOutEnabled: Boolean = true
    private var shakeToExtendEnabled: Boolean = true
    private var lastConfiguredDurationMs: Long = 30 * 60_000L
    private var lastShakeAtMs: Long = 0L

    private var sensorManager: SensorManager? = null
    private var shakeListener: SensorEventListener? = null

    fun startMinutes(
        minutes: Int,
        fadeOut: Boolean,
        shakeToExtend: Boolean
    ) {
        val durationMs = minutes.coerceIn(1, 360) * 60_000L
        lastConfiguredDurationMs = durationMs
        fadeOutEnabled = fadeOut
        shakeToExtendEnabled = shakeToExtend
        cancelInternal(resetVolume = true)
        if (shakeToExtend) registerShakeDetector()
        timerJob = scope.launch {
            var remaining = durationMs
            val fadeWindowMs = 15_000L
            while (remaining > 0L) {
                val fading = fadeOutEnabled && remaining <= fadeWindowMs
                _state.value = AudiobookSleepUiState(
                    isActive = true,
                    endOfChapter = false,
                    remainingMs = remaining,
                    isFadingOut = fading
                )
                if (fading) {
                    val vol = (remaining.toFloat() / fadeWindowMs.toFloat()).coerceIn(0.04f, 1f)
                    onSetVolume(vol)
                } else {
                    onSetVolume(1f)
                }
                delay(500L)
                remaining = (remaining - 500L).coerceAtLeast(0L)
            }
            cancelInternal(resetVolume = false)
            onTimerExpired()
            onSetVolume(1f)
        }
    }

    fun startEndOfChapter(fadeOut: Boolean, shakeToExtend: Boolean) {
        fadeOutEnabled = fadeOut
        shakeToExtendEnabled = shakeToExtend
        cancelInternal(resetVolume = true)
        if (shakeToExtend) registerShakeDetector()
        _state.value = AudiobookSleepUiState(
            isActive = true,
            endOfChapter = true,
            remainingMs = 0L,
            isFadingOut = false
        )
    }

    fun onChapterBoundaryReached() {
        val cur = _state.value
        if (cur.isActive && cur.endOfChapter) {
            cancelInternal(resetVolume = true)
            onTimerExpired()
        }
    }

    fun extendByMinutes(extraMinutes: Int = 10) {
        val cur = _state.value
        if (!cur.isActive || cur.endOfChapter) return
        val nextMin = (((cur.remainingMs + extraMinutes * 60_000L) / 60_000L).toInt()).coerceAtLeast(extraMinutes)
        startMinutes(nextMin, fadeOutEnabled, shakeToExtendEnabled)
    }

    fun maybeStartAutoNight(settings: AudiobookSettings) {
        if (!settings.autoNightSleepEnabled || _state.value.isActive) return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val inWindow = if (settings.autoNightStartHour > settings.autoNightEndHour) {
            hour >= settings.autoNightStartHour || hour < settings.autoNightEndHour
        } else {
            hour in settings.autoNightStartHour until settings.autoNightEndHour
        }
        if (inWindow) {
            startMinutes(
                minutes = settings.autoNightMinutes,
                fadeOut = settings.sleepTimerFadeOut,
                shakeToExtend = settings.sleepShakeToExtend
            )
        }
    }

    fun cancel() {
        cancelInternal(resetVolume = true)
    }

    fun onManualPause() {
        val cur = _state.value
        if (cur.isActive && cur.isFadingOut) {
            cancelInternal(resetVolume = true)
        } else {
            onSetVolume(1f)
        }
    }

    fun ensureFullVolumeIfNotFading() {
        val cur = _state.value
        if (!cur.isActive || !cur.isFadingOut) {
            onSetVolume(1f)
        }
    }

    private fun cancelInternal(resetVolume: Boolean) {
        timerJob?.cancel()
        timerJob = null
        unregisterShakeDetector()
        if (resetVolume) onSetVolume(1f)
        _state.value = AudiobookSleepUiState()
    }

    private fun registerShakeDetector() {
        if (shakeListener != null) return
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0] / SensorManager.GRAVITY_EARTH
                val y = event.values[1] / SensorManager.GRAVITY_EARTH
                val z = event.values[2] / SensorManager.GRAVITY_EARTH
                val gForce = sqrt((x * x + y * y + z * z).toDouble())
                val now = System.currentTimeMillis()
                if (gForce > 2.25 && now - lastShakeAtMs > 2_500L) {
                    lastShakeAtMs = now
                    val cur = _state.value
                    if (cur.isActive && !cur.endOfChapter) {
                        val restoreMin = (lastConfiguredDurationMs / 60_000L).toInt().coerceAtLeast(10)
                        startMinutes(restoreMin, fadeOutEnabled, shakeToExtendEnabled)
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager = sm
        shakeListener = listener
        runCatching { sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI) }
    }

    private fun unregisterShakeDetector() {
        val listener = shakeListener ?: return
        runCatching { sensorManager?.unregisterListener(listener) }
        shakeListener = null
    }
}
