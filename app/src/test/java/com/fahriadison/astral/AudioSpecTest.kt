package com.fahriadison.astral

import com.fahriadison.astral.core.model.AudioSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioSpecTest {

    @Test
    fun formatTelemetryLabel_formatsIntegerSampleRateAndBitDepth() {
        val spec = AudioSpec(
            codec = "flac",
            bitDepth = 24,
            sampleRateHz = 48_000,
            bitrateKbps = 1411,
            channelCount = 2,
        )

        assertEquals("FLAC · 24-BIT · 48KHZ · 1411 KBPS", spec.formatTelemetryLabel())
    }

    @Test
    fun formatTelemetryLabel_formatsFractionalSampleRateAndOmitsMissingFields() {
        val spec = AudioSpec(
            codec = "mp3",
            bitDepth = null,
            sampleRateHz = 44_100,
            bitrateKbps = 320,
        )

        assertEquals("MP3 · 44.1KHZ · 320 KBPS", spec.formatTelemetryLabel())
    }
}
