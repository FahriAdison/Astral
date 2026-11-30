package com.fahriadison.astral

import com.fahriadison.astral.core.audio.AstralEqualizerController
import com.fahriadison.astral.core.audio.BitPerfectRoutingSink
import com.fahriadison.astral.core.audio.LrcParser
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.model.LyricLine
import com.fahriadison.astral.core.model.LyricsResult
import com.fahriadison.astral.core.model.LyricsSource
import com.fahriadison.astral.core.model.UsbDacTransportMode
import com.fahriadison.astral.core.model.selectLyricsForTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV090FeaturesTest {

    @Test
    fun lrcParser_deduplicatesExactDuplicateTimestampAndTextLines() {
        val raw = """
            [00:12.00]Baris pertama
            [00:12.00]Baris pertama
            [00:12.00]Harmoni kedua
            [00:30.50]Baris pertama
        """.trimIndent()

        val parsed = LrcParser.parse(raw)

        assertEquals(3, parsed.size)
        assertEquals(12_000L, parsed[0].timeMs)
        assertEquals("Baris pertama", parsed[0].text)
        assertEquals(12_000L, parsed[1].timeMs)
        assertEquals("Harmoni kedua", parsed[1].text)
        assertEquals(30_500L, parsed[2].timeMs)
        assertEquals("Baris pertama", parsed[2].text)
    }

    @Test
    fun selectLyricsForTrack_suppressesStaleRestoredTrackLyrics() {
        val trackALyrics = LyricsResult(
            lines = listOf(LyricLine(1_000L, "Lirik lagu A")),
            source = LyricsSource.LOCAL_LRC,
            isSynced = true,
            trackId = "track-a",
        )

        val suppressedForTrackB = selectLyricsForTrack(trackALyrics, "track-b")
        assertTrue(suppressedForTrackB.lines.isEmpty())
        assertEquals(LyricsSource.NONE, suppressedForTrackB.source)

        val suppressedForNull = selectLyricsForTrack(trackALyrics, null)
        assertTrue(suppressedForNull.lines.isEmpty())

        val matched = selectLyricsForTrack(trackALyrics, "track-a")
        assertEquals(1, matched.lines.size)
        assertEquals("Lirik lagu A", matched.lines.first().text)

        val unscopedFixture = LyricsResult(
            lines = listOf(LyricLine(500L, "Fixture")),
            source = LyricsSource.EMBEDDED_SYNCED,
            isSynced = true,
        )
        assertEquals(1, selectLyricsForTrack(unscopedFixture, "track-b").lines.size)
    }

    @Test
    fun equalizerHeadroom_brickwallLimiterAndGainCapsPreventClipping() {
        assertTrue(AstralEqualizerController.LIMITER_RATIO >= 50f)
        assertTrue(AstralEqualizerController.LIMITER_ATTACK_TIME_MS <= 0.2f)
        assertTrue(AstralEqualizerController.LIMITER_THRESHOLD_DB <= -1.0f)

        assertEquals(0f, AstralEqualizerController.computeBoostGainDb(200, bitPerfectBypass = true, hasLimiter = true), 0.001f)
        assertEquals(6.02f, AstralEqualizerController.computeBoostGainDb(250, bitPerfectBypass = false, hasLimiter = true), 0.001f)
        assertEquals(3f, AstralEqualizerController.computeBoostGainDb(250, bitPerfectBypass = false, hasLimiter = false), 0.001f)

        val stackedInputDb = AstralEqualizerController.computeSafeTotalInputGainDb(
            preampDb = 12f,
            rgGainDb = 6f,
            boostGainDb = 6.02f,
        )
        assertEquals(AstralEqualizerController.MAX_SAFE_TOTAL_INPUT_GAIN_DB, stackedInputDb, 0.001f)

        val legacyGainDb = AstralEqualizerController.computeLegacyBandGainDb(
            bandGainDb = 10f,
            preampDb = 6f,
            rgGainDb = 2f,
            boostGainDb = 3f,
        )
        assertEquals(AstralEqualizerController.MAX_LEGACY_NET_GAIN_DB, legacyGainDb, 0.001f)
    }

    @Test
    fun bitPerfectRoutingSink_requiresWiredRouteResetOnHeadsetTransition() {
        assertTrue(
            BitPerfectRoutingSink.requiresWiredRouteReset(
                snapshotRouteType = AudioOutputRouteType.WIRED_HEADSET,
                isBtHiRes = false,
                internalDevicePinned = true,
                activeMode = UsbDacTransportMode.NORMAL_MIXER,
            ),
        )
        assertTrue(
            BitPerfectRoutingSink.requiresWiredRouteReset(
                snapshotRouteType = AudioOutputRouteType.WIRED_HEADSET,
                isBtHiRes = false,
                internalDevicePinned = false,
                activeMode = UsbDacTransportMode.USB_LEGACY_FALLBACK,
            ),
        )
        assertFalse(
            BitPerfectRoutingSink.requiresWiredRouteReset(
                snapshotRouteType = AudioOutputRouteType.WIRED_HEADSET,
                isBtHiRes = false,
                internalDevicePinned = false,
                activeMode = UsbDacTransportMode.NORMAL_MIXER,
            ),
        )
        assertFalse(
            BitPerfectRoutingSink.requiresWiredRouteReset(
                snapshotRouteType = AudioOutputRouteType.USB_DAC,
                isBtHiRes = false,
                internalDevicePinned = true,
                activeMode = UsbDacTransportMode.BIT_PERFECT_MIXER,
            ),
        )
        assertFalse(
            BitPerfectRoutingSink.requiresWiredRouteReset(
                snapshotRouteType = AudioOutputRouteType.BLUETOOTH_A2DP,
                isBtHiRes = true,
                internalDevicePinned = true,
                activeMode = UsbDacTransportMode.NORMAL_MIXER,
            ),
        )
    }
}
