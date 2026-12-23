package com.openmusicguessr.app.feature.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.common.runCatchingCancellable
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.model.EditionInfo
import com.openmusicguessr.app.core.model.OfflineDownloadQuality
import com.openmusicguessr.app.core.offline.OfflineDownloadError
import com.openmusicguessr.app.core.offline.OfflineDownloadManager
import com.openmusicguessr.app.core.offline.OfflineDownloadProgress
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
import com.openmusicguessr.app.core.source.offline.OfflineLibraryMusicSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OfflineEditionRow(
    val sku: String,
    val name: String,
    val cardCount: Int,
    val downloadedCount: Int,
    val sizeBytes: Long,
)

data class OfflineDownloadsUiState(
    val quality: OfflineDownloadQuality = OfflineDownloadQuality.ORIGINAL,
    val editions: List<OfflineEditionRow> = emptyList(),
    val totalTracks: Int = 0,
    val totalBytes: Long = 0,
    val staleQualityCount: Int = 0,
    val progress: OfflineDownloadProgress? = null,
    val error: OfflineDownloadError? = null,
    val jellyfinConfigured: Boolean = false,
    val requiresWritePermission: Boolean = false,
)

@HiltViewModel
class OfflineDownloadsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val datasetRepository: HitsterDatasetRepository,
    private val offlineDao: OfflineDownloadDao,
    private val userPreferencesStore: UserPreferencesStore,
    private val downloadManager: OfflineDownloadManager,
    private val jellyfinSource: JellyfinMusicSource,
    private val offlineSource: OfflineLibraryMusicSource,
) : ViewModel() {

    private val requiresWritePermission = MutableStateFlow(!hasWritePermission())
    private val selectedQuality = MutableStateFlow<OfflineDownloadQuality?>(null)

    private val baseState = combine(
        datasetRepository.editions,
        offlineDao.observeAll(),
        userPreferencesStore.preferences,
        downloadManager.state,
        jellyfinSource.isConfigured,
    ) { editions, downloads, preferences, downloadState, jellyfinConfigured ->
        val downloadsBySku = downloads.groupBy { it.sku }
        val quality = preferences.offlineDownloadQuality
        OfflineDownloadsUiState(
            quality = quality,
            editions = editions
                .sortedWith(
                    compareByDescending<EditionInfo> { it.sku == ROCK_EDITION_SKU }
                        .thenBy { it.name },
                )
                .map { edition ->
                    val entries = downloadsBySku[edition.sku].orEmpty()
                    OfflineEditionRow(
                        sku = edition.sku,
                        name = edition.name,
                        cardCount = edition.cardCount,
                        downloadedCount = entries.size.coerceAtMost(edition.cardCount),
                        sizeBytes = entries.sumOf { it.sizeBytes },
                    )
                },
            totalTracks = downloads.size,
            totalBytes = downloads.sumOf { it.sizeBytes },
            staleQualityCount = downloads.count { it.quality != quality.name },
            progress = downloadState.progress,
            error = downloadState.error,
            jellyfinConfigured = jellyfinConfigured,
        )
    }

    val uiState: StateFlow<OfflineDownloadsUiState> = combine(
        baseState,
        requiresWritePermission,
        selectedQuality,
    ) { state, requiresPermission, selected ->
        state.copy(
            quality = selected ?: state.quality,
            requiresWritePermission = requiresPermission,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        OfflineDownloadsUiState(requiresWritePermission = !hasWritePermission()),
    )

    init {
        viewModelScope.launch {
            try {
                datasetRepository.ensureBundledImported()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                // A broken bundled import must not crash the downloads screen.
            }
        }
        refreshAvailability()
    }

    fun setQuality(quality: OfflineDownloadQuality) {
        // Update the in-memory selection immediately so a fast "re-download" tap cannot use the
        // previous DataStore snapshot.
        selectedQuality.value = quality
        viewModelScope.launch { userPreferencesStore.setOfflineDownloadQuality(quality) }
    }

    fun downloadEdition(row: OfflineEditionRow) {
        if (!hasWritePermission()) {
            requiresWritePermission.value = true
            return
        }
        downloadManager.startEditionDownload(
            sku = row.sku,
            editionName = row.name,
            quality = selectedQuality.value ?: uiState.value.quality,
            // A complete edition with the current quality is refreshed intentionally; a
            // partial one only fills the gaps.
            force = row.downloadedCount >= row.cardCount,
        )
    }

    fun redownloadAll() {
        if (!hasWritePermission()) {
            requiresWritePermission.value = true
            return
        }
        downloadManager.startRedownloadAll(
            selectedQuality.value ?: uiState.value.quality,
        )
    }

    fun cancelDownload() = downloadManager.cancel()

    fun deleteEdition(sku: String) {
        viewModelScope.launch {
            downloadManager.deleteEdition(sku)
            refreshAvailability()
        }
    }

    fun deleteAll() {
        viewModelScope.launch {
            downloadManager.deleteAll()
            refreshAvailability()
        }
    }

    fun clearError() = downloadManager.clearError()

    fun refreshPermission() {
        requiresWritePermission.value = !hasWritePermission()
    }

    fun refreshAvailability() {
        viewModelScope.launch {
            runCatchingCancellable { offlineSource.testConnection() }
            requiresWritePermission.value = !hasWritePermission()
        }
    }

    fun hasWritePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun onWritePermissionResult(granted: Boolean) {
        requiresWritePermission.value = !granted
    }

    private companion object {
        const val ROCK_EDITION_SKU = "aaaa0039"
    }
}
