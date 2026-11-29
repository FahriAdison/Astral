package com.fahriadison.astral

import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import com.fahriadison.astral.feature.library.mergeMissingTrackDurations
import com.fahriadison.astral.widget.resolveEffectivePlayingState
import com.fahriadison.astral.widget.widgetArtworkTargetPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV086FeaturesTest {

    @Test
    fun mergeMissingTrackDurations_backfillsOnlyMissingAndPreservesFields() {
        val original = listOf(
            fakeTrack(id = "ytm:a", durationMs = 210_000L, isFavorite = true),
            fakeTrack(id = "ytm:b", durationMs = 0L, isFavorite = true),
            fakeTrack(id = "ytm:c", durationMs = 0L, isFavorite = false),
        )

        val noUpdate = mergeMissingTrackDurations(
            tracks = original,
            cachedById = mapOf(
                "ytm:a" to fakeTrack(id = "ytm:a", durationMs = 999_000L),
                "ytm:b" to fakeTrack(id = "ytm:b", durationMs = 0L),
            ),
        )
        assertSame(original, noUpdate)

        val resolved = mergeMissingTrackDurations(
            tracks = original,
            cachedById = mapOf(
                "ytm:a" to fakeTrack(id = "ytm:a", durationMs = 999_000L, isFavorite = false),
                "ytm:b" to fakeTrack(id = "ytm:b", durationMs = 185_000L, isFavorite = false),
            ),
        )
        assertEquals(210_000L, resolved[0].durationMs)
        assertEquals(185_000L, resolved[1].durationMs)
        assertTrue(resolved[1].isFavorite)
        assertEquals(0L, resolved[2].durationMs)
    }

    @Test
    fun widgetHelpers_respectLowRamArtTargetAndServiceRunningState() {
        assertEquals(96, widgetArtworkTargetPx(isLowRamDevice = true))
        assertEquals(160, widgetArtworkTargetPx(isLowRamDevice = false))
        assertFalse(resolveEffectivePlayingState(persistedPlaying = true, serviceRunning = false))
        assertFalse(resolveEffectivePlayingState(persistedPlaying = false, serviceRunning = true))
        assertTrue(resolveEffectivePlayingState(persistedPlaying = true, serviceRunning = true))
    }

    private fun fakeTrack(
        id: String,
        durationMs: Long,
        isFavorite: Boolean = false,
    ): Track = Track(
        id = id,
        sourceId = "online:ytmusic",
        uri = "astral://ytmusic/track/${id.removePrefix("ytm:")}",
        title = "Title $id",
        artist = "Artist",
        album = "Album",
        albumId = "alb:$id",
        durationMs = durationMs,
        folderPath = "",
        isFavorite = isFavorite,
        source = TrackSource.ONLINE,
    )
}
