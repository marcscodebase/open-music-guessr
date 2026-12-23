package com.openmusicguessr.app.core.source

import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.model.OfflineDownloadQuality
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.StreamingQuality
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.ScopeKind
import com.openmusicguessr.app.core.source.api.TrackSearchQuery
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
import com.openmusicguessr.app.core.source.jellyfin.JellyfinQuickConnectDisabledException
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JellyfinMusicSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var configStore: SourceConfigStore
    private lateinit var source: JellyfinMusicSource
    private var config = JellyfinConfig()

    private val itemsJson = """
        {"Items":[
          {"Id":"item1","Name":"Hells Bells","Artists":["AC/DC"],"Album":"Back in Black",
           "ProductionYear":1980,"RunTimeTicks":3120000000},
          {"Id":"item2","Name":"Hells Bells (Live)","Artists":["AC/DC"],"ProductionYear":1980,
           "RunTimeTicks":3000000000}
        ],"TotalRecordCount":2}
    """.trimIndent()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                val query = request.requestUrl?.queryParameter("IncludeItemTypes").orEmpty()
                return when {
                    path == "/Users/AuthenticateByName" -> MockResponse().setBody(
                        """{"AccessToken":"token-123","ServerId":"srv-1","User":{"Id":"user1","Name":"marc"}}""",
                    )

                    path == "/Users/AuthenticateWithQuickConnect" -> MockResponse().setBody(
                        """{"AccessToken":"token-qc","ServerId":"srv-1","User":{"Id":"user1","Name":"marc"}}""",
                    )

                    path == "/QuickConnect/Enabled" -> MockResponse().setBody("true")
                    path == "/QuickConnect/Initiate" -> MockResponse().setBody(
                        """{"Secret":"qc-secret","Code":"123456","Authenticated":false}""",
                    )

                    path == "/QuickConnect/Connect" -> MockResponse().setBody(
                        """{"Secret":"qc-secret","Code":"123456","Authenticated":true}""",
                    )

                    path == "/System/Info/Public" -> MockResponse().setBody(
                        """{"Id":"srv-1","ServerName":"Home Jellyfin","Version":"10.11.6"}""",
                    )

                    path == "/Items/Counts" -> MockResponse().setBody("""{"SongCount":308}""")
                    path == "/Users/user1/Views" -> MockResponse().setBody(
                        """{"Items":[{"Id":"lib1","Name":"Music","CollectionType":"music"}]}""",
                    )

                    path == "/Users/user1/Items" && query == "Playlist" -> MockResponse().setBody(
                        """{"Items":[{"Id":"pl1","Name":"Hitster Rock"}]}""",
                    )

                    path == "/Users/user1/Items" -> MockResponse().setBody(itemsJson)
                    path.startsWith("/Users/user1/Items/") -> MockResponse().setBody(
                        """{"Id":"item1","Name":"Hells Bells","Artists":["AC/DC"],
                            "Album":"Back in Black","ProductionYear":1980,"RunTimeTicks":3120000000,
                            "Container":"flac"}""",
                    )

                    path.startsWith("/Audio/") -> MockResponse().setBody("audio-bytes")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        config = JellyfinConfig(
            serverUrl = server.url("/").toString().trimEnd('/'),
            username = "marc",
            userId = "user1",
            serverId = "srv-1",
            deviceId = "device-1",
        )
        configStore = mockk(relaxed = true)
        coEvery { configStore.getJellyfinConfig() } answers { config }
        coEvery { configStore.getJellyfinAccessToken() } returns "token-abc"
        coEvery { configStore.getJellyfinApiKey() } returns null

        source = JellyfinMusicSource(
            client = OkHttpClient(),
            json = Json { ignoreUnknownKeys = true },
            sourceConfigStore = configStore,
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `signs in with password using modern authorization header`() = runTest {
        val result = source.signInWithPassword(config.serverUrl, "marc", "secret", "device-1")
        assertTrue(result.isSuccess)
        val session = result.getOrThrow()
        assertEquals("token-123", session.accessToken)
        assertEquals("user1", session.userId)
        assertEquals("marc", session.userName)
        assertEquals("Home Jellyfin", session.serverName)

        val request = server.takeRequest()
        assertEquals("/Users/AuthenticateByName", request.path)
        // Jellyfin 10.11+/12 reject requests that only send the legacy header with HTTP 400.
        val authorization = request.getHeader("Authorization").orEmpty()
        assertTrue(authorization.startsWith("MediaBrowser "))
        assertTrue(authorization.contains("Client=\"OpenMusicGuessr\""))
        assertTrue(authorization.contains("DeviceId=\"device-1\""))
        assertEquals(authorization, request.getHeader("X-Emby-Authorization"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"Username\":\"marc\""))
        assertTrue(body.contains("\"Pw\":\"secret\""))
    }

    @Test
    fun `resolves scheme-less server url to plain http when https is unavailable`() = runTest {
        val url = server.url("/")
        val schemeLess = "${url.host}:${url.port}"
        val resolved = source.resolveServerUrl(schemeLess).getOrThrow()
        assertEquals("http://${url.host}:${url.port}", resolved)
    }

    @Test
    fun `keeps explicit scheme untouched`() = runTest {
        val resolved = source.resolveServerUrl(config.serverUrl).getOrThrow()
        assertEquals(config.serverUrl, resolved)
    }

    @Test
    fun `quick connect initiate poll and redeem returns session`() = runTest {
        val pairing = source.initiateQuickConnect(config.serverUrl, "device-1").getOrThrow()
        assertEquals("123456", pairing.code)
        assertEquals("qc-secret", pairing.secret)

        assertTrue(source.pollQuickConnect(config.serverUrl, pairing.secret, "device-1").getOrThrow())

        val session = source.authenticateWithQuickConnect(
            config.serverUrl,
            pairing.secret,
            "device-1",
        ).getOrThrow()
        assertEquals("token-qc", session.accessToken)
        assertEquals("user1", session.userId)

        assertEquals("/QuickConnect/Enabled", server.takeRequest().path)

        val initiate = server.takeRequest()
        assertEquals("/QuickConnect/Initiate", initiate.path)
        assertTrue(initiate.getHeader("Authorization").orEmpty().startsWith("MediaBrowser "))

        val poll = server.takeRequest()
        assertEquals("/QuickConnect/Connect", poll.requestUrl?.encodedPath)
        assertEquals("qc-secret", poll.requestUrl?.queryParameter("Secret"))

        val redeem = server.takeRequest()
        assertEquals("/Users/AuthenticateWithQuickConnect", redeem.path)
        assertTrue(redeem.body.readUtf8().contains("\"Secret\":\"qc-secret\""))
    }

    @Test
    fun `quick connect fails clearly when disabled on the server`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                "/QuickConnect/Enabled" -> MockResponse().setBody("false")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val result = source.initiateQuickConnect(config.serverUrl, "device-1")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is JellyfinQuickConnectDisabledException)
    }

    @Test
    fun `search parses items and forwards auth token as header`() = runTest {
        val result = source.searchTracks(TrackSearchQuery(title = "Hells Bells", artist = "AC/DC"))
        val tracks = result.getOrThrow()
        assertEquals(2, tracks.size)
        assertEquals("Hells Bells", tracks[0].title)
        assertEquals("AC/DC", tracks[0].artist)
        assertEquals(1980, tracks[0].year)
        assertEquals(312_000L, tracks[0].durationMs)

        val request = server.takeRequest()
        assertTrue(request.getHeader("Authorization").orEmpty().contains("Token=\"token-abc\""))
        assertEquals("token-abc", request.getHeader("X-Emby-Token"))
        assertNull(request.requestUrl?.queryParameter("ParentId"))
        assertEquals("Audio", request.requestUrl?.queryParameter("IncludeItemTypes"))
        assertEquals("true", request.requestUrl?.queryParameter("Recursive"))
    }

    @Test
    fun `search honors scope parent id`() = runTest {
        config = config.copy(scopeId = "lib1")
        source.searchTracks(TrackSearchQuery(title = "Hells Bells", artist = "AC/DC"))
        val request = server.takeRequest()
        assertEquals("lib1", request.requestUrl?.queryParameter("ParentId"))
    }

    @Test
    fun `get track by id parses a single item`() = runTest {
        val track = source.getTrackById("item1").getOrThrow()
        assertEquals("Hells Bells", track?.title)
        assertEquals(1980, track?.year)
    }

    @Test
    fun `direct stream url carries no token but sends auth headers`() = runTest {
        val media = source.resolvePlaybackMedia("item1").getOrThrow()
        assertTrue(media.uri.contains("/Audio/item1/stream"))
        assertTrue(media.uri.contains("static=true"))
        assertFalse(media.uri.contains("api_key"))
        assertFalse(media.uri.contains("token-abc"))
        val authorization = media.headers["Authorization"].orEmpty()
        assertTrue(authorization.contains("Token=\"token-abc\""))
        assertEquals("token-abc", media.headers["X-Emby-Token"])
        // toString() must never leak tokens into logs.
        assertFalse(media.toString().contains("token-abc"))
    }

    @Test
    fun `transcoded stream url contains bitrate and universal endpoint`() = runTest {
        config = config.copy(quality = StreamingQuality.MP3_192)
        val media = source.resolvePlaybackMedia("item1").getOrThrow()
        assertTrue(media.uri.contains("/Audio/item1/universal"))
        assertTrue(media.uri.contains("MaxStreamingBitrate=192000"))
        assertTrue(media.uri.contains("TranscodingContainer=mp3"))
    }

    @Test
    fun `download media keeps the original file when quality is original`() = runTest {
        val media = source.resolveDownloadMedia("item1", OfflineDownloadQuality.ORIGINAL, null)
            .getOrThrow()
        assertTrue(media.uri.contains("/Audio/item1/stream"))
        assertTrue(media.uri.contains("static=true"))
        assertFalse(media.uri.contains("token-abc"))
        assertNull(media.mimeTypeHint)
        assertEquals("flac", media.fileExtensionHint)
        assertEquals("token-abc", media.headers["X-Emby-Token"])
        assertFalse(media.toString().contains("token-abc"))
    }

    @Test
    fun `download media transcodes to mp3 with the selected bitrate`() = runTest {
        val media = source.resolveDownloadMedia("item1", OfflineDownloadQuality.MP3_320, null)
            .getOrThrow()
        assertTrue(media.uri.contains("/Audio/item1/universal"))
        assertTrue(media.uri.contains("MaxStreamingBitrate=320000"))
        assertTrue(media.uri.contains("AudioCodec=mp3"))
        assertEquals("audio/mpeg", media.mimeTypeHint)
        assertEquals("mp3", media.fileExtensionHint)
        assertFalse(media.uri.contains("token-abc"))
    }

    @Test
    fun `download media uses the search container hint without another request`() = runTest {
        val media = source.resolveDownloadMedia(
            "item1",
            OfflineDownloadQuality.ORIGINAL,
            formatHint = "flac",
        ).getOrThrow()
        assertEquals("flac", media.fileExtensionHint)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `test connection reports server info and song count`() = runTest {
        val result = source.testConnection()
        assertTrue(result is ConnectionTestResult.Success)
        val success = result as ConnectionTestResult.Success
        assertEquals(308, success.trackCount)
        assertTrue(success.serverInfo.contains("Home Jellyfin"))
        assertEquals(SourceAvailability.ONLINE, source.status.value.availability)
    }

    @Test
    fun `list scope filters returns music libraries and playlists`() = runTest {
        val scopes = source.listScopeFilters().getOrThrow()
        assertEquals(2, scopes.size)
        assertEquals(ScopeKind.LIBRARY, scopes[0].kind)
        assertEquals("Music", scopes[0].name)
        assertEquals(ScopeKind.PLAYLIST, scopes[1].kind)
        assertEquals("Hitster Rock", scopes[1].name)
    }
}
