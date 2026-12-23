package com.openmusicguessr.app.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import com.openmusicguessr.app.core.security.AndroidKeystoreCryptoCipher
import com.openmusicguessr.app.core.security.CryptoCipher
import com.openmusicguessr.app.core.security.EncryptedSecureCredentialStore
import com.openmusicguessr.app.core.security.SecureCredentialStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class UserPrefsDataStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SourceConfigDataStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SecureDataStore

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class WireGuardDataStore

@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {

    @Provides
    @Singleton
    @UserPrefsDataStore
    fun provideUserPreferencesDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { context.preferencesDataStoreFile("user_preferences") },
    )

    @Provides
    @Singleton
    @SourceConfigDataStore
    fun provideSourceConfigDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { context.preferencesDataStoreFile("source_config") },
    )

    @Provides
    @Singleton
    @SecureDataStore
    fun provideSecureDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { context.preferencesDataStoreFile("secure_credentials") },
    )

    @Provides
    @Singleton
    @WireGuardDataStore
    fun provideWireGuardDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        produceFile = { context.preferencesDataStoreFile("wireguard_secure") },
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SecurityBindingsModule {

    @Binds
    @Singleton
    abstract fun bindCryptoCipher(impl: AndroidKeystoreCryptoCipher): CryptoCipher

    @Binds
    @Singleton
    abstract fun bindSecureCredentialStore(impl: EncryptedSecureCredentialStore): SecureCredentialStore

    @Binds
    @Singleton
    abstract fun bindWireGuardConfigStore(impl: EncryptedWireGuardConfigStore): WireGuardConfigStore
}
