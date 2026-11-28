package com.fahriadison.astral

import com.fahriadison.astral.core.audio.ReplayGainAnalyzer
import com.fahriadison.astral.core.model.ReplayGainMode
import com.fahriadison.astral.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ReplayGainAnalyzerTest {

    @Test
    fun loudnessAccumulator_measures1kHzStereoSineNearExpectedGain() {
        val sampleRate = 48_000
        val frames = (sampleRate * 1.2).toInt()
        val amplitude = 0.2f
        val interleaved = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val sample = (amplitude * sin(2.0 * PI * 997.0 * i / sampleRate)).toFloat()
            interleaved[i * 2] = sample
            interleaved[i * 2 + 1] = sample
        }

        val acc = ReplayGainAnalyzer.LoudnessAccumulator(
            initialSampleRate = sampleRate,
            initialChannels = 2,
        )
        acc.feedFloatSamples(interleaved, frames)
        val result = acc.finalizeResult()

        assertNotNull(result)
        val measured = result!!
        assertEquals(amplitude, measured.trackPeak, 0.02f)
        assertTrue(
            "Expected gain in -4.8..-2.0 dB, got ${measured.trackGainDb}",
            measured.trackGainDb in -4.8f..-2.0f,
        )
    }

    @Test
    fun loudnessAccumulator_silenceBelowAbsoluteGateReturnsNull() {
        val sampleRate = 48_000
        val frames = sampleRate
        val tiny = FloatArray(frames * 2) { 1e-5f }

        val acc = ReplayGainAnalyzer.LoudnessAccumulator(sampleRate, 2)
        acc.feedFloatSamples(tiny, frames)
        assertNull(acc.finalizeResult())
    }

    @Test
    fun computeAlbumGainDb_powerAveragesTrackGains() {
        val equal = ReplayGainAnalyzer.computeAlbumGainDb(listOf(-4.0f, -4.0f))
        assertNotNull(equal)
        assertEquals(-4.0f, equal!!, 0.01f)

        val weighted = ReplayGainAnalyzer.computeAlbumGainDb(listOf(-10.0f, 0.0f))
        assertNotNull(weighted)
        assertEquals(-7.40f, weighted!!, 0.05f)
        assertNull(ReplayGainAnalyzer.computeAlbumGainDb(emptyList()))
    }

    @Test
    fun resolveEffectiveGainDb_respectsEnabledModeAndPeakCeiling() {
        val track = Track(
            id = "rg1",
            sourceId = "local:mediastore",
            uri = "content://media/external/audio/media/1",
            title = "Loudness Test",
            artist = "Tester",
            album = "Test Album",
            albumId = "alb1",
            durationMs = 180_000L,
            folderPath = "/Music",
            replayGainTrackDb = 6.0f,
            replayGainTrackPeak = 0.8f,
            replayGainAlbumDb = -2.5f,
        )

        assertEquals(0f, ReplayGainAnalyzer.resolveEffectiveGainDb(track, enabled = false, ReplayGainMode.TRACK), 0.001f)
        assertEquals(-2.5f, ReplayGainAnalyzer.resolveEffectiveGainDb(track, enabled = true, ReplayGainMode.ALBUM), 0.001f)

        // +6.0 dB with 0.8 peak (~1.94 dB headroom) must clamp below clipping ceiling.
        val resolvedTrackGain = ReplayGainAnalyzer.resolveEffectiveGainDb(track, enabled = true, ReplayGainMode.TRACK)
        assertTrue("Expected peak-clamped gain <= 1.95 dB, got $resolvedTrackGain", resolvedTrackGain in 1.85f..1.95f)
    }

    private fun ReplayGainAnalyzer.LoudnessAccumulator.feedFloatSamples(
        interleaved: FloatArray,
        frameCount: Int,
    ) {
        val buffer = java.nio.ByteBuffer
            .allocate(interleaved.size * 4)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (sample in interleaved) buffer.putFloat(sample)
        buffer.flip()
        feedBuffer(buffer, 0, buffer.capacity(), android.media.AudioFormat.ENCODING_PCM_FLOAT)
    }
}
