package com.openmusicguessr.app.di

import com.openmusicguessr.app.core.offline.MediaStoreOfflineAudioStore
import com.openmusicguessr.app.core.offline.OfflineAudioStore
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
import com.openmusicguessr.app.core.source.local.LocalMediaStoreMusicSource
import com.openmusicguessr.app.core.source.navidrome.NavidromeMusicSource
import com.openmusicguessr.app.core.source.offline.OfflineLibraryMusicSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

/**
 * Registers every MusicSource via multibinding. Adding a backend only requires a new binding
 * here - no UI or game-logic changes.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class SourcesModule {

    @Binds
    @IntoSet
    abstract fun bindLocalSource(impl: LocalMediaStoreMusicSource): MusicSource

    @Binds
    @IntoSet
    abstract fun bindJellyfinSource(impl: JellyfinMusicSource): MusicSource

    @Binds
    @IntoSet
    abstract fun bindNavidromeSource(impl: NavidromeMusicSource): MusicSource

    @Binds
    @IntoSet
    abstract fun bindOfflineSource(impl: OfflineLibraryMusicSource): MusicSource

    @Binds
    @Singleton
    abstract fun bindOfflineAudioStore(impl: MediaStoreOfflineAudioStore): OfflineAudioStore
}
