package com.fahriadison.astral

import com.fahriadison.astral.core.audio.QueueOrderEngine
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueOrderEngineTest {

    @Test
    fun playNextAndAddToQueue_insertAtExpectedPositions() {
        val engine = QueueOrderEngine(random = Random(42))
        val tracks = listOf(track("1"), track("2"), track("3"))

        engine.setQueue(tracks, startIndex = 0, sourceLabel = "LIBRARY")
        engine.playNext(listOf(track("next")))
        val afterPlayNext = engine.addToQueue(listOf(track("tail")))

        assertEquals(listOf("1", "next", "2", "3", "tail"), afterPlayNext.activeQueue.map { it.track.id })
        assertEquals(0, afterPlayNext.currentIndex)
    }

    @Test
    fun reorder_updatesActiveAndCurrentIndexAccurately() {
        val engine = QueueOrderEngine(random = Random(42))
        engine.setQueue(listOf(track("a"), track("b"), track("c"), track("d")), startIndex = 1)

        // Move item after current index ("d") to index 0 before current ("b").
        val movedBefore = engine.reorder(fromIndex = 3, toIndex = 0)
        assertEquals(listOf("d", "a", "b", "c"), movedBefore.activeQueue.map { it.track.id })
        assertEquals(2, movedBefore.currentIndex)

        // Move currently playing item ("b") from index 2 to index 0.
        val movedActive = engine.reorder(fromIndex = 2, toIndex = 0)
        assertEquals(listOf("b", "d", "a", "c"), movedActive.activeQueue.map { it.track.id })
        assertEquals(0, movedActive.currentIndex)
    }

    @Test
    fun shuffleAndUnshuffle_preservesCurrentTrackAndOriginalOrder() {
        val engine = QueueOrderEngine(random = Random(7))
        val tracks = listOf(track("1"), track("2"), track("3"), track("4"), track("5"))
        engine.setQueue(tracks, startIndex = 2)

        val shuffled = engine.setShuffleEnabled(true)
        assertTrue(shuffled.isShuffled)
        assertEquals(0, shuffled.currentIndex)
        assertEquals("3", shuffled.currentEntry?.track?.id)
        assertEquals(5, shuffled.activeQueue.size)

        val unshuffled = engine.setShuffleEnabled(false)
        assertFalse(unshuffled.isShuffled)
        assertEquals(listOf("1", "2", "3", "4", "5"), unshuffled.activeQueue.map { it.track.id })
        assertEquals(2, unshuffled.currentIndex)
    }

    @Test
    fun removeAtAndClear_adjustQueueSafely() {
        val engine = QueueOrderEngine(random = Random(1))
        engine.setQueue(listOf(track("1"), track("2"), track("3")), startIndex = 1)

        val removedBefore = engine.removeAt(0)
        assertFalse(removedBefore.removedActiveTrack)
        assertEquals(0, removedBefore.snapshot.currentIndex)
        assertEquals(listOf("2", "3"), removedBefore.snapshot.activeQueue.map { it.track.id })

        val removedActive = engine.removeAt(0)
        assertTrue(removedActive.removedActiveTrack)
        assertEquals("3", removedActive.snapshot.currentEntry?.track?.id)

        val cleared = engine.clear()
        assertTrue(cleared.activeQueue.isEmpty())
        assertEquals(-1, cleared.currentIndex)
    }

    @Test
    fun repeatMode_cyclesOffAllOneAndBack() {
        val engine = QueueOrderEngine()
        assertEquals(RepeatMode.OFF, engine.currentSnapshot().repeatMode)
        assertEquals(RepeatMode.ALL, engine.cycleRepeatMode().repeatMode)
        assertEquals(RepeatMode.ONE, engine.cycleRepeatMode().repeatMode)
        assertEquals(RepeatMode.OFF, engine.cycleRepeatMode().repeatMode)
    }

    @Test
    fun reconcileWithLibrary_preservesYouTubeTracksAndSyncsFavoriteState() {
        val engine = QueueOrderEngine(random = Random(3))
        val localKept = track("local1")
        val localRemoved = track("local2")
        val ytCached = Track(
            id = "ytm:abc123",
            sourceId = "online:ytmusic",
            uri = "astral://ytmusic/track/abc123",
            title = "YT Track",
            artist = "YT Artist",
            album = "YouTube Music",
            albumId = "ytm:album:1",
            durationMs = 210_000L,
            folderPath = "YouTube Music",
            source = TrackSource.ONLINE,
            isFavorite = true,
        )
        val ytUncached = ytCached.copy(
            id = "ytm:ephemeral",
            uri = "astral://ytmusic/track/ephemeral",
            isFavorite = false,
        )

        engine.setQueue(listOf(localKept, localRemoved, ytCached, ytUncached), startIndex = 0, sourceLabel = "MIX")

        val reconciled = engine.reconcileWithLibrary(
            tracksById = mapOf(
                localKept.id to localKept,
                ytCached.id to ytCached.copy(isFavorite = false),
            ),
        )

        assertFalse(reconciled.removedActiveTrack)
        assertEquals(
            listOf("local1", "ytm:abc123", "ytm:ephemeral"),
            reconciled.snapshot.activeQueue.map { it.track.id },
        )
        assertFalse(reconciled.snapshot.activeQueue[1].track.isFavorite)
    }

    private fun track(id: String): Track {
        return Track(
            id = id,
            sourceId = "local:mediastore",
            uri = "content://media/external/audio/media/$id",
            title = "Track $id",
            artist = "Artist",
            album = "Album",
            albumId = "1",
            durationMs = 200_000L,
            folderPath = "/Music",
        )
    }
}
