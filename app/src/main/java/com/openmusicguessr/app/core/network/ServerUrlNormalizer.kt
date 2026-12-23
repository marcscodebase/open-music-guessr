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

    fun join(baseUrl: String, path: String): String {
        val normalizedBase = baseUrl.trimEnd('/')
        val normalizedPath = path.trimStart('/')
        return "$normalizedBase/$normalizedPath"
    }

    fun isHttps(url: String): Boolean =
        runCatching { URI(url).scheme.equals("https", ignoreCase = true) }.getOrDefault(false)
}
