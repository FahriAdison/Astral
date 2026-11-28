package com.fahriadison.astral

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.fahriadison.astral.core.audio.BitPerfectRoutingSink
import com.fahriadison.astral.core.datastore.UserPreferences
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.EqConstants
import com.fahriadison.astral.core.model.EqPreset
import com.fahriadison.astral.core.model.Playlist
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.AstralBackupManager
import com.fahriadison.astral.core.source.AstralBackupTrackRef
import com.fahriadison.astral.core.source.M3u8TrackEntry
import com.fahriadison.astral.core.source.PlaylistM3u8Serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AstralV082FeaturesTest {

    @Test
    fun snapPlaybackSpeed_clampsAndStepsByQuarter() {
        assertEquals(0.5f, UserPreferencesRepository.snapPlaybackSpeed(0.2f), 0.001f)
        assertEquals(0.75f, UserPreferencesRepository.snapPlaybackSpeed(0.78f), 0.001f)
        assertEquals(1.0f, UserPreferencesRepository.snapPlaybackSpeed(Float.NaN), 0.001f)
        assertEquals(1.25f, UserPreferencesRepository.snapPlaybackSpeed(1.24f), 0.001f)
        assertEquals(2.0f, UserPreferencesRepository.snapPlaybackSpeed(2.8f), 0.001f)

        val defaults = UserPreferences()
        assertEquals(1.0f, defaults.playbackSpeed, 0.001f)
        assertTrue(defaults.preservePitch)
        assertFalse(defaults.skipSilenceEnabled)
    }

    @OptIn(UnstableApi::class)
    @Test
    fun computeBufferRmsDbfs_detectsBelowAndAboveMinus45Dbfs() {
        val silentBuf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        repeat(128) { silentBuf.putShort(2) }
        silentBuf.flip()
        val silentDb = BitPerfectRoutingSink.computeBufferRmsDbfs(silentBuf, C.ENCODING_PCM_16BIT)
        assertNotNull(silentDb)
        assertTrue(silentDb!! < BitPerfectRoutingSink.SILENCE_ENTER_THRESHOLD_DBFS)

        val loudBuf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        repeat(128) { loudBuf.putShort(8192) }
        loudBuf.flip()
        val loudDb = BitPerfectRoutingSink.computeBufferRmsDbfs(loudBuf, C.ENCODING_PCM_16BIT)
        assertNotNull(loudDb)
        assertTrue(loudDb!! > BitPerfectRoutingSink.SILENCE_EXIT_THRESHOLD_DBFS)
    }

    @Test
    fun m3u8Serializer_buildsSafeRelativePathsAndBlocksTraversal() {
        assertNull(PlaylistM3u8Serializer.normalizeStorageRelativePath("../etc/passwd"))
        assertNull(PlaylistM3u8Serializer.normalizeStorageRelativePath("Music/../../secret.flac"))

        val track = Track(
            id = "local:ms:1",
            sourceId = "local",
            uri = "content://media/external/audio/media/1",
            title = "Midnight",
            artist = "Astral",
            album = "Void",
            albumId = "10",
            durationMs = 185_000L,
            folderPath = "/storage/emulated/0/Music/LoFi",
        )
        val m3u8 = PlaylistM3u8Serializer.buildM3u8Content(
            playlistName = "Focus",
            entries = listOf(
                M3u8TrackEntry(
                    track = track,
                    storageRelativePath = "/storage/emulated/0/Music/LoFi/Midnight.flac",
                ),
            ),
            targetDirRelativePath = "Music/Playlists",
        )
        assertTrue(m3u8.startsWith("#EXTM3U\n#PLAYLIST:Focus\n"))
        assertTrue(m3u8.contains("#EXTINF:185,Astral - Midnight\n../LoFi/Midnight.flac\n"))
    }

    @Test
    fun backupManager_roundTripsJsonAndRejectsInvalidPayloads() {
        val customPreset = EqPreset(
            id = "custom_warm",
            name = "Warm Tube",
            bandGainsDb = List(EqConstants.BAND_COUNT) { 1.5f },
            preampDb = -0.5f,
        )
        val track = Track(
            id = "t1",
            sourceId = "local",
            uri = "content://media/external/audio/media/9",
            title = "Horizon",
            artist = "Nova",
            album = "Orbit",
            albumId = "9",
            durationMs = 200_000L,
            folderPath = "Music",
            isFavorite = true,
        )
        val prefs = UserPreferences(
            playbackSpeed = 1.25f,
            preservePitch = true,
            skipSilenceEnabled = true,
            customEqPresets = listOf(customPreset),
            eqConfig = EqConfig(enabled = true, presetId = customPreset.id, bandGainsDb = customPreset.bandGainsDb, preampDb = -0.5f),
        )
        val playlist = Playlist(id = 5L, name = "Late Night", trackCount = 1, createdAtEpochMs = 1700000000L)
        val payload = AstralBackupManager.buildPayload(
            preferences = prefs,
            favoriteTracks = listOf(track),
            playlistsWithTracks = listOf(playlist to listOf(track)),
            exportedAtEpochMs = 1700000000L,
        )
        val jsonText = AstralBackupManager.encodeJson(payload)
        val restored = AstralBackupManager.decodeJson(jsonText)
        assertNotNull(restored)
        assertEquals(1.25f, restored!!.preferences.playbackSpeed, 0.001f)
        assertTrue(restored.preferences.skipSilenceEnabled)
        assertEquals(1, restored.customEqPresets.size)
        assertEquals("Warm Tube", restored.customEqPresets.first().name)
        assertEquals(1, restored.playlists.size)

        val index = AstralBackupManager.buildTrackLookupIndex(listOf(track))
        assertEquals("t1", index.findMatch(AstralBackupTrackRef(trackId = "old", uri = "", title = "horizon", artist = "nova", album = "orbit")))
        assertNull(AstralBackupManager.decodeJson("{\"app\":\"Other\",\"schemaVersion\":99}"))
    }
}
