package com.fahriadison.astral

import android.media.AudioFormat
import androidx.media3.common.C
import com.fahriadison.astral.core.audio.BitPerfectRoutingSink
import com.fahriadison.astral.core.audio.NativeAAudioBridge
import com.fahriadison.astral.core.model.AudioOutputRouteType
import com.fahriadison.astral.core.updater.GitHubAppUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AstralV097FeaturesTest {

    @Test
    fun updaterCompleteness_rejectsPartialOrEmptyDownloadsAndAcceptsExactMatch() {
        assertFalse(GitHubAppUpdater.isDownloadComplete(downloadedBytes = 0L, expectedContentLength = 0L))
        assertFalse(GitHubAppUpdater.isDownloadComplete(downloadedBytes = 5_000_000L, expectedContentLength = 10_000_000L))
        assertFalse(GitHubAppUpdater.isDownloadComplete(downloadedBytes = 10_000_001L, expectedContentLength = 10_000_000L))
        assertTrue(GitHubAppUpdater.isDownloadComplete(downloadedBytes = 10_000_000L, expectedContentLength = 10_000_000L))
        assertTrue(GitHubAppUpdater.isDownloadComplete(downloadedBytes = 8_000_000L, expectedContentLength = -1L))
    }

    @Test
    fun updaterShaParsing_prefersReleaseAssetAndFallsBackToReleaseBody() {
        val assetHex = "A".repeat(64)
        val bodyHex = "b".repeat(64)
        val releaseAssetContent = "$assetHex  Astral-v0.9.7-release.apk\n"
        val releaseBody = """
            ## Perubahan
            - Fix stream timeout
            SHA-256 (APK): `$bodyHex`
        """.trimIndent()

        assertEquals(assetHex.lowercase(), GitHubAppUpdater.parseSha256AssetText(releaseAssetContent))
        assertEquals(bodyHex, GitHubAppUpdater.extractExpectedSha256FromBody(releaseBody))
        assertEquals(
            assetHex.lowercase(),
            GitHubAppUpdater.resolveExpectedSha256(releaseAssetContent, releaseBody),
        )
        assertEquals(
            bodyHex,
            GitHubAppUpdater.resolveExpectedSha256(shaAssetText = null, releaseBody = releaseBody),
        )
        assertNull(GitHubAppUpdater.resolveExpectedSha256(shaAssetText = "invalid", releaseBody = "no sha here"))
    }

    @Test
    fun aaudioDrainCheck_waitsUntilHardwareDrainedOrSafetyTimeoutElapsed() {
        val eosRequestedAt = 10_000L
        assertFalse(
            BitPerfectRoutingSink.isNativePlaybackDrained(
                nativeDrained = false,
                eosRequestedAtMs = eosRequestedAt,
                nowElapsedMs = eosRequestedAt + 50L,
            ),
        )
        assertTrue(
            BitPerfectRoutingSink.isNativePlaybackDrained(
                nativeDrained = true,
                eosRequestedAtMs = eosRequestedAt,
                nowElapsedMs = eosRequestedAt + 50L,
            ),
        )
        assertTrue(
            BitPerfectRoutingSink.isNativePlaybackDrained(
                nativeDrained = false,
                eosRequestedAtMs = eosRequestedAt,
                nowElapsedMs = eosRequestedAt + BitPerfectRoutingSink.NATIVE_EOS_DRAIN_TIMEOUT_MS,
            ),
        )
    }

    @Test
    fun usbIntegerNegotiation_avoidsFloatForUsbDacAndPacksFloatSamplesCleanly() {
        val candidatesFromFloat = BitPerfectRoutingSink.selectUsbNativeAAudioCandidates(
            inputPcmEncoding = C.ENCODING_PCM_FLOAT,
            deviceEncodings = intArrayOf(
                AudioFormat.ENCODING_PCM_16BIT,
                AudioFormat.ENCODING_PCM_24BIT_PACKED,
            ),
            sdkInt = 34,
        )
        assertEquals(
            listOf(NativeAAudioBridge.FORMAT_PCM_I24_PACKED, NativeAAudioBridge.FORMAT_PCM_I16),
            candidatesFromFloat.map { it.formatCode },
        )
        assertTrue(candidatesFromFloat.none { it.formatCode == NativeAAudioBridge.FORMAT_PCM_FLOAT })

        val src = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(0.5f)
            putFloat(-1.0f)
            flip()
        }
        val dest = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
        BitPerfectRoutingSink.convertPcmSamplesToNativeTarget(
            source = src,
            inputPcmEncoding = C.ENCODING_PCM_FLOAT,
            targetFormatCode = NativeAAudioBridge.FORMAT_PCM_I16,
            dest = dest,
        )
        dest.flip()
        assertEquals(16384, dest.short.toInt())
        assertEquals(-32768, dest.short.toInt())
    }

    @Test
    fun routeAndApi34Gates_allowFloatOnBluetoothSpeakerAndApi34Mixer() {
        // MAJOR 1: USB plugged in, but active output route is Bluetooth or Speaker -> keep float allowed.
        assertFalse(
            BitPerfectRoutingSink.shouldRejectFloatForUsbNativeAAudio(
                usbBitPerfectEnabled = true,
                pcmEncoding = C.ENCODING_PCM_FLOAT,
                hasUsbDevice = true,
                activeRouteType = AudioOutputRouteType.BLUETOOTH_A2DP,
                hasApi34BitPerfectMixer = false,
                nativeAAudioAvailable = true,
            ),
        )
        assertFalse(
            BitPerfectRoutingSink.shouldRejectFloatForUsbNativeAAudio(
                usbBitPerfectEnabled = true,
                pcmEncoding = C.ENCODING_PCM_FLOAT,
                hasUsbDevice = true,
                activeRouteType = AudioOutputRouteType.SPEAKER,
                hasApi34BitPerfectMixer = false,
                nativeAAudioAvailable = true,
            ),
        )
        // MAJOR 2: Android 14+ Bit-Perfect Mixer supports float -> keep float allowed.
        assertFalse(
            BitPerfectRoutingSink.shouldRejectFloatForUsbNativeAAudio(
                usbBitPerfectEnabled = true,
                pcmEncoding = C.ENCODING_PCM_FLOAT,
                hasUsbDevice = true,
                activeRouteType = AudioOutputRouteType.USB_DAC,
                hasApi34BitPerfectMixer = true,
                nativeAAudioAvailable = true,
            ),
        )
        // Only reject float when active route is USB_DAC and Native AAudio handles output.
        assertTrue(
            BitPerfectRoutingSink.shouldRejectFloatForUsbNativeAAudio(
                usbBitPerfectEnabled = true,
                pcmEncoding = C.ENCODING_PCM_FLOAT,
                hasUsbDevice = true,
                activeRouteType = AudioOutputRouteType.USB_DAC,
                hasApi34BitPerfectMixer = false,
                nativeAAudioAvailable = true,
            ),
        )
    }

    @Test
    fun updaterFailOpen_permitsMissingExpectedShaAndRejectsRealMismatch() {
        val sampleActual = "c".repeat(64)
        assertTrue(GitHubAppUpdater.verifyChecksumOrFailOpen(sampleActual, expectedSha = null))
        assertTrue(GitHubAppUpdater.verifyChecksumOrFailOpen(sampleActual, expectedSha = "C".repeat(64)))
        assertFalse(GitHubAppUpdater.verifyChecksumOrFailOpen(sampleActual, expectedSha = "d".repeat(64)))
    }

    @Test
    fun updaterShaPolicy_failsClosedWhenDeclaredShaAssetFailsToDownloadOrParse() {
        val sampleActual = "e".repeat(64)
        // Declared .sha256 asset failed to download or parse -> must fail closed even if body has SHA or null.
        assertFalse(
            GitHubAppUpdater.verifyChecksumWithPolicy(
                actualSha = sampleActual,
                expectedSha = null,
                shaAssetDeclared = true,
                shaAssetParsed = false,
            ),
        )
        assertFalse(
            GitHubAppUpdater.verifyChecksumWithPolicy(
                actualSha = sampleActual,
                expectedSha = sampleActual,
                shaAssetDeclared = true,
                shaAssetParsed = false,
            ),
        )
        // Declared .sha256 asset parsed and matches -> allowed.
        assertTrue(
            GitHubAppUpdater.verifyChecksumWithPolicy(
                actualSha = sampleActual,
                expectedSha = sampleActual.uppercase(),
                shaAssetDeclared = true,
                shaAssetParsed = true,
            ),
        )
        // No .sha256 asset declared and no changelog SHA -> fail-open preserved.
        assertTrue(
            GitHubAppUpdater.verifyChecksumWithPolicy(
                actualSha = sampleActual,
                expectedSha = null,
                shaAssetDeclared = false,
                shaAssetParsed = false,
            ),
        )
    }
}
