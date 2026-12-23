package com.openmusicguessr.app.core.network

import java.net.URI

object ServerUrlNormalizer {

    /**
     * Trims whitespace, preserves an explicit http:// (LAN / VPN) and otherwise defaults to
     * https://, strips trailing slashes and rejects non-HTTP URLs.
     */
    fun normalize(raw: String): String? {
        var value = raw.trim()
        if (value.isEmpty()) return null
        val hasScheme = value.contains("://")
        if (hasScheme &&
            !value.startsWith("http://", ignoreCase = true) &&
            !value.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        if (!hasScheme) {
            value = "https://$value"
        }
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        val withoutTrailingSlash = value.trimEnd('/')
        return withoutTrailingSlash.ifBlank { null }
    }

    fun hasExplicitScheme(raw: String): Boolean = raw.trim().contains("://")

    /**
     * Base URL candidates to probe when the user did not type a scheme. HTTPS is tried first
     * because public reverse-proxied servers are the common case; plain HTTP is the fallback for
     * the default Jellyfin/Navidrome LAN setup on port 8096/4533.
     */
    fun candidates(raw: String): List<String> {
        val value = raw.trim()
        if (value.isEmpty()) return emptyList()
        if (hasExplicitScheme(value)) {
            return normalize(value)?.let(::listOf).orEmpty()
        }
        val https = normalize("https://$value") ?: return emptyList()
        val http = normalize("http://$value") ?: return emptyList()
        return listOf(https, http)
    }

    fun join(baseUrl: String, path: String): String {
        val normalizedBase = baseUrl.trimEnd('/')
        val normalizedPath = path.trimStart('/')
        return "$normalizedBase/$normalizedPath"
    }

    fun isHttps(url: String): Boolean =
        runCatching { URI(url).scheme.equals("https", ignoreCase = true) }.getOrDefault(false)
}
