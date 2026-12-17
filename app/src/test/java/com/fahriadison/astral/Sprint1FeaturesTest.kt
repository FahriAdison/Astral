package com.fahriadison.astral

import com.fahriadison.astral.core.audio.LrcParser
import com.fahriadison.astral.core.audio.QueueOrderEngine
import com.fahriadison.astral.core.audio.ScrobbleBroadcastEmitter
import com.fahriadison.astral.core.model.QueueTier
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.AstralBackupManager
import com.fahriadison.astral.core.source.PlaylistM3u8Serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class Sprint1FeaturesTest {

    @Test
    fun parseM3u8Content_extractsPlaylistNameExtInfAndNormalizedPaths() {
        val raw = """
            |#EXTM3U
            |#PLAYLIST:Night Drive
            |#EXTINF:215,Daft Punk - Instant Crush
            |Music\Daft Punk\Instant%20Crush.flac
            |# Some comment
            |#EXTINF:180,Solo Track
            |https://music.youtube.com/watch?v=abc123
        """.trimMargin()

        val doc = PlaylistM3u8Serializer.parseM3u8Content("\uFEFF$raw", fallbackName = "Fallback")
        assertEquals("Night Drive", doc.playlistName)
        assertEquals(2, doc.entries.size)

        assertEquals("Music/Daft Punk/Instant Crush.flac", doc.entries[0].rawLocation)
        assertEquals("Daft Punk", doc.entries[0].extInfArtist)
        assertEquals("Instant Crush", doc.entries[0].extInfTitle)
        assertEquals(215, doc.entries[0].durationSec)

        assertEquals("https://music.youtube.com/watch?v=abc123", doc.entries[1].rawLocation)
        assertNull(doc.entries[1].extInfArtist)
        assertEquals("Solo Track", doc.entries[1].extInfTitle)
    }

    @Test
    fun trackLookupIndex_resolveM3uEntry_matchesUriPathAndMetadataFallback() {
        val t1 = sampleTrack(
            id = "1",
            uri = "content://media/external/audio/media/1",
            title = "Instant Crush",
            artist = "Daft Punk",
            durationMs = 215_000L,
            folderPath = "Music/Daft Punk",
        )
        val t2 = sampleTrack(
            id = "2",
            uri = "content://media/external/audio/media/2",
            title = "Midnight City",
            artist = "M83",
            durationMs = 243_000L,
            folderPath = "Music/M83",
        )
        val index = AstralBackupManager.buildTrackLookupIndex(listOf(t1, t2))

        val doc = PlaylistM3u8Serializer.parseM3u8Content(
            """
            #EXTM3U
            content://media/external/audio/media/2
            Music/Daft Punk/Instant Crush.flac
            #EXTINF:244,M83 - Midnight City
            /old_sd/unknown_name.mp3
            #EXTINF:100,Missing Artist - Missing Song
            /missing/file.mp3
            """.trimIndent(),
        )

        assertEquals("2", index.resolveM3uEntry(doc.entries[0])?.id)
        assertEquals("1", index.resolveM3uEntry(doc.entries[1])?.id)
        assertEquals("2", index.resolveM3uEntry(doc.entries[2])?.id)
        assertNull(index.resolveM3uEntry(doc.entries[3]))
    }

    @Test
    fun lrcParser_parsesEnhancedWordTagsAndPreservesStandardCompatibility() {
        val enhanced = """
            [offset:500]
            [00:10.50]<00:10.50>Hel<00:11.00>lo <00:11.50>world
            [00:15.00]Standard line without word tags
        """.trimIndent()

        val lines = LrcParser.parse(enhanced)
        assertEquals(2, lines.size)

        val line0 = lines[0]
        assertEquals(10_000L, line0.timeMs)
        assertEquals("Hello world", line0.text)
        assertEquals(3, line0.words.size)
        assertEquals("Hel", line0.words[0].text)
        assertEquals(10_000L, line0.words[0].startTimeMs)
        assertEquals(10_500L, line0.words[0].endTimeMs)
        assertEquals("lo ", line0.words[1].text)
        assertEquals(10_500L, line0.words[1].startTimeMs)
        assertEquals(11_000L, line0.words[1].endTimeMs)
        assertEquals("world", line0.words[2].text)
        assertEquals(11_000L, line0.words[2].startTimeMs)
        assertEquals(Long.MAX_VALUE, line0.words[2].endTimeMs)

        val line1 = lines[1]
        assertEquals("Standard line without word tags", line1.text)
        assertTrue(line1.words.isEmpty())
    }

    @Test
    fun queueOrderEngine_undoRestorePreservesTierAndShuffleConsistency() {
        val engine = QueueOrderEngine(random = Random(7))
        val tracks = listOf(sampleTrack("1"), sampleTrack("2"), sampleTrack("3"), sampleTrack("4"))
        engine.setQueue(tracks, startIndex = 0, shuffle = true)
        engine.playNext(listOf(sampleTrack("u1")))

        val beforeRemove = engine.currentSnapshot()
        val userQueueIdx = beforeRemove.activeQueue.indexOfFirst { it.track.id == "u1" }
        assertTrue(userQueueIdx > 0)

        val removeResult = engine.removeAt(userQueueIdx)
        val removed = removeResult.removedEntry
        assertNotNull(removed)
        assertEquals(QueueTier.USER_QUEUE, removed!!.tier)
        assertEquals(userQueueIdx, removed.originalIndex)

        val restored = engine.restoreEntry(removed)
        assertEquals(userQueueIdx, restored.insertedAt)
        assertEquals(
            beforeRemove.activeQueue.map { it.entryId },
            restored.snapshot.activeQueue.map { it.entryId },
        )

        val unshuffled = engine.setShuffleEnabled(false)
        assertTrue(unshuffled.activeQueue.any { it.track.id == "u1" && it.tier == QueueTier.USER_QUEUE })
        assertEquals(unshuffled.originalOrder.size, unshuffled.activeQueue.size)
    }

    @Test
    fun scrobbleBroadcastEmitter_buildsCleanPayloadWithDefaults() {
        val track = sampleTrack(
            id = "yt:xyz",
            title = "Starlight",
            artist = "",
            album = "",
            durationMs = 195_000L,
        )
        val payload = ScrobbleBroadcastEmitter.buildPayload(
            action = ScrobbleBroadcastEmitter.ACTION_META_CHANGED,
            track = track,
            isPlaying = true,
            positionMs = 12_345L,
            packageName = "com.fahriadison.astral",
        )
        assertEquals(ScrobbleBroadcastEmitter.ACTION_META_CHANGED, payload.action)
        assertEquals("yt:xyz", payload.id)
        assertEquals("Unknown Artist", payload.artist)
        assertEquals("Unknown Album", payload.album)
        assertEquals("Starlight", payload.track)
        assertEquals(195_000L, payload.durationMs)
        assertEquals(12_345L, payload.positionMs)
        assertTrue(payload.playing)
    }

    private fun sampleTrack(
        id: String,
        uri: String = "content://media/external/audio/media/$id",
        title: String = "Track $id",
        artist: String = "Artist $id",
        album: String = "Album $id",
        durationMs: Long = 200_000L,
        folderPath: String = "Music",
    ): Track {
        return Track(
            id = id,
            sourceId = "local:mediastore",
            uri = uri,
            title = title,
            artist = artist,
            album = album,
            albumId = "alb_$id",
            durationMs = durationMs,
            folderPath = folderPath,
        )
    }
}
