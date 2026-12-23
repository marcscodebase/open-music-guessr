package com.openmusicguessr.app.core.hitster

import com.openmusicguessr.app.core.datastore.UserPreferencesStore
import com.openmusicguessr.app.core.model.CardNumberNormalizer
import com.openmusicguessr.app.core.model.HitsterCard
import com.openmusicguessr.app.core.model.HitsterQrCode
import com.openmusicguessr.app.core.model.LEGACY_LANG_TO_SKU
import com.openmusicguessr.app.core.model.ResolutionSource
import com.openmusicguessr.app.core.model.ResolvedHitsterCard
import com.openmusicguessr.app.core.network.NetworkMonitor
import javax.inject.Inject
import javax.inject.Singleton

enum class ResolveFailureReason {
    INVALID_CODE,
    NOT_FOUND,
    OFFLINE,
    ERROR,
}

sealed interface HitsterResolveResult {
    data class Success(val card: ResolvedHitsterCard) : HitsterResolveResult
    data class Failure(
        val reason: ResolveFailureReason,
        val detail: String? = null,
        val cardNumber: String? = null,
    ) : HitsterResolveResult
}

/**
 * Four-layer hybrid resolver:
 * 1. direct/custom QR payloads, 2. Room cache (bundled datasets + previous resolutions),
 * 3. bundled MIT CSV assets (pre-loaded into Room), 4. login-free Jumbo database + Spotify embed.
 */
@Singleton
class HitsterCardResolver @Inject constructor(
    private val datasetRepository: HitsterDatasetRepository,
    private val gamesetDatabaseClient: GamesetDatabaseClient,
    private val spotifyEmbedMetadataClient: SpotifyEmbedMetadataClient,
    private val userPreferencesStore: UserPreferencesStore,
    private val networkMonitor: NetworkMonitor,
) {

    suspend fun resolve(
        rawQr: String,
        overrideSku: String? = null,
        overrideCardNumber: String? = null,
    ): HitsterResolveResult {
        val preferences = userPreferencesStore.current()
        val defaultLang = preferences.defaultRegionLang
        val defaultSku = LEGACY_LANG_TO_SKU[defaultLang] ?: "aaaa0002"

        val parsed = if (overrideSku != null && overrideCardNumber != null) {
            HitsterQrCode.HitsterCardRef(
                lang = defaultLang,
                sku = overrideSku.lowercase(),
                cardNumber = CardNumberNormalizer.normalize(overrideCardNumber),
            )
        } else {
            HitsterQrParser.parse(rawQr, defaultLang = defaultLang, defaultSku = defaultSku)
                ?: return HitsterResolveResult.Failure(ResolveFailureReason.INVALID_CODE)
        }

        return when (parsed) {
            is HitsterQrCode.DirectTrackRef -> HitsterResolveResult.Success(
                ResolvedHitsterCard(
                    sku = DIRECT_SKU,
                    cardNumber = DIRECT_CARD_NUMBER,
                    title = parsed.title,
                    artist = parsed.artist,
                    year = parsed.year,
                    resolutionSource = ResolutionSource.DIRECT,
                ),
            )

            is HitsterQrCode.DirectSpotifyRef -> resolveSpotify(
                spotifyTrackId = parsed.spotifyTrackId,
                sku = DIRECT_SKU,
                cardNumber = DIRECT_CARD_NUMBER,
                cardNumberForError = null,
            )

            is HitsterQrCode.HitsterCardRef -> resolveCardRef(parsed)
        }
    }

    suspend fun resolveCardRef(ref: HitsterQrCode.HitsterCardRef): HitsterResolveResult {
        val normalized = ref.copy(
            sku = ref.sku.lowercase(),
            cardNumber = CardNumberNormalizer.normalize(ref.cardNumber),
        )

        datasetRepository.getCard(normalized.sku, normalized.cardNumber)?.let { cached ->
            return HitsterResolveResult.Success(cached.toResolved())
        }

        val network = networkMonitor.currentNetworkState()

        return runCatching {
            // Consult the persisted Jumbo database first; it can answer from disk offline.
            val spotifyId = gamesetDatabaseClient.findSpotifyTrackId(
                sku = normalized.sku,
                cardNumber = normalized.cardNumber,
            ) ?: return@runCatching HitsterResolveResult.Failure(
                reason = if (network.isConnected) {
                    ResolveFailureReason.NOT_FOUND
                } else {
                    ResolveFailureReason.OFFLINE
                },
                cardNumber = normalized.cardNumber,
            )

            if (!network.isConnected) {
                return@runCatching HitsterResolveResult.Failure(
                    reason = ResolveFailureReason.OFFLINE,
                    cardNumber = normalized.cardNumber,
                )
            }

            val metadata = spotifyEmbedMetadataClient.fetchTrackMetadata(spotifyId).getOrNull()
                ?: return@runCatching HitsterResolveResult.Failure(
                    reason = ResolveFailureReason.NOT_FOUND,
                    cardNumber = normalized.cardNumber,
                )

            val liveCard = HitsterCard(
                sku = normalized.sku,
                cardNumber = normalized.cardNumber,
                title = metadata.title,
                artist = metadata.artist,
                year = metadata.year,
                spotifyTrackId = spotifyId,
                resolutionSource = ResolutionSource.JUMBO_LIVE,
            )
            datasetRepository.cacheLiveResolution(liveCard)
            HitsterResolveResult.Success(liveCard.toResolved())
        }.getOrElse { error ->
            HitsterResolveResult.Failure(
                reason = ResolveFailureReason.ERROR,
                detail = error.message,
                cardNumber = normalized.cardNumber,
            )
        }
    }

    private suspend fun resolveSpotify(
        spotifyTrackId: String,
        sku: String,
        cardNumber: String,
        cardNumberForError: String?,
    ): HitsterResolveResult {
        if (!networkMonitor.currentNetworkState().isConnected) {
            return HitsterResolveResult.Failure(
                reason = ResolveFailureReason.OFFLINE,
                cardNumber = cardNumberForError,
            )
        }
        return runCatching {
            val metadata = spotifyEmbedMetadataClient.fetchTrackMetadata(spotifyTrackId).getOrNull()
                ?: return@runCatching HitsterResolveResult.Failure(
                    reason = ResolveFailureReason.NOT_FOUND,
                    cardNumber = cardNumberForError,
                )
            val card = HitsterCard(
                sku = sku,
                cardNumber = cardNumber,
                title = metadata.title,
                artist = metadata.artist,
                year = metadata.year,
                spotifyTrackId = spotifyTrackId,
                resolutionSource = ResolutionSource.DIRECT,
            )
            HitsterResolveResult.Success(card.toResolved())
        }.getOrElse { error ->
            HitsterResolveResult.Failure(
                reason = ResolveFailureReason.ERROR,
                detail = error.message,
                cardNumber = cardNumberForError,
            )
        }
    }

    private fun HitsterCard.toResolved() = ResolvedHitsterCard(
        sku = sku,
        cardNumber = cardNumber,
        title = title,
        artist = artist,
        year = year,
        isrc = isrc,
        spotifyTrackId = spotifyTrackId,
        resolutionSource = resolutionSource,
    )

    private companion object {
        const val DIRECT_SKU = "custom"
        const val DIRECT_CARD_NUMBER = "00000"
    }
}
