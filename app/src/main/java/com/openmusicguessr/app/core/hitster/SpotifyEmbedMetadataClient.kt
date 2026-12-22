package com.openmusicguessr.app.core.hitster

import com.openmusicguessr.app.di.PublicMetadataClient
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import javax.inject.Inject
import javax.inject.Singleton

data class SpotifyTrackMetadata(
    val title: String,
    val artist: String,
    val year: Int? = null,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
)

/**
 * Resolves public Spotify metadata without any login by parsing the embed page's
 * `__NEXT_DATA__` payload, with oEmbed as a fallback.
 * Always uses the direct @PublicMetadataClient (never the WireGuard tunnel).
 */
@Singleton
class SpotifyEmbedMetadataClient @Inject constructor(
    @param:PublicMetadataClient private val client: OkHttpClient,
    private val json: Json,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) {

    suspend fun fetchTrackMetadata(spotifyTrackId: String): Result<SpotifyTrackMetadata?> =
        withContext(ioDispatcher) {
            if (!SPOTIFY_ID.matches(spotifyTrackId)) {
                return@withContext Result.success(null)
            }
            val embed = runCatching { fetchEmbed(spotifyTrackId) }.getOrNull()
            if (embed != null) return@withContext Result.success(embed)
            val oembed = runCatching { fetchOEmbed(spotifyTrackId) }.getOrNull()
            Result.success(oembed)
        }

    fun parseEmbedHtml(html: String): SpotifyTrackMetadata? = runCatching {
        val match = NEXT_DATA.find(html) ?: return null
        val root = json.parseToJsonElement(match.groupValues[1]).jsonObject
        val entity = findEntity(root) ?: return null
        val title = entity["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isEmpty()) return null
        val artists = (entity["artists"] as? JsonArray)
            ?.mapNotNull { artist ->
                (artist as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
            }
            ?.filter { it.isNotEmpty() }
            ?.joinToString(", ")
            .orEmpty()
        val release = entity["releaseDate"] as? JsonObject
        val iso = release?.get("isoString")?.jsonPrimitive?.contentOrNull
        val year = iso?.take(4)?.toIntOrNull()
        val duration = (entity["duration"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        SpotifyTrackMetadata(
            title = title,
            artist = artists,
            year = year,
            durationMs = duration,
        )
    }.getOrNull()

    fun parseOEmbed(jsonText: String): SpotifyTrackMetadata? = runCatching {
        val obj = json.parseToJsonElement(jsonText).jsonObject
        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (title.isEmpty()) return null
        SpotifyTrackMetadata(
            title = title,
            artist = obj["author_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
            artworkUrl = obj["thumbnail_url"]?.jsonPrimitive?.contentOrNull,
        )
    }.getOrNull()

    private fun findEntity(root: JsonObject): JsonObject? {
        val pageProps = root["props"]?.jsonObject?.get("pageProps")?.jsonObject ?: return null
        val state = pageProps["state"]?.jsonObject
        val data = state?.get("data")?.jsonObject ?: pageProps["data"]?.jsonObject
        return data?.get("entity")?.jsonObject
    }

    private fun fetchEmbed(spotifyTrackId: String): SpotifyTrackMetadata? {
        val request = Request.Builder()
            .url("https://open.spotify.com/embed/track/$spotifyTrackId")
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.9,de;q=0.8")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body?.string().orEmpty()
            return parseEmbedHtml(body) ?: error("No metadata in embed page")
        }
    }

    private fun fetchOEmbed(spotifyTrackId: String): SpotifyTrackMetadata? {
        val request = Request.Builder()
            .url("https://open.spotify.com/oembed?url=https://open.spotify.com/track/$spotifyTrackId")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return parseOEmbed(response.body?.string().orEmpty())
        }
    }

    private companion object {
        val SPOTIFY_ID = Regex("^[A-Za-z0-9]{22}$")
        val NEXT_DATA = Regex(
            """<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL),
        )
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    }
}
