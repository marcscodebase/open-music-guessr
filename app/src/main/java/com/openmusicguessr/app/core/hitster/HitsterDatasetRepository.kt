package com.openmusicguessr.app.core.hitster

import android.content.Context
import androidx.room.withTransaction
import com.openmusicguessr.app.BuildConfig
import com.openmusicguessr.app.core.database.AppDatabase
import com.openmusicguessr.app.core.database.CardTrackOverrideDao
import com.openmusicguessr.app.core.database.GamesetEntity
import com.openmusicguessr.app.core.database.ResolvedCardEntity
import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.EditionInfo
import com.openmusicguessr.app.core.model.HitsterCard
import com.openmusicguessr.app.core.model.ResolutionSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.openmusicguessr.app.core.common.AppDispatcher
import com.openmusicguessr.app.core.common.Dispatcher
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HitsterDatasetRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val gamesetDao: com.openmusicguessr.app.core.database.GamesetDao,
    private val resolvedCardDao: com.openmusicguessr.app.core.database.ResolvedCardDao,
    private val cardTrackOverrideDao: CardTrackOverrideDao,
    private val userPreferencesStore: UserPreferencesStore,
    @param:Dispatcher(AppDispatcher.IO) private val ioDispatcher: CoroutineDispatcher,
) {

    private val importMutex = Mutex()
    private var importedThisProcess = false

    val editions: Flow<List<EditionInfo>> = gamesetDao.observeAll().map { list ->
        list.map { entity ->
            EditionInfo(
                sku = entity.sku,
                name = entity.name,
                language = entity.language,
                cardCount = entity.cardCount,
                assetFileName = null,
                source = entity.source,
            )
        }
    }

    suspend fun ensureBundledImported() = importMutex.withLock {
        val currentVersion = userPreferencesStore.current().bundledDatasetVersion
        if (importedThisProcess && currentVersion >= BuildConfig.VERSION_CODE) return@withLock
        if (currentVersion >= BuildConfig.VERSION_CODE && gamesetDao.getAll().isNotEmpty()) {
            importedThisProcess = true
            return@withLock
        }
        withContext(ioDispatcher) {
            importBundledDataset()
        }
        userPreferencesStore.setBundledDatasetVersion(BuildConfig.VERSION_CODE)
        importedThisProcess = true
    }

    private suspend fun importBundledDataset() {
        val playlistsCsv = runCatching {
            context.assets.open("$ASSET_DIR/playlists.csv").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return

        val playlists = CsvMappingImporter.parsePlaylists(playlistsCsv)
        val now = System.currentTimeMillis()

        database.withTransaction {
            resolvedCardDao.deleteBySource(ResolutionSource.BUNDLED_CSV)
            gamesetDao.deleteBySource(ResolutionSource.BUNDLED_CSV)

            for (entry in playlists) {
                val csvText = runCatching {
                    context.assets.open("$ASSET_DIR/${entry.fileName}")
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }
                }.getOrNull() ?: continue

                val edition = CsvMappingImporter.parseEdition(
                    csvText = csvText,
                    fileName = entry.fileName,
                    displayName = entry.gameName.trim(),
                ) ?: continue

                resolvedCardDao.upsertAll(
                    edition.cards.map { card ->
                        ResolvedCardEntity(
                            sku = card.sku,
                            cardNumber = card.cardNumber,
                            title = card.title,
                            artist = card.artist,
                            year = card.year,
                            spotifyTrackId = card.spotifyTrackId,
                            isrc = card.isrc,
                            resolutionSource = ResolutionSource.BUNDLED_CSV,
                            resolvedAtEpochMs = now,
                        )
                    },
                )
                gamesetDao.upsert(
                    GamesetEntity(
                        sku = edition.sku,
                        name = edition.name,
                        language = edition.language,
                        source = ResolutionSource.BUNDLED_CSV,
                        cardCount = edition.cards.size,
                        updatedAtEpochMs = now,
                    ),
                )
            }
        }
    }

    suspend fun getEditions(): List<EditionInfo> = editions.first()

    suspend fun getCard(sku: String, cardNumber: String): HitsterCard? {
        ensureBundledImported()
        val entity = resolvedCardDao.get(sku, cardNumber) ?: return null
        return entity.toModel()
    }

    suspend fun getCardWithoutImport(sku: String, cardNumber: String): HitsterCard? =
        resolvedCardDao.get(sku, cardNumber)?.toModel()

    suspend fun getCards(sku: String): List<HitsterCard> {
        ensureBundledImported()
        return resolvedCardDao.getBySku(sku).map { it.toModel() }
    }

    suspend fun getOverride(
        sku: String,
        cardNumber: String,
        sourceId: String,
    ): com.openmusicguessr.app.core.database.CardTrackOverrideEntity? =
        cardTrackOverrideDao.get(sku, cardNumber, sourceId)

    suspend fun saveOverride(entity: com.openmusicguessr.app.core.database.CardTrackOverrideEntity) =
        cardTrackOverrideDao.upsert(entity)

    suspend fun cacheLiveResolution(card: HitsterCard) {
        resolvedCardDao.upsert(
            ResolvedCardEntity(
                sku = card.sku,
                cardNumber = card.cardNumber,
                title = card.title,
                artist = card.artist,
                year = card.year,
                spotifyTrackId = card.spotifyTrackId,
                isrc = card.isrc,
                resolutionSource = card.resolutionSource,
                resolvedAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun clearResolutionCache() {
        resolvedCardDao.deleteBySource(ResolutionSource.JUMBO_LIVE)
    }

    suspend fun importCustom(text: String): Result<Int> = runCatching {
        ensureBundledImported()
        val trimmed = text.trim()
        val edition = if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            CsvMappingImporter.parseCustomJson(trimmed)
        } else {
            CsvMappingImporter.parseCustomCsv(trimmed)
        } ?: error("No valid cards found")
        val now = System.currentTimeMillis()
        database.withTransaction {
            resolvedCardDao.upsertAll(
                edition.cards.map { card ->
                    ResolvedCardEntity(
                        sku = card.sku,
                        cardNumber = card.cardNumber,
                        title = card.title,
                        artist = card.artist,
                        year = card.year,
                        spotifyTrackId = card.spotifyTrackId,
                        isrc = card.isrc,
                        resolutionSource = ResolutionSource.IMPORTED,
                        resolvedAtEpochMs = now,
                    )
                },
            )
            gamesetDao.upsert(
                GamesetEntity(
                    sku = edition.sku,
                    name = edition.name,
                    language = edition.language,
                    source = ResolutionSource.IMPORTED,
                    cardCount = edition.cards.size,
                    updatedAtEpochMs = now,
                ),
            )
        }
        edition.cards.size
    }

    private fun ResolvedCardEntity.toModel() = HitsterCard(
        sku = sku,
        cardNumber = cardNumber,
        title = title,
        artist = artist,
        year = year,
        isrc = isrc,
        spotifyTrackId = spotifyTrackId,
        resolutionSource = resolutionSource,
    )

    companion object {
        private const val ASSET_DIR = "hitster_mappings"
    }
}
