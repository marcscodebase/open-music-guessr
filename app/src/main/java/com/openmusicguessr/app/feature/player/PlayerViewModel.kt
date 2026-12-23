package com.openmusicguessr.app.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.openmusicguessr.app.core.audio.PlayerEngine
import com.openmusicguessr.app.core.common.ErrorSanitizer
import com.openmusicguessr.app.core.common.runCatchingCancellable
import com.openmusicguessr.app.core.audio.PreviewEngine
import com.openmusicguessr.app.core.database.CardTrackOverrideEntity
import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.database.PlayHistoryDao
import com.openmusicguessr.app.core.database.PlayHistoryEntity
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.HitsterCardResolver
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.hitster.HitsterResolveResult
import com.openmusicguessr.app.core.matching.ScoredTrack
import com.openmusicguessr.app.core.matching.TrackMatch
import com.openmusicguessr.app.core.matching.TrackMatchingEngine
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.PlaybackRequest
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.SourceCapability
import com.openmusicguessr.app.core.source.api.SourceTrack
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class PlayerPhase {
    PREPARING_MEDIA,
    WAITING_FOR_FLIP,
    COUNTDOWN,
    PLAYING,
    PAUSED,
    FINISHED,
    ERROR,
}

enum class PlayerErrorKind {
    RESOLVE,
    NOT_FOUND,
    SOURCE,
    PLAYBACK,
}

/** Everything in this object is safe to show only after the explicit reveal. */
data class RevealedCardInfo(
    val title: String,
    val artist: String,
    val year: Int?,
    val editionName: String?,
    val cardNumber: String,
    val sourceNameRes: Int,
    val matchQuality: MatchQuality,
    val artworkUrl: String? = null,
)

data class PlayerUiState(
    val phase: PlayerPhase = PlayerPhase.PREPARING_MEDIA,
    val revealedInfo: RevealedCardInfo? = null,
    val cardNumber: String? = null,
    val editionName: String? = null,
    val triggerMode: TriggerMode = TriggerMode.GYROSENSOR,
    val durationMode: DurationMode = DurationMode.CLIP_45S,
    val countdownValue: Int? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val clipRemainingMs: Long? = null,
    val isBuffering: Boolean = false,
    val sensorFallback: Boolean = false,
    val keepScreenOn: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val pauseOnFlipUp: Boolean = false,
    val errorKind: PlayerErrorKind? = null,
    val errorDetail: String? = null,
    val candidates: List<ScoredTrack> = emptyList(),
    val candidatesLoading: Boolean = false,
    val previewTrackId: String? = null,
) {
    val isRevealed: Boolean
        get() = revealedInfo != null
}

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val resolver: HitsterCardResolver,
    private val datasetRepository: HitsterDatasetRepository,
    private val sourceRegistry: MusicSourceRegistry,
    private val matchingEngine: TrackMatchingEngine,
    private val audioPlayer: PlayerEngine,
    private val previewPlayer: PreviewEngine,
    private val userPreferencesStore: UserPreferencesStore,
    private val playHistoryDao: PlayHistoryDao,
    private val offlineDownloadDao: OfflineDownloadDao,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var started = false
    private var card: ResolvedHitsterCard? = null
    private var source: MusicSource? = null
    private var match: TrackMatch? = null
    private var media: PlaybackRequest? = null
    private var preferences = UserPreferences()
    private var introSkipMs = 0L
    private var clipMs: Long? = null
    private var historyId: Long? = null
    private var countdownJob: Job? = null
    private var resumeAfterPreview = false

    init {
        viewModelScope.launch {
            audioPlayer.snapshot.collect { snapshot ->
                val current = _uiState.value
                val nextPhase = when {
                    snapshot.error != null -> PlayerPhase.ERROR
                    current.phase == PlayerPhase.PREPARING_MEDIA ||
                        current.phase == PlayerPhase.WAITING_FOR_FLIP ||
                        current.phase == PlayerPhase.COUNTDOWN -> current.phase

                    snapshot.clipFinished -> PlayerPhase.FINISHED
                    snapshot.isPlaying -> PlayerPhase.PLAYING
                    current.phase == PlayerPhase.PLAYING -> PlayerPhase.PAUSED
                    else -> current.phase
                }
                val remaining = clipMs?.let { clip ->
                    (clip - (snapshot.positionMs - introSkipMs)).coerceAtLeast(0L)
                }
                _uiState.value = current.copy(
                    phase = nextPhase,
                    positionMs = snapshot.positionMs,
                    durationMs = snapshot.durationMs,
                    clipRemainingMs = remaining,
                    isBuffering = snapshot.isBuffering,
                    errorKind = if (snapshot.error != null) PlayerErrorKind.PLAYBACK else current.errorKind,
                    errorDetail = ErrorSanitizer.sanitize(snapshot.error) ?: current.errorDetail,
                )
            }
        }
    }

    fun start(
        rawQr: String,
        initialSku: String?,
        initialCardNumber: String?,
        hasMotionSensor: Boolean,
    ) {
        if (started) return
        started = true
        viewModelScope.launch {
            try {
            preferences = userPreferencesStore.current()
            _uiState.value = PlayerUiState(
                phase = PlayerPhase.PREPARING_MEDIA,
                triggerMode = preferences.triggerMode,
                durationMode = preferences.durationMode,
                sensorFallback = !hasMotionSensor,
                keepScreenOn = preferences.keepScreenOn,
                hapticsEnabled = preferences.hapticsEnabled,
                pauseOnFlipUp = preferences.pauseOnFlipUp,
            )
            introSkipMs = preferences.introSkipSeconds * 1000L
            clipMs = preferences.durationMode.clipDurationMs

            when (val resolved = resolver.resolve(rawQr, initialSku, initialCardNumber)) {
                is HitsterResolveResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            phase = PlayerPhase.ERROR,
                            errorKind = PlayerErrorKind.RESOLVE,
                            errorDetail = ErrorSanitizer.sanitize(resolved.detail),
                        )
                    }
                    return@launch
                }

                is HitsterResolveResult.Success -> {
                    card = resolved.card
                    val editionName = runCatchingCancellable {
                        datasetRepository.getEditions()
                            .firstOrNull { edition -> edition.sku == resolved.card.sku }
                            ?.name
                    }.getOrNull()
                    _uiState.update {
                        it.copy(cardNumber = resolved.card.cardNumber, editionName = editionName)
                    }
                    val selection = selectSource(resolved.card)
                    if (selection == null) {
                        _uiState.update {
                            it.copy(
                                phase = PlayerPhase.ERROR,
                                errorKind = it.errorKind ?: PlayerErrorKind.NOT_FOUND,
                            )
                        }
                        return@launch
                    }
                    val (selectedSource, selectedMatch) = selection
                    source = selectedSource
                    match = selectedMatch
                    preparePlayback(selectedMatch.matchedTrack)
                }
            }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        phase = PlayerPhase.ERROR,
                        errorKind = it.errorKind ?: PlayerErrorKind.RESOLVE,
                        errorDetail = ErrorSanitizer.sanitize(error.message),
                    )
                }
            }
        }
    }

    private suspend fun selectSource(
        resolvedCard: ResolvedHitsterCard,
    ): Pair<MusicSource, TrackMatch>? {
        val configured = buildList {
            sourceRegistry.get(preferences.activeSourceId)?.let(::add)
            preferences.fallbackSourceIds.forEach { id -> sourceRegistry.get(id)?.let(::add) }
            sourceRegistry.all().forEach(::add)
        }.distinctBy { it.id }
        if (configured.isEmpty()) {
            _uiState.update { it.copy(errorKind = PlayerErrorKind.SOURCE) }
            return null
        }
        var lastError: String? = null
        var firstUsableSource: MusicSource? = null

        suspend fun exactCardBinding(): Pair<MusicSource, TrackMatch>? {
            for (candidate in configured) {
                if (!runCatchingCancellable { candidate.isConfigured.first() }.getOrDefault(false)) continue
                if (firstUsableSource == null) firstUsableSource = candidate
                val exact = runCatchingCancellable {
                    candidate.getTrackForCard(resolvedCard.sku, resolvedCard.cardNumber).getOrNull()
                }.getOrNull() ?: continue
                return candidate to TrackMatch(
                    matchedTrack = exact,
                    quality = MatchQuality.OFFLINE,
                    score = 1.0,
                    candidates = listOf(ScoredTrack(exact, 1.0)),
                )
            }
            return null
        }

        // Manual overrides always win. Only when none exist do we take the fast offline path;
        // otherwise the override/fuzzy pass gets the first chance and the exact binding below
        // remains the fallback when the configured server is unreachable.
        val hasAnyOverride = configured.any { candidate ->
            runCatchingCancellable { candidate.isConfigured.first() }.getOrDefault(false) &&
                runCatchingCancellable {
                    matchingEngine.hasOverride(
                        resolvedCard.sku,
                        resolvedCard.cardNumber,
                        candidate.id.value,
                    )
                }.getOrDefault(false)
        }

        if (!hasAnyOverride) {
            exactCardBinding()?.let { return it }
        }

        for (candidate in configured) {
            // Offline copies must only be reached through the exact per-card binding; a fuzzy
            // match there would label the reveal as an exact/fuzzy stream match.
            if (SourceCapability.SUPPORTS_OFFLINE_PLAYBACK in candidate.capabilities) continue
            if (!runCatchingCancellable { candidate.isConfigured.first() }.getOrDefault(false)) continue
            if (firstUsableSource == null) firstUsableSource = candidate
            val result = matchingEngine.findBestMatch(resolvedCard, candidate)
            if (result.matchedTrack != null && result.quality != MatchQuality.MISSING) {
                // The Local source also indexes our downloads in /Music. Never let such a
                // match masquerade as an EXACT/FUZZY stream match.
                val quality = if (result.quality == MatchQuality.MANUAL_OVERRIDE) {
                    result.quality
                } else {
                    val playbackUri = runCatchingCancellable {
                        candidate.resolvePlaybackMedia(result.matchedTrack.trackId)
                            .getOrNull()
                            ?.uri
                    }.getOrNull()
                    if (isOfflineDownloadUri(playbackUri)) {
                        MatchQuality.OFFLINE
                    } else {
                        result.quality
                    }
                }
                return candidate to result.copy(quality = quality)
            }
            lastError = result.error ?: lastError
        }

        exactCardBinding()?.let { return it }

        source = firstUsableSource
        _uiState.update { it.copy(errorDetail = ErrorSanitizer.sanitize(lastError)) }
        return null
    }

    private suspend fun preparePlayback(track: SourceTrack?, autoStart: Boolean = false) {
        val activeSource = source ?: return
        if (track == null) {
            _uiState.update {
                it.copy(phase = PlayerPhase.ERROR, errorKind = PlayerErrorKind.NOT_FOUND)
            }
            return
        }
        val playback = activeSource.resolvePlaybackMedia(track.trackId)
            .getOrElse { error ->
                _uiState.update {
                    it.copy(
                        phase = PlayerPhase.ERROR,
                        errorKind = PlayerErrorKind.PLAYBACK,
                        errorDetail = ErrorSanitizer.sanitize(error.message),
                    )
                }
                return
            }
        media = PlaybackRequest(
            uri = playback.uri,
            headers = playback.headers,
            isLocal = playback.isLocal,
            clipDurationMs = clipMs,
            introSkipMs = introSkipMs,
        )
        audioPlayer.setClip(clipMs)
        audioPlayer.prepare(playback.uri, playback.headers, introSkipMs)
        reapplyRevealedMetadata()

        if (historyId == null) historyId = runCatchingCancellable {
            playHistoryDao.insert(
                PlayHistoryEntity(
                    sku = card?.sku.orEmpty(),
                    cardNumber = card?.cardNumber.orEmpty(),
                    title = card?.title.orEmpty(),
                    artist = card?.artist.orEmpty(),
                    year = card?.year,
                    sourceId = activeSource.id.value,
                    playedAtEpochMs = System.currentTimeMillis(),
                    revealed = false,
                ),
            )
        }.getOrNull()

        when {
            autoStart -> startPlayback()
            preferences.triggerMode == TriggerMode.INSTANT -> startPlayback()
            preferences.triggerMode == TriggerMode.GYROSENSOR &&
                !_uiState.value.sensorFallback -> {
                _uiState.update { it.copy(phase = PlayerPhase.WAITING_FOR_FLIP) }
            }

            else -> startCountdown()
        }
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        val total = preferences.countdownSeconds.coerceIn(1, 10)
        _uiState.update {
            it.copy(
                phase = PlayerPhase.COUNTDOWN,
                countdownValue = total,
                sensorFallback = preferences.triggerMode == TriggerMode.GYROSENSOR,
            )
        }
        countdownJob = viewModelScope.launch {
            var remaining = total
            while (remaining > 0) {
                _uiState.update { it.copy(countdownValue = remaining) }
                delay(1_000L)
                remaining--
            }
            startPlayback()
        }
    }

    fun startPlayback() {
        countdownJob?.cancel()
        countdownJob = null
        audioPlayer.play()
        _uiState.update {
            it.copy(phase = PlayerPhase.PLAYING, countdownValue = null)
        }
    }

    fun onFaceDown() {
        if (_uiState.value.phase == PlayerPhase.WAITING_FOR_FLIP) startPlayback()
    }

    fun onFaceUp() {
        if (preferences.pauseOnFlipUp && _uiState.value.phase == PlayerPhase.PLAYING) {
            audioPlayer.pause()
        }
    }

    fun togglePlayPause() {
        when (_uiState.value.phase) {
            PlayerPhase.WAITING_FOR_FLIP, PlayerPhase.COUNTDOWN -> startPlayback()
            PlayerPhase.PLAYING -> audioPlayer.pause()
            PlayerPhase.FINISHED -> restart()
            PlayerPhase.PAUSED -> audioPlayer.play()
            else -> Unit
        }
    }

    fun restart() {
        audioPlayer.restart(introSkipMs)
        _uiState.update { it.copy(phase = PlayerPhase.PLAYING) }
    }

    fun rewind10Seconds() {
        val target = (audioPlayer.snapshot.value.positionMs - 10_000L)
            .coerceAtLeast(introSkipMs)
        audioPlayer.seekTo(target)
    }

    fun seekToFraction(fraction: Float) {
        if (preferences.durationMode != DurationMode.FULL) return
        val duration = audioPlayer.snapshot.value.durationMs
        if (duration <= 0L) return
        audioPlayer.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    fun reveal() {
        val currentCard = card ?: return
        if (_uiState.value.isRevealed) return
        val activeSource = source
        val currentMatch = match
        val info = RevealedCardInfo(
            title = currentCard.title,
            artist = currentCard.artist,
            year = currentCard.year,
            editionName = _uiState.value.editionName,
            cardNumber = currentCard.cardNumber,
            sourceNameRes = activeSource?.displayNameRes ?: 0,
            matchQuality = currentMatch?.quality ?: MatchQuality.MISSING,
            artworkUrl = currentMatch?.matchedTrack?.artworkUrl,
        )
        _uiState.update { it.copy(revealedInfo = info) }
        audioPlayer.setRevealedMetadata(
            title = currentCard.title,
            artist = currentCard.artist,
            artworkUrl = info.artworkUrl,
        )
        val id = historyId ?: return
        viewModelScope.launch {
            runCatchingCancellable { playHistoryDao.setRevealed(id, true) }
        }
    }

    fun loadCandidates() {
        val currentCard = card ?: return
        val activeSource = source ?: return
        if (!_uiState.value.isRevealed) return
        viewModelScope.launch {
            _uiState.update { it.copy(candidatesLoading = true, candidates = emptyList()) }
            val candidates = runCatchingCancellable {
                matchingEngine.findCandidates(currentCard, activeSource)
            }.getOrDefault(emptyList())
            _uiState.update { it.copy(candidatesLoading = false, candidates = candidates) }
        }
    }

    fun previewCandidate(track: SourceTrack) {
        val activeSource = source ?: return
        viewModelScope.launch {
            val playback = activeSource.resolvePlaybackMedia(track.trackId).getOrNull() ?: return@launch
            if (_uiState.value.previewTrackId == null) {
                resumeAfterPreview = _uiState.value.phase == PlayerPhase.PLAYING
                audioPlayer.pause()
            }
            previewPlayer.play(playback.uri, playback.headers)
            _uiState.update { it.copy(previewTrackId = track.trackId) }
        }
    }

    fun stopPreview() {
        previewPlayer.stop()
        val shouldResume = resumeAfterPreview
        resumeAfterPreview = false
        if (shouldResume) audioPlayer.play()
        _uiState.update { it.copy(previewTrackId = null) }
    }

    fun saveOverride(track: SourceTrack) {
        val currentCard = card ?: return
        val activeSource = source ?: return
        viewModelScope.launch {
            runCatchingCancellable {
                CardTrackOverrideEntity(
                    sku = currentCard.sku,
                    cardNumber = currentCard.cardNumber,
                    sourceId = activeSource.id.value,
                    trackId = track.trackId,
                    cachedTrackTitle = track.title,
                    cachedTrackArtist = track.artist,
                    cachedTrackYear = track.year,
                    updatedAtEpochMs = System.currentTimeMillis(),
                )
            }.onSuccess { entity ->
                runCatchingCancellable { datasetRepository.saveOverride(entity) }
            }
            match = TrackMatch(
                matchedTrack = track,
                quality = MatchQuality.MANUAL_OVERRIDE,
                score = 1.0,
                candidates = emptyList(),
            )
            stopPreview()
            _uiState.update {
                it.copy(
                    candidates = emptyList(),
                    revealedInfo = it.revealedInfo?.copy(
                        matchQuality = MatchQuality.MANUAL_OVERRIDE,
                        artworkUrl = track.artworkUrl,
                    ),
                )
            }
            preparePlayback(track, autoStart = _uiState.value.isRevealed)
        }
    }

    private suspend fun isOfflineDownloadUri(uri: String?): Boolean =
        uri != null && runCatchingCancellable { offlineDownloadDao.existsByContentUri(uri) }.getOrDefault(false)

    private fun reapplyRevealedMetadata() {
        val info = _uiState.value.revealedInfo ?: return
        audioPlayer.setRevealedMetadata(info.title, info.artist, info.artworkUrl)
    }

    fun retryPlayback() {
        val playback = media ?: return
        countdownJob?.cancel()
        _uiState.update {
            it.copy(
                phase = PlayerPhase.PREPARING_MEDIA,
                errorKind = null,
                errorDetail = null,
                positionMs = introSkipMs,
            )
        }
        audioPlayer.setClip(clipMs)
        audioPlayer.prepare(playback.uri, playback.headers, introSkipMs)
        reapplyRevealedMetadata()
        startPlayback()
    }

    fun stop() {
        countdownJob?.cancel()
        resumeAfterPreview = false
        audioPlayer.stop()
        previewPlayer.stop()
    }

    fun nextCard() {
        stop()
    }

    override fun onCleared() {
        countdownJob?.cancel()
        audioPlayer.stop()
        previewPlayer.stop()
        super.onCleared()
    }
}
