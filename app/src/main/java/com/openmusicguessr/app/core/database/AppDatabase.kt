package com.openmusicguessr.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        GamesetEntity::class,
        ResolvedCardEntity::class,
        CardTrackOverrideEntity::class,
        PlayHistoryEntity::class,
        OfflineDownloadEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun gamesetDao(): GamesetDao
    abstract fun resolvedCardDao(): ResolvedCardDao
    abstract fun cardTrackOverrideDao(): CardTrackOverrideDao
    abstract fun playHistoryDao(): PlayHistoryDao
    abstract fun offlineDownloadDao(): OfflineDownloadDao

    companion object {
        /** Adds the offline download index without touching existing resolution/history data. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `offline_downloads` (" +
                        "`sku` TEXT NOT NULL, " +
                        "`cardNumber` TEXT NOT NULL, " +
                        "`sourceId` TEXT NOT NULL, " +
                        "`trackId` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`artist` TEXT NOT NULL, " +
                        "`album` TEXT, " +
                        "`year` INTEGER, " +
                        "`quality` TEXT NOT NULL, " +
                        "`contentUri` TEXT NOT NULL, " +
                        "`relativePath` TEXT NOT NULL, " +
                        "`displayName` TEXT NOT NULL, " +
                        "`sizeBytes` INTEGER NOT NULL, " +
                        "`downloadedAtEpochMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sku`, `cardNumber`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_offline_downloads_sku` " +
                        "ON `offline_downloads` (`sku`)",
                )
            }
        }
    }
}
