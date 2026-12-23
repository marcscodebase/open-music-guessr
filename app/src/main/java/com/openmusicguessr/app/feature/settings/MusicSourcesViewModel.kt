package com.openmusicguessr.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import com.openmusicguessr.app.core.source.api.MusicSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SourceRow(
    val id: String,
    val labelRes: Int,
    val status: SourceStatus,
    val isActive: Boolean,
    val isFallback: Boolean,
)

data class MusicSourcesUiState(
    val rows: List<SourceRow> = emptyList(),
)

@HiltViewModel
class MusicSourcesViewModel @Inject constructor(
    registry: MusicSourceRegistry,
    private val userPreferencesStore: UserPreferencesStore,
) : ViewModel() {

    private val sources: List<MusicSource> = registry.all()

    private val preferences = userPreferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val uiState: StateFlow<MusicSourcesUiState> = combine(
        preferences,
        combine(sources.map { it.status }) { it.toList() },
    ) { prefs, statuses ->
        MusicSourcesUiState(
            rows = sources.mapIndexed { index, source ->
                SourceRow(
                    id = source.id.value,
                    labelRes = source.displayNameRes,
                    status = statuses.getOrElse(index) { SourceStatus() },
                    isActive = source.id.value == prefs.activeSourceId,
                    isFallback = source.id.value in prefs.fallbackSourceIds,
                )
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MusicSourcesUiState())

    fun setActiveSource(sourceId: String) {
        viewModelScope.launch {
            userPreferencesStore.setActiveSourceId(sourceId)
            val current = userPreferencesStore.current()
            userPreferencesStore.setFallbackSourceIds(current.fallbackSourceIds - sourceId)
        }
    }

    fun setFallback(sourceId: String, enabled: Boolean) {
        viewModelScope.launch {
            val current = userPreferencesStore.current()
            val active = current.activeSourceId
            if (sourceId == active) return@launch
            val next = if (enabled) {
                current.fallbackSourceIds + sourceId
            } else {
                current.fallbackSourceIds - sourceId
            }
            userPreferencesStore.setFallbackSourceIds(next.distinct())
        }
    }

    fun refreshStatuses() {
        viewModelScope.launch {
            sources.forEach { source -> runCatching { source.testConnection() } }
        }
    }

    fun statusLabel(source: SourceRow): StatusLabel = when (source.status.availability) {
        SourceAvailability.NOT_CONFIGURED -> StatusLabel.NOT_CONFIGURED
        SourceAvailability.CONNECTING -> StatusLabel.CONNECTING
        SourceAvailability.OFFLINE -> StatusLabel.OFFLINE
        SourceAvailability.ONLINE -> if (source.status.trackCount != null) {
            StatusLabel.ONLINE_COUNT
        } else {
            StatusLabel.ONLINE
        }
    }

    enum class StatusLabel {
        NOT_CONFIGURED,
        CONNECTING,
        OFFLINE,
        ONLINE,
        ONLINE_COUNT,
    }
}
