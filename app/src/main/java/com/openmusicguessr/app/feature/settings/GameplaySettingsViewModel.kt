package com.openmusicguessr.app.feature.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.AppLanguage
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.core.model.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class GameplaySettingsViewModel @Inject constructor(
    private val userPreferencesStore: UserPreferencesStore,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = userPreferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    fun setTriggerMode(mode: TriggerMode) = launch { userPreferencesStore.setTriggerMode(mode) }
    fun setCountdownSeconds(seconds: Int) = launch { userPreferencesStore.setCountdownSeconds(seconds) }
    fun setDurationMode(mode: DurationMode) = launch { userPreferencesStore.setDurationMode(mode) }
    fun setIntroSkipSeconds(seconds: Int) = launch { userPreferencesStore.setIntroSkipSeconds(seconds) }
    fun setLaunchDirectly(enabled: Boolean) = launch { userPreferencesStore.setLaunchDirectlyToScanner(enabled) }
    fun setPauseOnFlipUp(enabled: Boolean) = launch { userPreferencesStore.setPauseOnFlipUp(enabled) }
    fun setKeepScreenOn(enabled: Boolean) = launch { userPreferencesStore.setKeepScreenOn(enabled) }
    fun setHaptics(enabled: Boolean) = launch { userPreferencesStore.setHapticsEnabled(enabled) }
    fun setDefaultRegion(lang: String) = launch { userPreferencesStore.setDefaultRegionLang(lang) }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            userPreferencesStore.setAppLanguage(language)
            if (language == AppLanguage.SYSTEM) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
            } else {
                AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(language.tag ?: "en"),
                )
            }
        }
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
