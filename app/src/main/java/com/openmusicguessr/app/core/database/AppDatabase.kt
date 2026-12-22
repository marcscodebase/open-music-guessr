package com.openmusicguessr.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        GamesetEntity::class,
        ResolvedCardEntity::class,
        CardTrackOverrideEntity::class,
        PlayHistoryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun gamesetDao(): GamesetDao
    abstract fun resolvedCardDao(): ResolvedCardDao
    abstract fun cardTrackOverrideDao(): CardTrackOverrideDao
    abstract fun playHistoryDao(): PlayHistoryDao
}
