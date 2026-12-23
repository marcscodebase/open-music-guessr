package com.openmusicguessr.app.core.source.api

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
    val album: String? = null,
    val year: Int? = null,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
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
}
