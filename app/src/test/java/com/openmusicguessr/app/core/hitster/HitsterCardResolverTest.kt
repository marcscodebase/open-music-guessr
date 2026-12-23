package com.openmusicguessr.app.core.hitster

import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.HitsterCard
import com.openmusicguessr.app.core.model.ResolutionSource
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.core.network.NetworkMonitor
import com.openmusicguessr.app.core.network.NetworkState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HitsterCardResolverTest {

    private lateinit var datasetRepository: HitsterDatasetRepository
    private lateinit var gamesetDatabaseClient: GamesetDatabaseClient
    private lateinit var spotifyClient: SpotifyEmbedMetadataClient
    private lateinit var userPreferencesStore: UserPreferencesStore
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var resolver: HitsterCardResolver

    @Before
    fun setUp() {
        datasetRepository = mockk(relaxed = true)
        gamesetDatabaseClient = mockk(relaxed = true)
        spotifyClient = mockk(relaxed = true)
        userPreferencesStore = mockk(relaxed = true)
        networkMonitor = mockk(relaxed = true)

        coEvery { userPreferencesStore.current() } returns UserPreferences(defaultRegionLang = "de")
        every { networkMonitor.currentNetworkState() } returns NetworkState(
            isConnected = true,
            isUnmetered = true,
        )
        coEvery { datasetRepository.getCard(any(), any()) } returns null

        resolver = HitsterCardResolver(
            datasetRepository = datasetRepository,
            gamesetDatabaseClient = gamesetDatabaseClient,
            spotifyEmbedMetadataClient = spotifyClient,
            userPreferencesStore = userPreferencesStore,
            networkMonitor = networkMonitor,
        )
    }

    @Test
    fun `layer one resolves custom track without any lookup`() = runTest {
        val result = resolver.resolve(
            "openmusicguessr://track?artist=AC%2FDC&title=Hells%20Bells&year=1980",
        )
        assertTrue(result is HitsterResolveResult.Success)
        val card = (result as HitsterResolveResult.Success).card
        assertEquals("Hells Bells", card.title)
        assertEquals("AC/DC", card.artist)
        assertEquals(1980, card.year)
        assertEquals(ResolutionSource.DIRECT, card.resolutionSource)
        coVerify(exactly = 0) { datasetRepository.getCard(any(), any()) }
    }

    @Test
    fun `layer two returns bundled or cached card`() = runTest {
        coEvery { datasetRepository.getCard("aaaa0039", "00001") } returns HitsterCard(
            sku = "aaaa0039",
            cardNumber = "00001",
            title = "Hells Bells",
            artist = "AC/DC",
            year = 1980,
            isrc = "AUAP08000041",
            resolutionSource = ResolutionSource.BUNDLED_CSV,
        )

        val result = resolver.resolve("https://hitstergame.com/de/aaaa0039/1")
        val card = (result as HitsterResolveResult.Success).card
        assertEquals("Hells Bells", card.title)
        assertEquals("00001", card.cardNumber)
        coVerify(exactly = 0) { gamesetDatabaseClient.findSpotifyTrackId(any(), any()) }
    }

    @Test
    fun `layer four uses jumbo database and spotify metadata then caches`() = runTest {
        coEvery { gamesetDatabaseClient.findSpotifyTrackId("aaaa0039", "00001") } returns "3MjrueDQKVr6xDDseZwhEd"
        coEvery { spotifyClient.fetchTrackMetadata("3MjrueDQKVr6xDDseZwhEd") } returns Result.success(
            SpotifyTrackMetadata(title = "Figure It Out", artist = "Royal Blood", year = 2014),
        )

        val result = resolver.resolve("https://hitstergame.com/de/aaaa0039/00001")
        val card = (result as HitsterResolveResult.Success).card
        assertEquals("Figure It Out", card.title)
        assertEquals(ResolutionSource.JUMBO_LIVE, card.resolutionSource)
        coVerify(exactly = 1) { datasetRepository.cacheLiveResolution(any()) }
    }

    @Test
    fun `unknown card reports not found`() = runTest {
        coEvery { gamesetDatabaseClient.findSpotifyTrackId(any(), any()) } returns null
        val result = resolver.resolve("https://hitstergame.com/de/aaaa0039/99999")
        assertEquals(
            ResolveFailureReason.NOT_FOUND,
            (result as HitsterResolveResult.Failure).reason,
        )
    }

    @Test
    fun `offline resolution fails without hitting the network`() = runTest {
        every { networkMonitor.currentNetworkState() } returns NetworkState(
            isConnected = false,
            isUnmetered = false,
        )
        coEvery { gamesetDatabaseClient.findSpotifyTrackId(any(), any()) } returns null
        val result = resolver.resolve("https://hitstergame.com/de/aaaa0039/1")
        assertEquals(ResolveFailureReason.OFFLINE, (result as HitsterResolveResult.Failure).reason)
        coVerify(exactly = 1) { gamesetDatabaseClient.findSpotifyTrackId(any(), any()) }
        coVerify(exactly = 0) { spotifyClient.fetchTrackMetadata(any()) }
    }

    @Test
    fun `direct spotify link resolves metadata`() = runTest {
        coEvery { spotifyClient.fetchTrackMetadata("3MjrueDQKVr6xDDseZwhEd") } returns Result.success(
            SpotifyTrackMetadata("Figure It Out", "Royal Blood", 2014),
        )
        val result = resolver.resolve("spotify:track:3MjrueDQKVr6xDDseZwhEd")
        assertEquals(
            "Figure It Out",
            (result as HitsterResolveResult.Success).card.title,
        )
    }

    @Test
    fun `invalid payload is rejected`() = runTest {
        val result = resolver.resolve("https://example.com/nope")
        assertEquals(
            ResolveFailureReason.INVALID_CODE,
            (result as HitsterResolveResult.Failure).reason,
        )
    }

    @Test
    fun `metadata lookup failure is reported as not found`() = runTest {
        coEvery { gamesetDatabaseClient.findSpotifyTrackId(any(), any()) } returns "abc"
        coEvery { spotifyClient.fetchTrackMetadata(any()) } returns Result.success(null)
        val result = resolver.resolve("https://hitstergame.com/de/aaaa0039/2")
        assertEquals(
            ResolveFailureReason.NOT_FOUND,
            (result as HitsterResolveResult.Failure).reason,
        )
    }
}
