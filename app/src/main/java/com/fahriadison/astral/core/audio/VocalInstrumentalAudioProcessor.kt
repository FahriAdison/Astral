package com.fahriadison.astral.core.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.VocalInstrumentalConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jtransforms.fft.FloatFFT_1D
import pl.edu.icm.jlargearrays.ConcurrencyUtils
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class VocalDspMode(val label: String) {
    STFT_PER_BIN("presisi"),
    NAIVE_MID_SIDE("efisien"),
}

/**
 * Pure capability check: STFT per-bin processing runs only on devices with >= 4 CPU cores
 * and non-low-RAM classification; constrained devices use lightweight naive mid-side IIR.
 */
fun shouldUseStftPrecision(
    isLowRamDevice: Boolean,
    cpuCores: Int = Runtime.getRuntime().availableProcessors(),
): Boolean = !isLowRamDevice && cpuCores >= 4

/**
 * Real-time stereo Karaoke & Vocal AudioProcessor with hybrid engines:
 * - [VocalDspMode.STFT_PER_BIN]: N=2048, hop=512, sqrt-Hann analysis/synthesis OLA,
 *   per-bin panning+phase center scoring across 100 Hz - 12 kHz with soft mask and
 *   < 150 Hz original mid restoration for punchy bass/kick.
 * - [VocalDspMode.NAIVE_MID_SIDE]: zero-latency 200 Hz - 5 kHz biquad mid-side cancellation.
 *
 * Automatically selects engine by device capability, falls back to [VocalDspMode.NAIVE_MID_SIDE]
 * at runtime if STFT exceeds 60% of the hop time budget continuously for 3 seconds, and
 * bypasses bit-accurately on non-stereo audio, Bit-Perfect routing, or zeroed sliders.
 */
@OptIn(UnstableApi::class)
class VocalInstrumentalAudioProcessor(
    initialStftCapable: Boolean = shouldUseStftPrecision(isLowRamDevice = false),
    private val nanoTimeProvider: () -> Long = System::nanoTime,
    private val onModeChanged: ((VocalDspMode) -> Unit)? = null,
) : BaseAudioProcessor() {

    @Volatile
    private var instrumentalBalance: Int = 0

    @Volatile
    private var voiceFocus: Int = 0

    @Volatile
    private var bitPerfectBypass: Boolean = false

    @Volatile
    private var hardwareStftCapable: Boolean = initialStftCapable

    @Volatile
    private var runtimeFallbackToNaive: Boolean = false

    @Volatile
    var activeMode: VocalDspMode = if (initialStftCapable) {
        VocalDspMode.STFT_PER_BIN
    } else {
        VocalDspMode.NAIVE_MID_SIDE
    }
        private set

    @Volatile
    var configuredChannelCount: Int = 0
        private set

    private val hpfLeft = BiquadFilter()
    private val lpfLeft = BiquadFilter()
    private val hpfRight = BiquadFilter()
    private val lpfRight = BiquadFilter()
    private val origLowMidLpf = BiquadFilter()
    private val stftLowMidLpf = BiquadFilter()

    // Lazy STFT engine allocated only when capable so low-RAM / <4-core devices avoid FFT memory.
    private var stftEngine: StftVocalEngine? = null
    private var configuredSampleRateHz: Int = 0
    private var wasProcessingLastBuffer: Boolean = false
    private var usingStftStream: Boolean = false
    private var instSmooth: Float = 0f
    private var voiceSmooth: Float = 0f
    private var lastInstRatio: Float = 0f
    private var lastVoiceRatio: Float = 0f

    // Runtime CPU budget watchdog state (60% of hop duration sustained for 3 seconds -> naive fallback).
    private var avgHopNs: Double = 0.0
    private var overloadStartNs: Long = -1L

    fun updateParameters(config: VocalInstrumentalConfig) {
        instrumentalBalance = config.instrumentalBalance.coerceIn(0, 100)
        voiceFocus = config.voiceFocus.coerceIn(0, 100)
    }

    fun setBitPerfectBypass(bypass: Boolean) {
        bitPerfectBypass = bypass
    }

    fun configureHardwareCapability(
        isLowRamDevice: Boolean,
        cpuCores: Int = Runtime.getRuntime().availableProcessors(),
    ) {
        hardwareStftCapable = shouldUseStftPrecision(isLowRamDevice, cpuCores)
        refreshActiveMode()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        configuredChannelCount = inputAudioFormat.channelCount
        if (inputAudioFormat.channelCount != STEREO_CHANNELS) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val supported = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_FLOAT,
            -> true
            else -> false
        }
        if (!supported || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        updateCoefficients(inputAudioFormat.sampleRate)
        resetDspStates()
        return inputAudioFormat
    }

    override fun onFlush() {
        resetDspStates()
        wasProcessingLastBuffer = false
        usingStftStream = false
    }

    override fun onReset() {
        resetDspStates()
        configuredSampleRateHz = 0
        configuredChannelCount = 0
        wasProcessingLastBuffer = false
        usingStftStream = false
        runtimeFallbackToNaive = false
        refreshActiveMode()
    }

    override fun onQueueEndOfStream() {
        if (!usingStftStream) return
        val engine = stftEngine ?: return
        val bytesPerFrame = inputAudioFormat.bytesPerFrame
        val encoding = inputAudioFormat.encoding
        if (bytesPerFrame <= 0 || encoding == C.ENCODING_INVALID) return
        val remainingFrames = engine.remainingFramesToDrain()
        if (remainingFrames <= 0) return

        val outBuffer = replaceOutputBuffer(remainingFrames * bytesPerFrame)
        engine.drainRemaining(
            instRatio = lastInstRatio,
            voiceRatio = lastVoiceRatio,
            sampleRateHz = configuredSampleRateHz.coerceAtLeast(8_000),
            onFrame = { l, r ->
                writeSampleNormalized(outBuffer, encoding, sanitizeSample(l))
                writeSampleNormalized(outBuffer, encoding, sanitizeSample(r))
            },
        )
        outBuffer.flip()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val inst = instrumentalBalance
        val voice = voiceFocus
        val shouldProcess = !bitPerfectBypass &&
            inputAudioFormat.channelCount == STEREO_CHANNELS &&
            (inst > 0 || voice > 0)

        if (!shouldProcess) {
            if (wasProcessingLastBuffer) {
                resetDspStates()
                wasProcessingLastBuffer = false
                usingStftStream = false
            }
            val outBuffer = replaceOutputBuffer(remaining)
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val bytesPerFrame = inputAudioFormat.bytesPerFrame
        if (bytesPerFrame <= 0) {
            val outBuffer = replaceOutputBuffer(remaining)
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val instTarget = inst / 100f
        val voiceTarget = voice / 100f
        if (!wasProcessingLastBuffer) {
            if (configuredSampleRateHz != inputAudioFormat.sampleRate && inputAudioFormat.sampleRate > 0) {
                updateCoefficients(inputAudioFormat.sampleRate)
            }
            resetDspStates()
            wasProcessingLastBuffer = true
            instSmooth = instTarget
            voiceSmooth = voiceTarget
        } else {
            instSmooth += (instTarget - instSmooth) * SMOOTHING_ALPHA
            voiceSmooth += (voiceTarget - voiceSmooth) * SMOOTHING_ALPHA
        }
        val instRatio = instSmooth
        val voiceRatio = voiceSmooth
        lastInstRatio = instRatio
        lastVoiceRatio = voiceRatio

        val encoding = inputAudioFormat.encoding
        val frameCount = remaining / bytesPerFrame
        val leftover = remaining % bytesPerFrame
        val useStftNow = inst > 0 && activeMode == VocalDspMode.STFT_PER_BIN

        if (!useStftNow) {
            // Drain any pending STFT tail cleanly once if falling back mid-stream.
            val engine = stftEngine
            val pendingTail = if (usingStftStream && engine != null) engine.remainingFramesToDrain() else 0
            val outBuffer = replaceOutputBuffer((pendingTail + frameCount) * bytesPerFrame + leftover)
            if (pendingTail > 0 && engine != null) {
                engine.drainRemaining(
                    instRatio = instRatio,
                    voiceRatio = voiceRatio,
                    sampleRateHz = configuredSampleRateHz.coerceAtLeast(8_000),
                    onFrame = { l, r ->
                        writeSampleNormalized(outBuffer, encoding, sanitizeSample(l))
                        writeSampleNormalized(outBuffer, encoding, sanitizeSample(r))
                    },
                )
                engine.reset()
            }
            usingStftStream = false
            processNaiveFrames(
                inputBuffer = inputBuffer,
                outBuffer = outBuffer,
                encoding = encoding,
                frameCount = frameCount,
                leftover = leftover,
                instRatio = instRatio,
                voiceRatio = voiceRatio,
            )
            outBuffer.flip()
            return
        }

        usingStftStream = true
        val engine = stftEngine ?: StftVocalEngine(
            origLowMidLpf = origLowMidLpf,
            stftLowMidLpf = stftLowMidLpf,
            voiceSideProcessor = ::applyVoiceFocusSample,
        ).also { stftEngine = it }

        val emitFrames = engine.computeEmitFramesForInput(frameCount)
        val outBuffer = replaceOutputBuffer(emitFrames * bytesPerFrame + leftover)
        val sampleRateHz = configuredSampleRateHz.coerceAtLeast(8_000)

        for (i in 0 until frameCount) {
            val l = readSampleNormalized(inputBuffer, encoding)
            val r = readSampleNormalized(inputBuffer, encoding)
            engine.pushSample(
                left = l,
                right = r,
                instRatio = instRatio,
                voiceRatio = voiceRatio,
                sampleRateHz = sampleRateHz,
                onFrame = { outL, outR ->
                    writeSampleNormalized(outBuffer, encoding, sanitizeSample(outL))
                    writeSampleNormalized(outBuffer, encoding, sanitizeSample(outR))
                },
                onHopMeasured = { elapsedNs ->
                    checkStftBudget(elapsedNs, sampleRateHz)
                },
            )
        }
        for (b in 0 until leftover) {
            outBuffer.put(inputBuffer.get())
        }
        outBuffer.flip()
    }

    private fun processNaiveFrames(
        inputBuffer: ByteBuffer,
        outBuffer: ByteBuffer,
        encoding: Int,
        frameCount: Int,
        leftover: Int,
        instRatio: Float,
        voiceRatio: Float,
    ) {
        for (i in 0 until frameCount) {
            val l = readSampleNormalized(inputBuffer, encoding)
            val r = readSampleNormalized(inputBuffer, encoding)
            val lVocal = lpfLeft.process(hpfLeft.process(l))
            val rVocal = lpfRight.process(hpfRight.process(r))

            val mid = 0.5f * (l + r)
            val side = 0.5f * (l - r)
            val midVocal = 0.5f * (lVocal + rVocal)
            val sideVocal = 0.5f * (lVocal - rVocal)

            val midOut = mid - instRatio * midVocal
            val sideOut = side - voiceRatio * sideVocal

            writeSampleNormalized(outBuffer, encoding, sanitizeSample(midOut + sideOut))
            writeSampleNormalized(outBuffer, encoding, sanitizeSample(midOut - sideOut))
        }
        for (b in 0 until leftover) {
            outBuffer.put(inputBuffer.get())
        }
    }

    private fun applyVoiceFocusSample(l: Float, r: Float, voiceRatio: Float): PairResult {
        if (voiceRatio <= 0f) return PairResult.set(l, r)
        val lVocal = lpfLeft.process(hpfLeft.process(l))
        val rVocal = lpfRight.process(hpfRight.process(r))
        val mid = 0.5f * (l + r)
        val side = 0.5f * (l - r)
        val sideVocal = 0.5f * (lVocal - rVocal)
        val sideOut = side - voiceRatio * sideVocal
        return PairResult.set(mid + sideOut, mid - sideOut)
    }

    internal fun recordStftHopTiming(elapsedNs: Long, sampleRateHz: Int = configuredSampleRateHz.coerceAtLeast(48_000)) {
        checkStftBudget(elapsedNs, sampleRateHz)
    }

    private fun checkStftBudget(elapsedNs: Long, sampleRateHz: Int) {
        if (runtimeFallbackToNaive) return
        val safeRate = sampleRateHz.coerceAtLeast(8_000)
        val hopDurationNs = (STFT_HOP_SIZE.toDouble() / safeRate.toDouble()) * 1_000_000_000.0
        val budget60Ns = hopDurationNs * RUNTIME_BUDGET_FRACTION

        avgHopNs = if (avgHopNs <= 0.0) {
            elapsedNs.toDouble()
        } else {
            avgHopNs * (1.0 - TIMING_EMA_ALPHA) + elapsedNs.toDouble() * TIMING_EMA_ALPHA
        }

        val nowNs = nanoTimeProvider()
        if (avgHopNs > budget60Ns) {
            if (overloadStartNs < 0L) {
                overloadStartNs = nowNs
            } else if (nowNs - overloadStartNs >= RUNTIME_OVERLOAD_WINDOW_NS) {
                runtimeFallbackToNaive = true
                refreshActiveMode()
            }
        } else {
            overloadStartNs = -1L
        }
    }

    private fun refreshActiveMode() {
        val next = if (hardwareStftCapable && !runtimeFallbackToNaive) {
            VocalDspMode.STFT_PER_BIN
        } else {
            VocalDspMode.NAIVE_MID_SIDE
        }
        if (activeMode != next) {
            activeMode = next
            onModeChanged?.invoke(next)
        }
    }

    private fun updateCoefficients(sampleRateHz: Int) {
        val safeRate = sampleRateHz.coerceAtLeast(8_000)
        configuredSampleRateHz = safeRate
        val q = 1.0 / sqrt(2.0)
        val hpfCutoff = VOCAL_LOW_HZ.coerceAtMost(safeRate * 0.40)
        val lpfCutoff = VOCAL_HIGH_HZ.coerceAtMost(safeRate * 0.42)
        hpfLeft.setHighPass(safeRate.toDouble(), hpfCutoff, q)
        hpfRight.setHighPass(safeRate.toDouble(), hpfCutoff, q)
        lpfLeft.setLowPass(safeRate.toDouble(), lpfCutoff, q)
        lpfRight.setLowPass(safeRate.toDouble(), lpfCutoff, q)

        val lowBassCutoff = STFT_BASS_RESTORE_HZ.coerceAtMost(safeRate * 0.35)
        origLowMidLpf.setLowPass(safeRate.toDouble(), lowBassCutoff, q)
        stftLowMidLpf.setLowPass(safeRate.toDouble(), lowBassCutoff, q)
    }

    private fun resetDspStates() {
        hpfLeft.reset()
        lpfLeft.reset()
        hpfRight.reset()
        lpfRight.reset()
        origLowMidLpf.reset()
        stftLowMidLpf.reset()
        stftEngine?.reset()
        avgHopNs = 0.0
        overloadStartNs = -1L
    }

    private fun readSampleNormalized(buf: ByteBuffer, encoding: Int): Float {
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> buf.getShort() / 32768f
            C.ENCODING_PCM_FLOAT -> buf.getFloat()
            C.ENCODING_PCM_24BIT -> {
                val b0 = buf.get().toInt() and 0xFF
                val b1 = buf.get().toInt() and 0xFF
                val b2 = buf.get().toInt()
                val raw = (b2 shl 16) or (b1 shl 8) or b0
                raw / 8_388_608f
            }
            C.ENCODING_PCM_32BIT -> buf.getInt() / 2_147_483_648f
            else -> 0f
        }
    }

    private fun writeSampleNormalized(buf: ByteBuffer, encoding: Int, value: Float) {
        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                val pcm = (value * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                buf.putShort(pcm)
            }
            C.ENCODING_PCM_FLOAT -> buf.putFloat(value)
            C.ENCODING_PCM_24BIT -> {
                val pcm = (value * 8_388_607f).toInt().coerceIn(-8_388_608, 8_388_607)
                buf.put((pcm and 0xFF).toByte())
                buf.put(((pcm shr 8) and 0xFF).toByte())
                buf.put(((pcm shr 16) and 0xFF).toByte())
            }
            C.ENCODING_PCM_32BIT -> {
                val pcm = (value * 2_147_483_647.0).toLong().coerceIn(-2_147_483_648L, 2_147_483_647L).toInt()
                buf.putInt(pcm)
            }
        }
    }

    private fun sanitizeSample(value: Float): Float {
        if (!value.isFinite()) return 0f
        return value.coerceIn(-1f, 1f)
    }

    /**
     * Reusable pre-allocated container for returning a stereo sample pair without boxing.
     */
    private object PairResult {
        var left: Float = 0f
        var right: Float = 0f

        fun set(l: Float, r: Float): PairResult {
            left = l
            right = r
            return this
        }
    }

    private inner class StftVocalEngine(
        private val origLowMidLpf: BiquadFilter,
        private val stftLowMidLpf: BiquadFilter,
        private val voiceSideProcessor: (Float, Float, Float) -> PairResult,
    ) {
        private val fft = FloatFFT_1D(STFT_FFT_SIZE.toLong())
        private val window = FloatArray(STFT_FFT_SIZE) { i ->
            sqrt(0.5 * (1.0 - cos(2.0 * PI * i / STFT_FFT_SIZE))).toFloat()
        }

        // Pre-allocated working buffers (zero heap allocation inside streaming hops).
        private val inDelayL = FloatArray(STFT_FFT_SIZE)
        private val inDelayR = FloatArray(STFT_FFT_SIZE)
        private val fftL = FloatArray(STFT_FFT_SIZE * 2)
        private val fftR = FloatArray(STFT_FFT_SIZE * 2)
        private val olaL = FloatArray(STFT_FFT_SIZE)
        private val olaR = FloatArray(STFT_FFT_SIZE)

        private var hopFill: Int = 0
        private var discardHopsRemaining: Int = STFT_LATENCY_HOPS
        private var totalIngestedFrames: Long = 0L
        private var totalEmittedFrames: Long = 0L

        init {
            // Pin JLargeArrays to a single worker path on caller thread to prevent pool spawns.
            try {
                ConcurrencyUtils.setNumberOfThreads(1)
            } catch (_: Throwable) {
            }
        }

        fun reset() {
            inDelayL.fill(0f)
            inDelayR.fill(0f)
            fftL.fill(0f)
            fftR.fill(0f)
            olaL.fill(0f)
            olaR.fill(0f)
            hopFill = 0
            discardHopsRemaining = STFT_LATENCY_HOPS
            totalIngestedFrames = 0L
            totalEmittedFrames = 0L
        }

        fun computeEmitFramesForInput(newFrames: Int): Int {
            val totalHops = (hopFill + newFrames) / STFT_HOP_SIZE
            val emittedHops = (totalHops - discardHopsRemaining).coerceAtLeast(0)
            return emittedHops * STFT_HOP_SIZE
        }

        fun remainingFramesToDrain(): Int =
            (totalIngestedFrames - totalEmittedFrames).toInt().coerceAtLeast(0)

        inline fun pushSample(
            left: Float,
            right: Float,
            instRatio: Float,
            voiceRatio: Float,
            sampleRateHz: Int,
            onFrame: (Float, Float) -> Unit,
            onHopMeasured: (Long) -> Unit,
        ) {
            inDelayL[STFT_LATENCY_SAMPLES + hopFill] = left
            inDelayR[STFT_LATENCY_SAMPLES + hopFill] = right
            hopFill++
            totalIngestedFrames++
            if (hopFill == STFT_HOP_SIZE) {
                val t0 = nanoTimeProvider()
                val emitted = runHop(
                    instRatio = instRatio,
                    voiceRatio = voiceRatio,
                    sampleRateHz = sampleRateHz,
                    maxEmitCount = STFT_HOP_SIZE,
                    onFrame = onFrame,
                )
                val elapsed = nanoTimeProvider() - t0
                if (emitted) {
                    onHopMeasured(elapsed)
                }
                hopFill = 0
            }
        }

        inline fun drainRemaining(
            instRatio: Float,
            voiceRatio: Float,
            sampleRateHz: Int,
            onFrame: (Float, Float) -> Unit,
        ) {
            var guard = 0
            while (totalEmittedFrames < totalIngestedFrames && guard < STFT_FFT_SIZE * 2) {
                inDelayL[STFT_LATENCY_SAMPLES + hopFill] = 0f
                inDelayR[STFT_LATENCY_SAMPLES + hopFill] = 0f
                hopFill++
                guard++
                if (hopFill == STFT_HOP_SIZE) {
                    val remaining = (totalIngestedFrames - totalEmittedFrames).toInt()
                        .coerceIn(0, STFT_HOP_SIZE)
                    runHop(
                        instRatio = instRatio,
                        voiceRatio = voiceRatio,
                        sampleRateHz = sampleRateHz,
                        maxEmitCount = remaining,
                        onFrame = onFrame,
                    )
                    hopFill = 0
                }
            }
            reset()
        }

        private inline fun runHop(
            instRatio: Float,
            voiceRatio: Float,
            sampleRateHz: Int,
            maxEmitCount: Int,
            onFrame: (Float, Float) -> Unit,
        ): Boolean {
            for (n in 0 until STFT_FFT_SIZE) {
                val w = window[n]
                fftL[n] = inDelayL[n] * w
                fftR[n] = inDelayR[n] * w
            }
            // realForwardFull expects real input in [0 until N], outputs interleaved complex pairs [0 until 2*N].
            fft.realForwardFull(fftL)
            fft.realForwardFull(fftR)

            val binHzStep = sampleRateHz.toFloat() / STFT_FFT_SIZE.toFloat()
            val halfN = STFT_FFT_SIZE / 2
            for (k in 1 until halfN) {
                val binHz = k * binHzStep
                if (binHz < STFT_MASK_MIN_HZ || binHz > STFT_MASK_MAX_HZ) continue

                val reIdx = 2 * k
                val imIdx = reIdx + 1
                val reL = fftL[reIdx]
                val imL = fftL[imIdx]
                val reR = fftR[reIdx]
                val imR = fftR[imIdx]

                val magL = sqrt(reL * reL + imL * imL)
                val magR = sqrt(reR * reR + imR * imR)
                val maxMag = max(magL, magR)
                if (maxMag <= 1e-9f) continue

                val minMag = min(magL, magR)
                val r = minMag / maxMag
                val denom = magL * magR
                val phi = if (denom > 1e-12f) {
                    val cosPhi = ((reL * reR + imL * imR) / denom).coerceIn(-1f, 1f)
                    acos(cosPhi)
                } else {
                    PI.toFloat()
                }
                val centerScore = r * (1f - phi / PI.toFloat())
                val mask = if (centerScore <= STFT_SCORE_LOW) {
                    1f
                } else if (centerScore >= STFT_SCORE_HIGH) {
                    0f
                } else {
                    val t = (centerScore - STFT_SCORE_LOW) / (STFT_SCORE_HIGH - STFT_SCORE_LOW)
                    1f - (t * t * (3f - 2f * t))
                }
                val gain = 1f - (1f - mask) * instRatio

                fftL[reIdx] = reL * gain
                fftL[imIdx] = imL * gain
                fftR[reIdx] = reR * gain
                fftR[imIdx] = imR * gain

                // Apply matching gain to conjugate bin (N - k) so IFFT imaginary component cancels cleanly.
                val conjReIdx = 2 * (STFT_FFT_SIZE - k)
                val conjImIdx = conjReIdx + 1
                fftL[conjReIdx] *= gain
                fftL[conjImIdx] *= gain
                fftR[conjReIdx] *= gain
                fftR[conjImIdx] *= gain
            }

            fft.complexInverse(fftL, true)
            fft.complexInverse(fftR, true)

            for (n in 0 until STFT_FFT_SIZE) {
                val w = window[n]
                olaL[n] += fftL[2 * n] * w
                olaR[n] += fftR[2 * n] * w
            }

            var didEmit = false
            if (discardHopsRemaining > 0) {
                discardHopsRemaining--
            } else {
                didEmit = true
                // sqrt-Hann squared across 4x overlap sums to exactly 2.0 -> 0.5f normalizes to unity.
                for (i in 0 until STFT_HOP_SIZE) {
                    val origL = inDelayL[i]
                    val origR = inDelayR[i]
                    val stftL = olaL[i] * STFT_OLA_NORM
                    val stftR = olaR[i] * STFT_OLA_NORM

                    val origMidLow = origLowMidLpf.process(0.5f * (origL + origR))
                    val stftMidLow = stftLowMidLpf.process(0.5f * (stftL + stftR))
                    val bassRestore = (origMidLow - stftMidLow) * instRatio
                    val restoredL = stftL + bassRestore
                    val restoredR = stftR + bassRestore

                    val outPair = if (voiceRatio > 0f) {
                        voiceSideProcessor(restoredL, restoredR, voiceRatio)
                    } else {
                        PairResult.set(restoredL, restoredR)
                    }
                    if (i < maxEmitCount) {
                        onFrame(outPair.left, outPair.right)
                        totalEmittedFrames++
                    }
                }
            }

            // Slide input delay and OLA accumulators by one hop.
            System.arraycopy(inDelayL, STFT_HOP_SIZE, inDelayL, 0, STFT_LATENCY_SAMPLES)
            System.arraycopy(inDelayR, STFT_HOP_SIZE, inDelayR, 0, STFT_LATENCY_SAMPLES)
            inDelayL.fill(0f, STFT_LATENCY_SAMPLES, STFT_FFT_SIZE)
            inDelayR.fill(0f, STFT_LATENCY_SAMPLES, STFT_FFT_SIZE)

            System.arraycopy(olaL, STFT_HOP_SIZE, olaL, 0, STFT_LATENCY_SAMPLES)
            System.arraycopy(olaR, STFT_HOP_SIZE, olaR, 0, STFT_LATENCY_SAMPLES)
            olaL.fill(0f, STFT_LATENCY_SAMPLES, STFT_FFT_SIZE)
            olaR.fill(0f, STFT_LATENCY_SAMPLES, STFT_FFT_SIZE)

            return didEmit
        }
    }

    private class BiquadFilter {
        private var b0: Float = 1f
        private var b1: Float = 0f
        private var b2: Float = 0f
        private var a1: Float = 0f
        private var a2: Float = 0f
        private var z1: Float = 0f
        private var z2: Float = 0f

        fun setLowPass(sampleRate: Double, cutoffHz: Double, q: Double) {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (((1.0 - cosW0) * 0.5) / a0).toFloat()
            b1 = ((1.0 - cosW0) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setHighPass(sampleRate: Double, cutoffHz: Double, q: Double) {
            val w0 = 2.0 * PI * cutoffHz / sampleRate
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (((1.0 + cosW0) * 0.5) / a0).toFloat()
            b1 = (-(1.0 + cosW0) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * cosW0) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun process(input: Float): Float {
            val out = b0 * input + z1
            var nextZ1 = b1 * input - a1 * out + z2
            var nextZ2 = b2 * input - a2 * out
            if (nextZ1 in -1e-24f..1e-24f) nextZ1 = 0f
            if (nextZ2 in -1e-24f..1e-24f) nextZ2 = 0f
            z1 = nextZ1
            z2 = nextZ2
            return out
        }

        fun reset() {
            z1 = 0f
            z2 = 0f
        }
    }

    companion object {
        private const val STEREO_CHANNELS = 2
        private const val VOCAL_LOW_HZ = 200.0
        private const val VOCAL_HIGH_HZ = 5_000.0
        private const val SMOOTHING_ALPHA = 0.2f

        private const val STFT_FFT_SIZE = 2048
        private const val STFT_HOP_SIZE = 512
        private const val STFT_LATENCY_HOPS = (STFT_FFT_SIZE / STFT_HOP_SIZE) - 1
        private const val STFT_LATENCY_SAMPLES = STFT_FFT_SIZE - STFT_HOP_SIZE
        private const val STFT_OLA_NORM = 0.5f
        private const val STFT_MASK_MIN_HZ = 100f
        private const val STFT_MASK_MAX_HZ = 12_000f
        private const val STFT_BASS_RESTORE_HZ = 150.0
        private const val STFT_SCORE_LOW = 0.55f
        private const val STFT_SCORE_HIGH = 0.75f

        private const val RUNTIME_BUDGET_FRACTION = 0.60
        private const val TIMING_EMA_ALPHA = 0.15
        private const val RUNTIME_OVERLOAD_WINDOW_NS = 3_000_000_000L
    }
}

/**
 * Thread-safe controller mirroring [AstralEqualizerController] for persisting and applying
 * real-time Karaoke & Vocal parameters while honoring Bit-Perfect bypass and DSP engine mode.
 */
@OptIn(UnstableApi::class)
class VocalInstrumentalController(
    private val preferencesRepository: UserPreferencesRepository,
    isLowRamDevice: Boolean = false,
    cpuCores: Int = Runtime.getRuntime().availableProcessors(),
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> },
    )
    private val effectMutex = Mutex()

    private val _config = MutableStateFlow(VocalInstrumentalConfig())
    val config: StateFlow<VocalInstrumentalConfig> = _config.asStateFlow()

    private val _dspMode = MutableStateFlow(
        if (shouldUseStftPrecision(isLowRamDevice, cpuCores)) {
            VocalDspMode.STFT_PER_BIN
        } else {
            VocalDspMode.NAIVE_MID_SIDE
        },
    )
    val dspMode: StateFlow<VocalDspMode> = _dspMode.asStateFlow()

    val audioProcessor: VocalInstrumentalAudioProcessor = VocalInstrumentalAudioProcessor(
        initialStftCapable = shouldUseStftPrecision(isLowRamDevice, cpuCores),
        onModeChanged = { nextMode -> _dspMode.value = nextMode },
    )

    @Volatile
    private var bitPerfectBypass: Boolean = false

    init {
        scope.launch {
            preferencesRepository.vocalInstrumentalConfigFlow
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { stored ->
                    val normalized = normalize(stored)
                    _config.value = normalized
                    effectMutex.withLock {
                        audioProcessor.updateParameters(normalized)
                    }
                }
        }
    }

    fun setBitPerfectBypass(bypass: Boolean) {
        if (bitPerfectBypass == bypass) return
        bitPerfectBypass = bypass
        // Synchronous volatile write: the audio thread must observe bypass
        // immediately, otherwise buffers get processed with the wrong config.
        audioProcessor.setBitPerfectBypass(bypass)
    }

    fun updateLivePreview(config: VocalInstrumentalConfig) {
        val normalized = normalize(config)
        _config.value = normalized
        scope.launch {
            effectMutex.withLock {
                audioProcessor.updateParameters(normalized)
            }
        }
    }

    fun commitConfig(config: VocalInstrumentalConfig) {
        val normalized = normalize(config)
        _config.value = normalized
        scope.launch {
            effectMutex.withLock {
                audioProcessor.updateParameters(normalized)
            }
            preferencesRepository.setVocalInstrumentalConfig(normalized)
        }
    }

    fun reset() {
        commitConfig(VocalInstrumentalConfig())
    }

    private fun normalize(config: VocalInstrumentalConfig): VocalInstrumentalConfig =
        VocalInstrumentalConfig(
            instrumentalBalance = config.instrumentalBalance.coerceIn(0, 100),
            voiceFocus = config.voiceFocus.coerceIn(0, 100),
        )
}
