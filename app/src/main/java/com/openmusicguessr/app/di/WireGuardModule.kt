package com.openmusicguessr.app.di

import com.openmusicguessr.app.core.network.wireguard.DefaultWireGuardDirectProber
import com.openmusicguessr.app.core.network.wireguard.JniWireGuardNativeEngine
import com.openmusicguessr.app.core.network.wireguard.WireGuardDirectProber
import com.openmusicguessr.app.core.network.wireguard.WireGuardNativeEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WireGuardModule {

    @Binds
    @Singleton
    abstract fun bindNativeEngine(impl: JniWireGuardNativeEngine): WireGuardNativeEngine

    @Binds
    @Singleton
    abstract fun bindDirectProber(impl: DefaultWireGuardDirectProber): WireGuardDirectProber
}
