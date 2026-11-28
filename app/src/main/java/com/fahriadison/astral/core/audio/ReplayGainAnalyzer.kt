package com.fahriadison.astral.core.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

data class ReplayGainAnalysisResult(
    val trackGainDb: Float,
    val trackPeak: Float,
)

/**
 * Original approximate ITU-R BS.1770-4 / EBU R128 loudness analyzer calibrated to
 * the ReplayGain 2.0 reference (-18.0 LUFS), bounded to single-decoder concurrency for 4 GB RAM.
 */
class ReplayGainAnalyzer(
    private val context: Context,
) {
    private val decoderGate = Semaphore(permits = 1)

    suspend fun analyze(track: Track): ReplayGainAnalysisResult? = withContext(Dispatchers.IO) {
        if (track.isOnline) return@withContext null
        decoderGate.withPermit {
            coroutineContext.ensureActive()
            analyzeLocalUri(track.uri, track.durationMs)
        }
    }

    private suspend fun analyzeLocalUri(
        uriString: String,
        fallbackDurationMs: Long,
    ): ReplayGainAnalysisResult? {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return null
        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
            ?: return null

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        return try {
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)
                if (mime?.startsWith("audio/") == true) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) return null

            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val formatDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                runCatching { inputFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            } else {
                0L
            }
            val durationUs = formatDurationUs.takeIf { it > 0L } ?: (fallbackDurationMs * 1000L)
            if (durationUs <= 0L) return null

            val initialSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                runCatching { inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(48_000)
            } else {
                48_000
            }.coerceIn(8_000, 384_000)

            val initialChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                runCatching { inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)
            } else {
                2
            }.coerceIn(1, MAX_CHANNELS)

            extractor.selectTrack(audioTrackIndex)

            if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                val pcmEncoding = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else {
                    AudioFormat.ENCODING_PCM_16BIT
                }
                return analyzeRawPcm(
                    extractor = extractor,
                    durationUs = durationUs,
                    sampleRateHz = initialSampleRate,
                    channelCount = initialChannels,
                    pcmEncoding = pcmEncoding,
                )
            }

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            if (durationUs > SPARSE_ANALYSIS_THRESHOLD_US) {
                analyzeSparseWindows(
                    extractor = extractor,
                    codec = codec,
                    durationUs = durationUs,
                    initialSampleRate = initialSampleRate,
                    initialChannels = initialChannels,
                )
            } else {
                analyzeLinearStream(
                    extractor = extractor,
                    codec = codec,
                    initialSampleRate = initialSampleRate,
                    initialChannels = initialChannels,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { afd.close() }
        }
    }

    private suspend fun analyzeRawPcm(
        extractor: MediaExtractor,
        durationUs: Long,
        sampleRateHz: Int,
        channelCount: Int,
        pcmEncoding: Int,
    ): ReplayGainAnalysisResult? {
        val acc = LoudnessAccumulator(sampleRateHz, channelCount)
        val buffer = ByteBuffer.allocateDirect(64 * 1024)

        if (durationUs > SPARSE_ANALYSIS_THRESHOLD_US) {
            val targetFramesPerWindow = (sampleRateHz * WINDOW_SECONDS).toInt()
            for (w in 0 until SPARSE_WINDOW_COUNT) {
                coroutineContext.ensureActive()
                val frac = 0.04 + (0.92 * w / (SPARSE_WINDOW_COUNT - 1).coerceAtLeast(1))
                val seekUs = (frac * durationUs).toLong()
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                acc.resetFilterState()
                var framesRead = 0
                var reads = 0
                while (framesRead < targetFramesPerWindow && reads < 16) {
                    reads++
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size <= 0) break
                    framesRead += acc.feedBuffer(buffer, 0, size, pcmEncoding)
                    if (!extractor.advance()) break
                }
                acc.flushWindowAsBlock()
            }
            return acc.finalizeResult()
        }

        var iterations = 0
        while (iterations < MAX_LINEAR_ITERATIONS) {
            coroutineContext.ensureActive()
            iterations++
            buffer.clear()
            val read = extractor.readSampleData(buffer, 0)
            if (read <= 0) break
            acc.feedBuffer(buffer, 0, read, pcmEncoding)
            if (!extractor.advance()) break
        }
        acc.flushPartialBlockIfSubstantial()
        return acc.finalizeResult()
    }

    private suspend fun analyzeLinearStream(
        extractor: MediaExtractor,
        codec: MediaCodec,
        initialSampleRate: Int,
        initialChannels: Int,
    ): ReplayGainAnalysisResult? {
        val acc = LoudnessAccumulator(initialSampleRate, initialChannels)
        val bufferInfo = MediaCodec.BufferInfo()
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        var inputDone = false
        var outputDone = false
        var iterations = 0

        while (!outputDone && iterations < MAX_LINEAR_ITERATIONS) {
            coroutineContext.ensureActive()
            iterations++

            if (!inputDone) {
                val inputIndex = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex)
                    if (inputBuffer != null) {
                        val sampleSize = extractor.readSampleData(inputBuffer, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                sampleSize,
                                extractor.sampleTime.coerceAtLeast(0L),
                                0,
                            )
                            extractor.advance()
                        }
                    }
                }
            }

            val outputIndex = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
            when {
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                    val nextRate = outFmt.getIntOrNull(MediaFormat.KEY_SAMPLE_RATE)
                    val nextCh = outFmt.getIntOrNull(MediaFormat.KEY_CHANNEL_COUNT)
                    acc.reconfigure(nextRate, nextCh)
                }
                outputIndex >= 0 -> {
                    val outBuf = codec.getOutputBuffer(outputIndex)
                    if (outBuf != null && bufferInfo.size > 0) {
                        acc.feedBuffer(outBuf, bufferInfo.offset, bufferInfo.size, pcmEncoding)
                    }
                    codec.releaseOutputBuffer(outputIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        }
        acc.flushPartialBlockIfSubstantial()
        return acc.finalizeResult()
    }

    private suspend fun analyzeSparseWindows(
        extractor: MediaExtractor,
        codec: MediaCodec,
        durationUs: Long,
        initialSampleRate: Int,
        initialChannels: Int,
    ): ReplayGainAnalysisResult? {
        val acc = LoudnessAccumulator(initialSampleRate, initialChannels)
        val bufferInfo = MediaCodec.BufferInfo()
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

        for (windowIdx in 0 until SPARSE_WINDOW_COUNT) {
            coroutineContext.ensureActive()
            val frac = 0.04 + (0.92 * windowIdx / (SPARSE_WINDOW_COUNT - 1).coerceAtLeast(1))
            val seekUs = (frac * durationUs).toLong()
            extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            codec.flush()
            acc.resetFilterState()

            val targetFrames = (acc.sampleRateHz * WINDOW_SECONDS).toInt()
            var framesDecoded = 0
            var attempts = 0
            var inputEos = false

            while (framesDecoded < targetFrames && attempts < 80) {
                attempts++
                if (!inputEos) {
                    val inIdx = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        val nextRate = outFmt.getIntOrNull(MediaFormat.KEY_SAMPLE_RATE)
                        val nextCh = outFmt.getIntOrNull(MediaFormat.KEY_CHANNEL_COUNT)
                        acc.reconfigure(nextRate, nextCh)
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            framesDecoded += acc.feedBuffer(outBuf, bufferInfo.offset, bufferInfo.size, pcmEncoding)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            break
                        }
                    }
                }
            }
            // Discard a severely partial sparse window: feeding it would under-read
            // loudness and over-boost gain on slow devices / high bitrates.
            if (framesDecoded >= (targetFrames / 2).coerceAtLeast(1)) {
                acc.flushWindowAsBlock()
            }
        }
        return acc.finalizeResult()
    }

    private fun MediaFormat.getIntOrNull(key: String): Int? {
        return if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null
    }

    internal class KWeightingBiquadCascade(sampleRateHz: Int) {
        private val fs = sampleRateHz.coerceIn(8_000, 384_000).toDouble()

        // Stage 1: ITU-R BS.1770-4 acoustic head high-shelf pre-filter.
        private val s1b0: Double
        private val s1b1: Double
        private val s1b2: Double
        private val s1a1: Double
        private val s1a2: Double

        // Stage 2: ITU-R BS.1770-4 revised low-frequency B-weighting high-pass filter.
        private val s2b0: Double
        private val s2b1: Double
        private val s2b2: Double
        private val s2a1: Double
        private val s2a2: Double

        private val s1z1 = DoubleArray(MAX_CHANNELS)
        private val s1z2 = DoubleArray(MAX_CHANNELS)
        private val s2z1 = DoubleArray(MAX_CHANNELS)
        private val s2z2 = DoubleArray(MAX_CHANNELS)

        init {
            val vh = 10.0.pow(3.999843853973347 / 20.0)
            val vb = vh.pow(0.4996667741545416)
            val k1 = tan(PI * 1681.974450955533 / fs)
            val q1 = 0.7071752369554196
            val a01 = 1.0 + k1 / q1 + k1 * k1
            s1b0 = (vh + vb * k1 / q1 + k1 * k1) / a01
            s1b1 = 2.0 * (k1 * k1 - vh) / a01
            s1b2 = (vh - vb * k1 / q1 + k1 * k1) / a01
            s1a1 = 2.0 * (k1 * k1 - 1.0) / a01
            s1a2 = (1.0 - k1 / q1 + k1 * k1) / a01

            val k2 = tan(PI * 38.13547087602444 / fs)
            val q2 = 0.5003270373238773
            val a02 = 1.0 + k2 / q2 + k2 * k2
            s2b0 = 1.0 / a02
            s2b1 = -2.0 / a02
            s2b2 = 1.0 / a02
            s2a1 = 2.0 * (k2 * k2 - 1.0) / a02
            s2a2 = (1.0 - k2 / q2 + k2 * k2) / a02
        }

        fun reset() {
            s1z1.fill(0.0)
            s1z2.fill(0.0)
            s2z1.fill(0.0)
            s2z2.fill(0.0)
        }

        fun processSample(channel: Int, x: Double): Double {
            val y1 = s1b0 * x + s1z1[channel]
            s1z1[channel] = s1b1 * x - s1a1 * y1 + s1z2[channel]
            s1z2[channel] = s1b2 * x - s1a2 * y1

            val y2 = s2b0 * y1 + s2z1[channel]
            s2z1[channel] = s2b1 * y1 - s2a1 * y2 + s2z2[channel]
            s2z2[channel] = s2b2 * y1 - s2a2 * y2
            return y2
        }
    }

    internal class LoudnessAccumulator(
        initialSampleRate: Int,
        initialChannels: Int,
    ) {
        var sampleRateHz: Int = initialSampleRate.coerceIn(8_000, 384_000)
            private set
        var channelCount: Int = initialChannels.coerceIn(1, MAX_CHANNELS)
            private set

        private var filter = KWeightingBiquadCascade(sampleRateHz)
        private val blockEnergies = ArrayList<Double>(256)
        private var maxPeak = 0f

        private var subBlockFrames = (sampleRateHz / 10).coerceAtLeast(1)
        private val subBlockSq = Array(4) { DoubleArray(MAX_CHANNELS) }
        private val subBlockCount = IntArray(4)
        private var activeSubSlot = 0
        private var currentSubFrameCount = 0
        private var totalWindowFrames = 0
        private val windowChannelSq = DoubleArray(MAX_CHANNELS)

        fun reconfigure(nextSampleRate: Int?, nextChannels: Int?) {
            val sr = nextSampleRate?.takeIf { it in 8_000..384_000 } ?: sampleRateHz
            val ch = nextChannels?.takeIf { it in 1..MAX_CHANNELS } ?: channelCount
            if (sr != sampleRateHz || ch != channelCount) {
                sampleRateHz = sr
                channelCount = ch
                subBlockFrames = (sampleRateHz / 10).coerceAtLeast(1)
                filter = KWeightingBiquadCascade(sampleRateHz)
                resetWindowAccumulators()
            }
        }

        fun resetFilterState() {
            filter.reset()
            resetWindowAccumulators()
        }

        private fun resetWindowAccumulators() {
            for (slot in subBlockSq) slot.fill(0.0)
            subBlockCount.fill(0)
            activeSubSlot = 0
            currentSubFrameCount = 0
            totalWindowFrames = 0
            windowChannelSq.fill(0.0)
        }

        fun feedBuffer(
            buffer: ByteBuffer,
            offset: Int,
            size: Int,
            pcmEncoding: Int,
        ): Int {
            val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            dup.clear()
            val safeOffset = offset.coerceIn(0, dup.capacity())
            val limit = (safeOffset + size.coerceAtLeast(0)).coerceAtMost(dup.capacity())
            dup.limit(limit)
            dup.position(safeOffset)

            val chCount = channelCount
            var frames = 0
            when (pcmEncoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> {
                    val frameBytes = chCount * 4
                    while (dup.remaining() >= frameBytes) {
                        for (c in 0 until chCount) {
                            val s = dup.float
                            consumeChannelSample(c, if (s.isFinite()) s else 0f)
                        }
                        advanceFrameCounters()
                        frames++
                    }
                }
                AudioFormat.ENCODING_PCM_8BIT -> {
                    while (dup.remaining() >= chCount) {
                        for (c in 0 until chCount) {
                            val s = ((dup.get().toInt() and 0xFF) - 128) / 128f
                            consumeChannelSample(c, s)
                        }
                        advanceFrameCounters()
                        frames++
                    }
                }
                PCM_24BIT_PACKED -> {
                    val frameBytes = chCount * 3
                    while (dup.remaining() >= frameBytes) {
                        for (c in 0 until chCount) {
                            val b0 = dup.get().toInt() and 0xFF
                            val b1 = dup.get().toInt() and 0xFF
                            val b2 = dup.get().toInt()
                            val raw = (b2 shl 16) or (b1 shl 8) or b0
                            consumeChannelSample(c, raw / 8388608f)
                        }
                        advanceFrameCounters()
                        frames++
                    }
                }
                PCM_32BIT -> {
                    val frameBytes = chCount * 4
                    while (dup.remaining() >= frameBytes) {
                        for (c in 0 until chCount) {
                            consumeChannelSample(c, dup.int.toFloat() / 2147483648f)
                        }
                        advanceFrameCounters()
                        frames++
                    }
                }
                else -> {
                    val frameBytes = chCount * 2
                    while (dup.remaining() >= frameBytes) {
                        for (c in 0 until chCount) {
                            consumeChannelSample(c, dup.short / 32768f)
                        }
                        advanceFrameCounters()
                        frames++
                    }
                }
            }
            return frames
        }

        private fun consumeChannelSample(channel: Int, sample: Float) {
            val absSample = abs(sample)
            if (absSample.isFinite() && absSample > maxPeak) {
                maxPeak = absSample
            }
            val weighted = filter.processSample(channel, sample.toDouble())
            val sq = weighted * weighted
            subBlockSq[activeSubSlot][channel] += sq
            windowChannelSq[channel] += sq
        }

        private fun advanceFrameCounters() {
            currentSubFrameCount++
            totalWindowFrames++
            if (currentSubFrameCount >= subBlockFrames) {
                subBlockCount[activeSubSlot] = currentSubFrameCount
                // Record a 400 ms sliding block once all 4 sub-blocks (100 ms each) are populated.
                val totalFramesInFourSlots = subBlockCount[0] + subBlockCount[1] + subBlockCount[2] + subBlockCount[3]
                if (subBlockCount.all { it > 0 } && totalFramesInFourSlots > 0) {
                    var blockEnergy = 0.0
                    for (c in 0 until channelCount) {
                        val chSum = subBlockSq[0][c] + subBlockSq[1][c] + subBlockSq[2][c] + subBlockSq[3][c]
                        val meanSq = chSum / totalFramesInFourSlots.toDouble()
                        blockEnergy += channelWeight(c, channelCount) * meanSq
                    }
                    blockEnergies.add(blockEnergy)
                }
                activeSubSlot = (activeSubSlot + 1) % 4
                subBlockSq[activeSubSlot].fill(0.0)
                subBlockCount[activeSubSlot] = 0
                currentSubFrameCount = 0
            }
        }

        fun flushWindowAsBlock() {
            if (totalWindowFrames >= (sampleRateHz * 0.1).toInt()) {
                var energy = 0.0
                for (c in 0 until channelCount) {
                    val meanSq = windowChannelSq[c] / totalWindowFrames.toDouble()
                    energy += channelWeight(c, channelCount) * meanSq
                }
                blockEnergies.add(energy)
            }
            resetWindowAccumulators()
        }

        fun flushPartialBlockIfSubstantial() {
            if (blockEnergies.isEmpty() && totalWindowFrames >= (sampleRateHz * 0.05).toInt()) {
                flushWindowAsBlock()
            }
        }

        fun finalizeResult(): ReplayGainAnalysisResult? {
            return computeGainFromBlockEnergies(blockEnergies, maxPeak)
        }
    }

    companion object {
        const val REFERENCE_LUFS = -18.0
        private const val ABSOLUTE_GATE_LUFS = -70.0
        private const val MAX_CHANNELS = 8
        private const val PCM_24BIT_PACKED = 21
        private const val PCM_32BIT = 22
        private const val SPARSE_ANALYSIS_THRESHOLD_US = 45_000_000L
        private const val SPARSE_WINDOW_COUNT = 48
        private const val WINDOW_SECONDS = 0.4
        private const val CODEC_TIMEOUT_US = 5_000L
        private const val MAX_LINEAR_ITERATIONS = 16_000

        internal fun channelWeight(channelIndex: Int, totalChannels: Int): Double {
            if (totalChannels <= 2) return 1.0
            return when {
                totalChannels >= 6 && channelIndex == 3 -> 0.0 // LFE channel excluded per BS.1770-4.
                channelIndex >= 3 -> 1.41
                else -> 1.0
            }
        }

        internal fun computeGainFromBlockEnergies(
            blockEnergies: List<Double>,
            maxPeak: Float,
        ): ReplayGainAnalysisResult? {
            if (blockEnergies.isEmpty()) return null

            val absThresholdEnergy = 10.0.pow((ABSOLUTE_GATE_LUFS + 0.691) / 10.0)
            var absSum = 0.0
            var absCount = 0
            for (z in blockEnergies) {
                if (z.isFinite() && z > absThresholdEnergy) {
                    absSum += z
                    absCount++
                }
            }
            if (absCount == 0) return null

            val ungatedMean = absSum / absCount.toDouble()
            val ungatedLufs = -0.691 + 10.0 * log10(ungatedMean)
            val relativeGateLufs = ungatedLufs - 10.0
            val relThresholdEnergy = maxOf(
                absThresholdEnergy,
                10.0.pow((relativeGateLufs + 0.691) / 10.0),
            )

            var relSum = 0.0
            var relCount = 0
            for (z in blockEnergies) {
                if (z.isFinite() && z > relThresholdEnergy) {
                    relSum += z
                    relCount++
                }
            }
            val finalMean = if (relCount > 0) relSum / relCount.toDouble() else ungatedMean
            if (finalMean <= 0.0 || !finalMean.isFinite()) return null

            val integratedLufs = -0.691 + 10.0 * log10(finalMean)
            val gainDb = (REFERENCE_LUFS - integratedLufs).toFloat().coerceIn(-18f, 18f)
            // Do not clamp the peak upward: float PCM can exceed 1.0 (pre-amped
            // masters). An artificial ceiling would compute a too-lenient gain
            // ceiling and cause output clipping on loud float files.
            val clampedPeak = if (maxPeak.isFinite() && maxPeak > 0f) maxPeak else 1f
            return ReplayGainAnalysisResult(
                trackGainDb = gainDb,
                trackPeak = clampedPeak,
            )
        }

        fun computeAlbumGainDb(trackGainsDb: List<Float>): Float? {
            val valid = trackGainsDb.filter { it.isFinite() }
            if (valid.isEmpty()) return null
            var powerSum = 0.0
            for (g in valid) {
                powerSum += 10.0.pow((-g.toDouble()) / 10.0)
            }
            val meanPower = powerSum / valid.size.toDouble()
            if (meanPower <= 0.0 || !meanPower.isFinite()) return null
            return (-10.0 * log10(meanPower)).toFloat().coerceIn(-18f, 18f)
        }

        fun resolveEffectiveGainDb(
            track: Track?,
            enabled: Boolean,
            mode: ReplayGainMode,
        ): Float {
            if (!enabled || track == null) return 0f
            val rawGain = when (mode) {
                ReplayGainMode.TRACK -> track.replayGainTrackDb
                ReplayGainMode.ALBUM -> track.replayGainAlbumDb ?: track.replayGainTrackDb
            } ?: return 0f
            if (!rawGain.isFinite()) return 0f

            val peak = track.replayGainTrackPeak
            val peakCeilingDb = if (peak != null && peak.isFinite() && peak > 0f) {
                (-20.0 * log10(peak.toDouble())).toFloat()
            } else {
                Float.POSITIVE_INFINITY
            }
            return minOf(rawGain, peakCeilingDb).coerceIn(-18f, 18f)
        }
    }
}
