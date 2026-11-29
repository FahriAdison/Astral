package com.fahriadison.astral

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.fahriadison.astral.core.audio.VocalInstrumentalAudioProcessor
import com.fahriadison.astral.core.model.VocalInstrumentalConfig
import com.fahriadison.astral.core.updater.AppUpdateStatus
import com.fahriadison.astral.core.updater.GitHubAppUpdater
import com.fahriadison.astral.navigation.isDialogEligibleUpdateStatus
import com.fahriadison.astral.navigation.shouldShowAutoUpdatePopup
import com.fahriadison.astral.navigation.shouldShowPersistentUpdateBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class AstralV085FeaturesTest {

    @Test
    fun vocalProcessor_bypassesNonStereoFormatsAndBitPerfect() {
        val processor = VocalInstrumentalAudioProcessor(initialStftCapable = false)

        val monoOut = processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, monoOut)
        assertFalse(processor.isActive())

        val surroundOut = processor.configure(AudioProcessor.AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT))
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, surroundOut)
        assertFalse(processor.isActive())

        val stereoFormat = AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT)
        val stereoOut = processor.configure(stereoFormat)
        assertEquals(stereoFormat, stereoOut)
        assertTrue(processor.isActive())
        processor.flush()

        val inputSamples = generateSineStereo16(sampleRate = 48_000, frames = 2048, freqHz = 1_000.0, leftGain = 0.5, rightGain = 0.5)
        processor.updateParameters(VocalInstrumentalConfig(instrumentalBalance = 0, voiceFocus = 0))
        val zeroOut = process16BitStereo(processor, inputSamples)
        assertEquals(inputSamples.size, zeroOut.size)
        for (i in inputSamples.indices) {
            assertEquals(inputSamples[i], zeroOut[i])
        }

        processor.updateParameters(VocalInstrumentalConfig(instrumentalBalance = 100, voiceFocus = 0))
        processor.setBitPerfectBypass(true)
        val bypassedOut = process16BitStereo(processor, inputSamples)
        for (i in inputSamples.indices) {
            assertEquals(inputSamples[i], bypassedOut[i])
        }
    }

    @Test
    fun vocalProcessor_instrumentalCancels1kHzCenterPreserving80HzBassAndSides() {
        val processor = VocalInstrumentalAudioProcessor(initialStftCapable = false)
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        processor.updateParameters(VocalInstrumentalConfig(instrumentalBalance = 100, voiceFocus = 0))

        val centerVocal = generateSineStereo16(48_000, frames = 4096, freqHz = 1_000.0, leftGain = 0.5, rightGain = 0.5)
        val outCenterVocal = process16BitStereo(processor, centerVocal)
        val rmsInVocal = rmsRange(centerVocal, startFrame = 1500)
        val rmsOutVocal = rmsRange(outCenterVocal, startFrame = 1500)
        assertTrue("Expected center 1kHz attenuated, in=$rmsInVocal out=$rmsOutVocal", rmsOutVocal < rmsInVocal * 0.20)

        processor.flush()
        val centerBass = generateSineStereo16(48_000, frames = 4096, freqHz = 80.0, leftGain = 0.5, rightGain = 0.5)
        val outCenterBass = process16BitStereo(processor, centerBass)
        val rmsInBass = rmsRange(centerBass, startFrame = 1500)
        val rmsOutBass = rmsRange(outCenterBass, startFrame = 1500)
        assertTrue("Expected <120Hz kick/bass retained, in=$rmsInBass out=$rmsOutBass", rmsOutBass > rmsInBass * 0.70)

        processor.flush()
        val sideSignal = generateSineStereo16(48_000, frames = 2048, freqHz = 1_000.0, leftGain = 0.5, rightGain = -0.5)
        val outSide = process16BitStereo(processor, sideSignal)
        val rmsInSide = rmsRange(sideSignal, startFrame = 500)
        val rmsOutSide = rmsRange(outSide, startFrame = 500)
        assertTrue("Expected stereo sides preserved, in=$rmsInSide out=$rmsOutSide", rmsOutSide > rmsInSide * 0.85)
    }

    @Test
    fun vocalProcessor_voiceFocusSuppresses1kHzSidesPreservingCenterAndSupportsFloatPcm() {
        val processor = VocalInstrumentalAudioProcessor(initialStftCapable = false)
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_16BIT))
        processor.flush()
        processor.updateParameters(VocalInstrumentalConfig(instrumentalBalance = 0, voiceFocus = 100))

        val sideVocalBand = generateSineStereo16(48_000, frames = 4096, freqHz = 1_000.0, leftGain = 0.5, rightGain = -0.5)
        val outSide = process16BitStereo(processor, sideVocalBand)
        val rmsInSide = rmsRange(sideVocalBand, startFrame = 1500)
        val rmsOutSide = rmsRange(outSide, startFrame = 1500)
        assertTrue("Expected side 1kHz suppressed, in=$rmsInSide out=$rmsOutSide", rmsOutSide < rmsInSide * 0.20)

        processor.flush()
        val centerSignal = generateSineStereo16(48_000, frames = 2048, freqHz = 1_000.0, leftGain = 0.5, rightGain = 0.5)
        val outCenter = process16BitStereo(processor, centerSignal)
        val rmsInCenter = rmsRange(centerSignal, startFrame = 500)
        val rmsOutCenter = rmsRange(outCenter, startFrame = 500)
        assertTrue("Expected center vocals preserved, in=$rmsInCenter out=$rmsOutCenter", rmsOutCenter > rmsInCenter * 0.85)

        val floatProcessor = VocalInstrumentalAudioProcessor(initialStftCapable = false)
        val floatFmt = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(floatFmt, floatProcessor.configure(floatFmt))
        floatProcessor.flush()
        floatProcessor.updateParameters(VocalInstrumentalConfig(instrumentalBalance = 50, voiceFocus = 50))
        val inFloatBuf = ByteBuffer.allocateDirect(8 * 64).order(ByteOrder.nativeOrder())
        repeat(64) { i ->
            val v = (0.3 * sin(2.0 * PI * 1_000.0 * i / 44_100.0)).toFloat()
            inFloatBuf.putFloat(v)
            inFloatBuf.putFloat(v * 0.4f)
        }
        inFloatBuf.flip()
        floatProcessor.queueInput(inFloatBuf)
        var totalFloatBytes = floatProcessor.getOutput().remaining()
        floatProcessor.queueEndOfStream()
        totalFloatBytes += floatProcessor.getOutput().remaining()
        assertEquals(8 * 64, totalFloatBytes)
    }

    @Test
    fun updaterAutoPopupRetryIntervalAndPrereleaseSemVerWorkAsExpected() {
        assertEquals(5L * 60L * 1000L, GitHubAppUpdater.nextAutoCheckDelayMs(AppUpdateStatus.ERROR))
        assertEquals(4L * 60L * 60L * 1000L, GitHubAppUpdater.nextAutoCheckDelayMs(AppUpdateStatus.UP_TO_DATE))
        assertEquals(4L * 60L * 60L * 1000L, GitHubAppUpdater.nextAutoCheckDelayMs(AppUpdateStatus.UPDATE_AVAILABLE))

        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.UPDATE_AVAILABLE))
        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.DOWNLOADING))
        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.READY_TO_INSTALL))
        assertTrue(isDialogEligibleUpdateStatus(AppUpdateStatus.NEEDS_INSTALL_PERMISSION))
        assertFalse(isDialogEligibleUpdateStatus(AppUpdateStatus.UP_TO_DATE))
        assertFalse(isDialogEligibleUpdateStatus(AppUpdateStatus.ERROR))

        // Session dismiss ("Nanti") hides for current session only, keeps persistent badge visible.
        assertTrue(
            shouldShowAutoUpdatePopup(
                status = AppUpdateStatus.READY_TO_INSTALL,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dismissedInSessionVersion = null,
                reopenRequested = false,
            ),
        )
        assertFalse(
            shouldShowAutoUpdatePopup(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dismissedInSessionVersion = "0.8.5",
                reopenRequested = false,
            ),
        )
        assertTrue(
            shouldShowPersistentUpdateBadge(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dialogVisible = false,
            ),
        )
        // Tapping persistent badge reopens dialog even after "Nanti".
        assertTrue(
            shouldShowAutoUpdatePopup(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = null,
                dismissedInSessionVersion = "0.8.5",
                reopenRequested = true,
            ),
        )
        // Ignoring explicitly in Settings hides both auto-popup and badge.
        assertFalse(
            shouldShowPersistentUpdateBadge(
                status = AppUpdateStatus.UPDATE_AVAILABLE,
                releaseVersion = "0.8.5",
                ignoredVersion = "0.8.5",
                dialogVisible = false,
            ),
        )

        assertTrue(GitHubAppUpdater.isRemoteVersionNewer("0.8.5-rc.1", "0.8.4"))
        assertTrue(GitHubAppUpdater.isRemoteVersionNewer("0.8.5", "0.8.5-beta.2"))
    }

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

    private fun process16BitStereo(processor: VocalInstrumentalAudioProcessor, input: ShortArray): ShortArray {
        val inBuf = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        for (s in input) {
            inBuf.putShort(s)
        }
        inBuf.flip()
        processor.queueInput(inBuf)
        val firstBuf = processor.getOutput().order(ByteOrder.nativeOrder())
        val firstCount = firstBuf.remaining() / 2
        if (firstCount >= input.size) {
            val out = ShortArray(firstCount)
            for (i in out.indices) {
                out[i] = firstBuf.getShort()
            }
            return out
        }
        processor.queueEndOfStream()
        val tailBuf = processor.getOutput().order(ByteOrder.nativeOrder())
        val tailCount = tailBuf.remaining() / 2
        val out = ShortArray(firstCount + tailCount)
        for (i in 0 until firstCount) {
            out[i] = firstBuf.getShort()
        }
        for (i in 0 until tailCount) {
            out[firstCount + i] = tailBuf.getShort()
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
