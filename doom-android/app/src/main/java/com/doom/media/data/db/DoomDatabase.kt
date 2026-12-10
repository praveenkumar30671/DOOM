package com.doom.media.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        MediaEntity::class,
        PlaylistEntity::class,
        BookmarkEntity::class,
        PreferenceEntry::class
    ],
    version = 1,
    exportSchema = false
)
abstract class DoomDatabase : RoomDatabase() {
    abstract fun doomDao(): DoomDao

    companion object {
        @Volatile
        private var INSTANCE: DoomDatabase? = null

        fun getInstance(context: Context): DoomDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DoomDatabase::class.java,
                    "doom_media.db"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
