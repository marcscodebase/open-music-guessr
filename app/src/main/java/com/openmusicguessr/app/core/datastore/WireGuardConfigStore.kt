package com.openmusicguessr.app.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.openmusicguessr.app.core.model.WireGuardConfig
import com.openmusicguessr.app.core.security.CryptoCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

interface WireGuardConfigStore {
    val config: Flow<WireGuardConfig?>
    suspend fun getConfig(): WireGuardConfig?
    suspend fun saveConfig(config: WireGuardConfig)
    suspend fun clearConfig()
}

@Singleton
class EncryptedWireGuardConfigStore @Inject constructor(
    @param:WireGuardDataStore private val dataStore: DataStore<Preferences>,
    private val cryptoCipher: CryptoCipher,
    private val json: Json,
) : WireGuardConfigStore {

    override val config: Flow<WireGuardConfig?> = dataStore.data.map { prefs ->
        prefs[KEY_ENCRYPTED_CONFIG]?.let(::decode)
    }

    override suspend fun getConfig(): WireGuardConfig? = config.first()

    override suspend fun saveConfig(config: WireGuardConfig) {
        val plaintext = json.encodeToString(config).toByteArray(Charsets.UTF_8)
        val encrypted = cryptoCipher.encrypt(plaintext)
        dataStore.edit { prefs ->
            prefs[KEY_ENCRYPTED_CONFIG] = Base64.getEncoder().encodeToString(encrypted)
        }
    }

    override suspend fun clearConfig() {
        dataStore.edit { prefs -> prefs.remove(KEY_ENCRYPTED_CONFIG) }
    }

    private fun decode(encoded: String): WireGuardConfig? = runCatching {
        val decrypted = cryptoCipher.decrypt(Base64.getDecoder().decode(encoded))
        json.decodeFromString<WireGuardConfig>(decrypted.toString(Charsets.UTF_8))
    }.getOrNull()

    private companion object {
        val KEY_ENCRYPTED_CONFIG = stringPreferencesKey("encrypted_wireguard_config")
    }
}
