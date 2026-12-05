package com.fahriadison.astral

import com.fahriadison.astral.core.datastore.PlayHistorySnapshot
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.core.model.YtSearchFilter
import com.fahriadison.astral.core.model.YtSearchPage
import com.fahriadison.astral.core.source.HomeDiscoveryEngine
import com.fahriadison.astral.core.source.SearchContinuationState
import com.fahriadison.astral.core.source.SearchPaginationKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class AstralV093FeaturesTest {

    @Test
    fun continuationGuard_rejectsStaleResponsesAndDuplicateTokensAndDedupesItems() {
        val keyA = SearchPaginationKey(query = "nadin", filter = YtSearchFilter.SONGS, generation = 1L)
        val keyB = SearchPaginationKey(query = "nadin", filter = YtSearchFilter.VIDEOS, generation = 2L)

        val started = HomeDiscoveryEngine.beginContinuationRequest(
            state = SearchContinuationState(),
            expectedKey = keyA,
            token = "TOK_1",
        )
        assertNotNull(started)
        assertTrue(started!!.isLoadingMore)

        // Duplicate trigger while in-flight or with same token must be rejected.
        assertNull(HomeDiscoveryEngine.beginContinuationRequest(started, keyA, "TOK_1"))

        val t1 = fakeTrack("ytm:1", "One", online = true)
        val t2 = fakeTrack("ytm:2", "Two", online = true)

        // Stale arrival after filter/query generation moved to keyB must be ignored cleanly.
        val staleIgnored = HomeDiscoveryEngine.applyContinuationResult(
            state = started,
            expectedKey = keyA,
            usedToken = "TOK_1",
            currentLiveKey = keyB,
            nextPage = YtSearchPage(tracks = listOf(t1, t2), continuationToken = "TOK_2"),
        )
        assertNull(staleIgnored.mergedExtra)
        assertFalse(staleIgnored.isLoadingMore)

        // Matching arrival merges deduplicated items and drops echoing token loops.
        val accepted = HomeDiscoveryEngine.applyContinuationResult(
            state = started,
            expectedKey = keyA,
            usedToken = "TOK_1",
            currentLiveKey = keyA,
            nextPage = YtSearchPage(
                tracks = listOf(t1, t1.copy(title = "One Duplicate"), t2),
                continuationToken = "TOK_1",
            ),
        )
        assertEquals(listOf("ytm:1", "ytm:2"), accepted.mergedExtra?.tracks?.map { it.id })
        assertNull(accepted.mergedExtra?.continuationToken)
        assertFalse(accepted.isLoadingMore)
    }

    @Test
    fun searchHistoryNormalization_foldsNfkcWhitespaceAndLocaleRoot() {
        val fullwidth = "\uFF34\uFF41\uFF59\uFF4C\uFF4F\uFF52\u3000\uFF33\uFF57\uFF49\uFF46\uFF54"
        assertEquals("taylor swift", UserPreferencesRepository.normalizeSearchHistoryKey(fullwidth))
        assertEquals("cafe\u0301".let { UserPreferencesRepository.normalizeSearchHistoryKey(it) }, UserPreferencesRepository.normalizeSearchHistoryKey("CAFÉ"))

        var history = listOf("Taylor Swift", "Hindia", "Radiohead")
        history = UserPreferencesRepository.updateSearchHistoryLru(history, "  $fullwidth  ")
        assertEquals(3, history.size)
        assertEquals("Taylor Swift", history.first())
        assertEquals(listOf("Hindia", "Radiohead"), history.drop(1))

        val capped = (1..12).fold(emptyList<String>()) { acc, idx ->
            UserPreferencesRepository.updateSearchHistoryLru(acc, "Item $idx")
        }
        assertEquals(10, capped.size)
        assertEquals("Item 12", capped.first())
    }

    @Test
    fun playHistorySnapshot_survivesMissingOnlineCacheWhileAllowingFreshEnrichment() {
        val now = ZonedDateTime.of(2026, 12, 18, 12, 0, 0, 0, ZoneOffset.UTC)
        val todayMs = now.minusHours(1).toInstant().toEpochMilli()
        val yesterdayMs = now.minusDays(1).toInstant().toEpochMilli()

        val evictedVideoSnap = PlayHistorySnapshot(
            trackId = "ytm:evictedVid",
            title = "Live Session Video",
            artist = "Reality Club",
            album = "YouTube Music",
            artworkUri = "https://img/snap.jpg",
            durationMs = 245_000L,
            isVideo = true,
            isOnline = true,
            uri = "astral://ytmusic/track/evictedVid",
            playedAtEpochMs = todayMs,
        )
        val cachedSongSnap = PlayHistorySnapshot(
            trackId = "ytm:cachedSong",
            title = "Old Snap Title",
            artist = "Barasuara",
            artworkUri = null,
            durationMs = 0L,
            isVideo = false,
            isOnline = true,
            uri = "astral://ytmusic/track/cachedSong",
            playedAtEpochMs = yesterdayMs,
        )
        val fresherCachedSong = fakeTrack("ytm:cachedSong", "Fresh Song Title", online = true).copy(
            artworkUri = "https://img/fresh.jpg",
            durationMs = 198_000L,
        )

        val built = HomeDiscoveryEngine.buildPlayHistoryItems(
            localTracks = emptyList(),
            cachedOnline = listOf(fresherCachedSong),
            timestamps = emptyMap(),
            favoriteIds = emptySet(),
            snapshots = listOf(evictedVideoSnap, cachedSongSnap),
        )

        assertEquals(2, built.size)
        val restored = built[0].track
        assertEquals("ytm:evictedVid", restored.id)
        assertEquals("Live Session Video", restored.title)
        assertEquals("Reality Club", restored.artist)
        assertEquals("https://img/snap.jpg", restored.artworkUri)
        assertEquals(245_000L, restored.durationMs)
        assertTrue(restored.isVideo)

        val enriched = built[1].track
        assertEquals("Fresh Song Title", enriched.title)
        assertEquals("https://img/fresh.jpg", enriched.artworkUri)
        assertEquals(198_000L, enriched.durationMs)

        val groups = HomeDiscoveryEngine.groupPlayHistory(
            items = built,
            nowMs = now.toInstant().toEpochMilli(),
            zoneId = ZoneOffset.UTC,
        )
        assertEquals(listOf("Hari ini", "Kemarin"), groups.map { it.label })
    }

    private fun fakeTrack(id: String, title: String, online: Boolean): Track {
        return Track(
            id = id,
            sourceId = if (online) "online:ytmusic" else "local",
            uri = if (online) "astral://ytmusic/track/${id.removePrefix("ytm:")}" else "content://media/$id",
            title = title,
            artist = "Artist",
            album = "Album",
            albumId = "alb:$id",
            durationMs = 180_000L,
            folderPath = if (online) "YouTube Music" else "/Music",
            source = if (online) TrackSource.ONLINE else TrackSource.LOCAL,
        )
    }
}
