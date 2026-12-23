package com.openmusicguessr.app.core.matching

import java.text.Normalizer

/**
 * Normalizes titles and artists for fuzzy comparison. Pure Kotlin, no Android dependencies.
 */
object TextNormalizer {

    private val bracketGroup = Regex("""[\(\[\{][^\)\]\}]*[\)\]\}]""")
    private val noiseWords = Regex(
        """\b(remaster(ed)?|radio edit|single version|album version|mono|stereo|explicit|clean|bonus track|deluxe|original mix|album mix)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val featuringTail = Regex("""\b(feat|ft)\.?\s+.*$""", RegexOption.IGNORE_CASE)
    private val diacritics = Regex("""\p{Mn}+""")
    private val nonAlphanumeric = Regex("""[^a-z0-9]+""")
    private val whitespace = Regex("""\s+""")

    fun normalize(raw: String): String {
        var value = raw.trim().lowercase()
        if (value.isEmpty()) return ""

        value = value
            .replace("ß", "ss")
            .replace("æ", "ae")
            .replace("ø", "o")
            .replace("å", "a")

        value = Normalizer.normalize(value, Normalizer.Form.NFD).replace(diacritics, "")
        value = value
            .replace('’', '\'')
            .replace('–', '-')
            .replace('—', '-')
            .replace("&", " and ")
            .replace(Regex("""\bund\b"""), " and ")

        value = bracketGroup.replace(value) { match ->
            if (noiseWords.containsMatchIn(match.value)) "" else match.value
        }
        value = featuringTail.replace(value, "")
        value = value
            .split(" - ")
            .filterIndexed { index, segment ->
                index == 0 || !noiseWords.containsMatchIn(segment)
            }
            .joinToString(" ")
        value = noiseWords.replace(value, " ")
        value = nonAlphanumeric.replace(value, " ")
        return whitespace.replace(value, " ").trim()
    }

    fun normalizeTitle(raw: String): String = normalize(raw)

    fun normalizeArtist(raw: String): String {
        var value = normalize(raw)
        if (value.startsWith("the ")) value = value.removePrefix("the ")
        return value
    }

    /** Removes spaces and punctuation so "AC/DC", "AC DC" and "ACDC" collapse to "acdc". */
    fun compact(raw: String): String = normalize(raw).replace(" ", "")

    fun compactArtist(raw: String): String = normalizeArtist(raw).replace(" ", "")

    fun tokens(normalized: String): Set<String> =
        normalized.split(' ').filter { it.isNotBlank() }.toSet()

    fun jaccard(a: String, b: String): Double {
        val left = tokens(a)
        val right = tokens(b)
        if (left.isEmpty() && right.isEmpty()) return 1.0
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val intersection = left.intersect(right).size.toDouble()
        val union = left.union(right).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }
}
