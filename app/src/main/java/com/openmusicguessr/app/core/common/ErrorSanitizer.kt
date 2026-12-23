package com.openmusicguessr.app.core.common

/**
 * Removes stream URLs and credential-bearing query parameters from platform error messages
 * before they are shown in the UI. Jellyfin/Navidrome streaming URLs contain auth material.
 */
object ErrorSanitizer {

    private val urlPattern = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val secretQueryPattern = Regex(
        """(?i)\b(api_key|token|t|s|p|u)=([^&\s]+)""",
    )
    private val maxLength = 240

    fun sanitize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var cleaned = urlPattern.replace(raw, "[stream]")
        cleaned = secretQueryPattern.replace(cleaned) { match -> "${match.groupValues[1]}=[redacted]" }
        return cleaned.take(maxLength)
    }
}
