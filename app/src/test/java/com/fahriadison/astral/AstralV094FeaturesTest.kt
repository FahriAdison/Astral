package com.fahriadison.astral

import com.fahriadison.astral.core.audio.LrcLibClient
import com.fahriadison.astral.core.audio.LrcParser
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSortOrder
import com.fahriadison.astral.core.source.LibraryGrouping
import com.fahriadison.astral.feature.library.AstralUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AstralV094FeaturesTest {

    @Test
    fun librarySort_defaultsToNewestFirstAndSortsNewestDownloadsFirst() {
        assertEquals(TrackSortOrder.DATE_ADDED_DESC, AstralUiState().sortOrder)
        assertEquals(TrackSortOrder.DATE_ADDED_DESC, TrackSortOrder.entries.first())
        assertEquals("Terbaru di-download", TrackSortOrder.DATE_ADDED_DESC.label)

        val tracks = listOf(
            track(id = "old", title = "Aaa Old", dateAddedEpochSec = 100L, dateModifiedSec = 100L),
            track(id = "fallback_mod", title = "Mid Mod", dateAddedEpochSec = 0L, dateModifiedSec = 250L),
            track(id = "newest", title = "Zzz Newest", dateAddedEpochSec = 400L, dateModifiedSec = 400L),
        )

        val sorted = LibraryGrouping.filterAndSortTracks(tracks)

        assertEquals(listOf("newest", "fallback_mod", "old"), sorted.map { it.id })
    }

    @Test
    fun lrcLibCandidateSelection_prioritizesSyncedCandidateWithinTightDurationTolerance() {
        val drifted = LrcLibClient.LrcLibHit(
            trackName = "Starlight",
            artistName = "Muse",
            durationSec = 248,
            syncedLyrics = "[00:10.00]Far drifted version",
            plainLyrics = "",
            instrumental = false,
        )
        val tight = LrcLibClient.LrcLibHit(
            trackName = "Starlight",
            artistName = "Muse",
            durationSec = 241,
            syncedLyrics = "[00:10.00]Tight match version",
            plainLyrics = "",
            instrumental = false,
        )

        val picked = LrcLibClient.selectBestCandidate(
            candidates = listOf(drifted, tight),
            targetTitle = "Starlight",
            targetArtist = "Muse",
            durationSec = 240,
        )

        assertNotNull(picked)
        assertEquals(241, picked?.durationSec)
    }

    @Test
    fun lrcParser_scalesProportionallyWithinSafeRangeAndPreservesManualOffset() {
        val raw = """
            [offset:1500]
            [00:20.00]Line one
            [00:40.00]Line two
        """.trimIndent()

        // track=210s vs lyric=200s -> ratio 1.05 (inside 0.9..1.1 and diff > 3s)
        val scaled = LrcParser.parseScaled(
            rawContent = raw,
            trackDurationMs = 210_000L,
            lyricDurationSec = 200,
        )

        // 20_000 * 1.05 - 1_500 = 19_500; 40_000 * 1.05 - 1_500 = 40_500
        assertEquals(19_500L, scaled[0].timeMs)
        assertEquals(40_500L, scaled[1].timeMs)

        // track=260s vs lyric=200s -> ratio 1.30 (outside 0.9..1.1) -> unscaled (offset still applied)
        val unscaledOutsideRange = LrcParser.parseScaled(
            rawContent = raw,
            trackDurationMs = 260_000L,
            lyricDurationSec = 200,
        )

        assertEquals(18_500L, unscaledOutsideRange[0].timeMs)
        assertEquals(38_500L, unscaledOutsideRange[1].timeMs)

        // track=202s vs lyric=200s -> diff 2s (<= 3s) -> unscaled
        assertEquals(1.0, LrcParser.resolveDurationScaleFactor(202_000L, 200), 0.0001)
    }

    private fun track(
        id: String,
        title: String,
        dateAddedEpochSec: Long,
        dateModifiedSec: Long,
    ): Track = Track(
        id = id,
        sourceId = "local:mediastore",
        uri = "content://media/external/audio/media/$id",
        title = title,
        artist = "Artist",
        album = "Album",
        albumId = "1",
        durationMs = 200_000L,
        folderPath = "/Music",
        dateAddedEpochSec = dateAddedEpochSec,
        dateModifiedSec = dateModifiedSec,
    )
}
