package com.fahriadison.astral.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    version = 2,
    exportSchema = true,
)
abstract class AstralDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun historyDao(): HistoryDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val existingColumns = HashSet<String>()
                db.query("PRAGMA table_info(tracks)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0) {
                            existingColumns.add(cursor.getString(nameIdx))
                        }
                    }
                }
                if ("replayGainTrackDb" !in existingColumns) {
                    db.execSQL("ALTER TABLE tracks ADD COLUMN replayGainTrackDb REAL")
                }
                if ("replayGainTrackPeak" !in existingColumns) {
                    db.execSQL("ALTER TABLE tracks ADD COLUMN replayGainTrackPeak REAL")
                }
                if ("replayGainAlbumDb" !in existingColumns) {
                    db.execSQL("ALTER TABLE tracks ADD COLUMN replayGainAlbumDb REAL")
                }
            }
        }

        fun build(context: Context): AstralDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                AstralDatabase::class.java,
                "astral.db",
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
