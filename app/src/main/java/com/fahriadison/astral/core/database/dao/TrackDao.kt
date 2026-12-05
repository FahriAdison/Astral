package com.fahriadison.astral.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.fahriadison.astral.core.database.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

data class TrackSignature(
    val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val trackNumber: Int,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val durationMs: Long,
    val folderPath: String,
    val isFavorite: Boolean,
    val codec: String,
    val bitDepth: Int?,
    val sampleRateHz: Int?,
    val bitrateKbps: Int?,
    val channelCount: Int?,
    val replayGainTrackDb: Float?,
    val replayGainTrackPeak: Float?,
    val replayGainAlbumDb: Float?,
)

@Dao
interface TrackDao {

    @Query(
        "SELECT * FROM tracks ORDER BY dateAddedEpochSec DESC, dateModifiedSec DESC, title COLLATE NOCASE ASC"
    )
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeFavoriteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE folderPath = :folderPath ORDER BY trackNumber ASC, title COLLATE NOCASE ASC")
    fun observeTracksInFolder(folderPath: String): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE title LIKE '%' || :query || '%'
           OR artist LIKE '%' || :query || '%'
           OR album LIKE '%' || :query || '%'
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun searchTracks(query: String): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT id, uri, title, artist, album, albumId, trackNumber,
               sizeBytes, dateModifiedSec, durationMs, folderPath, isFavorite,
               codec, bitDepth, sampleRateHz, bitrateKbps, channelCount,
               replayGainTrackDb, replayGainTrackPeak, replayGainAlbumDb
        FROM tracks
        """
    )
    suspend fun getAllTrackSignatures(): List<TrackSignature>

    @Query("SELECT * FROM tracks WHERE replayGainTrackDb IS NULL ORDER BY dateAddedEpochSec DESC LIMIT :limit")
    suspend fun getTracksNeedingReplayGain(limit: Int): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE albumId = :albumId")
    suspend fun getTracksForAlbum(albumId: String): List<TrackEntity>

    @Upsert
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteTracksByIdsChunk(ids: List<String>)

    @Query("UPDATE tracks SET isFavorite = :isFavorite WHERE id = :trackId")
    suspend fun setFavorite(trackId: String, isFavorite: Boolean)

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun getTracksByIdsChunk(ids: List<String>): List<TrackEntity>

    @Query(
        """
        UPDATE tracks
        SET codec = :codec,
            bitDepth = :bitDepth,
            sampleRateHz = :sampleRateHz,
            bitrateKbps = :bitrateKbps,
            channelCount = :channelCount
        WHERE id = :trackId
        """
    )
    suspend fun updateAudioSpec(
        trackId: String,
        codec: String,
        bitDepth: Int?,
        sampleRateHz: Int?,
        bitrateKbps: Int?,
        channelCount: Int?,
    )

    @Query(
        """
        UPDATE tracks
        SET replayGainTrackDb = :trackGainDb,
            replayGainTrackPeak = :trackPeak,
            replayGainAlbumDb = COALESCE(:albumGainDb, replayGainAlbumDb)
        WHERE id = :trackId
        """
    )
    suspend fun updateReplayGain(
        trackId: String,
        trackGainDb: Float,
        trackPeak: Float?,
        albumGainDb: Float?,
    )

    @Query("UPDATE tracks SET replayGainAlbumDb = :albumGainDb WHERE albumId = :albumId")
    suspend fun updateAlbumReplayGain(albumId: String, albumGainDb: Float)

    @Query(
        """
        UPDATE tracks
        SET title = :title,
            artist = :artist,
            album = :album,
            sizeBytes = :sizeBytes,
            dateModifiedSec = :dateModifiedSec
        WHERE id = :trackId
        """
    )
    suspend fun updateTrackTags(
        trackId: String,
        title: String,
        artist: String,
        album: String,
        sizeBytes: Long,
        dateModifiedSec: Long,
    )

    @Query(
        """
        UPDATE tracks
        SET title = :title,
            artist = :artist,
            album = :album
        WHERE id = :trackId
        """
    )
    suspend fun updateTrackMetadataOnly(
        trackId: String,
        title: String,
        artist: String,
        album: String,
    )

    @Query("SELECT COUNT(*) FROM tracks")
    suspend fun countTracks(): Int
}
