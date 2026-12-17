package com.fahriadison.astral.core.source

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.room.withTransaction
import com.fahriadison.astral.core.audio.ReplayGainAnalyzer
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
import com.fahriadison.astral.core.model.FolderNode
import com.fahriadison.astral.core.model.Playlist
import com.fahriadison.astral.core.model.ScanSummary
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

class LibraryRepository(
    private val database: AstralDatabase,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val historyDao: HistoryDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val mediaScanner: LocalMediaScanner,
    private val folderIndexer: FolderIndexer,
    private val replayGainAnalyzer: ReplayGainAnalyzer,
) {
    private val scanMutex = Mutex()
    private val workerScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, throwable ->
            Log.e("LibraryRepository", "Uncaught coroutine error", throwable)
        },
    )
    private val replayGainWriteMutex = Mutex()
    private val attemptedReplayGainIds: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private var idleReplayGainJob: Job? = null

    val preferences: Flow<UserPreferences> = preferencesRepository.preferences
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

    val recentPlayTimestampsFlow: Flow<Map<String, Long>> = historyDao.observeRecentPlayTimestamps()
        .map { rows -> rows.associate { it.trackId to it.playedAtEpochMs } }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyMap())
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
        idleReplayGainJob?.cancel()
        val currentPrefs = preferencesRepository.preferences.first()
        val summary = mediaScanner.scanAndSync(currentPrefs)
        if (mediaScanner.hasAudioPermission()) {
            preferencesRepository.setLastScanEpochMs(System.currentTimeMillis())
            scheduleIdleReplayGainScan()
        }
        summary
    }

    fun scheduleIdleReplayGainScan() {
        if (!mediaScanner.hasAudioPermission()) return
        idleReplayGainJob?.cancel()
        idleReplayGainJob = workerScope.launch {
            delay(1_800L)
            while (isActive) {
                if (scanMutex.isLocked) {
                    delay(1_000L)
                    continue
                }
                val batch = trackDao.getTracksNeedingReplayGain(500)
                    .filter { it.id !in attemptedReplayGainIds }
                if (batch.isEmpty()) break

                var analyzedAny = false
                for (entity in batch) {
                    if (!isActive || scanMutex.isLocked) break
                    attemptedReplayGainIds.add(entity.id)
                    val analyzed = analyzeAndPersistEntity(entity.toDomain())
                    if (analyzed != null) {
                        analyzedAny = true
                    }
                    delay(180L)
                }
                if (!analyzedAny && batch.size < 500) break
            }
        }
    }

    suspend fun analyzeTrackReplayGainNow(track: Track): Track? {
        if (track.isOnline) return null
        if (track.replayGainTrackDb != null) return track
        attemptedReplayGainIds.add(track.id)
        return analyzeAndPersistEntity(track)
    }

    private suspend fun analyzeAndPersistEntity(track: Track): Track? {
        val result = replayGainAnalyzer.analyze(track) ?: return null
        return replayGainWriteMutex.withLock {
            val albumTracks = trackDao.getTracksForAlbum(track.albumId)
            val combinedTrackGains = buildList {
                add(result.trackGainDb)
                albumTracks.forEach { sibling ->
                    if (sibling.id != track.id) {
                        sibling.replayGainTrackDb?.let(::add)
                    }
                }
            }
            val albumGainDb = ReplayGainAnalyzer.computeAlbumGainDb(combinedTrackGains)
            trackDao.updateReplayGain(
                trackId = track.id,
                trackGainDb = result.trackGainDb,
                trackPeak = result.trackPeak,
                albumGainDb = albumGainDb,
            )
            if (albumGainDb != null) {
                trackDao.updateAlbumReplayGain(track.albumId, albumGainDb)
            }
            track.copy(
                replayGainTrackDb = result.trackGainDb,
                replayGainTrackPeak = result.trackPeak,
                replayGainAlbumDb = albumGainDb ?: track.replayGainAlbumDb,
            )
        }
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

    suspend fun exportPlaylistM3u8(
        resolver: ContentResolver,
        targetUri: Uri,
        playlistName: String,
        tracks: List<Track>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val entries = tracks.map { track ->
                val relPath = if (track.isOnline) null else queryStorageRelativePath(resolver, track)
                M3u8TrackEntry(track = track, storageRelativePath = relPath)
            }
            val targetDir = PlaylistM3u8Serializer.extractPrimaryDirFromSafUri(targetUri.toString())
            val content = PlaylistM3u8Serializer.buildM3u8Content(
                playlistName = playlistName,
                entries = entries,
                targetDirRelativePath = targetDir,
            )
            resolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: throw IOException("Gagal membuka berkas tujuan .m3u8")
            content.lineSequence().count { it.startsWith("#EXTINF") }
        }
    }

    data class M3u8ImportSummary(
        val playlistName: String,
        val matchedCount: Int,
        val unmatchedCount: Int,
    )

    suspend fun importPlaylistM3u8(
        resolver: ContentResolver,
        sourceUri: Uri,
        fallbackName: String = "Imported Playlist",
    ): Result<M3u8ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = resolver.openInputStream(sourceUri)?.use { input ->
                val maxBytes = 5 * 1024 * 1024
                val buffer = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (total < maxBytes) {
                    val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                out.toByteArray()
            } ?: throw IOException("Gagal membuka berkas .m3u / .m3u8")

            val doc = PlaylistM3u8Serializer.parseM3u8Content(
                rawContent = rawBytes.toString(Charsets.UTF_8),
                fallbackName = fallbackName,
            )
            if (doc.entries.isEmpty()) {
                throw IOException("File playlist tidak berisi daftar lagu yang valid")
            }

            val allLocalTracks = allTracks.first()
            val lookupIndex = AstralBackupManager.buildTrackLookupIndex(allLocalTracks)
            val matchedTracks = ArrayList<Track>()
            val seenIds = HashSet<String>()
            var unmatched = 0

            for (entry in doc.entries) {
                val matched = lookupIndex.resolveM3uEntry(entry)
                if (matched != null) {
                    if (seenIds.add(matched.id)) {
                        matchedTracks.add(matched)
                    }
                } else {
                    unmatched++
                }
            }

            val playlistId = createPlaylist(doc.playlistName)
                ?: throw IOException("Gagal membuat playlist baru di database")
            for (track in matchedTracks) {
                addTrackToPlaylist(playlistId, track.id)
            }

            M3u8ImportSummary(
                playlistName = doc.playlistName,
                matchedCount = matchedTracks.size,
                unmatchedCount = unmatched,
            )
        }
    }

    suspend fun exportBackupJson(
        resolver: ContentResolver,
        targetUri: Uri,
    ): Result<AstralRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = preferences.first()
            val favorites = favoriteTracks.first()
            val allPlaylists = playlists.first()
            val playlistsWithTracks = allPlaylists.map { pl ->
                val plTracks = playlistDao.observeTracksForPlaylist(pl.id).first().map { it.toDomain() }
                pl to plTracks
            }
            val payload = AstralBackupManager.buildPayload(
                preferences = prefs,
                favoriteTracks = favorites,
                playlistsWithTracks = playlistsWithTracks,
            )
            val jsonText = AstralBackupManager.encodeJson(payload)
            resolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(jsonText.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: throw IOException("Gagal membuka berkas backup JSON")
            AstralRestoreSummary(
                playlistsRestored = playlistsWithTracks.size,
                favoritesRestored = favorites.size,
                customPresetsRestored = prefs.customEqPresets.size,
            )
        }
    }

    suspend fun restoreBackupJson(
        resolver: ContentResolver,
        sourceUri: Uri,
    ): Result<AstralRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val rawJson = resolver.openInputStream(sourceUri)?.use { input ->
                val buffer = ByteArray(16384)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > 5 * 1024 * 1024) {
                        throw IOException("File backup melebihi batas 5 MB")
                    }
                    out.write(buffer, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            } ?: throw IOException("Gagal membaca file backup")

            val payload = AstralBackupManager.decodeJson(rawJson)
                ?: throw IOException("Format backup JSON Astral tidak valid")

            var favCount = 0
            var playlistCount = 0
            val libraryTracks = allTracks.first()
            val index = AstralBackupManager.buildTrackLookupIndex(libraryTracks)
            val existingPlaylists = playlists.first()

            database.withTransaction {
                payload.favoriteTracks.forEach { ref ->
                    val matchedId = index.findMatch(ref)
                    if (matchedId != null) {
                        trackDao.setFavorite(matchedId, true)
                        favCount++
                    }
                }
                val now = System.currentTimeMillis()
                payload.playlists.forEach { backupPl ->
                    val cleanName = backupPl.name.trim()
                    if (cleanName.isNotEmpty()) {
                        val existing = existingPlaylists.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
                        val targetPlaylistId = existing?.id ?: playlistDao.insertPlaylist(
                            PlaylistEntity(
                                name = cleanName,
                                createdAtEpochMs = backupPl.createdAtEpochMs.takeIf { it > 0L } ?: now,
                            ),
                        )
                        var nextPos = playlistDao.getMaxPosition(targetPlaylistId) + 1
                        backupPl.tracks.forEach { ref ->
                            val matchedId = index.findMatch(ref)
                            if (matchedId != null) {
                                playlistDao.addTrackToPlaylist(
                                    PlaylistTrackCrossRef(
                                        playlistId = targetPlaylistId,
                                        trackId = matchedId,
                                        position = nextPos,
                                        addedAtEpochMs = now,
                                    ),
                                )
                                nextPos++
                            }
                        }
                        playlistCount++
                    }
                }
            }

            // Prefs are restored only AFTER the DB transaction succeeded, so a
            // failed DB write can never leave user preferences half-overwritten.
            val presetsCount = preferencesRepository.restoreFromBackup(
                backupPrefs = payload.preferences,
                eqConfig = AstralBackupManager.toEqConfig(payload.eqConfig),
                customEqPresets = payload.customEqPresets,
            )

            AstralRestoreSummary(
                playlistsRestored = playlistCount,
                favoritesRestored = favCount,
                customPresetsRestored = presetsCount,
            )
        }
    }

    private fun queryStorageRelativePath(
        resolver: ContentResolver,
        track: Track,
    ): String? {
        val uri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: return null
        if (!uri.scheme.equals("content", ignoreCase = true)) return track.uri
        val projection = buildList {
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
        }.toTypedArray()
        return runCatching {
            resolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val dataIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val dataPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                if (!dataPath.isNullOrBlank()) return@use dataPath
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val relIdx = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                    val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                    val rel = if (relIdx >= 0) cursor.getString(relIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    if (!rel.isNullOrBlank() && !name.isNullOrBlank()) {
                        return@use "${rel.trimEnd('/')}/$name"
                    }
                }
                null
            }
        }.getOrNull()
    }
}
