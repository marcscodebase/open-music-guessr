package com.openmusicguessr.app.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.GamesetDatabaseClient
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.database.ResolvedCardDao
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface DatabaseMessage {
    data object SyncSuccess : DatabaseMessage
    data class SyncFailure(val detail: String?) : DatabaseMessage
    data class ImportSuccess(val count: Int) : DatabaseMessage
    data object ImportEmpty : DatabaseMessage
    data class ImportFailure(val detail: String?) : DatabaseMessage
    data object ClearSuccess : DatabaseMessage
}

data class DatabaseUiState(
    val editions: List<com.openmusicguessr.app.core.model.EditionInfo> = emptyList(),
    val cachedCount: Int = 0,
    val lastSyncEpochMs: Long = 0L,
    val busy: Boolean = false,
    val message: DatabaseMessage? = null,
)

@HiltViewModel
class DatabaseSettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val datasetRepository: HitsterDatasetRepository,
    private val gamesetDatabaseClient: GamesetDatabaseClient,
    private val resolvedCardDao: ResolvedCardDao,
    private val userPreferencesStore: UserPreferencesStore,
) : ViewModel() {

    private val messageState = MutableStateFlow<DatabaseMessage?>(null)
    private val busyState = MutableStateFlow(false)

    val uiState: StateFlow<DatabaseUiState> = combine(
        datasetRepository.editions,
        resolvedCardDao.observeCount(),
        userPreferencesStore.preferences,
        messageState,
        busyState,
    ) { editions, cached, preferences, message, busy ->
        DatabaseUiState(
            editions = editions,
            cachedCount = cached,
            lastSyncEpochMs = preferences.lastGamesetSyncEpochMs,
            busy = busy,
            message = message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DatabaseUiState())

    init {
        viewModelScope.launch { datasetRepository.ensureBundledImported() }
    }

    fun sync() {
        if (busyState.value) return
        viewModelScope.launch {
            busyState.value = true
            messageState.value = null
            val result = gamesetDatabaseClient.sync(force = true)
            messageState.value = result.fold(
                onSuccess = { DatabaseMessage.SyncSuccess },
                onFailure = { DatabaseMessage.SyncFailure(it.message) },
            )
            busyState.value = false
        }
    }

    fun importFromUri(uri: Uri) {
        if (busyState.value) return
        viewModelScope.launch {
            busyState.value = true
            messageState.value = null
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                }.getOrNull()
            }
            val message = if (text.isNullOrBlank()) {
                DatabaseMessage.ImportEmpty
            } else {
                datasetRepository.importCustom(text).fold(
                    onSuccess = { DatabaseMessage.ImportSuccess(it) },
                    onFailure = { DatabaseMessage.ImportFailure(it.message) },
                )
            }
            messageState.value = message
            busyState.value = false
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            busyState.value = true
            datasetRepository.clearResolutionCache()
            gamesetDatabaseClient.clearCache()
            userPreferencesStore.setGamesetSync(0L, null)
            messageState.value = DatabaseMessage.ClearSuccess
            busyState.value = false
        }
    }

    fun clearMessage() {
        messageState.update { null }
    }
}
