package com.fahriadison.astral

import com.fahriadison.astral.core.model.AudioPipelineStatus
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.EqConstants
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.feature.player.ArtistNavTarget
import com.fahriadison.astral.feature.player.buildStatsForNerdsLines
import com.fahriadison.astral.feature.player.parseClampedEqGain
import com.fahriadison.astral.feature.player.resolveArtistNavTarget
import com.fahriadison.astral.feature.player.sanitizeEqNumericInput
import com.fahriadison.astral.feature.playlists.filterPlaylistTracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV087FeaturesTest {

    @Test
    fun eqNumericInput_sanitizesAndClampsForBandsAndPreamp() {
        assertEquals("+3.5", sanitizeEqNumericInput(" +3,5abc "))
        assertEquals("-4", sanitizeEqNumericInput("-4"))
        assertEquals("3.59", sanitizeEqNumericInput("3.5.9"))

        assertEquals(3.0f, parseClampedEqGain("3", EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
        assertEquals(-4.0f, parseClampedEqGain("-4", EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
        assertEquals(3.5f, parseClampedEqGain("+3.5", EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
        assertEquals(15.0f, parseClampedEqGain("99", EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
        assertEquals(-15.0f, parseClampedEqGain("-99", EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))

        assertEquals(12.0f, parseClampedEqGain("20", EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB))
        assertEquals(-12.0f, parseClampedEqGain("-20", EqConstants.MIN_PREAMP_DB, EqConstants.MAX_PREAMP_DB))
        assertNull(parseClampedEqGain("-", EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
        assertNull(parseClampedEqGain("", EqConstants.MIN_BAND_GAIN_DB, EqConstants.MAX_BAND_GAIN_DB))
    }

    @Test
    fun playlistFilter_filtersByLocalTitleOrArtistOnly() {
        val tracks = listOf(
            fakeTrack(id = "1", title = "Paranoid Android", artist = "Radiohead"),
            fakeTrack(id = "2", title = "Nights", artist = "Frank Ocean"),
            fakeTrack(id = "3", title = "Karma Police", artist = "Radiohead"),
        )
        assertSame(tracks, filterPlaylistTracks(tracks, "   "))

        val byArtist = filterPlaylistTracks(tracks, "radio")
        assertEquals(listOf("1", "3"), byArtist.map { it.id })

        val byTitle = filterPlaylistTracks(tracks, "nights")
        assertEquals(listOf("2"), byTitle.map { it.id })

        assertTrue(filterPlaylistTracks(tracks, "nonexistent").isEmpty())
    }

    @Test
    fun nowPlayingArtistTarget_andStatsForNerdsWorkCleanly() {
        val ytTrack = fakeTrack(
            id = "ytm:abc",
            sourceId = "online:ytmusic",
            uri = "astral://ytmusic/track/abc",
            title = "Song",
            artist = "Artist YT",
            artistBrowseId = "UC1234",
            source = TrackSource.ONLINE,
        )
        assertEquals(ArtistNavTarget.YtBrowse("UC1234"), resolveArtistNavTarget(ytTrack))

        val localTrack = fakeTrack(id = "local:1", title = "Track", artist = "NIKI")
        assertEquals(ArtistNavTarget.LocalArtist("NIKI"), resolveArtistNavTarget(localTrack))

        val unknownTrack = fakeTrack(id = "local:2", title = "Track", artist = "Unknown Artist")
        assertNull(resolveArtistNavTarget(unknownTrack))

        val lines = buildStatsForNerdsLines(
            track = localTrack,
            activeAudioSpec = AudioSpec(
                codec = "flac",
                bitDepth = 24,
                sampleRateHz = 96_000,
                bitrateKbps = 2_800,
                channelCount = 2,
            ),
            pipeline = AudioPipelineStatus(
                decoderName = "c2.android.flac.decoder",
                audioTrackSampleRateHz = 96_000,
                audioTrackEncoding = "PCM_FLOAT",
                audioTrackChannels = 2,
                bufferSizeBytes = 32_768,
                bufferDurationMs = 85,
                outputTransportLabel = "USB DAC",
            ),
        ).toMap()

        assertEquals("FLAC · 24-bit · PCM_FLOAT · 2ch", lines["Format"])
        assertEquals("96 kHz · 2800 kbps", lines["Rate / Bitrate"])
        assertEquals("85 ms · 32 KB", lines["Buffer / Latency"])
        assertEquals("c2.android.flac.decoder", lines["Decoder"])
        assertEquals("USB DAC", lines["Output"])
    }

    private fun fakeTrack(
        id: String,
        title: String,
        artist: String,
        sourceId: String = "local:default",
        uri: String = "content://media/external/audio/media/$id",
        artistBrowseId: String? = null,
        source: TrackSource = TrackSource.LOCAL,
    ): Track = Track(
        id = id,
        sourceId = sourceId,
        uri = uri,
        title = title,
        artist = artist,
        album = "Album",
        albumId = "alb:$id",
        durationMs = 180_000L,
        folderPath = "",
        source = source,
        artistBrowseId = artistBrowseId,
    )
}
