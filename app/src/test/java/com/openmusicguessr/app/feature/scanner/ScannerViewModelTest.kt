package com.openmusicguessr.app.feature.scanner

import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.database.CardTrackOverrideEntity
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.HitsterCardResolver
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.hitster.HitsterResolveResult
import com.openmusicguessr.app.core.matching.TrackMatchingEngine
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.ResolutionSource
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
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
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScannerViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class FakeOfflineSource(
        private val binding: SourceTrack?,
        private val fuzzyTrack: SourceTrack? = null,
    ) : MusicSource {
        override val id = MusicSourceId("offline")
        override val displayNameRes: Int = 0
        override val capabilities: Set<SourceCapability> =
            setOf(SourceCapability.SUPPORTS_OFFLINE_PLAYBACK)
        override val isConfigured: Flow<Boolean> = flowOf(true)
        override val status = MutableStateFlow(SourceStatus(SourceAvailability.ONLINE))

        var searchCalls = 0
        var cardCalls = 0

        override suspend fun testConnection(): ConnectionTestResult =
            ConnectionTestResult.Success("offline", 1)

        override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> {
            searchCalls++
            return Result.success(listOfNotNull(fuzzyTrack))
        }

        override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
            Result.success(binding?.takeIf { it.trackId == trackId })

        override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
            Result.failure(IllegalStateException("not used"))

        override suspend fun getTrackForCard(
            sku: String,
            cardNumber: String,
        ): Result<SourceTrack?> {
            cardCalls++
            return Result.success(binding)
        }
    }

    private class FakeOverrideDao : CardTrackOverrideDao {
        override suspend fun upsert(entry: CardTrackOverrideEntity) = Unit
        override suspend fun get(
            sku: String,
            cardNumber: String,
            sourceId: String,
        ): CardTrackOverrideEntity? = null

        override suspend fun getForCard(sku: String, cardNumber: String) =
            emptyList<CardTrackOverrideEntity>()

        override suspend fun getBySku(sku: String) = emptyList<CardTrackOverrideEntity>()
        override suspend fun delete(sku: String, cardNumber: String, sourceId: String) = Unit
        override fun observeCount(): Flow<Int> = flowOf(0)
    }

    private val card = ResolvedHitsterCard(
        sku = "aaaa0039",
        cardNumber = "00001",
        title = "Hells Bells",
        artist = "AC/DC",
        year = 1980,
        resolutionSource = ResolutionSource.BUNDLED_CSV,
    )

    private val track = SourceTrack(
        sourceId = MusicSourceId("offline"),
        trackId = "aaaa0039:00001",
        title = "Hells Bells",
        artist = "AC/DC",
        year = 1980,
    )

    private lateinit var resolver: HitsterCardResolver
    private lateinit var datasetRepository: HitsterDatasetRepository
    private lateinit var preferencesStore: UserPreferencesStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        resolver = mockk()
        datasetRepository = mockk(relaxed = true)
        preferencesStore = mockk(relaxed = true)
        coEvery { resolver.resolve(any(), any(), any()) } returns HitsterResolveResult.Success(card)
        coEvery { datasetRepository.ensureBundledImported() } returns Unit
        every { datasetRepository.editions } returns flowOf(emptyList())
        every { preferencesStore.preferences } returns flowOf(
            UserPreferences(activeSourceId = "offline"),
        )
        coEvery { preferencesStore.current() } returns UserPreferences(activeSourceId = "offline")
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `offline source never fuzzy-matches a different downloaded track`() = runTest(dispatcher) {
        val fuzzyTemptation = track.copy(trackId = "aaaa0039:00002")
        val source = FakeOfflineSource(binding = null, fuzzyTrack = fuzzyTemptation)
        val viewModel = createViewModel(source)

        viewModel.onQrDecoded("https://hitstergame.com/de/aaaa0039/00001")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is ScannerUiState.Failure)
        assertEquals(ScannerFailure.NOT_FOUND, (state as ScannerUiState.Failure).reason)
        assertEquals(0, source.searchCalls)
        assertEquals(1, source.cardCalls)
    }

    @Test
    fun `downloaded card resolves through the exact offline binding`() = runTest(dispatcher) {
        val source = FakeOfflineSource(binding = track)
        val viewModel = createViewModel(source)

        viewModel.onQrDecoded("https://hitstergame.com/de/aaaa0039/00001")
        advanceUntilIdle()

        assertEquals(ScannerUiState.Idle, viewModel.uiState.value)
        assertEquals(0, source.searchCalls)
        assertEquals(1, source.cardCalls)
    }

    private fun createViewModel(source: MusicSource): ScannerViewModel = ScannerViewModel(
        resolver = resolver,
        datasetRepository = datasetRepository,
        userPreferencesStore = preferencesStore,
        sourceRegistry = MusicSourceRegistry(setOf(source)),
        matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
    )
}
