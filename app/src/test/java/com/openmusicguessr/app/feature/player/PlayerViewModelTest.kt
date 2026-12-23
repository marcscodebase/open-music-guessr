package com.openmusicguessr.app.feature.player

import com.openmusicguessr.app.core.audio.AudioSnapshot
import com.openmusicguessr.app.core.audio.PlayerEngine
import com.openmusicguessr.app.core.audio.PreviewEngine
import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.database.CardTrackOverrideEntity
import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.database.PlayHistoryDao
import com.openmusicguessr.app.core.database.PlayHistoryEntity
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.HitsterCardResolver
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.hitster.HitsterResolveResult
import com.openmusicguessr.app.core.matching.TrackMatchingEngine
import com.openmusicguessr.app.core.model.DurationMode
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.model.TriggerMode
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.MusicSourceId
import com.openmusicguessr.app.core.source.api.PlaybackMedia
import com.openmusicguessr.app.core.source.api.SourceCapability
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class FakePlayerEngine : PlayerEngine {
        private val state = MutableStateFlow(AudioSnapshot())
        override val snapshot = state

        var lastHeaders: Map<String, String> = emptyMap()
        var lastUri: String? = null
        var revealedTitle: String? = null
        var clipDuration: Long? = null
        var stopped = false
        var playCalls = 0

        override fun prepare(uri: String, headers: Map<String, String>, startPositionMs: Long) {
            lastUri = uri
            lastHeaders = headers
            state.value = AudioSnapshot(positionMs = startPositionMs, isPrepared = true, durationMs = 200_000)
        }

        override fun play() {
            playCalls++
            state.update { it.copy(isPlaying = true, isPrepared = true) }
        }

        override fun pause() {
            state.update { it.copy(isPlaying = false) }
        }

        override fun stop() {
            stopped = true
            state.value = AudioSnapshot()
        }

        override fun seekTo(positionMs: Long) {
            state.update { it.copy(positionMs = positionMs) }
        }

        override fun restart(startPositionMs: Long) {
            state.update { it.copy(positionMs = startPositionMs, isPlaying = true) }
        }

        override fun setRevealedMetadata(title: String, artist: String, artworkUrl: String?) {
            revealedTitle = title
        }

        override fun setClip(clipDurationMs: Long?) {
            clipDuration = clipDurationMs
        }
    }

    private class FakePreviewEngine : PreviewEngine {
        override fun play(uri: String, headers: Map<String, String>) = Unit
        override fun stop() = Unit
    }

    private class FakeMusicSource(
        private val tracks: List<SourceTrack>,
    ) : MusicSource {
        override val id = MusicSourceId("fake")
        override val displayNameRes: Int = 0
        override val capabilities: Set<SourceCapability> = emptySet()
        override val isConfigured: Flow<Boolean> = flowOf(true)
        override val status = MutableStateFlow(
            SourceStatus(SourceAvailability.ONLINE, trackCount = tracks.size),
        )

        override suspend fun testConnection(): ConnectionTestResult =
            ConnectionTestResult.Success("fake", tracks.size)

        override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
            Result.success(tracks.take(query.limit))

        override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
            Result.success(tracks.firstOrNull { it.trackId == trackId })

        override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
            Result.success(PlaybackMedia("file:///$trackId", isLocal = true))
    }

    /**
     * Simulates the offline library: it has no searchable catalogue, but knows the exact card
     * binding that was saved to `/Music`.
     */
    private class FakeBoundSource(
        private val track: SourceTrack,
        private val sku: String,
        private val cardNumber: String,
    ) : MusicSource {
        override val id = MusicSourceId("offline")
        override val displayNameRes: Int = 0
        override val capabilities: Set<SourceCapability> =
            setOf(SourceCapability.SUPPORTS_OFFLINE_PLAYBACK)
        override val isConfigured: Flow<Boolean> = flowOf(true)
        override val status = MutableStateFlow(SourceStatus(SourceAvailability.ONLINE, trackCount = 1))

        override suspend fun testConnection(): ConnectionTestResult =
            ConnectionTestResult.Success("offline", 1)

        override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
            Result.success(emptyList())

        override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
            Result.success(track.takeIf { it.trackId == trackId })

        override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
            Result.success(PlaybackMedia("file:///offline/$trackId", isLocal = true))

        override suspend fun getTrackForCard(
            sku: String,
            cardNumber: String,
        ): Result<SourceTrack?> = Result.success(
            track.takeIf { this.sku == sku && this.cardNumber == cardNumber },
        )
    }

    private class FailingMusicSource : MusicSource {
        override val id = MusicSourceId("fake")
        override val displayNameRes: Int = 0
        override val capabilities: Set<SourceCapability> = emptySet()
        override val isConfigured: Flow<Boolean> = flowOf(true)
        override val status = MutableStateFlow(SourceStatus(SourceAvailability.ONLINE))

        override suspend fun testConnection(): ConnectionTestResult =
            ConnectionTestResult.Failure("offline")

        override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
            Result.failure(IllegalStateException("offline"))

        override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
            Result.failure(IllegalStateException("offline"))

        override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
            Result.failure(IllegalStateException("offline"))
    }

    /** Simulates the Local source indexing our `/Music` download at an exact score. */
    private class FakeLocalSource(
        private val track: SourceTrack,
        private val uri: String,
    ) : MusicSource {
        override val id = MusicSourceId("local")
        override val displayNameRes: Int = 0
        override val capabilities: Set<SourceCapability> = emptySet()
        override val isConfigured: Flow<Boolean> = flowOf(true)
        override val status = MutableStateFlow(
            SourceStatus(SourceAvailability.ONLINE, trackCount = 1),
        )

        override suspend fun testConnection(): ConnectionTestResult =
            ConnectionTestResult.Success("local", 1)

        override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
            Result.success(listOf(track))

        override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
            Result.success(track.takeIf { it.trackId == trackId })

        override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
            Result.success(PlaybackMedia(uri, isLocal = true))
    }

    private class FakeOverrideDao(
        private val existing: CardTrackOverrideEntity? = null,
    ) : CardTrackOverrideDao {
        private val saved = mutableListOf<CardTrackOverrideEntity>()

        override suspend fun upsert(entry: CardTrackOverrideEntity) {
            saved += entry
        }

        override suspend fun get(
            sku: String,
            cardNumber: String,
            sourceId: String,
        ): CardTrackOverrideEntity? =
            existing?.takeIf {
                it.sku == sku && it.cardNumber == cardNumber && it.sourceId == sourceId
            } ?: saved.lastOrNull {
                it.sku == sku && it.cardNumber == cardNumber && it.sourceId == sourceId
            }

        override suspend fun getForCard(sku: String, cardNumber: String) =
            listOfNotNull(existing) + saved

        override suspend fun getBySku(sku: String) = listOfNotNull(existing) + saved

        override suspend fun delete(sku: String, cardNumber: String, sourceId: String) = Unit

        override fun observeCount(): Flow<Int> = flowOf(0)
    }

    private lateinit var playerEngine: FakePlayerEngine
    private lateinit var previewEngine: FakePreviewEngine
    private lateinit var preferencesStore: UserPreferencesStore
    private lateinit var resolver: HitsterCardResolver
    private lateinit var datasetRepository: HitsterDatasetRepository
    private lateinit var historyDao: PlayHistoryDao

    private val card = ResolvedHitsterCard(
        sku = "aaaa0039",
        cardNumber = "00001",
        title = "Hells Bells",
        artist = "AC/DC",
        year = 1980,
        isrc = "AUAP08000041",
        resolutionSource = "BUNDLED_CSV",
    )

    private val sourceTrack = SourceTrack(
        sourceId = MusicSourceId("fake"),
        trackId = "track-1",
        title = "Hells Bells",
        artist = "AC/DC",
        year = 1980,
        durationMs = 200_000,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        playerEngine = FakePlayerEngine()
        previewEngine = FakePreviewEngine()
        preferencesStore = mockk(relaxed = true)
        resolver = mockk(relaxed = true)
        datasetRepository = mockk(relaxed = true)
        historyDao = mockk(relaxed = true)

        coEvery { resolver.resolve(any(), any(), any()) } returns HitsterResolveResult.Success(card)
        coEvery { datasetRepository.getEditions() } returns emptyList()
        coEvery { historyDao.insert(any()) } returns 1L
        coEvery { preferencesStore.current() } returns UserPreferences(
            activeSourceId = "fake",
            triggerMode = TriggerMode.INSTANT,
            durationMode = DurationMode.CLIP_45S,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        tracks: List<SourceTrack> = listOf(sourceTrack),
        preferences: UserPreferences? = null,
        registry: MusicSourceRegistry? = null,
        matchingEngine: TrackMatchingEngine? = null,
        offlineDownloadDao: OfflineDownloadDao = mockk(relaxed = true),
    ): PlayerViewModel {
        if (preferences != null) {
            coEvery { preferencesStore.current() } returns preferences.copy(activeSourceId = "fake")
        }
        val sourceRegistry = registry ?: MusicSourceRegistry(setOf(FakeMusicSource(tracks)))
        return PlayerViewModel(
            resolver = resolver,
            datasetRepository = datasetRepository,
            sourceRegistry = sourceRegistry,
            matchingEngine = matchingEngine ?: TrackMatchingEngine(FakeOverrideDao()),
            audioPlayer = playerEngine,
            previewPlayer = previewEngine,
            userPreferencesStore = preferencesStore,
            playHistoryDao = historyDao,
            offlineDownloadDao = offlineDownloadDao,
        )
    }

    @Test
    fun `no spoilers leak before explicit reveal`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.revealedInfo)
        assertFalse(viewModel.uiState.value.isRevealed)
        assertFalse(viewModel.uiState.value.toString().contains("Hells Bells"))
        assertFalse(viewModel.uiState.value.toString().contains("AC/DC"))

        viewModel.reveal()
        advanceUntilIdle()
        val revealed = viewModel.uiState.value.revealedInfo
        assertEquals("Hells Bells", revealed?.title)
        assertEquals("AC/DC", revealed?.artist)
        assertEquals(1980, revealed?.year)
        assertEquals("Hells Bells", playerEngine.revealedTitle)

        viewModel.stop()
    }

    @Test
    fun `instant trigger starts playback immediately`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()
        assertEquals(PlayerPhase.PLAYING, viewModel.uiState.value.phase)
        assertEquals(45_000L, playerEngine.clipDuration)
        viewModel.stop()
    }

    @Test
    fun `countdown waits then starts playback`() = runTest(dispatcher) {
        val viewModel = createViewModel(
            preferences = UserPreferences(
                triggerMode = TriggerMode.COUNTDOWN,
                countdownSeconds = 2,
                durationMode = DurationMode.FULL,
            ),
        )
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        runCurrent()
        assertEquals(PlayerPhase.COUNTDOWN, viewModel.uiState.value.phase)

        advanceTimeBy(2_100L)
        advanceUntilIdle()
        assertEquals(PlayerPhase.PLAYING, viewModel.uiState.value.phase)
        viewModel.stop()
    }

    @Test
    fun `gyrosensor waits for face down then plays`() = runTest(dispatcher) {
        val viewModel = createViewModel(
            preferences = UserPreferences(
                triggerMode = TriggerMode.GYROSENSOR,
                durationMode = DurationMode.CLIP_30S,
            ),
        )
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()
        assertEquals(PlayerPhase.WAITING_FOR_FLIP, viewModel.uiState.value.phase)
        assertFalse(playerEngine.snapshot.value.isPlaying)
        assertEquals(0, playerEngine.playCalls)

        viewModel.onFaceDown()
        advanceUntilIdle()
        assertEquals(PlayerPhase.PLAYING, viewModel.uiState.value.phase)
        assertEquals(1, playerEngine.playCalls)
        viewModel.stop()
    }

    @Test
    fun `missing sensor falls back to countdown`() = runTest(dispatcher) {
        val viewModel = createViewModel(
            preferences = UserPreferences(
                triggerMode = TriggerMode.GYROSENSOR,
                countdownSeconds = 3,
            ),
        )
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = false)
        runCurrent()
        assertEquals(PlayerPhase.COUNTDOWN, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.sensorFallback)
        viewModel.stop()
    }

    @Test
    fun `missing track is an error without leaking card metadata`() = runTest(dispatcher) {
        val viewModel = createViewModel(tracks = emptyList())
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()

        assertEquals(PlayerPhase.ERROR, viewModel.uiState.value.phase)
        assertEquals(PlayerErrorKind.NOT_FOUND, viewModel.uiState.value.errorKind)
        assertNull(viewModel.uiState.value.revealedInfo)
        assertFalse(viewModel.uiState.value.toString().contains("Hells Bells"))
    }

    @Test
    fun `pause on flip up pauses playback`() = runTest(dispatcher) {
        val viewModel = createViewModel(
            preferences = UserPreferences(
                triggerMode = TriggerMode.INSTANT,
                durationMode = DurationMode.CLIP_45S,
                pauseOnFlipUp = true,
            ),
        )
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()
        assertEquals(PlayerPhase.PLAYING, viewModel.uiState.value.phase)

        viewModel.onFaceUp()
        advanceUntilIdle()
        assertEquals(PlayerPhase.PAUSED, viewModel.uiState.value.phase)
        viewModel.stop()
    }

    @Test
    fun `saving an override keeps reveal metadata and resumes playback`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()
        viewModel.reveal()
        advanceUntilIdle()

        val alternate = sourceTrack.copy(trackId = "alternate", title = "Alternate", artist = "Other")
        viewModel.saveOverride(alternate)
        advanceUntilIdle()

        assertEquals(PlayerPhase.PLAYING, viewModel.uiState.value.phase)
        assertTrue(viewModel.uiState.value.isRevealed)
        assertEquals("Hells Bells", playerEngine.revealedTitle)
    }

    @Test
    fun `matched source track drives playback and history`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()

        assertEquals(PlayerPhase.PLAYING, viewModel.uiState.value.phase)
        io.mockk.coVerify(exactly = 1) { historyDao.insert(any()) }
        viewModel.reveal()
        advanceUntilIdle()
        assertEquals(MatchQuality.EXACT, viewModel.uiState.value.revealedInfo?.matchQuality)
    }

    @Test
    fun `exact offline binding wins even when the active source could match`() = runTest(dispatcher) {
        val offlineTrack = sourceTrack.copy(
            sourceId = MusicSourceId("offline"),
            trackId = "aaaa0039:00001",
        )
        val offlineSource = FakeBoundSource(offlineTrack, "aaaa0039", "00001")
        val registry = MusicSourceRegistry(
            setOf(FakeMusicSource(listOf(sourceTrack)), offlineSource),
        )
        val viewModel = createViewModel(registry = registry)

        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()

        assertEquals(PlayerPhase.PLAYING, viewModel.uiState.value.phase)
        assertEquals("file:///offline/aaaa0039:00001", playerEngine.lastUri)

        viewModel.reveal()
        advanceUntilIdle()
        assertEquals(MatchQuality.OFFLINE, viewModel.uiState.value.revealedInfo?.matchQuality)
        viewModel.stop()
    }

    @Test
    fun `a different card still uses the active source`() = runTest(dispatcher) {
        val offlineTrack = sourceTrack.copy(
            sourceId = MusicSourceId("offline"),
            trackId = "aaaa0039:09999",
        )
        val registry = MusicSourceRegistry(
            setOf(
                FakeMusicSource(listOf(sourceTrack)),
                FakeBoundSource(offlineTrack, "aaaa0039", "09999"),
            ),
        )
        val viewModel = createViewModel(registry = registry)

        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()

        assertEquals("file:///track-1", playerEngine.lastUri)
        viewModel.stop()
    }

    @Test
    fun `manual override wins over an exact offline copy`() = runTest(dispatcher) {
        val offlineTrack = sourceTrack.copy(
            sourceId = MusicSourceId("offline"),
            trackId = "aaaa0039:00001",
        )
        val overrideEntry = CardTrackOverrideEntity(
            sku = "aaaa0039",
            cardNumber = "00001",
            sourceId = "fake",
            trackId = "track-1",
            cachedTrackTitle = "Hells Bells",
            cachedTrackArtist = "AC/DC",
            updatedAtEpochMs = 1L,
        )
        val registry = MusicSourceRegistry(
            setOf(
                FakeMusicSource(listOf(sourceTrack)),
                FakeBoundSource(offlineTrack, "aaaa0039", "00001"),
            ),
        )
        val viewModel = createViewModel(
            registry = registry,
            matchingEngine = TrackMatchingEngine(FakeOverrideDao(overrideEntry)),
        )

        viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
        advanceUntilIdle()
        assertEquals("file:///track-1", playerEngine.lastUri)

        viewModel.reveal()
        advanceUntilIdle()
        assertEquals(MatchQuality.MANUAL_OVERRIDE, viewModel.uiState.value.revealedInfo?.matchQuality)
        viewModel.stop()
    }

    @Test
    fun `unreachable override source falls back to an offline copy with the offline badge`() =
        runTest(dispatcher) {
            val offlineTrack = sourceTrack.copy(
                sourceId = MusicSourceId("offline"),
                trackId = "aaaa0039:00001",
            )
            val overrideEntry = CardTrackOverrideEntity(
                sku = "aaaa0039",
                cardNumber = "00001",
                sourceId = "fake",
                trackId = "track-1",
                cachedTrackTitle = "Hells Bells",
                cachedTrackArtist = "AC/DC",
                updatedAtEpochMs = 1L,
            )
            val registry = MusicSourceRegistry(
                setOf(
                    FailingMusicSource(),
                    FakeBoundSource(offlineTrack, "aaaa0039", "00001"),
                ),
            )
            val viewModel = createViewModel(
                registry = registry,
                matchingEngine = TrackMatchingEngine(FakeOverrideDao(overrideEntry)),
            )

            viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
            advanceUntilIdle()
            assertEquals("file:///offline/aaaa0039:00001", playerEngine.lastUri)

            viewModel.reveal()
            advanceUntilIdle()
            assertEquals(MatchQuality.OFFLINE, viewModel.uiState.value.revealedInfo?.matchQuality)
            viewModel.stop()
        }

    @Test
    fun `local match of an offline download is labelled offline even with an override`() =
        runTest(dispatcher) {
            val localTrack = sourceTrack.copy(
                sourceId = MusicSourceId("local"),
                trackId = "42",
            )
            val localUri = "content://media/audio/42"
            val overrideEntry = CardTrackOverrideEntity(
                sku = "aaaa0039",
                cardNumber = "00001",
                sourceId = "fake",
                trackId = "track-1",
                cachedTrackTitle = "Hells Bells",
                cachedTrackArtist = "AC/DC",
                updatedAtEpochMs = 1L,
            )
            val registry = MusicSourceRegistry(
                setOf(FailingMusicSource(), FakeLocalSource(localTrack, localUri)),
            )
            val offlineDao = mockk<OfflineDownloadDao>(relaxed = true)
            coEvery { offlineDao.existsByContentUri(localUri) } returns true
            val viewModel = createViewModel(
                registry = registry,
                matchingEngine = TrackMatchingEngine(FakeOverrideDao(overrideEntry)),
                offlineDownloadDao = offlineDao,
            )

            viewModel.start("raw", "aaaa0039", "00001", hasMotionSensor = true)
            advanceUntilIdle()
            assertEquals(localUri, playerEngine.lastUri)

            viewModel.reveal()
            advanceUntilIdle()
            assertEquals(MatchQuality.OFFLINE, viewModel.uiState.value.revealedInfo?.matchQuality)
            viewModel.stop()
        }
}
