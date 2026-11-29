package com.fahriadison.astral

import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.YtResolvedStream
import com.fahriadison.astral.core.source.InnerTubeClient
import com.fahriadison.astral.core.source.InnerTubeParser
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV083FeaturesTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun innerTubeParser_extractsDurationFromSimpleTextFixedColumnAndTwoRowSubtitle() {
        assertEquals(222_000L, InnerTubeParser.parseDurationTextToMs("3:42"))
        assertEquals(3_725_000L, InnerTubeParser.parseDurationTextToMs("1:02:05"))
        assertEquals(255_000L, InnerTubeParser.parseDurationMsFromSubtitle("Song • Nova • 4:15"))

        val searchJson = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {}
              },
              "items": [
                {
                  "musicResponsiveListItemRenderer": {
                    "playlistItemData": { "videoId": "vid123" },
                    "flexColumns": [
                      {
                        "musicResponsiveListItemFlexColumnRenderer": {
                          "text": { "runs": [ { "text": "Eclipse" } ] }
                        }
                      },
                      {
                        "musicResponsiveListItemFlexColumnRenderer": {
                          "text": { "runs": [ { "text": "Orbital" } ] }
                        }
                      }
                    ],
                    "fixedColumns": [
                      {
                        "musicResponsiveListItemFixedColumnRenderer": {
                          "text": { "simpleText": "3:42" }
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val parsedSearch = InnerTubeParser.parseSearchPage(json.parseToJsonElement(searchJson) as JsonObject)
        assertEquals(1, parsedSearch.tracks.size)
        assertEquals(222_000L, parsedSearch.tracks.first().durationMs)
    }

    @Test
    fun innerTubeClient_seedAndExpireStreamCacheByTtl() {
        val client = InnerTubeClient()
        val nowMs = 1_700_000_000_000L
        val activeStream = YtResolvedStream(
            url = "https://example.googlevideo.com/videoplayback?expire=1700001800",
            headers = mapOf("User-Agent" to "Astral"),
            codec = "OPUS",
            bitrateKbps = 128,
            sampleRateHz = 48_000,
            channelCount = 2,
            mimeType = "audio/webm",
            clientProfile = "VISIONOS",
            durationMs = 240_000L,
            expiresAtMs = System.currentTimeMillis() + 300_000L,
        )
        assertTrue(client.seedCachedStream("v1", StreamAudioQuality.HIGH, activeStream))
        val hit = client.getCachedAudioStream("v1", StreamAudioQuality.HIGH)
        assertNotNull(hit)
        assertEquals(240_000L, hit?.durationMs)

        val encoded = Json.encodeToString(activeStream)
        val decoded = Json.decodeFromString<YtResolvedStream>(encoded)
        assertEquals(activeStream.expiresAtMs, decoded.expiresAtMs)

        val expiredStream = activeStream.copy(expiresAtMs = nowMs - 1_000L)
        assertFalse(client.seedCachedStream("v2", StreamAudioQuality.HIGH, expiredStream, nowMs = nowMs))
        assertNull(client.getCachedAudioStream("v2", StreamAudioQuality.HIGH))
    }
}
