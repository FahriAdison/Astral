package com.fahriadison.astral

import com.fahriadison.astral.core.model.AlbumSortOrder
import com.fahriadison.astral.core.model.ArtistSortOrder
import com.fahriadison.astral.core.model.LibrarySourceMode
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.core.source.LibraryGrouping
import com.fahriadison.astral.feature.library.AstralUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV096FeaturesTest {

    @Test
    fun localLibraryFilter_excludesAllOnlineTracksAndKeepsLocalAlbumsAndArtistsOfflineOnly() {
        val defaults = AstralUiState()
        assertEquals(LibrarySourceMode.LOCAL, defaults.librarySourceMode)
        assertTrue(defaults.onlineTracks.isEmpty())

        val localTrack = track(
            id = "local:ms:1",
            title = "Lagu Offline",
            artist = "Artis Lokal",
            album = "Album Lokal",
            online = false,
        )
        val onlineSourceTrack = track(
            id = "ytm:abc",
            title = "Stream Song",
            artist = "Artis Online",
            album = "Album Online",
            online = true,
        )
        val astralUriOnlineTrack = track(
            id = "ytm:def",
            title = "Radio Track",
            artist = "Radio Artist",
            album = "Radio Album",
            online = false,
            uriOverride = "astral://ytmusic/track/def",
        )

        val localOnly = LibraryGrouping.filterLocalOnlyTracks(
            listOf(localTrack, onlineSourceTrack, astralUriOnlineTrack),
        )
        val sortedTracks = LibraryGrouping.filterAndSortTracks(localOnly, sortOrder = TrackSortOrder.TITLE_ASC)
        val localAlbums = LibraryGrouping.groupAlbums(localOnly, AlbumSortOrder.TITLE_ASC)
        val localArtists = LibraryGrouping.groupArtists(localOnly, ArtistSortOrder.NAME_ASC)

        assertEquals(listOf("local:ms:1"), sortedTracks.map { it.id })
        assertTrue(sortedTracks.none { it.source == TrackSource.ONLINE || it.isOnline })
        assertEquals(listOf("Album Lokal"), localAlbums.map { it.name })
        assertEquals(listOf("Artis Lokal"), localArtists.map { it.name })
    }

    @Test
    fun onlineTabFilter_containsOnlyYtmOnlineTracksDedupedByIdAndRespectsToggle() {
        val localTrack = track(
            id = "local:ms:2",
            title = "Local Audio",
            artist = "Local Artist",
            album = "Local Album",
            online = false,
        )
        val favOnline = track(
            id = "ytm:101",
            title = "Orbit",
            artist = "Star Artist",
            album = "Star Album",
            online = true,
        )
        val cachedDup = track(
            id = "ytm:101",
            title = "Orbit",
            artist = "Star Artist",
            album = "Star Album",
            online = true,
        )
        val cachedRadio = track(
            id = "ytm:202",
            title = "99 Signals",
            artist = "Neon Band",
            album = "Signals EP",
            online = true,
        )

        val onlineOnly = LibraryGrouping.filterOnlineOnlyTracks(
            onlineFavorites = listOf(localTrack, favOnline),
            cachedOnlineTracks = listOf(cachedDup, cachedRadio, localTrack),
            ytMusicEnabled = true,
        )

        assertEquals(listOf("ytm:101", "ytm:202"), onlineOnly.map { it.id })
        assertFalse(onlineOnly.any { !it.isOnline })

        val onlineGrouped = LibraryGrouping.buildAlphabetGroups(onlineOnly) { it.title }
        assertEquals(listOf("O", "#"), onlineGrouped.sections.map { it.letter })

        val disabled = LibraryGrouping.filterOnlineOnlyTracks(
            onlineFavorites = listOf(favOnline),
            cachedOnlineTracks = listOf(cachedRadio),
            ytMusicEnabled = false,
        )
        assertTrue(disabled.isEmpty())
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String,
        online: Boolean,
        uriOverride: String? = null,
    ): Track = Track(
        id = id,
        sourceId = if (online) "online:ytmusic" else "local:mediastore",
        uri = uriOverride ?: if (online) "astral://ytmusic/track/${id.removePrefix("ytm:")}" else "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = album,
        albumId = "alb:$album",
        durationMs = 210_000L,
        folderPath = if (online) "" else "/Music",
        source = if (online) TrackSource.ONLINE else TrackSource.LOCAL,
    )
}
