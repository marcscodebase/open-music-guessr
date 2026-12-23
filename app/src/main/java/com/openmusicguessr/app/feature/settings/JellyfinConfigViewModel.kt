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
import com.openmusicguessr.app.core.source.jellyfin.JellyfinInvalidUrlException
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
import com.openmusicguessr.app.core.source.jellyfin.JellyfinQuickConnectDisabledException
import com.openmusicguessr.app.core.source.jellyfin.JellyfinSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

data class JellyfinUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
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
    /** 6 digit pairing code shown while a Quick Connect request is pending. */
    val quickConnectCode: String? = null,
    val quickConnectWaiting: Boolean = false,
) {
    override fun toString(): String =
        "JellyfinUiState(serverUrl=$serverUrl, username=$username, password=[redacted], " +
            "authMode=$authMode, signedIn=$signedIn, busy=$busy, quickConnectCode=$quickConnectCode, " +
            "quickConnectWaiting=$quickConnectWaiting, error=$error)"
}

enum class JellyfinConfigError {
    INVALID_URL,
    CREDENTIALS_REQUIRED,
    LOGIN_FAILED,
    CONNECTION_FAILED,
    QUICK_CONNECT_DISABLED,
    QUICK_CONNECT_FAILED,
    QUICK_CONNECT_EXPIRED,
}

private sealed interface QuickConnectOutcome {
    data class Approved(val session: JellyfinSession) : QuickConnectOutcome
    data class Failed(val reason: String?, val connection: Boolean) : QuickConnectOutcome
    data object TimedOut : QuickConnectOutcome
}

@HiltViewModel
class JellyfinConfigViewModel @Inject constructor(
    private val source: JellyfinMusicSource,
    private val sourceConfigStore: SourceConfigStore,
    private val userPreferencesStore: UserPreferencesStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(JellyfinUiState())
    val uiState: StateFlow<JellyfinUiState> = _uiState.asStateFlow()

    private var quickConnectJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                val config = sourceConfigStore.getJellyfinConfig()
                val token = sourceConfigStore.getJellyfinAccessToken()
                // API-key logins are gone; make sure a leftover key does not linger in the keystore.
                if (sourceConfigStore.getJellyfinApiKey() != null) {
                    sourceConfigStore.setJellyfinApiKey(null)
                }
                val signedIn = config.userId != null && !token.isNullOrBlank()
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
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // A broken Keystore/DataStore must not crash the screen; the user can log in again.
            }
        }
    }

    fun onServerUrlChange(value: String) = _uiState.update { it.copy(serverUrl = value) }
    fun onUsernameChange(value: String) = _uiState.update { it.copy(username = value) }
    fun onPasswordChange(value: String) = _uiState.update { it.copy(password = value) }
    fun onQualityChange(value: StreamingQuality) = _uiState.update { it.copy(quality = value) }

    fun onAuthModeChange(value: JellyfinAuthMode) {
        if (_uiState.value.authMode == value) return
        cancelQuickConnect()
        _uiState.update {
            it.copy(
                authMode = value,
                error = null,
                errorDetail = null,
                statusMessage = null,
                saved = false,
            )
        }
    }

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
        if (ServerUrlNormalizer.normalize(state.serverUrl) == null) {
            _uiState.update { it.copy(error = JellyfinConfigError.INVALID_URL) }
            return
        }
        if (!state.signedIn && state.authMode == JellyfinAuthMode.QUICK_CONNECT) {
            // The primary button must never fall through to a password login.
            startQuickConnect()
            return
        }
        if (!state.signedIn && (state.username.isBlank() || state.password.isBlank())) {
            _uiState.update { it.copy(error = JellyfinConfigError.CREDENTIALS_REQUIRED) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    busy = true,
                    error = null,
                    errorDetail = null,
                    statusMessage = null,
                    saved = false,
                )
            }
            try {
                if (state.signedIn) {
                    // Saving settings must not depend on the server being reachable right now.
                    val stored = sourceConfigStore.getJellyfinConfig()
                    val normalized = source.resolveServerUrl(state.serverUrl)
                        .getOrElse { fallbackServerUrl(state.serverUrl, stored.serverUrl) }
                        ?: run {
                            _uiState.update {
                                it.copy(error = JellyfinConfigError.INVALID_URL, busy = false)
                            }
                            return@launch
                        }
                    persist(
                        state = state,
                        serverUrl = normalized,
                        userId = stored.userId,
                        serverId = stored.serverId,
                        serverName = stored.serverName,
                    )
                    _uiState.update { it.copy(serverUrl = normalized, saved = true, busy = false) }
                    return@launch
                }

                val device = state.deviceId.ifBlank { UUID.randomUUID().toString() }
                _uiState.update { it.copy(deviceId = device) }
                val normalized = source.resolveServerUrl(state.serverUrl).getOrElse { error ->
                    _uiState.update {
                        it.copy(
                            busy = false,
                            error = if (error is JellyfinInvalidUrlException) {
                                JellyfinConfigError.INVALID_URL
                            } else {
                                JellyfinConfigError.CONNECTION_FAILED
                            },
                            errorDetail = error.message,
                        )
                    }
                    return@launch
                }
                _uiState.update { it.copy(serverUrl = normalized) }

                source.signInWithPassword(
                    serverUrl = normalized,
                    username = state.username,
                    password = state.password,
                    deviceId = device,
                ).fold(
                    onSuccess = { session ->
                        completeSignIn(normalized, session, state.username, device)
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
            } catch (cancellation: CancellationException) {
                throw cancellation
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

    /**
     * Starts the Quick Connect pairing: creates a code on the server and polls until the user
     * approves it in the Jellyfin dashboard, then exchanges the secret for an access token.
     */
    fun startQuickConnect() {
        val state = _uiState.value
        if (state.busy || state.quickConnectWaiting) return
        if (ServerUrlNormalizer.normalize(state.serverUrl) == null) {
            _uiState.update { it.copy(error = JellyfinConfigError.INVALID_URL) }
            return
        }
        val device = state.deviceId.ifBlank { UUID.randomUUID().toString() }
        quickConnectJob?.cancel()
        quickConnectJob = viewModelScope.launch {
            try {
                _uiState.update {
                    it.copy(
                        busy = true,
                        error = null,
                        errorDetail = null,
                        statusMessage = null,
                        saved = false,
                        quickConnectCode = null,
                        quickConnectWaiting = false,
                        deviceId = device,
                    )
                }
                val normalized = source.resolveServerUrl(state.serverUrl).getOrElse { error ->
                    _uiState.update {
                        it.copy(
                            busy = false,
                            error = if (error is JellyfinInvalidUrlException) {
                                JellyfinConfigError.INVALID_URL
                            } else {
                                JellyfinConfigError.CONNECTION_FAILED
                            },
                            errorDetail = error.message,
                        )
                    }
                    return@launch
                }
                _uiState.update { it.copy(serverUrl = normalized) }

                val pairing = source.initiateQuickConnect(normalized, device).getOrElse { error ->
                    _uiState.update {
                        it.copy(
                            busy = false,
                            error = if (error is JellyfinQuickConnectDisabledException) {
                                JellyfinConfigError.QUICK_CONNECT_DISABLED
                            } else {
                                JellyfinConfigError.QUICK_CONNECT_FAILED
                            },
                            errorDetail = error.message,
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        busy = false,
                        quickConnectCode = pairing.code,
                        quickConnectWaiting = true,
                    )
                }

                val outcome = withTimeoutOrNull(QUICK_CONNECT_TIMEOUT) {
                    var consecutiveFailures = 0
                    while (isActive) {
                        delay(QUICK_CONNECT_POLL_INTERVAL)
                        val poll = source.pollQuickConnect(normalized, pairing.secret, device)
                        if (poll.isFailure) {
                            consecutiveFailures++
                            if (consecutiveFailures >= MAX_CONSECUTIVE_POLL_FAILURES) {
                                return@withTimeoutOrNull QuickConnectOutcome.Failed(
                                    reason = poll.exceptionOrNull()?.message,
                                    connection = true,
                                )
                            }
                            continue
                        }
                        consecutiveFailures = 0
                        if (!poll.getOrDefault(false)) continue
                        val session = source.authenticateWithQuickConnect(
                            normalized,
                            pairing.secret,
                            device,
                        )
                        return@withTimeoutOrNull session.fold(
                            onSuccess = { QuickConnectOutcome.Approved(it) },
                            onFailure = {
                                QuickConnectOutcome.Failed(reason = it.message, connection = false)
                            },
                        )
                    }
                    QuickConnectOutcome.TimedOut
                } ?: QuickConnectOutcome.TimedOut

                when (outcome) {
                    is QuickConnectOutcome.Approved -> completeSignIn(
                        serverUrl = normalized,
                        session = outcome.session,
                        username = outcome.session.userName ?: state.username,
                        deviceId = device,
                    )

                    is QuickConnectOutcome.Failed -> _uiState.update {
                        it.copy(
                            quickConnectCode = null,
                            quickConnectWaiting = false,
                            error = if (outcome.connection) {
                                JellyfinConfigError.CONNECTION_FAILED
                            } else {
                                JellyfinConfigError.QUICK_CONNECT_FAILED
                            },
                            errorDetail = outcome.reason,
                        )
                    }

                    QuickConnectOutcome.TimedOut -> _uiState.update {
                        it.copy(
                            quickConnectCode = null,
                            quickConnectWaiting = false,
                            error = JellyfinConfigError.QUICK_CONNECT_EXPIRED,
                            errorDetail = null,
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                // Persisting the new session can fail (e.g. broken Keystore) — never crash.
                _uiState.update {
                    it.copy(
                        busy = false,
                        quickConnectCode = null,
                        quickConnectWaiting = false,
                        error = JellyfinConfigError.QUICK_CONNECT_FAILED,
                        errorDetail = error.message,
                    )
                }
            }
        }
    }

    fun cancelQuickConnect() {
        val wasActive = quickConnectJob?.isActive == true
        quickConnectJob?.cancel()
        quickConnectJob = null
        _uiState.update {
            it.copy(
                quickConnectCode = null,
                quickConnectWaiting = false,
                // Never re-enable the UI while a password login is still in flight.
                busy = if (wasActive) false else it.busy,
            )
        }
    }

    private suspend fun completeSignIn(
        serverUrl: String,
        session: JellyfinSession,
        username: String,
        deviceId: String,
    ) {
        sourceConfigStore.setJellyfinAccessToken(session.accessToken)
        sourceConfigStore.setJellyfinApiKey(null)
        persist(
            state = _uiState.value,
            serverUrl = serverUrl,
            userId = session.userId,
            serverId = session.serverId,
            serverName = session.serverName,
            username = username,
            deviceId = deviceId,
        )
        userPreferencesStore.setActiveSourceId("jellyfin")
        _uiState.update {
            it.copy(
                serverUrl = serverUrl,
                username = username,
                password = "",
                deviceId = deviceId,
                signedIn = true,
                saved = true,
                busy = false,
                quickConnectCode = null,
                quickConnectWaiting = false,
                statusMessage = null,
                error = null,
                errorDetail = null,
            )
        }
        loadScopes()
        testConnection()
    }

    private suspend fun persist(
        state: JellyfinUiState,
        serverUrl: String,
        userId: String?,
        serverId: String?,
        serverName: String?,
        username: String = state.username,
        deviceId: String = state.deviceId,
    ) {
        sourceConfigStore.saveJellyfinConfig(
            JellyfinConfig(
                serverUrl = serverUrl,
                username = username,
                userId = userId,
                serverId = serverId,
                serverName = serverName,
                scopeId = state.scopeId,
                scopeName = state.scopeName,
                authMode = state.authMode,
                quality = state.quality,
                deviceId = deviceId.ifBlank { UUID.randomUUID().toString() },
                searchWholeServerFallback = state.searchWholeServerFallback,
            ),
        )
    }

    /**
     * Keeps the previously working scheme for scheme-less edits while the server is offline
     * instead of silently flipping a LAN `http://` URL to `https://`.
     */
    private fun fallbackServerUrl(raw: String, previous: String): String? {
        if (ServerUrlNormalizer.hasExplicitScheme(raw)) return ServerUrlNormalizer.normalize(raw)
        val value = raw.trim().trimEnd('/')
        val previousScheme = runCatching { URI(previous).scheme }.getOrNull()
        if (value.isNotEmpty() && !previousScheme.isNullOrBlank()) {
            ServerUrlNormalizer.normalize("$previousScheme://$value")?.let { return it }
        }
        return ServerUrlNormalizer.normalize(raw)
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
        quickConnectJob?.cancel()
        quickConnectJob = null
        viewModelScope.launch {
            try {
                sourceConfigStore.clearJellyfin()
                _uiState.value = JellyfinUiState()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _uiState.update { it.copy(busy = false, errorDetail = error.message) }
            }
        }
    }

    override fun onCleared() {
        quickConnectJob?.cancel()
        quickConnectJob = null
        super.onCleared()
    }

    private companion object {
        val QUICK_CONNECT_POLL_INTERVAL = 2.seconds
        val QUICK_CONNECT_TIMEOUT = 5.minutes
        const val MAX_CONSECUTIVE_POLL_FAILURES = 5
    }
}
