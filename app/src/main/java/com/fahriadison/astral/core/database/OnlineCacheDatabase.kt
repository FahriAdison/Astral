package com.fahriadison.astral.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.Track
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "online_tracks")
data class OnlineTrackEntity(
    @PrimaryKey
    val id: String,
    val serverId: String,
    val serverName: String,
    val remoteTrackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val durationMs: Long,
    val trackNumber: Int,
    val sizeBytes: Long,
    val mimeType: String,
    val artworkUri: String?,
    val codec: String,
    val bitDepth: Int?,
    val sampleRateHz: Int?,
    val bitrateKbps: Int?,
    val channelCount: Int?,
    val cachedAtEpochMs: Long,
) {
    fun toDomain(): Track {
        return Track(
            id = id,
            sourceId = serverId,
            uri = "astral://remote/$serverId/$remoteTrackId",
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            durationMs = durationMs,
            folderPath = serverName,
            trackNumber = trackNumber,
            dateAddedEpochSec = cachedAtEpochMs / 1000L,
            dateModifiedSec = cachedAtEpochMs / 1000L,
            sizeBytes = sizeBytes,
            mimeType = mimeType,
            artworkUri = artworkUri,
            isFavorite = false,
            audioSpec = if (codec.isNotBlank() || bitrateKbps != null || sampleRateHz != null) {
                AudioSpec(
                    codec = codec.ifBlank { "STREAM" },
                    bitDepth = bitDepth,
                    sampleRateHz = sampleRateHz,
                    bitrateKbps = bitrateKbps,
                    channelCount = channelCount,
                )
            } else {
                null
            },
        )
    }
}

data class ServerTrackCount(
    val serverId: String,
    val count: Int,
)

@Dao
interface OnlineTrackDao {

    @Query("SELECT * FROM online_tracks ORDER BY album COLLATE NOCASE ASC, trackNumber ASC, title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<OnlineTrackEntity>>

    @Query("SELECT serverId, COUNT(*) AS count FROM online_tracks GROUP BY serverId")
    fun observeCountsByServer(): Flow<List<ServerTrackCount>>

    @Query(
        """
        SELECT * FROM online_tracks
        WHERE title LIKE '%' || :query || '%' ESCAPE '\'
           OR artist LIKE '%' || :query || '%' ESCAPE '\'
           OR album LIKE '%' || :query || '%' ESCAPE '\'
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun search(query: String): Flow<List<OnlineTrackEntity>>

    @Query("DELETE FROM online_tracks WHERE serverId = :serverId")
    suspend fun deleteForServer(serverId: String)

    @Upsert
    suspend fun upsertAll(items: List<OnlineTrackEntity>)

    @Transaction
    suspend fun replaceForServer(serverId: String, items: List<OnlineTrackEntity>) {
        deleteForServer(serverId)
        if (items.isNotEmpty()) {
            items.chunked(250).forEach { chunk ->
                upsertAll(chunk)
            }
        }
    }
}

@Database(
    entities = [OnlineTrackEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class OnlineCacheDatabase : RoomDatabase() {
    abstract fun onlineTrackDao(): OnlineTrackDao

    companion object {
        fun build(context: Context): OnlineCacheDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                OnlineCacheDatabase::class.java,
                "astral_online_cache.db",
            )
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
