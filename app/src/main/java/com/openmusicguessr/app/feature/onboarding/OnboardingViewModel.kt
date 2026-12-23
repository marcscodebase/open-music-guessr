package com.openmusicguessr.app.feature.onboarding

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.AppLanguage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingUiState(
    val step: Int = 1,
    val language: AppLanguage? = null,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val userPreferencesStore: UserPreferencesStore,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        OnboardingUiState(step = savedStateHandle.get<Int>(KEY_STEP) ?: 1),
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val preferences = userPreferencesStore.current()
            _uiState.update {
                it.copy(language = preferences.appLanguage.takeIf { language -> language != AppLanguage.SYSTEM })
            }
        }
    }

    fun selectLanguage(language: AppLanguage) {
        _uiState.update { it.copy(language = language) }
        AppCompatDelegate.setApplicationLocales(
            LocaleListCompat.forLanguageTags(language.tag ?: "en"),
        )
        viewModelScope.launch { userPreferencesStore.setAppLanguage(language) }
        next()
    }

    fun next() {
        updateStep((_uiState.value.step + 1).coerceAtMost(TOTAL_STEPS))
    }

    fun back() {
        updateStep((_uiState.value.step - 1).coerceAtLeast(1))
    }

    private fun updateStep(step: Int) {
        savedStateHandle[KEY_STEP] = step
        _uiState.update { it.copy(step = step) }
    }

    fun selectSource(sourceId: String) {
        viewModelScope.launch { userPreferencesStore.setActiveSourceId(sourceId) }
    }

    fun complete(onDone: () -> Unit) {
        viewModelScope.launch {
            userPreferencesStore.setOnboardingCompleted(true)
            onDone()
        }
    }

    companion object {
        const val TOTAL_STEPS = 3
        private const val KEY_STEP = "onboarding_step"
    }
}
