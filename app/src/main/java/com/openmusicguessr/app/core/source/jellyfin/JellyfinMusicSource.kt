package com.openmusicguessr.app.core.source.jellyfin

import com.openmusicguessr.app.BuildConfig
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.model.JellyfinAuthMode
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.model.StreamingQuality
import com.openmusicguessr.app.core.network.ServerUrlNormalizer
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.MusicSource
import com.openmusicguessr.app.core.source.api.MusicSourceId
import com.openmusicguessr.app.core.source.api.PlaybackMedia
import com.openmusicguessr.app.core.source.api.ScopeKind
import com.openmusicguessr.app.core.source.api.SourceCapability
import com.openmusicguessr.app.core.source.api.SourceScopeFilter
import com.openmusicguessr.app.core.source.api.SourceTrack
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import com.openmusicguessr.app.di.MediaServerClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class JellyfinSession(
    val accessToken: String,
    val userId: String,
    val serverId: String? = null,
    val serverName: String? = null,
    val serverVersion: String? = null,
) {
    override fun toString(): String =
        "JellyfinSession(userId=$userId, serverId=$serverId, serverName=$serverName, accessToken=[redacted])"
}

@Serializable
private data class JellyfinAuthResponse(
    @SerialName("AccessToken") val accessToken: String? = null,
    @SerialName("ServerId") val serverId: String? = null,
    @SerialName("User") val user: JellyfinUserDto? = null,
)

@Serializable
private data class JellyfinUserDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
)

@Serializable
private data class JellyfinPublicInfo(
    @SerialName("Id") val id: String? = null,
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Version") val version: String? = null,
)

@Serializable
private data class JellyfinCounts(
    @SerialName("SongCount") val songCount: Int? = null,
)

@Serializable
private data class JellyfinItemsResponse(
    @SerialName("Items") val items: List<JellyfinItemDto> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int? = null,
)

@Serializable
private data class JellyfinItemDto(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Artists") val artists: List<String>? = null,
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("Album") val album: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("CollectionType") val collectionType: String? = null,
)

@Singleton
class JellyfinMusicSource @Inject constructor(
    @param:MediaServerClient private val client: OkHttpClient,
    private val json: Json,
    private val sourceConfigStore: SourceConfigStore,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : MusicSource {

    override val id = MusicSourceId(ID)
    override val displayNameRes: Int = R.string.source_jellyfin
    override val capabilities: Set<SourceCapability> = setOf(
        SourceCapability.REQUIRES_NETWORK,
        SourceCapability.SUPPORTS_LIBRARY_FILTER,
        SourceCapability.SUPPORTS_PLAYLIST_FILTER,
        SourceCapability.SUPPORTS_TRANSCODING,
    )

    private val _status = MutableStateFlow(SourceStatus())
    override val status: StateFlow<SourceStatus> = _status.asStateFlow()

    override val isConfigured: Flow<Boolean> = sourceConfigStore.jellyfinConfig
        .map { it.isConfigured }

    suspend fun signInWithPassword(
        serverUrl: String,
        username: String,
        password: String,
    ): Result<JellyfinSession> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = ServerUrlNormalizer.normalize(serverUrl)
                ?: error("Invalid server URL")
            val deviceId = UUID.randomUUID().toString()
            val body = buildJsonObject {
                put("Username", username)
                put("Pw", password)
            }
            val request = Request.Builder()
                .url(ServerUrlNormalizer.join(baseUrl, "Users/AuthenticateByName"))
                .header("X-Emby-Authorization", embyAuthorization(deviceId))
                .header("Content-Type", "application/json")
                .post(json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), body).toRequestBody(JSON_MEDIA_TYPE))
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val parsed = json.decodeFromString(
                    JellyfinAuthResponse.serializer(),
                    response.body?.string().orEmpty(),
                )
                val token = parsed.accessToken?.takeIf { it.isNotBlank() }
                    ?: error("No access token returned")
                val userId = parsed.user?.id?.takeIf { it.isNotBlank() }
                    ?: error("No user id returned")
                JellyfinSession(
                    accessToken = token,
                    userId = userId,
                    serverId = parsed.serverId,
                    serverName = null,
                )
            }
        }
    }

    suspend fun signInWithApiKey(
        serverUrl: String,
        apiKey: String,
    ): Result<JellyfinSession> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = ServerUrlNormalizer.normalize(serverUrl)
                ?: error("Invalid server URL")
            val deviceId = UUID.randomUUID().toString()
            val userRequest = Request.Builder()
                .url(ServerUrlNormalizer.join(baseUrl, "Users/Me"))
                .header("X-Emby-Authorization", embyAuthorization(deviceId))
                .header("X-Emby-Token", apiKey)
                .get()
                .build()
            val user = client.newCall(userRequest).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                json.decodeFromString(JellyfinUserDto.serializer(), response.body?.string().orEmpty())
            }
            val userId = user.id?.takeIf { it.isNotBlank() } ?: error("No user id returned")
            val publicInfo = fetchPublicInfo(baseUrl)
            JellyfinSession(
                accessToken = apiKey,
                userId = userId,
                serverId = publicInfo?.id,
                serverName = publicInfo?.serverName,
                serverVersion = publicInfo?.version,
            )
        }
    }

    override suspend fun testConnection(): ConnectionTestResult = withContext(ioDispatcher) {
        _status.value = SourceStatus(SourceAvailability.CONNECTING)
        val config = sourceConfigStore.getJellyfinConfig()
        if (!config.isConfigured) {
            _status.value = SourceStatus(SourceAvailability.NOT_CONFIGURED)
            return@withContext ConnectionTestResult.Failure("Jellyfin is not configured")
        }
        runCatching {
            val publicInfo = fetchPublicInfo(config.serverUrl)
            val token = tokenFor(config)
                ?: error("Not signed in")
            val counts = fetchCounts(config, token)
            val info = buildString {
                append(publicInfo?.serverName?.takeIf { it.isNotBlank() } ?: "Jellyfin")
                publicInfo?.version?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            }
            _status.value = SourceStatus(
                availability = SourceAvailability.ONLINE,
                detail = info,
                trackCount = counts,
            )
            ConnectionTestResult.Success(info, counts)
        }.getOrElse { error ->
            _status.value = SourceStatus(
                availability = SourceAvailability.OFFLINE,
                detail = error.message,
            )
            ConnectionTestResult.Failure(error.message ?: "Connection failed", error.message)
        }
    }

    override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
        withContext(ioDispatcher) {
            runCatching {
                val config = sourceConfigStore.getJellyfinConfig()
                val userId = config.userId ?: error("Not signed in")
                val token = tokenFor(config) ?: error("Not signed in")
                val searchTerm = listOf(query.artist, query.title)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                fun itemsUrl(includeScope: Boolean): HttpUrl {
                    val builder = HttpUrl.Builder()
                        .scheme(scheme(config.serverUrl))
                        .host(host(config.serverUrl))
                        .port(port(config.serverUrl))
                        .encodedPath(basePath(config.serverUrl) + "/Users/$userId/Items")
                        .addQueryParameter("IncludeItemTypes", "Audio")
                        .addQueryParameter("Recursive", "true")
                        .addQueryParameter("SearchTerm", searchTerm)
                        .addQueryParameter("Fields", "ProductionYear,AlbumArtist,Artists,RunTimeTicks")
                        .addQueryParameter("Limit", query.limit.toString())
                    if (includeScope) {
                        config.scopeId?.takeIf { it.isNotBlank() }?.let { builder.addQueryParameter("ParentId", it) }
                    }
                    return builder.build()
                }

                // Always search inside the user's scope first.
                var parsed = json.decodeFromString(
                    JellyfinItemsResponse.serializer(),
                    execute(itemsUrl(includeScope = true), token),
                )
                if (parsed.items.isEmpty() &&
                    config.searchWholeServerFallback &&
                    !config.scopeId.isNullOrBlank()
                ) {
                    // Explicit opt-in: only when the scoped search found nothing.
                    parsed = json.decodeFromString(
                        JellyfinItemsResponse.serializer(),
                        execute(itemsUrl(includeScope = false), token),
                    )
                }
                parsed.items.mapNotNull { it.toTrack() }
            }
        }

    override suspend fun getTrackById(trackId: String): Result<SourceTrack?> = withContext(ioDispatcher) {
        runCatching {
            val config = sourceConfigStore.getJellyfinConfig()
            val userId = config.userId ?: error("Not signed in")
            val token = tokenFor(config) ?: error("Not signed in")
            val url = HttpUrl.Builder()
                .scheme(scheme(config.serverUrl))
                .host(host(config.serverUrl))
                .port(port(config.serverUrl))
                .encodedPath(basePath(config.serverUrl) + "/Users/$userId/Items/$trackId")
                .build()
            val body = execute(url, token)
            json.decodeFromString(JellyfinItemDto.serializer(), body).toTrack()
        }
    }

    override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
        withContext(ioDispatcher) {
            runCatching {
                val config = sourceConfigStore.getJellyfinConfig()
                val userId = config.userId ?: error("Not signed in")
                val token = tokenFor(config) ?: error("Not signed in")
                val builder = HttpUrl.Builder()
                    .scheme(scheme(config.serverUrl))
                    .host(host(config.serverUrl))
                    .port(port(config.serverUrl))
                    .addQueryParameter("api_key", token)

                if (config.quality == StreamingQuality.DIRECT) {
                    builder.encodedPath(basePath(config.serverUrl) + "/Audio/$trackId/stream")
                        .addQueryParameter("static", "true")
                } else {
                    builder.encodedPath(basePath(config.serverUrl) + "/Audio/$trackId/universal")
                        .addQueryParameter("UserId", userId)
                        .addQueryParameter("DeviceId", config.deviceId.ifBlank { "open-music-guessr" })
                        .addQueryParameter("MaxStreamingBitrate", config.quality.maxBitrateBps?.toString() ?: "128000")
                        .addQueryParameter(
                            "Container",
                            "opus,webm|opus,mp3,aac,m4a,flac,wav",
                        )
                        .addQueryParameter("TranscodingContainer", "mp3")
                        .addQueryParameter("TranscodingProtocol", "http")
                        .addQueryParameter("AudioCodec", "mp3")
                }

                PlaybackMedia(
                    uri = builder.build().toString(),
                    headers = mapOf("X-Emby-Token" to token),
                    mimeTypeHint = "audio/*",
                    isLocal = false,
                )
            }
        }

    override suspend fun listScopeFilters(): Result<List<SourceScopeFilter>> = withContext(ioDispatcher) {
        runCatching {
            val config = sourceConfigStore.getJellyfinConfig()
            val userId = config.userId ?: error("Not signed in")
            val token = tokenFor(config) ?: error("Not signed in")
            val base = basePath(config.serverUrl)

            val viewsUrl = HttpUrl.Builder()
                .scheme(scheme(config.serverUrl))
                .host(host(config.serverUrl))
                .port(port(config.serverUrl))
                .encodedPath("$base/Users/$userId/Views")
                .build()
            val views = runCatching {
                json.decodeFromString(JellyfinItemsResponse.serializer(), execute(viewsUrl, token))
            }.getOrDefault(JellyfinItemsResponse())

            val playlistsUrl = HttpUrl.Builder()
                .scheme(scheme(config.serverUrl))
                .host(host(config.serverUrl))
                .port(port(config.serverUrl))
                .encodedPath("$base/Users/$userId/Items")
                .addQueryParameter("IncludeItemTypes", "Playlist")
                .addQueryParameter("Recursive", "true")
                .build()
            val playlists = runCatching {
                json.decodeFromString(JellyfinItemsResponse.serializer(), execute(playlistsUrl, token))
            }.getOrDefault(JellyfinItemsResponse())

            val libraries = views.items
                .filter { it.collectionType.equals("music", ignoreCase = true) }
                .mapNotNull { item ->
                    val itemId = item.id ?: return@mapNotNull null
                    SourceScopeFilter(
                        id = itemId,
                        name = item.name ?: itemId,
                        kind = ScopeKind.LIBRARY,
                    )
                }
            val playlistFilters = playlists.items.mapNotNull { item ->
                val itemId = item.id ?: return@mapNotNull null
                SourceScopeFilter(
                    id = itemId,
                    name = item.name ?: itemId,
                    kind = ScopeKind.PLAYLIST,
                )
            }
            libraries + playlistFilters
        }
    }

    private suspend fun tokenFor(config: JellyfinConfig): String? =
        if (config.authMode == JellyfinAuthMode.API_KEY) {
            sourceConfigStore.getJellyfinApiKey()
        } else {
            sourceConfigStore.getJellyfinAccessToken()
        }

    private fun fetchPublicInfo(serverUrl: String): JellyfinPublicInfo? = runCatching {
        val url = ServerUrlNormalizer.join(serverUrl, "System/Info/Public")
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            json.decodeFromString(JellyfinPublicInfo.serializer(), response.body?.string().orEmpty())
        }
    }.getOrNull()

    private fun fetchCounts(config: JellyfinConfig, token: String): Int? = runCatching {
        val userId = config.userId ?: return null
        val url = HttpUrl.Builder()
            .scheme(scheme(config.serverUrl))
            .host(host(config.serverUrl))
            .port(port(config.serverUrl))
            .encodedPath(basePath(config.serverUrl) + "/Items/Counts")
            .addQueryParameter("userId", userId)
            .build()
        json.decodeFromString(JellyfinCounts.serializer(), execute(url, token)).songCount
    }.getOrNull()

    private fun execute(url: HttpUrl, token: String): String {
        val request = Request.Builder()
            .url(url)
            .header("X-Emby-Authorization", embyAuthorization("open-music-guessr"))
            .header("X-Emby-Token", token)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }

    private fun embyAuthorization(deviceId: String): String =
        "MediaBrowser Client=\"OpenMusicGuessr\", Device=\"Android\", DeviceId=\"$deviceId\", Version=\"${BuildConfig.VERSION_NAME}\""

    private fun JellyfinItemDto.toTrack(): SourceTrack? {
        val itemId = id ?: return null
        val title = name ?: return null
        val artist = artists?.filter { it.isNotBlank() }?.joinToString(", ")
            ?.takeIf { it.isNotBlank() }
            ?: albumArtist
            ?: ""
        return SourceTrack(
            sourceId = this@JellyfinMusicSource.id,
            trackId = itemId,
            title = title,
            artist = artist,
            album = album,
            year = productionYear,
            durationMs = runTimeTicks?.let { it / 10_000L },
            // Never embed credentials in URLs exposed through MediaSession metadata.
            artworkUrl = null,
        )
    }

    private fun scheme(serverUrl: String): String =
        if (serverUrl.startsWith("http://", ignoreCase = true)) "http" else "https"

    private fun host(serverUrl: String): String =
        runCatching { java.net.URI(serverUrl).host }.getOrNull() ?: error("Invalid server URL")

    private fun port(serverUrl: String): Int {
        val uri = runCatching { java.net.URI(serverUrl) }.getOrNull() ?: error("Invalid server URL")
        if (uri.port in 1..65535) return uri.port
        return if (uri.scheme.equals("http", ignoreCase = true)) 80 else 443
    }

    private fun basePath(serverUrl: String): String {
        val path = runCatching { java.net.URI(serverUrl).path }.getOrNull().orEmpty().trimEnd('/')
        return path
    }

    companion object {
        const val ID = "jellyfin"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
