package com.openmusicguessr.app.core.source.jellyfin

import com.openmusicguessr.app.BuildConfig
import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.model.OfflineDownloadQuality
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
import com.openmusicguessr.app.core.model.StreamingQuality
import com.openmusicguessr.app.core.network.ServerUrlNormalizer
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.DownloadableMedia
import com.openmusicguessr.app.core.source.api.DownloadableMusicSource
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
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class JellyfinSession(
    val accessToken: String,
    val userId: String,
    val userName: String? = null,
    val serverId: String? = null,
    val serverName: String? = null,
    val serverVersion: String? = null,
) {
    override fun toString(): String =
        "JellyfinSession(userId=$userId, userName=$userName, serverId=$serverId, " +
            "serverName=$serverName, accessToken=[redacted])"
}

/**
 * Pending Quick Connect pairing: [code] is the 6 digit code the user types into Jellyfin's
 * dashboard, [secret] is only used by this device to poll and redeem the pairing.
 */
data class JellyfinQuickConnectRequest(
    val secret: String,
    val code: String,
) {
    override fun toString(): String = "JellyfinQuickConnectRequest(code=$code, secret=[redacted])"
}

class JellyfinQuickConnectDisabledException :
    IllegalStateException("Quick Connect is disabled on this server")

class JellyfinInvalidUrlException : IllegalArgumentException("Invalid server URL")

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
private data class JellyfinQuickConnectState(
    @SerialName("Secret") val secret: String? = null,
    @SerialName("Code") val code: String? = null,
    @SerialName("Authenticated") val authenticated: Boolean = false,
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
    @SerialName("Container") val container: String? = null,
)

@Singleton
class JellyfinMusicSource @Inject constructor(
    @param:MediaServerClient private val client: OkHttpClient,
    private val json: Json,
    private val sourceConfigStore: SourceConfigStore,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : DownloadableMusicSource {

    override val id = MusicSourceId(ID)
    override val displayNameRes: Int = R.string.source_jellyfin
    override val capabilities: Set<SourceCapability> = setOf(
        SourceCapability.REQUIRES_NETWORK,
        SourceCapability.SUPPORTS_LIBRARY_FILTER,
        SourceCapability.SUPPORTS_PLAYLIST_FILTER,
        SourceCapability.SUPPORTS_TRANSCODING,
        SourceCapability.SUPPORTS_OFFLINE_DOWNLOAD,
    )

    private val _status = MutableStateFlow(SourceStatus())
    override val status: StateFlow<SourceStatus> = _status.asStateFlow()

    /**
     * A stored server + user id is not enough: sessions created with the removed API-key auth mode
     * have no access token any more, so the source must look unconfigured and ask for a new login
     * instead of failing every request with "Not signed in".
     */
    override val isConfigured: Flow<Boolean> = sourceConfigStore.jellyfinConfig
        .map { config ->
            config.isConfigured && !sourceConfigStore.getJellyfinAccessToken().isNullOrBlank()
        }

    /**
     * Shorter timeouts for the pre-login reachability probes; the shared client has no call
     * timeout because Media3 streams long tracks through it.
     */
    private val probeClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Accepts server URLs with or without an explicit scheme. Without a scheme, HTTPS is probed
     * first and plain HTTP is used as fallback, so LAN users never have to type `http://`.
     */
    suspend fun resolveServerUrl(raw: String): Result<String> = withContext(ioDispatcher) {
        runCatching {
            val candidates = ServerUrlNormalizer.candidates(raw)
            if (candidates.isEmpty()) throw JellyfinInvalidUrlException()
            if (candidates.size == 1) return@runCatching candidates.first()
            candidates.firstOrNull { candidate -> fetchPublicInfo(candidate, probeClient) != null }
                ?: error("Server not reachable")
        }
    }

    suspend fun signInWithPassword(
        serverUrl: String,
        username: String,
        password: String,
        deviceId: String = "",
    ): Result<JellyfinSession> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = requireServerUrl(serverUrl)
            val device = deviceOf(deviceId)
            val body = buildJsonObject {
                put("Username", username)
                put("Pw", password)
            }
            val request = Request.Builder()
                .url(ServerUrlNormalizer.join(baseUrl, "Users/AuthenticateByName"))
                .withMediaServerAuth(device)
                .header("Content-Type", "application/json")
                .post(
                    json.encodeToString(JsonObject.serializer(), body)
                        .toRequestBody(JSON_MEDIA_TYPE),
                )
                .build()
            val parsed = executeJson(request, JellyfinAuthResponse.serializer())
            val publicInfo = fetchPublicInfo(baseUrl, probeClient)
            JellyfinSession(
                accessToken = parsed.accessToken?.takeIf { it.isNotBlank() }
                    ?: error("No access token returned"),
                userId = parsed.user?.id?.takeIf { it.isNotBlank() }
                    ?: error("No user id returned"),
                userName = parsed.user.name,
                serverId = parsed.serverId ?: publicInfo?.id,
                serverName = publicInfo?.serverName,
                serverVersion = publicInfo?.version,
            )
        }
    }

    /** Creates a pairing code that the user approves in the Jellyfin dashboard. */
    suspend fun initiateQuickConnect(
        serverUrl: String,
        deviceId: String = "",
    ): Result<JellyfinQuickConnectRequest> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = requireServerUrl(serverUrl)
            if (!quickConnectEnabled(baseUrl)) throw JellyfinQuickConnectDisabledException()
            val request = Request.Builder()
                .url(ServerUrlNormalizer.join(baseUrl, "QuickConnect/Initiate"))
                .withMediaServerAuth(deviceOf(deviceId))
                .post(EMPTY_JSON_BODY)
                .build()
            val parsed = executeJson(request, JellyfinQuickConnectState.serializer())
            JellyfinQuickConnectRequest(
                secret = parsed.secret?.takeIf { it.isNotBlank() }
                    ?: error("No Quick Connect secret returned"),
                code = parsed.code?.takeIf { it.isNotBlank() }
                    ?: error("No Quick Connect code returned"),
            )
        }
    }

    /** Returns true as soon as the pairing code was approved in the Jellyfin dashboard. */
    suspend fun pollQuickConnect(
        serverUrl: String,
        secret: String,
        deviceId: String = "",
    ): Result<Boolean> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = requireServerUrl(serverUrl)
            // Jellyfin mandates the pairing secret as a query parameter (`[FromQuery] secret`).
            // It is short-lived and not the access token, so it never grants library access.
            val url = ServerUrlNormalizer.join(
                baseUrl,
                "QuickConnect/Connect?Secret=${URLEncoder.encode(secret, Charsets.UTF_8.name())}",
            )
            val request = Request.Builder()
                .url(url)
                .withMediaServerAuth(deviceOf(deviceId))
                .get()
                .build()
            executeJson(request, JellyfinQuickConnectState.serializer()).authenticated
        }
    }

    /** Exchanges an approved Quick Connect secret for a real access token + user id. */
    suspend fun authenticateWithQuickConnect(
        serverUrl: String,
        secret: String,
        deviceId: String = "",
    ): Result<JellyfinSession> = withContext(ioDispatcher) {
        runCatching {
            val baseUrl = requireServerUrl(serverUrl)
            val body = buildJsonObject { put("Secret", secret) }
            val request = Request.Builder()
                .url(ServerUrlNormalizer.join(baseUrl, "Users/AuthenticateWithQuickConnect"))
                .withMediaServerAuth(deviceOf(deviceId))
                .header("Content-Type", "application/json")
                .post(
                    json.encodeToString(JsonObject.serializer(), body)
                        .toRequestBody(JSON_MEDIA_TYPE),
                )
                .build()
            val parsed = executeJson(request, JellyfinAuthResponse.serializer())
            val publicInfo = fetchPublicInfo(baseUrl, probeClient)
            JellyfinSession(
                accessToken = parsed.accessToken?.takeIf { it.isNotBlank() }
                    ?: error("No access token returned"),
                userId = parsed.user?.id?.takeIf { it.isNotBlank() }
                    ?: error("No user id returned"),
                userName = parsed.user.name,
                serverId = parsed.serverId ?: publicInfo?.id,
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
            val token = tokenFor()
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
                val token = tokenFor() ?: error("Not signed in")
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
                        .addQueryParameter("Fields", "ProductionYear,AlbumArtist,Artists,RunTimeTicks,Container")
                        .addQueryParameter("Limit", query.limit.toString())
                    if (includeScope) {
                        config.scopeId?.takeIf { it.isNotBlank() }?.let { builder.addQueryParameter("ParentId", it) }
                    }
                    return builder.build()
                }

                // Always search inside the user's scope first.
                var parsed = json.decodeFromString(
                    JellyfinItemsResponse.serializer(),
                    execute(itemsUrl(includeScope = true), config, token),
                )
                if (parsed.items.isEmpty() &&
                    config.searchWholeServerFallback &&
                    !config.scopeId.isNullOrBlank()
                ) {
                    // Explicit opt-in: only when the scoped search found nothing.
                    parsed = json.decodeFromString(
                        JellyfinItemsResponse.serializer(),
                        execute(itemsUrl(includeScope = false), config, token),
                    )
                }
                parsed.items.mapNotNull { it.toTrack() }
            }
        }

    override suspend fun getTrackById(trackId: String): Result<SourceTrack?> = withContext(ioDispatcher) {
        runCatching {
            val config = sourceConfigStore.getJellyfinConfig()
            val userId = config.userId ?: error("Not signed in")
            val token = tokenFor() ?: error("Not signed in")
            val url = HttpUrl.Builder()
                .scheme(scheme(config.serverUrl))
                .host(host(config.serverUrl))
                .port(port(config.serverUrl))
                .encodedPath(basePath(config.serverUrl) + "/Users/$userId/Items/$trackId")
                .build()
            val body = execute(url, config, token)
            json.decodeFromString(JellyfinItemDto.serializer(), body).toTrack()
        }
    }

    override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
        withContext(ioDispatcher) {
            runCatching {
                val config = sourceConfigStore.getJellyfinConfig()
                val userId = config.userId ?: error("Not signed in")
                val token = tokenFor() ?: error("Not signed in")
                val builder = HttpUrl.Builder()
                    .scheme(scheme(config.serverUrl))
                    .host(host(config.serverUrl))
                    .port(port(config.serverUrl))

                if (config.quality == StreamingQuality.DIRECT) {
                    builder.encodedPath(basePath(config.serverUrl) + "/Audio/$trackId/stream")
                        .addQueryParameter("static", "true")
                } else {
                    builder.encodedPath(basePath(config.serverUrl) + "/Audio/$trackId/universal")
                        .addQueryParameter("UserId", userId)
                        .addQueryParameter("DeviceId", deviceOf(config.deviceId))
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
                    // Keep the token out of the URL: URLs surface in logs and MediaSession
                    // metadata, and newer Jellyfin versions discourage query/legacy transports.
                    headers = mapOf(
                        "Authorization" to mediaBrowserAuthorization(deviceOf(config.deviceId), token),
                        "X-Emby-Token" to token,
                    ),
                    mimeTypeHint = "audio/*",
                    isLocal = false,
                )
            }
        }

    /**
     * Stream URL for writing a track to local storage. `ORIGINAL` keeps the source file (the
     * extension is derived from the response `Content-Type`); MP3 qualities transcode server-side
     * so the saved file has a predictable, small size.
     */
    override suspend fun resolveDownloadMedia(
        trackId: String,
        quality: OfflineDownloadQuality,
        formatHint: String?,
    ): Result<DownloadableMedia> = withContext(ioDispatcher) {
        runCatching {
            val config = sourceConfigStore.getJellyfinConfig()
            val userId = config.userId ?: error("Not signed in")
            val token = tokenFor() ?: error("Not signed in")
            val builder = HttpUrl.Builder()
                .scheme(scheme(config.serverUrl))
                .host(host(config.serverUrl))
                .port(port(config.serverUrl))

            if (quality.isOriginal) {
                builder.encodedPath(basePath(config.serverUrl) + "/Audio/$trackId/stream")
                    .addQueryParameter("static", "true")
            } else {
                builder.encodedPath(basePath(config.serverUrl) + "/Audio/$trackId/universal")
                    .addQueryParameter("UserId", userId)
                    .addQueryParameter("DeviceId", deviceOf(config.deviceId))
                    .addQueryParameter(
                        "MaxStreamingBitrate",
                        quality.maxBitrateBps?.toString() ?: "128000",
                    )
                    .addQueryParameter("Container", "mp3")
                    .addQueryParameter("TranscodingContainer", "mp3")
                    .addQueryParameter("TranscodingProtocol", "http")
                    .addQueryParameter("AudioCodec", "mp3")
            }

            DownloadableMedia(
                uri = builder.build().toString(),
                headers = mapOf(
                    "Authorization" to mediaBrowserAuthorization(deviceOf(config.deviceId), token),
                    "X-Emby-Token" to token,
                ),
                mimeTypeHint = if (quality.isOriginal) null else "audio/mpeg",
                fileExtensionHint = if (quality.isOriginal) {
                    // The item's container decides the extension even if the static stream
                    // answers application/octet-stream. Search results already carry it, so the
                    // extra item request is only a fallback.
                    formatHint?.takeIf { it.isNotBlank() }
                        ?: fetchItemContainer(config, token, trackId)
                } else {
                    "mp3"
                },
            )
        }
    }

    override suspend fun listScopeFilters(): Result<List<SourceScopeFilter>> = withContext(ioDispatcher) {
        runCatching {
            val config = sourceConfigStore.getJellyfinConfig()
            val userId = config.userId ?: error("Not signed in")
            val token = tokenFor() ?: error("Not signed in")
            val base = basePath(config.serverUrl)

            val viewsUrl = HttpUrl.Builder()
                .scheme(scheme(config.serverUrl))
                .host(host(config.serverUrl))
                .port(port(config.serverUrl))
                .encodedPath("$base/Users/$userId/Views")
                .build()
            val views = runCatching {
                json.decodeFromString(JellyfinItemsResponse.serializer(), execute(viewsUrl, config, token))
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
                json.decodeFromString(JellyfinItemsResponse.serializer(), execute(playlistsUrl, config, token))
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

    private suspend fun tokenFor(): String? = sourceConfigStore.getJellyfinAccessToken()

    private fun fetchItemContainer(
        config: JellyfinConfig,
        token: String,
        trackId: String,
    ): String? = runCatching {
        val userId = config.userId ?: return@runCatching null
        val url = HttpUrl.Builder()
            .scheme(scheme(config.serverUrl))
            .host(host(config.serverUrl))
            .port(port(config.serverUrl))
            .encodedPath(basePath(config.serverUrl) + "/Users/$userId/Items/$trackId")
            .build()
        json.decodeFromString(JellyfinItemDto.serializer(), execute(url, config, token)).container
    }.getOrNull()

    private fun fetchPublicInfo(
        serverUrl: String,
        http: OkHttpClient = client,
    ): JellyfinPublicInfo? = runCatching {
        val url = ServerUrlNormalizer.join(serverUrl, "System/Info/Public")
        val request = Request.Builder()
            .url(url)
            .withMediaServerAuth(DEFAULT_DEVICE_ID)
            .header("Accept", "application/json")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error(response.errorMessage())
            json.decodeFromString(JellyfinPublicInfo.serializer(), response.body?.string().orEmpty())
        }
    }.getOrNull()

    private fun quickConnectEnabled(baseUrl: String): Boolean {
        val request = Request.Builder()
            .url(ServerUrlNormalizer.join(baseUrl, "QuickConnect/Enabled"))
            .withMediaServerAuth(DEFAULT_DEVICE_ID)
            .header("Accept", "application/json")
            .get()
            .build()
        probeClient.newCall(request).execute().use { response ->
            if (response.code == 404) return false
            if (!response.isSuccessful) error(response.errorMessage())
            return response.body?.string()?.trim().equals("true", ignoreCase = true)
        }
    }

    private fun fetchCounts(config: JellyfinConfig, token: String): Int? = runCatching {
        val userId = config.userId ?: return null
        val url = HttpUrl.Builder()
            .scheme(scheme(config.serverUrl))
            .host(host(config.serverUrl))
            .port(port(config.serverUrl))
            .encodedPath(basePath(config.serverUrl) + "/Items/Counts")
            .addQueryParameter("userId", userId)
            .build()
        json.decodeFromString(JellyfinCounts.serializer(), execute(url, config, token)).songCount
    }.getOrNull()

    private fun execute(url: HttpUrl, config: JellyfinConfig, token: String): String {
        val request = Request.Builder()
            .url(url)
            .withMediaServerAuth(deviceOf(config.deviceId), token)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error(response.errorMessage())
            return response.body?.string().orEmpty()
        }
    }

    private fun <T> executeJson(request: Request, deserializer: DeserializationStrategy<T>): T {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error(response.errorMessage())
            return json.decodeFromString(deserializer, response.body?.string().orEmpty())
        }
    }

    private fun Response.errorMessage(): String {
        val detail = runCatching { peekBody(512).string().trim() }.getOrNull().orEmpty()
        return if (detail.isBlank()) "HTTP $code" else "HTTP $code: $detail"
    }

    /**
     * Jellyfin 10.11+ (and 12) reject login requests that only carry the legacy
     * `X-Emby-Authorization` header with HTTP 400, because authorization info is then missing
     * `Client`/`Device`/`DeviceId`/`Version` and session creation throws an `ArgumentException`.
     * The modern `Authorization` header is therefore always sent; the legacy header stays for
     * older Jellyfin/Emby versions.
     */
    private fun Request.Builder.withMediaServerAuth(
        deviceId: String,
        token: String? = null,
    ): Request.Builder {
        val value = mediaBrowserAuthorization(deviceId, token)
        return header("Authorization", value)
            .header("X-Emby-Authorization", value)
            .apply { if (!token.isNullOrBlank()) header("X-Emby-Token", token) }
    }

    private fun mediaBrowserAuthorization(deviceId: String, token: String? = null): String =
        buildString {
            append("MediaBrowser Client=\"OpenMusicGuessr\", Device=\"Android\", DeviceId=\"")
            append(deviceId)
            append("\", Version=\"")
            append(BuildConfig.VERSION_NAME)
            append('"')
            if (!token.isNullOrBlank()) {
                append(", Token=\"")
                append(token)
                append('"')
            }
        }

    private fun requireServerUrl(raw: String): String =
        ServerUrlNormalizer.normalize(raw) ?: throw JellyfinInvalidUrlException()

    private fun deviceOf(deviceId: String): String =
        deviceId.takeIf { it.isNotBlank() } ?: DEFAULT_DEVICE_ID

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
            albumArtist = albumArtist,
            album = album,
            year = productionYear,
            durationMs = runTimeTicks?.let { it / 10_000L },
            // Never embed credentials in URLs exposed through MediaSession metadata.
            artworkUrl = null,
            formatHint = container,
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
        private const val DEFAULT_DEVICE_ID = "open-music-guessr"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_JSON_BODY = ByteArray(0).toRequestBody(JSON_MEDIA_TYPE)
    }
}
