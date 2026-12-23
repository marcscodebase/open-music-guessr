package com.openmusicguessr.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.JellyfinAuthMode
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.model.StreamingQuality
import com.openmusicguessr.app.core.network.ServerUrlNormalizer
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.SourceScopeFilter
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class JellyfinUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val apiKey: String = "",
    val authMode: JellyfinAuthMode = JellyfinAuthMode.PASSWORD,
    val quality: StreamingQuality = StreamingQuality.DIRECT,
    val scopes: List<SourceScopeFilter> = emptyList(),
    val scopeId: String? = null,
    val scopeName: String? = null,
    val searchWholeServerFallback: Boolean = false,
    val deviceId: String = "",
    val signedIn: Boolean = false,
    val busy: Boolean = false,
    val statusMessage: String? = null,
    val error: JellyfinConfigError? = null,
    val errorDetail: String? = null,
    val saved: Boolean = false,
    val scopeLoadFailed: Boolean = false,
) {
    override fun toString(): String =
        "JellyfinUiState(serverUrl=$serverUrl, username=$username, password=[redacted], " +
            "apiKey=[redacted], authMode=$authMode, signedIn=$signedIn, busy=$busy, error=$error)"
}

enum class JellyfinConfigError {
    INVALID_URL,
    CREDENTIALS_REQUIRED,
    API_KEY_REQUIRED,
    LOGIN_FAILED,
    CONNECTION_FAILED,
}

@HiltViewModel
class JellyfinConfigViewModel @Inject constructor(
    private val source: JellyfinMusicSource,
    private val sourceConfigStore: SourceConfigStore,
    private val userPreferencesStore: UserPreferencesStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(JellyfinUiState())
    val uiState: StateFlow<JellyfinUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val config = sourceConfigStore.getJellyfinConfig()
            val token = sourceConfigStore.getJellyfinAccessToken()
            val apiKey = sourceConfigStore.getJellyfinApiKey()
            val signedIn = config.userId != null &&
                if (config.authMode == JellyfinAuthMode.API_KEY) !apiKey.isNullOrBlank() else !token.isNullOrBlank()
            _uiState.update {
                it.copy(
                    serverUrl = config.serverUrl,
                    username = config.username,
                    authMode = config.authMode,
                    quality = config.quality,
                    scopeId = config.scopeId,
                    scopeName = config.scopeName,
                    searchWholeServerFallback = config.searchWholeServerFallback,
                    deviceId = config.deviceId,
                    signedIn = signedIn,
                )
            }
            if (signedIn) {
                loadScopes()
                testConnection()
            }
        }
    }

    fun onServerUrlChange(value: String) = _uiState.update { it.copy(serverUrl = value) }
    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value) }
    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value) }
    fun onApiKeyChange(value: String) = _uiState.update { it.copy(apiKey = value) }
    fun onQualityChange(value: StreamingQuality) = _uiState.update { it.copy(quality = value) }
    fun onAuthModeChange(value: JellyfinAuthMode) = _uiState.update { it.copy(authMode = value) }

    fun onScopeSelected(scope: SourceScopeFilter?) = _uiState.update {
        it.copy(scopeId = scope?.id, scopeName = scope?.name)
    }

    fun setSearchWholeServerFallback(enabled: Boolean) = _uiState.update {
        it.copy(searchWholeServerFallback = enabled)
    }

    fun clearMessages() = _uiState.update {
        it.copy(error = null, errorDetail = null, statusMessage = null, saved = false)
    }

    fun saveOrAuthenticate() {
        val state = _uiState.value
        if (state.busy) return
        val normalized = ServerUrlNormalizer.normalize(state.serverUrl)
        if (normalized == null) {
            _uiState.update { it.copy(error = JellyfinConfigError.INVALID_URL) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, errorDetail = null, statusMessage = null, saved = false) }
            try {
                if (state.signedIn) {
                    persist(
                        state.copy(serverUrl = normalized),
                        sessionUserId = sourceConfigStore.getJellyfinConfig().userId,
                        serverId = sourceConfigStore.getJellyfinConfig().serverId,
                        serverName = sourceConfigStore.getJellyfinConfig().serverName,
                    )
                    _uiState.update { it.copy(saved = true, busy = false) }
                    return@launch
                }

                if (state.authMode == JellyfinAuthMode.PASSWORD) {
                    if (state.username.isBlank() || state.password.isBlank()) {
                        _uiState.update { it.copy(error = JellyfinConfigError.CREDENTIALS_REQUIRED, busy = false) }
                        return@launch
                    }
                    val result = source.signInWithPassword(normalized, state.username, state.password)
                    result.fold(
                        onSuccess = { session ->
                            sourceConfigStore.setJellyfinAccessToken(session.accessToken)
                            sourceConfigStore.setJellyfinApiKey(null)
                            persist(
                                state.copy(
                                    serverUrl = normalized,
                                    password = "",
                                    deviceId = state.deviceId.ifBlank { UUID.randomUUID().toString() },
                                ),
                                sessionUserId = session.userId,
                                serverId = session.serverId,
                                serverName = session.serverName,
                            )
                            userPreferencesStore.setActiveSourceId("jellyfin")
                            _uiState.update { it.copy(signedIn = true, saved = true, busy = false) }
                            loadScopes()
                            testConnection()
                        },
                        onFailure = { error ->
                            _uiState.update {
                                it.copy(
                                    error = JellyfinConfigError.LOGIN_FAILED,
                                    errorDetail = error.message,
                                    busy = false,
                                )
                            }
                        },
                    )
                } else {
                    if (state.apiKey.isBlank()) {
                        _uiState.update { it.copy(error = JellyfinConfigError.API_KEY_REQUIRED, busy = false) }
                        return@launch
                    }
                    val result = source.signInWithApiKey(normalized, state.apiKey)
                    result.fold(
                        onSuccess = { session ->
                            sourceConfigStore.setJellyfinApiKey(session.accessToken)
                            sourceConfigStore.setJellyfinAccessToken(null)
                            persist(
                                state.copy(
                                    serverUrl = normalized,
                                    apiKey = "",
                                    deviceId = state.deviceId.ifBlank { UUID.randomUUID().toString() },
                                ),
                                sessionUserId = session.userId,
                                serverId = session.serverId,
                                serverName = session.serverName,
                            )
                            userPreferencesStore.setActiveSourceId("jellyfin")
                            _uiState.update { it.copy(signedIn = true, saved = true, busy = false) }
                            loadScopes()
                            testConnection()
                        },
                        onFailure = { error ->
                            _uiState.update {
                                it.copy(
                                    error = JellyfinConfigError.LOGIN_FAILED,
                                    errorDetail = error.message,
                                    busy = false,
                                )
                            }
                        },
                    )
                }
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        error = JellyfinConfigError.LOGIN_FAILED,
                        errorDetail = error.message,
                        busy = false,
                    )
                }
            }
        }
    }

    private suspend fun persist(
        state: JellyfinUiState,
        sessionUserId: String?,
        serverId: String?,
        serverName: String?,
    ) {
        sourceConfigStore.saveJellyfinConfig(
            JellyfinConfig(
                serverUrl = state.serverUrl,
                username = state.username,
                userId = sessionUserId,
                serverId = serverId,
                serverName = serverName,
                scopeId = state.scopeId,
                scopeName = state.scopeName,
                authMode = state.authMode,
                quality = state.quality,
                deviceId = state.deviceId.ifBlank { UUID.randomUUID().toString() },
                searchWholeServerFallback = state.searchWholeServerFallback,
            ),
        )
    }

    fun testConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true) }
            when (val result = source.testConnection()) {
                is ConnectionTestResult.Success -> _uiState.update {
                    it.copy(
                        busy = false,
                        statusMessage = buildString {
                            append(result.serverInfo)
                            result.trackCount?.let { count -> append(" · ").append(count) }
                        },
                        error = null,
                        errorDetail = null,
                    )
                }

                is ConnectionTestResult.Failure -> _uiState.update {
                    it.copy(
                        busy = false,
                        error = JellyfinConfigError.CONNECTION_FAILED,
                        errorDetail = result.reason,
                    )
                }
            }
        }
    }

    fun loadScopes() {
        viewModelScope.launch {
            val result = source.listScopeFilters()
            result.fold(
                onSuccess = { scopes ->
                    _uiState.update { it.copy(scopes = scopes, scopeLoadFailed = scopes.isEmpty()) }
                },
                onFailure = {
                    _uiState.update { it.copy(scopeLoadFailed = true) }
                },
            )
        }
    }

    fun signOut() {
        viewModelScope.launch {
            sourceConfigStore.clearJellyfin()
            _uiState.value = JellyfinUiState()
        }
    }
}
