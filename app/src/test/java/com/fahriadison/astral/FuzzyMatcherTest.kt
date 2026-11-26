package com.fahriadison.astral

import com.fahriadison.astral.core.model.AlbumSummary
import com.fahriadison.astral.core.model.ArtistSummary
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.FuzzyMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyMatcherTest {

    @Test
    fun search_groupsTracksAlbumsArtistsAndHandlesMinorTypos() {
        val t1 = Track(
            id = "1",
            sourceId = "local",
            uri = "content://1",
            title = "Midnight Resonance",
            artist = "Nils Frahm",
            album = "Spaces",
            albumId = "10",
            durationMs = 240_000L,
            folderPath = "/Music/Ambient",
        )
        val t2 = Track(
            id = "2",
            sourceId = "local",
            uri = "content://2",
            title = "Morning Echo",
            artist = "Olafur Arnalds",
            album = "Re:member",
            albumId = "20",
            durationMs = 190_000L,
            folderPath = "/Music/Ambient",
        )
        val albums = listOf(
            AlbumSummary("10", "Spaces", "Nils Frahm", null, listOf(t1), 240_000L),
            AlbumSummary("20", "Re:member", "Olafur Arnalds", null, listOf(t2), 190_000L),
        )
        val artists = listOf(
            ArtistSummary("Nils Frahm", 1, null, listOf(t1), listOf(albums[0])),
            ArtistSummary("Olafur Arnalds", 1, null, listOf(t2), listOf(albums[1])),
        )

        val typoResults = FuzzyMatcher.search("resonnance", listOf(t1, t2), albums, artists)
        assertEquals(listOf("1"), typoResults.tracks.map { it.id })

        val artistResults = FuzzyMatcher.search("frhm", listOf(t1, t2), albums, artists)
        assertEquals(listOf("Nils Frahm"), artistResults.artists.map { it.name })
        assertEquals(listOf("1"), artistResults.tracks.map { it.id })

        val emptyResults = FuzzyMatcher.search("   ", listOf(t1, t2), albums, artists)
        assertTrue(emptyResults.isEmpty)
    }
}
