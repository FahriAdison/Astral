package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.database.dao.TrackDao
import com.fahriadison.astral.core.database.entity.toDomain
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.flow.first

class LocalMusicSource(
    private val trackDao: TrackDao,
) : MusicSource {

    override val sourceId: String = SOURCE_ID

    override suspend fun loadTracks(): List<Track> {
        return trackDao.observeAllTracks().first().map { it.toDomain() }
    }

    override suspend fun search(query: String): List<Track> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return loadTracks()
        return trackDao.searchTracks(trimmed).first().map { it.toDomain() }
    }

    companion object {
        const val SOURCE_ID = "local:mediastore"
    }
}
