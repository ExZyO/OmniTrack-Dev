package com.omnitrack.app.data.reader.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.PlaybackParams
import com.omnitrack.app.util.AppLogger
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

data class DecodedPcmAudio(
    val samples: ShortArray,
    val sampleRate: Int,
    val channelCount: Int
)

data class TrimmedPcmResult(
    val samples: ShortArray,
    val leadingTrimmedMs: Long
)

data class QueuedTtsTimelineEntry(
    val segIndex: Int,
    val startFrame: Long,
    val endAudioFrame: Long,
    val endWithSilenceFrame: Long,
    val sampleRate: Int,
    val leadingTrimmedMs: Long,
    val wordTimings: List<TtsWordTiming>
)

data class TtsTimelineSnapshot(
    val entry: QueuedTtsTimelineEntry,
    val activeWordIndex: Int
)

/**
 * Pure JVM-testable math for frame-accurate Read Aloud word & sentence synchronization.
 */
object TtsTimelineMath {

    /**
     * Converts an untrimmed MP3 `WordBoundary` timestamp into trimmed-PCM elapsed time.
     * Example: 500ms dead-air trimmed + word originally at 520ms => plays at 20ms in trimmed PCM.
     */
    fun effectiveWordMs(timingOffsetMs: Long, leadingTrimmedMs: Long): Long {
        return (timingOffsetMs - leadingTrimmedMs).coerceAtLeast(0L)
    }

    /**
     * Resolves the currently audible entry and active word index from a queued timeline.
     * Uses `0L` ms lead bias so highlights stay locked to actual acoustic output.
     */
    fun resolveSnapshot(
        entries: List<QueuedTtsTimelineEntry>,
        audibleFrame: Long
    ): TtsTimelineSnapshot? {
        if (entries.isEmpty()) return null
        val activeEntry = entries.lastOrNull { audibleFrame >= it.startFrame } ?: return null
        val playedFrames = (audibleFrame - activeEntry.startFrame).coerceAtLeast(0L)
        val sr = activeEntry.sampleRate.coerceAtLeast(8000)
        val elapsedMs = (playedFrames * 1000L) / sr
        var wordIdx = -1
        for (i in activeEntry.wordTimings.indices) {
            val wordMs = effectiveWordMs(activeEntry.wordTimings[i].offsetMs, activeEntry.leadingTrimmedMs)
            if (wordMs <= elapsedMs) {
                wordIdx = i
            } else {
                break
            }
        }
        return TtsTimelineSnapshot(activeEntry, wordIdx)
    }

    /**
     * Smoothly interpolates `AudioTrack.getTimestamp()` with `System.nanoTime()`, falling back to
     * `playbackHeadPosition` when the HAL timestamp isn't locked yet, and clamping monotonically.
     */
    fun interpolateAudibleFrame(
        hasTimestamp: Boolean,
        tsFramePosition: Long,
        tsNanoTime: Long,
        nowNanoTime: Long,
        sampleRate: Int,
        fallbackHeadFrame: Long,
        lastMonotonicFrame: Long,
        playbackSpeed: Float = 1f
    ): Long {
        val rawFrame = if (hasTimestamp && tsNanoTime > 0L && sampleRate > 0) {
            // AudioTimestamp.nanoTime is when framePosition is presented; it can be
            // slightly in the future. Signed delta + playback speed keeps the audible
            // head correct instead of lagging at speed > 1 or jumping early.
            val deltaNs = (nowNanoTime - tsNanoTime).coerceIn(-500_000_000L, 500_000_000L)
            val speed = playbackSpeed.coerceIn(0.5f, 2.5f).toDouble()
            val interpFrames = (deltaNs.toDouble() * sampleRate.toDouble() * speed / 1_000_000_000.0).toLong()
            val stamped = tsFramePosition + interpFrames
            // Stall-corrected HAL timestamps can be wildly stale after underrun/pause;
            // playbackHeadPosition is the safer bound then.
            if (kotlin.math.abs(stamped - fallbackHeadFrame) > sampleRate.toLong() * 2L) {
                fallbackHeadFrame
            } else {
                stamped
            }
        } else {
            fallbackHeadFrame
        }
        return maxOf(rawFrame, lastMonotonicFrame)
    }
}

/**
 * Zero-gap PCM decoding, leading/trailing dead-air silence trimming, and persistent
 * continuous `AudioTrack` output so chunk transitions have 0ms hardware pause.
 */
object PcmAudioPipeline {

    /**
     * Pure JVM-testable silence trimmer. Strips dead air below ~`-42 dB` (`thresholdAmplitude = 260`)
     * from both ends while keeping a tiny smooth fade margin so cuts never click.
     */
    fun trimSilencePcm(
        samples: ShortArray,
        sampleRate: Int,
        thresholdAmplitude: Int = 260,
        fadeMs: Int = 10
    ): TrimmedPcmResult {
        if (samples.isEmpty() || sampleRate <= 0) {
            return TrimmedPcmResult(samples, 0L)
        }
        var first = -1
        for (i in samples.indices) {
            if (abs(samples[i].toInt()) >= thresholdAmplitude) {
                first = i
                break
            }
        }
        if (first < 0) {
            return TrimmedPcmResult(ShortArray(0), (samples.size * 1000L) / sampleRate)
        }
        var last = samples.lastIndex
        while (last > first && abs(samples[last].toInt()) < thresholdAmplitude) {
            last--
        }
        val marginSamples = ((sampleRate * fadeMs) / 1000).coerceAtLeast(1)
        val keepStart = (first - marginSamples).coerceAtLeast(0)
        val keepEnd = (last + marginSamples + 1).coerceAtMost(samples.size)
        val out = samples.copyOfRange(keepStart, keepEnd)

        val fadeLen = minOf(marginSamples, out.size / 4)
        for (i in 0 until fadeLen) {
            val gain = i.toFloat() / fadeLen.toFloat()
            out[i] = (out[i] * gain).toInt().toShort()
            val tailIdx = out.lastIndex - i
            out[tailIdx] = (out[tailIdx] * gain).toInt().toShort()
        }
        val leadingTrimmedMs = (keepStart * 1000L) / sampleRate
        return TrimmedPcmResult(out, leadingTrimmedMs)
    }

    /**
     * Decodes an in-memory MP3 byte array to 16-bit PCM using Android's hardware/system MediaCodec.
     */
    fun decodeMp3ToPcm(mp3Bytes: ByteArray): DecodedPcmAudio? =
        decodeAudioToPcm(mp3Bytes, "mp3")

    /**
     * Decodes an in-memory audio container (MP3, OGG Opus on API 29+, WAV, M4A) to 16-bit PCM
     * using Android's MediaExtractor + MediaCodec with an idle-spin guard against corrupt streams.
     */
    fun decodeAudioToPcm(audioBytes: ByteArray, formatLabel: String = "audio"): DecodedPcmAudio? {
        if (audioBytes.isEmpty()) return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            val dataSource = object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= audioBytes.size) return -1
                    val avail = (audioBytes.size - position).toInt()
                    val toRead = minOf(avail, size)
                    System.arraycopy(audioBytes, position.toInt(), buffer, offset, toRead)
                    return toRead
                }

                override fun getSize(): Long = audioBytes.size.toLong()
                override fun close() = Unit
            }
            extractor.setDataSource(dataSource)

            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(audioTrackIndex)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val pcmOut = ByteArrayOutputStream((audioBytes.size * 8).coerceAtMost(4 * 1024 * 1024))
            val info = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            val timeoutUs = 10_000L
            var idleSpins = 0

            while (!sawOutputEos) {
                var progressed = false
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                            progressed = true
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, timeoutUs)
                when {
                    outIdx >= 0 -> {
                        progressed = true
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            outBuf.get(chunk)
                            pcmOut.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
                if (progressed) {
                    idleSpins = 0
                } else {
                    idleSpins++
                    if (idleSpins > 500) {
                        AppLogger.w("ReaderTTS", "$formatLabel decode stalled after $idleSpins idle iterations")
                        return null
                    }
                }
            }

            val rawBytes = pcmOut.toByteArray()
            if (rawBytes.size < 2) return null
            val sampleCount = rawBytes.size / 2
            val shorts = ShortArray(sampleCount)
            ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
            DecodedPcmAudio(shorts, sampleRate, channels.coerceAtLeast(1))
        } catch (err: Throwable) {
            AppLogger.w("ReaderTTS", "$formatLabel decode failed (${audioBytes.size} bytes): ${err.message}")
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

/**
 * Persistent single `AudioTrack` wrapper that keeps the audio sink open continuously
 * across consecutive chunks so inter-sentence transitions have 0ms hardware delay.
 */
class PcmAudioPlayer {

    private val lock = Any()
    private var track: AudioTrack? = null
    private var currentSampleRate = 0
    private var currentChannels = 0
    private var currentVolume = 1f
    private var currentPlaybackSpeed = 1f
    private var currentPlaybackPitch = 1f
    private var expectedNextChunkStartFrame = 0L
    private var lastMonotonicAudibleFrame = 0L
    private val audioTimestamp = AudioTimestamp()

    private fun ensureTrack(sampleRate: Int, channels: Int): AudioTrack? = synchronized(lock) {
        val existing = track
        if (existing != null &&
            existing.state == AudioTrack.STATE_INITIALIZED &&
            currentSampleRate == sampleRate &&
            currentChannels == channels
        ) {
            return@synchronized existing
        }
        runCatching { existing?.stop() }
        runCatching { existing?.release() }
        expectedNextChunkStartFrame = 0L
        lastMonotonicAudibleFrame = 0L

        val channelMask = if (channels > 1) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(sampleRate / 4)
        // ~1.5s sink buffer: writer returns well before audible end so the next
        // chunk can be fetched/decoded without underrun gaps. Highlighting uses
        // the audible timestamp/head, so the larger buffer does not delay it.
        val bufferSizeBytes = maxOf(minBuf * 3, sampleRate * channelCountBytes(channels) * 3 / 2)
        val built = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setBufferSizeInBytes(bufferSizeBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        if (built.state != AudioTrack.STATE_INITIALIZED) {
            AppLogger.w("ReaderTTS", "AudioTrack init failed (sr=$sampleRate, ch=$channels, buf=$bufferSizeBytes)")
            runCatching { built.release() }
            track = null
            return@synchronized null
        }
        AppLogger.d("ReaderTTS", "AudioTrack ready (sr=$sampleRate, ch=$channels, buf=$bufferSizeBytes)")
        built.setVolume(currentVolume)
        applyPlaybackParamsLocked(built)
        built.play()
        track = built
        currentSampleRate = sampleRate
        currentChannels = channels
        built
    }

    private fun channelCountBytes(channels: Int): Int = channels.coerceAtLeast(1) * 2

    fun setVolume(gain: Float) = synchronized(lock) {
        currentVolume = gain.coerceIn(0f, 1f)
        runCatching { track?.setVolume(currentVolume) }
    }

    fun setPlaybackSpeedPitch(speed: Float, pitch: Float) = synchronized(lock) {
        currentPlaybackSpeed = speed.coerceIn(0.5f, 2.5f)
        currentPlaybackPitch = pitch.coerceIn(0.5f, 1.5f)
        track?.let { applyPlaybackParamsLocked(it) }
    }

    private fun applyPlaybackParamsLocked(t: AudioTrack) {
        runCatching {
            val params = PlaybackParams()
                .setSpeed(currentPlaybackSpeed)
                .setPitch(currentPlaybackPitch)
            t.playbackParams = params
        }
    }

    fun pause() = synchronized(lock) {
        runCatching {
            if (track?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track?.pause()
            }
        }
    }

    fun resume() = synchronized(lock) {
        runCatching {
            if (track?.state == AudioTrack.STATE_INITIALIZED &&
                track?.playState != AudioTrack.PLAYSTATE_PLAYING
            ) {
                track?.play()
            }
        }
    }

    fun flush() = synchronized(lock) {
        runCatching {
            track?.pause()
            track?.flush()
            track?.play()
        }
        val head = track?.let { it.playbackHeadPosition.toLong() and 0xFFFFFFFFL } ?: 0L
        expectedNextChunkStartFrame = head
        lastMonotonicAudibleFrame = head
    }

    fun release() = synchronized(lock) {
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        currentSampleRate = 0
        currentChannels = 0
        expectedNextChunkStartFrame = 0L
        lastMonotonicAudibleFrame = 0L
    }

    /**
     * Returns the best estimate of the acoustic frame currently leaving the speaker/Bluetooth sink.
     * Uses `AudioTrack.getTimestamp()` interpolated with `System.nanoTime()` and clamped
     * monotonically, falling back to `playbackHeadPosition` until the HAL timestamp locks.
     */
    fun getAudibleHeadFrame(): Long = synchronized(lock) {
        val t = track ?: return@synchronized 0L
        val fallbackHead = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        val hasTs = runCatching { t.getTimestamp(audioTimestamp) }.getOrDefault(false)
        val tsFrame = if (hasTs) audioTimestamp.framePosition.coerceAtLeast(0L) else 0L
        val tsNano = if (hasTs) audioTimestamp.nanoTime else 0L
        val result = TtsTimelineMath.interpolateAudibleFrame(
            hasTimestamp = hasTs,
            tsFramePosition = tsFrame,
            tsNanoTime = tsNano,
            nowNanoTime = System.nanoTime(),
            sampleRate = currentSampleRate,
            fallbackHeadFrame = fallbackHead,
            lastMonotonicFrame = lastMonotonicAudibleFrame,
            playbackSpeed = currentPlaybackSpeed
        )
        lastMonotonicAudibleFrame = result
        result
    }

    /**
     * Queues a decoded PCM chunk (+ configured silence gap) into the continuous `AudioTrack`
     * without waiting for drain (0ms hardware gap), returning its exact timeline entry based on
     * *actually written* frames so mid-chunk cancellations can never skew frame tracking.
     */
    fun queueChunkContinuous(
        segIndex: Int,
        pcm: ShortArray,
        sampleRate: Int,
        channelCount: Int,
        wordTimings: List<TtsWordTiming>,
        leadingTrimmedMs: Long,
        speakingIntervalMs: Int,
        onChunkStartAssigned: (QueuedTtsTimelineEntry) -> Unit,
        isPaused: () -> Boolean,
        isCancelled: () -> Boolean
    ): QueuedTtsTimelineEntry? {
        if (pcm.isEmpty() || isCancelled()) return null
        val audioTrack = ensureTrack(sampleRate, channelCount) ?: return null
        resume()

        val safeChannels = channelCount.coerceAtLeast(1)
        val chunkStartFrame = synchronized(lock) {
            val head = audioTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            val start = maxOf(expectedNextChunkStartFrame, head)
            expectedNextChunkStartFrame = start
            start
        }
        val estimatedAudioFrames = (pcm.size / safeChannels).toLong()
        val silenceSamplesCount = ((sampleRate * speakingIntervalMs.coerceIn(0, 2000)) / 1000) * safeChannels
        val estimatedSilenceFrames = (silenceSamplesCount / safeChannels).toLong()
        // Publish the timeline entry immediately at startFrame so words/sentences activate right as
        // playback reaches sample 0 even while longer chunks are still being streamed into the ring buffer.
        val provisionalEntry = QueuedTtsTimelineEntry(
            segIndex = segIndex,
            startFrame = chunkStartFrame,
            endAudioFrame = chunkStartFrame + estimatedAudioFrames,
            endWithSilenceFrame = chunkStartFrame + estimatedAudioFrames + estimatedSilenceFrames,
            sampleRate = sampleRate,
            leadingTrimmedMs = leadingTrimmedMs,
            wordTimings = wordTimings
        )
        onChunkStartAssigned(provisionalEntry)

        val sliceFrames = ((sampleRate * 40) / 1000).coerceAtLeast(256)
        val sliceSamples = sliceFrames * safeChannels
        var offset = 0
        var writtenAudioSamples = 0L

        while (offset < pcm.size && !isCancelled()) {
            while (isPaused() && !isCancelled()) {
                pause()
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    return null
                }
            }
            if (isCancelled()) return null
            resume()
            val toWrite = minOf(sliceSamples, pcm.size - offset)
            val written = audioTrack.write(pcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
            if (written < 0) return null
            offset += written
            writtenAudioSamples += written.toLong()
            synchronized(lock) {
                expectedNextChunkStartFrame = chunkStartFrame + (writtenAudioSamples / safeChannels)
            }
        }
        if (isCancelled()) return null

        val actualAudioFrames = writtenAudioSamples / safeChannels
        var writtenSilenceSamples = 0L
        if (silenceSamplesCount > 0) {
            val silenceBuf = ShortArray(minOf(sliceSamples, silenceSamplesCount))
            while (writtenSilenceSamples < silenceSamplesCount && !isCancelled()) {
                if (isPaused()) {
                    pause()
                    try {
                        Thread.sleep(25L)
                    } catch (_: InterruptedException) {
                        return null
                    }
                    continue
                }
                resume()
                val batch = minOf(silenceBuf.size, (silenceSamplesCount - writtenSilenceSamples).toInt())
                val w = audioTrack.write(silenceBuf, 0, batch, AudioTrack.WRITE_BLOCKING)
                if (w < 0) break
                writtenSilenceSamples += w.toLong()
                synchronized(lock) {
                    expectedNextChunkStartFrame = chunkStartFrame + actualAudioFrames + (writtenSilenceSamples / safeChannels)
                }
            }
        }

        val actualSilenceFrames = writtenSilenceSamples / safeChannels
        return QueuedTtsTimelineEntry(
            segIndex = segIndex,
            startFrame = chunkStartFrame,
            endAudioFrame = chunkStartFrame + actualAudioFrames,
            endWithSilenceFrame = chunkStartFrame + actualAudioFrames + actualSilenceFrames,
            sampleRate = sampleRate,
            leadingTrimmedMs = leadingTrimmedMs,
            wordTimings = wordTimings
        )
    }

    fun writeChunkAndTrackWords(
        pcm: ShortArray,
        sampleRate: Int,
        channelCount: Int,
        wordTimings: List<TtsWordTiming>,
        leadingTrimmedMs: Long,
        speakingIntervalMs: Int,
        onWordActive: (TtsWordTiming) -> Unit,
        isPaused: () -> Boolean,
        isCancelled: () -> Boolean,
        waitForDrain: Boolean = false
    ): Boolean {
        if (pcm.isEmpty() || isCancelled()) return false
        val audioTrack = ensureTrack(sampleRate, channelCount) ?: return false
        resume()

        val startFrame = audioTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        var wordCursor = 0
        val sliceFrames = ((sampleRate * 40) / 1000).coerceAtLeast(256)
        val sliceSamples = sliceFrames * channelCount
        var offset = 0

        fun emitDueWords() {
            if (wordTimings.isEmpty()) return
            val nowFrame = audioTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            val playedFrames = (nowFrame - startFrame).coerceAtLeast(0L)
            val elapsedMs = (playedFrames * 1000L) / sampleRate
            val adjustedMs = elapsedMs + leadingTrimmedMs
            while (wordCursor < wordTimings.size && wordTimings[wordCursor].offsetMs <= adjustedMs + 25L) {
                onWordActive(wordTimings[wordCursor])
                wordCursor++
            }
        }

        while (offset < pcm.size && !isCancelled()) {
            while (isPaused() && !isCancelled()) {
                pause()
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    return false
                }
            }
            if (isCancelled()) return false
            resume()
            emitDueWords()
            val toWrite = minOf(sliceSamples, pcm.size - offset)
            val written = audioTrack.write(pcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
            if (written < 0) return false
            offset += written
        }

        if (isCancelled()) return false

        // Append exact configured silence gap into the SAME continuous AudioTrack
        val silenceSamplesCount = ((sampleRate * speakingIntervalMs.coerceIn(0, 2000)) / 1000) * channelCount
        if (silenceSamplesCount > 0) {
            val silenceBuf = ShortArray(minOf(sliceSamples, silenceSamplesCount))
            var writtenSilence = 0
            while (writtenSilence < silenceSamplesCount && !isCancelled()) {
                if (isPaused()) {
                    pause()
                    try {
                        Thread.sleep(25L)
                    } catch (_: InterruptedException) {
                        return false
                    }
                    continue
                }
                resume()
                emitDueWords()
                val batch = minOf(silenceBuf.size, silenceSamplesCount - writtenSilence)
                val w = audioTrack.write(silenceBuf, 0, batch, AudioTrack.WRITE_BLOCKING)
                if (w < 0) break
                writtenSilence += w
            }
        }

        if (waitForDrain && !isCancelled()) {
            val safeChannels = channelCount.coerceAtLeast(1)
            val totalFrames = (pcm.size + silenceSamplesCount) / safeChannels.toLong()
            val targetHead = startFrame + totalFrames
            val maxWaitMs = ((totalFrames * 1000L) / sampleRate.coerceAtLeast(8000)) + 700L
            val deadlineMs = System.currentTimeMillis() + maxWaitMs
            while (!isCancelled() && System.currentTimeMillis() < deadlineMs) {
                emitDueWords()
                val nowFrame = audioTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                if (nowFrame >= targetHead) break
                try {
                    Thread.sleep(25L)
                } catch (_: InterruptedException) {
                    return false
                }
            }
            if (!isCancelled()) {
                try {
                    Thread.sleep(60L)
                } catch (_: InterruptedException) {
                    return false
                }
            }
        }

        // Return immediately after PCM + silence are queued into the ring buffer so the next
        // chunk feeds seamlessly while ~150-300ms of audio is still playing (zero hardware underrun).
        emitDueWords()
        return !isCancelled()
    }
}
