package com.openmusicguessr.app.di

import android.content.Context
import androidx.room.Room
import com.openmusicguessr.app.core.database.AppDatabase
import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.database.GamesetDao
import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.database.PlayHistoryDao
import com.openmusicguessr.app.core.database.ResolvedCardDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "open_music_guessr.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()

    @Provides
    fun provideGamesetDao(database: AppDatabase): GamesetDao = database.gamesetDao()

    @Provides
    fun provideResolvedCardDao(database: AppDatabase): ResolvedCardDao = database.resolvedCardDao()

    @Provides
    fun provideCardTrackOverrideDao(database: AppDatabase): CardTrackOverrideDao =
        database.cardTrackOverrideDao()

    @Provides
    fun providePlayHistoryDao(database: AppDatabase): PlayHistoryDao = database.playHistoryDao()

    @Provides
    fun provideOfflineDownloadDao(database: AppDatabase): OfflineDownloadDao =
        database.offlineDownloadDao()
}
