package com.openmusicguessr.app.core.hitster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpotifyEmbedMetadataClientTest {

    private val client = SpotifyEmbedMetadataClient(
        client = okhttp3.OkHttpClient(),
        json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true },
        ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
    )

    @Test
    fun `parses __NEXT_DATA__ entity metadata`() {
        val html = """
            <!DOCTYPE html>
            <html><head><title>Spotify Embed</title></head>
            <body>
            <script id="__NEXT_DATA__" type="application/json">{
              "props": {
                "pageProps": {
                  "state": {
                    "data": {
                      "entity": {
                        "name": "Figure It Out",
                        "artists": [{"name": "Royal Blood"}],
                        "releaseDate": {"isoString": "2014-08-22"},
                        "duration": 183602
                      }
                    }
                  }
                }
              }
            }</script>
            </body></html>
        """.trimIndent()

        val metadata = client.parseEmbedHtml(html)
        assertEquals("Figure It Out", metadata?.title)
        assertEquals("Royal Blood", metadata?.artist)
        assertEquals(2014, metadata?.year)
        assertEquals(183602L, metadata?.durationMs)
    }

    @Test
    fun `joins multiple artists`() {
        val html = """
            <script id="__NEXT_DATA__" type="application/json">{
              "props": {"pageProps": {"state": {"data": {"entity": {
                "name": "Under Pressure",
                "artists": [{"name": "Queen"}, {"name": "David Bowie"}],
                "releaseDate": {"isoString": "1981-10-26"},
                "duration": 248000
              }}}}}
            }</script>
        """.trimIndent()

        val metadata = client.parseEmbedHtml(html)
        assertEquals("Queen, David Bowie", metadata?.artist)
        assertEquals(1981, metadata?.year)
    }

    @Test
    fun `returns null when next data script is missing or malformed`() {
        assertNull(client.parseEmbedHtml("<html><body>No metadata</body></html>"))
        assertNull(client.parseEmbedHtml("""<script id="__NEXT_DATA__">{invalid</script>"""))
        assertNull(client.parseEmbedHtml("""<script id="__NEXT_DATA__">{"props":{}}</script>"""))
    }

    @Test
    fun `parses oembed fallback`() {
        val metadata = client.parseOEmbed(
            """{"title":"Figure It Out","author_name":"Royal Blood","thumbnail_url":"https://i.scdn.co/image/abc"}""",
        )
        assertEquals("Figure It Out", metadata?.title)
        assertEquals("Royal Blood", metadata?.artist)
        assertEquals("https://i.scdn.co/image/abc", metadata?.artworkUrl)
        assertNull(metadata?.year)
    }

    @Test
    fun `oembed without title is rejected`() {
        assertNull(client.parseOEmbed("""{"author_name":"Nobody"}"""))
        assertNull(client.parseOEmbed("not json"))
    }
}
