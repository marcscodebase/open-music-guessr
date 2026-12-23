package com.openmusicguessr.app.feature.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.local.LocalMediaStoreMusicSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LocalMusicError {
    PERMISSION,
    SCAN,
    NO_TRACKS,
}

data class LocalMusicUiState(
    val trackCount: Int = 0,
    val scanning: Boolean = false,
    val minDurationMs: Long = 30_000L,
    val useMusicFolderOnly: Boolean = true,
    val error: LocalMusicError? = null,
    val errorDetail: String? = null,
)

@HiltViewModel
class LocalMusicConfigViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val source: LocalMediaStoreMusicSource,
    private val sourceConfigStore: SourceConfigStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LocalMusicUiState())
    val uiState: StateFlow<LocalMusicUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val config = sourceConfigStore.getLocalConfig()
            _uiState.update {
                it.copy(
                    minDurationMs = config.minDurationMs,
                    useMusicFolderOnly = config.useMusicFolderOnly,
                )
            }
            if (hasAudioPermission()) scan()
        }
    }

    fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    fun refreshPermission() {
        if (hasAudioPermission()) {
            if (_uiState.value.error == LocalMusicError.PERMISSION || _uiState.value.trackCount == 0) {
                scan()
            }
        } else {
            _uiState.update { it.copy(error = LocalMusicError.PERMISSION) }
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            scan()
        } else {
            _uiState.update { it.copy(error = LocalMusicError.PERMISSION) }
        }
    }

    fun scan() {
        if (!hasAudioPermission()) {
            _uiState.update { it.copy(error = LocalMusicError.PERMISSION) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(scanning = true, error = null, errorDetail = null) }
            when (val result = source.testConnection()) {
                is ConnectionTestResult.Success -> _uiState.update {
                    it.copy(
                        scanning = false,
                        trackCount = result.trackCount ?: 0,
                        error = if ((result.trackCount ?: 0) == 0) LocalMusicError.NO_TRACKS else null,
                    )
                }

                is ConnectionTestResult.Failure -> _uiState.update {
                    it.copy(
                        scanning = false,
                        error = LocalMusicError.SCAN,
                        errorDetail = result.reason,
                    )
                }
            }
        }
    }

    fun setMinDuration(ms: Long) {
        viewModelScope.launch {
            val current = sourceConfigStore.getLocalConfig()
            sourceConfigStore.saveLocalConfig(current.copy(minDurationMs = ms))
            _uiState.update { it.copy(minDurationMs = ms) }
            scan()
        }
    }

    fun setUseMusicFolderOnly(enabled: Boolean) {
        viewModelScope.launch {
            val current = sourceConfigStore.getLocalConfig()
            sourceConfigStore.saveLocalConfig(current.copy(useMusicFolderOnly = enabled))
            _uiState.update { it.copy(useMusicFolderOnly = enabled) }
            scan()
        }
    }
}
