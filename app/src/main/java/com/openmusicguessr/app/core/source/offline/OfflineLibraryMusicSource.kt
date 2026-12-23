package com.openmusicguessr.app.core.source.offline

import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.common.runCatchingCancellable
import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.database.OfflineDownloadEntity
import com.openmusicguessr.app.core.matching.TextNormalizer
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.offline.OfflineAudioAvailability
import com.openmusicguessr.app.core.offline.OfflineAudioStore
import com.openmusicguessr.app.core.offline.OfflinePaths
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.MusicSourceId
import com.openmusicguessr.app.core.source.api.PlaybackMedia
import com.openmusicguessr.app.core.source.api.SourceCapability
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays the tracks that were saved to `/Music` by [com.openmusicguessr.app.core.offline.OfflineDownloadManager].
 * The Room index maps each Hitster card to its MediaStore entry, so cards resolve exactly even
 * when Jellyfin is unreachable. Every lookup is validated against MediaStore; a changed URI is
 * repaired by folder/file name, and only a definitive "file gone" removes the mapping. Audio files
 * that exist in `/Music` without an index entry remain playable through the Local source.
 * No storage permission is needed for entries the app wrote itself.
 */
@Singleton
class OfflineLibraryMusicSource @Inject constructor(
    private val offlineDao: OfflineDownloadDao,
    private val audioStore: OfflineAudioStore,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : MusicSource {

    override val id = MusicSourceId(ID)
    override val displayNameRes: Int = R.string.source_offline
    override val capabilities: Set<SourceCapability> =
        setOf(SourceCapability.SUPPORTS_OFFLINE_PLAYBACK)

    private val _status = MutableStateFlow(SourceStatus())
    override val status: StateFlow<SourceStatus> = _status.asStateFlow()

    override val isConfigured: Flow<Boolean> = offlineDao.observeCount()
        .map { it > 0 }
        .distinctUntilChanged()

    override suspend fun testConnection(): ConnectionTestResult = withContext(ioDispatcher) {
        val entries = pruneMissing()
        _status.value = SourceStatus(
            availability = if (entries.isEmpty()) {
                SourceAvailability.NOT_CONFIGURED
            } else {
                SourceAvailability.ONLINE
            },
            trackCount = entries.size,
        )
        if (entries.isEmpty()) {
            ConnectionTestResult.Failure("No offline downloads")
        } else {
            ConnectionTestResult.Success("Offline library", entries.size)
        }
    }

    override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
        withContext(ioDispatcher) {
            runCatchingCancellable {
                val queryText = TextNormalizer.normalize("${query.title} ${query.artist}")
                val tokens = queryText.split(' ').filter { it.isNotBlank() }
                if (tokens.isEmpty()) return@runCatchingCancellable emptyList()
                offlineDao.getAll()
                    .asSequence()
                    .map { entry ->
                        val haystack = TextNormalizer.normalize(
                            "${entry.title} ${entry.artist} ${entry.album.orEmpty()}",
                        )
                        var matches = 0
                        for (token in tokens) if (haystack.contains(token)) matches++
                        entry to matches
                    }
                    .filter { it.second > 0 }
                    .sortedWith(
                        compareByDescending<Pair<OfflineDownloadEntity, Int>> { it.second }
                            .thenBy { it.first.title },
                    )
                    .take(query.limit)
                    .map { (entry, _) -> entry.toTrack() }
                    .toList()
            }
        }

    override suspend fun getTrackById(trackId: String): Result<SourceTrack?> =
        withContext(ioDispatcher) {
            runCatchingCancellable {
                val (sku, cardNumber) = parseTrackId(trackId) ?: return@runCatchingCancellable null
                val entry = offlineDao.get(sku, cardNumber) ?: return@runCatchingCancellable null
                playableEntry(entry)?.toTrack()
            }
        }

    override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
        withContext(ioDispatcher) {
            runCatchingCancellable {
                val (sku, cardNumber) = parseTrackId(trackId)
                    ?: error("Invalid offline track id")
                val entry = offlineDao.get(sku, cardNumber)
                    ?: error("Track is not downloaded")
                val playable = playableEntry(entry) ?: error("Downloaded file is missing")
                PlaybackMedia(
                    uri = playable.contentUri,
                    mimeTypeHint = OfflinePaths.mimeTypeForExtension(
                        playable.displayName.substringAfterLast('.', ""),
                    ),
                    isLocal = true,
                )
            }
        }

    override suspend fun getTrackForCard(sku: String, cardNumber: String): Result<SourceTrack?> =
        withContext(ioDispatcher) {
            runCatchingCancellable {
                val entry = offlineDao.get(sku, cardNumber) ?: return@runCatchingCancellable null
                playableEntry(entry)?.toTrack()
            }
        }

    /**
     * Removes index rows whose MediaStore file is definitively gone. A provider error keeps the
     * row; a changed MediaStore URI is repaired by looking the file up by folder/name.
     */
    suspend fun pruneMissing(): List<OfflineDownloadEntity> = withContext(ioDispatcher) {
        offlineDao.getAll().mapNotNull { entry -> playableEntry(entry) }
    }

    private suspend fun playableEntry(entry: OfflineDownloadEntity): OfflineDownloadEntity? =
        when (audioStore.availability(entry.contentUri)) {
            OfflineAudioAvailability.PRESENT -> entry
            OfflineAudioAvailability.UNKNOWN -> entry
            OfflineAudioAvailability.MISSING -> {
                val lookup = audioStore.findExisting(entry.relativePath, entry.displayName)
                // A provider failure during repair is not proof that the file is gone.
                if (lookup.isFailure) return entry
                val recovered = lookup.getOrNull()
                if (recovered != null) {
                    val updated = entry.copy(contentUri = recovered)
                    offlineDao.upsert(updated)
                    updated
                } else {
                    // A download may have replaced this row while pruneMissing() had a stale
                    // snapshot; never delete a fresher mapping.
                    val latest = offlineDao.get(entry.sku, entry.cardNumber) ?: return null
                    if (latest.contentUri != entry.contentUri) return latest
                    offlineDao.delete(entry.sku, entry.cardNumber)
                    null
                }
            }
        }

    private fun OfflineDownloadEntity.toTrack() = SourceTrack(
        sourceId = this@OfflineLibraryMusicSource.id,
        trackId = trackId(sku, cardNumber),
        title = title,
        artist = artist,
        album = album,
        year = year,
        durationMs = null,
        artworkUrl = null,
    )

    companion object {
        const val ID = "offline"

        fun trackId(sku: String, cardNumber: String): String = "$sku:$cardNumber"

        fun parseTrackId(trackId: String): Pair<String, String>? {
            val separator = trackId.indexOf(':')
            if (separator <= 0 || separator == trackId.lastIndex) return null
            val sku = trackId.substring(0, separator)
            val cardNumber = trackId.substring(separator + 1)
            if (sku.isBlank() || cardNumber.isBlank()) return null
            return sku to cardNumber
        }
    }
}
