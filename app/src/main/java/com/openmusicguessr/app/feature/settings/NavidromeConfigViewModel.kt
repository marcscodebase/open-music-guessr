package com.openmusicguessr.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.NavidromeConfig
import com.openmusicguessr.app.core.model.NavidromeFormat
import com.openmusicguessr.app.core.network.ServerUrlNormalizer
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.SourceScopeFilter
import com.openmusicguessr.app.core.source.navidrome.NavidromeMusicSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class NavidromeConfigError {
    INVALID_URL,
    CREDENTIALS_REQUIRED,
    LOGIN_FAILED,
    CONNECTION_FAILED,
}

data class NavidromeUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val playlists: List<SourceScopeFilter> = emptyList(),
    val playlistId: String? = null,
    val playlistName: String? = null,
    val format: NavidromeFormat = NavidromeFormat.RAW,
    val searchWholeServerFallback: Boolean = false,
    val signedIn: Boolean = false,
    val busy: Boolean = false,
    val statusMessage: String? = null,
    val error: NavidromeConfigError? = null,
    val errorDetail: String? = null,
    val saved: Boolean = false,
    val playlistLoadFailed: Boolean = false,
) {
    override fun toString(): String =
        "NavidromeUiState(serverUrl=$serverUrl, username=$username, password=[redacted], " +
            "signedIn=$signedIn, busy=$busy, error=$error)"
}

@HiltViewModel
class NavidromeConfigViewModel @Inject constructor(
    private val source: NavidromeMusicSource,
    private val sourceConfigStore: SourceConfigStore,
    private val userPreferencesStore: UserPreferencesStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(NavidromeUiState())
    val uiState: StateFlow<NavidromeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val config = sourceConfigStore.getNavidromeConfig()
            val password = sourceConfigStore.getNavidromePassword()
            _uiState.update {
                it.copy(
                    serverUrl = config.serverUrl,
                    username = config.username,
                    playlistId = config.playlistId,
                    playlistName = config.playlistName,
                    format = config.format,
                    searchWholeServerFallback = config.searchWholeServerFallback,
                    signedIn = config.isConfigured && !password.isNullOrBlank(),
                )
            }
            if (config.isConfigured && !password.isNullOrBlank()) {
                loadPlaylists()
                testConnection()
            }
        }
    }

    fun onServerUrlChange(value: String) = _uiState.update { it.copy(serverUrl = value) }
    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value) }
    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value) }
    fun onFormatChange(value: NavidromeFormat) = _uiState.update { it.copy(format = value) }
    fun onPlaylistSelected(scope: SourceScopeFilter?) = _uiState.update {
        it.copy(playlistId = scope?.id, playlistName = scope?.name)
    }

    fun setSearchWholeServerFallback(enabled: Boolean) = _uiState.update {
        it.copy(searchWholeServerFallback = enabled)
    }

    fun saveOrAuthenticate() {
        val state = _uiState.value
        if (state.busy) return
        val normalized = ServerUrlNormalizer.normalize(state.serverUrl)
        if (normalized == null) {
            _uiState.update { it.copy(error = NavidromeConfigError.INVALID_URL) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(busy = true, error = null, errorDetail = null, saved = false)
            }
            try {
                if (state.signedIn) {
                    persist(state.copy(serverUrl = normalized))
                    _uiState.update { it.copy(saved = true, busy = false) }
                    return@launch
                }
                if (state.username.isBlank() || state.password.isBlank()) {
                    _uiState.update {
                        it.copy(error = NavidromeConfigError.CREDENTIALS_REQUIRED, busy = false)
                    }
                    return@launch
                }
                val result = source.signInWithPassword(normalized, state.username, state.password)
                result.fold(
                    onSuccess = {
                        sourceConfigStore.setNavidromePassword(state.password)
                        persist(state.copy(serverUrl = normalized, password = ""))
                        userPreferencesStore.setActiveSourceId("navidrome")
                        _uiState.update { it.copy(signedIn = true, saved = true, busy = false) }
                        loadPlaylists()
                        testConnection()
                    },
                    onFailure = { error ->
                        _uiState.update {
                            it.copy(
                                error = NavidromeConfigError.LOGIN_FAILED,
                                errorDetail = error.message,
                                busy = false,
                            )
                        }
                    },
                )
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        error = NavidromeConfigError.LOGIN_FAILED,
                        errorDetail = error.message,
                        busy = false,
                    )
                }
            }
        }
    }

    private suspend fun persist(state: NavidromeUiState) {
        sourceConfigStore.saveNavidromeConfig(
            NavidromeConfig(
                serverUrl = state.serverUrl,
                username = state.username,
                playlistId = state.playlistId,
                playlistName = state.playlistName,
                format = state.format,
                searchWholeServerFallback = state.searchWholeServerFallback,
            ),
        )
    }

    fun testConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true) }
            when (val result = source.testConnection()) {
                is ConnectionTestResult.Success -> _uiState.update {
                    it.copy(busy = false, statusMessage = result.serverInfo, error = null)
                }

                is ConnectionTestResult.Failure -> _uiState.update {
                    it.copy(
                        busy = false,
                        error = NavidromeConfigError.CONNECTION_FAILED,
                        errorDetail = result.reason,
                    )
                }
            }
        }
    }

    fun loadPlaylists() {
        viewModelScope.launch {
            source.listScopeFilters().fold(
                onSuccess = { playlists ->
                    _uiState.update {
                        it.copy(playlists = playlists, playlistLoadFailed = playlists.isEmpty())
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(playlistLoadFailed = true) }
                },
            )
        }
    }

    fun signOut() {
        viewModelScope.launch {
            sourceConfigStore.clearNavidrome()
            _uiState.value = NavidromeUiState()
        }
    }
}
