package com.openmusicguessr.app.core.source.offline

import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.database.OfflineDownloadEntity
import com.openmusicguessr.app.core.offline.OfflineAudioAvailability
import com.openmusicguessr.app.core.offline.OfflineAudioStore
import com.openmusicguessr.app.core.offline.OfflineTrackMetadata
import com.openmusicguessr.app.core.offline.StoredOfflineAudio
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class OfflineLibraryMusicSourceTest {

    private class FakeOfflineDao(initial: List<OfflineDownloadEntity>) : OfflineDownloadDao {
        val entries = initial.toMutableList()

        override suspend fun upsert(download: OfflineDownloadEntity) {
            entries.removeAll { it.sku == download.sku && it.cardNumber == download.cardNumber }
            entries += download
        }

        override fun observeAll(): Flow<List<OfflineDownloadEntity>> = flowOf(entries)

        override suspend fun getAll(): List<OfflineDownloadEntity> = entries.toList()

        override suspend fun getBySku(sku: String): List<OfflineDownloadEntity> =
            entries.filter { it.sku == sku }

        override suspend fun get(sku: String, cardNumber: String): OfflineDownloadEntity? =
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

    private class FakeAudioStore(
        var state: OfflineAudioAvailability = OfflineAudioAvailability.PRESENT,
        var recoveredUri: String? = null,
        var lookupFails: Boolean = false,
    ) : OfflineAudioStore {
        override suspend fun save(
            sourceFile: File,
            metadata: OfflineTrackMetadata,
            mimeType: String,
            fileExtensionHint: String?,
            replaceContentUri: String?,
            replaceRelativePath: String?,
            replaceDisplayName: String?,
        ): Result<StoredOfflineAudio> = Result.success(
            StoredOfflineAudio(
                contentUri = "content://media/audio/1",
                relativePath = "Music/Artist/Album/file.mp3",
                displayName = "file.mp3",
                sizeBytes = 1L,
            ),
        )

        override suspend fun delete(contentUri: String): Boolean = true

        override suspend fun availability(contentUri: String): OfflineAudioAvailability = state

        override suspend fun findExisting(
            relativePath: String,
            displayName: String,
        ): Result<String?> = if (lookupFails) {
            Result.failure(IllegalStateException("provider unavailable"))
        } else {
            Result.success(recoveredUri)
        }
    }

    private fun download(
        cardNumber: String = "00001",
        title: String = "Hells Bells",
        artist: String = "AC/DC",
    ) = OfflineDownloadEntity(
        sku = "aaaa0039",
        cardNumber = cardNumber,
        sourceId = "jellyfin",
        trackId = "jellyfin-track-$cardNumber",
        title = title,
        artist = artist,
        album = "Back in Black",
        year = 1980,
        quality = "MP3_320",
        contentUri = "content://media/audio/$cardNumber",
        relativePath = "Music/AC-DC/Back in Black/file.mp3",
        displayName = "file.mp3",
        sizeBytes = 4_000_000L,
        downloadedAtEpochMs = 1L,
    )

    @Test
    fun `searchTracks matches downloaded tracks by title and artist`() = runTest {
        val source = OfflineLibraryMusicSource(
            offlineDao = FakeOfflineDao(listOf(download())),
            audioStore = FakeAudioStore(),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = source.searchTracks(
            TrackSearchQuery(title = "Hells Bells", artist = "AC/DC"),
        ).getOrThrow()

        assertEquals(1, result.size)
        assertEquals("Hells Bells", result.single().title)
        assertEquals("AC/DC", result.single().artist)
        assertEquals("aaaa0039:00001", result.single().trackId)
    }

    @Test
    fun `getTrackForCard returns the exact downloaded binding`() = runTest {
        val source = OfflineLibraryMusicSource(
            offlineDao = FakeOfflineDao(listOf(download())),
            audioStore = FakeAudioStore(),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val track = source.getTrackForCard("aaaa0039", "00001").getOrThrow()

        assertEquals("Hells Bells", track?.title)
        assertEquals("aaaa0039:00001", track?.trackId)
        assertNull(source.getTrackForCard("aaaa0039", "00002").getOrThrow())
    }

    @Test
    fun `resolvePlaybackMedia returns the stored content uri`() = runTest {
        val source = OfflineLibraryMusicSource(
            offlineDao = FakeOfflineDao(listOf(download())),
            audioStore = FakeAudioStore(),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val media = source.resolvePlaybackMedia("aaaa0039:00001").getOrThrow()

        assertEquals("content://media/audio/00001", media.uri)
        assertTrue(media.isLocal)
    }

    @Test
    fun `missing file removes the stale index entry`() = runTest {
        val dao = FakeOfflineDao(listOf(download()))
        val source = OfflineLibraryMusicSource(
            offlineDao = dao,
            audioStore = FakeAudioStore(state = OfflineAudioAvailability.MISSING),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        assertNull(source.getTrackForCard("aaaa0039", "00001").getOrThrow())
        assertTrue(dao.entries.isEmpty())
        assertTrue(source.resolvePlaybackMedia("aaaa0039:00001").isFailure)
    }

    @Test
    fun `unknown provider state never deletes the index entry`() = runTest {
        val dao = FakeOfflineDao(listOf(download()))
        val source = OfflineLibraryMusicSource(
            offlineDao = dao,
            audioStore = FakeAudioStore(state = OfflineAudioAvailability.UNKNOWN),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        assertEquals("Hells Bells", source.getTrackForCard("aaaa0039", "00001").getOrThrow()?.title)
        assertEquals(1, dao.entries.size)
    }

    @Test
    fun `a provider failure during repair keeps the index entry`() = runTest {
        val dao = FakeOfflineDao(listOf(download()))
        val source = OfflineLibraryMusicSource(
            offlineDao = dao,
            audioStore = FakeAudioStore(
                state = OfflineAudioAvailability.MISSING,
                lookupFails = true,
            ),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        assertEquals("Hells Bells", source.getTrackForCard("aaaa0039", "00001").getOrThrow()?.title)
        assertEquals(1, dao.entries.size)
    }

    @Test
    fun `a changed media store uri is recovered by folder and file name`() = runTest {
        val dao = FakeOfflineDao(listOf(download()))
        val source = OfflineLibraryMusicSource(
            offlineDao = dao,
            audioStore = FakeAudioStore(
                state = OfflineAudioAvailability.MISSING,
                recoveredUri = "content://media/audio/recovered",
            ),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val track = source.getTrackForCard("aaaa0039", "00001").getOrThrow()
        assertEquals("Hells Bells", track?.title)
        assertEquals("content://media/audio/recovered", dao.entries.single().contentUri)
    }

    @Test
    fun `parseTrackId rejects malformed values`() {
        assertEquals("aaaa0039" to "00001", OfflineLibraryMusicSource.parseTrackId("aaaa0039:00001"))
        assertNull(OfflineLibraryMusicSource.parseTrackId("no-separator"))
        assertNull(OfflineLibraryMusicSource.parseTrackId(":00001"))
        assertNull(OfflineLibraryMusicSource.parseTrackId("aaaa0039:"))
        assertNull(OfflineLibraryMusicSource.parseTrackId(""))
    }
}
