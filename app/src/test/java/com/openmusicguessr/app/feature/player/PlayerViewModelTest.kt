package com.openmusicguessr.app.feature.player

import com.openmusicguessr.app.core.audio.AudioSnapshot
import com.openmusicguessr.app.core.audio.PlayerEngine
import com.openmusicguessr.app.core.audio.PreviewEngine
import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.database.CardTrackOverrideEntity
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
        var revealedTitle: String? = null
        var clipDuration: Long? = null
        var stopped = false
        var playCalls = 0

        override fun prepare(uri: String, headers: Map<String, String>, startPositionMs: Long) {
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

    private class FakeOverrideDao : CardTrackOverrideDao {
        override suspend fun upsert(entry: CardTrackOverrideEntity) = Unit
        override suspend fun get(sku: String, cardNumber: String, sourceId: String): CardTrackOverrideEntity? = null
        override suspend fun getForCard(sku: String, cardNumber: String) = emptyList<CardTrackOverrideEntity>()
        override suspend fun getBySku(sku: String) = emptyList<CardTrackOverrideEntity>()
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
    ): PlayerViewModel {
        if (preferences != null) {
            coEvery { preferencesStore.current() } returns preferences.copy(activeSourceId = "fake")
        }
        val registry = MusicSourceRegistry(setOf(FakeMusicSource(tracks)))
        return PlayerViewModel(
            resolver = resolver,
            datasetRepository = datasetRepository,
            sourceRegistry = registry,
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioPlayer = playerEngine,
            previewPlayer = previewEngine,
            userPreferencesStore = preferencesStore,
            playHistoryDao = historyDao,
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
}
