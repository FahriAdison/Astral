package com.fahriadison.astral

import com.fahriadison.astral.core.designsystem.shouldUseCompactMediaDecode
import com.fahriadison.astral.core.designsystem.shouldUseLowRamProfile
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.YtResolvedStream
import com.fahriadison.astral.core.source.InnerTubeClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class AuditFixesV2Test {

    @Test
    fun yt01_parseJsonObjectOrThrow_throwsIOExceptionOnHtmlOrNonObjectJson() {
        val client = InnerTubeClient()

        try {
            client.parseJsonObjectOrThrow("<html><body>Captive Portal</body></html>")
            fail("Expected IOException for HTML response")
        } catch (_: IOException) {
            // Expected so postWithRetry can retry or fail over
        }

        try {
            client.parseJsonObjectOrThrow("[1, 2, 3]")
            fail("Expected IOException for JSON array response")
        } catch (_: IOException) {
            // Expected
        }

        val valid = client.parseJsonObjectOrThrow("""{"videoDetails":{"videoId":"abc123"}}""")
        assertTrue(valid.containsKey("videoDetails"))
    }

    @Test
    fun yt01_parseAudioCandidate_handlesNonPrimitiveFieldsSafely() {
        val client = InnerTubeClient()
        val malformedObj = buildJsonObject {
            put("url", "https://example.com/audio.webm")
            put("mimeType", """audio/webm; codecs="opus"""")
            put("itag", JsonNull)
            put("averageBitrate", buildJsonObject { put("nested", 128000) })
            put("bitrate", JsonPrimitive(128000))
            put("audioSampleRate", JsonArray(listOf(JsonPrimitive(48000))))
            put("audioChannels", JsonNull)
            put("contentLength", buildJsonObject { put("raw", "1024") })
            put("approxDurationMs", JsonNull)
        }

        val candidate = client.parseAudioCandidateForTest(malformedObj)
        assertNotNull(candidate)
        assertEquals(0, candidate!!.itag)
        assertEquals(128, candidate.bitrateKbps)
        assertNull(candidate.sampleRateHz)
        assertNull(candidate.channelCount)
        assertNull(candidate.contentLength)
        assertEquals(0L, candidate.approxDurationMs)
    }

    @Test
    fun yt02_rememberResolvedStream_evictsEarliestExpiringEntryWhenFull() {
        val client = InnerTubeClient()
        val nowMs = System.currentTimeMillis()
        val maxEntries = InnerTubeClient.MAX_STREAM_CACHE_SIZE

        fun sampleStream(id: String, expiresAtMs: Long) = YtResolvedStream(
            url = "https://example.com/$id.webm",
            headers = emptyMap(),
            codec = "opus",
            bitrateKbps = 128,
            sampleRateHz = 48_000,
            channelCount = 2,
            mimeType = "audio/webm",
            clientProfile = "WEB_REMIX",
            expiresAtMs = expiresAtMs,
        )

        val earliestId = "vid-earliest"
        client.rememberResolvedStream(
            key = "$earliestId:${StreamAudioQuality.HIGH.name}",
            stream = sampleStream(earliestId, nowMs + 10_000L),
            nowMs = nowMs,
            expiresAtMs = nowMs + 10_000L,
        )

        for (i in 1 until maxEntries) {
            val id = "vid-$i"
            val exp = nowMs + 60_000L + i * 1_000L
            client.rememberResolvedStream(
                key = "$id:${StreamAudioQuality.HIGH.name}",
                stream = sampleStream(id, exp),
                nowMs = nowMs,
                expiresAtMs = exp,
            )
        }

        // Adding one more entry at capacity should evict earliestId
        val newId = "vid-new"
        val newExp = nowMs + 120_000L
        client.rememberResolvedStream(
            key = "$newId:${StreamAudioQuality.HIGH.name}",
            stream = sampleStream(newId, newExp),
            nowMs = nowMs,
            expiresAtMs = newExp,
        )

        assertNull(client.getCachedAudioStream(earliestId, StreamAudioQuality.HIGH))
        assertNotNull(client.getCachedAudioStream("vid-1", StreamAudioQuality.HIGH))
        assertNotNull(client.getCachedAudioStream(newId, StreamAudioQuality.HIGH))
    }

    @Test
    fun ui01_ramProfile_preserves4GbGpuBlurWhileEnablingCompactMediaDecode() {
        val fourGbBytes = 4_000_000_000L
        val sixGbBytes = 6_000_000_000L

        val isLowRam4Gb = shouldUseLowRamProfile(
            isLowRamDeviceFlag = false,
            memoryClassMb = 256,
            totalMemBytes = fourGbBytes,
        )
        assertFalse(isLowRam4Gb)
        assertTrue(shouldUseCompactMediaDecode(isLowRam = isLowRam4Gb, totalMemBytes = fourGbBytes))
        assertFalse(shouldUseCompactMediaDecode(isLowRam = false, totalMemBytes = sixGbBytes))
        assertTrue(shouldUseCompactMediaDecode(isLowRam = true, totalMemBytes = 0L))
    }
}
