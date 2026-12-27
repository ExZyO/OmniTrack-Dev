package com.omnitrack.app.data.audiobook

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import com.omnitrack.app.util.AppLogger

/**
 * Hardware-accelerated spoken-word audio effects adapted from Voice's `VolumeGain` pattern
 * (catching OEM `RuntimeException`s) plus Android API 28+ `DynamicsProcessing` for smooth
 * Night Volume Leveling (multi-band compression + limiter).
 */
class AudiobookAudioEffects {

    private var currentSessionId: Int = 0
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var dynamicsProcessing: DynamicsProcessing? = null
    private var currentBoostDb: Int = 0
    private var currentNightLeveling: Boolean = false

    fun apply(audioSessionId: Int, voiceBoostDb: Int, nightLeveling: Boolean) {
        if (audioSessionId <= 0) {
            release()
            return
        }
        val safeBoost = voiceBoostDb.coerceIn(0, 15)
        if (audioSessionId != currentSessionId) {
            release()
            currentSessionId = audioSessionId
        }
        applyVoiceBoost(audioSessionId, safeBoost)
        applyNightLeveling(audioSessionId, nightLeveling)
    }

    private fun applyVoiceBoost(sessionId: Int, boostDb: Int) {
        currentBoostDb = boostDb
        if (boostDb <= 0) {
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
            return
        }
        val enhancer = loudnessEnhancer ?: runCatching {
            LoudnessEnhancer(sessionId).apply { enabled = true }
        }.onFailure { err ->
            AppLogger.w("AudiobookFX", "LoudnessEnhancer unavailable: ${err.message}")
        }.getOrNull() ?: return
        loudnessEnhancer = enhancer
        runCatching {
            // 1 dB = 100 mB
            enhancer.setTargetGain(boostDb * 100)
            enhancer.enabled = true
        }.onFailure { err ->
            AppLogger.w("AudiobookFX", "Failed setting loudness gain: ${err.message}")
        }
    }

    private fun applyNightLeveling(sessionId: Int, enabled: Boolean) {
        currentNightLeveling = enabled
        if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            runCatching { dynamicsProcessing?.release() }
            dynamicsProcessing = null
            return
        }
        if (dynamicsProcessing != null) {
            runCatching { dynamicsProcessing?.enabled = true }
            return
        }
        runCatching {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                /* channelCount = */ 2,
                /* preEqInUse = */ false, 0,
                /* mbcInUse = */ true, /* mbcBandCount = */ 1,
                /* postEqInUse = */ false, 0,
                /* limiterInUse = */ true
            ).build()
            val dp = DynamicsProcessing(0, sessionId, cfg)
            val mbc = DynamicsProcessing.Mbc(true, true, 1)
            val band = DynamicsProcessing.MbcBand(
                /* enabled = */ true,
                /* cutoffFrequency = */ 20_000f,
                /* attackTime = */ 8f,
                /* releaseTime = */ 140f,
                /* ratio = */ 3.2f,
                /* threshold = */ -24f,
                /* kneeWidth = */ 6f,
                /* noiseGateThreshold = */ -65f,
                /* expanderRatio = */ 1.0f,
                /* preGain = */ 4.5f,
                /* postGain = */ 3.0f
            )
            mbc.setBand(0, band)
            dp.setMbcAllChannelsTo(mbc)
            val limiter = DynamicsProcessing.Limiter(
                /* inUse = */ true,
                /* enabled = */ true,
                /* linkGroup = */ 0,
                /* attackTime = */ 3f,
                /* releaseTime = */ 80f,
                /* ratio = */ 10f,
                /* threshold = */ -3f,
                /* postGain = */ 0f
            )
            dp.setLimiterAllChannelsTo(limiter)
            dp.enabled = true
            dynamicsProcessing = dp
        }.onFailure { err ->
            AppLogger.w("AudiobookFX", "DynamicsProcessing unavailable on device: ${err.message}")
            dynamicsProcessing = null
        }
    }

    fun release() {
        runCatching { loudnessEnhancer?.release() }
        runCatching { dynamicsProcessing?.release() }
        loudnessEnhancer = null
        dynamicsProcessing = null
        currentSessionId = 0
        currentBoostDb = 0
        currentNightLeveling = false
    }
}
