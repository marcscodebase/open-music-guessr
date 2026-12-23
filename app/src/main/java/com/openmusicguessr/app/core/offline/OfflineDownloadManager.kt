package com.openmusicguessr.app.core.offline

import android.content.Context
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.ApplicationScope
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.common.runCatchingCancellable
import com.openmusicguessr.app.core.database.OfflineDownloadDao
import com.openmusicguessr.app.core.database.OfflineDownloadEntity
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.hitster.HitsterDatasetRepository
import com.openmusicguessr.app.core.matching.TrackMatchingEngine
import com.openmusicguessr.app.core.model.HitsterCard
import com.openmusicguessr.app.core.model.MatchQuality
import com.openmusicguessr.app.core.model.OfflineDownloadQuality
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.source.MusicSourceRegistry
import com.openmusicguessr.app.core.source.api.DownloadableMusicSource
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
import com.openmusicguessr.app.di.MediaServerClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

enum class OfflineDownloadError {
    JELLYFIN_NOT_CONFIGURED,
    NO_CARDS,
    DOWNLOAD_FAILED,
    ALREADY_RUNNING,
}

data class OfflineDownloadProgress(
    val sku: String? = null,
    val editionName: String? = null,
    val completed: Int = 0,
    val total: Int = 0,
    val missing: Int = 0,
    val failed: Int = 0,
    val running: Boolean = false,
) {
    val isFinished: Boolean
        get() = !running && total > 0 && completed >= total
}

data class OfflineDownloadState(
    val progress: OfflineDownloadProgress? = null,
    val error: OfflineDownloadError? = null,
    internal val runId: Long = 0L,
)

/**
 * Saves all tracks of a Hitster edition from Jellyfin to the device. Matching reuses the normal
 * [TrackMatchingEngine], so saved files are exactly the tracks the game would have streamed.
 * Existing downloads are replaced when the configured quality changes.
 *
 * Network failures leave the previous copy untouched. A replacement writes a temporary MediaStore
 * entry first, then removes the old file and renames the new one, so a failed write leaves the
 * previous copy intact.
 */
@Singleton
class OfflineDownloadManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val offlineDao: OfflineDownloadDao,
    private val datasetRepository: HitsterDatasetRepository,
    private val sourceRegistry: MusicSourceRegistry,
    private val matchingEngine: TrackMatchingEngine,
    private val audioStore: OfflineAudioStore,
    private val userPreferencesStore: UserPreferencesStore,
    @param:MediaServerClient private val client: OkHttpClient,
    @param:ApplicationScope private val appScope: CoroutineScope,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) {

    private val operationLock = Mutex()
    private val _state = MutableStateFlow(OfflineDownloadState())
    val state: StateFlow<OfflineDownloadState> = _state.asStateFlow()

    private var job: Job? = null

    @Volatile
    private var activeCall: okhttp3.Call? = null

    @Volatile
    private var activeRunId = 0L

    private data class Target(val sku: String, val editionName: String?)

    fun startEditionDownload(
        sku: String,
        editionName: String?,
        quality: OfflineDownloadQuality,
        force: Boolean = false,
    ) {
        launch { runId ->
            downloadTargets(
                targets = listOf(Target(sku, editionName)),
                quality = quality,
                force = force,
                runId = runId,
            )
        }
    }

    /**
     * Replaces every existing download with the newly selected quality. Files that fail to
     * download are simply left as they were, so a flaky connection never empties the library.
     */
    fun startRedownloadAll(quality: OfflineDownloadQuality) {
        launch { runId ->
            userPreferencesStore.setOfflineDownloadQuality(quality)
            val downloads = offlineDao.getAll()
            if (downloads.isEmpty()) {
                publish(runId) { it.copy(error = OfflineDownloadError.NO_CARDS) }
                return@launch
            }
            val names = try {
                datasetRepository.getEditions()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                emptyList()
            }.associate { it.sku to it.name }
            val targets = downloads.map { it.sku }.distinct().map { Target(it, names[it]) }
            // Reuse entries that already have the requested quality; only stale ones (or entries
            // with a missing file) are downloaded again.
            downloadTargets(targets, quality, force = false, runId = runId)
        }
    }

    @Synchronized
    fun cancel() {
        activeRunId++
        activeCall?.cancel()
        activeCall = null
        job?.cancel()
        job = null
        _state.update { OfflineDownloadState() }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    suspend fun deleteEdition(sku: String) = withContext(ioDispatcher) {
        operationLock.withLock {
            offlineDao.getBySku(sku).forEach { entry ->
                if (runCatchingCancellable {
                        audioStore.delete(entry.contentUri)
                    }.getOrDefault(false)
                ) {
                    offlineDao.delete(entry.sku, entry.cardNumber)
                }
            }
        }
    }

    suspend fun deleteAll() = withContext(ioDispatcher) {
        operationLock.withLock {
            offlineDao.getAll().forEach { entry ->
                if (runCatchingCancellable {
                        audioStore.delete(entry.contentUri)
                    }.getOrDefault(false)
                ) {
                    offlineDao.delete(entry.sku, entry.cardNumber)
                }
            }
        }
    }

    @Synchronized
    private fun launch(block: suspend (Long) -> Unit) {
        if (job?.isActive == true) {
            _state.update { it.copy(error = OfflineDownloadError.ALREADY_RUNNING) }
            return
        }
        val runId = activeRunId + 1
        activeRunId = runId
        _state.value = OfflineDownloadState(runId = runId)
        job = appScope.launch(ioDispatcher) {
            try {
                operationLock.withLock { block(runId) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                publish(runId) { current ->
                    current.copy(
                        error = OfflineDownloadError.DOWNLOAD_FAILED,
                        progress = current.progress?.copy(running = false),
                    )
                }
            }
        }
    }

    /** Applies a state change only while the job that produced it is still the active run. */
    private fun publish(
        runId: Long,
        transform: (OfflineDownloadState) -> OfflineDownloadState,
    ) {
        _state.update { current ->
            if (current.runId == runId) transform(current) else current
        }
    }

    private suspend fun downloadTargets(
        targets: List<Target>,
        quality: OfflineDownloadQuality,
        force: Boolean,
        runId: Long,
    ) {
        val source = sourceRegistry.get(JellyfinMusicSource.ID) as? DownloadableMusicSource
        if (source == null || !source.isConfigured.first()) {
            publish(runId) { it.copy(error = OfflineDownloadError.JELLYFIN_NOT_CONFIGURED) }
            return
        }

        val editions = targets.mapNotNull { target ->
            val cards = try {
                datasetRepository.getCards(target.sku)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                coroutineContext.ensureActive()
                emptyList()
            }
            if (cards.isEmpty()) null else target to cards
        }
        if (editions.isEmpty()) {
            publish(runId) { it.copy(error = OfflineDownloadError.NO_CARDS) }
            return
        }

        val total = editions.sumOf { (_, cards) -> cards.size }
        var completed = 0
        var missing = 0
        var failed = 0
        val first = editions.first().first
        publish(runId) {
            it.copy(
                progress = OfflineDownloadProgress(
                    sku = first.sku,
                    editionName = first.editionName,
                    completed = 0,
                    total = total,
                    running = true,
                ),
            )
        }

        for ((target, cards) in editions) {
            for (card in cards) {
                coroutineContext.ensureActive()
                publish(runId) { current ->
                    current.copy(
                        progress = current.progress?.copy(
                            sku = target.sku,
                            editionName = target.editionName,
                        ),
                    )
                }
                val existing = offlineDao.get(card.sku, card.cardNumber)
                val reusable = !force &&
                    existing != null &&
                    existing.quality == quality.name &&
                    audioStore.availability(existing.contentUri) == OfflineAudioAvailability.PRESENT
                if (!reusable) {
                    val track = try {
                        matchingEngine.findBestMatch(card.toResolvedCard(), source)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Throwable) {
                        coroutineContext.ensureActive()
                        null
                    }
                    val matchedTrack = track?.matchedTrack
                    if (track == null || matchedTrack == null || track.quality == MatchQuality.MISSING) {
                        missing++
                    } else {
                        try {
                            downloadTrack(source, card, matchedTrack, quality, existing)
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (_: Throwable) {
                            coroutineContext.ensureActive()
                            failed++
                        }
                    }
                }
                coroutineContext.ensureActive()
                completed++
                publish(runId) { current ->
                    current.copy(
                        progress = current.progress?.copy(
                            completed = completed,
                            missing = missing,
                            failed = failed,
                        ),
                    )
                }
            }
        }

        publish(runId) { current ->
            current.copy(progress = current.progress?.copy(running = false))
        }
    }

    private suspend fun downloadTrack(
        source: DownloadableMusicSource,
        card: HitsterCard,
        track: SourceTrack,
        quality: OfflineDownloadQuality,
        existing: OfflineDownloadEntity?,
    ) = withContext(ioDispatcher) {
        val media = source.resolveDownloadMedia(track.trackId, quality, track.formatHint).getOrThrow()
        val request = Request.Builder()
            .url(media.uri)
            .apply { media.headers.forEach { (name, value) -> header(name, value) } }
            .get()
            .build()
        val tempFile = File.createTempFile("omg-offline-", ".part", context.cacheDir)
        try {
            var extensionHint: String? = null
            val call = client.newCall(request)
            activeCall = call
            coroutineContext.ensureActive()
            val mimeType = try {
                call.execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    val body = response.body ?: error("Empty download response")
                    val responseContentType = body.contentType()?.toString()
                    if (responseContentType != null &&
                        !OfflinePaths.isLikelyAudioContentType(responseContentType)
                    ) {
                        error("Unexpected download content type")
                    }
                    val contentType = media.mimeTypeHint ?: responseContentType
                    if (!OfflinePaths.isLikelyAudioContentType(contentType)) {
                        error("Unexpected download content type")
                    }
                    if (body.contentLength() == 0L) error("Empty download response")
                    extensionHint = OfflinePaths.extensionForContainer(media.fileExtensionHint)
                        ?: OfflinePaths.extensionFromContentDisposition(
                            response.header("Content-Disposition"),
                        )
                    body.byteStream().use { input ->
                        tempFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (extensionHint == null) {
                        extensionHint = OfflinePaths.detectExtensionFromFile(tempFile)
                    }
                    if (extensionHint != null) {
                        OfflinePaths.mimeTypeForExtension(extensionHint)
                    } else {
                        OfflinePaths.normalizeMimeType(contentType)
                    }
                }
            } finally {
                if (activeCall === call) activeCall = null
            }
            if (tempFile.length() <= 0L) error("Empty download response")

            val stored = audioStore.save(
                sourceFile = tempFile,
                metadata = OfflineTrackMetadata(
                    title = track.title,
                    artist = track.artist,
                    albumArtist = track.albumArtist,
                    album = track.album,
                    year = track.year ?: card.year,
                ),
                mimeType = mimeType,
                fileExtensionHint = extensionHint,
                // The store writes a temporary entry, then deletes the old file and renames the
                // new one. A failure therefore leaves the previous copy intact.
                replaceContentUri = existing?.contentUri,
                replaceRelativePath = existing?.relativePath,
                replaceDisplayName = existing?.displayName,
            ).getOrThrow()
            withContext(NonCancellable) {
                val entity = OfflineDownloadEntity(
                    sku = card.sku,
                    cardNumber = card.cardNumber,
                    sourceId = JellyfinMusicSource.ID,
                    trackId = track.trackId,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    year = track.year ?: card.year,
                    quality = quality.name,
                    contentUri = stored.contentUri,
                    relativePath = stored.relativePath,
                    displayName = stored.displayName,
                    sizeBytes = stored.sizeBytes,
                    downloadedAtEpochMs = System.currentTimeMillis(),
                )
                try {
                    offlineDao.upsert(entity)
                } catch (error: Throwable) {
                    // The file is already published in /Music. Retry with the store's current URI
                    // so a transient database hiccup does not lose the fresh copy.
                    val repaired = runCatchingCancellable {
                        audioStore.findExisting(stored.relativePath, stored.displayName).getOrNull()
                    }.getOrNull() ?: throw error
                    offlineDao.upsert(entity.copy(contentUri = repaired))
                }
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun HitsterCard.toResolvedCard() = ResolvedHitsterCard(
        sku = sku,
        cardNumber = cardNumber,
        title = title,
        artist = artist,
        year = year,
        isrc = isrc,
        spotifyTrackId = spotifyTrackId,
        resolutionSource = resolutionSource,
    )
}
