package com.fahriadison.astral

import com.fahriadison.astral.core.audio.AudioSpecExtractor
import com.fahriadison.astral.core.audio.WaveformExtractor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AudioEngineCodecTest {

    @Test
    fun parseFlacStreamInfo_extracts96kHz24BitStereo() {
        val bytes = ByteArray(42)
        bytes[0] = 'f'.code.toByte()
        bytes[1] = 'L'.code.toByte()
        bytes[2] = 'a'.code.toByte()
        bytes[3] = 'C'.code.toByte()
        bytes[4] = 0x00 // STREAMINFO block (type 0)
        // STREAMINFO offset 8 + 10 = 18: 96000 Hz (0x17700), 2 ch (1), 24-bit (23 = 0b10111)
        bytes[18] = 0x17
        bytes[19] = 0x70
        bytes[20] = 0x03
        bytes[21] = 0x70

        val parsed = AudioSpecExtractor.parseFlacStreamInfo(bytes)
        assertNotNull(parsed)
        assertEquals(96_000, parsed?.sampleRateHz)
        assertEquals(2, parsed?.channelCount)
        assertEquals(24, parsed?.bitDepth)
    }

    @Test
    fun parseWavFormatHeader_extracts48kHz24BitStereo() {
        val wav = ByteArray(44)
        "RIFF".encodeToByteArray().copyInto(wav, 0)
        wav[4] = 36
        "WAVE".encodeToByteArray().copyInto(wav, 8)
        "fmt ".encodeToByteArray().copyInto(wav, 12)
        wav[16] = 16 // PCM fmt chunk size
        wav[20] = 1 // PCM format
        wav[22] = 2 // 2 channels
        // 48000 = 0x0000BB80 LE
        wav[24] = 0x80.toByte()
        wav[25] = 0xBB.toByte()
        wav[34] = 24 // 24-bit

        val parsed = AudioSpecExtractor.parseWavFormatHeader(wav)
        assertNotNull(parsed)
        assertEquals(48_000, parsed?.sampleRateHz)
        assertEquals(2, parsed?.channelCount)
        assertEquals(24, parsed?.bitDepth)
    }

    @Test
    fun waveformFloat32LeRoundTripAndNormalization_preserveShape() {
        val rawPeaks = floatArrayOf(0f, 0.25f, 0.5f, 1.0f)
        val normalized = WaveformExtractor.normalizeAmplitudes(rawPeaks)
        val encoded = WaveformExtractor.encodeFloat32Le(normalized)
        val decoded = WaveformExtractor.decodeFloat32Le(encoded)

        assertEquals(16, encoded.size)
        assertArrayEquals(normalized, decoded, 0.0001f)
        assertEquals(1.0f, decoded[3], 0.0001f)
    }
}
