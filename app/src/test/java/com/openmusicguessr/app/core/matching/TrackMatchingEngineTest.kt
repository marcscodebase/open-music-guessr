package com.openmusicguessr.app.core.matching

import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.database.CardTrackOverrideEntity
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.MusicSourceId
import com.openmusicguessr.app.core.source.api.PlaybackMedia
import com.openmusicguessr.app.core.source.api.SourceCapability
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatchingEngineTest {

    private val fakeId = MusicSourceId("fake")

    private class FakeOverrideDao(
        private val stored: CardTrackOverrideEntity? = null,
    ) : CardTrackOverrideDao {
        override suspend fun upsert(entry: CardTrackOverrideEntity) = Unit
        override suspend fun get(
            sku: String,
            cardNumber: String,
            sourceId: String,
        ): CardTrackOverrideEntity? = stored

        override suspend fun getForCard(sku: String, cardNumber: String) = emptyList<CardTrackOverrideEntity>()
        override suspend fun getBySku(sku: String) = emptyList<CardTrackOverrideEntity>()
        override suspend fun delete(sku: String, cardNumber: String, sourceId: String) = Unit
        override fun observeCount(): Flow<Int> = flowOf(0)
    }

    private class FakeMusicSource(
        private val tracks: List<SourceTrack>,
        private val failCombinedSearch: Boolean = false,
    ) : MusicSource {
        override val id = MusicSourceId("fake")
        override val displayNameRes: Int = 0
        override val capabilities: Set<SourceCapability> = emptySet()
        override val isConfigured: Flow<Boolean> = flowOf(true)
        override val status = kotlinx.coroutines.flow.MutableStateFlow(
            SourceStatus(SourceAvailability.ONLINE, trackCount = tracks.size),
        )

        override suspend fun testConnection(): ConnectionTestResult =
            ConnectionTestResult.Success("fake", tracks.size)

        override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> {
            if (failCombinedSearch && query.artist.isNotBlank()) return Result.success(emptyList())
            val tokens = TextNormalizer.normalize("${query.title} ${query.artist}")
                .split(' ')
                .filter { it.isNotBlank() }
            return Result.success(
                tracks.filter { track ->
                    val haystack = TextNormalizer.normalize("${track.title} ${track.artist}")
                    tokens.all { haystack.contains(it) }
                }.take(query.limit),
            )
        }

        override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
            Result.success(tracks.firstOrNull { it.trackId == trackId })

        override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
            Result.success(PlaybackMedia("file:///$trackId", isLocal = true))
    }

    private fun sourceTrack(title: String, artist: String, year: Int?, id: String = title) =
        SourceTrack(
            sourceId = fakeId,
            trackId = id,
            title = title,
            artist = artist,
            year = year,
            durationMs = 200_000,
        )

    private fun card(title: String, artist: String, year: Int?) = ResolvedHitsterCard(
        sku = "aaaa0039",
        cardNumber = "00003",
        title = title,
        artist = artist,
        year = year,
        resolutionSource = "BUNDLED_CSV",
    )

    private fun engine(override: CardTrackOverrideEntity? = null) =
        TrackMatchingEngine(FakeOverrideDao(stored = override))

    @Test
    fun `matches Prince against Prince and The Revolution`() = runTest {
        val source = FakeMusicSource(listOf(sourceTrack("Purple Rain", "Prince & The Revolution", 1984)))
        val match = engine().findBestMatch(card("Purple Rain", "Prince", 1984), source)
        assertEquals(MatchQuality.EXACT, match.quality)
        assertEquals("Purple Rain", match.matchedTrack?.title)
        assertTrue(match.score >= 0.85)
    }

    @Test
    fun `matches remastered title against clean title`() = runTest {
        val source = FakeMusicSource(listOf(sourceTrack("Machinehead", "Bush", 1994)))
        val match = engine().findBestMatch(card("Machinehead - Remastered", "Bush", 1994), source)
        assertEquals(MatchQuality.EXACT, match.quality)
    }

    @Test
    fun `matches AC DC slash variant`() = runTest {
        val source = FakeMusicSource(listOf(sourceTrack("Hells Bells", "AC/DC", 1980)))
        val match = engine().findBestMatch(card("Hells Bells", "AC DC", 1980), source)
        assertEquals(MatchQuality.EXACT, match.quality)
    }

    @Test
    fun `falls back to title-only search when combined search returns nothing`() = runTest {
        val source = FakeMusicSource(
            tracks = listOf(sourceTrack("Purple Rain", "Prince", 1984)),
            failCombinedSearch = true,
        )
        val match = engine().findBestMatch(card("Purple Rain", "Prince", 1984), source)
        assertEquals(MatchQuality.EXACT, match.quality)
    }

    @Test
    fun `penalizes live versions when query is not live`() = runTest {
        val studio = sourceTrack("Hells Bells", "AC/DC", 1980, id = "studio")
        val live = sourceTrack("Hells Bells - Live", "AC/DC", 1980, id = "live")
        val source = FakeMusicSource(listOf(studio, live))
        val match = engine().findBestMatch(card("Hells Bells", "AC/DC", 1980), source)
        assertEquals("studio", match.matchedTrack?.trackId)
        val liveScore = engine().score("Hells Bells", "AC/DC", 1980, live)
        val studioScore = engine().score("Hells Bells", "AC/DC", 1980, studio)
        assertTrue(studioScore > liveScore)
    }

    @Test
    fun `penalizes karaoke and tribute versions`() = runTest {
        val karaoke = sourceTrack("Hells Bells (Karaoke)", "AC/DC Tribute", 1980)
        val score = engine().score("Hells Bells", "AC/DC", 1980, karaoke)
        assertTrue(score < 0.62)
    }

    @Test
    fun `classifies fuzzy matches between thresholds`() {
        val engine = engine()
        assertEquals(MatchQuality.EXACT, engine.classify(0.85))
        assertEquals(MatchQuality.FUZZY, engine.classify(0.84))
        assertEquals(MatchQuality.FUZZY, engine.classify(0.62))
        assertEquals(MatchQuality.MISSING, engine.classify(0.61))
    }

    @Test
    fun `unknown year yields neutral year score`() {
        val engine = engine()
        val withYear = engine.score("Song", "Artist", 2000, sourceTrack("Song", "Artist", 2000))
        val unknown = engine.score("Song", "Artist", 2000, sourceTrack("Song", "Artist", null))
        assertTrue(unknown < withYear)
        assertTrue(unknown > 0.8)
    }

    @Test
    fun `manual override wins`() = runTest {
        val overrideTrack = sourceTrack("My Custom Upload", "Somebody", 1999, id = "override")
        val source = FakeMusicSource(listOf(overrideTrack))
        val match = engine(
            CardTrackOverrideEntity(
                sku = "aaaa0039",
                cardNumber = "00003",
                sourceId = "fake",
                trackId = "override",
                cachedTrackTitle = "My Custom Upload",
                cachedTrackArtist = "Somebody",
                cachedTrackYear = 1999,
                updatedAtEpochMs = 1L,
            ),
        ).findBestMatch(card("Purple Rain", "Prince", 1984), source)
        assertEquals(MatchQuality.MANUAL_OVERRIDE, match.quality)
        assertEquals("override", match.matchedTrack?.trackId)
        assertEquals(1.0, match.score, 0.0)
    }

    @Test
    fun `findCandidates ignores a saved override so it can be replaced`() = runTest {
        val normal = sourceTrack("Purple Rain", "Prince", 1984, id = "normal")
        val overrideTrack = sourceTrack("Custom Upload", "Somebody", 1999, id = "override")
        val source = FakeMusicSource(listOf(normal, overrideTrack))
        val overrideEntity = CardTrackOverrideEntity(
            sku = "aaaa0039",
            cardNumber = "00003",
            sourceId = "fake",
            trackId = "override",
            cachedTrackTitle = "Custom Upload",
            cachedTrackArtist = "Somebody",
            cachedTrackYear = 1999,
            updatedAtEpochMs = 1L,
        )
        val candidates = engine(overrideEntity).findCandidates(card("Purple Rain", "Prince", 1984), source)
        assertTrue(candidates.any { it.track.trackId == "normal" })
        assertTrue(candidates.none { it.track.trackId == "override" })
    }

    @Test
    fun `missing track reports candidates but no match`() = runTest {
        val source = FakeMusicSource(emptyList())
        val match = engine().findBestMatch(card("Nothing", "Nobody", 2020), source)
        assertEquals(MatchQuality.MISSING, match.quality)
        assertNull(match.matchedTrack)
    }

    @Test
    fun `year proximity scores decrease with distance`() {
        val engine = engine()
        val exact = engine.score("Song", "Artist", 2000, sourceTrack("Song", "Artist", 2000))
        val one = engine.score("Song", "Artist", 2000, sourceTrack("Song", "Artist", 2001))
        val five = engine.score("Song", "Artist", 2000, sourceTrack("Song", "Artist", 2005))
        val far = engine.score("Song", "Artist", 2000, sourceTrack("Song", "Artist", 2010))
        assertTrue(exact > one)
        assertTrue(one > five)
        assertTrue(five > far)
    }
}
