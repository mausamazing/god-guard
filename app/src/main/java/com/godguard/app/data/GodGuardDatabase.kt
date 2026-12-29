package com.godguard.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AllowlistEntity::class,
        DailyLimitEntity::class,
        TamperEventEntity::class,
        RemoteRequestEntity::class,
        AppUsageCacheEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class GodGuardDatabase : RoomDatabase() {
    abstract fun allowlistDao(): AllowlistDao
    abstract fun dailyLimitDao(): DailyLimitDao
    abstract fun tamperEventDao(): TamperEventDao
    abstract fun remoteRequestDao(): RemoteRequestDao
    abstract fun appUsageCacheDao(): AppUsageCacheDao

    companion object {
        @Volatile
        private var INSTANCE: GodGuardDatabase? = null

        fun getInstance(context: Context): GodGuardDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GodGuardDatabase::class.java,
                    "god_guard.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
