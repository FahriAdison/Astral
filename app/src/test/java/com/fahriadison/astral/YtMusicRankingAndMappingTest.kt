package com.fahriadison.astral

import com.fahriadison.astral.core.database.OnlineTrackEntity
import com.fahriadison.astral.core.model.StreamAudioQuality
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.core.source.InnerTubeClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtMusicRankingAndMappingTest {

    @Test
    fun rankCandidatesForQuality_prefersOpusWithinCapAndFallsBackToM4a() {
        val client = InnerTubeClient()
        val opus251 = InnerTubeClient.AudioCandidate(
            url = "https://example.googlevideo.com/251",
            itag = 251,
            mimeType = "audio/webm",
            codec = "OPUS",
            isOpus = true,
            isM4a = false,
            bitrateKbps = 138,
            sampleRateHz = 48_000,
            channelCount = 2,
            contentLength = 4_000_000L,
        )
        val opus250 = opus251.copy(
            url = "https://example.googlevideo.com/250",
            itag = 250,
            bitrateKbps = 68,
        )
        val m4a140 = opus251.copy(
            url = "https://example.googlevideo.com/140",
            itag = 140,
            mimeType = "audio/mp4",
            codec = "AAC",
            isOpus = false,
            isM4a = true,
            bitrateKbps = 130,
            sampleRateHz = 44_100,
        )
        val m4a139 = m4a140.copy(
            url = "https://example.googlevideo.com/139",
            itag = 139,
            bitrateKbps = 49,
        )

        val highRanked = client.rankCandidatesForQuality(
            listOf(m4a140, opus250, opus251, m4a139),
            StreamAudioQuality.HIGH,
        )
        assertEquals(251, highRanked[0].itag)
        assertEquals(140, highRanked[1].itag)

        val lowRanked = client.rankCandidatesForQuality(
            listOf(m4a140, opus250, opus251, m4a139),
            StreamAudioQuality.LOW,
        )
        assertEquals(250, lowRanked[0].itag)
        assertEquals(139, lowRanked[1].itag)

        // When only high-bitrate Opus exists above LOW cap (72 kbps), fallback includes lowest candidate instead of empty.
        val overCapFallback = client.rankCandidatesForQuality(
            listOf(opus251, m4a140),
            StreamAudioQuality.LOW,
        )
        assertEquals(140, overCapFallback.single().itag)
    }

    @Test
    fun onlineTrackEntityAndTrackFlags_distinguishYtMusicAndPrivateServers() {
        val ytEntity = OnlineTrackEntity(
            id = "ytm:dQw4w9WgXcQ",
            serverId = OnlineTrackEntity.YT_MUSIC_SERVER_ID,
            serverName = "YouTube Music",
            remoteTrackId = "dQw4w9WgXcQ",
            title = "Midnight Test",
            artist = "Test Artist",
            album = "Test Album",
            albumId = "ytm:album:MPREb_123",
            durationMs = 200_000L,
            trackNumber = 1,
            sizeBytes = 0L,
            mimeType = "audio/webm",
            artworkUri = "https://lh3.googleusercontent.com/art=w544-h544",
            codec = "YT STREAM",
            bitDepth = null,
            sampleRateHz = null,
            bitrateKbps = null,
            channelCount = null,
            cachedAtEpochMs = 1_700_000_000_000L,
            isFavorite = true,
            artistBrowseId = "UC1234",
            albumBrowseId = "MPREb_123",
        )
        val ytDomain = ytEntity.toDomain()
        assertTrue(ytDomain.isOnline)
        assertTrue(ytDomain.isYouTubeMusic)
        assertEquals(TrackSource.ONLINE, ytDomain.source)
        assertEquals("astral://ytmusic/track/dQw4w9WgXcQ", ytDomain.uri)
        assertEquals("UC1234", ytDomain.artistBrowseId)
        assertEquals("MPREb_123", ytDomain.albumBrowseId)
        assertTrue(ytDomain.isFavorite)

        val remoteDomain = ytEntity.copy(
            id = "srv1:42",
            serverId = "srv1",
            serverName = "Home Navidrome",
            remoteTrackId = "42",
        ).toDomain()
        assertTrue(remoteDomain.isOnline)
        assertFalse(remoteDomain.isYouTubeMusic)
        assertEquals("astral://remote/srv1/42", remoteDomain.uri)

        val localTrack = Track(
            id = "1",
            sourceId = "local:mediastore",
            uri = "content://media/external/audio/media/1",
            title = "Local",
            artist = "Local Artist",
            album = "Local Album",
            albumId = "1",
            durationMs = 100_000L,
            folderPath = "/Music",
        )
        assertFalse(localTrack.isOnline)
        assertFalse(localTrack.isYouTubeMusic)
    }
}
