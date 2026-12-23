package com.openmusicguessr.app.core.hitster

import android.content.Context
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.UserPreferences
import io.mockk.coEvery
import io.mockk.every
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GamesetDatabaseClientTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var preferencesStore: UserPreferencesStore
    private lateinit var client: GamesetDatabaseClient
    private var lastSyncEpochMs = 0L
    private var storedEtag: String? = null

    private val databaseJson = """
        {
          "updated_on": "2026-01-01",
          "gamesets": [
            {
              "sku": "aaaa9999",
              "gameset_data": {
                "gameset_language": "Germany",
                "gameset_name": "Hitster Test Edition",
                "cards": [
                  {"CardNumber": "00001", "Spotify": "3MjrueDQKVr6xDDseZwhEd", "ArtistType": "group"}
                ]
              }
            }
          ]
        }
    """.trimIndent()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.requestUrl?.encodedPath == "/gameset_database.json") {
                    return MockResponse()
                        .setHeader("ETag", "\"v1\"")
                        .setBody(databaseJson)
                }
                return MockResponse().setResponseCode(404)
            }
        }
        server.start()

        context = mockk(relaxed = true)
        every { context.filesDir } returns temporaryFolder.newFolder("files")

        preferencesStore = mockk(relaxed = true)
        coEvery { preferencesStore.current() } answers {
            UserPreferences(
                lastGamesetSyncEpochMs = lastSyncEpochMs,
                gamesetEtag = storedEtag,
            )
        }
        coEvery { preferencesStore.setGamesetSync(any(), any()) } answers {
            lastSyncEpochMs = firstArg()
            storedEtag = secondArg()
        }

        client = GamesetDatabaseClient(
            context = context,
            client = OkHttpClient(),
            json = Json { ignoreUnknownKeys = true },
            userPreferencesStore = preferencesStore,
            ioDispatcher = Dispatchers.Unconfined,
        )
        client.databaseUrlOverride = server.url("/gameset_database.json").toString()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `missing cache is fetched lazily before reporting not found`() = runTest {
        val spotifyId = client.findSpotifyTrackId("aaaa9999", "00001")
        assertEquals("3MjrueDQKVr6xDDseZwhEd", spotifyId)
        assertEquals(1, server.requestCount)
        assertTrue(java.io.File(context.filesDir, "gameset_database.json").exists())
        assertTrue(lastSyncEpochMs > 0L)
        assertEquals("\"v1\"", storedEtag)
    }

    @Test
    fun `fresh cache avoids another network request`() = runTest {
        client.findSpotifyTrackId("aaaa9999", "00001")
        client.findSpotifyTrackId("aaaa9999", "00001")
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `stale cache is refreshed before lookup`() = runTest {
        client.findSpotifyTrackId("aaaa9999", "00001")
        lastSyncEpochMs = System.currentTimeMillis() - (8L * 24L * 60L * 60L * 1000L)
        client.findSpotifyTrackId("aaaa9999", "00001")
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `unknown card returns null after fetching`() = runTest {
        assertEquals(null, client.findSpotifyTrackId("aaaa9999", "00002"))
        assertEquals(1, server.requestCount)
    }
}
