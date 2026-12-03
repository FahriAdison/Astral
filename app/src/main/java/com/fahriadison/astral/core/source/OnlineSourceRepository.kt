package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.database.OnlineTrackDao
import com.fahriadison.astral.core.database.OnlineTrackEntity
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Manages cached YouTube Music track metadata and persisted online favorites in Room.
 */
class OnlineSourceRepository(
    private val preferencesRepository: UserPreferencesRepository,
    private val onlineTrackDao: OnlineTrackDao,
) {
    private val ytCacheMutex = Mutex()

    val youtubeCachedTracks: Flow<List<Track>> = onlineTrackDao.observeAll()
        .map { entities ->
            entities
                .filter { it.serverId == OnlineTrackEntity.YT_MUSIC_SERVER_ID }
                .map { it.toDomain() }
        }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }

    val favoriteOnlineTracks: Flow<List<Track>> = combine(
        onlineTrackDao.observeFavorites(),
        preferencesRepository.preferences.map { it.ytMusicEnabled },
    ) { entities, ytEnabled ->
        if (!ytEnabled) {
            emptyList()
        } else {
            entities
                .filter { it.serverId == OnlineTrackEntity.YT_MUSIC_SERVER_ID }
                .map { it.toDomain() }
        }
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(emptyList())
    }

    suspend fun toggleOnlineFavorite(track: Track) = withContext(Dispatchers.IO) {
        if (!track.isYouTubeMusic) return@withContext
        ytCacheMutex.withLock {
            val videoId = extractYtVideoId(track)
            val entityFactory: ((Boolean) -> OnlineTrackEntity)? = if (videoId.isNotBlank()) {
                { nextFav ->
                    track.toYtCacheEntity(
                        videoId = videoId,
                        nowMs = System.currentTimeMillis(),
                        isFavorite = nextFav,
                    )
                }
            } else {
                null
            }
            onlineTrackDao.toggleFavoriteAtomic(
                trackId = track.id,
                fallbackIsFavorite = track.isFavorite,
                ytEntityBuilder = entityFactory,
            )
        }
    }

    suspend fun cacheYouTubeTracks(tracks: List<Track>) = withContext(Dispatchers.IO) {
        val ytTracks = tracks.filter { it.isYouTubeMusic }
        if (ytTracks.isEmpty()) return@withContext
        ytCacheMutex.withLock {
            val nowMs = System.currentTimeMillis()
            val entities = ytTracks.mapNotNull { track ->
                val videoId = extractYtVideoId(track)
                if (videoId.isBlank()) return@mapNotNull null
                track.toYtCacheEntity(
                    videoId = videoId,
                    nowMs = nowMs,
                    isFavorite = track.isFavorite,
                )
            }
            onlineTrackDao.cacheTracksPreservingFavorites(entities)
        }
    }

    suspend fun getCachedTracksByIds(ids: List<String>): List<Track> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val prefs = preferencesRepository.preferences.first()
        if (!prefs.ytMusicEnabled) return@withContext emptyList()
        val map = ids.distinct()
            .chunked(250)
            .flatMap { chunk -> onlineTrackDao.getByIdsChunk(chunk) }
            .filter { it.serverId == OnlineTrackEntity.YT_MUSIC_SERVER_ID }
            .associate { it.id to it.toDomain() }
        ids.mapNotNull { map[it] }
    }

    suspend fun updateOnlineTrackDuration(trackId: String, durationMs: Long) = withContext(Dispatchers.IO) {
        if (durationMs <= 0L || trackId.isBlank()) return@withContext
        onlineTrackDao.updateDurationIfMissing(trackId, durationMs)
    }

    private fun extractYtVideoId(track: Track): String {
        return track.uri.substringAfter("astral://ytmusic/track/", missingDelimiterValue = "")
            .ifBlank { track.id.removePrefix("ytm:") }
    }

    private fun Track.toYtCacheEntity(
        videoId: String,
        nowMs: Long,
        isFavorite: Boolean,
    ): OnlineTrackEntity = buildYtCacheEntity(
        track = this,
        videoId = videoId,
        nowMs = nowMs,
        isFavorite = isFavorite,
    )

    companion object {
        fun buildYtCacheEntity(
            track: Track,
            videoId: String,
            nowMs: Long,
            isFavorite: Boolean,
        ): OnlineTrackEntity {
            return OnlineTrackEntity(
                id = track.id,
                serverId = OnlineTrackEntity.YT_MUSIC_SERVER_ID,
                serverName = "YouTube Music",
                remoteTrackId = videoId,
                title = track.title,
                artist = track.artist,
                album = track.album,
                albumId = track.albumId,
                durationMs = track.durationMs,
                trackNumber = track.trackNumber,
                sizeBytes = track.sizeBytes,
                mimeType = track.mimeType,
                artworkUri = track.artworkUri,
                codec = track.audioSpec?.codec ?: "YT STREAM",
                bitDepth = track.audioSpec?.bitDepth,
                sampleRateHz = track.audioSpec?.sampleRateHz,
                bitrateKbps = track.audioSpec?.bitrateKbps,
                channelCount = track.audioSpec?.channelCount,
                cachedAtEpochMs = nowMs,
                isFavorite = isFavorite,
                artistBrowseId = track.artistBrowseId,
                albumBrowseId = track.albumBrowseId,
                isVideo = track.isVideo,
            )
        }
    }
}
