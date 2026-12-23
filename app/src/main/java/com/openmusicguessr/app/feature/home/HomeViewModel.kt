package com.openmusicguessr.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.datastore.WireGuardConfigStore
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.core.model.WireGuardMode
import com.openmusicguessr.app.core.model.WireGuardRuntimeStatus
import com.openmusicguessr.app.core.model.WireGuardTunnelState
import com.openmusicguessr.app.core.network.wireguard.WireGuardTunnelManager
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val preferences: UserPreferences = UserPreferences(),
    val sourceNameRes: Int = 0,
    val sourceStatus: SourceStatus = SourceStatus(),
    val rockCardCount: Int? = null,
    val wireGuardStatus: WireGuardRuntimeStatus = WireGuardRuntimeStatus(),
    val wireGuardConfigured: Boolean = false,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val userPreferencesStore: UserPreferencesStore,
    registry: MusicSourceRegistry,
    datasetRepository: HitsterDatasetRepository,
    wireGuardTunnelManager: WireGuardTunnelManager,
    wireGuardConfigStore: WireGuardConfigStore,
) : ViewModel() {

    private val sources = registry.all()

    val uiState: StateFlow<HomeUiState> = combine(
        userPreferencesStore.preferences,
        combine(sources.map { it.status }) { it.toList() },
        datasetRepository.editions,
        wireGuardTunnelManager.status,
        wireGuardConfigStore.config.map { it != null },
    ) { preferences, statuses, editions, wireGuardStatus, wireGuardConfigured ->
        val index = sources.indexOfFirst { it.id.value == preferences.activeSourceId }
        HomeUiState(
            preferences = preferences,
            sourceNameRes = sources.getOrNull(index)?.displayNameRes ?: 0,
            sourceStatus = statuses.getOrNull(index) ?: SourceStatus(),
            rockCardCount = editions.firstOrNull { it.sku == "aaaa0039" }?.cardCount,
            wireGuardStatus = wireGuardStatus,
            wireGuardConfigured = wireGuardConfigured,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun setTriggerMode(mode: TriggerMode) {
        viewModelScope.launch { userPreferencesStore.setTriggerMode(mode) }
    }

    fun setDurationMode(mode: DurationMode) {
        viewModelScope.launch { userPreferencesStore.setDurationMode(mode) }
    }

    fun refreshSourceStatus() {
        viewModelScope.launch {
            // Read DataStore directly: HomeUiState may still hold its initial default on cold start.
            val active = userPreferencesStore.current().activeSourceId
            sources.firstOrNull { it.id.value == active }?.let { source ->
                runCatching { source.testConnection() }
            }
        }
    }
}
