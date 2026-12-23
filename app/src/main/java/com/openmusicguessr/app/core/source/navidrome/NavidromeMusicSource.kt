package com.openmusicguessr.app.core.source.navidrome

import com.openmusicguessr.app.R
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.ApplicationScope
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.model.NavidromeConfig
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.SourceStatus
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NavidromeMusicSource @Inject constructor(
    @param:MediaServerClient private val client: OkHttpClient,
    private val json: Json,
    private val sourceConfigStore: SourceConfigStore,
    @param:ApplicationScope appScope: CoroutineScope,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) : MusicSource {

    override val id = MusicSourceId(ID)
    override val displayNameRes: Int = R.string.source_navidrome
    override val capabilities: Set<SourceCapability> = setOf(
        SourceCapability.REQUIRES_NETWORK,
        SourceCapability.SUPPORTS_PLAYLIST_FILTER,
        SourceCapability.SUPPORTS_TRANSCODING,
    )

    private val _status = MutableStateFlow(SourceStatus())
    override val status: StateFlow<SourceStatus> = _status.asStateFlow()

    override val isConfigured: Flow<Boolean> = sourceConfigStore.navidromeConfig
        .map { it.isConfigured }

    private val playlistMutex = Mutex()
    private val playlistCache = mutableMapOf<String, List<SourceTrack>>()

    init {
        appScope.launch {
            sourceConfigStore.navidromeConfig
                .map { it.playlistId }
                .distinctUntilChanged()
                .collect {
                    playlistMutex.withLock { playlistCache.clear() }
                }
        }
    }

    suspend fun signInWithPassword(
        serverUrl: String,
        username: String,
        password: String,
    ): Result<String> = withContext(ioDispatcher) {
        runCatching {
            val normalized = ServerUrlNormalizer.normalize(serverUrl)
                ?: error("Invalid server URL")
            val credentials = SubsonicAuth.create(username, password)
            val body = execute(normalized, "rest/ping.view", credentials)
            val root = subsonicRoot(body)
            val version = root["version"]?.jsonPrimitive?.contentOrNull
                ?: root["serverVersion"]?.jsonPrimitive?.contentOrNull
            version ?: "Navidrome"
        }
    }

    override suspend fun testConnection(): ConnectionTestResult = withContext(ioDispatcher) {
        _status.value = SourceStatus(SourceAvailability.CONNECTING)
        val config = sourceConfigStore.getNavidromeConfig()
        val password = sourceConfigStore.getNavidromePassword()
        if (!config.isConfigured || password.isNullOrBlank()) {
            _status.value = SourceStatus(SourceAvailability.NOT_CONFIGURED)
            return@withContext ConnectionTestResult.Failure("Navidrome is not configured")
        }
        runCatching {
            val body = execute(
                config.serverUrl,
                "rest/ping.view",
                SubsonicAuth.create(config.username, password),
            )
            val root = subsonicRoot(body)
            val version = root["version"]?.jsonPrimitive?.contentOrNull
                ?: root["serverVersion"]?.jsonPrimitive?.contentOrNull
            val info = "Navidrome" + (version?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
            _status.value = SourceStatus(SourceAvailability.ONLINE, detail = info)
            ConnectionTestResult.Success(info, null)
        }.getOrElse { error ->
            _status.value = SourceStatus(SourceAvailability.OFFLINE, detail = error.message)
            ConnectionTestResult.Failure(error.message ?: "Connection failed", error.message)
        }
    }

    override suspend fun searchTracks(query: TrackSearchQuery): Result<List<SourceTrack>> =
        withContext(ioDispatcher) {
            runCatching {
                val (config, password) = credentials()
                val playlistId = config.playlistId?.takeIf { it.isNotBlank() }
                if (playlistId != null) {
                    val entries = playlistEntries(config, password, playlistId)
                    val filtered = filterLocally(entries, query)
                    if (filtered.isNotEmpty() || !config.searchWholeServerFallback) {
                        filtered
                    } else {
                        searchServer(config, password, query)
                    }
                } else {
                    searchServer(config, password, query)
                }
            }
        }

    override suspend fun getTrackById(trackId: String): Result<SourceTrack?> = withContext(ioDispatcher) {
        runCatching {
            val (config, password) = credentials()
            val credentials = SubsonicAuth.create(config.username, password)
            val url = buildUrl(
                config = config,
                endpoint = "rest/getSong.view",
                credentials = credentials,
                extra = mapOf("id" to trackId),
            )
            val root = subsonicRoot(execute(url))
            (root["song"] as? JsonObject)?.toTrackOrNull()
        }
    }

    override suspend fun resolvePlaybackMedia(trackId: String): Result<PlaybackMedia> =
        withContext(ioDispatcher) {
            runCatching {
                val (config, password) = credentials()
                val credentials = SubsonicAuth.create(config.username, password)
                val extra = mutableMapOf("id" to trackId)
                config.format.formatParam?.let { extra["format"] = it }
                config.format.maxBitrateKbps?.let { extra["maxBitRate"] = it.toString() }
                val url = buildUrl(
                    config = config,
                    endpoint = "rest/stream.view",
                    credentials = credentials,
                    extra = extra,
                )
                PlaybackMedia(
                    uri = url.toString(),
                    mimeTypeHint = "audio/*",
                    isLocal = false,
                )
            }
        }

    override suspend fun listScopeFilters(): Result<List<SourceScopeFilter>> = withContext(ioDispatcher) {
        runCatching {
            val (config, password) = credentials()
            val credentials = SubsonicAuth.create(config.username, password)
            val url = buildUrl(
                config = config,
                endpoint = "rest/getPlaylists.view",
                credentials = credentials,
            )
            val root = subsonicRoot(execute(url))
            val playlists = (root["playlists"] as? JsonObject)?.get("playlist") as? JsonArray
            playlists.orEmpty().mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val playlistId = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                SourceScopeFilter(
                    id = playlistId,
                    name = obj["name"]?.jsonPrimitive?.contentOrNull ?: playlistId,
                    kind = ScopeKind.PLAYLIST,
                )
            }
        }
    }

    private suspend fun credentials(): Pair<NavidromeConfig, String> {
        val config = sourceConfigStore.getNavidromeConfig()
        val password = sourceConfigStore.getNavidromePassword()
        require(config.isConfigured) { "Navidrome is not configured" }
        require(!password.isNullOrBlank()) { "Navidrome credentials missing" }
        return config to password
    }

    private suspend fun playlistEntries(
        config: NavidromeConfig,
        password: String,
        playlistId: String,
    ): List<SourceTrack> = playlistMutex.withLock {
        playlistCache[playlistId]?.let { return@withLock it }
        val credentials = SubsonicAuth.create(config.username, password)
        val url = buildUrl(
            config = config,
            endpoint = "rest/getPlaylist.view",
            credentials = credentials,
            extra = mapOf("id" to playlistId),
        )
        val root = subsonicRoot(execute(url))
        val entries = (root["playlist"] as? JsonObject)?.get("entry") as? JsonArray
        val tracks = entries.orEmpty().mapNotNull { it.toTrackOrNull() }
        playlistCache[playlistId] = tracks
        tracks
    }

    private suspend fun searchServer(
        config: NavidromeConfig,
        password: String,
        query: TrackSearchQuery,
    ): List<SourceTrack> {
        val credentials = SubsonicAuth.create(config.username, password)
        val url = buildUrl(
            config = config,
            endpoint = "rest/search3.view",
            credentials = credentials,
            extra = mapOf(
                "query" to "${query.artist} ${query.title}".trim(),
                "songCount" to query.limit.toString(),
                "artistCount" to "0",
                "albumCount" to "0",
            ),
        )
        val root = subsonicRoot(execute(url))
        val songs = (root["searchResult3"] as? JsonObject)?.get("song") as? JsonArray
        return songs.orEmpty().mapNotNull { it.toTrackOrNull() }
    }

    private fun filterLocally(entries: List<SourceTrack>, query: TrackSearchQuery): List<SourceTrack> {
        val tokens = "${query.artist} ${query.title}".lowercase()
            .split(' ')
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        return entries.asSequence()
            .map { track ->
                val haystack = "${track.title} ${track.artist}".lowercase()
                track to tokens.count { haystack.contains(it) }
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(query.limit)
            .map { it.first }
            .toList()
    }

    private fun execute(serverUrl: String, endpoint: String, credentials: SubsonicCredentials): String {
        val config = NavidromeConfig(serverUrl = serverUrl)
        val url = buildUrl(config, endpoint, credentials)
        return execute(url)
    }

    private fun execute(url: HttpUrl): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "OpenMusicGuessr")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body?.string().orEmpty()
        }
    }

    private fun subsonicRoot(body: String): JsonObject {
        val root = json.parseToJsonElement(body).jsonObject["subsonic-response"]?.jsonObject
            ?: error("Invalid Subsonic response")
        val status = root["status"]?.jsonPrimitive?.contentOrNull
        if (!status.equals("ok", ignoreCase = true)) {
            val error = root["error"] as? JsonObject
            val code = error?.get("code")?.jsonPrimitive?.contentOrNull
            val message = error?.get("message")?.jsonPrimitive?.contentOrNull
            error("Subsonic error ${code ?: ""}: ${message ?: status ?: "unknown"}")
        }
        return root
    }

    private fun buildUrl(
        config: NavidromeConfig,
        endpoint: String,
        credentials: SubsonicCredentials,
        extra: Map<String, String> = emptyMap(),
    ): HttpUrl {
        val uri = runCatching { java.net.URI(config.serverUrl) }.getOrNull()
            ?: error("Invalid server URL")
        val scheme = if (uri.scheme.equals("http", ignoreCase = true)) "http" else "https"
        val port = if (uri.port in 1..65535) uri.port else if (scheme == "http") 80 else 443
        val basePath = uri.path.orEmpty().trimEnd('/')
        val endpointPath = endpoint.trimStart('/')
        val builder = HttpUrl.Builder()
            .scheme(scheme)
            .host(uri.host ?: error("Invalid server URL"))
            .port(port)
            .encodedPath("$basePath/$endpointPath")
        SubsonicAuth.authParams(credentials).forEach { (key, value) ->
            builder.addQueryParameter(key, value)
        }
        extra.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun kotlinx.serialization.json.JsonElement.toTrackOrNull(): SourceTrack? {
        val obj = this as? JsonObject ?: return null
        val trackId = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return null
        val durationSeconds = obj["duration"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        return SourceTrack(
            sourceId = this@NavidromeMusicSource.id,
            trackId = trackId,
            title = title,
            artist = obj["artist"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            album = obj["album"]?.jsonPrimitive?.contentOrNull,
            year = obj["year"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
            durationMs = durationSeconds?.let { it * 1000L },
        )
    }

    companion object {
        const val ID = "navidrome"
    }
}
