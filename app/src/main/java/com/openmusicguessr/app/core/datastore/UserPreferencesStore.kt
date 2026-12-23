package com.openmusicguessr.app.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.openmusicguessr.app.core.model.AppLanguage
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.OfflineDownloadQuality
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.core.model.WireGuardMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UserPreferencesStore @Inject constructor(
    @param:UserPrefsDataStore private val dataStore: DataStore<Preferences>,
) {

    val preferences: Flow<UserPreferences> = dataStore.data.map { prefs ->
        UserPreferences(
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            activeSourceId = prefs[KEY_ACTIVE_SOURCE] ?: "local",
            fallbackSourceIds = prefs[KEY_FALLBACK_SOURCES]?.toList().orEmpty(),
            triggerMode = TriggerMode.fromNameOrDefault(prefs[KEY_TRIGGER_MODE]),
            countdownSeconds = (prefs[KEY_COUNTDOWN_SECONDS] ?: 3).coerceIn(1, 10),
            durationMode = DurationMode.fromNameOrDefault(prefs[KEY_DURATION_MODE]),
            introSkipSeconds = (prefs[KEY_INTRO_SKIP_SECONDS] ?: 0).coerceIn(0, 120),
            launchDirectlyToScanner = prefs[KEY_LAUNCH_SCANNER] ?: false,
            pauseOnFlipUp = prefs[KEY_PAUSE_ON_FLIP_UP] ?: false,
            keepScreenOn = prefs[KEY_KEEP_SCREEN_ON] ?: true,
            hapticsEnabled = prefs[KEY_HAPTICS] ?: true,
            defaultRegionLang = prefs[KEY_DEFAULT_REGION] ?: "de",
            lastGamesetSyncEpochMs = prefs[KEY_LAST_GAMESET_SYNC] ?: 0L,
            gamesetEtag = prefs[KEY_GAMESET_ETAG],
            bundledDatasetVersion = prefs[KEY_BUNDLED_DATASET_VERSION] ?: 0,
            wireGuardMode = WireGuardMode.fromNameOrDefault(prefs[KEY_WIREGUARD_MODE]),
            appLanguage = AppLanguage.fromTag(prefs[KEY_APP_LANGUAGE]),
            offlineDownloadQuality = OfflineDownloadQuality.fromNameOrDefault(
                prefs[KEY_OFFLINE_DOWNLOAD_QUALITY],
            ),
        )
    }

    suspend fun current(): UserPreferences = preferences.first()

    suspend fun setOnboardingCompleted(completed: Boolean) = edit { prefs ->
        prefs[KEY_ONBOARDING_COMPLETED] = completed
    }

    suspend fun setActiveSourceId(sourceId: String) = edit { prefs ->
        prefs[KEY_ACTIVE_SOURCE] = sourceId
    }

    suspend fun setFallbackSourceIds(sourceIds: List<String>) = edit { prefs ->
        prefs[KEY_FALLBACK_SOURCES] = sourceIds.toSet()
    }

    suspend fun setTriggerMode(mode: TriggerMode) = edit { prefs ->
        prefs[KEY_TRIGGER_MODE] = mode.name
    }

    suspend fun setCountdownSeconds(seconds: Int) = edit { prefs ->
        prefs[KEY_COUNTDOWN_SECONDS] = seconds.coerceIn(1, 10)
    }

    suspend fun setDurationMode(mode: DurationMode) = edit { prefs ->
        prefs[KEY_DURATION_MODE] = mode.name
    }

    suspend fun setIntroSkipSeconds(seconds: Int) = edit { prefs ->
        prefs[KEY_INTRO_SKIP_SECONDS] = seconds.coerceIn(0, 120)
    }

    suspend fun setLaunchDirectlyToScanner(enabled: Boolean) = edit { prefs ->
        prefs[KEY_LAUNCH_SCANNER] = enabled
    }

    suspend fun setPauseOnFlipUp(enabled: Boolean) = edit { prefs ->
        prefs[KEY_PAUSE_ON_FLIP_UP] = enabled
    }

    suspend fun setKeepScreenOn(enabled: Boolean) = edit { prefs ->
        prefs[KEY_KEEP_SCREEN_ON] = enabled
    }

    suspend fun setHapticsEnabled(enabled: Boolean) = edit { prefs ->
        prefs[KEY_HAPTICS] = enabled
    }

    suspend fun setDefaultRegionLang(lang: String) = edit { prefs ->
        prefs[KEY_DEFAULT_REGION] = lang.lowercase()
    }

    suspend fun setGamesetSync(epochMs: Long, etag: String?) = edit { prefs ->
        prefs[KEY_LAST_GAMESET_SYNC] = epochMs
        if (etag != null) prefs[KEY_GAMESET_ETAG] = etag else prefs.remove(KEY_GAMESET_ETAG)
    }

    suspend fun setWireGuardMode(mode: WireGuardMode) = edit { prefs ->
        prefs[KEY_WIREGUARD_MODE] = mode.name
    }

    suspend fun setBundledDatasetVersion(version: Int) = edit { prefs ->
        prefs[KEY_BUNDLED_DATASET_VERSION] = version
    }

    suspend fun setAppLanguage(language: AppLanguage) = edit { prefs ->
        if (language.tag == null) prefs.remove(KEY_APP_LANGUAGE) else prefs[KEY_APP_LANGUAGE] = language.tag
    }

    suspend fun setOfflineDownloadQuality(quality: OfflineDownloadQuality) = edit { prefs ->
        prefs[KEY_OFFLINE_DOWNLOAD_QUALITY] = quality.name
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        dataStore.edit(block)
    }

    private companion object {
        val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val KEY_ACTIVE_SOURCE = stringPreferencesKey("active_source_id")
        val KEY_FALLBACK_SOURCES = stringSetPreferencesKey("fallback_source_ids")
        val KEY_TRIGGER_MODE = stringPreferencesKey("trigger_mode")
        val KEY_COUNTDOWN_SECONDS = intPreferencesKey("countdown_seconds")
        val KEY_DURATION_MODE = stringPreferencesKey("duration_mode")
        val KEY_INTRO_SKIP_SECONDS = intPreferencesKey("intro_skip_seconds")
        val KEY_LAUNCH_SCANNER = booleanPreferencesKey("launch_directly_to_scanner")
        val KEY_PAUSE_ON_FLIP_UP = booleanPreferencesKey("pause_on_flip_up")
        val KEY_KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val KEY_HAPTICS = booleanPreferencesKey("haptics_enabled")
        val KEY_DEFAULT_REGION = stringPreferencesKey("default_region_lang")
        val KEY_LAST_GAMESET_SYNC = longPreferencesKey("last_gameset_sync_epoch_ms")
        val KEY_GAMESET_ETAG = stringPreferencesKey("gameset_etag")
        val KEY_BUNDLED_DATASET_VERSION = intPreferencesKey("bundled_dataset_version")
        val KEY_WIREGUARD_MODE = stringPreferencesKey("wireguard_mode")
        val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
        val KEY_OFFLINE_DOWNLOAD_QUALITY = stringPreferencesKey("offline_download_quality")
    }
}
