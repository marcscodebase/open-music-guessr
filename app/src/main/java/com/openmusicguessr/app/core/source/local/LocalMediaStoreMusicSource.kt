package com.openmusicguessr.app.core.source.local

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.ApplicationScope
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.matching.TextNormalizer
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.MusicSourceId
import com.openmusicguessr.app.core.source.api.PlaybackMedia
import com.openmusicguessr.app.core.source.api.SourceCapability
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalMediaStoreMusicSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val sourceConfigStore: SourceConfigStore,
    @param:ApplicationScope private val appScope: CoroutineScope,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : MusicSource {

    override val id = MusicSourceId(ID)
    override val displayNameRes: Int = R.string.source_local
    override val capabilities: Set<SourceCapability> = emptySet()

    private val _status = MutableStateFlow(SourceStatus())
    override val status: StateFlow<SourceStatus> = _status.asStateFlow()

    override val isConfigured: Flow<Boolean> = sourceConfigStore.localConfig
        .map { hasAudioPermission() }
        .distinctUntilChanged()

    private val indexMutex = Mutex()
    private var index: List<LocalAudioEntry> = emptyList()
    private var lastScanAtMs = 0L

    init {
        appScope.launch {
            sourceConfigStore.localConfig.distinctUntilChanged().collect {
                indexMutex.withLock {
                    index = emptyList()
                    lastScanAtMs = 0L
                }
            }
        }
    }

    override suspend fun testConnection(): ConnectionTestResult = withContext(ioDispatcher) {
        if (!hasAudioPermission()) {
            _status.value = SourceStatus(
                availability = SourceAvailability.NOT_CONFIGURED,
                detail = "permission",
            )
            return@withContext ConnectionTestResult.Failure("Audio permission not granted")
        }
        val entries = ensureIndex(force = true)
        _status.value = SourceStatus(
            availability = if (entries.isEmpty()) SourceAvailability.OFFLINE else SourceAvailability.ONLINE,
            trackCount = entries.size,
        )
        ConnectionTestResult.Success("Android MediaStore", entries.size)
    }

    override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
        withContext(ioDispatcher) {
            if (!hasAudioPermission()) {
                return@withContext Result.failure(IllegalStateException("Audio permission not granted"))
            }
            val entries = ensureIndex()
            val queryText = TextNormalizer.normalize("${query.title} ${query.artist}")
            val tokens = queryText.split(' ').filter { it.isNotBlank() }
            if (tokens.isEmpty()) return@withContext Result.success(emptyList())

            val scored = entries.asSequence()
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
                    compareByDescending<Pair<LocalAudioEntry, Int>> { it.second }
                        .thenBy { it.first.title },
                )
                .take(query.limit)
                .map { (entry, _) -> entry.toTrack() }
                .toList()

            Result.success(scored)
        }

    override suspend fun getTrackById(trackId: String): Result<SourceTrack?> = withContext(ioDispatcher) {
        val entry = ensureIndex().firstOrNull { it.id.toString() == trackId }
        Result.success(entry?.toTrack())
    }

    override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
        withContext(ioDispatcher) {
            val numericId = trackId.toLongOrNull()
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid local track id"))
            val uri = ContentUris.withAppendedId(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                numericId,
            )
            Result.success(
                PlaybackMedia(
                    uri = uri.toString(),
                    mimeTypeHint = "audio/*",
                    isLocal = true,
                ),
            )
        }

    suspend fun currentTrackCount(): Int = ensureIndex().size

    private suspend fun ensureIndex(force: Boolean = false): List<LocalAudioEntry> = indexMutex.withLock {
        val now = System.currentTimeMillis()
        if (!force && index.isNotEmpty() && now - lastScanAtMs < INDEX_TTL_MS) return index
        if (!hasAudioPermission()) {
            index = emptyList()
            _status.value = SourceStatus(SourceAvailability.NOT_CONFIGURED, detail = "permission")
            return index
        }
        val config = sourceConfigStore.getLocalConfig()
        index = runCatching { queryMediaStore(config.folderPrefix, config.minDurationMs) }
            .getOrElse { error ->
                _status.value = SourceStatus(
                    availability = SourceAvailability.OFFLINE,
                    detail = error.message,
                )
                return emptyList()
            }
        lastScanAtMs = now
        _status.value = SourceStatus(
            availability = if (index.isEmpty()) SourceAvailability.OFFLINE else SourceAvailability.ONLINE,
            trackCount = index.size,
        )
        return index
    }

    private fun queryMediaStore(folderPrefix: String?, minDurationMs: Long): List<LocalAudioEntry> {
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.YEAR)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf(minDurationMs.toString())
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val entries = mutableListOf<LocalAudioEntry>()
        context.contentResolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val yearIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val pathIndex = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            }

            while (cursor.moveToNext()) {
                val path = pathIndex.takeIf { it >= 0 }?.let { cursor.getString(it) }.orEmpty()
                if (!matchesFolderFilter(path, folderPrefix, isRelativePath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)) {
                    continue
                }
                val duration = cursor.getLong(durationIndex)
                if (duration < minDurationMs) continue
                val title = cursor.getString(titleIndex) ?: continue
                val artist = cursor.getString(artistIndex).orEmpty()
                if (title.isBlank()) continue
                entries += LocalAudioEntry(
                    id = cursor.getLong(idIndex),
                    title = title,
                    artist = artist,
                    album = cursor.getString(albumIndex),
                    year = cursor.getInt(yearIndex).takeIf { it > 0 },
                    durationMs = duration,
                    path = path,
                )
            }
        }
        return entries
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_AUDIO
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun LocalAudioEntry.toTrack() = SourceTrack(
        sourceId = this@LocalMediaStoreMusicSource.id,
        trackId = id.toString(),
        title = title,
        artist = artist,
        album = album,
        year = year,
        durationMs = durationMs,
    )

    private data class LocalAudioEntry(
        val id: Long,
        val title: String,
        val artist: String,
        val album: String?,
        val year: Int?,
        val durationMs: Long,
        val path: String,
    )

    companion object {
        const val ID = "local"
        private const val INDEX_TTL_MS = 2L * 60L * 1000L
    }
}


/**
 * Matches MediaStore paths against the configured folder. API 29+ reports `RELATIVE_PATH`
 * ("Music/Artist/..."), while API 26-28 reports an absolute `DATA` path
 * ("/storage/emulated/0/Music/Artist/..."). Both must work with the default "Music/" prefix.
 */
internal fun matchesFolderFilter(
    path: String,
    folderPrefix: String?,
    isRelativePath: Boolean,
): Boolean {
    if (folderPrefix.isNullOrBlank()) return true
    if (path.isBlank()) return false
    val normalizedPrefix = folderPrefix.trim().replace('\\', '/').trim('/')
    if (normalizedPrefix.isEmpty()) return true
    val normalizedPath = path.trim().replace('\\', '/')
    return if (isRelativePath) {
        val relative = normalizedPath.trimStart('/')
        relative == normalizedPrefix || relative.startsWith("$normalizedPrefix/")
    } else {
        normalizedPath.contains("/$normalizedPrefix/") || normalizedPath.endsWith("/$normalizedPrefix")
    }
}
