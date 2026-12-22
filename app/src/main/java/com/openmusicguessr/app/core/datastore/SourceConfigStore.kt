package com.openmusicguessr.app.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.model.LocalMusicConfig
import com.openmusicguessr.app.core.model.NavidromeConfig
import com.openmusicguessr.app.core.security.SecureCredentialStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Non-secret backend configuration (URLs, scopes, quality) in DataStore; all passwords, API keys
 * and tokens go through [SecureCredentialStore] and never touch plain preferences.
 */
@Singleton
class SourceConfigStore @Inject constructor(
    @param:SourceConfigDataStore private val dataStore: DataStore<Preferences>,
    private val secureCredentialStore: SecureCredentialStore,
    private val json: Json,
) {

    val jellyfinConfig: Flow<JellyfinConfig> = dataStore.data.map { prefs ->
        decode(prefs[KEY_JELLYFIN_CONFIG], JellyfinConfig())
    }

    val navidromeConfig: Flow<NavidromeConfig> = dataStore.data.map { prefs ->
        decode(prefs[KEY_NAVIDROME_CONFIG], NavidromeConfig())
    }

    val localConfig: Flow<LocalMusicConfig> = dataStore.data.map { prefs ->
        decode(prefs[KEY_LOCAL_CONFIG], LocalMusicConfig())
    }

    suspend fun getJellyfinConfig(): JellyfinConfig = jellyfinConfig.first()

    suspend fun saveJellyfinConfig(config: JellyfinConfig) = edit { prefs ->
        prefs[KEY_JELLYFIN_CONFIG] = json.encodeToString(JellyfinConfig.serializer(), config)
    }

    suspend fun clearJellyfin() {
        edit { prefs -> prefs.remove(KEY_JELLYFIN_CONFIG) }
        secureCredentialStore.remove(CRED_JELLYFIN_TOKEN)
        secureCredentialStore.remove(CRED_JELLYFIN_API_KEY)
        secureCredentialStore.remove(CRED_JELLYFIN_PASSWORD)
    }

    suspend fun getJellyfinAccessToken(): String? = secureCredentialStore.get(CRED_JELLYFIN_TOKEN)

    suspend fun setJellyfinAccessToken(token: String?) =
        secureCredentialStore.put(CRED_JELLYFIN_TOKEN, token)

    suspend fun getJellyfinApiKey(): String? = secureCredentialStore.get(CRED_JELLYFIN_API_KEY)

    suspend fun setJellyfinApiKey(apiKey: String?) =
        secureCredentialStore.put(CRED_JELLYFIN_API_KEY, apiKey)

    suspend fun getJellyfinPassword(): String? = secureCredentialStore.get(CRED_JELLYFIN_PASSWORD)

    suspend fun setJellyfinPassword(password: String?) =
        secureCredentialStore.put(CRED_JELLYFIN_PASSWORD, password)

    suspend fun getNavidromeConfig(): NavidromeConfig = navidromeConfig.first()

    suspend fun saveNavidromeConfig(config: NavidromeConfig) = edit { prefs ->
        prefs[KEY_NAVIDROME_CONFIG] = json.encodeToString(NavidromeConfig.serializer(), config)
    }

    suspend fun clearNavidrome() {
        edit { prefs -> prefs.remove(KEY_NAVIDROME_CONFIG) }
        secureCredentialStore.remove(CRED_NAVIDROME_PASSWORD)
    }

    suspend fun getNavidromePassword(): String? = secureCredentialStore.get(CRED_NAVIDROME_PASSWORD)

    suspend fun setNavidromePassword(password: String?) =
        secureCredentialStore.put(CRED_NAVIDROME_PASSWORD, password)

    suspend fun getLocalConfig(): LocalMusicConfig = localConfig.first()

    suspend fun saveLocalConfig(config: LocalMusicConfig) = edit { prefs ->
        prefs[KEY_LOCAL_CONFIG] = json.encodeToString(LocalMusicConfig.serializer(), config)
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit(block)
    }

    private inline fun <reified T> decode(raw: String?, fallback: T): T =
        raw?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() } ?: fallback

    private companion object {
        val KEY_JELLYFIN_CONFIG = stringPreferencesKey("jellyfin_config")
        val KEY_NAVIDROME_CONFIG = stringPreferencesKey("navidrome_config")
        val KEY_LOCAL_CONFIG = stringPreferencesKey("local_config")

        const val CRED_JELLYFIN_TOKEN = "jellyfin_access_token"
        const val CRED_JELLYFIN_API_KEY = "jellyfin_api_key"
        const val CRED_JELLYFIN_PASSWORD = "jellyfin_password"
        const val CRED_NAVIDROME_PASSWORD = "navidrome_password"
    }
}
