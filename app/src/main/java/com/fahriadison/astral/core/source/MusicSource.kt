package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.model.Track

/**
 * Abstraction for an audio track provider (local MediaStore/folder storage in v0.1.0,
 * extensible to self-hosted or remote sources in Phase 3 without altering playback core).
 */
interface MusicSource {
    val sourceId: String

    suspend fun loadTracks(): List<Track>

    suspend fun search(query: String): List<Track>
}
