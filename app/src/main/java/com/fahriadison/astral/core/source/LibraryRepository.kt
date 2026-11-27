package com.fahriadison.astral.core.source

import androidx.room.withTransaction
import com.fahriadison.astral.core.database.AstralDatabase
import com.fahriadison.astral.core.database.dao.HistoryDao
import com.fahriadison.astral.core.database.dao.PlaylistDao
import com.fahriadison.astral.core.database.dao.TrackDao
import com.fahriadison.astral.core.database.entity.HistoryEntity
import com.fahriadison.astral.core.database.entity.PlaylistEntity
import com.fahriadison.astral.core.database.entity.PlaylistTrackCrossRef
import com.fahriadison.astral.core.database.entity.toDomain
import com.fahriadison.astral.core.datastore.UserPreferences
import com.fahriadison.astral.core.datastore.UserPreferencesRepository
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.EqConfig
import com.fahriadison.astral.core.model.FolderNode
import com.fahriadison.astral.core.model.Playlist
import com.fahriadison.astral.core.model.ScanSummary
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LibraryRepository(
    private val database: AstralDatabase,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val historyDao: HistoryDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaScanner: LocalMediaScanner,
    private val folderIndexer: FolderIndexer,
) {
    private val scanMutex = Mutex()

    val preferences: Flow<UserPreferences> = preferencesRepository.preferences
    val eqConfigFlow: Flow<EqConfig> = preferencesRepository.eqConfigFlow
    val totalListenedMsFlow: Flow<Long> = preferencesRepository.totalListenedMsFlow

    val allTracks: Flow<List<Track>> = trackDao.observeAllTracks()
        .map { rows -> rows.map { it.toDomain() } }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }

    val favoriteTracks: Flow<List<Track>> = trackDao.observeFavoriteTracks()
        .map { rows -> rows.map { it.toDomain() } }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }

    val playlists: Flow<List<Playlist>> = playlistDao.observePlaylists()
        .map { rows ->
            rows.map { row ->
                Playlist(
                    id = row.id,
                    name = row.name,
                    trackCount = row.trackCount,
                    createdAtEpochMs = row.createdAtEpochMs,
                )
            }
        }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }

    val recentlyPlayed: Flow<List<Track>> = historyDao.observeRecentlyPlayed()
        .map { rows -> rows.map { it.toDomain() } }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }

    val mostPlayed: Flow<List<Track>> = historyDao.observeMostPlayed()
        .map { rows -> rows.map { it.toDomain() } }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }

    fun observeTracksInFolder(folderPath: String): Flow<List<Track>> {
        return trackDao.observeTracksInFolder(folderPath)
            .map { rows -> rows.map { it.toDomain() } }
    }

    fun observeTracksInPlaylist(playlistId: Long): Flow<List<Track>> {
        return playlistDao.observeTracksForPlaylist(playlistId)
            .map { rows -> rows.map { it.toDomain() } }
    }

    fun buildFolderTree(tracks: List<Track>, collapseSingleChild: Boolean): List<FolderNode> {
        return folderIndexer.buildTree(tracks, collapseSingleChild)
    }

    fun audioPermissionName(): String = mediaScanner.audioPermissionName()

    fun hasAudioPermission(): Boolean = mediaScanner.hasAudioPermission()

    fun hasNotificationPermission(): Boolean = mediaScanner.hasNotificationPermission()

    fun requiredRuntimePermissions(): Array<String> = mediaScanner.requiredRuntimePermissions()

    suspend fun rescanLibrary(): ScanSummary = scanMutex.withLock {
        val currentPrefs = preferencesRepository.preferences.first()
        val summary = mediaScanner.scanAndSync(currentPrefs)
        if (mediaScanner.hasAudioPermission()) {
            preferencesRepository.setLastScanEpochMs(System.currentTimeMillis())
        }
        summary
    }

    suspend fun toggleFavorite(track: Track) {
        if (track.isOnline) return
        trackDao.setFavorite(track.id, !track.isFavorite)
    }

    suspend fun createPlaylist(name: String): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return playlistDao.insertPlaylist(
            PlaylistEntity(
                name = trimmed,
                createdAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        playlistDao.renamePlaylist(playlistId, trimmed)
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: String) {
        if (trackDao.getTrackById(trackId) == null) return
        database.withTransaction {
            val nextPosition = playlistDao.getMaxPosition(playlistId) + 1
            playlistDao.addTrackToPlaylist(
                PlaylistTrackCrossRef(
                    playlistId = playlistId,
                    trackId = trackId,
                    position = nextPosition,
                    addedAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: String) {
        playlistDao.removeTrackFromPlaylist(playlistId, trackId)
    }

    suspend fun getTracksByIds(ids: List<String>): List<Track> {
        if (ids.isEmpty()) return emptyList()
        val distinctIds = ids.distinct()
        val loaded = ArrayList<Track>(distinctIds.size)
        distinctIds.chunked(500).forEach { chunk ->
            loaded.addAll(trackDao.getTracksByIdsChunk(chunk).map { it.toDomain() })
        }
        val byId = loaded.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    suspend fun updateAudioSpec(trackId: String, spec: AudioSpec) {
        trackDao.updateAudioSpec(
            trackId = trackId,
            codec = spec.codec,
            bitDepth = spec.bitDepth,
            sampleRateHz = spec.sampleRateHz,
            bitrateKbps = spec.bitrateKbps,
            channelCount = spec.channelCount,
        )
    }

    suspend fun updateTrackTags(
        trackId: String,
        title: String,
        artist: String,
        album: String,
        sizeBytes: Long?,
        dateModifiedSec: Long?,
    ) {
        if (sizeBytes != null && sizeBytes > 0L && dateModifiedSec != null && dateModifiedSec > 0L) {
            trackDao.updateTrackTags(
                trackId = trackId,
                title = title,
                artist = artist,
                album = album,
                sizeBytes = sizeBytes,
                dateModifiedSec = dateModifiedSec,
            )
        } else {
            trackDao.updateTrackMetadataOnly(
                trackId = trackId,
                title = title,
                artist = artist,
                album = album,
            )
        }
    }

    suspend fun addListenedMs(deltaMs: Long) {
        preferencesRepository.addListenedMs(deltaMs)
    }

    suspend fun setEqConfig(config: EqConfig) {
        preferencesRepository.setEqConfig(config)
    }

    suspend fun resetEqConfig(keepEnabled: Boolean = true) {
        preferencesRepository.resetEqConfig(keepEnabled)
    }

    suspend fun recordPlay(trackId: String) {
        if (trackDao.getTrackById(trackId) == null) return
        database.withTransaction {
            val now = System.currentTimeMillis()
            val existing = historyDao.getHistoryEntry(trackId)
            historyDao.upsertHistory(
                HistoryEntity(
                    trackId = trackId,
                    playedAtEpochMs = now,
                    playCount = (existing?.playCount ?: 0) + 1,
                ),
            )
        }
    }
}
