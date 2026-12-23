package com.openmusicguessr.app.core.hitster

import android.content.Context
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.CardNumberNormalizer
import com.openmusicguessr.app.di.PublicMetadataClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GamesetDatabaseDto(
    @SerialName("updated_on") val updatedOn: String? = null,
    val gamesets: List<GamesetDto> = emptyList(),
)

@Serializable
data class GamesetDto(
    val sku: String,
    @SerialName("gameset_data") val gamesetData: GamesetDataDto? = null,
)

@Serializable
data class GamesetDataDto(
    @SerialName("gameset_language") val gamesetLanguage: String? = null,
    @SerialName("gameset_name") val gamesetName: String? = null,
    val cards: List<GamesetCardDto> = emptyList(),
)

@Serializable
data class GamesetCardDto(
    @SerialName("CardNumber") val cardNumber: String = "",
    @SerialName("Spotify") val spotify: String? = null,
    @SerialName("ArtistType") val artistType: String? = null,
)

data class GamesetSyncResult(
    val updatedOn: String?,
    val gamesetCount: Int,
    val cardCount: Int,
    val notModified: Boolean,
)

@Singleton
class GamesetDatabaseClient @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:PublicMetadataClient private val client: OkHttpClient,
    private val json: Json,
    private val userPreferencesStore: UserPreferencesStore,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) {

    private val mutex = Mutex()
    private var cached: GamesetDatabaseDto? = null

    /** Test seam so unit tests can point the client at MockWebServer. */
    @Volatile
    internal var databaseUrlOverride: String? = null

    @Volatile
    private var lastSyncAttemptAtMs = 0L

    private val cacheFile: File
        get() = File(context.filesDir, "gameset_database.json")

    private val databaseUrl: String
        get() = databaseUrlOverride ?: DATABASE_URL

    suspend fun sync(force: Boolean = false): Result<GamesetSyncResult> = withContext(ioDispatcher) {
        runCatching {
            val prefs = userPreferencesStore.current()
            val now = System.currentTimeMillis()
            val isFresh = prefs.lastGamesetSyncEpochMs > 0L &&
                now - prefs.lastGamesetSyncEpochMs < SYNC_TTL_MS
            if (!force && isFresh && cacheFile.exists()) {
                val parsed = loadFromDisk() ?: error("Cached database is unreadable")
                return@runCatching parsed.toSyncResult(notModified = true)
            }

            val requestBuilder = Request.Builder()
                .url(databaseUrl)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
            if (!force) {
                prefs.gamesetEtag?.takeIf { it.isNotBlank() }?.let {
                    requestBuilder.header("If-None-Match", it)
                }
            }

            client.newCall(requestBuilder.get().build()).execute().use { response ->
                if (response.code == 304) {
                    val parsed = loadFromDisk() ?: error("Server returned 304 but no cache exists")
                    userPreferencesStore.setGamesetSync(now, prefs.gamesetEtag)
                    return@use parsed.toSyncResult(notModified = true)
                }
                if (!response.isSuccessful) {
                    error("HTTP ${response.code}")
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) error("Empty response body")
                val parsed = json.decodeFromString(GamesetDatabaseDto.serializer(), body)
                writeAtomically(body)
                cached = parsed
                userPreferencesStore.setGamesetSync(now, response.header("ETag"))
                parsed.toSyncResult(notModified = false)
            }
        }
    }

    suspend fun findSpotifyTrackId(sku: String, cardNumber: String): String? = withContext(ioDispatcher) {
        var database = mutex.withLock {
            cached ?: loadFromDisk()?.also { cached = it }
        }

        // Layer 4 must work without a manual "Sync" tap: fetch the Jumbo database on the first
        // unknown card (or after the 7-day TTL) before reporting NOT_FOUND.
        if (database == null || isCacheStale()) {
            val now = System.currentTimeMillis()
            if (now - lastSyncAttemptAtMs >= SYNC_RETRY_BACKOFF_MS) {
                lastSyncAttemptAtMs = now
                val syncResult = runCatching { sync(force = database == null) }
                // Only back off after a failure; a successful refresh must allow later TTL renewals.
                if (syncResult.isSuccess) lastSyncAttemptAtMs = 0L
                database = mutex.withLock {
                    cached ?: loadFromDisk()?.also { cached = it }
                }
            }
        }
        database ?: return@withContext null

        val normalizedNumber = CardNumberNormalizer.normalize(cardNumber)
        val gameset = database.gamesets.firstOrNull { it.sku.equals(sku, ignoreCase = true) }
            ?: return@withContext null
        gameset.gamesetData?.cards?.firstOrNull {
            CardNumberNormalizer.normalize(it.cardNumber) == normalizedNumber
        }?.spotify?.trim()?.takeIf { it.isNotEmpty() }
    }

    private suspend fun isCacheStale(): Boolean {
        val lastSync = userPreferencesStore.current().lastGamesetSyncEpochMs
        return lastSync <= 0L || System.currentTimeMillis() - lastSync >= SYNC_TTL_MS
    }

    suspend fun getGamesetNames(): List<Pair<String, String>> = withContext(ioDispatcher) {
        val database = mutex.withLock { cached ?: loadFromDisk()?.also { cached = it } } ?: return@withContext emptyList()
        database.gamesets.mapNotNull { dto ->
            val name = dto.gamesetData?.gamesetName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            dto.sku to name
        }
    }

    suspend fun clearCache() = withContext(ioDispatcher) {
        mutex.withLock {
            cached = null
            runCatching { cacheFile.delete() }
        }
        Unit
    }

    private fun loadFromDisk(): GamesetDatabaseDto? {
        if (!cacheFile.exists()) return null
        return runCatching {
            json.decodeFromString(
                GamesetDatabaseDto.serializer(),
                cacheFile.readText(Charsets.UTF_8),
            )
        }.getOrNull()
    }

    private fun writeAtomically(body: String) {
        val target = cacheFile
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(body, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            target.writeText(body, Charsets.UTF_8)
            temp.delete()
        }
    }

    private fun GamesetDatabaseDto.toSyncResult(notModified: Boolean) = GamesetSyncResult(
        updatedOn = updatedOn,
        gamesetCount = gamesets.size,
        cardCount = gamesets.sumOf { it.gamesetData?.cards?.size ?: 0 },
        notModified = notModified,
    )

    private companion object {
        const val DATABASE_URL = "https://hitster.jumboplay.com/hitster-assets/gameset_database.json"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
        const val SYNC_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        const val SYNC_RETRY_BACKOFF_MS = 60_000L
    }
}
