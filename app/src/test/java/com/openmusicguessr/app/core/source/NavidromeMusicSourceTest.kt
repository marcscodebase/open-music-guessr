package com.openmusicguessr.app.core.source

import com.openmusicguessr.app.core.datastore.SourceConfigStore
import com.openmusicguessr.app.core.model.NavidromeConfig
import com.openmusicguessr.app.core.model.NavidromeFormat
import com.openmusicguessr.app.core.source.api.ConnectionTestResult
import com.openmusicguessr.app.core.source.api.ScopeKind
import com.openmusicguessr.app.core.source.navidrome.NavidromeMusicSource
import com.openmusicguessr.app.core.source.navidrome.SubsonicAuth
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NavidromeMusicSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var configStore: SourceConfigStore
    private lateinit var source: NavidromeMusicSource
    private var config = NavidromeConfig()
    private var password = "secret"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                return when (path) {
                    "/rest/ping.view" -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome"}}""",
                    )

                    "/rest/search3.view" -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","version":"1.16.1",
                           "searchResult3":{"song":[
                             {"id":"s1","title":"Hells Bells","artist":"AC/DC","album":"Back in Black","year":1980,"duration":312},
                             {"id":"s2","title":"Purple Rain","artist":"Prince","year":1984,"duration":520}
                           ]}}}""",
                    )

                    "/rest/getSong.view" -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","song":
                           {"id":"s1","title":"Hells Bells","artist":"AC/DC","year":1980,"duration":312}}}""",
                    )

                    "/rest/getPlaylists.view" -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","playlists":{"playlist":[
                           {"id":"p1","name":"Hitster Rock"}
                        ]}}}""",
                    )

                    "/rest/getPlaylist.view" -> MockResponse().setBody(
                        """{"subsonic-response":{"status":"ok","playlist":{"entry":[
                           {"id":"s1","title":"Hells Bells","artist":"AC/DC","year":1980,"duration":312},
                           {"id":"s2","title":"Purple Rain","artist":"Prince","year":1984,"duration":520}
                        ]}}}""",
                    )

                    "/rest/stream.view" -> MockResponse().setBody("audio")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        config = NavidromeConfig(
            serverUrl = server.url("/").toString().trimEnd('/'),
            username = "marc",
        )
        configStore = mockk(relaxed = true)
        coEvery { configStore.getNavidromeConfig() } answers { config }
        coEvery { configStore.getNavidromePassword() } answers { password }
        every { configStore.navidromeConfig } returns flowOf(NavidromeConfig())
        source = NavidromeMusicSource(
            client = OkHttpClient(),
            json = Json { ignoreUnknownKeys = true },
            sourceConfigStore = configStore,
            appScope = CoroutineScope(Dispatchers.Unconfined),
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `sign in pings server and returns version`() = runTest {
        val result = source.signInWithPassword(config.serverUrl, "marc", "secret")
        assertTrue(result.isSuccess)
        assertEquals("1.16.1", result.getOrThrow())
        val request = server.takeRequest()
        assertEquals("marc", request.requestUrl?.queryParameter("u"))
        assertEquals("1.16.1", request.requestUrl?.queryParameter("v"))
        assertEquals("OpenMusicGuessr", request.requestUrl?.queryParameter("c"))
        val salt = request.requestUrl?.queryParameter("s")
        assertNotNull(salt)
        assertEquals(SubsonicAuth.md5Hex("secret$salt"), request.requestUrl?.queryParameter("t"))
        assertTrue(request.requestUrl?.queryParameter("t") != "secret")
    }

    @Test
    fun `search parses songs and uses salted auth`() = runTest {
        val tracks = source.searchTracks(
            com.openmusicguessr.app.core.source.api.TrackSearchQuery(
                title = "Hells Bells",
                artist = "AC/DC",
            ),
        ).getOrThrow()
        assertEquals(2, tracks.size)
        assertEquals("Hells Bells", tracks[0].title)
        assertEquals("AC/DC", tracks[0].artist)
        assertEquals(312_000L, tracks[0].durationMs)

        val request = server.takeRequest()
        val salt = request.requestUrl?.queryParameter("s").orEmpty()
        assertEquals(SubsonicAuth.md5Hex("secret$salt"), request.requestUrl?.queryParameter("t"))
    }

    @Test
    fun `get track by id parses song`() = runTest {
        val track = source.getTrackById("s1").getOrThrow()
        assertEquals("Hells Bells", track?.title)
        assertEquals(1980, track?.year)
    }

    @Test
    fun `stream url contains format bitrate and fresh auth`() = runTest {
        config = config.copy(format = NavidromeFormat.MP3_192)
        val media = source.resolvePlaybackMedia("s1").getOrThrow()
        val url = media.uri.toHttpUrlOrNull() ?: error("invalid url")
        assertEquals("/rest/stream.view", url.encodedPath)
        assertEquals("mp3", url.queryParameter("format"))
        assertEquals("192", url.queryParameter("maxBitRate"))
        val salt = url.queryParameter("s").orEmpty()
        assertEquals(SubsonicAuth.md5Hex("secret$salt"), url.queryParameter("t"))
    }

    @Test
    fun `test connection reports navidrome`() = runTest {
        val result = source.testConnection()
        assertTrue(result is ConnectionTestResult.Success)
        assertTrue((result as ConnectionTestResult.Success).serverInfo.contains("1.16.1"))
    }

    @Test
    fun `list scope filters returns playlists`() = runTest {
        val scopes = source.listScopeFilters().getOrThrow()
        assertEquals(1, scopes.size)
        assertEquals(ScopeKind.PLAYLIST, scopes[0].kind)
        assertEquals("Hitster Rock", scopes[0].name)
    }

    @Test
    fun `playlist filter searches cached playlist entries`() = runTest {
        config = config.copy(playlistId = "p1", playlistName = "Hitster Rock")
        val tracks = source.searchTracks(
            com.openmusicguessr.app.core.source.api.TrackSearchQuery(
                title = "Hells Bells",
                artist = "AC/DC",
            ),
        ).getOrThrow()
        assertEquals(1, tracks.size)
        assertEquals("s1", tracks[0].trackId)
    }
}
