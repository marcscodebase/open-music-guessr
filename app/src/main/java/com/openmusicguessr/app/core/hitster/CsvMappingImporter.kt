package com.openmusicguessr.app.core.hitster

import com.openmusicguessr.app.core.model.CardNumberNormalizer
import com.openmusicguessr.app.core.model.HitsterCard
import com.openmusicguessr.app.core.model.LEGACY_LANG_TO_SKU
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class CsvPlaylistEntry(
    val fileName: String,
    val gameName: String,
)

data class CsvEdition(
    val sku: String,
    val name: String,
    val language: String,
    val cards: List<HitsterCard>,
)

/**
 * RFC-4180 CSV parser plus header-name based Hitster mapping import. Never splits naively on
 * commas because titles and artists regularly contain quoted commas.
 */
object CsvMappingImporter {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val skuPattern = Regex("""([a-z]{4}\d{4})""", RegexOption.IGNORE_CASE)

    private val legacyFileSku = mapOf(
        "de" to "aaaa0002",
        "fr" to "aaaa0004",
        "nl" to "aaaa0001",
        "nordics" to "aaaf0001",
        "ca" to "aaad0001",
        "hu" to "aaae0003",
        "pl" to "aaae0001",
    )

    fun parsePlaylists(csvText: String): List<CsvPlaylistEntry> {
        val rows = parseRfc4180(csvText)
        if (rows.isEmpty()) return emptyList()
        val header = rows.first().map { it.trim().lowercase() }
        val fileIndex = header.indexOfFirst { it == "file" }
        val gameIndex = header.indexOfFirst { it == "game" }
        if (fileIndex < 0 || gameIndex < 0) return emptyList()
        return rows.drop(1).mapNotNull { row ->
            val file = row.getOrNull(fileIndex)?.trim().orEmpty()
            val game = row.getOrNull(gameIndex)?.trim().orEmpty()
            if (file.isEmpty() || game.isEmpty()) null else CsvPlaylistEntry(file, game)
        }
    }

    fun parseEdition(
        csvText: String,
        fileName: String,
        displayName: String = fileName,
        fallbackSku: String? = null,
    ): CsvEdition? {
        val cards = parseCards(csvText, fileName = fileName, fallbackSku = fallbackSku)
        if (cards.isEmpty()) return null
        return CsvEdition(
            sku = cards.first().sku,
            name = displayName,
            language = deriveLanguage(fileName),
            cards = cards,
        )
    }

    fun parseCards(
        csvText: String,
        fileName: String,
        fallbackSku: String? = null,
    ): List<HitsterCard> {
        val rows = parseRfc4180(csvText)
        if (rows.size < 2) return emptyList()
        val header = rows.first().map { normalizeHeader(it) }

        val cardIndex = findHeader(header, "card#", "card", "cardnumber")
        val titleIndex = findHeader(header, "title", "song")
        val artistIndex = findHeader(header, "artist", "interpret")
        if (cardIndex < 0 || titleIndex < 0 || artistIndex < 0) return emptyList()
        val yearIndex = findHeader(header, "year")
        val isrcIndex = findHeader(header, "isrc")
        val spotifyIndex = findHeader(header, "spotify", "spotifyid", "spotifytrackid")

        val sku = deriveSku(fileName) ?: fallbackSku ?: "custom"
        val cards = mutableListOf<HitsterCard>()
        val seen = HashSet<String>()
        for (row in rows.drop(1)) {
            val rawNumber = row.getOrNull(cardIndex)?.trim().orEmpty()
            val title = row.getOrNull(titleIndex)?.trim().orEmpty()
            val artist = row.getOrNull(artistIndex)?.trim().orEmpty()
            if (rawNumber.isEmpty() || title.isEmpty() || artist.isEmpty()) continue
            val number = CardNumberNormalizer.normalize(rawNumber)
            if (!seen.add(number)) continue
            val year = row.getOrNull(yearIndex)?.let(::parseYear)
            val isrc = isrcIndex.takeIf { it >= 0 }
                ?.let { row.getOrNull(it) }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val spotify = spotifyIndex.takeIf { it >= 0 }
                ?.let { row.getOrNull(it) }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            cards += HitsterCard(
                sku = sku,
                cardNumber = number,
                title = title,
                artist = artist,
                year = year,
                isrc = isrc,
                spotifyTrackId = spotify,
            )
        }
        return cards
    }

    fun parseCustomCsv(
        csvText: String,
        sku: String = "custom",
        name: String = "Custom import",
        language: String = "de",
    ): CsvEdition? {
        val cards = parseCards(csvText, fileName = "$sku.csv", fallbackSku = sku)
            .map { if (it.sku == "custom") it.copy(sku = sku) else it }
        if (cards.isEmpty()) return null
        return CsvEdition(sku = sku, name = name, language = language, cards = cards)
    }

    fun parseCustomJson(text: String, sku: String = "custom", name: String = "Custom import"): CsvEdition? {
        val entries = runCatching {
            json.decodeFromString<List<CustomTrackDto>>(text)
        }.getOrElse {
            runCatching {
                listOf(json.decodeFromString<CustomTrackDto>(text))
            }.getOrElse { return null }
        }
        if (entries.isEmpty()) return null
        val cards = entries.mapIndexedNotNull { index, entry ->
            val title = entry.title?.trim().orEmpty()
            val artist = entry.artist?.trim().orEmpty()
            if (title.isEmpty() || artist.isEmpty()) return@mapIndexedNotNull null
            val number = CardNumberNormalizer.normalize(entry.cardNumber ?: (index + 1).toString())
            HitsterCard(
                sku = entry.sku?.trim()?.takeIf { it.isNotEmpty() } ?: sku,
                cardNumber = number,
                title = title,
                artist = artist,
                year = entry.year,
                isrc = entry.isrc,
            )
        }
        if (cards.isEmpty()) return null
        return CsvEdition(sku = sku, name = name, language = "de", cards = cards)
    }

    fun deriveSku(fileName: String): String? {
        val lower = fileName.lowercase()
        skuPattern.find(lower)?.let { return it.groupValues[1].lowercase() }
        val key = lower.substringAfter("hitster-", "").substringBefore('.').substringBefore('-')
        return legacyFileSku[key]
    }

    fun deriveLanguage(fileName: String): String {
        val lower = fileName.lowercase()
        val key = lower.substringAfter("hitster-", "").substringBefore('.').substringBefore('-')
        return when (key) {
            "nordics" -> "nordics"
            "" -> "de"
            else -> key
        }
    }

    /**
     * Parses an RFC-4180 CSV document, supporting quoted fields, escaped quotes, CRLF/LF line
     * endings and embedded newlines.
     */
    fun parseRfc4180(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (inQuotes) {
                if (char == '"') {
                    if (index + 1 < text.length && text[index + 1] == '"') {
                        field.append('"')
                        index++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(char)
                }
            } else {
                when (char) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row.add(field.toString())
                        field.clear()
                    }
                    '\r' -> Unit
                    '\n' -> {
                        row.add(field.toString())
                        field.clear()
                        rows.add(row)
                        row = mutableListOf()
                    }
                    else -> field.append(char)
                }
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows.filterNot { it.size == 1 && it[0].isBlank() }
    }

    private fun normalizeHeader(raw: String): String =
        raw.removePrefix("\uFEFF").trim().lowercase().replace(" ", "")

    private fun findHeader(header: List<String>, vararg names: String): Int {
        for (name in names) {
            val index = header.indexOf(name)
            if (index >= 0) return index
        }
        return -1
    }

    private fun parseYear(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        trimmed.toIntOrNull()?.let { return it.takeIf { year -> year in 1800..2200 } }
        val firstFour = trimmed.take(4)
        return firstFour.toIntOrNull()?.takeIf { it in 1800..2200 }
    }

    @Serializable
    data class CustomTrackDto(
        val title: String? = null,
        val artist: String? = null,
        val year: Int? = null,
        val cardNumber: String? = null,
        val sku: String? = null,
        val isrc: String? = null,
    )
}

/** Maps legacy region codes to the original edition SKU. */
fun legacySkuForLang(lang: String): String? = LEGACY_LANG_TO_SKU[lang.lowercase()]
