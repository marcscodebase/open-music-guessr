package com.openmusicguessr.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.audio.PreviewEngine
import com.openmusicguessr.app.core.database.CardTrackOverrideEntity
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.matching.ScoredTrack
import com.openmusicguessr.app.core.matching.TrackMatchingEngine
import com.openmusicguessr.app.core.model.EditionInfo
import com.openmusicguessr.app.core.model.HitsterCard
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.SourceTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import javax.inject.Inject

data class EditionCheckRow(
    val card: HitsterCard,
    val quality: MatchQuality = MatchQuality.MISSING,
    val score: Double = 0.0,
    val matchedLabel: String? = null,
    val matchedTrackId: String? = null,
    val sourceNameRes: Int = 0,
    val checked: Boolean = false,
)

enum class EditionCheckError {
    NO_SOURCE,
    SOURCE_NOT_CONFIGURED,
    CARD_LOAD_FAILED,
}

data class EditionCheckUiState(
    val selectedSku: String = "aaaa0039",
    val rows: List<EditionCheckRow> = emptyList(),
    val isChecking: Boolean = false,
    val progress: Int = 0,
    val total: Int = 0,
    val error: EditionCheckError? = null,
    val candidateCard: HitsterCard? = null,
    val candidates: List<ScoredTrack> = emptyList(),
    val candidatesLoading: Boolean = false,
    val previewTrackId: String? = null,
) {
    val exactCount: Int get() = rows.count { it.checked && it.quality == MatchQuality.EXACT }
    val fuzzyCount: Int get() = rows.count { it.checked && it.quality == MatchQuality.FUZZY }
    val missingCount: Int get() = rows.count { it.checked && it.quality == MatchQuality.MISSING }
    val manualCount: Int get() = rows.count { it.checked && it.quality == MatchQuality.MANUAL_OVERRIDE }
}

@HiltViewModel
class EditionCheckViewModel @Inject constructor(
    private val datasetRepository: HitsterDatasetRepository,
    private val sourceRegistry: MusicSourceRegistry,
    private val matchingEngine: TrackMatchingEngine,
    private val previewEngine: PreviewEngine,
    private val userPreferencesStore: UserPreferencesStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditionCheckUiState())
    val uiState: StateFlow<EditionCheckUiState> = _uiState.asStateFlow()

    val editions: StateFlow<List<EditionInfo>> = datasetRepository.editions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val preferencesState = userPreferencesStore.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.openmusicguessr.app.core.model.UserPreferences())

    private var previewJob: Job? = null
    private var previewStopJob: Job? = null
    private var checkJob: Job? = null
    private var loadJob: Job? = null
    private var candidatesJob: Job? = null

    init {
        loadJob = viewModelScope.launch {
            datasetRepository.ensureBundledImported()
            loadEdition(_uiState.value.selectedSku)
        }
    }

    fun selectEdition(sku: String) {
        checkJob?.cancel()
        checkJob = null
        loadJob?.cancel()
        candidatesJob?.cancel()
        candidatesJob = null
        stopPreview()
        _uiState.update {
            it.copy(
                selectedSku = sku,
                rows = emptyList(),
                progress = 0,
                total = 0,
                isChecking = false,
                error = null,
                candidateCard = null,
                candidates = emptyList(),
                candidatesLoading = false,
            )
        }
        loadJob = viewModelScope.launch { loadEdition(sku) }
    }

    private suspend fun loadEdition(sku: String) {
        val cards = runCatching { datasetRepository.getCards(sku) }.getOrDefault(emptyList())
        coroutineContext.ensureActive()
        if (cards.isEmpty()) {
            _uiState.update { it.copy(error = EditionCheckError.CARD_LOAD_FAILED) }
            return
        }
        _uiState.update {
            it.copy(rows = cards.map { card -> EditionCheckRow(card) }, total = cards.size, error = null)
        }
    }

    fun cancelCheck() {
        checkJob?.cancel()
        checkJob = null
        _uiState.update { it.copy(isChecking = false) }
    }

    fun startCheck() {
        if (_uiState.value.isChecking) return
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            val preferences = userPreferencesStore.current()
            val source = sourceRegistry.get(preferences.activeSourceId)
            if (source == null) {
                _uiState.update { it.copy(error = EditionCheckError.NO_SOURCE) }
                return@launch
            }
            if (!runCatching { source.isConfigured.first() }.getOrDefault(false)) {
                _uiState.update { it.copy(error = EditionCheckError.SOURCE_NOT_CONFIGURED) }
                return@launch
            }
            val cards = _uiState.value.rows.map { it.card }
            if (cards.isEmpty()) return@launch
            val initialRows = cards.map { EditionCheckRow(card = it, checked = false) }
            _uiState.update { it.copy(rows = initialRows, isChecking = true, progress = 0, error = null) }
            cards.forEachIndexed { index, card ->
                coroutineContext.ensureActive()
                val resolved = ResolvedHitsterCard(
                    sku = card.sku,
                    cardNumber = card.cardNumber,
                    title = card.title,
                    artist = card.artist,
                    year = card.year,
                    isrc = card.isrc,
                    spotifyTrackId = card.spotifyTrackId,
                    resolutionSource = card.resolutionSource,
                )
                val match = if (
                    com.openmusicguessr.app.core.source.api.SourceCapability.SUPPORTS_OFFLINE_PLAYBACK
                        in source.capabilities
                ) {
                    val track = runCatching {
                        source.getTrackForCard(resolved.sku, resolved.cardNumber).getOrNull()
                    }.getOrNull()
                    if (track != null) {
                        com.openmusicguessr.app.core.matching.TrackMatch(
                            matchedTrack = track,
                            quality = MatchQuality.OFFLINE,
                            score = 1.0,
                            candidates = listOf(com.openmusicguessr.app.core.matching.ScoredTrack(track, 1.0)),
                        )
                    } else {
                        com.openmusicguessr.app.core.matching.TrackMatch(
                            matchedTrack = null,
                            quality = MatchQuality.MISSING,
                            score = 0.0,
                        )
                    }
                } else {
                    matchingEngine.findBestMatch(resolved, source)
                }
                coroutineContext.ensureActive()
                val updatedRow = EditionCheckRow(
                    card = card,
                    quality = match.quality,
                    score = match.score,
                    matchedLabel = match.matchedTrack?.let { "${it.title} · ${it.artist}" },
                    matchedTrackId = match.matchedTrack?.trackId,
                    sourceNameRes = source.displayNameRes,
                    checked = true,
                )
                _uiState.update { state ->
                    state.copy(
                        rows = state.rows.map { row ->
                            if (row.card.sku == card.sku && row.card.cardNumber == card.cardNumber) {
                                // Preserve a manual override saved concurrently while checking.
                                if (row.checked && row.quality == MatchQuality.MANUAL_OVERRIDE) row else updatedRow
                            } else {
                                row
                            }
                        },
                        progress = index + 1,
                    )
                }
            }
            _uiState.update { it.copy(isChecking = false) }
        }
    }

    fun preview(card: HitsterCard) {
        val source = activeSource() ?: return
        val existingRow = _uiState.value.rows.firstOrNull { it.card.cardNumber == card.cardNumber }
        val existingTrackId = existingRow?.matchedTrackId
        if (existingTrackId != null && _uiState.value.previewTrackId == existingTrackId) {
            stopPreview()
            return
        }
        previewJob?.cancel()
        previewStopJob?.cancel()
        previewJob = viewModelScope.launch {
            val trackId = existingTrackId ?: run {
                val resolved = ResolvedHitsterCard(
                    sku = card.sku,
                    cardNumber = card.cardNumber,
                    title = card.title,
                    artist = card.artist,
                    year = card.year,
                    isrc = card.isrc,
                    spotifyTrackId = card.spotifyTrackId,
                    resolutionSource = card.resolutionSource,
                )
                matchingEngine.findBestMatch(resolved, source).matchedTrack?.trackId
            } ?: return@launch
            val media = source.resolvePlaybackMedia(trackId).getOrNull() ?: return@launch
            coroutineContext.ensureActive()
            previewEngine.play(media.uri, media.headers)
            _uiState.update { it.copy(previewTrackId = trackId) }
            previewStopJob = viewModelScope.launch {
                delay(15_000L)
                previewEngine.stop()
                _uiState.update { it.copy(previewTrackId = null) }
            }
        }
    }

    fun previewCandidate(track: SourceTrack) {
        val source = activeSource() ?: return
        previewJob?.cancel()
        previewStopJob?.cancel()
        previewJob = viewModelScope.launch {
            val media = source.resolvePlaybackMedia(track.trackId).getOrNull() ?: return@launch
            coroutineContext.ensureActive()
            previewEngine.play(media.uri, media.headers)
            _uiState.update { it.copy(previewTrackId = track.trackId) }
            previewStopJob = viewModelScope.launch {
                delay(15_000L)
                previewEngine.stop()
                _uiState.update { it.copy(previewTrackId = null) }
            }
        }
    }

    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
        previewStopJob?.cancel()
        previewStopJob = null
        previewEngine.stop()
        _uiState.update { it.copy(previewTrackId = null) }
    }

    fun openCandidates(card: HitsterCard) {
        candidatesJob?.cancel()
        candidatesJob = null
        val source = activeSource()
        if (source == null) {
            _uiState.update {
                it.copy(candidateCard = card, candidatesLoading = false, candidates = emptyList())
            }
            return
        }
        _uiState.update { it.copy(candidateCard = card, candidatesLoading = true, candidates = emptyList()) }
        candidatesJob = viewModelScope.launch {
            val resolved = ResolvedHitsterCard(
                sku = card.sku,
                cardNumber = card.cardNumber,
                title = card.title,
                artist = card.artist,
                year = card.year,
                isrc = card.isrc,
                spotifyTrackId = card.spotifyTrackId,
                resolutionSource = card.resolutionSource,
            )
            val candidates = runCatching { matchingEngine.findCandidates(resolved, source) }
                .getOrDefault(emptyList())
            coroutineContext.ensureActive()
            _uiState.update { state ->
                if (state.candidateCard?.sku == card.sku && state.candidateCard.cardNumber == card.cardNumber) {
                    state.copy(candidatesLoading = false, candidates = candidates)
                } else {
                    state
                }
            }
        }
    }

    fun saveOverride(track: SourceTrack) {
        val card = _uiState.value.candidateCard ?: return
        val source = activeSource() ?: return
        viewModelScope.launch {
            val entity = CardTrackOverrideEntity(
                sku = card.sku,
                cardNumber = card.cardNumber,
                sourceId = source.id.value,
                trackId = track.trackId,
                cachedTrackTitle = track.title,
                cachedTrackArtist = track.artist,
                cachedTrackYear = track.year,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            runCatching { datasetRepository.saveOverride(entity) }
            stopPreview()
            _uiState.update { state ->
                val isSameCandidate = state.candidateCard?.sku == card.sku &&
                    state.candidateCard.cardNumber == card.cardNumber
                state.copy(
                    candidateCard = if (isSameCandidate) null else state.candidateCard,
                    candidates = if (isSameCandidate) emptyList() else state.candidates,
                    rows = state.rows.map { row ->
                        if (row.card.sku == card.sku && row.card.cardNumber == card.cardNumber) {
                            row.copy(
                                quality = MatchQuality.MANUAL_OVERRIDE,
                                score = 1.0,
                                matchedLabel = "${track.title} · ${track.artist}",
                                matchedTrackId = track.trackId,
                                checked = true,
                            )
                        } else {
                            row
                        }
                    },
                )
            }
        }
    }

    fun dismissCandidates() {
        candidatesJob?.cancel()
        candidatesJob = null
        stopPreview()
        _uiState.update { it.copy(candidateCard = null, candidates = emptyList(), candidatesLoading = false) }
    }

    fun exportMissingCsv(header: String): String {
        val missing = _uiState.value.rows.filter { it.checked && it.quality == MatchQuality.MISSING }
        return buildString {
            appendLine(header)
            missing.forEach { row ->
                append(row.card.cardNumber).append(';')
                append(row.card.title.replace(';', ',')).append(';')
                append(row.card.artist.replace(';', ',')).append(';')
                appendLine(row.card.year?.toString().orEmpty())
            }
        }
    }

    fun refreshCardLoad() {
        loadJob?.cancel()
        _uiState.update { it.copy(error = null) }
        loadJob = viewModelScope.launch { loadEdition(_uiState.value.selectedSku) }
    }

    private fun activeSource(): MusicSource? =
        sourceRegistry.get(preferencesState.value.activeSourceId)

    override fun onCleared() {
        checkJob?.cancel()
        loadJob?.cancel()
        candidatesJob?.cancel()
        previewJob?.cancel()
        previewStopJob?.cancel()
        previewEngine.stop()
        super.onCleared()
    }
}
