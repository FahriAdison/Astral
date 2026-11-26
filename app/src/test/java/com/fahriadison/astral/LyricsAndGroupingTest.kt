package com.fahriadison.astral

import com.fahriadison.astral.core.audio.ArtworkAccentExtractor
import com.fahriadison.astral.core.audio.LrcParser
import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.LibraryGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsAndGroupingTest {

    @Test
    fun lrcParser_parsesMultiTimestampsOffsetAndActiveLine() {
        val raw = """
            [ar:Astral Artist]
            [offset:500]
            [00:10.00][00:30.50]Chorus line
            [00:20.250]Middle <00:21.00>verse
        """.trimIndent()

        val lines = LrcParser.parse(raw)
        assertEquals(3, lines.size)
        assertEquals(9_500L, lines[0].timeMs)
        assertEquals("Chorus line", lines[0].text)
        assertEquals(19_750L, lines[1].timeMs)
        assertEquals("Middle verse", lines[1].text)
        assertEquals(30_000L, lines[2].timeMs)

        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 5_000L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 15_000L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 25_000L))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 35_000L))
    }

    @Test
    fun libraryGrouping_groupsAlbumsArtistsAndRecursiveFolders() {
        val t1 = track("1", "Alpha", "Artist A", "Album One", "100", 2, "/Music/Jazz/Live")
        val t2 = track("2", "Beta", "Artist A", "Album One", "100", 1, "/Music/Jazz")
        val t3 = track("3", "Gamma", "Artist B", "Album Two", "200", 1, "/Music/Rock")

        val albums = LibraryGrouping.groupAlbums(listOf(t1, t2, t3), AlbumSortOrder.TITLE_ASC)
        assertEquals(2, albums.size)
        assertEquals(listOf("2", "1"), albums[0].tracks.map { it.id })

        val artists = LibraryGrouping.groupArtists(listOf(t1, t2, t3), ArtistSortOrder.TRACK_COUNT_DESC)
        assertEquals("Artist A", artists.first().name)
        assertEquals(2, artists.first().tracks.size)

        val jazzTracks = LibraryGrouping.collectTracksUnderFolder(listOf(t1, t2, t3), "/Music/Jazz")
        assertEquals(listOf("2", "1"), jazzTracks.map { it.id })
    }

    @Test
    fun artworkAccentClamping_rejectsGreyscaleAndClampsNeonSaturation() {
        val grey = (0xFF shl 24) or (0x80 shl 16) or (0x80 shl 8) or 0x80
        assertNull(ArtworkAccentExtractor.clampRgbToObsidianAccent(grey))

        val neonMagenta = (0xFF shl 24) or (0xFF shl 16) or (0x00 shl 8) or 0xFF
        val clamped = ArtworkAccentExtractor.clampRgbToObsidianAccent(neonMagenta)
        assertNotNull(clamped)

        val hsl = ArtworkAccentExtractor.rgbToHsl(clamped!!)
        assertTrue(hsl[1] in 0.24f..0.57f)
        assertTrue(hsl[2] in 0.67f..0.81f)
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String,
        albumId: String,
        trackNum: Int,
        folder: String,
    ): Track {
        return Track(
            id = id,
            sourceId = "local:mediastore",
            uri = "content://audio/$id",
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            durationMs = 180_000L,
            folderPath = folder,
            trackNumber = trackNum,
        )
    }
}
