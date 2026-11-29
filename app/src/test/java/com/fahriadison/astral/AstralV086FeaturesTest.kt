package com.fahriadison.astral

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.fahriadison.astral.core.audio.VocalDspMode
import com.fahriadison.astral.core.audio.VocalInstrumentalAudioProcessor
import com.fahriadison.astral.core.audio.shouldUseStftPrecision
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.core.model.VocalInstrumentalConfig
import com.fahriadison.astral.feature.library.mergeMissingTrackDurations
import com.fahriadison.astral.widget.resolveEffectivePlayingState
import com.fahriadison.astral.widget.widgetArtworkTargetPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class AstralV086FeaturesTest {

    @Test
    fun hybridCapabilitySelection_respectsLowRamAndCoreCount() {
        assertFalse(shouldUseStftPrecision(isLowRamDevice = true, cpuCores = 8))
        assertFalse(shouldUseStftPrecision(isLowRamDevice = false, cpuCores = 2))
        assertFalse(shouldUseStftPrecision(isLowRamDevice = false, cpuCores = 3))
        assertTrue(shouldUseStftPrecision(isLowRamDevice = false, cpuCores = 4))
        assertTrue(shouldUseStftPrecision(isLowRamDevice = false, cpuCores = 8))

        val lowRamProcessor = VocalInstrumentalAudioProcessor(initialStftCapable = false)
        assertEquals(VocalDspMode.NAIVE_MID_SIDE, lowRamProcessor.activeMode)
        assertEquals("efisien", lowRamProcessor.activeMode.label)

        val capableProcessor = VocalInstrumentalAudioProcessor(initialStftCapable = true)
        assertEquals(VocalDspMode.STFT_PER_BIN, capableProcessor.activeMode)
        assertEquals("presisi", capableProcessor.activeMode.label)
    }

    @Test
    fun stftPerBin_cancelsCenterVocalsPreservesHardPannedLowBassAndSides() {
        val processor = VocalInstrumentalAudioProcessor(initialStftCapable = true)
        val format = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        assertEquals(format, processor.configure(format))
        processor.flush()
        processor.updateParameters(VocalInstrumentalConfig(instrumentalBalance = 100, voiceFocus = 0))

        val centerVocal = generateSineStereo16(48_000, frames = 8192, freqHz = 1_500.0, leftGain = 0.4, rightGain = 0.4)
        val outVocal = processFullWithEos16(processor, centerVocal)
        assertEquals(centerVocal.size, outVocal.size)
        val vocalInRms = rmsRange(centerVocal, startFrame = 2048)
        val vocalOutRms = rmsRange(outVocal, startFrame = 2048)
        assertTrue(
            "Expected STFT to suppress center 1.5kHz vocals, in=$vocalInRms out=$vocalOutRms",
            vocalOutRms < vocalInRms * 0.15,
        )

        processor.flush()
        val pannedGuitar = generateSineStereo16(48_000, frames = 8192, freqHz = 1_500.0, leftGain = 0.4, rightGain = 0.05)
        val outGuitar = processFullWithEos16(processor, pannedGuitar)
        val guitarInRms = rmsRange(pannedGuitar, startFrame = 2048)
        val guitarOutRms = rmsRange(outGuitar, startFrame = 2048)
        assertTrue(
            "Expected STFT to keep hard-panned stereo instrument, in=$guitarInRms out=$guitarOutRms",
            guitarOutRms > guitarInRms * 0.85,
        )

        processor.flush()
        val kickLow = generateSineStereo16(48_000, frames = 8192, freqHz = 80.0, leftGain = 0.4, rightGain = 0.4)
        val outKick = processFullWithEos16(processor, kickLow)
        val kickInRms = rmsRange(kickLow, startFrame = 2048)
        val kickOutRms = rmsRange(outKick, startFrame = 2048)
        assertTrue(
            "Expected STFT to retain 80Hz kick/bass, in=$kickInRms out=$kickOutRms",
            kickOutRms > kickInRms * 0.85,
        )

        processor.flush()
        val midBass = generateSineStereo16(48_000, frames = 8192, freqHz = 120.0, leftGain = 0.4, rightGain = 0.4)
        val outMidBass = processFullWithEos16(processor, midBass)
        val midBassInRms = rmsRange(midBass, startFrame = 2048)
        val midBassOutRms = rmsRange(outMidBass, startFrame = 2048)
        assertTrue(
            "Expected <150Hz add-back to keep 120Hz kick punch, in=$midBassInRms out=$midBassOutRms",
            midBassOutRms > midBassInRms * 0.70,
        )
    }

    @Test
    fun stftRuntimeFallback_switchesToNaiveAfter3SecondsOver60PercentBudget() {
        var fakeClockNs = 1_000_000_000L
        val transitions = mutableListOf<VocalDspMode>()
        val processor = VocalInstrumentalAudioProcessor(
            initialStftCapable = true,
            nanoTimeProvider = { fakeClockNs },
            onModeChanged = { mode -> transitions += mode },
        )
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))

        // 512 / 48000 = 10.67 ms hop duration; 60% budget = 6.4 ms. Report sustained 8.5 ms.
        repeat(15) {
            fakeClockNs += 150_000_000L
            processor.recordStftHopTiming(elapsedNs = 8_500_000L, sampleRateHz = 48_000)
        }
        assertEquals(VocalDspMode.STFT_PER_BIN, processor.activeMode)
        assertTrue(transitions.isEmpty())

        // Cross 3.0 seconds of continuous overload -> auto-fallback must activate.
        fakeClockNs += 1_200_000_000L
        processor.recordStftHopTiming(elapsedNs = 8_500_000L, sampleRateHz = 48_000)
        assertEquals(VocalDspMode.NAIVE_MID_SIDE, processor.activeMode)
        assertEquals(listOf(VocalDspMode.NAIVE_MID_SIDE), transitions)
    }

    @Test
    fun mergeMissingTrackDurations_backfillsOnlyMissingAndPreservesFields() {
        val original = listOf(
            fakeTrack(id = "ytm:a", durationMs = 210_000L, isFavorite = true),
            fakeTrack(id = "ytm:b", durationMs = 0L, isFavorite = true),
            fakeTrack(id = "ytm:c", durationMs = 0L, isFavorite = false),
        )

        val noUpdate = mergeMissingTrackDurations(
            tracks = original,
            cachedById = mapOf(
                "ytm:a" to fakeTrack(id = "ytm:a", durationMs = 999_000L),
                "ytm:b" to fakeTrack(id = "ytm:b", durationMs = 0L),
            ),
        )
        assertSame(original, noUpdate)

        val resolved = mergeMissingTrackDurations(
            tracks = original,
            cachedById = mapOf(
                "ytm:a" to fakeTrack(id = "ytm:a", durationMs = 999_000L, isFavorite = false),
                "ytm:b" to fakeTrack(id = "ytm:b", durationMs = 185_000L, isFavorite = false),
            ),
        )
        assertEquals(210_000L, resolved[0].durationMs)
        assertEquals(185_000L, resolved[1].durationMs)
        assertTrue(resolved[1].isFavorite)
        assertEquals(0L, resolved[2].durationMs)
    }

    @Test
    fun widgetHelpers_respectLowRamArtTargetAndServiceRunningState() {
        assertEquals(96, widgetArtworkTargetPx(isLowRamDevice = true))
        assertEquals(160, widgetArtworkTargetPx(isLowRamDevice = false))
        assertFalse(resolveEffectivePlayingState(persistedPlaying = true, serviceRunning = false))
        assertFalse(resolveEffectivePlayingState(persistedPlaying = false, serviceRunning = true))
        assertTrue(resolveEffectivePlayingState(persistedPlaying = true, serviceRunning = true))
    }

    private fun fakeTrack(
        id: String,
        durationMs: Long,
        isFavorite: Boolean = false,
    ): Track = Track(
        id = id,
        sourceId = "online:ytmusic",
        uri = "astral://ytmusic/track/${id.removePrefix("ytm:")}",
        title = "Title $id",
        artist = "Artist",
        album = "Album",
        albumId = "alb:$id",
        durationMs = durationMs,
        folderPath = "",
        isFavorite = isFavorite,
        source = TrackSource.ONLINE,
    )

    private fun generateSineStereo16(
        sampleRate: Int,
        frames: Int,
        freqHz: Double,
        leftGain: Double,
        rightGain: Double,
    ): ShortArray {
        val out = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val s = sin(2.0 * PI * freqHz * i / sampleRate.toDouble())
            out[i * 2] = (s * leftGain * 32767.0).toInt().toShort()
            out[i * 2 + 1] = (s * rightGain * 32767.0).toInt().toShort()
        }
        return out
    }

    private fun processFullWithEos16(
        processor: VocalInstrumentalAudioProcessor,
        input: ShortArray,
    ): ShortArray {
        val inBuf = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        for (s in input) {
            inBuf.putShort(s)
        }
        inBuf.flip()
        processor.queueInput(inBuf)
        val first = processor.getOutput().order(ByteOrder.nativeOrder())
        processor.queueEndOfStream()
        val tail = processor.getOutput().order(ByteOrder.nativeOrder())
        val firstCount = first.remaining() / 2
        val tailCount = tail.remaining() / 2
        val out = ShortArray(firstCount + tailCount)
        for (i in 0 until firstCount) {
            out[i] = first.getShort()
        }
        for (i in 0 until tailCount) {
            out[firstCount + i] = tail.getShort()
        }
        return out
    }

    private fun rmsRange(samples: ShortArray, startFrame: Int): Double {
        var sumSq = 0.0
        var count = 0
        val startIdx = (startFrame * 2).coerceAtLeast(0)
        for (i in startIdx until samples.size) {
            val v = samples[i] / 32768.0
            sumSq += v * v
            count++
        }
        return if (count == 0) 0.0 else sqrt(sumSq / count)
    }
}
