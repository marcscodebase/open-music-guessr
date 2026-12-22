package com.openmusicguessr.app.core.model

/** Result of parsing a QR payload (or manually entered code). */
sealed interface HitsterQrCode {
    data class HitsterCardRef(
        val lang: String,
        val sku: String,
        val cardNumber: String,
    ) : HitsterQrCode

    data class DirectSpotifyRef(
        val spotifyTrackId: String,
    ) : HitsterQrCode

    data class DirectTrackRef(
        val title: String,
        val artist: String,
        val year: Int?,
    ) : HitsterQrCode
}

/** A single card of an edition, as stored in the bundled CSV datasets. */
data class HitsterCard(
    val sku: String,
    val cardNumber: String,
    val title: String,
    val artist: String,
    val year: Int?,
    val isrc: String? = null,
    val spotifyTrackId: String? = null,
    val resolutionSource: String = ResolutionSource.BUNDLED_CSV,
)

data class EditionInfo(
    val sku: String,
    val name: String,
    val language: String,
    val cardCount: Int,
    val assetFileName: String? = null,
    val source: String = ResolutionSource.BUNDLED_CSV,
)

data class ResolvedHitsterCard(
    val sku: String,
    val cardNumber: String,
    val title: String,
    val artist: String,
    val year: Int?,
    val isrc: String? = null,
    val spotifyTrackId: String? = null,
    val resolutionSource: String,
)

object ResolutionSource {
    const val BUNDLED_CSV = "BUNDLED_CSV"
    const val IMPORTED = "IMPORTED"
    const val JUMBO_LIVE = "JUMBO_LIVE"
    const val DIRECT = "DIRECT"
    const val ROOM_CACHE = "ROOM_CACHE"
}

object CardNumberNormalizer {
    /** Normalizes "1", "001", "00001" to "00001". Non-numeric values are returned trimmed. */
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        val numeric = trimmed.toIntOrNull()
        return if (numeric != null && numeric >= 0) {
            numeric.toString().padStart(5, '0')
        } else {
            trimmed
        }
    }
}

/** Verified default region mapping for legacy QR codes without SKU. */
val LEGACY_LANG_TO_SKU: Map<String, String> = mapOf(
    "nl" to "aaaa0001",
    "de" to "aaaa0002",
    "es" to "aaaa0003",
    "fr" to "aaaa0004",
    "en" to "aaaa0005",
    "uk" to "aaaa0005",
    "gb" to "aaaa0005",
    "pt" to "aaaa0009",
    "ch" to "aaaa0014",
    "us" to "aaaa0023",
    "it" to "aaac0001",
    "ca" to "aaad0001",
    "pl" to "aaae0001",
    "hu" to "aaae0003",
)
