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
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time stereo mid-side vocal/instrumental balance AudioProcessor.
 * Band-limits center cancellation and side suppression to 200 Hz - 5 kHz, so
 * kick/bass below 200 Hz is untouched. Automatically
 * bypasses on mono/multichannel audio, Bit-Perfect routing, or zeroed sliders.
 */
@OptIn(UnstableApi::class)
class VocalInstrumentalAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var instrumentalBalance: Int = 0

    @Volatile
    private var voiceFocus: Int = 0

    @Volatile
    private var bitPerfectBypass: Boolean = false

    @Volatile
    var configuredChannelCount: Int = 0
        private set

    private var hpfLeft = BiquadFilter()
    private var lpfLeft = BiquadFilter()
    private var hpfRight = BiquadFilter()
    private var lpfRight = BiquadFilter()
    private var configuredSampleRateHz: Int = 0
    private var wasProcessingLastBuffer: Boolean = false
    private var instSmooth: Float = 0f
    private var voiceSmooth: Float = 0f

    fun updateParameters(config: VocalInstrumentalConfig) {
        instrumentalBalance = config.instrumentalBalance.coerceIn(0, 100)
        voiceFocus = config.voiceFocus.coerceIn(0, 100)
    }

    fun setBitPerfectBypass(bypass: Boolean) {
        bitPerfectBypass = bypass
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
        resetFilterStates()
        return inputAudioFormat
    }

    override fun onFlush() {
        resetFilterStates()
        wasProcessingLastBuffer = false
    }

    override fun onReset() {
        resetFilterStates()
        configuredSampleRateHz = 0
        configuredChannelCount = 0
        wasProcessingLastBuffer = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val inst = instrumentalBalance
        val voice = voiceFocus
        val shouldProcess = !bitPerfectBypass &&
            inputAudioFormat.channelCount == STEREO_CHANNELS &&
            (inst > 0 || voice > 0)

        val outBuffer = replaceOutputBuffer(remaining)
        if (!shouldProcess) {
            if (wasProcessingLastBuffer) {
                resetFilterStates()
                wasProcessingLastBuffer = false
            }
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
            resetFilterStates()
            wasProcessingLastBuffer = true
            // First processing buffer after bypass/config: snap to target (no glide lag).
            instSmooth = instTarget
            voiceSmooth = voiceTarget
        } else {
            // One-pole smoothing while streaming continuously (sliders mid-playback)
            // to avoid zipper noise.
            instSmooth += (instTarget - instSmooth) * SMOOTHING_ALPHA
            voiceSmooth += (voiceTarget - voiceSmooth) * SMOOTHING_ALPHA
        }
        val instRatio = instSmooth
        val voiceRatio = voiceSmooth
        val encoding = inputAudioFormat.encoding
        val bytesPerFrame = inputAudioFormat.bytesPerFrame
        if (bytesPerFrame <= 0) {
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }
        val frameCount = remaining / bytesPerFrame
        val leftover = remaining % bytesPerFrame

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

            val outL = sanitizeSample(midOut + sideOut)
            val outR = sanitizeSample(midOut - sideOut)
            writeSampleNormalized(outBuffer, encoding, outL)
            writeSampleNormalized(outBuffer, encoding, outR)
        }
        for (b in 0 until leftover) {
            outBuffer.put(inputBuffer.get())
        }
        outBuffer.flip()
    }

    private fun updateCoefficients(sampleRateHz: Int) {
        val safeRate = sampleRateHz.coerceAtLeast(8_000)
        configuredSampleRateHz = safeRate
        val q = (1.0 / sqrt(2.0))
        val hpfCutoff = VOCAL_LOW_HZ.coerceAtMost(safeRate * 0.40)
        val lpfCutoff = VOCAL_HIGH_HZ.coerceAtMost(safeRate * 0.42)
        hpfLeft.setHighPass(safeRate.toDouble(), hpfCutoff, q)
        hpfRight.setHighPass(safeRate.toDouble(), hpfCutoff, q)
        lpfLeft.setLowPass(safeRate.toDouble(), lpfCutoff, q)
        lpfRight.setLowPass(safeRate.toDouble(), lpfCutoff, q)
    }

    private fun resetFilterStates() {
        hpfLeft.reset()
        lpfLeft.reset()
        hpfRight.reset()
        lpfRight.reset()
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
    }
}

/**
 * Thread-safe controller mirroring [AstralEqualizerController] for persisting and applying
 * real-time Karaoke & Vocal mid-side parameters while honoring Bit-Perfect bypass.
 */
@OptIn(UnstableApi::class)
class VocalInstrumentalController(
    private val preferencesRepository: UserPreferencesRepository,
    val audioProcessor: VocalInstrumentalAudioProcessor = VocalInstrumentalAudioProcessor(),
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> },
    )
    private val effectMutex = Mutex()

    private val _config = MutableStateFlow(VocalInstrumentalConfig())
    val config: StateFlow<VocalInstrumentalConfig> = _config.asStateFlow()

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
