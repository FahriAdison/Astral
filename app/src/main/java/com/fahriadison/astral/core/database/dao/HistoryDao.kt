package com.fahriadison.astral.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.fahriadison.astral.core.database.entity.HistoryEntity
import com.fahriadison.astral.core.database.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

data class TrackLastPlayedRow(
    val trackId: String,
    val playedAtEpochMs: Long,
)

@Dao
interface HistoryDao {

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN play_history h ON t.id = h.trackId
        ORDER BY h.playedAtEpochMs DESC
        LIMIT :limit
        """
    )
    fun observeRecentlyPlayed(limit: Int = 25): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT t.* FROM tracks t
        INNER JOIN play_history h ON t.id = h.trackId
        ORDER BY h.playCount DESC, h.playedAtEpochMs DESC
        LIMIT :limit
        """
    )
    fun observeMostPlayed(limit: Int = 25): Flow<List<TrackEntity>>

    @Query("SELECT * FROM play_history WHERE trackId = :trackId")
    suspend fun getHistoryEntry(trackId: String): HistoryEntity?

    @Query("SELECT trackId, playedAtEpochMs FROM play_history ORDER BY playedAtEpochMs DESC LIMIT :limit")
    fun observeRecentPlayTimestamps(limit: Int = 250): Flow<List<TrackLastPlayedRow>>

    @Upsert
    suspend fun upsertHistory(entry: HistoryEntity)

    @Query("DELETE FROM play_history")
    suspend fun clearHistory()
}
