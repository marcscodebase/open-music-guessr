package com.openmusicguessr.app.core.hitster

import com.openmusicguessr.app.core.model.CardNumberNormalizer
import com.openmusicguessr.app.core.model.HitsterQrCode
import com.openmusicguessr.app.core.model.LEGACY_LANG_TO_SKU
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLDecoder

/**
 * Pure Kotlin parser for every QR format produced by Hitster cards and the DIY formats supported
 * by Open Music Guessr.
 */
object HitsterQrParser {

    private val modernUrl = Regex(
        """^https?://(?:www\.)?hitstergame\.com/([a-z]{2,3})/([a-z0-9]{6,12})/(\d{1,6})/?(?:[?#].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val legacyLangUrl = Regex(
        """^https?://(?:www\.)?hitstergame\.com/([a-z]{2,3})/(\d{1,6})/?(?:[?#].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val legacyNumericUrl = Regex(
        """^https?://(?:www\.)?hitstergame\.com/(\d{1,6})/?(?:[?#].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val spotifyUrl = Regex(
        """^(?:https?://open\.spotify\.com/(?:intl-[a-z]{2}/)?track/|spotify:track:)([A-Za-z0-9]{22})(?:[?#].*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val bareNumber = Regex("""^(\d{1,6})$""")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(
        raw: String,
        defaultLang: String = "de",
        defaultSku: String = "aaaa0002",
    ): HitsterQrCode? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            return parseCustomJson(trimmed)
        }
        if (trimmed.startsWith("openmusicguessr://", ignoreCase = true)) {
            return parseCustomUri(trimmed)
        }

        var normalized = trimmed
        if (!normalized.startsWith("http://", ignoreCase = true) &&
            !normalized.startsWith("https://", ignoreCase = true)
        ) {
            if (normalized.startsWith("www.hitstergame.com", ignoreCase = true) ||
                normalized.startsWith("hitstergame.com", ignoreCase = true)
            ) {
                normalized = "https://$normalized"
            }
        }

        modernUrl.matchEntire(normalized)?.let { match ->
            val lang = match.groupValues[1].lowercase()
            val sku = match.groupValues[2].lowercase()
            return HitsterQrCode.HitsterCardRef(
                lang = lang,
                sku = sku,
                cardNumber = CardNumberNormalizer.normalize(match.groupValues[3]),
            )
        }

        legacyLangUrl.matchEntire(normalized)?.let { match ->
            val lang = match.groupValues[1].lowercase()
            return HitsterQrCode.HitsterCardRef(
                lang = lang,
                sku = LEGACY_LANG_TO_SKU[lang] ?: defaultSku,
                cardNumber = CardNumberNormalizer.normalize(match.groupValues[2]),
            )
        }

        legacyNumericUrl.matchEntire(normalized)?.let { match ->
            return HitsterQrCode.HitsterCardRef(
                lang = defaultLang.lowercase(),
                sku = LEGACY_LANG_TO_SKU[defaultLang.lowercase()] ?: defaultSku,
                cardNumber = CardNumberNormalizer.normalize(match.groupValues[1]),
            )
        }

        spotifyUrl.matchEntire(normalized)?.let { match ->
            return HitsterQrCode.DirectSpotifyRef(spotifyTrackId = match.groupValues[1])
        }

        bareNumber.matchEntire(normalized)?.let { match ->
            return HitsterQrCode.HitsterCardRef(
                lang = defaultLang.lowercase(),
                sku = LEGACY_LANG_TO_SKU[defaultLang.lowercase()] ?: defaultSku,
                cardNumber = CardNumberNormalizer.normalize(match.groupValues[1]),
            )
        }

        return null
    }

    private fun parseCustomUri(raw: String): HitsterQrCode? = runCatching {
        val uri = URI(raw)
        if (!uri.host.equals("track", ignoreCase = true)) return null
        val params = parseQuery(uri.rawQuery)
        val title = params["title"]?.trim().orEmpty()
        val artist = params["artist"]?.trim().orEmpty()
        if (title.isEmpty() || artist.isEmpty()) return null
        HitsterQrCode.DirectTrackRef(
            title = title,
            artist = artist,
            year = params["year"]?.trim()?.toIntOrNull(),
        )
    }.getOrNull()

    private fun parseCustomJson(raw: String): HitsterQrCode? = runCatching {
        val element = json.parseToJsonElement(raw)
        val obj = element as? JsonObject ?: return null
        val title = obj["title"]?.jsonPrimitive?.content?.trim().orEmpty()
        val artist = obj["artist"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (title.isEmpty() || artist.isEmpty()) return null
        val year = obj["year"]?.jsonPrimitive?.content?.trim()?.toIntOrNull()
        HitsterQrCode.DirectTrackRef(title = title, artist = artist, year = year)
    }.getOrNull()

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val value = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            key to value
        }.toMap()
    }
}
