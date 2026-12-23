package com.openmusicguessr.app.core.offline

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.common.runCatchingCancellable
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Metadata written into MediaStore so the files look correct in other music apps. */
data class OfflineTrackMetadata(
    val title: String,
    val artist: String,
    val albumArtist: String? = null,
    val album: String?,
    val year: Int?,
)

data class StoredOfflineAudio(
    val contentUri: String,
    val relativePath: String,
    val displayName: String,
    val sizeBytes: Long,
)

/**
 * Result of checking a stored entry. [UNKNOWN] deliberately does not mean "deleted": the index
 * must never drop a card because a provider was temporarily unavailable.
 */
enum class OfflineAudioAvailability {
    PRESENT,
    MISSING,
    UNKNOWN,
}

/**
 * Writes downloaded audio into the public `/Music` folder and removes it again. On Android 10+
 * MediaStore is used (no storage permission required for the app's own entries); Android 8/9 need
 * `WRITE_EXTERNAL_STORAGE` and write the file directly.
 */
interface OfflineAudioStore {
    suspend fun save(
        sourceFile: File,
        metadata: OfflineTrackMetadata,
        mimeType: String,
        fileExtensionHint: String? = null,
        replaceContentUri: String? = null,
        replaceRelativePath: String? = null,
        replaceDisplayName: String? = null,
    ): Result<StoredOfflineAudio>

    suspend fun delete(contentUri: String): Boolean

    suspend fun availability(contentUri: String): OfflineAudioAvailability

    /** Looks the file up again by its folder/name so a changed MediaStore URI can be repaired. */
    suspend fun findExisting(relativePath: String, displayName: String): Result<String?>
}

@Singleton
class MediaStoreOfflineAudioStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : OfflineAudioStore {

    private val resolver get() = context.contentResolver
    private val isScopedStorage: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override suspend fun save(
        sourceFile: File,
        metadata: OfflineTrackMetadata,
        mimeType: String,
        fileExtensionHint: String?,
        replaceContentUri: String?,
        replaceRelativePath: String?,
        replaceDisplayName: String?,
    ): Result<StoredOfflineAudio> = withContext(ioDispatcher + NonCancellable) {
        // The network phase is cancellable; the local publish/replace commit deliberately is not,
        // so cancellation can never leave the index and /Music inconsistent.
        runCatchingCancellable {
            val normalizedMime = OfflinePaths.normalizeMimeType(mimeType)
            val canonicalName = OfflinePaths.fileName(
                artist = metadata.artist,
                title = metadata.title,
                mimeType = normalizedMime,
                fileExtensionHint = fileExtensionHint,
            )
            val folder = OfflinePaths.relativeFolder(
                artist = metadata.albumArtist?.takeIf { it.isNotBlank() } ?: metadata.artist,
                album = metadata.album,
            )
            if (isScopedStorage) {
                saveScoped(
                    sourceFile = sourceFile,
                    metadata = metadata,
                    mimeType = normalizedMime,
                    folder = folder,
                    canonicalName = canonicalName,
                    replaceContentUri = replaceContentUri,
                    replaceRelativePath = replaceRelativePath,
                    replaceDisplayName = replaceDisplayName,
                )
            } else {
                saveLegacy(
                    sourceFile = sourceFile,
                    metadata = metadata,
                    mimeType = normalizedMime,
                    folder = folder,
                    canonicalName = canonicalName,
                    replaceContentUri = replaceContentUri,
                    replaceRelativePath = replaceRelativePath,
                )
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun saveScoped(
        sourceFile: File,
        metadata: OfflineTrackMetadata,
        mimeType: String,
        folder: String,
        canonicalName: String,
        replaceContentUri: String?,
        replaceRelativePath: String?,
        replaceDisplayName: String?,
    ): StoredOfflineAudio {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val insertName = if (replaceContentUri != null) {
            OfflinePaths.temporaryFileName(canonicalName)
        } else {
            canonicalName
        }
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, insertName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, folder)
            put(MediaStore.Audio.Media.TITLE, metadata.title)
            put(MediaStore.Audio.Media.ARTIST, metadata.artist)
            put(MediaStore.Audio.Media.ALBUM, metadata.album ?: OfflinePaths.UNKNOWN_ALBUM)
            metadata.year?.let { put(MediaStore.Audio.Media.YEAR, it) }
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: error("MediaStore rejected the new audio entry")
        try {
            resolver.openOutputStream(uri, "w")?.use { output ->
                sourceFile.inputStream().use { input -> input.copyTo(output) }
            } ?: error("Could not open the MediaStore output stream")
            val pending = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            if (resolver.update(uri, pending, null, null) <= 0) {
                error("Could not publish the MediaStore entry")
            }
            if (replaceContentUri != null) {
                when (availability(replaceContentUri)) {
                    OfflineAudioAvailability.PRESENT -> {
                        if (!delete(replaceContentUri)) {
                            error("Could not remove the previous download")
                        }
                    }

                    OfflineAudioAvailability.UNKNOWN -> {
                        error("Could not verify the previous download")
                    }

                    OfflineAudioAvailability.MISSING -> {
                        // The old row may be gone while its file still exists; repair by path.
                        if (replaceRelativePath != null && replaceDisplayName != null) {
                            findExisting(replaceRelativePath, replaceDisplayName)
                                .getOrNull()
                                ?.let { delete(it) }
                        }
                    }
                }
                val rename = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, canonicalName)
                }
                // If the rename fails the new file keeps its temporary name; playback and the
                // index still use the returned URI, so nothing is lost.
                runCatching { resolver.update(uri, rename, null, null) }
            }
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        val actualName = currentDisplayName(uri) ?: insertName
        // The Local source builds `content://media/external/audio/media/<id>`; canonicalize the
        // scoped-storage URI so the same file is recognized as our offline download.
        val canonicalUri = ContentUris.withAppendedId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            ContentUris.parseId(uri),
        ).toString()
        return StoredOfflineAudio(
            contentUri = canonicalUri,
            relativePath = "$folder/$actualName",
            displayName = actualName,
            sizeBytes = sourceFile.length(),
        )
    }

    @Suppress("DEPRECATION")
    private suspend fun saveLegacy(
        sourceFile: File,
        metadata: OfflineTrackMetadata,
        mimeType: String,
        folder: String,
        canonicalName: String,
        replaceContentUri: String?,
        replaceRelativePath: String?,
    ): StoredOfflineAudio {
        val musicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val segments = folder.removePrefix("${OfflinePaths.MUSIC_ROOT}/").split('/')
        val targetFolder = segments.fold(musicRoot) { parent, segment -> File(parent, segment) }
        if (!targetFolder.exists() && !targetFolder.mkdirs()) {
            error("Could not create the music folder")
        }
        val insertName = if (replaceContentUri != null) {
            OfflinePaths.temporaryFileName(canonicalName)
        } else {
            uniqueFileName(targetFolder, canonicalName)
        }
        var target = File(targetFolder, insertName)
        var finalName = insertName
        var uri: Uri? = null
        try {
            sourceFile.copyTo(target, overwrite = false)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DATA, target.absolutePath)
                put(MediaStore.Audio.Media.DISPLAY_NAME, finalName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.TITLE, metadata.title)
                put(MediaStore.Audio.Media.ARTIST, metadata.artist)
                put(MediaStore.Audio.Media.ALBUM, metadata.album ?: OfflinePaths.UNKNOWN_ALBUM)
                metadata.year?.let { put(MediaStore.Audio.Media.YEAR, it) }
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
            }
            uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore rejected the new audio entry")

            if (replaceContentUri != null) {
                when (availability(replaceContentUri)) {
                    OfflineAudioAvailability.PRESENT -> {
                        if (!delete(replaceContentUri)) error("Could not remove the previous download")
                    }

                    OfflineAudioAvailability.UNKNOWN -> {
                        error("Could not verify the previous download")
                    }

                    OfflineAudioAvailability.MISSING -> {
                        replaceRelativePath?.takeIf { it.isNotBlank() }?.let { path ->
                            runCatching { File(path).delete() }
                        }
                    }
                }
                val renameName = if (File(targetFolder, canonicalName).exists()) {
                    uniqueFileName(targetFolder, canonicalName)
                } else {
                    canonicalName
                }
                val renamed = File(targetFolder, renameName)
                if (target.renameTo(renamed)) {
                    target = renamed
                    finalName = renameName
                    val update = ContentValues().apply {
                        put(MediaStore.Audio.Media.DATA, target.absolutePath)
                        put(MediaStore.Audio.Media.DISPLAY_NAME, finalName)
                    }
                    runCatching { resolver.update(uri, update, null, null) }
                }
            }

            // Fill duration/album-art columns for API 26-28 so other library screens see the file.
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), null, null)
            }
            return StoredOfflineAudio(
                contentUri = uri.toString(),
                relativePath = target.absolutePath,
                displayName = finalName,
                sizeBytes = target.length(),
            )
        } catch (error: Throwable) {
            runCatching { uri?.let { resolver.delete(it, null, null) } }
            runCatching { target.delete() }
            throw error
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun currentDisplayName(uri: Uri): String? = runCatching {
        resolver.query(
            uri,
            arrayOf(MediaStore.Audio.Media.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()

    @Suppress("DEPRECATION")
    override suspend fun delete(contentUri: String): Boolean = withContext(ioDispatcher) {
        runCatchingCancellable {
            val uri = Uri.parse(contentUri)
            if (isScopedStorage) {
                resolver.delete(uri, null, null) > 0 ||
                    availability(contentUri) == OfflineAudioAvailability.MISSING
            } else {
                val path = resolver.query(
                    uri,
                    arrayOf(MediaStore.Audio.Media.DATA),
                    null,
                    null,
                    null,
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                // Delete the row first, then the file. A row that is already gone must not count
                // as a failure when the file is gone as well.
                resolver.delete(uri, null, null)
                val file = path?.takeIf { it.isNotBlank() }?.let(::File)
                when {
                    file == null -> true
                    !file.exists() -> true
                    else -> file.delete()
                }
            }
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    override suspend fun availability(contentUri: String): OfflineAudioAvailability =
        withContext(ioDispatcher) {
            try {
                val uri = Uri.parse(contentUri)
                val projection = if (isScopedStorage) {
                    arrayOf(MediaStore.Audio.Media._ID)
                } else {
                    arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA)
                }
                val cursor = resolver.query(uri, projection, null, null, null)
                    ?: return@withContext OfflineAudioAvailability.UNKNOWN
                cursor.use {
                    if (!it.moveToFirst()) return@use OfflineAudioAvailability.MISSING
                    if (isScopedStorage) return@use OfflineAudioAvailability.PRESENT
                    val pathIndex = it.getColumnIndex(MediaStore.Audio.Media.DATA)
                    val path = if (pathIndex >= 0) it.getString(pathIndex) else null
                    when {
                        path.isNullOrBlank() -> OfflineAudioAvailability.UNKNOWN
                        File(path).exists() -> OfflineAudioAvailability.PRESENT
                        else -> OfflineAudioAvailability.MISSING
                    }
                }
            } catch (_: SecurityException) {
                OfflineAudioAvailability.UNKNOWN
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                OfflineAudioAvailability.UNKNOWN
            }
        }

    @Suppress("DEPRECATION")
    override suspend fun findExisting(
        relativePath: String,
        displayName: String,
    ): Result<String?> = withContext(ioDispatcher) {
        runCatchingCancellable {
            if (isScopedStorage) {
                val folder = OfflinePaths.mediaStoreFolder(relativePath)
                    ?: return@runCatchingCancellable null
                val collection = MediaStore.Audio.Media.getContentUri(
                    MediaStore.VOLUME_EXTERNAL_PRIMARY,
                )
                // Accept both the canonical trailing-slash form and a provider that trimmed it.
                val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} IN (?, ?) AND " +
                    "${MediaStore.Audio.Media.DISPLAY_NAME} = ?"
                val cursor = resolver.query(
                    collection,
                    arrayOf(MediaStore.Audio.Media._ID),
                    selection,
                    arrayOf(folder, folder.trimEnd('/'), displayName),
                    null,
                ) ?: error("MediaStore unavailable")
                cursor.use {
                    if (it.moveToFirst()) {
                        ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            it.getLong(0),
                        ).toString()
                    } else {
                        null
                    }
                }
            } else {
                val cursor = resolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media.DATA} = ?",
                    arrayOf(relativePath),
                    null,
                ) ?: error("MediaStore unavailable")
                cursor.use {
                    if (it.moveToFirst()) {
                        ContentUris.withAppendedId(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                            it.getLong(0),
                        ).toString()
                    } else {
                        null
                    }
                }
            }
        }
    }

    private fun uniqueFileName(folder: File, displayName: String): String {
        if (!File(folder, displayName).exists()) return displayName
        val dot = displayName.lastIndexOf('.')
        val base = if (dot > 0) displayName.substring(0, dot) else displayName
        val extension = if (dot > 0) displayName.substring(dot) else ""
        var index = 2
        while (true) {
            val candidate = "$base ($index)$extension"
            if (!File(folder, candidate).exists()) return candidate
            index++
        }
    }
}
