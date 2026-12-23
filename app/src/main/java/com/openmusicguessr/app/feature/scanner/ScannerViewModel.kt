package com.openmusicguessr.app.feature.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.common.runCatchingCancellable
import com.openmusicguessr.app.core.hitster.HitsterCardResolver
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.hitster.HitsterQrParser
import com.openmusicguessr.app.core.hitster.HitsterResolveResult
import com.openmusicguessr.app.core.hitster.ResolveFailureReason
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.CardNumberNormalizer
import com.openmusicguessr.app.core.model.EditionInfo
import com.openmusicguessr.app.core.matching.TrackMatchingEngine
import com.openmusicguessr.app.core.model.HitsterQrCode
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.ResolutionSource
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.SourceCapability
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ScannerFailure {
    INVALID_CODE,
    NOT_FOUND,
    OFFLINE,
    NO_SOURCE,
    ERROR,
}

sealed interface ScannerUiState {
    data object Idle : ScannerUiState
    data class Resolving(val cardNumber: String? = null) : ScannerUiState
    data class Failure(
        val reason: ScannerFailure,
        val detail: String? = null,
        val cardNumber: String? = null,
        val rawQr: String,
        val overrideSku: String? = null,
        val overrideCardNumber: String? = null,
        val card: ResolvedHitsterCard? = null,
        val matchError: String? = null,
    ) : ScannerUiState
}

sealed interface ScannerEvent {
    data class NavigateToPlayer(
        val rawQr: String,
        val sku: String?,
        val cardNumber: String?,
        val openCandidates: Boolean = false,
    ) : ScannerEvent

    data object ScanSucceeded : ScannerEvent
    data object ScanFailed : ScannerEvent
}

@HiltViewModel
class ScannerViewModel @Inject constructor(
    private val resolver: HitsterCardResolver,
    private val datasetRepository: HitsterDatasetRepository,
    private val userPreferencesStore: UserPreferencesStore,
    private val sourceRegistry: MusicSourceRegistry,
    private val matchingEngine: TrackMatchingEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow<ScannerUiState>(ScannerUiState.Idle)
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    private val eventChannel = Channel<ScannerEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    val editions: StateFlow<List<EditionInfo>> = datasetRepository.editions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val triggerMode: StateFlow<TriggerMode> = userPreferencesStore.preferences
        .map { it.triggerMode }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TriggerMode.GYROSENSOR)

    val hapticsEnabled: StateFlow<Boolean> = userPreferencesStore.preferences
        .map { it.hapticsEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val keepScreenOn: StateFlow<Boolean> = userPreferencesStore.preferences
        .map { it.keepScreenOn }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    @Volatile
    private var busy = false

    init {
        viewModelScope.launch { datasetRepository.ensureBundledImported() }
    }

    fun onQrDecoded(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || busy || _uiState.value !is ScannerUiState.Idle) return
        resolve(trimmed, overrideSku = null, overrideCardNumber = null)
    }

    fun submitManualCard(edition: EditionInfo, rawCardNumber: String) {
        val number = rawCardNumber.trim().toIntOrNull()
        if (number == null || number < 1 || number > maxOf(edition.cardCount, 1)) {
            _uiState.value = ScannerUiState.Failure(
                reason = ScannerFailure.INVALID_CODE,
                detail = "out_of_range:${edition.cardCount}",
                rawQr = "",
            )
            viewModelScope.launch { eventChannel.send(ScannerEvent.ScanFailed) }
            return
        }
        val padded = CardNumberNormalizer.normalize(number.toString())
        val raw = "https://hitstergame.com/de/${edition.sku}/$padded"
        resolve(raw, overrideSku = edition.sku, overrideCardNumber = padded)
    }

    fun submitRawCode(raw: String) {
        val parsed = HitsterQrParser.parse(raw)
        if (parsed == null) {
            _uiState.value = ScannerUiState.Failure(
                reason = ScannerFailure.INVALID_CODE,
                rawQr = raw,
            )
            viewModelScope.launch { eventChannel.send(ScannerEvent.ScanFailed) }
            return
        }
        val sku = (parsed as? HitsterQrCode.HitsterCardRef)?.sku
        val cardNumber = (parsed as? HitsterQrCode.HitsterCardRef)?.cardNumber
        resolve(raw.trim(), overrideSku = sku, overrideCardNumber = cardNumber)
    }

    fun retry() {
        val failure = _uiState.value as? ScannerUiState.Failure ?: return
        if (failure.rawQr.isBlank()) return
        resolve(failure.rawQr, failure.overrideSku, failure.overrideCardNumber)
    }

    fun dismissError() {
        _uiState.value = ScannerUiState.Idle
    }

    private suspend fun configuredSources(): List<MusicSource> {
        val preferences = userPreferencesStore.current()
        val candidates = buildList {
            sourceRegistry.get(preferences.activeSourceId)?.let(::add)
            preferences.fallbackSourceIds.forEach { id -> sourceRegistry.get(id)?.let(::add) }
            sourceRegistry.all().forEach(::add)
        }.distinctBy { it.id }
        return candidates.filter { source ->
            runCatchingCancellable { source.isConfigured.first() }.getOrDefault(false)
        }
    }

    fun openFailureCardInPlayer() {
        val failure = _uiState.value as? ScannerUiState.Failure ?: return
        val card = failure.card ?: return
        _uiState.value = ScannerUiState.Idle
        val overrides = card.playerOverrides()
        viewModelScope.launch {
            eventChannel.send(
                ScannerEvent.NavigateToPlayer(
                    rawQr = failure.rawQr,
                    sku = overrides.first,
                    cardNumber = overrides.second,
                    openCandidates = true,
                ),
            )
        }
    }

    private fun ResolvedHitsterCard.playerOverrides(): Pair<String?, String?> =
        if (resolutionSource == ResolutionSource.DIRECT || sku == "custom" || sku == "spotify") {
            null to null
        } else {
            sku to cardNumber
        }

    fun cycleTriggerMode() {
        viewModelScope.launch {
            val next = when (userPreferencesStore.current().triggerMode) {
                TriggerMode.GYROSENSOR -> TriggerMode.COUNTDOWN
                TriggerMode.COUNTDOWN -> TriggerMode.INSTANT
                TriggerMode.INSTANT -> TriggerMode.GYROSENSOR
            }
            userPreferencesStore.setTriggerMode(next)
        }
    }

    private fun resolve(raw: String, overrideSku: String?, overrideCardNumber: String?) {
        if (busy) return
        busy = true
        val parsedCardNumber = overrideCardNumber ?: runCatching {
            (HitsterQrParser.parse(raw) as? HitsterQrCode.HitsterCardRef)?.cardNumber
        }.getOrNull()
        _uiState.value = ScannerUiState.Resolving(cardNumber = parsedCardNumber)
        viewModelScope.launch {
            try {
            val result = runCatchingCancellable {
                resolver.resolve(
                    rawQr = raw,
                    overrideSku = overrideSku,
                    overrideCardNumber = overrideCardNumber,
                )
            }.getOrElse { error ->
                HitsterResolveResult.Failure(
                    reason = ResolveFailureReason.ERROR,
                    detail = error.message,
                )
            }
            when (result) {
                is HitsterResolveResult.Success -> {
                    val configuredSources = configuredSources()
                    if (configuredSources.isEmpty()) {
                        _uiState.value = ScannerUiState.Failure(
                            reason = ScannerFailure.NO_SOURCE,
                            rawQr = raw,
                            overrideSku = overrideSku,
                            overrideCardNumber = overrideCardNumber,
                            card = result.card,
                        )
                        eventChannel.send(ScannerEvent.ScanFailed)
                        return@launch
                    }
                    var matched = false
                    var lastMatchError: String? = null
                    for (source in configuredSources) {
                        val match = if (
                            SourceCapability.SUPPORTS_OFFLINE_PLAYBACK in source.capabilities
                        ) {
                            // Offline sources are an exact per-card index; a fuzzy search could
                            // report a different downloaded song as "found".
                            val track = runCatchingCancellable {
                                source.getTrackForCard(result.card.sku, result.card.cardNumber)
                                    .getOrNull()
                            }.getOrNull()
                            if (track != null) {
                                com.openmusicguessr.app.core.matching.TrackMatch(
                                    matchedTrack = track,
                                    quality = MatchQuality.OFFLINE,
                                    score = 1.0,
                                )
                            } else {
                                com.openmusicguessr.app.core.matching.TrackMatch(
                                    matchedTrack = null,
                                    quality = MatchQuality.MISSING,
                                    score = 0.0,
                                )
                            }
                        } else {
                            runCatchingCancellable {
                                matchingEngine.findBestMatch(result.card, source)
                            }.getOrElse { error ->
                                com.openmusicguessr.app.core.matching.TrackMatch(
                                    matchedTrack = null,
                                    quality = MatchQuality.MISSING,
                                    score = 0.0,
                                    error = error.message,
                                )
                            }
                        }
                        if (match.matchedTrack != null && match.quality != MatchQuality.MISSING) {
                            matched = true
                            break
                        }
                        lastMatchError = match.error ?: lastMatchError
                    }
                    if (!matched) {
                        _uiState.value = ScannerUiState.Failure(
                            reason = ScannerFailure.NOT_FOUND,
                            rawQr = raw,
                            overrideSku = overrideSku,
                            overrideCardNumber = overrideCardNumber,
                            card = result.card,
                            matchError = lastMatchError,
                        )
                        eventChannel.send(ScannerEvent.ScanFailed)
                        return@launch
                    }
                    _uiState.value = ScannerUiState.Idle
                    eventChannel.send(ScannerEvent.ScanSucceeded)
                    val overrides = result.card.playerOverrides()
                    eventChannel.send(
                        ScannerEvent.NavigateToPlayer(
                            rawQr = raw,
                            sku = overrides.first,
                            cardNumber = overrides.second,
                        ),
                    )
                }

                is HitsterResolveResult.Failure -> {
                    val failure = ScannerUiState.Failure(
                        reason = when (result.reason) {
                            ResolveFailureReason.INVALID_CODE -> ScannerFailure.INVALID_CODE
                            ResolveFailureReason.NOT_FOUND -> ScannerFailure.NOT_FOUND
                            ResolveFailureReason.OFFLINE -> ScannerFailure.OFFLINE
                            ResolveFailureReason.ERROR -> ScannerFailure.ERROR
                        },
                        detail = result.detail,
                        cardNumber = result.cardNumber,
                        rawQr = raw,
                        overrideSku = overrideSku,
                        overrideCardNumber = overrideCardNumber,
                    )
                    _uiState.value = failure
                    eventChannel.send(ScannerEvent.ScanFailed)
                }
            }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _uiState.value = ScannerUiState.Failure(
                    reason = ScannerFailure.ERROR,
                    detail = error.message,
                    rawQr = raw,
                    overrideSku = overrideSku,
                    overrideCardNumber = overrideCardNumber,
                )
                eventChannel.send(ScannerEvent.ScanFailed)
            } finally {
                busy = false
            }
        }
    }
}
