package com.openmusicguessr.app.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.datastore.WireGuardConfigStore
import com.openmusicguessr.app.core.model.WireGuardConnectionTestResult
import com.openmusicguessr.app.core.model.WireGuardMode
import com.openmusicguessr.app.core.model.WireGuardRuntimeStatus
import com.openmusicguessr.app.core.network.wireguard.WireGuardConfigParser
import com.openmusicguessr.app.core.network.wireguard.WireGuardNativeEngine
import com.openmusicguessr.app.core.network.wireguard.WireGuardParseResult
import com.openmusicguessr.app.core.network.wireguard.WireGuardTunnelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface WireGuardMessage {
    data object ImportSuccess : WireGuardMessage
    data object ImportEmpty : WireGuardMessage
    data object ProfileRequired : WireGuardMessage
    data class ImportFailure(
        val reason: com.openmusicguessr.app.core.network.wireguard.WireGuardParseError?,
        val detail: String?,
    ) : WireGuardMessage
    data class TestSuccess(val messageRes: Int, val args: List<String>) : WireGuardMessage
    data class TestFailure(val messageRes: Int, val args: List<String>) : WireGuardMessage
}

data class WireGuardUiState(
    val config: com.openmusicguessr.app.core.model.WireGuardConfig? = null,
    val mode: WireGuardMode = WireGuardMode.OFF,
    val status: WireGuardRuntimeStatus = WireGuardRuntimeStatus(),
    val nativeAvailable: Boolean = true,
    val busy: Boolean = false,
    val message: WireGuardMessage? = null,
)

@HiltViewModel
class WireGuardViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val configStore: WireGuardConfigStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val tunnelManager: WireGuardTunnelManager,
    nativeEngine: WireGuardNativeEngine,
) : ViewModel() {

    private val messageState = MutableStateFlow<WireGuardMessage?>(null)
    private val busyState = MutableStateFlow(false)

    val uiState: StateFlow<WireGuardUiState> = combine(
        configStore.config,
        userPreferencesStore.preferences,
        tunnelManager.status,
        messageState,
        busyState,
    ) { config, prefs, status, message, busy ->
        WireGuardUiState(
            config = config,
            mode = prefs.wireGuardMode,
            status = status,
            nativeAvailable = nativeEngine.isAvailable,
            busy = busy,
            message = message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WireGuardUiState())

    init {
        viewModelScope.launch {
            while (true) {
                runCatching { tunnelManager.refreshLiveStats() }
                delay(3_000L)
            }
        }
    }

    fun setMode(mode: WireGuardMode) {
        viewModelScope.launch {
            if (mode != WireGuardMode.OFF && configStore.getConfig() == null) {
                messageState.value = WireGuardMessage.ProfileRequired
                return@launch
            }
            userPreferencesStore.setWireGuardMode(mode)
            runCatching { tunnelManager.syncRoutingNow(forceRestart = true) }
        }
    }

    fun importConfig(raw: String, profileName: String? = null) {
        viewModelScope.launch {
            busyState.value = true
            val resolvedName = profileName ?: context.getString(R.string.wireguard_default_profile_name)
            when (val parsed = WireGuardConfigParser.parse(raw, resolvedName)) {
                is WireGuardParseResult.Failure -> {
                    messageState.value = WireGuardMessage.ImportFailure(parsed.reason, parsed.message)
                }

                is WireGuardParseResult.Success -> {
                    configStore.saveConfig(parsed.config)
                    messageState.value = WireGuardMessage.ImportSuccess
                }
            }
            busyState.value = false
            runCatching { tunnelManager.syncRoutingNow(forceRestart = true) }
        }
    }

    fun importFromUri(uri: Uri) {
        viewModelScope.launch {
            busyState.value = true
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                }.getOrNull()
            }
            busyState.value = false
            if (text.isNullOrBlank()) {
                messageState.value = WireGuardMessage.ImportEmpty
            } else {
                importConfig(text)
            }
        }
    }

    fun testConnection() {
        viewModelScope.launch {
            busyState.value = true
            messageState.value = null
            val result: WireGuardConnectionTestResult = tunnelManager.testConnection(
                tunnelManager.currentTargetServerUrl(),
            )
            messageState.value = if (result.success) {
                WireGuardMessage.TestSuccess(result.messageRes, result.messageArgs)
            } else {
                WireGuardMessage.TestFailure(result.messageRes, result.messageArgs)
            }
            busyState.value = false
        }
    }

    fun deleteProfile() {
        viewModelScope.launch {
            busyState.value = true
            configStore.clearConfig()
            userPreferencesStore.setWireGuardMode(WireGuardMode.OFF)
            runCatching { tunnelManager.syncRoutingNow(forceRestart = true) }
            busyState.value = false
        }
    }

    fun clearMessage() {
        messageState.value = null
    }
}
