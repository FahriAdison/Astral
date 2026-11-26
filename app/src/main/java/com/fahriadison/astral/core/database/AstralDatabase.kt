package com.fahriadison.astral.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.fahriadison.astral.core.database.dao.HistoryDao
import com.fahriadison.astral.core.database.dao.PlaylistDao
import com.fahriadison.astral.core.database.dao.TrackDao
import com.fahriadison.astral.core.database.entity.HistoryEntity
import com.fahriadison.astral.core.database.entity.PlaylistEntity
import com.fahriadison.astral.core.database.entity.PlaylistTrackCrossRef
import com.fahriadison.astral.core.database.entity.TrackEntity

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        HistoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AstralDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun historyDao(): HistoryDao

    companion object {
        fun build(context: Context): AstralDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AstralDatabase::class.java,
                "astral.db",
            ).build()
        }
    }
}
