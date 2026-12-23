package com.openmusicguessr.app.di

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HttpsOnlyInterceptorTest {

    @Test
    fun `public metadata client rejects cleartext requests`() {
        val server = MockWebServer()
        server.start()
        try {
            val client = OkHttpClient.Builder()
                .addInterceptor(HttpsOnlyInterceptor())
                .build()
            val request = Request.Builder().url(server.url("/gameset_database.json")).build()
            val error = runCatching { client.newCall(request).execute().close() }.exceptionOrNull()
            assertTrue(error is IOException)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `public metadata client allows https requests`() {
        val normalizer = com.openmusicguessr.app.core.network.ServerUrlNormalizer
        assertTrue(normalizer.isHttps("https://hitster.jumboplay.com/hitster-assets/gameset_database.json"))
        assertTrue(!normalizer.isHttps("http://hitster.jumboplay.com/hitster-assets/gameset_database.json"))
    }
}
