package com.openmusicguessr.app.core.offline

import android.content.Context
import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.database.CardTrackOverrideEntity
import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.database.OfflineDownloadEntity
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.matching.TrackMatchingEngine
import com.openmusicguessr.app.core.model.EditionInfo
import com.openmusicguessr.app.core.model.HitsterCard
import com.openmusicguessr.app.core.model.OfflineDownloadQuality
import com.openmusicguessr.app.core.model.ResolutionSource
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.model.UserPreferences
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.DownloadableMedia
import com.openmusicguessr.app.core.source.api.DownloadableMusicSource
import com.openmusicguessr.app.core.source.api.MusicSourceId
import com.openmusicguessr.app.core.source.api.PlaybackMedia
import com.openmusicguessr.app.core.source.api.SourceCapability
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineDownloadManagerTest {

    private val server = MockWebServer()

    @After
    fun tearDown() {
        server.shutdown()
    }

    private class FakeDownloadSource(
        private val track: SourceTrack,
        private val mimeTypeHint: String? = "audio/mpeg",
        private val fileExtensionHint: String? = "mp3",
        private val suspendForever: Boolean = false,
    ) : DownloadableMusicSource {
        override val id = MusicSourceId("jellyfin")
        override val displayNameRes: Int = 0
        override val capabilities: Set<SourceCapability> =
            setOf(SourceCapability.SUPPORTS_OFFLINE_DOWNLOAD)
        override val isConfigured: Flow<Boolean> = flowOf(true)
        override val status = MutableStateFlow(SourceStatus(trackCount = 1))
        var downloadCalls = 0

        override suspend fun testConnection(): ConnectionTestResult =
            ConnectionTestResult.Success("fake", 1)

        override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
            Result.success(listOf(track))

        override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
            Result.success(track.takeIf { it.trackId == trackId })

        override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
            Result.success(PlaybackMedia("https://example.invalid/$trackId"))

        override suspend fun resolveDownloadMedia(
            trackId: String,
            quality: OfflineDownloadQuality,
            formatHint: String?,
        ): Result<DownloadableMedia> {
            if (suspendForever) kotlinx.coroutines.awaitCancellation()
            downloadCalls++
            return Result.success(
                DownloadableMedia(
                    uri = "http://127.0.0.1:${serverPort}/Audio/$trackId/universal",
                    mimeTypeHint = mimeTypeHint,
                    fileExtensionHint = fileExtensionHint,
                ),
            )
        }

        var serverPort: Int = 0
    }

    private class FakeAudioStore : OfflineAudioStore {
        val saved = mutableListOf<OfflineTrackMetadata>()
        val savedMimeTypes = mutableListOf<String>()
        val savedExtensionHints = mutableListOf<String?>()
        val deleted = mutableListOf<String>()
        val events = mutableListOf<String>()
        var availabilityState = OfflineAudioAvailability.PRESENT
        var recoveredUri: String? = null
        var failSave = false
        var failDelete = false
        var saveGate: CompletableDeferred<Unit>? = null

        override suspend fun save(
            sourceFile: File,
            metadata: OfflineTrackMetadata,
            mimeType: String,
            fileExtensionHint: String?,
            replaceContentUri: String?,
            replaceRelativePath: String?,
            replaceDisplayName: String?,
        ): Result<StoredOfflineAudio> {
            saveGate?.let { gate ->
                withContext(NonCancellable) { gate.await() }
            }
            if (failSave) return Result.failure(IllegalStateException("disk full"))
            events += "save"
            if (replaceContentUri != null) {
                events += "delete:$replaceContentUri"
                deleted += replaceContentUri
            }
            saved += metadata
            savedMimeTypes += mimeType
            savedExtensionHints += fileExtensionHint
            return Result.success(
                StoredOfflineAudio(
                    contentUri = "content://media/audio/${saved.size}",
                    relativePath = "Music/AC-DC/Back in Black/file.mp3",
                    displayName = "file.mp3",
                    sizeBytes = sourceFile.length(),
                ),
            )
        }

        override suspend fun delete(contentUri: String): Boolean {
            events += "delete:$contentUri"
            deleted += contentUri
            return !failDelete
        }

        override suspend fun availability(contentUri: String): OfflineAudioAvailability =
            availabilityState

        override suspend fun findExisting(
            relativePath: String,
            displayName: String,
        ): Result<String?> = Result.success(recoveredUri)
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

    private class InMemoryDownloadDao(
        initial: List<OfflineDownloadEntity> = emptyList(),
    ) : OfflineDownloadDao {
        val entries = initial.toMutableList()

        override suspend fun upsert(download: OfflineDownloadEntity) {
            entries.removeAll { it.sku == download.sku && it.cardNumber == download.cardNumber }
            entries += download
        }

        override fun observeAll(): Flow<List<OfflineDownloadEntity>> = flowOf(entries)
        override suspend fun getAll() = entries.toList()
        override suspend fun getBySku(sku: String) = entries.filter { it.sku == sku }
        override suspend fun get(sku: String, cardNumber: String) =
            entries.firstOrNull { it.sku == sku && it.cardNumber == cardNumber }

        override suspend fun delete(sku: String, cardNumber: String) {
            entries.removeAll { it.sku == sku && it.cardNumber == cardNumber }
        }

        override suspend fun deleteBySku(sku: String) {
            entries.removeAll { it.sku == sku }
        }

        override suspend fun deleteAll() = entries.clear()
        override fun observeCount(): Flow<Int> = flowOf(entries.size)

        override suspend fun existsByContentUri(contentUri: String): Boolean =
            entries.any { it.contentUri == contentUri }
    }

    private val card = HitsterCard(
        sku = "aaaa0039",
        cardNumber = "00001",
        title = "Hells Bells",
        artist = "AC/DC",
        year = 1980,
        resolutionSource = ResolutionSource.BUNDLED_CSV,
    )

    private val track = SourceTrack(
        sourceId = MusicSourceId("jellyfin"),
        trackId = "track-1",
        title = "Hells Bells",
        artist = "AC/DC",
        album = "Back in Black",
        year = 1980,
    )

    @Test
    fun `downloads every matched card and stores its quality`() = runTest {
        server.enqueue(MockResponse().setBody("audio-bytes").setHeader("Content-Type", "audio/mpeg"))
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val dao = InMemoryDownloadDao()
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        coEvery { dataset.getEditions() } returns listOf(
            EditionInfo("aaaa0039", "Hitster Rock", "de", 1),
        )
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track).apply { serverPort = server.port }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.MP3_320,
        )
        testScheduler.advanceUntilIdle()

        assertEquals(1, source.downloadCalls)
        assertEquals(1, dao.entries.size)
        assertEquals("MP3_320", dao.entries.single().quality)
        assertEquals("00001", dao.entries.single().cardNumber)
        assertEquals("Hells Bells", audioStore.saved.single().title)
        assertTrue(manager.state.value.progress?.isFinished == true)
        assertTrue(manager.state.value.error == null)
    }

    @Test
    fun `re-download replaces the previous file and quality`() = runTest {
        server.enqueue(MockResponse().setBody("audio-bytes").setHeader("Content-Type", "audio/mpeg"))
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val old = OfflineDownloadEntity(
            sku = "aaaa0039",
            cardNumber = "00001",
            sourceId = "jellyfin",
            trackId = "track-1",
            title = "Hells Bells",
            artist = "AC/DC",
            quality = "MP3_128",
            contentUri = "content://media/audio/old",
            relativePath = "Music/AC-DC/Back in Black/old.mp3",
            displayName = "old.mp3",
            sizeBytes = 10L,
            downloadedAtEpochMs = 1L,
        )
        val dao = InMemoryDownloadDao(listOf(old))
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        coEvery { dataset.getEditions() } returns listOf(
            EditionInfo("aaaa0039", "Hitster Rock", "de", 1),
        )
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track).apply { serverPort = server.port }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startRedownloadAll(OfflineDownloadQuality.MP3_320)
        testScheduler.advanceUntilIdle()

        assertEquals(1, dao.entries.size)
        assertEquals("MP3_320", dao.entries.single().quality)
        assertTrue(audioStore.deleted.contains("content://media/audio/old"))
        // The store writes the new entry before removing the old one; the temporary name avoids
        // MediaStore's "(1)" suffix and the old copy is only deleted after publication.
        val saveIndex = audioStore.events.indexOf("save")
        val deleteIndex = audioStore.events.indexOf("delete:content://media/audio/old")
        assertTrue(saveIndex >= 0)
        assertTrue(deleteIndex > saveIndex)
        coVerify { preferences.setOfflineDownloadQuality(OfflineDownloadQuality.MP3_320) }
    }

    @Test
    fun `an empty response is counted as failed and never indexed`() = runTest {
        server.enqueue(
            MockResponse()
                .setBody("")
                .setHeader("Content-Type", "audio/mpeg"),
        )
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val dao = InMemoryDownloadDao()
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track).apply { serverPort = server.port }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.MP3_320,
        )
        testScheduler.advanceUntilIdle()

        assertTrue(dao.entries.isEmpty())
        assertEquals(1, manager.state.value.progress?.failed)
        assertTrue(audioStore.saved.isEmpty())
    }

    @Test
    fun `an html error page is rejected instead of being stored as audio`() = runTest {
        server.enqueue(
            MockResponse()
                .setBody("<html>Please sign in</html>")
                .setHeader("Content-Type", "text/html; charset=utf-8"),
        )
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val dao = InMemoryDownloadDao()
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.ORIGINAL,
        )
        val source = FakeDownloadSource(track).apply {
            serverPort = server.port
        }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.MP3_320,
        )
        testScheduler.advanceUntilIdle()

        assertTrue(dao.entries.isEmpty())
        assertEquals(1, manager.state.value.progress?.failed)
    }

    @Test
    fun `cancel does not index or count a failed track`() = runTest {
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val dao = InMemoryDownloadDao()
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track, suspendForever = true)
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.MP3_320,
        )
        testScheduler.runCurrent()
        manager.cancel()
        testScheduler.advanceUntilIdle()

        assertNull(manager.state.value.progress)
        assertTrue(dao.entries.isEmpty())
        assertTrue(audioStore.saved.isEmpty())
    }

    @Test
    fun `a failed replacement keeps the previous download`() = runTest {
        server.enqueue(MockResponse().setBody("audio-bytes").setHeader("Content-Type", "audio/mpeg"))
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val old = OfflineDownloadEntity(
            sku = "aaaa0039",
            cardNumber = "00001",
            sourceId = "jellyfin",
            trackId = "track-1",
            title = "Hells Bells",
            artist = "AC/DC",
            quality = "MP3_128",
            contentUri = "content://media/audio/old",
            relativePath = "Music/AC-DC/Back in Black/old.mp3",
            displayName = "old.mp3",
            sizeBytes = 10L,
            downloadedAtEpochMs = 1L,
        )
        val dao = InMemoryDownloadDao(listOf(old))
        val audioStore = FakeAudioStore().apply { failSave = true }
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        coEvery { dataset.getEditions() } returns listOf(
            EditionInfo("aaaa0039", "Hitster Rock", "de", 1),
        )
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track).apply { serverPort = server.port }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startRedownloadAll(OfflineDownloadQuality.MP3_320)
        testScheduler.advanceUntilIdle()

        assertEquals(1, dao.entries.size)
        assertEquals("content://media/audio/old", dao.entries.single().contentUri)
        assertEquals("MP3_128", dao.entries.single().quality)
        assertEquals(1, manager.state.value.progress?.failed)
        assertTrue(audioStore.deleted.isEmpty())
    }

    @Test
    fun `original download sniffs flac from magic bytes when the server is generic`() = runTest {
        server.enqueue(
            MockResponse()
                .setBody("fLaC" + "0".repeat(128))
                .setHeader("Content-Type", "application/octet-stream"),
        )
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val dao = InMemoryDownloadDao()
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.ORIGINAL,
        )
        val source = FakeDownloadSource(
            track,
            mimeTypeHint = null,
            fileExtensionHint = null,
        ).apply { serverPort = server.port }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.ORIGINAL,
        )
        testScheduler.advanceUntilIdle()

        assertEquals(1, dao.entries.size)
        assertEquals("flac", audioStore.savedExtensionHints.single())
        assertEquals("audio/flac", audioStore.savedMimeTypes.single())
    }

    @Test
    fun `deleteAll keeps rows whose files cannot be removed`() = runTest {
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val old = OfflineDownloadEntity(
            sku = "aaaa0039",
            cardNumber = "00001",
            sourceId = "jellyfin",
            trackId = "track-1",
            title = "Hells Bells",
            artist = "AC/DC",
            quality = "MP3_320",
            contentUri = "content://media/audio/old",
            relativePath = "Music/AC-DC/Back in Black/old.mp3",
            displayName = "old.mp3",
            sizeBytes = 10L,
            downloadedAtEpochMs = 1L,
        )
        val dao = InMemoryDownloadDao(listOf(old))
        val audioStore = FakeAudioStore().apply { failDelete = true }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = mockk(relaxed = true),
            sourceRegistry = MusicSourceRegistry(emptySet()),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = mockk(relaxed = true),
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.deleteAll()
        assertEquals(1, dao.entries.size)

        audioStore.failDelete = false
        manager.deleteEdition("aaaa0039")
        assertTrue(dao.entries.isEmpty())
    }

    @Test
    fun `a second start reports already running and keeps progress`() = runTest {
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val dao = InMemoryDownloadDao()
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track, suspendForever = true)
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.MP3_320,
        )
        testScheduler.runCurrent()
        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.MP3_320,
        )

        assertEquals(OfflineDownloadError.ALREADY_RUNNING, manager.state.value.error)
        assertTrue(manager.state.value.progress?.running == true)
        manager.cancel()
    }

    @Test
    fun `a late save completion after cancel does not resurrect progress`() = runTest {
        server.enqueue(MockResponse().setBody("audio-bytes").setHeader("Content-Type", "audio/mpeg"))
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val dao = InMemoryDownloadDao()
        val audioStore = FakeAudioStore().apply { saveGate = CompletableDeferred() }
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track).apply { serverPort = server.port }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startEditionDownload(
            "aaaa0039",
            "Hitster Rock",
            OfflineDownloadQuality.MP3_320,
        )
        testScheduler.runCurrent()
        manager.cancel()
        audioStore.saveGate?.complete(Unit)
        testScheduler.advanceUntilIdle()

        assertNull(manager.state.value.progress)
    }

    @Test
    fun `redownload all only forces stale qualities`() = runTest {
        server.enqueue(MockResponse().setBody("audio-bytes").setHeader("Content-Type", "audio/mpeg"))
        server.start()
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val fresh = OfflineDownloadEntity(
            sku = "aaaa0039",
            cardNumber = "00001",
            sourceId = "jellyfin",
            trackId = "track-1",
            title = "Hells Bells",
            artist = "AC/DC",
            quality = "MP3_320",
            contentUri = "content://media/audio/fresh",
            relativePath = "Music/AC-DC/Back in Black/fresh.mp3",
            displayName = "fresh.mp3",
            sizeBytes = 10L,
            downloadedAtEpochMs = 1L,
        )
        val dao = InMemoryDownloadDao(listOf(fresh))
        val audioStore = FakeAudioStore()
        val dataset = mockk<HitsterDatasetRepository>()
        coEvery { dataset.getCards("aaaa0039") } returns listOf(card)
        coEvery { dataset.getEditions() } returns listOf(
            EditionInfo("aaaa0039", "Hitster Rock", "de", 1),
        )
        val preferences = mockk<UserPreferencesStore>(relaxed = true)
        coEvery { preferences.current() } returns UserPreferences(
            offlineDownloadQuality = OfflineDownloadQuality.MP3_320,
        )
        val source = FakeDownloadSource(track).apply { serverPort = server.port }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = dataset,
            sourceRegistry = MusicSourceRegistry(setOf(source)),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = preferences,
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.startRedownloadAll(OfflineDownloadQuality.MP3_320)
        testScheduler.advanceUntilIdle()

        assertEquals(0, source.downloadCalls)
        assertTrue(audioStore.saved.isEmpty())
        assertEquals("content://media/audio/fresh", dao.entries.single().contentUri)
    }

    @Test
    fun `deleteAll removes files and index rows`() = runTest {
        val cacheDir = Files.createTempDirectory("omg-download-test").toFile()
        val context = mockk<Context>()
        every { context.cacheDir } returns cacheDir
        val old = OfflineDownloadEntity(
            sku = "aaaa0039",
            cardNumber = "00001",
            sourceId = "jellyfin",
            trackId = "track-1",
            title = "Hells Bells",
            artist = "AC/DC",
            quality = "MP3_320",
            contentUri = "content://media/audio/old",
            relativePath = "Music/AC-DC/Back in Black/old.mp3",
            displayName = "old.mp3",
            sizeBytes = 10L,
            downloadedAtEpochMs = 1L,
        )
        val dao = InMemoryDownloadDao(listOf(old))
        val audioStore = FakeAudioStore()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = OfflineDownloadManager(
            context = context,
            offlineDao = dao,
            datasetRepository = mockk(relaxed = true),
            sourceRegistry = MusicSourceRegistry(emptySet()),
            matchingEngine = TrackMatchingEngine(FakeOverrideDao()),
            audioStore = audioStore,
            userPreferencesStore = mockk(relaxed = true),
            client = OkHttpClient(),
            appScope = CoroutineScope(dispatcher),
            ioDispatcher = dispatcher,
        )

        manager.deleteAll()

        assertTrue(dao.entries.isEmpty())
        assertTrue(audioStore.deleted.contains("content://media/audio/old"))
    }
}
