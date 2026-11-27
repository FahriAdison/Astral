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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fahriadison.astral.core.model.AudioSpec
import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.model.TrackSource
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
    val isFavorite: Boolean = false,
    val artistBrowseId: String? = null,
    val albumBrowseId: String? = null,
) {
    fun toDomain(): Track {
        val isYt = serverId == YT_MUSIC_SERVER_ID
        return Track(
            id = id,
            sourceId = serverId,
            uri = if (isYt) {
                "astral://ytmusic/track/$remoteTrackId"
            } else {
                "astral://remote/$serverId/$remoteTrackId"
            },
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
            isFavorite = isFavorite,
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
            source = TrackSource.ONLINE,
            artistBrowseId = artistBrowseId,
            albumBrowseId = albumBrowseId,
        )
    }

    companion object {
        const val YT_MUSIC_SERVER_ID = "online:ytmusic"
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

    @Query("SELECT * FROM online_tracks WHERE isFavorite = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<OnlineTrackEntity>>

    @Query("SELECT id FROM online_tracks WHERE isFavorite = 1")
    fun observeFavoriteIds(): Flow<List<String>>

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

    @Query("SELECT * FROM online_tracks WHERE id = :trackId LIMIT 1")
    suspend fun getById(trackId: String): OnlineTrackEntity?

    @Query("SELECT * FROM online_tracks WHERE id IN (:ids)")
    suspend fun getByIdsChunk(ids: List<String>): List<OnlineTrackEntity>

    @Query("UPDATE online_tracks SET isFavorite = :favorite WHERE id = :trackId")
    suspend fun setFavorite(trackId: String, favorite: Boolean): Int

    @Transaction
    suspend fun toggleFavoriteAtomic(
        trackId: String,
        fallbackIsFavorite: Boolean,
        ytEntityBuilder: ((Boolean) -> OnlineTrackEntity)?,
    ): Boolean? {
        val existing = getById(trackId)
        if (existing != null) {
            val nextFav = !existing.isFavorite
            setFavorite(trackId, nextFav)
            return nextFav
        }
        if (ytEntityBuilder == null) {
            return null
        }
        val nextFav = !fallbackIsFavorite
        upsertAll(listOf(ytEntityBuilder(nextFav)))
        return nextFav
    }

    @Transaction
    suspend fun cacheTracksPreservingFavorites(items: List<OnlineTrackEntity>) {
        if (items.isEmpty()) return
        val existingById = items.map { it.id }
            .distinct()
            .chunked(250)
            .flatMap { chunk -> getByIdsChunk(chunk) }
            .associateBy { it.id }
        val merged = items.map { incoming ->
            val existing = existingById[incoming.id]
            if (existing == null) {
                incoming
            } else {
                incoming.copy(
                    codec = incoming.codec.takeIf { it.isNotBlank() && it != "YT STREAM" } ?: existing.codec,
                    bitDepth = incoming.bitDepth ?: existing.bitDepth,
                    sampleRateHz = incoming.sampleRateHz ?: existing.sampleRateHz,
                    bitrateKbps = incoming.bitrateKbps ?: existing.bitrateKbps,
                    channelCount = incoming.channelCount ?: existing.channelCount,
                    isFavorite = existing.isFavorite,
                    artistBrowseId = incoming.artistBrowseId ?: existing.artistBrowseId,
                    albumBrowseId = incoming.albumBrowseId ?: existing.albumBrowseId,
                )
            }
        }
        merged.chunked(250).forEach { chunk ->
            upsertAll(chunk)
        }
    }

    @Query("SELECT id FROM online_tracks WHERE serverId = :serverId AND isFavorite = 1")
    suspend fun getFavoriteIdsForServer(serverId: String): List<String>

    @Query("DELETE FROM online_tracks WHERE serverId = :serverId")
    suspend fun deleteForServer(serverId: String)

    @Upsert
    suspend fun upsertAll(items: List<OnlineTrackEntity>)

    @Transaction
    suspend fun replaceForServer(serverId: String, items: List<OnlineTrackEntity>) {
        val favoriteIds = getFavoriteIdsForServer(serverId).toHashSet()
        deleteForServer(serverId)
        if (items.isNotEmpty()) {
            val merged = if (favoriteIds.isEmpty()) {
                items
            } else {
                items.map { entity ->
                    if (entity.id in favoriteIds) entity.copy(isFavorite = true) else entity
                }
            }
            merged.chunked(250).forEach { chunk ->
                upsertAll(chunk)
            }
        }
    }
}

@Database(
    entities = [OnlineTrackEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class OnlineCacheDatabase : RoomDatabase() {
    abstract fun onlineTrackDao(): OnlineTrackDao

    companion object {
        private fun ensureLatestColumns(db: SupportSQLiteDatabase) {
            val existingColumns = HashSet<String>()
            db.query("PRAGMA table_info(online_tracks)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIndex >= 0) {
                        existingColumns.add(cursor.getString(nameIndex))
                    }
                }
            }
            if ("isFavorite" !in existingColumns) {
                db.execSQL(
                    "ALTER TABLE online_tracks ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0",
                )
            }
            if ("artistBrowseId" !in existingColumns) {
                db.execSQL(
                    "ALTER TABLE online_tracks ADD COLUMN artistBrowseId TEXT",
                )
            }
            if ("albumBrowseId" !in existingColumns) {
                db.execSQL(
                    "ALTER TABLE online_tracks ADD COLUMN albumBrowseId TEXT",
                )
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = ensureLatestColumns(db)
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = ensureLatestColumns(db)
        }

        private val MIGRATION_1_3 = object : Migration(1, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = ensureLatestColumns(db)
        }

        @Suppress("DEPRECATION")
        fun build(context: Context): OnlineCacheDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                OnlineCacheDatabase::class.java,
                "astral_online_cache.db",
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_1_3)
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
