package com.fahriadison.astral.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.Track

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["folderPath"]),
        Index(value = ["albumId"]),
        Index(value = ["artist"]),
    ],
)
data class TrackEntity(
    @PrimaryKey
    val id: String,
    val sourceId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val durationMs: Long,
    val folderPath: String,
    val trackNumber: Int,
    val dateAddedEpochSec: Long,
    val dateModifiedSec: Long,
    val sizeBytes: Long,
    val mimeType: String,
    val artworkUri: String?,
    val isFavorite: Boolean,
    val codec: String?,
    val bitDepth: Int?,
    val sampleRateHz: Int?,
    val bitrateKbps: Int?,
    val channelCount: Int?,
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null,
    val replayGainAlbumDb: Float? = null,
)

fun TrackEntity.toDomain(): Track {
    val spec = if (!codec.isNullOrBlank()) {
        AudioSpec(
            codec = codec,
            bitDepth = bitDepth,
            sampleRateHz = sampleRateHz,
            bitrateKbps = bitrateKbps,
            channelCount = channelCount,
        )
    } else {
        null
    }
    return Track(
        id = id,
        sourceId = sourceId,
        uri = uri,
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        folderPath = folderPath,
        trackNumber = trackNumber,
        dateAddedEpochSec = dateAddedEpochSec,
        dateModifiedSec = dateModifiedSec,
        sizeBytes = sizeBytes,
        mimeType = mimeType,
        artworkUri = artworkUri,
        isFavorite = isFavorite,
        audioSpec = spec,
        replayGainTrackDb = replayGainTrackDb,
        replayGainTrackPeak = replayGainTrackPeak,
        replayGainAlbumDb = replayGainAlbumDb,
    )
}

fun Track.toEntity(): TrackEntity {
    return TrackEntity(
        id = id,
        sourceId = sourceId,
        uri = uri,
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        durationMs = durationMs,
        folderPath = folderPath,
        trackNumber = trackNumber,
        dateAddedEpochSec = dateAddedEpochSec,
        dateModifiedSec = dateModifiedSec,
        sizeBytes = sizeBytes,
        mimeType = mimeType,
        artworkUri = artworkUri,
        isFavorite = isFavorite,
        codec = audioSpec?.codec,
        bitDepth = audioSpec?.bitDepth,
        sampleRateHz = audioSpec?.sampleRateHz,
        bitrateKbps = audioSpec?.bitrateKbps,
        channelCount = audioSpec?.channelCount,
        replayGainTrackDb = replayGainTrackDb,
        replayGainTrackPeak = replayGainTrackPeak,
        replayGainAlbumDb = replayGainAlbumDb,
    )
}
