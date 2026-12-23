package com.openmusicguessr.app.di

import com.openmusicguessr.app.core.audio.HitsterAudioPlayer
import com.openmusicguessr.app.core.audio.PlayerEngine
import com.openmusicguessr.app.core.audio.PreviewAudioPlayer
import com.openmusicguessr.app.core.audio.PreviewEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@androidx.media3.common.util.UnstableApi
@Module
@InstallIn(SingletonComponent::class)
abstract class AudioModule {

    @Binds
    @Singleton
    abstract fun bindPlayerEngine(impl: HitsterAudioPlayer): PlayerEngine

    @Binds
    @Singleton
    abstract fun bindPreviewEngine(impl: PreviewAudioPlayer): PreviewEngine
}
