package com.openmusicguessr.app.core.source

import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.model.JellyfinConfig
import com.openmusicguessr.app.core.model.SourceAvailability
import com.openmusicguessr.app.core.model.StreamingQuality
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.ScopeKind
import com.openmusicguessr.app.core.source.jellyfin.JellyfinMusicSource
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

                    path == "/Users/Me" -> MockResponse().setBody("""{"Id":"user1","Name":"marc"}""")
                    path == "/System/Info/Public" -> MockResponse().setBody(
                        """{"Id":"srv-1","ServerName":"Home Jellyfin","Version":"10.9.11"}""",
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
                            "Album":"Back in Black","ProductionYear":1980,"RunTimeTicks":3120000000}""",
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
    fun `signs in with password and sends emby authorization header`() = runTest {
        val result = source.signInWithPassword(config.serverUrl, "marc", "secret")
        assertTrue(result.isSuccess)
        val session = result.getOrThrow()
        assertEquals("token-123", session.accessToken)
        assertEquals("user1", session.userId)

        val request = server.takeRequest()
        assertEquals("/Users/AuthenticateByName", request.path)
        assertTrue(request.getHeader("X-Emby-Authorization")!!.contains("Client=\"OpenMusicGuessr\""))
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"Username\":\"marc\""))
        assertTrue(body.contains("\"Pw\":\"secret\""))
    }

    @Test
    fun `search parses items and forwards auth token`() = runTest {
        val result = source.searchTracks(
            com.openmusicguessr.app.core.source.api.TrackSearchQuery(
                title = "Hells Bells",
                artist = "AC/DC",
            ),
        )
        val tracks = result.getOrThrow()
        assertEquals(2, tracks.size)
        assertEquals("Hells Bells", tracks[0].title)
        assertEquals("AC/DC", tracks[0].artist)
        assertEquals(1980, tracks[0].year)
        assertEquals(312_000L, tracks[0].durationMs)

        val request = server.takeRequest()
        assertEquals("token-abc", request.getHeader("X-Emby-Token"))
        org.junit.Assert.assertNull(request.requestUrl?.queryParameter("ParentId"))
        assertEquals("Audio", request.requestUrl?.queryParameter("IncludeItemTypes"))
        assertEquals("true", request.requestUrl?.queryParameter("Recursive"))
    }

    @Test
    fun `search honors scope parent id`() = runTest {
        config = config.copy(scopeId = "lib1")
        source.searchTracks(
            com.openmusicguessr.app.core.source.api.TrackSearchQuery(title = "Hells Bells", artist = "AC/DC"),
        )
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
    fun `direct stream url contains static flag and token`() = runTest {
        val media = source.resolvePlaybackMedia("item1").getOrThrow()
        assertTrue(media.uri.contains("/Audio/item1/stream"))
        assertTrue(media.uri.contains("static=true"))
        assertTrue(media.uri.contains("api_key=token-abc"))
        assertEquals("token-abc", media.headers["X-Emby-Token"])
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

    @Test
    fun `api key login uses token header and public server info`() = runTest {
        val result = source.signInWithApiKey(config.serverUrl, "api-key-xyz")
        val session = result.getOrThrow()
        assertEquals("api-key-xyz", session.accessToken)
        assertEquals("user1", session.userId)
        assertEquals("srv-1", session.serverId)
        val first = server.takeRequest()
        assertEquals("api-key-xyz", first.getHeader("X-Emby-Token"))
    }
}
