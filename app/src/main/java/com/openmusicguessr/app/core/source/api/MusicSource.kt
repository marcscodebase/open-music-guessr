package com.openmusicguessr.app.core.source.api

import com.openmusicguessr.app.core.model.OfflineDownloadQuality
import com.openmusicguessr.app.core.model.SourceStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

@JvmInline
value class MusicSourceId(val value: String)

enum class SourceCapability {
    REQUIRES_NETWORK,
    SUPPORTS_PLAYLIST_FILTER,
    SUPPORTS_LIBRARY_FILTER,
    SUPPORTS_TRANSCODING,
    SUPPORTS_ISRC_LOOKUP,

    /** Source serves files that were explicitly saved to the device (no network needed). */
    SUPPORTS_OFFLINE_PLAYBACK,

    /** Source can stream a track in a chosen quality so it can be written to `/Music`. */
    SUPPORTS_OFFLINE_DOWNLOAD,
}

data class TrackSearchQuery(
    val title: String,
    val artist: String,
    val year: Int? = null,
    val isrc: String? = null,
    val limit: Int = 15,
)

data class SourceTrack(
    val sourceId: MusicSourceId,
    val trackId: String,
    val title: String,
    val artist: String,
    val albumArtist: String? = null,
    val album: String? = null,
    val year: Int? = null,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
    /** Backend container (e.g. Jellyfin `flac`) when the source knows it up front. */
    val formatHint: String? = null,
)

data class PlaybackMedia(
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeTypeHint: String? = null,
    val isLocal: Boolean = false,
) {
    /**
     * URIs may carry auth material as query parameters (e.g. Subsonic `t`/`s`/`p`) and headers
     * may contain bearer tokens, so both are redacted from any log line.
     */
    override fun toString(): String =
        "PlaybackMedia(uri=${uri.substringBefore('?')}, headers=[redacted], " +
            "mimeTypeHint=$mimeTypeHint, isLocal=$isLocal)"
}

sealed interface ConnectionTestResult {
    data class Success(val serverInfo: String, val trackCount: Int? = null) : ConnectionTestResult
    data class Failure(val reason: String, val detail: String? = null) : ConnectionTestResult
}

data class SourceScopeFilter(
    val id: String,
    val name: String,
    val kind: ScopeKind,
)

enum class ScopeKind {
    LIBRARY,
    PLAYLIST,
}

/**
 * Every playback backend implements this interface and is registered via Hilt @IntoSet. UI and
 * game logic only depend on this abstraction, so WebDAV/Plex/etc. can be added without touching
 * the scanner, player or matching engine.
 */
interface MusicSource {
    val id: MusicSourceId
    val displayNameRes: Int
    val capabilities: Set<SourceCapability>

    val isConfigured: Flow<Boolean>
    val status: StateFlow<SourceStatus>

    suspend fun testConnection(): ConnectionTestResult
    suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>>
    suspend fun getTrackById(trackId: String): Result<SourceTrack?>
    suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia>
    suspend fun listScopeFilters(): Result<List<SourceScopeFilter>> = Result.success(emptyList())

    /**
     * Returns the exact track bound to a Hitster card when the source knows such a binding
     * (e.g. an offline download of that card). Default: the source has no direct card mapping.
     */
    suspend fun getTrackForCard(sku: String, cardNumber: String): Result<SourceTrack?> =
        Result.success(null)
}

/**
 * Media that can be written to a local file. `mimeTypeHint` is set by the source when the output
 * format is known up front (e.g. MP3 transcoding); otherwise the HTTP `Content-Type` decides.
 */
data class DownloadableMedia(
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeTypeHint: String? = null,
    /** Jellyfin container (e.g. `flac`) or `mp3` for transcoded downloads. */
    val fileExtensionHint: String? = null,
) {
    override fun toString(): String =
        "DownloadableMedia(uri=${uri.substringBefore('?')}, headers=[redacted], " +
            "mimeTypeHint=$mimeTypeHint, fileExtensionHint=$fileExtensionHint)"
}

/**
 * Implemented by sources that can provide bytes for local offline storage (currently Jellyfin).
 * Kept separate from [MusicSource] so a backend that cannot download does not need a stub.
 */
interface DownloadableMusicSource : MusicSource {
    suspend fun resolveDownloadMedia(
        trackId: String,
        quality: OfflineDownloadQuality,
        formatHint: String? = null,
    ): Result<DownloadableMedia>
}
