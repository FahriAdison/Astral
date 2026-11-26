package com.fahriadison.astral

import com.fahriadison.astral.core.source.AudioFileFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFileFilterTest {

    @Test
    fun isSupportedAudioFile_acceptsAudioAndRejectsNonAudio() {
        assertTrue(AudioFileFilter.isSupportedAudioFile("/Music/01.flac", "audio/flac"))
        assertTrue(AudioFileFilter.isSupportedAudioFile("song.opus", null))
        assertTrue(AudioFileFilter.isSupportedAudioFile("track.m4a", "audio/mp4"))
        assertFalse(AudioFileFilter.isSupportedAudioFile("lyrics.lrc", "text/plain"))
        assertFalse(AudioFileFilter.isSupportedAudioFile("cover.jpg", "image/jpeg"))
        assertFalse(AudioFileFilter.isSupportedAudioFile("voicenote.amr", "audio/amr"))
    }

    @Test
    fun meetsDurationFilter_enforcesMinimumSecondsBoundary() {
        assertFalse(AudioFileFilter.meetsDurationFilter(durationMs = 14_999L, minDurationSeconds = 15))
        assertTrue(AudioFileFilter.meetsDurationFilter(durationMs = 15_000L, minDurationSeconds = 15))
        assertTrue(AudioFileFilter.meetsDurationFilter(durationMs = 2_000L, minDurationSeconds = 0))
    }

    @Test
    fun isFolderAllowed_respectsWhitelistBlacklistAndPathBoundaries() {
        val included = setOf("/storage/emulated/0/Music")
        val excluded = setOf("/storage/emulated/0/Music/Voice")

        assertTrue(
            AudioFileFilter.isFolderAllowed(
                "/storage/emulated/0/Music/FLAC",
                included,
                excluded,
            ),
        )
        assertFalse(
            AudioFileFilter.isFolderAllowed(
                "/storage/emulated/0/Music/Voice/Notes",
                included,
                excluded,
            ),
        )
        assertTrue(
            AudioFileFilter.isFolderAllowed(
                "/storage/emulated/0/Music/Voiceover",
                included,
                excluded,
            ),
        )
        assertFalse(
            AudioFileFilter.isFolderAllowed(
                "/storage/emulated/0/Download",
                included,
                excluded,
            ),
        )
    }

    @Test
    fun inferCodecLabel_mapsExtensionsAndMimeTypes() {
        assertEquals("FLAC", AudioFileFilter.inferCodecLabel("album.flac", null))
        assertEquals("OGG", AudioFileFilter.inferCodecLabel("track.oga", null))
        assertEquals("MP3", AudioFileFilter.inferCodecLabel("stream", "audio/mpeg"))
    }
}
